package com.fangsu.ui;

import com.fangsu.extraConfig.ConfigEntry;
import com.fangsu.extraConfig.ConfigWidget;
import com.fangsu.mappings.ComponentHelper;
import com.fangsu.utils.GraphicContext;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;

import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

public class ConfigScreen extends BasicConfigScreen {
    private final List<ConfigEntry<?>> configs;
    private final Screen parent;
    private final Map<ConfigWidget, FormRow> rows = new IdentityHashMap<>();
    private ConfigWidget lastRow;
    private Component hoveredDetail;
    private long hoveredSince;

    public ConfigScreen(Component title, List<ConfigEntry<?>> configs, Screen parent) {
        super(title);
        this.configs = configs;
        this.parent = parent;
    }

    public ConfigScreen(Component title, List<ConfigEntry<?>> configs) {
        this(title, configs, null);
    }

    @Override
    protected int preferredContentHeight() {
        return configs == null || configs.isEmpty() ? 0 : -1;
    }

    @Override
    protected void buildFixedWidgets() {
        closeButton = addFooterButton(0, parent == null ? 1 : 2,
                ComponentHelper.translatable("ui.fangsu.block.close_and_save"), button -> {
                    saveAll();
                    onClose();
                });
        if (parent != null) addFooterButton(1, 2, ComponentHelper.translatable("gui.back"), button -> onClose());
    }

    @Override
    protected void buildScrollableContent(ContentLayout layout) {
        rows.clear();
        lastRow = null;
        hoveredDetail = null;
        if (configs == null || configs.isEmpty()) return;

        boolean stacked = layout.contentWidth < 240;
        int fieldWidth = stacked ? layout.contentWidth : Mth.clamp(Math.round(layout.contentWidth * 0.6f), 100, 240);
        if (fieldWidth < 1) return;
        int labelWidth = stacked ? layout.contentWidth : layout.contentWidth - fieldWidth - 8;
        int fieldX = layout.areaRight - fieldWidth;
        int y = layout.y;

        for (ConfigEntry<?> entry : configs) {
            entry.setChangeListener(changed -> {
                if (changed.isSaveOnChange()) {
                    changed.save(null);
                    requestRebuild();
                }
            });
            if (!entry.isVisible()) continue;

            List<FormattedCharSequence> label = font.split(entry.title, labelWidth);
            boolean truncated = label.size() > 2;
            if (truncated) {
                label = font.split(entry.title, Math.max(1, labelWidth - font.width("…"))).subList(0, 2);
            }
            int labelHeight = stacked ? label.size() * 10 + 2 : 0;
            ConfigWidget widget = entry.createFormWidget(fieldX, y + labelHeight, fieldWidth).asFormRow(labelHeight);
            rows.put(widget, new FormRow(entry.title, label, truncated, labelHeight, layout.areaLeft, layout.areaRight, fieldX));
            addRenderableWidget(widget);
            addEntry(widget, y, entry);
            lastRow = widget;
            y += widget.getHeight() + 4;
        }
    }

    @Override
    protected void renderPanelBackground(GraphicContext g) {
        super.renderPanelBackground(g);
        if (rows.isEmpty()) {
            Component text = ComponentHelper.translatable("ui.fangsu.common.config_empty");
            g.drawCenteredString(font, ConfigScreenFrame.fit(font, text, getContentRight() - getContentLeft() - 8),
                    width / 2, (getContentTop() + getContentBottom() - 8) / 2, ConfigScreenFrame.HINT_COLOR);
        }
    }

    @Override
    protected void renderScrollableEntry(GraphicContext g, AbstractWidget widget, int y, int mouseX, int mouseY, float delta) {
        ConfigWidget form = (ConfigWidget) widget;
        FormRow row = rows.get(form);
        AbstractWidget control = form.focusedControl();
        boolean focused = getFocused() == form && control != null && control.active;
        boolean hover = !isDraggingScrollbar() && insideViewport(mouseX, mouseY)
                && mouseX >= row.left() && mouseX < row.right() && mouseY >= y && mouseY < y + form.getHeight();
        int endY = y + form.getHeight();
        if (focused || hover) {
            g.fill(row.left() - 4, y - 1, row.right() + 2, endY + 1,
                    focused ? ConfigScreenFrame.FOCUS_ROW : ConfigScreenFrame.ROW_HOVER);
        }
        if (focused) g.fill(row.left() - 4, y - 1, row.left() - 2, endY + 1, ConfigScreenFrame.ACCENT);
        if (form != lastRow) {
            g.fill(row.left(), endY + 2, row.right(), endY + 3, ConfigScreenFrame.ROW_LINE);
        }

        int labelY = row.labelHeight() == 0 ? y + Math.max(0, (20 - (row.label().size() * 10 - 2)) / 2) : y;
        int color = form.active ? ConfigScreenFrame.LABEL_COLOR : ConfigScreenFrame.DISABLED_COLOR;
        for (FormattedCharSequence line : row.label()) {
            g.drawString(font, line, row.left(), labelY, color, false);
            labelY += 10;
        }
        if (row.truncated()) {
            int lastWidth = font.width(row.label().get(row.label().size() - 1));
            g.drawString(font, "…", row.left() + lastWidth, labelY - 10, color, false);
        }
        form.render(g.asMinecraft(), mouseX, mouseY, delta);
        if (focused) drawFocus(g, control);
    }

    @Override
    protected void renderContentTooltip(GraphicContext g, int mouseX, int mouseY) {
        Component detail = hoverDetail(mouseX, mouseY);
        long now = Util.getMillis();
        if (!Objects.equals(detail, hoveredDetail)) {
            hoveredSince = now;
            hoveredDetail = detail;
        }
        if (detail != null && now - hoveredSince >= 400) drawTooltip(g, detail, mouseX, mouseY);
    }

    private Component hoverDetail(int mouseX, int mouseY) {
        if (!insideViewport(mouseX, mouseY) || isDraggingScrollbar()) return null;
        for (var pair : rows.entrySet()) {
            FormRow row = pair.getValue();
            ConfigWidget widget = pair.getKey();
            int y = widgetY(widget);
            if (mouseX < row.left() || mouseX >= row.right() || mouseY < y || mouseY >= y + widget.getHeight()) continue;

            boolean overLabel = row.labelHeight() == 0 ? mouseX < row.fieldX() : mouseY < y + row.labelHeight();
            if (row.truncated() && overLabel) return row.title();
            AbstractWidget control = widget.controlAt(mouseX, mouseY);
            if (control instanceof EditBox input && font.width(input.getValue()) > input.getWidth() - 8) {
                return ComponentHelper.literal(input.getValue());
            }
            if (control instanceof Button button && font.width(button.getMessage()) > button.getWidth() - 8) {
                return button.getMessage();
            }
        }
        return null;
    }

    @Override
    public void onClose() {
        Minecraft.getInstance().setScreen(parent);
    }

    private void saveAll() {
        if (configs == null) return;
        for (ConfigEntry<?> entry : configs) entry.save(null);
    }

    private record FormRow(Component title, List<FormattedCharSequence> label, boolean truncated, int labelHeight,
                           int left, int right, int fieldX) {}
}
