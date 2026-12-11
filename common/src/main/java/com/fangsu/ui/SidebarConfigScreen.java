package com.fangsu.ui;

import com.fangsu.extraConfig.ConfigEntry;
import com.fangsu.extraConfig.ConfigGroup;
import com.fangsu.extraConfig.ConfigWidget;
import com.fangsu.extraConfig.MultiLineTextWidget;
import com.fangsu.extraConfig.SliderWidget;
import com.fangsu.mappings.ComponentHelper;
import com.fangsu.utils.GraphicContext;
import net.minecraft.Util;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import static com.fangsu.ui.SidebarConfigStyle.Color.*;

/** 世界画面上的配置侧栏。锚点、控件与覆盖层共用滚动视口。 */
public abstract class SidebarConfigScreen extends NumericInputConfigScreen {
    private static final int PADDING = 8;
    private static final int ROW_HEIGHT = 18;
    private static final int ROW_GAP = 4;
    private static final int LABEL_WIDTH = 44;
    private static final int LABEL_GAP = 4;
    private static final int EXTRA_INPUT_PADDING = 4;
    private static final ButtonStyle EXTRA_BUTTON_STYLE = new ButtonStyle(Role.ACTION, "", false);
    private static boolean lastSliderMode = true;

    private final Map<Button, ButtonStyle> buttons = new IdentityHashMap<>();
    private final Map<AbstractWidget, NumberRow> numbers = new IdentityHashMap<>();
    private final Map<AbstractWidget, Component> hints = new IdentityHashMap<>();
    private final Map<String, Section> sections = new LinkedHashMap<>();
    private final List<Button> sectionButtons = new ArrayList<>();
    private SidebarConfigStyle appearance;
    private int oldContentTop;
    private int rowY;
    private boolean hasWarning;
    private Anchor returnTo;
    private AbstractWidget flashWidget;
    private int flashColor;
    private long flashUntil;
    private Component hovering;
    private long hoverSince;

    protected SidebarConfigScreen(Component title) {
        super(title);
        useSliderInput = lastSliderMode;
    }

    /** 子页面可以注入自己的样式，默认使用客户端配置。 */
    protected SidebarConfigStyle sidebarAppearance() {
        return SidebarConfigStyle.load();
    }

    @Override
    protected final boolean usesDefaultConfigFrame() { return false; }

    @Override
    protected final boolean keepsWorldVisible() { return true; }

    @Override
    public boolean isPauseScreen() { return false; }

    //#if MC_VERSION < 12003
    @Override
    public void tick() {
        super.tick();
        Object focused = getFocused();
        if (focused instanceof ConfigWidget row) focused = row.focusedControl();
        if (focused instanceof EditBox box && box.visible && box.isFocused()) box.tick();
    }
    //#endif

    @Override
    protected void init() {
        Anchor anchor = returnTo != null ? returnTo : rememberPosition();
        returnTo = null;
        if (appearance == null) appearance = sidebarAppearance();
        setFocused(null);
        setDragging(false);
        buttons.clear();
        numbers.clear();
        hints.clear();
        sections.clear();
        sectionButtons.clear();
        hovering = null;
        hasWarning = false;
        super.init();
        createSectionButtons();
        int footerY = height - (compact() ? 23 : 27);
        closeButton = fixed(PADDING, footerY, contentWidth(), compact() ? 18 : 20,
                ComponentHelper.translatable("ui.fangsu.block.close_and_save"),
                button -> saveSidebarAndExit(), new ButtonStyle(Role.SAVE, "", false));
        restorePosition(anchor);
        oldContentTop = getContentTop();
    }

    @Override
    public void removed() {
        returnTo = rememberPosition();
        super.removed();
    }

    private Anchor rememberPosition() {
        if (entries.isEmpty()) return null;
        Object key = null;
        Object focus = null;
        int offset = 0;
        for (ScrollEntry entry : entries) {
            if (entry.widget == getFocused()) focus = entry.focusKey;
            if (key == null && entry.focusKey != null && entry.widget.visible
                    && entry.baseY + scrollOffset + Math.max(9, entry.widget.getHeight()) > oldContentTop) {
                key = entry.focusKey;
                offset = entry.baseY + scrollOffset - oldContentTop;
            }
        }
        return new Anchor(key, offset, focus);
    }

    private void restorePosition(Anchor anchor) {
        if (anchor != null && anchor.key() != null) {
            for (ScrollEntry entry : entries) {
                if (entry.widget.visible && anchor.key().equals(entry.focusKey)) {
                    scrollOffset = getContentTop() + anchor.offset() - entry.baseY;
                    break;
                }
            }
        }
        clampScroll();
        if (anchor != null && anchor.focus() != null) {
            for (ScrollEntry entry : entries) {
                if (entry.widget.visible && entry.widget.active && anchor.focus().equals(entry.focusKey)) {
                    setFocused(entry.widget);
                    revealFocus();
                    break;
                }
            }
        }
    }

    @Override
    protected final void buildFixedWidgets() {
        int modeWidth = compact() ? Math.min(54, contentWidth()) : contentWidth();
        int x = compact() ? getPanelRight() - PADDING - modeWidth : PADDING;
        int y = compact() ? 3 : 24;
        int h = compact() ? 14 : 16;
        fixed(x, y, modeWidth / 2, h, text("slider"), button -> inputMode(true),
                new ButtonStyle(Role.MODE, "slider", useSliderInput));
        fixed(x + modeWidth / 2, y, modeWidth - modeWidth / 2, h,
                text(compact() ? "input_short" : "input"), button -> inputMode(false),
                new ButtonStyle(Role.MODE, "input", !useSliderInput));
    }

    private void inputMode(boolean slider) {
        if (useSliderInput == slider) return;
        commitAllNumericFields();
        lastSliderMode = useSliderInput = slider;
        requestRebuild();
    }

    private void createSectionButtons() {
        int i = 0;
        int count = sections.size();
        for (var item : sections.entrySet()) {
            String key = item.getKey();
            int x = PADDING + contentWidth() * i / count;
            int right = PADDING + contentWidth() * (++i) / count;
            Button button = fixed(x, tabsTop(), right - x, getContentTop() - tabsTop(),
                    item.getValue().label(), ignored -> jumpToSection(key), new ButtonStyle(Role.TAB, key, false));
            sectionButtons.add(button);
        }
    }

    private void jumpToSection(String key) {
        commitAllNumericFields();
        Section section = sections.get(key);
        if (section == null) return;
        scrollOffset = getContentTop() + 4 - section.y();
        clampScroll();
    }

    private String currentSection() {
        String result = "";
        for (var item : sections.entrySet()) {
            if (result.isEmpty() || item.getValue().y() + scrollOffset <= getContentTop() + 8) result = item.getKey();
        }
        if (getMaxScroll() > 0 && scrollOffset == -getMaxScroll()) {
            for (String key : sections.keySet()) result = key;
        }
        return result;
    }

    @Override
    protected final void buildScrollableContent(ContentLayout layout) {
        resetNumericRows();
        rowY = getContentTop() + 6;
        buildSidebar();
    }

    protected abstract void buildSidebar();

    protected abstract void saveSidebarAndExit();

    protected final void section(String id, Component tab, Component heading) {
        if (!sections.isEmpty()) rowY += 6;
        sections.put(id, new Section(tab, rowY));
        Component fitted = ConfigScreenFrame.fit(font, heading, contentWidth());
        addEntry(createTextLabel(PADDING, rowY + 2, fitted, TextLabel.Align.LEFT, color(SECTION), false),
                rowY + 2, id);
        addEntry(new Line(PADDING, rowY + 12, contentWidth(), color(SECTION_LINE)), rowY + 12);
        rowY += 18;
    }

    protected final void space(int amount) { rowY += amount; }

    protected final void hint(Component message) {
        rowY = addWrappedText(PADDING, rowY, contentWidth(), message, color(HINT)) + 2;
    }

    protected final void notice(Component message) {
        hasWarning = true;
        List<FormattedCharSequence> lines = font.split(message, Math.max(1, contentWidth() - 12));
        int count = Math.min(lines.size(), compact() ? 3 : 4);
        Notice notice = new Notice(PADDING, rowY, lines.subList(0, count), count < lines.size());
        addEntry(notice, rowY);
        hints.put(notice, message);
        rowY += notice.getHeight() + ROW_GAP;
    }

    protected final void number(Component label, float min, float max, float step, String unit, String range,
                                boolean wrapped, Consumer<Float> write, FloatGetter read, Runnable changed) {
        int x = PADDING;
        int y = rowY;
        int width = contentWidth();
        if (width >= 136 && font.width(label) <= LABEL_WIDTH) {
            addEntry(createTextLabel(x, y + 5, label, TextLabel.Align.LEFT, color(LABEL), false), y + 5);
            x += LABEL_WIDTH + LABEL_GAP;
            width -= LABEL_WIDTH + LABEL_GAP;
        } else {
            y = addRowLabel(label, y);
        }
        NumericControls controls = addSidebarNumericControl(x, y, width, label, min, max, step, write, read, changed);
        controls.editor().setTextColor(color(TEXT));
        NumberRow row = new NumberRow(controls, min, max, step, unit, range, wrapped, read, write, changed);
        numbers.put(controls.valueButton(), row);
        numbers.put(controls.editor(), row);
        if (controls.slider() != null) numbers.put(controls.slider(), row);
        rowY = y + ROW_HEIGHT + ROW_GAP;
    }

    private int addRowLabel(Component label, int y) {
        List<FormattedCharSequence> lines = font.split(label, Math.max(1, contentWidth()));
        if (lines.size() > 2) {
            Component shortened = ConfigScreenFrame.fit(font, label, contentWidth());
            TextLabel displayed = createTextLabel(PADDING, y, shortened, TextLabel.Align.LEFT, color(LABEL), false);
            addEntry(displayed, y);
            hints.put(displayed, label);
            return y + 10;
        }
        return addWrappedText(PADDING, y, contentWidth(), label, color(LABEL));
    }

    protected final Button action(Component label, boolean enabled, boolean danger, Runnable action) {
        return action(label, enabled, danger ? Role.DANGER : Role.ACTION, label.getString(), action);
    }

    protected final Button navigation(Component label, boolean enabled, Runnable action) {
        return action(label, enabled, Role.NAVIGATION, label.getString(), action);
    }

    protected final Button navigation(Component heading, Component value, Runnable action) {
        rowY = addRowLabel(heading, rowY);
        return action(value, true, Role.NAVIGATION, heading.getString(), action);
    }

    private Button action(Component label, boolean enabled, Role role, String key, Runnable action) {
        int limit = contentWidth() - (role == Role.NAVIGATION ? 20 : 8);
        Component caption = role == Role.NAVIGATION ? abbreviateNavigation(label, limit) : ConfigScreenFrame.fit(font, label, limit);
        Button button = addButton(PADDING, rowY, contentWidth(), ROW_HEIGHT, caption, widget -> {
            setFocused(widget);
            action.run();
        });
        button.active = enabled;
        buttons.put(button, new ButtonStyle(role, "", false));
        if (font.width(label) > limit) hints.put(button, label);
        addEntry(button, rowY, key);
        rowY += ROW_HEIGHT + ROW_GAP;
        return button;
    }

    private Component abbreviateNavigation(Component label, int limit) {
        if (font.width(label) <= limit) return label;
        String value = label.getString();
        int space = limit - font.width("…");
        if (space < 2) return ConfigScreenFrame.fit(font, label, limit);
        return ComponentHelper.literal(font.plainSubstrByWidth(value, space / 2) + "…"
                + font.plainSubstrByWidth(value, space - space / 2, true));
    }

    protected final void segments(Component label, List<Component> options, int selected, Consumer<Integer> select) {
        rowY = addRowLabel(label, rowY);
        for (int i = 0; i < options.size(); i++) {
            final int index = i;
            int left = PADDING + contentWidth() * i / options.size();
            int right = PADDING + contentWidth() * (i + 1) / options.size();
            Component title = options.get(i);
            Button button = addButton(left, rowY, right - left, ROW_HEIGHT,
                    ConfigScreenFrame.fit(font, title, right - left - 4), widget -> select.accept(index));
            buttons.put(button, new ButtonStyle(Role.MODE, "", i == selected));
            if (font.width(title) > right - left - 4) hints.put(button, title);
            addEntry(button, rowY, label.getString() + "-" + i);
        }
        rowY += ROW_HEIGHT + ROW_GAP;
    }

    protected final void toggle(Component label, boolean selected, boolean locked, Component explanation, Runnable change) {
        addEntry(createTextLabel(PADDING, rowY + 5, label, TextLabel.Align.LEFT, color(LABEL), false), rowY + 5);
        int x = getContentRight() - 28;
        if (explanation != null) {
            int right = x - (locked ? 10 : 5);
            int available = right - PADDING - font.width(label) - 4;
            if (available > 0) {
                Component status = ConfigScreenFrame.fit(font, explanation, available);
                addEntry(createTextLabel(right, rowY + 5, status, TextLabel.Align.RIGHT, color(HINT), false), rowY + 5);
            }
        }
        Button button = addButton(x, rowY + 2, 28, 14, text(selected ? "on" : "off"), widget -> change.run());
        button.active = !locked;
        buttons.put(button, new ButtonStyle(Role.TOGGLE, locked ? "locked" : "", selected));
        if (locked && explanation != null) hints.put(button, explanation);
        addEntry(button, rowY + 2, label.getString());
        rowY += ROW_HEIGHT + ROW_GAP;
    }

    protected final void editBox(EditBox field) {
        field.setBordered(false);
        field.setTextColor(color(TEXT));
        addRenderableWidget(field);
        addEntry(field, widgetY(field), field.getMessage().getString());
        rowY += ROW_HEIGHT + ROW_GAP;
    }

    protected final int rowY() { return rowY; }

    protected final void steps(String[] labels, double[] values, Button[] controls, Consumer<Integer> click) {
        int columnCount = 3;
        for (int i = 0; i < labels.length; i++) {
            final int index = i;
            int column = i % columnCount;
            int x = PADDING + (contentWidth() + 2) * column / columnCount;
            int right = PADDING + (contentWidth() + 2) * (column + 1) / columnCount - 2;
            int y = rowY + (i / columnCount) * 18;
            Button button = addButton(x, y, right - x, 16, ComponentHelper.literal(labels[i]), b -> click.accept(index));
            controls[i] = button;
            addEntry(button, y, values[i]);
        }
        rowY += ((labels.length + columnCount - 1) / columnCount) * 18 + 2;
    }

    protected final void configEntries(List<ConfigEntry<?>> configs, Consumer<ConfigEntry<?>> change) {
        for (ConfigEntry<?> entry : configs) {
            entry.setChangeListener(change);
            if (!entry.isVisible()) continue;
            if (entry instanceof ConfigGroup group) {
                if (!group.title.getString().isEmpty()) hint(group.title);
                configEntries(group.children(), change);
                continue;
            }
            rowY = addRowLabel(entry.title, rowY);
            ConfigWidget widget = entry.createFormWidget(PADDING, rowY, contentWidth()).asFormRow(0);
            if (appearance.extraFinish() != SidebarConfigStyle.ExtraFinish.NATIVE) {
                widget.forEachControl(this::prepareExtraControl);
            }
            addRenderableWidget(widget);
            addEntry(widget, rowY, entry.title.getString());
            rowY += widget.getHeight() + ROW_GAP;
        }
    }

    private void prepareExtraControl(AbstractWidget control) {
        if (control instanceof EditBox box) {
            box.setBordered(false);
            box.setTextColor(color(TEXT));
            box.setTextColorUneditable(color(DISABLED));
            box.setWidth(Math.max(1, box.getWidth() - 2 * EXTRA_INPUT_PADDING));
            //#if MC_VERSION >= 11903
            box.setX(box.getX() + EXTRA_INPUT_PADDING);
            //#else
            //$$ box.x += EXTRA_INPUT_PADDING;
            //#endif
        } else if (control instanceof MultiLineTextWidget box) {
            box.useCustomBackground(color(TEXT));
        }
    }

    @Override
    protected Button addButton(int x, int y, int width, int height, Component label, Button.OnPress onPress) {
        Button button = super.addButton(x, y, width, height, label, onPress);
        buttons.put(button, new ButtonStyle(Role.ACTION, "", false));
        return button;
    }

    private Button fixed(int x, int y, int width, int height, Component label, Button.OnPress onPress, ButtonStyle style) {
        Button button = ComponentHelper.button(x, y, Math.max(1, width), height,
                ConfigScreenFrame.fit(font, label, Math.max(1, width - 4)), onPress);
        buttons.put(button, style);
        return addFixedWidget(button);
    }

    @Override protected final int getPanelLeft() { return 0; }
    @Override protected final int getPanelRight() {
        return Math.max(26, Math.min(width - 14, Mth.clamp(2 * Math.round(width * 0.17f), 140, 168)));
    }
    @Override protected final int getPanelTop() { return 0; }
    @Override protected final int getPanelBottom() { return height; }
    @Override protected final int getContentLeft() { return PADDING; }
    @Override protected final int getContentRight() { return getPanelRight() - 11; }
    @Override protected final int getContentTop() { return compact() ? 34 : 58; }
    @Override protected final int getContentBottom() { return Math.max(getContentTop(), height - (compact() ? 28 : 34)); }
    @Override protected final int scrollbarX() { return getPanelRight() - 6; }
    @Override protected final int scrollbarWidth() { return 3; }
    @Override protected final int scrollbarInset() { return 2; }
    @Override protected final int scrollbarMinimumThumb() { return 14; }
    @Override protected final int scrollContentPadding() { return 8; }

    private int tabsTop() { return compact() ? 20 : 42; }
    protected final int contentWidth() { return getContentRight() - getContentLeft(); }
    private boolean compact() { return height < 240; }
    private void clampScroll() { scrollOffset = Mth.clamp(scrollOffset, -getMaxScroll(), 0); }

    private static Component text(String key) {
        return ComponentHelper.translatable("ui.fangsu.sidebar." + key);
    }

    @Override
    protected int getActualContentBottom() {
        return Math.max(super.getActualContentBottom(), rowY - ROW_GAP);
    }

    @Override
    protected void renderPanelBackground(GraphicContext g) {
        int right = getPanelRight();
        int shadow = color(SHADOW);
        for (int i = 0; i < 6; i++) {
            int alpha = (shadow >>> 24) * (6 - i) / 6;
            g.fill(right + i, 0, right + i + 1, height, shadow & 0xFFFFFF | alpha << 24);
        }
        int panel = color(PANEL);
        int bar = color(BAR);
        if (appearance.hasDepth()) {
            double depth = appearance.depth();
            gradient(g, 0, tabsTop(), right - 1, getContentBottom(),
                    tint(panel, 0xFFFFFFFF, .045 * depth), tint(panel, 0xFF000000, .10 * depth));
            gradient(g, 0, 0, right - 1, tabsTop(), tint(bar, 0xFFFFFFFF, .10 * depth), bar);
            gradient(g, 0, getContentBottom(), right - 1, height, tint(bar, 0xFFFFFFFF, .10 * depth), bar);
            g.fill(0, 0, 1, height, color(DIVIDER));
        } else {
            g.fill(0, tabsTop(), right - 1, getContentBottom(), panel);
            g.fill(0, 0, right - 1, tabsTop(), bar);
            g.fill(0, getContentBottom(), right - 1, height, bar);
        }
        g.fill(right - 1, 0, right, height, color(DIVIDER));
        g.fill(0, tabsTop() - 1, right - 1, tabsTop(), color(DIVIDER));
        g.fill(0, getContentTop() - 1, right - 1, getContentTop(), color(DIVIDER));
        g.fill(0, getContentBottom(), right - 1, getContentBottom() + 1, color(DIVIDER));
        Component title = ConfigScreenFrame.fit(font, getTitle(), contentWidth() - (compact() ? 58 : 0));
        g.drawString(font, title, PADDING, compact() ? 6 : 7, color(TEXT), false);
    }

    @Override
    protected void renderFixedWidget(GraphicContext g, AbstractWidget widget, int mouseX, int mouseY, float delta) {
        if (widget instanceof Button button && buttons.containsKey(button)) {
            drawButton(g, button, mouseX, mouseY);
        } else {
            super.renderFixedWidget(g, widget, mouseX, mouseY, delta);
        }
    }

    @Override
    protected void renderScrollableEntry(GraphicContext g, AbstractWidget widget, int y, int mouseX, int mouseY, float delta) {
        if (!widget.visible || y >= getContentBottom() || y + Math.max(9, widget.getHeight()) <= getContentTop()) return;
        if (!insideViewport(mouseX, mouseY)) mouseY = -1;
        NumberRow number = numbers.get(widget);
        if (number != null) {
            drawNumeric(g, widget, number, mouseX, mouseY, delta);
        } else if (widget instanceof Button button && buttons.containsKey(button)) {
            drawButton(g, button, mouseX, mouseY);
        } else if (widget instanceof ConfigWidget row) {
            drawExtraRow(g, row, mouseX, mouseY, delta);
        } else if (widget instanceof EditBox box) {
            int x = widgetX(box) - 5;
            paintControl(g, x, y - 5, x + box.getWidth() + 10, y - 5 + ROW_HEIGHT,
                    color(FIELD), getFocused() == box ? color(ACCENT) : color(DIVIDER), false);
            box.render(g.asMinecraft(), mouseX, mouseY, delta);
        } else {
            super.renderScrollableEntry(g, widget, y, mouseX, mouseY, delta);
        }
    }

    private void drawExtraRow(GraphicContext g, ConfigWidget row, int mouseX, int mouseY, float delta) {
        if (appearance.extraFinish() == SidebarConfigStyle.ExtraFinish.NATIVE) {
            row.render(g.asMinecraft(), mouseX, mouseY, delta);
            return;
        }
        double depth = appearance.extraFinish() == SidebarConfigStyle.ExtraFinish.RAISED ? appearance.depth() : 0;
        AbstractWidget focused = getFocused() == row ? row.focusedControl() : null;
        row.forEachControl(control -> drawExtraControl(g, control, control == focused, mouseX, mouseY, delta, depth));
    }

    private void drawExtraControl(GraphicContext g, AbstractWidget control, boolean focused,
                                  int mouseX, int mouseY, float delta, double depth) {
        if (!control.visible) return;
        if (control instanceof Button button) {
            drawButton(g, button, EXTRA_BUTTON_STYLE, focused, mouseX, mouseY, depth);
            return;
        }
        int x = widgetX(control);
        int y = widgetY(control);
        int right = x + control.getWidth();
        int bottom = y + control.getHeight();
        int edge = focused && control.active ? color(ACCENT) : color(DIVIDER);
        boolean hover = control.active && inside(control, mouseX, mouseY);
        int fill = hover ? color(HOVER) : color(FIELD);
        if (control instanceof EditBox box) {
            paintControl(g, x - EXTRA_INPUT_PADDING, y, right + EXTRA_INPUT_PADDING, bottom, fill, edge, false, depth);
            var pose = g.pose();
            pose.pushPose();
            try {
                pose.translate(0, (control.getHeight() - 8) / 2, 0);
                box.render(g.asMinecraft(), mouseX, mouseY, delta);
            } finally {
                pose.popPose();
            }
        } else if (control instanceof SliderWidget slider) {
            paintControl(g, x, y, right, bottom, fill, edge, false, depth);
            int start = x + 4, end = right - 4;
            int thumb = start + Math.round((end - start) * slider.getProgress());
            g.fill(start, bottom - 5, end, bottom - 4, color(DIVIDER));
            g.fill(start, bottom - 6, thumb, bottom - 4, color(SELECTION));
            g.fill(thumb - 1, bottom - 7, thumb + 2, bottom - 2, hover ? color(ACCENT) : color(THUMB));
            Component label = ComponentHelper.literal(formatCompact(slider.getValue()));
            center(g, label, x, y, right, bottom - 4, control.active ? color(TEXT) : color(DISABLED));
        } else {
            if (control instanceof MultiLineTextWidget) {
                paintControl(g, x, y, right, bottom, fill, edge, false, depth);
            }
            control.render(g.asMinecraft(), mouseX, mouseY, delta);
        }
    }

    private void drawButton(GraphicContext g, Button button, int mouseX, int mouseY) {
        drawButton(g, button, buttons.get(button), getFocused() == button, mouseX, mouseY,
                appearance.hasDepth() ? appearance.depth() : 0);
    }

    private void drawButton(GraphicContext g, Button button, ButtonStyle style, boolean focus,
                            int mouseX, int mouseY, double depth) {
        if (!button.visible) return;
        int x = widgetX(button);
        int y = widgetY(button);
        int right = x + button.getWidth();
        int bottom = y + button.getHeight();
        boolean hover = button.active && inside(button, mouseX, mouseY);
        if (style.role() == Role.TAB) {
            boolean selected = currentSection().equals(style.key());
            if (hover) g.fill(x, y, right, bottom - 1, color(HOVER));
            if (selected) g.fill(x + 2, bottom - 2, right - 2, bottom, color(ACCENT));
            center(g, button.getMessage(), x, y, right, bottom, selected ? color(TEXT) : color(HINT));
            if (hasWarning && "pose".equals(style.key())) {
                int mark = (x + right + font.width(button.getMessage())) / 2 + 3;
                g.fill(mark, y + 4, mark + 3, y + 7, color(WARNING));
            }
            if (focus) ConfigScreenFrame.outline(g, x, y, right, bottom - 2, color(ACCENT));
            return;
        }
        boolean selected = style.selected();
        int fill = switch (style.role()) {
            case SAVE -> hover ? color(HOVER) : color(SAVE_BACKGROUND);
            case MODE, TOGGLE -> selected ? color(SELECTION) : hover ? color(HOVER) : color(FIELD);
            case NAVIGATION -> hover ? color(HOVER) : color(FIELD);
            default -> hover ? color(HOVER) : color(ACTION);
        };
        int edge = selected && button.active ? color(ACCENT) : style.role() == Role.SAVE ? color(SAVE_BORDER) : color(DIVIDER);
        int fg = button.active ? color(TEXT) : color(DISABLED);
        if (focus && button.active) edge = color(ACCENT);
        if (style.role() == Role.DANGER && button.active) edge = tint(color(DIVIDER), color(DANGER), .65);
        boolean raised = button.active && (style.role() == Role.ACTION || style.role() == Role.NAVIGATION
                || style.role() == Role.SAVE || style.role() == Role.DANGER || selected);
        paintControl(g, x, y, right, bottom, fill, edge, raised, depth);
        if (style.role() == Role.TOGGLE) {
            if ("locked".equals(style.key())) {
                ConfigScreenFrame.outline(g, x - 7, y + 3, x - 3, y + 8, color(HINT));
                g.fill(x - 8, y + 6, x - 2, y + 10, color(HINT));
            }
            int dot = selected ? right - 7 : x + 4;
            g.fill(dot, y + 5, dot + 4, y + 9, button.active ? color(ACCENT) : color(HINT));
            g.drawString(font, button.getMessage(), selected ? x + 4 : x + 15, y + 3, fg, false);
        } else if (style.role() == Role.NAVIGATION) {
            g.drawString(font, button.getMessage(), x + 5, y + 5, fg, false);
            g.drawString(font, "›", right - 9, y + 5, fg, false);
        } else {
            Component message = style == EXTRA_BUTTON_STYLE
                    ? ConfigScreenFrame.fit(font, button.getMessage(), Math.max(1, button.getWidth() - 8))
                    : button.getMessage();
            center(g, message, x, y, right, bottom, fg);
        }
    }

    private void drawNumeric(GraphicContext g, AbstractWidget widget, NumberRow number, int mouseX, int mouseY, float delta) {
        AbstractWidget bounds = widget == number.controls().editor() ? number.controls().valueButton() : widget;
        int x = widgetX(bounds);
        int y = widget == number.controls().editor() ? widgetY(widget) - 5 : widgetY(bounds);
        int right = x + bounds.getWidth();
        int bottom = y + ROW_HEIGHT;
        boolean editing = widget == number.controls().editor();
        boolean hover = inside(bounds, mouseX, mouseY);
        boolean focus = getFocused() == widget;
        boolean flashing = flashWidget == number.controls().valueButton() && Util.getMillis() < flashUntil;
        int edge = flashing ? flashColor : focus ? color(ACCENT) : color(DIVIDER);
        paintControl(g, x, y, right, bottom, hover && !editing ? color(HOVER) : color(FIELD), edge, false);
        float actual = number.read().get();
        if (widget == number.controls().slider()) {
            int minX = x + 4, maxX = right - 4;
            int fillX = minX + Math.round((maxX - minX) * ratio(actual, number));
            int zeroX = minX + Math.round((maxX - minX) * ratio(0, number));
            g.fill(minX, bottom - 5, maxX, bottom - 4, color(DIVIDER));
            if (fillX != zeroX) g.fill(Math.min(zeroX, fillX), bottom - 6, Math.max(zeroX, fillX), bottom - 4, color(SELECTION));
            if (number.min() < 0 && number.max() > 0) g.fill(zeroX, bottom - 7, zeroX + 1, bottom - 3, color(DIVIDER));
            boolean outside = actual < number.min() || actual > number.max();
            if (outside) {
                ConfigScreenFrame.outline(g, fillX - 2, bottom - 7, fillX + 3, bottom - 2, color(WARNING));
                g.drawString(font, actual > number.max() ? "›" : "‹", actual > number.max() ? right - 8 : x + 4,
                        y + 3, color(WARNING), false);
            } else {
                int handle = hover ? color(ACCENT) : color(THUMB);
                g.fill(fillX - 1, bottom - 7, fillX + 2, bottom - 2, handle);
            }
            Component label = ComponentHelper.literal(displayValue(actual, number.unit()) + number.unit());
            center(g, label, x, y, right, bottom - 4, outside ? color(WARNING) : color(TEXT));
        } else {
            if (editing) widget.render(g.asMinecraft(), mouseX, mouseY, delta);
            else g.drawString(font, formatCompact(actual), x + 5, y + 5, color(TEXT), false);
            String hint = editing && !number.range().isEmpty() ? number.range() : number.unit();
            g.drawString(font, hint, right - font.width(hint) - 5, y + 5, color(HINT), false);
        }
    }

    private static float ratio(float value, NumberRow row) {
        return Mth.clamp((value - row.min()) / (row.max() - row.min()), 0, 1);
    }

    private String displayValue(float value, String unit) {
        if (unit.equals(blockUnit())) {
            return String.format(java.util.Locale.ROOT, value > 0 ? "%+.4f" : "%.4f", value);
        }
        return (value > 0 ? "+" : "") + formatCompact(value);
    }

    protected static String blockUnit() { return text("block_unit").getString(); }

    private void center(GraphicContext g, Component message, int x, int y, int right, int bottom, int color) {
        g.drawString(font, message, (x + right - font.width(message)) / 2, (y + bottom - 8) / 2, color, false);
    }

    private void paintControl(GraphicContext g, int x, int y, int right, int bottom, int fill, int edge, boolean raised) {
        paintControl(g, x, y, right, bottom, fill, edge, raised, appearance.hasDepth() ? appearance.depth() : 0);
    }

    private void paintControl(GraphicContext g, int x, int y, int right, int bottom, int fill, int edge, boolean raised,
                              double depth) {
        if (depth > 0 && right - x > 2 && bottom - y > 3) {
            gradient(g, x + 1, y + 1, right - 1, bottom - 1,
                    tint(fill, 0xFFFFFFFF, raised ? .11 * depth : 0),
                    tint(fill, 0xFF000000, (raised ? .14 : .03) * depth));
            int lip = tint(fill, raised ? 0xFFFFFFFF : 0xFF000000, .23 * depth);
            g.fill(x + 1, y + 1, right - 1, y + 2, lip);
            g.fill(x + 1, bottom - 2, right - 1, bottom - 1, tint(fill, raised ? 0xFF000000 : 0xFFFFFFFF, .21 * depth));
        } else {
            g.fill(x, y, right, bottom, fill);
        }
        ConfigScreenFrame.outline(g, x, y, right, bottom, edge);
    }

    private static void gradient(GraphicContext g, int x, int y, int right, int bottom, int top, int end) {
        if (y >= bottom) return;
        //#if MC_VERSION >= 12000
        g.fillGradient(x, y, right, bottom, top, end);
        //#else
        //$$ int band = Math.max(1, (bottom - y + 15) / 16);
        //$$ for (int row = y; row < bottom; row += band) {
        //$$     g.fill(x, row, right, Math.min(bottom, row + band),
        //$$             tint(top, end, (row - y) / (double) Math.max(1, bottom - y - 1)));
        //$$ }
        //#endif
    }

    private static int tint(int from, int to, double amount) {
        int result = from & 0xFF000000;
        for (int shift = 0; shift < 24; shift += 8) {
            int a = from >> shift & 255;
            int b = to >> shift & 255;
            result |= (int) Math.round(a + (b - a) * amount) << shift;
        }
        return result;
    }

    private int color(SidebarConfigStyle.Color color) { return appearance.color(color); }

    private static boolean inside(AbstractWidget widget, double x, double y) {
        return x >= widgetX(widget) && x < widgetX(widget) + widget.getWidth()
                && y >= widgetY(widget) && y < widgetY(widget) + widget.getHeight();
    }

    @Override
    protected void renderScrollbar(GraphicContext g, Scrollbar bar, int mouseX, int mouseY) {
        int start = bar.x();
        int right = start + bar.width();
        g.fill(start, bar.top(), right, bar.bottom(), color(FIELD));
        int thumb = isDraggingScrollbar() ? color(ACCENT)
                : bar.contains(mouseX, mouseY) && bar.onThumb(mouseY) ? color(THUMB) : color(DISABLED);
        g.fill(start, bar.thumbY(), right, bar.thumbY() + bar.thumbHeight(), thumb);
        int panel = color(PANEL) & 0xFFFFFF;
        int fade = Math.min(6, Math.max(0, (getContentBottom() - getContentTop()) / 2));
        for (int i = 0; i < fade; i++) {
            int alpha = (146 * (fade - i) / fade) << 24;
            if (scrollOffset < 0)
                g.fill(getContentLeft(), getContentTop() + i, getContentRight(), getContentTop() + i + 1, alpha | panel);
            if (scrollOffset > -getMaxScroll())
                g.fill(getContentLeft(), getContentBottom() - 1 - i, getContentRight(), getContentBottom() - i, alpha | panel);
        }
    }

    @Override
    protected void renderContentTooltip(GraphicContext g, int mouseX, int mouseY) {
        Component message = null;
        if (insideViewport(mouseX, mouseY)) {
            for (ScrollEntry entry : entries) {
                AbstractWidget widget = entry.widget;
                if (!widget.visible) continue;
                if (hints.containsKey(widget) && (inside(widget, mouseX, mouseY) || (widget.getWidth() == 0
                        && mouseY >= widgetY(widget) && mouseY < widgetY(widget) + 9))) message = hints.get(widget);
                NumberRow row = numbers.get(widget);
                if (row == null || widget != row.controls().slider() || !inside(widget, mouseX, mouseY)) continue;
                float value = row.read().get();
                if (value < row.min() || value > row.max()) message = ComponentHelper.translatable(
                        "ui.fangsu.sidebar.outside", formatCompact(value) + row.unit(), formatCompact(row.min()),
                        formatCompact(row.max()));
            }
        }
        long now = Util.getMillis();
        if (!java.util.Objects.equals(message, hovering)) {
            hovering = message;
            hoverSince = now;
        }
        int available = Math.min(200, width - getPanelRight() - 12);
        if (message == null || now - hoverSince < 400 || available < 16) return;
        List<FormattedCharSequence> lines = font.split(message, available - 8);
        int x = getPanelRight() + 6;
        int boxHeight = lines.size() * 10 + 6;
        int y = Math.max(2, Math.min(height - boxHeight - 2, mouseY + 8));
        int boxWidth = lines.stream().mapToInt(font::width).max().orElse(0) + 8;
        g.fill(x, y, x + boxWidth, y + boxHeight, color(BAR));
        ConfigScreenFrame.outline(g, x, y, x + boxWidth, y + boxHeight, color(DIVIDER));
        for (int i = 0; i < lines.size(); i++) g.drawString(font, lines.get(i), x + 4, y + 4 + i * 10, color(TEXT), false);
    }

    @Override
    protected void numericCommitFeedback(AbstractWidget source, Float attempted, float actual) {
        NumberRow row = numbers.get(source);
        if (attempted == null || row != null && !row.wrapped() && Math.abs(attempted - actual) > 0.00001f) {
            flashWidget = source;
            flashUntil = Util.getMillis() + 400;
            flashColor = attempted == null ? color(DANGER) : color(WARNING);
        }
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        int step = keyCode == GLFW.GLFW_KEY_LEFT ? -1 : keyCode == GLFW.GLFW_KEY_RIGHT ? 1 : 0;
        if (step != 0 && getFocused() instanceof AbstractWidget widget) {
            NumberRow row = numbers.get(widget);
            if (row != null && row.controls().slider() == widget) {
                float next = Mth.clamp(row.read().get(), row.min(), row.max()) + step * (row.step() > 0 ? row.step() : 1);
                row.write().accept(Mth.clamp(next, row.min(), row.max()));
                row.changed().run();
                return true;
            }
            int index = sectionButtons.indexOf(widget);
            if (index >= 0 && !sectionButtons.isEmpty()) {
                Button tab = sectionButtons.get(Math.floorMod(index + step, sectionButtons.size()));
                setFocused(tab);
                jumpToSection(buttons.get(tab).key());
                return true;
            }
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    //#if MC_VERSION < 12003
    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double delta) {
        return scroll(mouseX, mouseY, delta, 0);
    }
    //#else
    //$$ @Override
    //$$ public boolean mouseScrolled(double mouseX, double mouseY, double horizontal, double delta) {
    //$$     return scroll(mouseX, mouseY, delta, horizontal);
    //$$ }
    //#endif

    private boolean scroll(double mouseX, double mouseY, double delta, double horizontal) {
        if (mouseX < 0 || mouseX >= getPanelRight() || mouseY < getContentTop() || mouseY >= getContentBottom()) return false;
        if (getFocused() instanceof ConfigWidget row) {
            AbstractWidget field = row.focusedControl();
            if (field != null && field.isFocused() && inside(field, mouseX, mouseY)) {
                //#if MC_VERSION < 12003
                if (field.mouseScrolled(mouseX, mouseY, delta)) return true;
                //#else
                //$$ if (field.mouseScrolled(mouseX, mouseY, horizontal, delta)) return true;
                //#endif
            }
        }
        if (getMaxScroll() <= 0) return false;
        scrollOffset += (int) Math.round(delta * 18);
        clampScroll();
        return true;
    }

    private final class Line extends TextLabel {
        private final int lineWidth;
        private final int lineColor;

        Line(int x, int y, int width, int color) {
            super(x, y, ComponentHelper.empty(), Align.LEFT, color, false);
            lineWidth = width;
            lineColor = color;
        }

        @Override
        protected void renderLabel(GraphicContext g) {
            int x = widgetX(this), y = widgetY(this);
            g.fill(x, y, x + lineWidth, y + 1, lineColor);
        }
    }

    private final class Notice extends TextLabel {
        private final List<FormattedCharSequence> lines;
        private final boolean truncated;

        Notice(int x, int y, List<FormattedCharSequence> lines, boolean truncated) {
            super(x, y, ComponentHelper.empty(), Align.LEFT, SidebarConfigScreen.this.color(WARNING_TEXT), false);
            this.lines = lines;
            this.truncated = truncated;
        }

        @Override public int getHeight() { return lines.size() * 9 + 8; }
        @Override public int getWidth() { return contentWidth(); }

        @Override
        protected void renderLabel(GraphicContext g) {
            int x = widgetX(this), y = widgetY(this);
            g.fill(x, y, x + getWidth(), y + getHeight(), color(WARNING_BACKGROUND));
            g.fill(x, y, x + 3, y + getHeight(), color(WARNING));
            for (int i = 0; i < lines.size(); i++) {
                int lineY = y + 4 + i * 9;
                g.drawString(font, lines.get(i), x + 7, lineY, color(WARNING_TEXT), false);
                if (truncated && i == lines.size() - 1) {
                    int end = x + getWidth() - 4;
                    g.fill(end - font.width("…"), lineY, end, lineY + 9, color(WARNING_BACKGROUND));
                    g.drawString(font, "…", end - font.width("…"), lineY, color(WARNING_TEXT), false);
                }
            }
        }
    }

    private enum Role { MODE, TAB, SAVE, ACTION, NAVIGATION, TOGGLE, DANGER }
    private record ButtonStyle(Role role, String key, boolean selected) {}
    private record Section(Component label, int y) {}
    private record Anchor(Object key, int offset, Object focus) {}
    private record NumberRow(NumericControls controls, float min, float max, float step, String unit, String range,
                             boolean wrapped, FloatGetter read, Consumer<Float> write, Runnable changed) {}
}
