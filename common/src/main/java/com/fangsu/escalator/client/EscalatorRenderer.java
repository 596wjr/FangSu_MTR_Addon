package com.fangsu.escalator.client;

import com.fangsu.Main;
import com.fangsu.MainClient;
import com.fangsu.escalator.EscalatorDefinition.Part;
import com.fangsu.escalator.EscalatorDefinition.Style;
import com.fangsu.escalator.EscalatorGeometry;
import com.fangsu.mixin.PlatformFrustumAccessor;
import net.minecraft.client.renderer.culling.Frustum;
import com.fangsu.render.sowcer.math.Matrix4f;
import com.fangsu.render.sowcerext.model.ModelCluster;
import com.fangsu.render.sowcerext.model.RawModel;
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
    private static Map<Segment, RawModel> motionMeshes = Map.of();
    private static long prunedTick = Long.MIN_VALUE;
    private static final int UPLOADS_PER_FRAME = 1;
    private static final int MAX_MESH_JOBS = 2;
    private static final AtomicInteger MESH_JOBS = new AtomicInteger();
    private static final Part[] ENDS = {Part.START, Part.END};

    private static final class Segment {
        final double from, to;
        final AABB bounds;
        final EscalatorMeshBuilder.Template end;
        ModelCluster cluster;
        ModelCluster distant;
        CompletableFuture<RawModel> pending;
        CompletableFuture<RawModel> pendingDistant;
        boolean built;
        boolean distantBuilt;
        long lastVisible = Long.MIN_VALUE;

        Segment(double from, double to, AABB bounds, EscalatorMeshBuilder.Template end) {
            this.from = from;
            this.to = to;
            this.bounds = bounds;
            this.end = end;
        }

        void release() {
            if (cluster != null) cluster.close();
            if (distant != null) distant.close();
            cluster = distant = null;
            pending = pendingDistant = null;
            built = distantBuilt = false;
        }
    }

    private record Layout(Vec3 origin, List<Segment> sections, EscalatorMeshBuilder.Template body,
                          List<EscalatorMeshBuilder.Template> moving, double[] seams, double from, double to) {
        void release() { sections.forEach(Segment::release); }
    }

    private record Scene(EscalatorClient.Visible instance, Layout layout, List<Segment> visible, double nearest) { }

    private record Animation(Scene scene, List<Segment> sections) { }

    private record MotionFrame(Map<Segment, RawModel> meshes, Map<UUID, RuntimeException> errors) { }

    private EscalatorRenderer() { }

    public static void clear() {
        LAYOUTS.values().forEach(Layout::release);
        LAYOUTS.clear();
        FAILED.clear();
        motionMeshes = Map.of();
        motionJob = null;
        motionTick = prunedTick = Long.MIN_VALUE;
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
        prune(tick);
        List<Scene> scenes = scenes(cameraPos, frustum, tick);
        var animated = updateMotion(scenes, tick);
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
                    int light = light(level, section.bounds.getCenter());
                    if (!section.built && section.pending == null) {
                        section.pending = meshAsync(() -> buildSection(layout, section, path, definition.phaseOffset(),
                                style.integratedEnds(), trim, stopped));
                    }
                    if (!section.built && section.pending != null && section.pending.isDone() && uploads > 0) {
                        RawModel model = section.pending.join();
                        if (model.getFaceCount() > 0) section.cluster = MainClient.modelManager.uploadTransientVertArrays(model);
                        section.pending = null;
                        section.built = true;
                        uploads--;
                    }
                    if (section.cluster != null) MainClient.drawScheduler.enqueue(section.cluster, matrix, light);
                    if (stopped || section.end != null || !section.built) continue;
                    RawModel moving = animated.contains(section) ? motionMeshes.get(section) : null;
                    if (moving != null) {
                        moving.writeBlazeBuffer(dynamic, matrix, light, MainClient.drawContext);
                        continue;
                    }
                    if (!section.distantBuilt && section.pendingDistant == null) {
                        section.pendingDistant = meshAsync(() -> {
                            RawModel model = new RawModel();
                            appendMotion(model, layout, section, path, definition.phaseOffset(), style.integratedEnds(), trim);
                            return model;
                        });
                    }
                    if (!section.distantBuilt && section.pendingDistant != null && section.pendingDistant.isDone() && uploads > 0) {
                        RawModel model = section.pendingDistant.join();
                        if (model.getFaceCount() > 0) section.distant = MainClient.modelManager.uploadTransientVertArrays(model);
                        section.pendingDistant = null;
                        section.distantBuilt = true;
                        uploads--;
                    }
                    if (section.distant != null) MainClient.drawScheduler.enqueue(section.distant, matrix, light);
                }
            } catch (RuntimeException error) {
                fail(definition.id(), error);
            }
        }
        dynamic.commit();
        EscalatorFinishRenderer.render(level, pose, cameraPos, frustum, buffers);
    }

    private static List<Scene> scenes(Vec3 camera, Frustum frustum, long tick) {
        List<Scene> scenes = new ArrayList<>();
        for (var instance : EscalatorClient.visible()) {
            UUID id = instance.definition().id();
            if (FAILED.contains(id) || !near(instance.chunks(), camera)) continue;
            try {
                Layout layout = LAYOUTS.computeIfAbsent(id, unused -> layout(instance));
                if (layout == null) continue;
                double nearest = Double.POSITIVE_INFINITY;
                List<Segment> sections = new ArrayList<>();
                for (Segment section : layout.sections()) {
                    double distance = section.bounds.distanceToSqr(camera);
                    if (!visible(instance.chunks(), section.bounds, distance, frustum)) continue;
                    sections.add(section);
                    section.lastVisible = tick;
                    if (section.end == null) nearest = Math.min(nearest, distance);
                }
                if (!sections.isEmpty()) scenes.add(new Scene(instance, layout, sections, nearest));
            } catch (RuntimeException error) {
                fail(id, error);
            }
        }
        scenes.sort(Comparator.comparingDouble(Scene::nearest));
        return scenes;
    }

    private static Set<Segment> updateMotion(List<Scene> scenes, long tick) {
        if (motionJob != null && motionJob.isDone()) {
            MotionFrame frame = motionJob.join();
            motionMeshes = frame.meshes();
            frame.errors().forEach(EscalatorRenderer::fail);
            motionJob = null;
        }
        var animated = new HashSet<Segment>();
        var jobs = new ArrayList<Animation>();
        long remaining = MOTION_TRIANGLES;
        for (Scene scene : scenes) {
            if (scene.nearest() > MOTION_DISTANCE * MOTION_DISTANCE) break;
            if (scene.instance().definition().settings().motion().sign == 0) continue;
            var sections = scene.visible().stream().filter(section -> section.end == null).toList();
            long triangles = 0;
            for (Segment section : sections) {
                for (var template : scene.layout().moving()) {
                    long tiles = (long) Math.ceil((section.to - section.from) / template.length()) + 2;
                    triangles += tiles * template.triangles().size();
                }
            }
            // A whole visible flight shares a phase to keep adjoining sections closed.
            if (sections.isEmpty() || triangles > remaining) continue;
            remaining -= triangles;
            animated.addAll(sections);
            jobs.add(new Animation(scene, sections));
        }
        if (jobs.isEmpty()) {
            motionMeshes = Map.of();
        } else if (motionJob == null && motionTick != tick) {
            motionTick = tick;
            motionJob = CompletableFuture.supplyAsync(() -> bakeMotion(jobs, tick), net.minecraft.Util.backgroundExecutor());
        }
        return animated;
    }

    private static MotionFrame bakeMotion(List<Animation> jobs, long tick) {
        Map<Segment, RawModel> result = new HashMap<>();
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
                    result.put(section, model);
                }
            } catch (RuntimeException error) {
                animation.sections().forEach(result::remove);
                errors.put(definition.id(), error);
            }
        }
        return new MotionFrame(result, errors);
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
                }
            }
        }
    }

    private static void fail(UUID id, RuntimeException error) {
        remove(id);
        if (FAILED.add(id)) Main.LOGGER.warn("[FangSu] Could not render escalator {}", id, error);
    }

    private static CompletableFuture<RawModel> meshAsync(Supplier<RawModel> build) {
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
            int begin = section.from == layout.from() ? 0 : (int) Math.ceil((section.from - first) / pitch - 1e-7);
            int end = (int) Math.ceil((section.to - first) / pitch - 1e-7);
            for (int tile = begin; tile < end; tile++) {
                double d = first + tile * pitch;
                append(out, template, path, layout, d, layout.from(), layout.to(), integrated, trim);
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
        double overlap = moving.stream().mapToDouble(EscalatorMeshBuilder.Template::length).max().orElse(0);
        for (double base = from; base < to; base += span) {
            double end = Math.min(to, base + span);
            double padding = style.verticalSections() ? radius : radius + 4;
            sections.add(new Segment(base, end, bounds(path, base, Math.min(to, end + overlap), padding), null));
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

    private static boolean visible(Map<Long, Integer> chunks, AABB box, double distance, Frustum frustum) {
        if (distance > DISTANCE * DISTANCE || frustum != null && !frustum.isVisible(box)) return false;
        for (int x = (int) Math.floor(box.minX) >> 4; x <= (int) Math.floor(box.maxX) >> 4; x++) {
            for (int z = (int) Math.floor(box.minZ) >> 4; z <= (int) Math.floor(box.maxZ) >> 4; z++) {
                if (chunks.containsKey(ChunkPos.asLong(x, z))) return true;
            }
        }
        return false;
    }

    private static int light(net.minecraft.client.multiplayer.ClientLevel level, Vec3 point) {
        var pos = new BlockPos((int) Math.floor(point.x), (int) Math.floor(point.y), (int) Math.floor(point.z));
        return LevelRenderer.getLightColor(level, pos);
    }
}
