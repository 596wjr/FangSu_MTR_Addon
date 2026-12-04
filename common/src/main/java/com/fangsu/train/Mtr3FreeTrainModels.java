package com.fangsu.train;

import com.fangsu.Main;
import com.fangsu.render.sowcer.math.Matrix4f;
import com.fangsu.render.sowcerext.model.RawMesh;
import com.fangsu.render.sowcerext.model.RawModel;
import com.fangsu.render.sowcerext.model.Vertex;
import com.fangsu.render.sowcerext.model.loader.TrainBlockbenchModel;
import com.google.gson.JsonObject;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import mtr.mappings.ModelDataWrapper;
import mtr.mappings.ModelMapper;
import mtr.mappings.UtilitiesClient;
import mtr.model.ModelTrainBase;
import mtr.render.MoreRenderLayers;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;

public final class Mtr3FreeTrainModels {
    private static final ThreadLocal<Source> LOADING = new ThreadLocal<>();
    private static final ThreadLocal<DrawStage> DRAWING = new ThreadLocal<>();

    private Mtr3FreeTrainModels() {}

    public interface MeshOwner {
        void fangsu$enableFreeModel();
    }

    private record Source(ResourceManager manager, ResourceLocation location, JsonObject tree, Map<String, RawModel> meshes) {}
    private record Door(TrainDoorKeyframes animation, boolean left) {}
    public record Prepared(JsonObject properties, Map<String, Door> doors) {}

    public static void read(ResourceManager manager, String path, JsonObject json, Consumer<JsonObject> callback) {
        boolean free = TrainBlockbenchModel.isFree(json);
        if (!free && !json.has("animations")) {
            callback.accept(TrainBlockbenchModel.isModern(json) ? TrainBlockbenchModel.groupTree(json) : json);
            return;
        }
        boolean modern = TrainBlockbenchModel.isModern(json);
        JsonObject tree = free || modern ? TrainBlockbenchModel.groupTree(json) : json;
        ResourceLocation location = new ResourceLocation(path);
        Map<String, RawModel> meshes = free ? TrainBlockbenchModel.loadGroups(manager, location, tree) : Map.of();
        if (free && meshes.isEmpty()) throw new IllegalArgumentException("Empty free train model: " + path);
        Source previous = LOADING.get();
        LOADING.set(new Source(manager, location, tree, meshes));
        try {
            callback.accept(free ? TrainBlockbenchModel.cubes(tree) : tree);
        } finally {
            if (previous == null) LOADING.remove();
            else LOADING.set(previous);
        }
    }

    public static Prepared prepare(JsonObject properties, JsonObject trainConfig) {
        Source source = LOADING.get();
        var enabled = trainConfig.get(TrainDoorKeyframes.LEGACY_ENABLED);
        if (source == null || enabled == null || !enabled.isJsonPrimitive() || !enabled.getAsBoolean()) {
            return new Prepared(properties, Map.of());
        }
        var left = new TrainDoorKeyframes.Clips(string(trainConfig, TrainDoorKeyframes.LEGACY_LEFT),
                string(trainConfig, TrainDoorKeyframes.LEGACY_LEFT_CLOSE));
        var right = new TrainDoorKeyframes.Clips(string(trainConfig, TrainDoorKeyframes.LEGACY_RIGHT),
                string(trainConfig, TrainDoorKeyframes.LEGACY_RIGHT_CLOSE));
        JsonObject tree = TrainBlockbenchModel.groupTree(source.tree());
        var leftGroups = TrainDoorKeyframes.groups(tree, left);
        var rightGroups = TrainDoorKeyframes.groups(tree, right);
        if (!left.isEmpty() && leftGroups.isEmpty()) Main.LOGGER.warn("列车模型 {} 的左门片段 {} 没有匹配的模型组", source.location(), left);
        if (!right.isEmpty() && rightGroups.isEmpty()) Main.LOGGER.warn("列车模型 {} 的右门片段 {} 没有匹配的模型组", source.location(), right);
        Map<String, Door> doors = new LinkedHashMap<>();
        var groups = new LinkedHashSet<>(leftGroups);
        groups.addAll(rightGroups);
        for (String name : groups) {
            boolean isLeft = leftGroups.contains(name);
            if (isLeft && rightGroups.contains(name)) {
                String side = originalSide(properties, name);
                if (side.isEmpty()) {
                    Main.LOGGER.warn("列车模型 {} 的车门组 {} 同时属于左右动画，沿用原版车门动画", source.location(), name);
                    continue;
                }
                isLeft = "LEFT".equals(side);
            }
            TrainDoorKeyframes animation = TrainDoorKeyframes.load(source.manager(), source.location(), tree,
                    name, isLeft ? left : right);
            if (animation != null) doors.put(name, new Door(animation, isLeft));
        }
        if (doors.isEmpty()) return new Prepared(properties, Map.of());
        JsonObject result = properties.deepCopy();
        result.entrySet().forEach(entry -> {
            String category = entry.getKey();
            if ((!category.equals("parts") && !category.startsWith("parts_")) || !entry.getValue().isJsonArray()) return;
            entry.getValue().getAsJsonArray().forEach(element -> {
                if (!element.isJsonObject()) return;
                JsonObject part = element.getAsJsonObject();
                String name = string(part, category.equals("parts") ? "name" : "part_name");
                if (doors.containsKey(name)) {
                    part.addProperty("door_offset", "NONE");
                    part.remove("door_offset_x");
                    part.remove("door_offset_z");
                }
            });
        });
        return new Prepared(result, doors);
    }

    private static String originalSide(JsonObject properties, String name) {
        for (var entry : properties.entrySet()) {
            if (!entry.getKey().startsWith("parts") || !entry.getValue().isJsonArray()) continue;
            for (var element : entry.getValue().getAsJsonArray()) {
                if (!element.isJsonObject()) continue;
                JsonObject part = element.getAsJsonObject();
                if (!name.equals(string(part, "name")) && !name.equals(string(part, "part_name"))) continue;
                for (String key : List.of("door_offset", "door_offset_z", "door_offset_x")) {
                    String offset = string(part, key).toUpperCase(Locale.ROOT);
                    if (offset.startsWith("LEFT")) return "LEFT";
                    if (offset.startsWith("RIGHT")) return "RIGHT";
                }
            }
        }
        return "";
    }

    private static String string(JsonObject object, String key) {
        var value = object.get(key);
        return value == null || !value.isJsonPrimitive() ? "" : value.getAsString();
    }

    public static void install(ModelTrainBase model, Map<String, ModelMapper> parts, Prepared prepared) {
        Source source = LOADING.get();
        if (source == null) return;
        if (source.meshes().isEmpty() && prepared.doors().isEmpty()) return;
        ModelDataWrapper unused = new ModelDataWrapper(model, 16, 16);
        source.meshes().forEach((name, mesh) -> parts.put(name, new MeshPart(unused, mesh, null)));
        prepared.doors().forEach((name, door) -> parts.put(name, new MeshPart(unused, null, door)));
        ((MeshOwner) model).fangsu$enableFreeModel();
    }

    public static void renderStage(MultiBufferSource buffers, ResourceLocation texture, ModelTrainBase.RenderStage stage,
                                   boolean lightsOn, boolean opening, float left, float right, Runnable render) {
        DrawStage previous = DRAWING.get();
        DrawStage current = new DrawStage(texture, stage, lightsOn, opening, left, right, new LinkedHashMap<>());
        DRAWING.set(current);
        try {
            render.run();
            current.batches().forEach((layer, draws) -> {
                VertexConsumer vertices = buffers.getBuffer(layer);
                draws.forEach(draw -> draw.write(vertices));
            });
        } finally {
            if (previous == null) DRAWING.remove();
            else DRAWING.set(previous);
        }
    }

    private static final class MeshPart extends ModelMapper {
        private final RawModel mesh;
        private final Door door;

        MeshPart(ModelDataWrapper model, RawModel mesh, Door door) {
            super(model);
            this.mesh = mesh;
            this.door = door;
        }

        @Override
        public void render(PoseStack matrices, VertexConsumer vertices, float x, float y, float z, float rotateY, int light, int overlay) {
            DrawStage stage = DRAWING.get();
            if (stage == null) return;
            matrices.pushPose();
            matrices.translate(x / 16f, y / 16f, z / 16f);
            UtilitiesClient.rotateY(matrices, rotateY);
            PoseStack.Pose pose = matrices.last();
            matrices.popPose();
            if (door == null) {
                stage.add(mesh, pose, null, light, overlay);
            } else {
                boolean mirrored = Math.cos(rotateY) < 0;
                Matrix4f[] transforms = door.animation().pose(door.left() != mirrored ? stage.left() : stage.right(), stage.opening());
                for (int i = 0; i < transforms.length; i++) {
                    RawModel geometry = door.animation().model().nodes().get(i).geometry();
                    if (geometry != null) stage.add(geometry, pose, transforms[i], light, overlay);
                }
            }
        }
    }

    private record DrawStage(ResourceLocation texture, ModelTrainBase.RenderStage stage, boolean lightsOn, boolean opening, float left, float right,
                             Map<RenderType, List<Draw>> batches) {
        void add(RawModel model, PoseStack.Pose pose, Matrix4f transform, int light, int overlay) {
            for (RawMesh material : model.meshList.values()) {
                batches.computeIfAbsent(layer(material.materialProp.texture), ignored -> new ArrayList<>())
                        .add(new Draw(material, pose, transform, light, overlay));
            }
        }

        RenderType layer(ResourceLocation material) {
            ResourceLocation id = material == null ? texture : material;
            return switch (stage) {
                case EXTERIOR -> MoreRenderLayers.getExterior(id);
                case INTERIOR -> lightsOn ? MoreRenderLayers.getInterior(id) : MoreRenderLayers.getExterior(id);
                case INTERIOR_TRANSLUCENT -> lightsOn ? MoreRenderLayers.getInteriorTranslucent(id) : MoreRenderLayers.getExteriorTranslucent(id);
                case LIGHTS -> lightsOn ? MoreRenderLayers.getLight(id, false) : MoreRenderLayers.getExterior(id);
                case ALWAYS_ON_LIGHTS -> MoreRenderLayers.getLight(id, true);
            };
        }
    }

    private record Draw(RawMesh mesh, PoseStack.Pose pose, Matrix4f transform, int light, int overlay) {
        void write(VertexConsumer output) {
            // 原版列车渲染层以四边形为单位，每个三角形重复最后一个顶点。
            for (var face : mesh.faces) {
                for (int i = 0; i < 4; i++) {
                    Vertex vertex = mesh.vertices.get(face.vertices[Math.min(i, 2)]);
                    var position = transform == null ? vertex.position : transform.transform(vertex.position);
                    var normal = transform == null ? vertex.normal : transform.transform3(vertex.normal);
                    output.vertex(pose.pose(), -position.x(), -position.y(), position.z())
                            .color(255, 255, 255, 255).uv(vertex.u, 1 - vertex.v).overlayCoords(overlay).uv2(light)
                            .normal(pose.normal(), -normal.x(), -normal.y(), normal.z()).endVertex();
                }
            }
        }
    }
}
