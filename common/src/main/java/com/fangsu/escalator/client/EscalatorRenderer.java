package com.fangsu.escalator.client;

import com.fangsu.Main;
import com.fangsu.MainClient;
import com.fangsu.escalator.EscalatorDefinition.Part;
import com.fangsu.escalator.EscalatorGeometry;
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

public final class EscalatorRenderer {
    private static final Map<UUID, Layout> LAYOUTS = new HashMap<>();
    private static final Set<UUID> FAILED = new HashSet<>();
    private static final double DISTANCE = 96;

    private static final class Segment {
        final RawModel model = new RawModel();
        final AABB bounds;
        ModelCluster cluster;

        Segment(AABB bounds) { this.bounds = bounds; }

        void release() {
            if (cluster != null) {
                cluster.close();
                cluster = null;
            }
        }
    }

    private record Layout(Vec3 origin, List<Segment> sections, Map<Part, EscalatorMeshBuilder.Template> templates) {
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
        var level = Minecraft.getInstance().level;
        if (level == null) return;
        var dynamic = new BufferSourceProxy(buffers);
        Vec3 cameraPos = camera.getPosition();
        for (var instance : EscalatorClient.visible()) {
            UUID id = instance.definition().id();
            if (FAILED.contains(id)) continue;
            try {
                var path = instance.path();
                Layout layout = LAYOUTS.computeIfAbsent(id, unused -> layout(instance));
                Matrix4f matrix = new Matrix4f(pose.last().pose()).copy();
                Vec3 offset = layout.origin().subtract(cameraPos);
                matrix.translate((float) offset.x, (float) offset.y, (float) offset.z);
                for (Segment section : layout.sections()) {
                    if (!visible(instance.chunks(), section.bounds, cameraPos)) {
                        section.release();
                        continue;
                    }
                    if (section.model.getFaceCount() == 0) continue;
                    if (section.cluster == null) section.cluster = MainClient.modelManager.uploadTransientVertArrays(section.model);
                    MainClient.drawScheduler.enqueue(section.cluster, matrix, light(level, section.bounds.getCenter()));
                }
                double phase = instance.definition().phase(level.getGameTime() + partialTick);
                var style = instance.definition().settings().style();
                double from = style.firstEndLength();
                double to = path.length() - style.lastEndLength();
                double radius = style.width() / 2 + 0.25;
                RawModel moving = new RawModel();
                for (Part part : List.of(Part.STEP, Part.HANDRAIL)) {
                    var template = layout.templates().get(part);
                    if (template == null) continue;
                    double pitch = template.length();
                    double first = from + phase - Math.floor(phase / pitch) * pitch - pitch;
                    for (double d = first; d < to; d += pitch) {
                        if (d + pitch <= from || !visible(instance.chunks(), bounds(path, d, d + pitch, radius), cameraPos)) continue;
                        EscalatorMeshBuilder.append(moving, template, path, layout.origin(), d, from, to, style.integratedEnds());
                    }
                }
                moving.writeBlazeBuffer(dynamic, matrix, light(level, path.sample(path.closest(cameraPos)).center()), MainClient.drawContext);
            } catch (RuntimeException error) {
                remove(id);
                if (FAILED.add(id)) Main.LOGGER.warn("[FangSu] Could not render escalator {}", id, error);
            }
        }
        dynamic.commit();
    }

    private static Layout layout(EscalatorClient.Visible instance) {
        var definition = instance.definition();
        Vec3 origin = Vec3.atLowerCornerOf(definition.start().pos());
        var templates = EscalatorStyleRegistry.templates(definition.settings().style());
        var path = instance.path();
        var style = definition.settings().style();
        double from = style.firstEndLength();
        double to = path.length() - style.lastEndLength();
        double radius = style.width() / 2 + 0.25;
        List<Segment> sections = new ArrayList<>();
        var body = templates.get(Part.BODY);
        int tilesPerSection = Math.max(1, (int) (8 / body.length()));
        double span = tilesPerSection * body.length();
        for (double base = from; base < to; base += span) {
            Segment section = new Segment(bounds(path, base, Math.min(to, base + span), radius));
            for (int i = 0; i < tilesPerSection; i++) {
                double d = base + i * body.length();
                if (d >= to) break;
                EscalatorMeshBuilder.append(section.model, body, path, origin, d, from, to, style.integratedEnds());
            }
            sections.add(section);
        }
        for (Part part : List.of(Part.START, Part.END)) {
            var template = templates.get(part);
            if (template == null) continue;
            double d = part == Part.START ? 0 : path.length();
            double extent = template.length();
            Segment section = new Segment(bounds(path, d - extent, d + extent, radius));
            EscalatorMeshBuilder.append(section.model, template, path, origin, d, 0, path.length(), style.integratedEnds());
            sections.add(section);
        }
        return new Layout(origin, List.copyOf(sections), templates);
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

    private static boolean visible(Map<Long, Integer> chunks, AABB box, Vec3 camera) {
        if (box.getCenter().distanceToSqr(camera) > DISTANCE * DISTANCE) return false;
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
