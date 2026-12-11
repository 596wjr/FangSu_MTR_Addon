package com.fangsu.ui;

import com.fangsu.extraConfig.ConfigRow;
import com.fangsu.extraConfig.ConfigWidget;
import com.fangsu.extraConfig.SliderWidget;
import com.fangsu.mappings.ComponentHelper;
import com.fangsu.utils.GraphicContext;
import net.minecraft.client.Minecraft;
//#if MC_VERSION >= 12000
import net.minecraft.client.gui.GuiGraphics;
//#endif
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import org.lwjgl.glfw.GLFW;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

public abstract class BasicConfigScreen extends Screen {

    protected int scrollOffset = 0;
    private boolean pendingRebuild = false;
    private ConfigScreenFrame frame;
    private List<Component> configTabs = List.of();
    private int selectedConfigTab;
    private final List<Button> tabButtons = new ArrayList<>();
    private Button activeTabButton;

    protected Button closeButton;
    protected final List<AbstractWidget> fixedWidgets = new ArrayList<>();
    protected final List<ScrollEntry> entries = new ArrayList<>();

    /* ===================== 滚动条拖动状态 ===================== */

    private boolean draggingScrollbar = false;
    private int dragScrollOffset = 0;

    protected BasicConfigScreen(Component title) {
        super(title);
    }

    @Override
    protected void init() {
        super.init();
        entries.clear();
        fixedWidgets.clear();
        tabButtons.clear();
        activeTabButton = null;
        frame = usesDefaultConfigFrame() ? ConfigScreenFrame.create(width, height, preferredPanelWidth(),
                preferredContentHeight(), showsContentWell(), showsFooter(), configTabs.size() > 1) : null;
        buildTabBar();
        buildFixedWidgets();
        buildScrollableContent(new ContentLayout(this));
        if (frame != null) scrollOffset = Mth.clamp(scrollOffset, -getMaxScroll(), 0);
    }

    protected abstract void buildScrollableContent(ContentLayout layout);

    protected void buildFixedWidgets() {
        if (showsFooter()) {
            closeButton = addFooterButton(0, 1, ComponentHelper.translatable("ui.fangsu.block.close_and_save"), button -> onClose());
        }
    }

    protected boolean usesDefaultConfigFrame() { return true; }
    protected boolean showsContentWell() { return true; }
    protected boolean showsFooter() { return true; }
    protected int preferredPanelWidth() { return 400; }
    protected int preferredContentHeight() { return -1; }
    protected boolean keepsWorldVisible() { return false; }

    /** 为采用通用面板的页面提供固定在顶部的标签栏。 */
    protected final void setConfigTabs(List<Component> labels) {
        configTabs = List.copyOf(labels);
        selectedConfigTab = Mth.clamp(selectedConfigTab, 0, Math.max(0, labels.size() - 1));
    }

    protected final int selectedConfigTab() {
        return selectedConfigTab;
    }

    private void buildTabBar() {
        if (frame == null || configTabs.size() <= 1) return;
        int left = frame.wellLeft();
        int width = frame.wellRight() - left;
        if (width <= 0) return;
        int count = configTabs.size();
        if (count > width / 40) {
            Component current = configTabs.get(selectedConfigTab).copy().append("  ▾");
            activeTabButton = addTabButton(left, width, current, (selectedConfigTab + 1) % count);
            return;
        }
        int gap = 4;
        int available = width - (count - 1) * gap;
        for (int i = 0; i < count; i++) {
            int start = available * i / count;
            int end = available * (i + 1) / count;
            Button tab = addTabButton(left + start + i * gap, end - start, configTabs.get(i), i);
            if (i == selectedConfigTab) activeTabButton = tab;
        }
    }

    private Button addTabButton(int x, int width, Component label, int index) {
        Button tab = addFixedWidget(ComponentHelper.button(x, frame.tabY(), width, 20,
                ConfigScreenFrame.fit(font, label, Math.max(1, width - 8)), button -> selectConfigTab(index)));
        tabButtons.add(tab);
        return tab;
    }

    private void selectConfigTab(int index) {
        if (index == selectedConfigTab) return;
        selectedConfigTab = index;
        scrollOffset = 0;
        draggingScrollbar = false;
        requestRebuild();
    }

    protected enum FooterStyle { VANILLA, PANEL, PRIMARY }

    protected Button addFooterButton(int column, int count, Component label, Button.OnPress onPress) {
        return addFooterButton(column, count, label, onPress, FooterStyle.VANILLA);
    }

    protected Button addFooterButton(int column, int count, Component label, Button.OnPress onPress, FooterStyle style) {
        int buttonWidth = frame == null ? 100 : frame.buttonWidth(count);
        int x = (width - count * buttonWidth - (count - 1) * 8) / 2 + column * (buttonWidth + 8);
        int y = frame == null ? height - 40 : frame.buttonY();
        Component fitted = ConfigScreenFrame.fit(font, label, buttonWidth - 8);
        return addFixedWidget(switch (style) {
            case VANILLA -> ComponentHelper.button(x, y, buttonWidth, 20, fitted, onPress);
            case PANEL, PRIMARY -> new ConfigScreenFrame.FooterButton(x, y, buttonWidth, fitted, onPress,
                    style == FooterStyle.PRIMARY);
        });
    }

    protected void requestRebuild() {
        pendingRebuild = true;
    }

    protected int addAxisControls(
            int centerX,
            int spacing,
            int baseY,
            Component labelX,
            Component labelY,
            Component labelZ,
            float valueX,
            float valueY,
            float valueZ,
            float min,
            float max,
            float step,
            Consumer<Float> setX,
            Consumer<Float> setY,
            Consumer<Float> setZ,
            Runnable onValueChanged,
            boolean useSliderInput
    ) {
        if (useSliderInput) {
            addEntry(createSlider(centerX - spacing, baseY, valueX, v -> {
                setX.accept(v);
                onValueChanged.run();
            }, min, max, step), baseY);
            addEntry(createSlider(centerX, baseY, valueY, v -> {
                setY.accept(v);
                onValueChanged.run();
            }, min, max, step), baseY);
            addEntry(createSlider(centerX + spacing, baseY, valueZ, v -> {
                setZ.accept(v);
                onValueChanged.run();
            }, min, max, step), baseY);
            return baseY;
        }

        baseY += 12;
        addEntry(createAxisInput(centerX - spacing, baseY, labelX, valueX, min, max, step, setX, onValueChanged), baseY);
        addEntry(createAxisInput(centerX, baseY, labelY, valueY, min, max, step, setY, onValueChanged), baseY);
        addEntry(createAxisInput(centerX + spacing, baseY, labelZ, valueZ, min, max, step, setZ, onValueChanged), baseY);
        return baseY;
    }

    protected AbstractWidget createAxisInput(
            int x,
            int baseY,
            Component label,
            float initialValue,
            float min,
            float max,
            float step,
            Consumer<Float> setter,
            Runnable onValueChanged
    ) {
        int width = 60;
        int height = 20;
        int labelY = baseY - 10;
        addEntry(createTextLabel(x, labelY, label, TextLabel.Align.CENTER, 0xFFFFFF, false), labelY);
        //#if MC_VERSION >= 12000
        EditBox box = new EditBox(this.font, x - width / 2, baseY, width, height, Component.empty());
        //#else
        //$$ EditBox box = new EditBox(this.font, x - width / 2, baseY, width, height, ComponentHelper.empty());
        //#endif
        box.setValue(formatValue(initialValue));
        box.setResponder(text -> {
            Float value = parseFloat(text);
            if (value == null) {
                return;
            }
            float snapped = snap(value, min, max, step);
            setter.accept(snapped);
            onValueChanged.run();
        });
        this.addRenderableWidget(box);
        return box;
    }

    protected SliderWidget createSlider(int cx, int baseY, float initialValue, Consumer<Float> setter, float min, float max, float step) {
        //#if MC_VERSION >= 12000
        SliderWidget slider = new SliderWidget(cx - 30, baseY, 60, 20, Component.empty(), initialValue, min, max, step, setter);
        //#else
        //$$ SliderWidget slider = new SliderWidget(cx - 30, baseY, 60, 20, ComponentHelper.empty(), initialValue, min, max, step, setter);
        //#endif
        this.addRenderableWidget(slider);
        return slider;
    }

    protected TextLabel createTextLabel(int x, int y, Component text, TextLabel.Align align, int color, boolean bold) {
        TextLabel label = new TextLabel(x, y, text, align, color, bold);
        this.addRenderableWidget(label);
        return label;
    }

    /** 按当前面板宽度换行，窄窗口下提示文字也能完整显示。 */
    protected int addWrappedText(int x, int y, int width, Component message, int color) {
        String remaining = message.getString();
        while (!remaining.isEmpty()) {
            String line = font.plainSubstrByWidth(remaining, Math.max(1, width));
            if (line.isEmpty()) break;
            addEntry(createTextLabel(x, y, ComponentHelper.literal(line), TextLabel.Align.LEFT, color, false), y);
            remaining = remaining.substring(line.length()).stripLeading();
            y += 12;
        }
        return y;
    }

    protected void addEntry(AbstractWidget widget, int baseY) {
        addEntry(widget, baseY, null);
    }

    protected void addEntry(AbstractWidget widget, int baseY, Object focusKey) {
        entries.add(new ScrollEntry(widget, baseY, focusKey));
    }

    protected Button addButton(int x, int y, int width, int height, Component label, Button.OnPress onPress) {
        //#if MC_VERSION >= 11903
        Button button = Button.builder(label, onPress).bounds(x, y, width, height).build();
        //#else
        //$$ Button button = new Button(x, y, width, height, label, onPress);
        //#endif
        addRenderableWidget(button);
        return button;
    }

    protected Button addFixedWidget(Button button) {
        addRenderableWidget(button);
        fixedWidgets.add(button);
        return button;
    }

    //#if MC_VERSION >= 12000
    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        GraphicContext g = GraphicContext.of(graphics);
        //#else
        //$$ @Override
        //$$ public void render(com.mojang.blaze3d.vertex.PoseStack poseStack, int mouseX, int mouseY, float partialTick) {
        //$$     GraphicContext g = GraphicContext.of(poseStack);
        //#endif
        if (pendingRebuild) rebuildConfigWidgets();
        if (Minecraft.getInstance().level == null || (frame == null && !keepsWorldVisible())) {
            //#if MC_VERSION >= 12000
            renderBackground(graphics);
            //#else
            //$$ renderBackground(poseStack);
            //#endif
        }
        if (frame != null && !keepsWorldVisible()) g.fill(0, 0, width, height, 0x66000000);
        renderPanelBackground(g);

        for (ScrollEntry entry : entries) entry.applyScroll(scrollOffset);
        for (AbstractWidget widget : fixedWidgets) {
            renderFixedWidget(g, widget, mouseX, mouseY, partialTick);
        }
        if (activeTabButton != null && activeTabButton.getWidth() > 6) {
            int x = widgetX(activeTabButton);
            int y = widgetY(activeTabButton) + activeTabButton.getHeight();
            g.fill(x + 3, y - 3, x + activeTabButton.getWidth() - 3, y - 1, ConfigScreenFrame.ACCENT);
        }

        if (getContentRight() > getContentLeft() && getContentBottom() > getContentTop()) {
            g.enableScissor(getContentLeft(), getContentTop(), getContentRight(), getContentBottom());
            try {
                for (ScrollEntry entry : entries) {
                    int y = entry.baseY + scrollOffset;
                    if (frame == null || (y < getContentBottom() && y + Math.max(9, entry.widget.getHeight()) > getContentTop())) {
                        renderScrollableEntry(g, entry.widget, y, mouseX, mouseY, partialTick);
                    }
                }
                if (frame != null && frame.well()) drawScrollFade(g);
            } finally {
                g.disableScissor();
            }
        }
        renderScrollbar(g, mouseX, mouseY);
        renderContentTooltip(g, mouseX, mouseY);
    }

    protected void renderFixedWidget(GraphicContext g, AbstractWidget widget, int mouseX, int mouseY, float delta) {
        widget.render(g.asMinecraft(), mouseX, mouseY, delta);
        if (frame != null && widget == getFocused()) drawFocus(g, widget);
    }

    protected void renderScrollableEntry(GraphicContext g, AbstractWidget widget, int y, int mouseX, int mouseY, float delta) {
        widget.render(g.asMinecraft(), mouseX, mouseY, delta);
        if (frame != null && widget == getFocused()) drawFocus(g, widget);
    }

    protected void renderContentTooltip(GraphicContext g, int mouseX, int mouseY) {
    }

    protected void drawTooltip(GraphicContext g, Component message, int mouseX, int mouseY) {
        //#if MC_VERSION >= 12000
        g.asMinecraft().renderTooltip(font, font.split(message, Math.max(1, Math.min(240, width - 16))), mouseX, mouseY);
        //#else
        //$$ renderTooltip(g.asMinecraft(), message, mouseX, mouseY);
        //#endif
    }

    protected void drawFocus(GraphicContext g, AbstractWidget widget) {
        if (!widget.active || !widget.visible || widget.getWidth() <= 0 || widget.getHeight() <= 0) return;
        int x = widgetX(widget), y = widgetY(widget);
        ConfigScreenFrame.outline(g, x - 1, y - 1, x + widget.getWidth() + 1, y + widget.getHeight() + 1,
                ConfigScreenFrame.ACCENT);
    }

    protected static int widgetX(AbstractWidget widget) {
        //#if MC_VERSION >= 11903
        return widget.getX();
        //#else
        //$$ return widget.x;
        //#endif
    }

    protected static int widgetY(AbstractWidget widget) {
        //#if MC_VERSION >= 11903
        return widget.getY();
        //#else
        //$$ return widget.y;
        //#endif
    }

    protected boolean insideViewport(double x, double y) {
        return x >= getContentLeft() && x < getContentRight() && y >= getContentTop() && y < getContentBottom();
    }

    protected boolean isDraggingScrollbar() {
        return draggingScrollbar;
    }

    private void rebuildConfigWidgets() {
        int focusedTab = tabButtons.indexOf(getFocused());
        Object focusKey = null;
        for (ScrollEntry entry : entries) {
            if (entry.widget == getFocused()) {
                focusKey = entry.focusKey;
                break;
            }
        }
        pendingRebuild = false;
        if (focusedTab >= 0) setFocused(null);
        clearWidgets();
        init();
        if (focusedTab >= 0 && focusedTab < tabButtons.size()) setFocused(tabButtons.get(focusedTab));
        if (focusKey == null) return;
        for (ScrollEntry entry : entries) {
            if (entry.focusKey == focusKey) {
                setFocused(entry.widget);
                revealFocus();
                break;
            }
        }
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        boolean handled = super.keyPressed(keyCode, scanCode, modifiers);
        if ((frame != null || keepsWorldVisible()) && handled && keyCode == GLFW.GLFW_KEY_TAB) revealFocus();
        return handled;
    }

    protected final void revealFocus() {
        for (ScrollEntry entry : entries) {
            if (entry.widget != getFocused()) continue;
            int visibleTop = getContentTop();
            int visibleBottom = getContentBottom() - entry.widget.getHeight();
            int y = entry.baseY + scrollOffset;
            int target = Mth.clamp(y, visibleTop, Math.max(visibleTop, visibleBottom));
            scrollOffset = Mth.clamp(scrollOffset + target - y, -getMaxScroll(), 0);
            break;
        }
    }

    private int getContentHeight() {
        int padding = scrollContentPadding();
        return Math.max(0, getActualContentBottom() + padding - getContentTop());
    }

    protected int scrollContentPadding() { return frame == null ? 0 : frame.verticalPadding() - 1; }

    protected final int getMaxScroll() {
        return Math.max(0, getContentHeight() - (getContentBottom() - getContentTop()));
    }

    private void drawScrollFade(GraphicContext g) {
        int maxScroll = getMaxScroll();
        if (maxScroll == 0) return;
        int size = Math.min(8, Math.max(0, (getContentBottom() - getContentTop()) / 2));
        for (int i = 0; i < size; i++) {
            int alpha = (128 * (size - i) / size) << 24;
            if (scrollOffset < 0) {
                int y = getContentTop() + i;
                g.fill(getContentLeft(), y, getContentRight(), y + 1, alpha);
            }
            if (scrollOffset > -maxScroll) {
                int y = getContentBottom() - i;
                g.fill(getContentLeft(), y - 1, getContentRight(), y, alpha);
            }
        }
    }

    private Scrollbar scrollbar() {
        int maxScroll = getMaxScroll();
        int x = scrollbarX();
        int w = scrollbarWidth();
        int top = getContentTop() + scrollbarInset();
        int bottom = getContentBottom() - scrollbarInset();
        int visibleHeight = getContentBottom() - getContentTop();
        int trackHeight = bottom - top;
        if (maxScroll <= 0 || trackHeight <= 1) return null;
        int thumbHeight = Mth.clamp(Math.round(trackHeight * (float) visibleHeight / getContentHeight()),
                Math.min(scrollbarMinimumThumb(), trackHeight - 1), trackHeight - 1);
        int travel = trackHeight - thumbHeight;
        int thumbY = top + Math.round(travel * (float) -scrollOffset / maxScroll);
        return new Scrollbar(x, w, top, bottom, thumbY, thumbHeight, travel, maxScroll);
    }

    private void renderScrollbar(GraphicContext g, int mouseX, int mouseY) {
        Scrollbar bar = scrollbar();
        if (bar == null) return;
        renderScrollbar(g, bar, mouseX, mouseY);
    }

    protected int scrollbarX() { return frame == null ? getContentRight() + 2 : frame.scrollbarX(); }
    protected int scrollbarWidth() { return frame == null ? 4 : 8; }
    protected int scrollbarInset() { return frame == null ? 0 : 1; }
    protected int scrollbarMinimumThumb() { return frame == null ? 10 : 20; }

    protected void renderScrollbar(GraphicContext g, Scrollbar bar, int mouseX, int mouseY) {
        int x = bar.x(), right = x + bar.width(), y = bar.thumbY(), end = y + bar.thumbHeight();
        if (frame == null) {
            g.fill(x, bar.top(), right, bar.bottom(), 0x30FFFFFF);
            g.fill(x, y, right, end, 0x99FFFFFF);
        } else {
            g.fill(x, bar.top(), right, bar.bottom(), 0x99080A0F);
            boolean hover = bar.contains(mouseX, mouseY) && bar.onThumb(mouseY);
            int color = draggingScrollbar ? ConfigScreenFrame.ACCENT : hover ? 0xFF7E8BA3 : 0xFF5A6578;
            g.fill(x + 1, y, right - 1, end, color);
            g.fill(x + 1, y, right - 1, y + 1, 0x40FFFFFF);
        }
    }

    protected record Scrollbar(int x, int width, int top, int bottom, int thumbY, int thumbHeight, int travel, int maxScroll) {
        boolean contains(double mx, double my) {
            return mx >= x && mx < x + width && my >= top && my < bottom;
        }

        boolean onThumb(double my) {
            return my >= thumbY && my < thumbY + thumbHeight;
        }
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        Scrollbar bar = button == 0 ? scrollbar() : null;
        if (bar != null && bar.contains(mouseX, mouseY)) {
            if (bar.onThumb(mouseY)) {
                draggingScrollbar = true;
                dragScrollOffset = (int) (mouseY - bar.thumbY());
            } else {
                int page = (getContentBottom() - getContentTop()) / 2;
                scrollOffset = Mth.clamp(scrollOffset + (mouseY < bar.thumbY() ? page : -page), -bar.maxScroll(), 0);
            }
            return true;
        }
        // 裁切区与点击区共用边界，滚动内容不会盖住固定导航按钮。
        if (insideViewport(mouseX, mouseY)) {
            for (ScrollEntry entry : entries) {
                entry.applyScroll(scrollOffset);
                if (entry.widget.mouseClicked(mouseX, mouseY, button)) {
                    setFocused(entry.widget); if (button == 0) setDragging(true); return true;
                }
            }
        } else {
            for (AbstractWidget widget : fixedWidgets) if (widget.mouseClicked(mouseX, mouseY, button)) {
                setFocused(widget); if (button == 0) setDragging(true); return true;
            }
        }
        return false;
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        draggingScrollbar = false;
        return super.mouseReleased(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (draggingScrollbar && button == 0) {
            Scrollbar bar = scrollbar();
            if (bar != null) {
                double ratio = (mouseY - bar.top() - dragScrollOffset) / bar.travel();
                scrollOffset = -Math.round((float) Mth.clamp(ratio, 0.0, 1.0) * bar.maxScroll());
            }
            return true;
        }
        return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double delta) {
        int maxScroll = getMaxScroll();

        if (maxScroll <= 0) {
            scrollOffset = 0;
            return false;
        }

        scrollOffset += (int) (delta * 12);

        scrollOffset = Mth.clamp(scrollOffset, -maxScroll, 0);
        return true;
    }

    protected void renderPanelBackground(GraphicContext g) {
        if (frame != null) {
            frame.draw(g, font, getTitle());
        } else {
            g.fill(getPanelLeft(), getPanelTop(), getPanelRight(), getPanelBottom(), 0xCCFFFFFF);
            g.drawCenteredString(font, getTitle(), width / 2, Math.max(4, getPanelTop() - 18), 0xFFFFFFFF);
        }
    }

    protected int getPanelLeft() { return frame == null ? 40 : frame.left(); }
    protected int getPanelRight() { return frame == null ? width - 40 : frame.right(); }
    protected int getPanelTop() { return frame == null ? 30 : frame.top(); }
    protected int getPanelBottom() { return frame == null ? height - 60 : frame.bottom(); }
    protected int getContentPadding() { return 12; }
    protected int getLayoutMargin() { return (int) (width * .1); }

    protected int getContentLeft() {
        return frame == null ? getPanelLeft() + getContentPadding() : frame.wellLeft() + 1;
    }

    protected int getContentRight() {
        return frame == null ? getPanelRight() - getContentPadding()
                : frame.scrollbarX();
    }

    protected int getContentTop() {
        return frame == null ? getPanelTop() + getContentPadding() + 12 : frame.wellTop() + 1;
    }

    protected int getContentBottom() {
        return frame == null ? getPanelBottom() - getContentPadding() : frame.wellBottom() - 1;
    }

    protected int getActualContentBottom() {
        int bottom = 0;
        for (ScrollEntry entry : entries) {
            int height = frame != null && entry.widget instanceof TextLabel ? 9 : entry.widget.getHeight();
            bottom = Math.max(bottom, entry.baseY + height);
        }
        return bottom;
    }

    protected Float parseFloat(String text) {
        try {
            return Float.parseFloat(text);
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    protected float snap(float value, float min, float max, float step) {
        float clamped = Mth.clamp(value, min, max);
        if (step <= 0) {
            return clamped;
        }
        return Math.round(clamped / step) * step;
    }

    protected String formatValue(float value) {
        return String.format("%.4f", value);
    }

    protected static class ContentLayout {
        private final BasicConfigScreen screen;
        public final int centerX;
        public final int areaLeft;
        public final int areaRight;
        public final int contentWidth;
        public final int labelWidth;
        public final int fieldWidth;
        public int y;

        private ContentLayout(BasicConfigScreen screen) {
            this.screen = screen;
            this.centerX = screen.width / 2;
            ConfigScreenFrame frame = screen.frame;
            this.y = frame == null ? screen.getContentTop() : frame.wellTop() + frame.verticalPadding();
            this.areaLeft = frame == null ? screen.getPanelLeft() + screen.getLayoutMargin() : frame.contentLeft();
            this.areaRight = frame == null ? screen.getPanelRight() - screen.getLayoutMargin() : frame.contentRight();
            this.contentWidth = areaRight - areaLeft;
            this.labelWidth = (int) (contentWidth * 0.4f);
            this.fieldWidth = contentWidth - labelWidth;
        }

        public BasicConfigScreen screen() {
            return screen;
        }
    }

    protected static class TextLabel extends AbstractWidget {
        public enum Align {LEFT, CENTER, RIGHT}

        private final Component text;
        private final int color;
        private final boolean bold;
        private final Align align;

        public TextLabel(int x, int y, Component text, Align align, int color, boolean bold) {
            //#if MC_VERSION >= 12000
            super(x, y, 0, 0, Component.empty());
            //#else
            //$$ super(x, y, 0, 0, ComponentHelper.empty());
            //#endif
            this.text = text;
            this.align = align;
            this.color = color;
            this.bold = bold;
        }

        //#if MC_VERSION >= 12000
        @Override
        public void renderWidget(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
            renderLabel(GraphicContext.of(graphics));
        }
        //#elseif MC_VERSION >= 11904
        //$$ @Override
        //$$ public void renderWidget(com.mojang.blaze3d.vertex.PoseStack poseStack, int mouseX, int mouseY, float partialTick) {
        //$$     renderLabel(GraphicContext.of(poseStack));
        //$$ }
        //#elseif MC_VERSION >= 11903
        //$$ @Override
        //$$ public void renderButton(com.mojang.blaze3d.vertex.PoseStack poseStack, int mouseX, int mouseY, float partialTick) {
        //$$     renderLabel(GraphicContext.of(poseStack));
        //$$ }
        //#else
        //$$ @Override
        //$$ public void render(com.mojang.blaze3d.vertex.PoseStack poseStack, int mouseX, int mouseY, float partialTick) {
        //$$     renderLabel(GraphicContext.of(poseStack));
        //$$ }
        //#endif

        protected void renderLabel(GraphicContext g) {
            var font = Minecraft.getInstance().font;
            //#if MC_VERSION >= 11903
            int x = this.getX();
            int y = this.getY();
            //#else
            //$$ int x = this.x;
            //$$ int y = this.y;
            //#endif
            int drawX = x;
            int textWidth = font.width(text.getString());
            switch (align) {
                case CENTER -> drawX = x - textWidth / 2;
                case RIGHT -> drawX = x - textWidth;
                case LEFT -> drawX = x;
            }
            if (bold) {
                g.drawString(font, text.copy().withStyle(style -> style.withBold(true)), drawX, y, color, false);
            } else {
                g.drawString(font, text, drawX, y, color, false);
            }
        }

        //#if MC_VERSION >= 11903
        @Override
        protected void updateWidgetNarration(@NotNull NarrationElementOutput narrationElementOutput) {
        }
        //#else
        //$$ @Override
        //$$ public void updateNarration(@NotNull NarrationElementOutput narrationElementOutput) {
        //$$ }
        //#endif
    }

    protected static class ScrollEntry {
        final AbstractWidget widget;
        final int baseY;

        final Object focusKey;

        ScrollEntry(AbstractWidget widget, int baseY, Object focusKey) {
            this.widget = widget;
            this.baseY = baseY;
            this.focusKey = focusKey;
        }

        void applyScroll(int offset) {
            //#if MC_VERSION >= 11903
            widget.setY(baseY + offset);
            //#else
            //$$ if (widget instanceof ConfigWidget) { ((ConfigWidget) widget).setY(baseY + offset); }
            //$$ else if (widget instanceof ConfigRow) { ((ConfigRow) widget).setY(baseY + offset); }
            //$$ else if (widget instanceof SliderWidget) { ((SliderWidget) widget).setY(baseY + offset); }
            //$$ else { widget.y = baseY + offset; }
            //#endif
        }
    }
}

