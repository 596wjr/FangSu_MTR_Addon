package com.fangsu.render.sowcerext.model.loader;

import com.fangsu.render.sowcer.math.Matrix4f;
import com.fangsu.render.sowcerext.model.RawModel;
import com.fangsu.render.sowcerext.model.animation.AnimatedModel;
import com.fangsu.render.sowcerext.model.animation.AnimationClip.Vector;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/** 两个 MTR 版本共用的列车 BBModel 分组与静态几何。 */
public final class TrainBlockbenchModel {
    private TrainBlockbenchModel() {}

    public static boolean isFree(JsonObject model) {
        return "free".equals(string(object(model.get("meta")), "model_format"));
    }

    public static boolean isModern(JsonObject model) {
        return string(object(model.get("meta")), "format_version").startsWith("5.");
    }

    /** 把 5.x 的组属性和层级合并成 MTR3 可读的 outliner。自由模型也用此结构保留方块辅助组。 */
    public static JsonObject groupTree(JsonObject model) {
        Map<String, JsonObject> groups = index(array(model, "groups"));
        JsonArray source = array(model, "outliner");
        Map<String, JsonObject> outlines = index(source);
        JsonArray roots = new JsonArray();
        JsonArray loose = new JsonArray();
        Set<String> ancestors = new HashSet<>();
        for (JsonElement entry : source) {
            JsonElement node = expand(entry, groups, outlines, ancestors);
            if (node.isJsonObject()) roots.add(node);
            else loose.add(node);
        }
        if (source.size() == 0) {
            index(array(model, "elements")).keySet().forEach(loose::add);
        }
        if (loose.size() > 0) {
            Set<String> names = new HashSet<>();
            roots.forEach(root -> names.add(string(root.getAsJsonObject(), "name")));
            String name = "body";
            for (int i = 2; names.contains(name); i++) name = "body_" + i;
            JsonObject group = new JsonObject();
            group.addProperty("name", name);
            group.add("children", loose);
            roots.add(group);
        }
        JsonObject result = new JsonObject();
        model.entrySet().forEach(entry -> result.add(entry.getKey(), entry.getValue()));
        result.remove("groups");
        result.add("outliner", roots);
        return result;
    }

    /** 将网格元素交给方速，原版仍从方块元素提取显示面、地板等信息。 */
    public static JsonObject cubes(JsonObject model) {
        JsonObject result = new JsonObject();
        model.entrySet().forEach(entry -> result.add(entry.getKey(), entry.getValue()));
        Map<String, JsonObject> cubes = index(array(model, "elements"));
        cubes.values().removeIf(element -> {
            String type = string(element, "type");
            return !type.isEmpty() && !"cube".equals(type);
        });
        JsonArray elements = new JsonArray();
        cubes.values().forEach(elements::add);
        result.add("elements", elements);
        JsonArray roots = new JsonArray();
        for (JsonElement root : array(model, "outliner")) roots.add(keepCubes(root.getAsJsonObject(), cubes.keySet()));
        result.add("outliner", roots);
        if (!result.has("resolution")) {
            JsonObject resolution = new JsonObject();
            resolution.addProperty("width", 64);
            resolution.addProperty("height", 64);
            result.add("resolution", resolution);
        }
        return result;
    }

    /** 材质按面读取。每个顶层组对应车型配置中的一个部件名。 */
    public static Map<String, RawModel> loadGroups(ResourceManager manager, ResourceLocation location, JsonObject model) {
        BlockbenchModelLoader.Geometry geometry = BlockbenchModelLoader.geometry(manager, location, model, true);
        Map<String, JsonObject> elements = index(array(model, "elements"));
        Map<String, RawModel> parts = new LinkedHashMap<>();
        Matrix4f units = new Matrix4f();
        units.scale(1f / 16, 1f / 16, 1f / 16);
        for (JsonElement entry : array(model, "outliner")) {
            JsonObject group = entry.getAsJsonObject();
            String name = string(group, "name");
            RawModel part = new RawModel();
            appendGroup(part, group, units, elements, geometry);
            if (!part.meshList.isEmpty()) parts.computeIfAbsent(name, ignored -> new RawModel()).append(part);
        }
        for (RawModel part : parts.values()) {
            part.sourceLocation = location;
            part.generateNormals();
            part.distinct();
        }
        return parts;
    }

    private static JsonElement expand(JsonElement entry, Map<String, JsonObject> groups,
                                      Map<String, JsonObject> outlines, Set<String> ancestors) {
        JsonObject inline = entry.isJsonObject() ? entry.getAsJsonObject() : null;
        String id = inline == null ? entry.getAsString() : string(inline, "uuid");
        JsonObject definition = groups.get(id);
        JsonObject outline = inline == null ? outlines.get(id) : inline;
        if (definition == null && (outline == null || !outline.has("children"))) {
            return new JsonPrimitive(id);
        }
        if (!id.isEmpty() && !ancestors.add(id)) throw new IllegalArgumentException("Cyclic Blockbench group " + id);
        JsonObject result = new JsonObject();
        if (outline != null) outline.entrySet().forEach(field -> result.add(field.getKey(), field.getValue()));
        if (definition != null) definition.entrySet().forEach(field -> result.add(field.getKey(), field.getValue()));
        JsonArray children = new JsonArray();
        JsonObject parent = outline != null && outline.has("children") ? outline : definition;
        for (JsonElement child : array(parent, "children")) children.add(expand(child, groups, outlines, ancestors));
        result.add("children", children);
        ancestors.remove(id);
        return result;
    }

    private static JsonObject keepCubes(JsonObject group, Set<String> cubes) {
        JsonObject result = new JsonObject();
        group.entrySet().forEach(entry -> result.add(entry.getKey(), entry.getValue()));
        JsonArray children = new JsonArray();
        for (JsonElement child : array(group, "children")) {
            if (child.isJsonObject()) children.add(keepCubes(child.getAsJsonObject(), cubes));
            else if (cubes.contains(child.getAsString())) children.add(child);
        }
        result.add("children", children);
        return result;
    }

    private static void appendGroup(RawModel result, JsonObject group, Matrix4f parent,
                                    Map<String, JsonObject> elements, BlockbenchModelLoader.Geometry geometry) {
        Matrix4f pose = transform(parent, group);
        for (JsonElement child : array(group, "children")) {
            if (child.isJsonObject()) {
                appendGroup(result, child.getAsJsonObject(), pose, elements, geometry);
            } else {
                JsonObject element = elements.get(child.getAsString());
                if (element == null) continue;
                RawModel part = new RawModel();
                geometry.append(part, element, null);
                result.appendTransformed(part, transform(pose, element), -1, 0);
            }
        }
    }

    static Matrix4f transform(Matrix4f parent, JsonObject object) {
        Vector rotation = vector(object, "rotation");
        if (rotation.equals(Vector.ZERO)) return parent;
        Vector origin = vector(object, "origin");
        Matrix4f pose = parent.copy();
        pose.translate(origin.x(), origin.y(), origin.z());
        AnimatedModel.rotate(pose, rotation);
        pose.translate(-origin.x(), -origin.y(), -origin.z());
        return pose;
    }

    private static Vector vector(JsonObject object, String key) {
        JsonArray value = array(object, key);
        return value.size() < 3 ? Vector.ZERO : new Vector(value.get(0).getAsFloat(), value.get(1).getAsFloat(), value.get(2).getAsFloat());
    }

    private static Map<String, JsonObject> index(JsonArray entries) {
        Map<String, JsonObject> indexed = new LinkedHashMap<>();
        for (JsonElement entry : entries) {
            if (!entry.isJsonObject()) continue;
            JsonObject object = entry.getAsJsonObject();
            String id = string(object, "uuid");
            if (!id.isEmpty()) indexed.put(id, object);
        }
        return indexed;
    }

    private static JsonArray array(JsonObject object, String key) {
        JsonElement element = object == null ? null : object.get(key);
        return element != null && element.isJsonArray() ? element.getAsJsonArray() : new JsonArray();
    }

    private static JsonObject object(JsonElement value) {
        return value != null && value.isJsonObject() ? value.getAsJsonObject() : null;
    }

    private static String string(JsonObject object, String key) {
        JsonElement value = object == null ? null : object.get(key);
        return value != null && value.isJsonPrimitive() ? value.getAsString() : "";
    }
}
