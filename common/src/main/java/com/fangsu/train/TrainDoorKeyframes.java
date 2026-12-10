package com.fangsu.train;

import com.fangsu.Main;
import com.fangsu.render.sowcer.math.Matrix4f;
import com.fangsu.render.sowcerext.model.RawModel;
import com.fangsu.render.sowcerext.model.animation.AnimatedBlockbenchModel;
import com.fangsu.render.sowcerext.model.animation.AnimationClip;
import com.fangsu.render.sowcerext.model.loader.AnimatedBlockbenchModelLoader;
import com.google.gson.JsonObject;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;

import java.util.LinkedHashSet;
import java.util.Set;

public record TrainDoorKeyframes(AnimatedBlockbenchModel model, AnimationClip open, AnimationClip close) {
    public static final String LEGACY_ENABLED = "use_keyframe_door_animation";
    public static final String LEGACY_LEFT = "door_left_open_animation";
    public static final String LEGACY_RIGHT = "door_right_open_animation";
    public static final String LEGACY_LEFT_CLOSE = "door_left_close_animation";
    public static final String LEGACY_RIGHT_CLOSE = "door_right_close_animation";

    public record Clips(String open, String close) {
        public static final Clips NONE = new Clips("", "");

        public boolean isEmpty() {
            return open.isEmpty() && close.isEmpty();
        }
    }

    public static Set<String> groups(JsonObject tree, Clips clips) {
        Set<String> groups = groups(tree, clips.open());
        if (!clips.open().equals(clips.close())) groups.addAll(groups(tree, clips.close()));
        return groups;
    }

    private static Set<String> groups(JsonObject tree, String clipName) {
        Set<String> result = new LinkedHashSet<>();
        if (clipName.isEmpty() || !tree.has("animations") || !tree.get("animations").isJsonArray()) return result;
        for (var entry : tree.getAsJsonArray("animations")) {
            if (!entry.isJsonObject()) continue;
            JsonObject clip = entry.getAsJsonObject();
            if (!clipName.equals(string(clip, "name")) || !clip.has("animators") || !clip.get("animators").isJsonObject()) continue;
            var targets = clip.getAsJsonObject("animators").keySet();
            for (var root : tree.getAsJsonArray("outliner")) {
                JsonObject group = root.getAsJsonObject();
                if (targetsGroup(group, targets)) result.add(string(group, "name"));
            }
            break;
        }
        return result;
    }

    private static boolean targetsGroup(JsonObject group, Set<String> targets) {
        if (targets.contains(string(group, "uuid"))) return true;
        for (var child : group.getAsJsonArray("children")) {
            if (child.isJsonObject() && targetsGroup(child.getAsJsonObject(), targets)) return true;
        }
        return false;
    }

    private static String string(JsonObject object, String key) {
        var value = object.get(key);
        return value == null || !value.isJsonPrimitive() ? "" : value.getAsString();
    }

    public static TrainDoorKeyframes load(ResourceManager manager, ResourceLocation location, JsonObject tree,
                                          String group, Clips clips) {
        Set<String> names = new LinkedHashSet<>();
        if (!clips.open().isEmpty()) names.add(clips.open());
        if (!clips.close().isEmpty()) names.add(clips.close());
        if (names.isEmpty()) return null;
        try {
            var model = AnimatedBlockbenchModelLoader.loadTrainDoor(manager, location, tree, group, names);
            if (model.nodes().stream().noneMatch(node -> node.geometry() != null)) {
                throw new IllegalArgumentException("Door group has no geometry");
            }
            return new TrainDoorKeyframes(model, model.findClip(clips.open()), model.findClip(clips.close()));
        } catch (RuntimeException exception) {
            Main.LOGGER.warn("列车模型 {} 的车门组 {} 无法使用关键帧 {}，沿用原版车门动画：{}",
                    location, group, names, exception.getMessage());
            return null;
        }
    }

    public Matrix4f[] pose(double openness, boolean opening) {
        if (open != null && (opening || close == null)) {
            return model.samplePose(open, openness * open.length(), AnimationClip.Wrap.CLAMP);
        }
        return model.samplePose(close, (1 - openness) * close.length(), AnimationClip.Wrap.CLAMP);
    }

    public RawModel closedMesh() {
        Matrix4f[] pose = pose(0, false);
        RawModel closed = new RawModel();
        for (int i = 0; i < pose.length; i++) {
            RawModel mesh = model.nodes().get(i).geometry();
            if (mesh != null) closed.appendTransformed(mesh, pose[i], -1, 0);
        }
        return closed;
    }
}
