package com.fangsu.ui;

import com.fangsu.mappings.ComponentHelper;
import com.fangsu.utils.GraphicContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;

import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

/** 支持搜索的配置选项列表，与通用表单共用面板和滚动条。 */
public final class ConfigChoiceScreen extends BasicConfigScreen {
    private static final int ROW_HEIGHT = 20;
    private static final int ROW_GAP = 4;
    private static final int SEARCH_HEIGHT = 28;

    public record Choice(String value, String label) { }

    private final Screen parent;
    private final List<Choice> choices;
    private final String current;
    private final Consumer<String> select;
    private String search = "";
    private int searchCursor;
    private Button selectedRow;

    public ConfigChoiceScreen(Screen parent, String title, List<Choice> choices, Consumer<String> select) {
        this(parent, title, choices, null, select);
    }

    public ConfigChoiceScreen(Screen parent, String title, List<Choice> choices, String current, Consumer<String> select) {
        super(ComponentHelper.translatable(title));
        this.parent = parent;
        this.choices = List.copyOf(choices);
        this.current = current;
        this.select = select;
    }

    @Override
    protected int preferredPanelWidth() {
        return 360;
    }

    @Override
    protected int preferredContentHeight() {
        return SEARCH_HEIGHT + Math.min(9, Math.max(1, choices.size())) * (ROW_HEIGHT + ROW_GAP);
    }

    @Override
    protected void buildFixedWidgets() {
        int left = getPanelLeft() + 18;
        int right = getPanelRight() - 20;
        int top = super.getContentTop() + 3;
        if (right > left && top + ROW_HEIGHT < getContentBottom()) {
            EditBox filter = new EditBox(font, left, top, right - left, ROW_HEIGHT,
                    ComponentHelper.translatable("ui.fangsu.menu.search"));
            filter.setValue(search);
            filter.setCursorPosition(searchCursor);
            filter.setResponder(value -> {
                searchCursor = filter.getCursorPosition();
                search = value;
                scrollOffset = 0;
                requestRebuild();
            });
            addRenderableWidget(filter);
            fixedWidgets.add(filter);
            setFocused(filter);
            //#if MC_VERSION >= 11904
            filter.setFocused(true);
            //#else
            //$$ filter.setFocus(true);
            //#endif
        }
        closeButton = addFooterButton(0, 1, ComponentHelper.translatable("gui.back"), button -> onClose());
    }

    @Override
    protected int getContentTop() {
        return Math.min(super.getContentTop() + SEARCH_HEIGHT, getContentBottom());
    }

    @Override
    protected void buildScrollableContent(ContentLayout layout) {
        selectedRow = null;
        int y = getContentTop() + 3;
        if (layout.contentWidth <= 0) return;
        String query = search.toLowerCase(Locale.ROOT);
        for (Choice choice : choices) {
            if (!(choice.label() + " " + choice.value()).toLowerCase(Locale.ROOT).contains(query)) continue;
            var label = ConfigScreenFrame.fit(font, ComponentHelper.literal(choice.label()), layout.contentWidth - 8);
            Button row = addButton(layout.areaLeft, y, layout.contentWidth, ROW_HEIGHT, label, button -> {
                select.accept(choice.value());
                if (Minecraft.getInstance().screen == this) onClose();
            });
            addEntry(row, y, choice);
            if (choice.value().equals(current)) selectedRow = row;
            y += ROW_HEIGHT + ROW_GAP;
        }
        if (y == getContentTop() + 3) {
            addWrappedText(layout.areaLeft, y + 5, layout.contentWidth,
                    ComponentHelper.translatable("ui.fangsu.common.no_results"), ConfigScreenFrame.HINT_COLOR);
        }
    }

    @Override
    protected void renderScrollableEntry(GraphicContext g, AbstractWidget widget, int y, int mouseX, int mouseY, float delta) {
        super.renderScrollableEntry(g, widget, y, mouseX, mouseY, delta);
        if (widget == selectedRow) {
            int left = widgetX(widget);
            ConfigScreenFrame.outline(g, left - 1, y - 1, left + widget.getWidth() + 1,
                    y + widget.getHeight() + 1, ConfigScreenFrame.ACCENT);
        }
    }

    @Override
    public void onClose() {
        Minecraft.getInstance().setScreen(parent);
    }
}
