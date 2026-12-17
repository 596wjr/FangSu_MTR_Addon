package com.fangsu.escalator.client;

import com.fangsu.Main;
import com.fangsu.MainClient;
import com.fangsu.escalator.EscalatorDefinition.Module;
import com.fangsu.escalator.EscalatorStyleJson;
import com.fangsu.escalator.EscalatorDefinition.Part;
import com.fangsu.escalator.EscalatorDefinition.Style;
import com.fangsu.render.sowcerext.model.RawModel;
import com.fangsu.render.sowcerext.reuse.AtlasManager;
import com.fangsu.utils.ResourceUtil;
import com.google.gson.JsonElement;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;

import javax.imageio.ImageIO;
import java.io.IOException;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;

final class EscalatorStyleRegistry {
    private record TemplateKey(ResourceLocation model, boolean flip, Map<Part, Module> parts) { }

    private static final Map<ResourceLocation, Style> STYLES = new LinkedHashMap<>();
    private static final Map<TemplateKey, CompletableFuture<Map<Part, EscalatorMeshBuilder.Template>>> TEMPLATES =
            new LinkedHashMap<>(64, 0.75F, true) {
                @Override protected boolean removeEldestEntry(Map.Entry<TemplateKey, CompletableFuture<Map<Part, EscalatorMeshBuilder.Template>>> eldest) {
                    return size() > 64;
                }
            };
    private static final AtomicInteger LOADING = new AtomicInteger();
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
                            var style = EscalatorStyleJson.read(file, element.getAsJsonObject());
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

    static Map<Part, EscalatorMeshBuilder.Template> templates(Style style) {
        Style configured = STYLES.get(style.id());
        boolean flip = configured != null && configured.model().equals(style.model()) ? configured.flipV() : style.flipV();
        var key = new TemplateKey(style.model(), flip, style.parts());
        var task = TEMPLATES.get(key);
        if (task == null) {
            if (LOADING.get() >= 2) return null;
            ResourceManager manager = resources;
            AtlasManager atlas = null;
            if (!flip) {
                atlas = new AtlasManager();
                atlas.sprites.putAll(MainClient.atlasManager.sprites);
                atlas.noAtlasList.addAll(MainClient.atlasManager.noAtlasList);
            }
            AtlasManager capturedAtlas = atlas;
            LOADING.incrementAndGet();
            task = CompletableFuture.supplyAsync(() -> load(key, manager, capturedAtlas), net.minecraft.Util.backgroundExecutor())
                    .whenComplete((models, error) -> LOADING.decrementAndGet());
            TEMPLATES.put(key, task);
        }
        return task.getNow(null);
    }

    private static Map<Part, EscalatorMeshBuilder.Template> load(TemplateKey style, ResourceManager manager, AtlasManager atlas) {
        Map<String, RawModel> models = Map.of();
        if (manager != null) {
            try {
                // 翻转必须使用贴图自身坐标，不能翻转已合入图集的 UV。
                models = MainClient.modelManager.loadPartedRawModel(manager, style.model(), atlas);
                if (style.flip()) models.values().forEach(model -> model.applyUVMirror(false, true));
            } catch (Exception error) {
                Main.LOGGER.debug("[FangSu] Using collision geometry for missing escalator model {}", style.model(), error);
            }
        }
        boolean cutoutGlass = !models.isEmpty() && binaryGlass(manager);
        Map<Part, EscalatorMeshBuilder.Template> loaded = new EnumMap<>(Part.class);
        for (var entry : style.parts().entrySet()) {
            RawModel model = models.get(entry.getValue().group());
            var module = entry.getValue();
            if (model != null && model.getFaceCount() > 0) {
                try {
                    var template = EscalatorMeshBuilder.template(model, entry.getKey(), module.length(), cutoutGlass);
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

    static boolean binaryGlass(ResourceManager manager) {
        //#if MC_VERSION >= 11900
        try (var stream = manager.open(EscalatorMeshBuilder.VANILLA_GLASS)) {
        //#else
        //$$ try (var stream = manager.getResource(EscalatorMeshBuilder.VANILLA_GLASS).getInputStream()) {
        //#endif
            var image = ImageIO.read(stream);
            if (image == null) return false;
            for (int y = 0; y < image.getHeight(); y++) {
                for (int x = 0; x < image.getWidth(); x++) {
                    int alpha = image.getRGB(x, y) >>> 24;
                    if (alpha != 0 && alpha != 255) return false;
                }
            }
            return true;
        } catch (IOException | RuntimeException ignored) {
            return false;
        }
    }
}
