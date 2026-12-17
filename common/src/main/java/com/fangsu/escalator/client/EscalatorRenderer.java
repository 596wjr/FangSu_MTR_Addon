package com.fangsu.escalator.client;

import com.fangsu.Main;
import com.fangsu.MainClient;
import com.fangsu.escalator.EscalatorDefinition.Part;
import com.fangsu.escalator.EscalatorDefinition.Style;
import com.fangsu.escalator.EscalatorGeometry;
import com.fangsu.mixin.PlatformFrustumAccessor;
import com.fangsu.render.ShadersModHandler;
import net.minecraft.client.renderer.culling.Frustum;
import com.fangsu.render.sowcer.math.Matrix4f;
import com.fangsu.render.sowcerext.model.RawModel;
import com.fangsu.escalator.client.EscalatorRenderMesh.Prepared;
import com.fangsu.render.sowcerext.model.integration.BufferSourceProxy;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

public final class EscalatorRenderer {
    private static final Map<UUID, Layout> LAYOUTS = new HashMap<>();
    private static final Set<UUID> FAILED = new HashSet<>();
    private static final double DISTANCE = 64;
    private static final double MOTION_DISTANCE = 24;
    private static final long KEEP_SECTIONS_TICKS = 60;
    private static final int MOTION_TRIANGLES = 10_000;
    private static final int STATIC_TRIANGLES = 8_000;
    private static long motionTick = Long.MIN_VALUE;
    private static CompletableFuture<MotionFrame> motionJob;
    private static Map<Segment, Prepared> motionMeshes = Map.of();
    private static long readyMotionTick = Long.MIN_VALUE;
    private static boolean bufferedMode, bufferingFailed;
    private static long prunedTick = Long.MIN_VALUE;
    private static final int UPLOADS_PER_FRAME = 1;
    private static final int MAX_MESH_JOBS = 2;
    private static final AtomicInteger MESH_JOBS = new AtomicInteger();
    private static final Part[] ENDS = {Part.START, Part.END};

    private static final class Segment {
        final double from, to;
        final AABB bounds;
        final EscalatorMeshBuilder.Template end;
        MeshCache cluster;
        MeshCache distant;
        MeshCache motion;
        CompletableFuture<Prepared> pending;
        CompletableFuture<Prepared> pendingDistant;
        long lastVisible = Long.MIN_VALUE;
        long lastAnimated = Long.MIN_VALUE;
        long uploadedMotionTick = Long.MIN_VALUE;
        long lightTick = Long.MIN_VALUE;
        final BlockPos lightPosition;
        int packedLight;

        Segment(double from, double to, AABB bounds, EscalatorMeshBuilder.Template end) {
            this.from = from;
            this.to = to;
            this.bounds = bounds;
            this.end = end;
            Vec3 center = bounds.getCenter();
            lightPosition = new BlockPos((int) Math.floor(center.x), (int) Math.floor(center.y), (int) Math.floor(center.z));
        }

        int light(net.minecraft.client.multiplayer.ClientLevel level, long tick) {
            if (lightTick != tick) {
                packedLight = LevelRenderer.getLightColor(level, lightPosition);
                lightTick = tick;
            }
            return packedLight;
        }

        void releaseMotion() {
            if (motion != null) motion.close();
            motion = null;
            lastAnimated = uploadedMotionTick = Long.MIN_VALUE;
        }

        void release() {
            if (cluster != null) cluster.close();
            if (distant != null) distant.close();
            cluster = distant = null;
            pending = pendingDistant = null;
            releaseMotion();
        }
    }

    private static final class UploadFailure extends RuntimeException {
        UploadFailure(RuntimeException cause) { super(cause); }
    }

    private static final class MeshCache implements AutoCloseable {
        private EscalatorRenderMesh.Buffers buffers;
        private RawModel streamed;

        void update(Prepared model, boolean moving) {
            streamed = model.streamed();
            if (model.opaque().isEmpty()) {
                if (buffers != null) buffers.close();
                buffers = null;
                return;
            }
            if (buffers == null) buffers = new EscalatorRenderMesh.Buffers();
            try {
                buffers.upload(model.opaque(), moving);
            } catch (RuntimeException error) {
                close();
                throw new UploadFailure(error);
            }
        }

        void draw(BufferSourceProxy target, Matrix4f matrix, int light) {
            if (buffers != null) MainClient.drawScheduler.enqueueOpaque(buffers.arrays, matrix, light);
            streamed.writeBlazeBuffer(target, matrix, light, MainClient.drawContext);
        }

        @Override public void close() {
            if (buffers != null) buffers.close();
            buffers = null;
            streamed = null;
        }
    }

    private record Layout(Vec3 origin, List<Segment> sections, EscalatorMeshBuilder.Template body,
                          List<EscalatorMeshBuilder.Template> moving, double[] seams, double from, double to) {
        void release() { sections.forEach(Segment::release); }
    }

    private record Scene(EscalatorClient.Visible instance, Layout layout, List<Segment> visible) { }

    private record MotionCandidate(Scene scene, Segment section, double distance) { }

    private record Animation(Scene scene, List<Segment> sections) { }

    private record MotionFrame(long tick, Map<Segment, Prepared> meshes, Map<UUID, RuntimeException> errors) { }

    private EscalatorRenderer() { }

    public static void clear() {
        LAYOUTS.values().forEach(Layout::release);
        LAYOUTS.clear();
        FAILED.clear();
        motionMeshes = Map.of();
        motionJob = null;
        motionTick = readyMotionTick = prunedTick = Long.MIN_VALUE;
    }

    static void remove(UUID id) {
        Layout layout = LAYOUTS.remove(id);
        if (layout != null) layout.release();
        FAILED.remove(id);
    }

    public static void render(PoseStack pose, Camera camera, float partialTick, MultiBufferSource buffers) {
        var client = Minecraft.getInstance();
        var level = client.level;
        if (level == null) return;
        Frustum frustum = ((PlatformFrustumAccessor) client.levelRenderer).fangsu$platformFrustum();
        Vec3 cameraPos = camera.getPosition();
        long tick = level.getGameTime();
        boolean buffered = !bufferingFailed && !MainClient.is_nte_loaded && !MainClient.drawContext.drawWithBlaze
                && MainClient.drawScheduler.shaderManager.isReady() && ShadersModHandler.canUseCustomShader();
        if (bufferedMode != buffered) {
            clear();
            bufferedMode = buffered;
        }
        prune(tick);
        List<Scene> scenes = scenes(cameraPos, frustum, tick);
        updateMotion(scenes, cameraPos, tick, buffered);
        var dynamic = new BufferSourceProxy(buffers);
        int uploads = UPLOADS_PER_FRAME;
        for (Scene scene : scenes) {
            var instance = scene.instance();
            var definition = instance.definition();
            try {
                var path = instance.path();
                var layout = scene.layout();
                Matrix4f matrix = new Matrix4f(pose.last().pose()).copy();
                Vec3 offset = layout.origin().subtract(cameraPos);
                matrix.translate((float) offset.x, (float) offset.y, (float) offset.z);
                var style = definition.settings().style();
                boolean stopped = definition.settings().motion().sign == 0;
                boolean trim = trimRisers(style);
                for (Segment section : scene.visible()) {
                    int light = section.light(level, tick);
                    if (section.cluster == null && section.pending == null) {
                        section.pending = meshAsync(() -> EscalatorRenderMesh.prepare(
                                buildSection(layout, section, path, definition.phaseOffset(), style.integratedEnds(), trim, stopped), buffered));
                    }
                    if (section.cluster == null && section.pending != null && section.pending.isDone() && uploads > 0) {
                        section.cluster = cache(section.pending.join());
                        section.pending = null;
                        uploads--;
                    }
                    if (section.cluster == null) continue;
                    section.cluster.draw(dynamic, matrix, light);
                    if (stopped || section.end != null) continue;
                    Prepared moving = motionMeshes.get(section);
                    if (moving != null && distanceToSqr(section.bounds, cameraPos) > MOTION_DISTANCE * MOTION_DISTANCE) moving = null;
                    if (moving != null) {
                        if (section.motion == null) section.motion = new MeshCache();
                        if (section.uploadedMotionTick != readyMotionTick) {
                            section.motion.update(moving, true);
                            section.uploadedMotionTick = readyMotionTick;
                        }
                        section.lastAnimated = tick;
                        section.motion.draw(dynamic, matrix, light);
                        continue;
                    }
                    if (section.distant == null && section.pendingDistant == null) {
                        section.pendingDistant = meshAsync(() -> {
                            RawModel model = new RawModel();
                            appendMotion(model, layout, section, path, definition.phaseOffset(), style.integratedEnds(), trim);
                            return EscalatorRenderMesh.prepare(model, buffered);
                        });
                    }
                    if (section.distant == null && section.pendingDistant != null && section.pendingDistant.isDone() && uploads > 0) {
                        section.distant = cache(section.pendingDistant.join());
                        section.pendingDistant = null;
                        uploads--;
                    }
                    if (section.distant != null) section.distant.draw(dynamic, matrix, light);
                }
            } catch (UploadFailure error) {
                bufferingFailed = true;
                Main.LOGGER.warn("[FangSu] Escalator buffers failed, switching to compatible rendering", error.getCause());
                break;
            } catch (RuntimeException error) {
                fail(definition.id(), error);
            }
        }
        dynamic.commit();
        EscalatorFinishRenderer.render(level, pose, cameraPos, frustum, buffers);
    }

    private static MeshCache cache(Prepared data) {
        var cache = new MeshCache();
        cache.update(data, false);
        return cache;
    }

    private static List<Scene> scenes(Vec3 camera, Frustum frustum, long tick) {
        List<Scene> scenes = new ArrayList<>();
        for (var instance : EscalatorClient.visible()) {
            UUID id = instance.definition().id();
            if (FAILED.contains(id) || !near(instance.chunks(), camera)) continue;
            try {
                Layout layout = LAYOUTS.computeIfAbsent(id, unused -> layout(instance));
                if (layout == null) continue;
                List<Segment> sections = new ArrayList<>();
                for (Segment section : layout.sections()) {
                    double distance = distanceToSqr(section.bounds, camera);
                    if (!visible(instance.chunks(), section.bounds, distance, frustum)) continue;
                    sections.add(section);
                    section.lastVisible = tick;
                }
                if (!sections.isEmpty()) scenes.add(new Scene(instance, layout, sections));
            } catch (RuntimeException error) {
                fail(id, error);
            }
        }
        return scenes;
    }

    private static void updateMotion(List<Scene> scenes, Vec3 camera, long tick, boolean buffered) {
        if (motionJob != null && motionJob.isDone()) {
            MotionFrame frame = motionJob.join();
            motionMeshes = frame.meshes();
            readyMotionTick = frame.tick();
            frame.errors().forEach(EscalatorRenderer::fail);
            motionJob = null;
        }
        if (motionJob != null || motionTick == tick) return;
        motionTick = tick;
        List<Animation> jobs = selectMotion(scenes, camera);
        if (jobs.isEmpty()) {
            motionMeshes = Map.of();
        } else {
            motionJob = CompletableFuture.supplyAsync(() -> bakeMotion(jobs, tick, buffered), net.minecraft.Util.backgroundExecutor());
        }
    }

    private static List<Animation> selectMotion(List<Scene> scenes, Vec3 camera) {
        Map<Scene, List<Segment>> selected = new java.util.IdentityHashMap<>();
        List<MotionCandidate> candidates = new ArrayList<>();
        for (Scene scene : scenes) {
            if (scene.instance().definition().settings().motion().sign == 0) continue;
            for (Segment section : scene.visible()) {
                if (section.end != null) continue;
                double distance = distanceToSqr(section.bounds, camera);
                if (distance <= MOTION_DISTANCE * MOTION_DISTANCE) candidates.add(new MotionCandidate(scene, section, distance));
            }
        }
        candidates.sort(Comparator.comparingDouble(MotionCandidate::distance));
        long remaining = MOTION_TRIANGLES;
        for (MotionCandidate candidate : candidates) {
            Segment section = candidate.section();
            Scene scene = candidate.scene();
            long triangles = 0;
            for (var template : scene.layout().moving()) {
                long tiles = (long) Math.ceil((section.to - section.from) / template.length()) + 1;
                triangles += tiles * template.triangles().size();
            }
            if (triangles > remaining) continue;
            remaining -= triangles;
            selected.computeIfAbsent(scene, unused -> new ArrayList<>()).add(section);
        }
        return selected.entrySet().stream().map(entry -> new Animation(entry.getKey(), entry.getValue())).toList();
    }

    private static MotionFrame bakeMotion(List<Animation> jobs, long tick, boolean buffered) {
        Map<Segment, Prepared> result = new HashMap<>();
        Map<UUID, RuntimeException> errors = new HashMap<>();
        for (Animation animation : jobs) {
            var scene = animation.scene();
            var definition = scene.instance().definition();
            var style = definition.settings().style();
            double phase = definition.phase(tick + 0.5);
            try {
                for (Segment section : animation.sections()) {
                    var model = new RawModel();
                    appendMotion(model, scene.layout(), section, scene.instance().path(), phase, style.integratedEnds(), trimRisers(style));
                    result.put(section, EscalatorRenderMesh.prepare(model, buffered));
                }
            } catch (RuntimeException error) {
                animation.sections().forEach(result::remove);
                errors.put(definition.id(), error);
            }
        }
        return new MotionFrame(tick, result, errors);
    }

    private static boolean trimRisers(Style style) {
        return style.verticalSections() && style.parts().containsKey(Part.RAMP);
    }

    private static void prune(long tick) {
        if (prunedTick == tick) return;
        prunedTick = tick;
        for (Layout layout : LAYOUTS.values()) {
            for (Segment section : layout.sections()) {
                if (section.lastVisible != Long.MIN_VALUE && tick - section.lastVisible > KEEP_SECTIONS_TICKS) {
                    section.release();
                    section.lastVisible = Long.MIN_VALUE;
                } else if (section.lastAnimated != Long.MIN_VALUE && tick - section.lastAnimated > KEEP_SECTIONS_TICKS) {
                    section.releaseMotion();
                }
            }
        }
    }

    private static void fail(UUID id, RuntimeException error) {
        remove(id);
        if (FAILED.add(id)) Main.LOGGER.warn("[FangSu] Could not render escalator {}", id, error);
    }

    private static CompletableFuture<Prepared> meshAsync(Supplier<Prepared> build) {
        if (MESH_JOBS.get() >= MAX_MESH_JOBS) return null;
        MESH_JOBS.incrementAndGet();
        return CompletableFuture.supplyAsync(build, net.minecraft.Util.backgroundExecutor())
                .whenComplete((model, error) -> MESH_JOBS.decrementAndGet());
    }

    private static RawModel buildSection(Layout layout, Segment section, EscalatorGeometry.Path path,
                                         double phase, boolean integrated, boolean trim, boolean stopped) {
        RawModel model = new RawModel();
        if (section.end != null) {
            append(model, section.end, path, layout, section.from, 0, path.length(), integrated, trim);
        } else {
            for (double d = section.from; d < section.to - 1e-7; d += layout.body().length()) {
                append(model, layout.body(), path, layout, d, layout.from(), layout.to(), integrated, trim);
            }
            if (stopped) appendMotion(model, layout, section, path, phase, integrated, trim);
        }
        return model;
    }

    private static void appendMotion(RawModel out, Layout layout, Segment section, EscalatorGeometry.Path path,
                                     double phase, boolean integrated, boolean trim) {
        for (var template : layout.moving()) {
            double pitch = template.length();
            double first = layout.from() + phase - Math.floor(phase / pitch) * pitch;
            if (first > layout.from() + 1e-7) first -= pitch;
            int begin = section.from == layout.from() ? 0 : (int) Math.floor((section.from - first) / pitch + 1e-7);
            int end = (int) Math.ceil((section.to - first) / pitch - 1e-7);
            for (int tile = begin; tile < end; tile++) {
                double d = first + tile * pitch;
                EscalatorMeshBuilder.append(out, template, path, layout.origin(), d, layout.from(), layout.to(),
                        integrated, trim, layout.seams(), section.from, section.to);
            }
        }
    }

    private static void append(RawModel out, EscalatorMeshBuilder.Template template, EscalatorGeometry.Path path,
                               Layout layout, double d, double from, double to, boolean integrated, boolean trim) {
        EscalatorMeshBuilder.append(out, template, path, layout.origin(), d, from, to, integrated, trim, layout.seams());
    }

    private static Layout layout(EscalatorClient.Visible instance) {
        var definition = instance.definition();
        Vec3 origin = Vec3.atLowerCornerOf(definition.start().pos());
        var style = definition.settings().style();
        var templates = EscalatorStyleRegistry.templates(style);
        if (templates == null) return null;
        var path = instance.path();
        double from = style.firstEndLength();
        double to = path.length() - style.lastEndLength();
        double radius = style.width() / 2 + 0.25;
        List<Segment> sections = new ArrayList<>();
        var body = templates.get(Part.BODY);
        int triangleBudget = STATIC_TRIANGLES / Math.max(1, body.triangles().size());
        int tilesPerSection = Math.max(1, Math.min((int) (8 / body.length()), triangleBudget));
        double span = tilesPerSection * body.length();
        var tread = templates.get(Part.STEP);
        if (path.isRamp()) tread = templates.containsKey(Part.RAMP) ? templates.get(Part.RAMP) : EscalatorMeshBuilder.ramp(tread);
        List<EscalatorMeshBuilder.Template> moving = new ArrayList<>();
        moving.add(tread);
        if (templates.containsKey(Part.HANDRAIL)) moving.add(templates.get(Part.HANDRAIL));
        for (double base = from; base < to; base += span) {
            double end = Math.min(to, base + span);
            double padding = style.verticalSections() ? radius : radius + 4;
            sections.add(new Segment(base, end, bounds(path, base, end, padding), null));
        }
        for (Part part : ENDS) {
            var template = templates.get(part);
            if (template == null) continue;
            double d = part == Part.START ? 0 : path.length();
            double extent = template.length();
            sections.add(new Segment(d, d, bounds(path, d - extent, d + extent, style.integratedEnds() ? radius : radius + extent), template));
        }
        return new Layout(origin, List.copyOf(sections), body, List.copyOf(moving), path.seams(), from, to);
    }

    private static boolean near(Map<Long, Integer> chunks, Vec3 camera) {
        int cx = (int) Math.floor(camera.x) >> 4, cz = (int) Math.floor(camera.z) >> 4;
        int range = (int) (DISTANCE / 16) + 2;
        for (long key : chunks.keySet()) {
            if (Math.abs(ChunkPos.getX(key) - cx) <= range && Math.abs(ChunkPos.getZ(key) - cz) <= range) return true;
        }
        return false;
    }

    private static AABB bounds(EscalatorGeometry.Path path, double from, double to, double radius) {
        Vec3 start = path.sample(from).center();
        AABB box = new AABB(start, start);
        for (double d = from + 0.5; d < to; d += 0.5) {
            Vec3 p = path.sample(d).center();
            box = box.minmax(new AABB(p, p));
        }
        Vec3 end = path.sample(to).center();
        return box.minmax(new AABB(end, end)).inflate(radius, 4, radius);
    }

    static double distanceToSqr(AABB box, Vec3 point) {
        //#if MC_VERSION >= 11904
        return box.distanceToSqr(point);
        //#else
        //$$ // 旧版按到包围盒最近点的距离剔除，视点在盒内时距离为零。
        //$$ double dx = Math.max(0, Math.max(box.minX - point.x, point.x - box.maxX));
        //$$ double dy = Math.max(0, Math.max(box.minY - point.y, point.y - box.maxY));
        //$$ double dz = Math.max(0, Math.max(box.minZ - point.z, point.z - box.maxZ));
        //$$ return dx * dx + dy * dy + dz * dz;
        //#endif
    }

    private static boolean visible(Map<Long, Integer> chunks, AABB box, double distance, Frustum frustum) {
        if (distance > DISTANCE * DISTANCE || frustum != null && !frustum.isVisible(box)) return false;
        for (int x = (int) Math.floor(box.minX) >> 4; x <= (int) Math.floor(box.maxX) >> 4; x++) {
            for (int z = (int) Math.floor(box.minZ) >> 4; z <= (int) Math.floor(box.maxZ) >> 4; z++) {
                if (chunks.containsKey(ChunkPos.asLong(x, z))) return true;
            }
        }
        return false;
    }

}
