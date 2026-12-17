package com.fangsu.ui;

import com.fangsu.announcements.ui.AnnouncementCenterScreen;
import com.fangsu.announcements.ui.AudioLibraryScreen;
import com.fangsu.announcements.ui.TtsProviderScreen;
import com.fangsu.extraConfig.ConfigEntry;
import com.fangsu.extraConfig.ConfigGroup;
import com.fangsu.extraConfig.ConfigSpec;
import com.fangsu.extraConfig.RunnableConfig;
import com.fangsu.mappings.ComponentHelper;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;

import java.nio.file.Path;
import java.util.List;
import java.util.function.Supplier;

/** 配置首页只负责导航，各页保留自己的草稿和保存按钮。 */
public final class FangSuConfigScreen extends ConfigScreen {
    public FangSuConfigScreen(Screen parent) {
        super(ComponentHelper.translatable("ui.fangsu.config.title"), List.of(), parent);
        setConfigPages(List.of(ComponentHelper.translatable("ui.fangsu.config.tab_general"),
                ComponentHelper.translatable("ui.fangsu.config.tab_announcements")), this::menuEntries);
    }

    @Override
    protected int preferredContentHeight() {
        return 110;
    }

    @Override
    protected void buildFixedWidgets() {
        addFooterButton(0, 2, ComponentHelper.translatable("ui.fangsu.ann.import_home"),
                button -> AudioLibraryScreen.chooseImport(this));
        closeButton = addFooterButton(1, 2, ComponentHelper.translatable("gui.back"), button -> onClose());
    }

    @Override
    public void onFilesDrop(List<Path> paths) {
        AudioLibraryScreen.importDropped(this, paths);
    }

    private List<ConfigEntry<?>> menuEntries(int tab) {
        if (tab == 0) {
            return List.of(link("ui.fangsu.menu.rendering", "ui.fangsu.menu.rendering_hint",
                    () -> new RenderingConfigScreen(this)));
        }
        return List.of(new ConfigGroup(ComponentHelper.empty(), List.of(
                link("ui.fangsu.ann.title", "ui.fangsu.menu.announcements_hint", () -> new AnnouncementCenterScreen(this)),
                link("ui.fangsu.ann.library_title", "ui.fangsu.ann.library_card_hint", () -> new AudioLibraryScreen(this)),
                link("ui.fangsu.menu.provider", "ui.fangsu.menu.provider_card_hint", () -> new TtsProviderScreen(this))
        )));
    }

    private RunnableConfig link(String title, String hint, Supplier<Screen> destination) {
        return new RunnableConfig(ComponentHelper.translatable(hint), new ConfigSpec("runnable"),
                () -> Minecraft.getInstance().setScreen(destination.get()))
                .setButtonText(ComponentHelper.translatable(title));
    }
}
