package com.fangsu.escalator;

import com.fangsu.Main;
import com.fangsu.escalator.EscalatorDefinition.Box;
import com.fangsu.escalator.EscalatorDefinition.Module;
import com.fangsu.escalator.EscalatorDefinition.Part;
import com.fangsu.escalator.EscalatorDefinition.Settings;
import com.fangsu.escalator.EscalatorDefinition.Style;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.resources.ResourceLocation;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public final class EscalatorStyleJson {
    private static final ResourceLocation BUILTIN = new ResourceLocation("fangsu", "escalator/escalator_1.json");
    private static final ResourceLocation QUICK_DEFAULT = new ResourceLocation("fangsu", "escalator_2_glass");

    private EscalatorStyleJson() { }

    public static Style read(ResourceLocation file, JsonObject json) {
        Map<Part, Module> parts = new EnumMap<>(Part.class);
        var modules = json.getAsJsonObject("parts");
        for (Part part : Part.values()) {
            String key = part.name().toLowerCase(Locale.ROOT);
            if (!modules.has(key)) continue;
            var module = modules.getAsJsonObject(key);
            List<Box> boxes = new ArrayList<>();
            if (module.has("collision")) {
                for (var element : module.getAsJsonArray("collision")) {
                    var box = element.getAsJsonArray();
                    if (box.size() != 6) throw new IllegalArgumentException("collision box has six coordinates");
                    boxes.add(new Box(box.get(0).getAsDouble(), box.get(1).getAsDouble(), box.get(2).getAsDouble(),
                            box.get(3).getAsDouble(), box.get(4).getAsDouble(), box.get(5).getAsDouble()));
                }
            }
            parts.put(part, new Module(module.get("group").getAsString(), module.get("length").getAsDouble(), boxes));
        }
        ResourceLocation model = location(file, json.get("model").getAsString());
        return new Style(location(file, json.get("id").getAsString()), model, json.get("name").getAsString(),
                json.get("width").getAsDouble(), json.has("offset") ? json.get("offset").getAsDouble() : 0,
                json.has("speed") ? json.get("speed").getAsDouble() : 1,
                json.has("integratedEnds") && json.get("integratedEnds").getAsBoolean(),
                json.has("flipV") && json.get("flipV").getAsBoolean(),
                json.has("verticalSections") && json.get("verticalSections").getAsBoolean(),
                json.has("treadOnly") ? json.get("treadOnly").getAsBoolean() : Style.isStationModel(model),
                json.has("landingHeight") ? json.get("landingHeight").getAsDouble() : 0.125, parts);
    }

    private static ResourceLocation location(ResourceLocation file, String path) {
        return path.contains(":") ? new ResourceLocation(path) : new ResourceLocation(file.getNamespace(), path);
    }

    public static Settings quickDefault() {
        if (DefaultStyle.SETTINGS == null) throw new IllegalArgumentException("settings");
        return DefaultStyle.SETTINGS;
    }

    private static final class DefaultStyle {
        private static final Settings SETTINGS = load();

        private static Settings load() {
            try (var stream = EscalatorStyleJson.class.getResourceAsStream("/assets/fangsu/escalator/escalator_1.json")) {
                if (stream != null) {
                    var root = JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).getAsJsonObject();
                    for (JsonElement element : root.getAsJsonArray("content")) {
                        Style style = read(BUILTIN, element.getAsJsonObject());
                        if (QUICK_DEFAULT.equals(style.id())) {
                            double landing = EscalatorDefinition.DEFAULT_LANDING_LENGTH;
                            return new Settings(style, landing, landing, EscalatorDefinition.Motion.FORWARD);
                        }
                    }
                }
                Main.LOGGER.warn("[FangSu] Built-in escalator installation preset is missing");
            } catch (Exception error) {
                Main.LOGGER.warn("[FangSu] Could not load built-in escalator installation preset", error);
            }
            return null;
        }
    }
}
