package com.fangsu.extraConfig;

import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/** 配置条目的纵向容器。空标题只组合条目，带标题时在通用配置表单中显示分组名。 */
public final class ConfigGroup extends ConfigEntry<Void> {
    private final List<ConfigEntry<?>> children;

    public ConfigGroup(Component title, List<? extends ConfigEntry<?>> children) {
        super(title, new ConfigSpec("group"), () -> null, value -> {});
        this.children = List.copyOf(children);
    }

    public List<ConfigEntry<?>> children() {
        return children;
    }

    @Override
    public boolean isVisible() {
        return super.isVisible() && children.stream().anyMatch(ConfigEntry::isVisible);
    }

    @Override
    public void setChangeListener(Consumer<ConfigEntry<?>> listener) {
        for (ConfigEntry<?> child : children) child.setChangeListener(listener);
    }

    @Override
    public void load(Object owner) {
        for (ConfigEntry<?> child : children) child.load(owner);
    }

    @Override
    public void save(Object owner) {
        for (ConfigEntry<?> child : children) child.save(owner);
    }

    @Override
    public ConfigWidget createWidget(int x, int y, int labelWidth, int fieldWidth) {
        List<ConfigWidget> widgets = new ArrayList<>();
        int nextY = y;
        for (ConfigEntry<?> child : children) {
            if (!child.isVisible()) continue;
            ConfigWidget widget = child.createWidget(x, nextY, labelWidth, fieldWidth);
            widgets.add(widget);
            nextY += widget.getHeight() + 4;
        }
        return new ConfigWidget(x, y, labelWidth + fieldWidth, Math.max(0, nextY - y - 4), 0,
                title, widgets.toArray(ConfigWidget[]::new)).asFormRow(0);
    }
}
