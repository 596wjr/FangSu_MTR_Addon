package com.fangsu.escalator.client;

import com.fangsu.Main;
import com.fangsu.MainClient;
import com.fangsu.escalator.EscalatorDefinition.Box;
import com.fangsu.escalator.EscalatorDefinition.Module;
import com.fangsu.escalator.EscalatorDefinition.Part;
import com.fangsu.escalator.EscalatorDefinition.Style;
import com.fangsu.render.sowcerext.model.RawModel;
import com.fangsu.utils.ResourceUtil;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

final class EscalatorStyleRegistry {
    private static final Map<ResourceLocation, Style> STYLES = new LinkedHashMap<>();
    private static final Map<Style, Map<Part, EscalatorMeshBuilder.Template>> TEMPLATES =
            new LinkedHashMap<>(64, 0.75F, true) {
                @Override protected boolean removeEldestEntry(Map.Entry<Style, Map<Part, EscalatorMeshBuilder.Template>> eldest) {
                    return size() > 64;
                }
            };
    private static ResourceManager resources;

    private EscalatorStyleRegistry() { }

    static void reload(ResourceManager manager) {
        resources = manager;
        STYLES.clear();
        TEMPLATES.clear();
        manager.getNamespaces().stream().sorted().forEach(namespace -> {
            for (ResourceLocation file : ResourceUtil.listResources(namespace, "escalator", List.of(".json"))) {
                try {
                    var root = ResourceUtil.loadAsJSON(file);
                    if (!root.isJsonObject() || !root.getAsJsonObject().has("content")) continue;
                    for (JsonElement element : root.getAsJsonObject().getAsJsonArray("content")) {
                        try {
                            var style = parse(file, element.getAsJsonObject());
                            STYLES.put(style.id(), style);
                        } catch (RuntimeException error) {
                            Main.LOGGER.warn("[FangSu] Invalid escalator style in {}", file, error);
                        }
                    }
                } catch (RuntimeException error) {
                    Main.LOGGER.warn("[FangSu] Could not read escalator catalog {}", file, error);
                }
            }
        });
    }

    static List<Style> styles() { return List.copyOf(STYLES.values()); }

    private static Style parse(ResourceLocation file, JsonObject json) {
        Map<Part, Module> parts = new EnumMap<>(Part.class);
        var modules = json.getAsJsonObject("parts");
        for (Part key : Part.values()) {
            String field = key.name().toLowerCase(Locale.ROOT);
            if (!modules.has(field)) continue;
            var module = modules.getAsJsonObject(field);
            List<Box> boxes = new ArrayList<>();
            if (module.has("collision")) {
                for (var element : module.getAsJsonArray("collision")) {
                    var a = element.getAsJsonArray();
                    if (a.size() != 6) throw new IllegalArgumentException("collision box has six coordinates");
                    boxes.add(new Box(a.get(0).getAsDouble(), a.get(1).getAsDouble(), a.get(2).getAsDouble(),
                            a.get(3).getAsDouble(), a.get(4).getAsDouble(), a.get(5).getAsDouble()));
                }
            }
            parts.put(key, new Module(module.get("group").getAsString(), module.get("length").getAsDouble(), boxes));
        }
        return new Style(id(file, json.get("id").getAsString()), id(file, json.get("model").getAsString()),
                json.get("name").getAsString(), json.get("width").getAsDouble(),
                json.has("offset") ? json.get("offset").getAsDouble() : 0,
                json.has("speed") ? json.get("speed").getAsDouble() : 1,
                json.has("integratedEnds") && json.get("integratedEnds").getAsBoolean(), parts);
    }

    private static ResourceLocation id(ResourceLocation file, String value) {
        return value.contains(":") ? new ResourceLocation(value) : new ResourceLocation(file.getNamespace(), value);
    }

    static Map<Part, EscalatorMeshBuilder.Template> templates(Style style) {
        return TEMPLATES.computeIfAbsent(style, EscalatorStyleRegistry::load);
    }

    private static Map<Part, EscalatorMeshBuilder.Template> load(Style style) {
        Map<String, RawModel> models = Map.of();
        if (resources != null) {
            try {
                models = MainClient.modelManager.loadPartedRawModel(resources, style.model(), MainClient.atlasManager);
            } catch (Exception error) {
                Main.LOGGER.debug("[FangSu] Using collision geometry for missing escalator model {}", style.model(), error);
            }
        }
        Map<Part, EscalatorMeshBuilder.Template> loaded = new EnumMap<>(Part.class);
        for (var entry : style.parts().entrySet()) {
            RawModel model = models.get(entry.getValue().group());
            var module = entry.getValue();
            if (model != null && model.getFaceCount() > 0) {
                try {
                    var template = EscalatorMeshBuilder.template(model, entry.getKey(), module.length());
                    if (!template.triangles().isEmpty()) {
                        loaded.put(entry.getKey(), template);
                        continue;
                    }
                } catch (RuntimeException error) {
                    Main.LOGGER.warn("[FangSu] Invalid escalator group {} in {}", module.group(), style.model(), error);
                }
            }
            loaded.put(entry.getKey(), EscalatorMeshBuilder.template(
                    EscalatorMeshBuilder.fallback(module.boxes()), entry.getKey(), module.length()));
        }
        return Map.copyOf(loaded);
    }
}
