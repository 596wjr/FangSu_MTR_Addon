package com.fangsu.ui;

import com.fangsu.blockEntities.FunctionalObjBlockEntity;
import com.fangsu.customItem.CustomItems;
import com.fangsu.customItem.ModelSelectInfo;
import com.fangsu.customItem.SubModelDispInfo;
import com.fangsu.customItem.SubModelMethodInfo;
import com.fangsu.extraConfig.ConfigEntry;
import com.fangsu.mappings.ComponentHelper;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

import java.util.List;

public class ObjBlockConfigScreen extends SidebarConfigScreen {
    private static final List<String> COLLISION_MODES = List.of("auto", "simple", "manual");
    private static final List<Double> COLLISION_STEPS = List.of(0.0, 0.25, 0.1, 0.05);

    private final FunctionalObjBlockEntity be;
    private float translateX, translateY, translateZ;
    private float rotateX, rotateY, rotateZ;
    private List<ConfigEntry<?>> configs = List.of();

    public ObjBlockConfigScreen(FunctionalObjBlockEntity be) {
        super(label("ui.fangsu.block.title"));
        this.be = be;
        if (be == null) return;
        translateX = be.translateX;
        translateY = be.translateY;
        translateZ = be.translateZ;
        rotateX = (float) Math.toDegrees(be.rotateX);
        rotateY = (float) Math.toDegrees(be.rotateY);
        rotateZ = (float) Math.toDegrees(be.rotateZ);
        loadConfigs();
    }

    private void loadConfigs() {
        List<ConfigEntry<?>> rows = be.getConfigs();
        configs = rows == null ? List.of() : rows;
        for (ConfigEntry<?> config : configs) config.load(be);
    }

    @Override
    protected void buildSidebar() {
        if (be == null) {
            hint(label("ui.fangsu.sidebar.unavailable"));
            return;
        }
        buildModels();
        section("transform", label("ui.fangsu.sidebar.transform"), label("ui.fangsu.sidebar.transform"));
        number(label("ui.fangsu.block.transX"), -1, 1, 0.0625f, blockUnit(), "", false,
                value -> translateX = value, () -> translateX, this::sendToServer);
        number(label("ui.fangsu.block.transY"), -1, 1, 0.0625f, blockUnit(), "", false,
                value -> translateY = value, () -> translateY, this::sendToServer);
        number(label("ui.fangsu.block.transZ"), -1, 1, 0.0625f, blockUnit(), "", false,
                value -> translateZ = value, () -> translateZ, this::sendToServer);
        space(4);
        number(label("ui.fangsu.block.rotX"), -180, 180, 5, "°", "", false,
                value -> rotateX = value, () -> rotateX, this::sendToServer);
        number(label("ui.fangsu.block.rotY"), -180, 180, 5, "°", "", false,
                value -> rotateY = value, () -> rotateY, this::sendToServer);
        number(label("ui.fangsu.block.rotZ"), -180, 180, 5, "°", "", false,
                value -> rotateZ = value, () -> rotateZ, this::sendToServer);

        buildCollision();
        buildExtraConfigs();
    }

    private void buildModels() {
        var models = CustomItems.items.get(be.getMainModelKey());
        List<SubModelDispInfo> subModels = be.getSubModelInfos();
        if (models == null && (subModels == null || subModels.isEmpty())) return;
        section("model", label("ui.fangsu.sidebar.model"), label("ui.fangsu.sidebar.model"));
        if (models != null) {
            Component heading = label("ui.fangsu.sidebar.main_model");
            navigation(heading, modelValue(be.mainModel, models), () -> Minecraft.getInstance().setScreen(new ModelSelectScreen(
                    heading, be, models, target -> target.mainModel, (target, value) -> target.mainModel = value,
                    this, () -> {
                        be.setDefaultSubModel();
                        modelChanged();
                    })));
        }
        if (subModels == null) return;
        for (SubModelDispInfo info : subModels) {
            if (info instanceof SubModelMethodInfo method) {
                action(info.name(), true, false, () -> method.getAction().run());
            } else {
                navigation(info.name(), modelValue(info.initialGetter().apply(be), info.infos()),
                        () -> Minecraft.getInstance().setScreen(new ModelSelectScreen(
                                info.name(), be, info.infos(), info.initialGetter(), info.setter(), this, this::modelChanged)));
            }
        }
    }

    private void modelChanged() {
        be.afterChangeModel();
        loadConfigs();
    }

    private static Component modelValue(String value, List<ModelSelectInfo> models) {
        if (value == null || value.isEmpty()) return label("ui.fangsu.sidebar.no_model");
        if (models != null) {
            for (ModelSelectInfo model : models) {
                if (value.equals(model.getContent())) return label(model.getText());
            }
        }
        return ComponentHelper.literal(value);
    }

    private void buildCollision() {
        section("collision", label("ui.fangsu.sidebar.collision"), label("ui.fangsu.sidebar.collision"));
        segments(label("ui.fangsu.collision.mode"), List.of(label("ui.fangsu.sidebar.collision_auto"),
                label("ui.fangsu.sidebar.collision_simple"), label("ui.fangsu.sidebar.collision_manual")),
                COLLISION_MODES.indexOf(be.collisionMode()), index -> changeCollision(
                        FunctionalObjBlockEntity.COLLISION_MODE, COLLISION_MODES.get(index)));
        segments(label("ui.fangsu.collision.step"), List.of(label("ui.fangsu.sidebar.follow"),
                ComponentHelper.literal("0.25"), ComponentHelper.literal("0.1"), ComponentHelper.literal("0.05")),
                COLLISION_STEPS.indexOf(be.collisionStep()), index -> changeCollision(
                        FunctionalObjBlockEntity.COLLISION_STEP, Double.toString(COLLISION_STEPS.get(index))));
        action(label("ui.fangsu.collision.rebuild"), true, false, () -> {
            if ("simple".equals(be.collisionMode())) be.setExtraConfig(FunctionalObjBlockEntity.COLLISION_MODE, "manual");
            be.rebuildCollision();
            requestRebuild();
        });
        if ("simple".equals(be.collisionMode())) hint(label("ui.fangsu.sidebar.rebuild_to_manual"));
    }

    private void changeCollision(String field, String value) {
        be.setExtraConfig(field, value);
        be.sendUpdateC2S();
        requestRebuild();
    }

    private void buildExtraConfigs() {
        List<ConfigEntry<?>> visible = configs.stream().filter(ConfigEntry::isVisible).toList();
        if (visible.isEmpty()) return;
        section("extra", label("ui.fangsu.sidebar.extra"), label("ui.fangsu.block.extras"));
        List<ConfigEntry<?>> immediate = visible.stream().filter(ConfigEntry::isSaveOnChange).toList();
        List<ConfigEntry<?>> deferred = visible.stream().filter(entry -> !entry.isSaveOnChange()).toList();
        boolean mixed = !immediate.isEmpty() && !deferred.isEmpty();
        if (mixed) hint(label("ui.fangsu.sidebar.immediate"));
        configEntries(immediate, this::configChanged);
        if (mixed) hint(label("ui.fangsu.sidebar.on_close"));
        configEntries(deferred, this::configChanged);
    }

    private void configChanged(ConfigEntry<?> entry) {
        if (entry.isSaveOnChange()) {
            entry.save(be);
            be.sendUpdateC2S();
            requestRebuild();
        }
    }

    private void sendToServer() {
        if (be == null) return;
        be.translateX = translateX;
        be.translateY = translateY;
        be.translateZ = translateZ;
        be.rotateX = (float) Math.toRadians(rotateX);
        be.rotateY = (float) Math.toRadians(rotateY);
        be.rotateZ = (float) Math.toRadians(rotateZ);
        be.sendUpdateC2S();
    }

    @Override
    protected void saveSidebarAndExit() {
        onClose();
    }

    @Override
    public void onClose() {
        commitAllNumericFields();
        if (be != null) {
            for (ConfigEntry<?> config : configs) config.save(be);
            sendToServer();
        }
        super.onClose();
    }

    private static Component label(String key) {
        return ComponentHelper.translatable(key);
    }
}
