package com.fangsu.escalator.client;

import com.fangsu.Main;
import com.fangsu.MainClient;
import com.fangsu.escalator.EscalatorDefinition.Part;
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
    private static final double DISTANCE = 96;
    private static final double MOTION_DISTANCE = 40;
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

    private EscalatorRenderer() { }

    public static void clear() {
        LAYOUTS.values().forEach(Layout::release);
        LAYOUTS.clear();
        FAILED.clear();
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
        var dynamic = new BufferSourceProxy(buffers);
        Frustum frustum = ((PlatformFrustumAccessor) client.levelRenderer).fangsu$platformFrustum();
        Vec3 cameraPos = camera.getPosition();
        int uploads = UPLOADS_PER_FRAME;
        for (var instance : EscalatorClient.visible()) {
            UUID id = instance.definition().id();
            if (FAILED.contains(id) || !near(instance.chunks(), cameraPos)) continue;
            try {
                var path = instance.path();
                Layout layout = LAYOUTS.computeIfAbsent(id, unused -> layout(instance));
                if (layout == null) continue;
                Matrix4f matrix = new Matrix4f(pose.last().pose()).copy();
                Vec3 offset = layout.origin().subtract(cameraPos);
                matrix.translate((float) offset.x, (float) offset.y, (float) offset.z);
                var settings = instance.definition().settings();
                var style = settings.style();
                boolean stopped = settings.motion().sign == 0;
                boolean animate = false;
                if (!stopped) {
                    for (Segment section : layout.sections()) {
                        if (section.bounds.getCenter().distanceToSqr(cameraPos) <= MOTION_DISTANCE * MOTION_DISTANCE) {
                            animate = true;
                            break;
                        }
                    }
                }
                boolean trim = style.verticalSections() && style.parts().containsKey(Part.RAMP);
                double phase = instance.definition().phase(level.getGameTime() + partialTick);
                for (Segment section : layout.sections()) {
                    Vec3 center = section.bounds.getCenter();
                    double distance = center.distanceToSqr(cameraPos);
                    if (distance > (DISTANCE + 8) * (DISTANCE + 8)) {
                        if (section.built || section.pending != null) section.release();
                        continue;
                    }
                    if (!visible(instance.chunks(), section.bounds, distance, frustum)) continue;
                    int light = light(level, center);
                    if (!section.built && section.pending == null) {
                        section.pending = meshAsync(() -> buildSection(layout, section, path, phase, style.integratedEnds(), trim, stopped));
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
                    if (!animate) {
                        if (!section.distantBuilt && section.pendingDistant == null) {
                            section.pendingDistant = meshAsync(() -> {
                                RawModel model = new RawModel();
                                appendMotion(model, layout, section, path, instance.definition().phaseOffset(), style.integratedEnds(), trim);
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
                    } else {
                        RawModel moving = new RawModel();
                        appendMotion(moving, layout, section, path, phase, style.integratedEnds(), trim);
                        moving.writeBlazeBuffer(dynamic, matrix, light, MainClient.drawContext);
                    }
                }
            } catch (RuntimeException error) {
                remove(id);
                if (FAILED.add(id)) Main.LOGGER.warn("[FangSu] Could not render escalator {}", id, error);
            }
        }
        dynamic.commit();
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
        int tilesPerSection = Math.max(1, (int) (8 / body.length()));
        double span = tilesPerSection * body.length();
        var tread = templates.get(Part.STEP);
        if (path.isRamp()) tread = templates.containsKey(Part.RAMP) ? templates.get(Part.RAMP) : EscalatorMeshBuilder.ramp(tread);
        List<EscalatorMeshBuilder.Template> moving = new ArrayList<>();
        moving.add(tread);
        if (templates.containsKey(Part.HANDRAIL)) moving.add(templates.get(Part.HANDRAIL));
        double overlap = moving.stream().mapToDouble(EscalatorMeshBuilder.Template::length).max().orElse(0);
        for (double base = from; base < to; base += span) {
            double end = Math.min(to, base + span);
            sections.add(new Segment(base, end, bounds(path, base, Math.min(to, end + overlap), radius), null));
        }
        for (Part part : ENDS) {
            var template = templates.get(part);
            if (template == null) continue;
            double d = part == Part.START ? 0 : path.length();
            double extent = template.length();
            sections.add(new Segment(d, d, bounds(path, d - extent, d + extent, radius), template));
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
        return box.minmax(new AABB(end, end)).inflate(radius + 4, 4, radius + 4);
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
