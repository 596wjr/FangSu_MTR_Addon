package com.fangsu.ui;

import com.fangsu.mappings.ComponentHelper;
import com.fangsu.utils.GraphicContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;

/** 通用配置页的尺寸和外框。自有布局的页面继续使用自己的边界。 */
record ConfigScreenFrame(int left, int top, int right, int bottom, int headerHeight, int footerHeight,
                         int gap, int verticalPadding, boolean well, boolean compact) {
    static final int LABEL_COLOR = 0xFFDCE3EE;
    static final int BODY_COLOR = 0xFFE8ECF3;
    static final int HINT_COLOR = 0xFF8E99AB;
    static final int DISABLED_COLOR = 0xFF6B7385;
    static final int ACCENT = 0xFF569DFF;
    static final int FOCUS_ROW = 0x26569DFF;
    static final int ROW_HOVER = 0x12FFFFFF;
    static final int ROW_LINE = 0x10FFFFFF;
    private static final int BORDER = 0xFF05070B;
    private static final int BAND = 0xF01E2430;
    private static final int DIVIDER = 0xFF3A4458;
    private static final int TAB_BAND_HEIGHT = 27;

    static ConfigScreenFrame create(int width, int height, int preferredWidth, int contentHeight,
                                    boolean well, boolean footer, boolean tabs) {
        int margin = Mth.clamp(Math.round(width * 0.04f), 6, 40);
        int panelWidth = Math.max(1, Math.min(preferredWidth, width - 2 * margin));
        int verticalMargin = Mth.clamp(Math.round(height * 0.05f), 4, 20);
        int maxHeight = Math.max(1, height - 2 * verticalMargin);
        boolean compact = maxHeight < 170;
        int headerHeight = (compact ? 22 : 28) + (tabs ? TAB_BAND_HEIGHT : 0);
        int footerHeight = footer ? (compact ? 30 : 36) : 0;
        int gap = compact ? 3 : 6;
        int padding = compact ? 4 : 8;
        int naturalHeight = headerHeight + footerHeight + 2 * (gap + padding) + contentHeight;
        int panelHeight = contentHeight < 0 ? maxHeight : Mth.clamp(naturalHeight, Math.min(132, maxHeight), maxHeight);
        int left = (width - panelWidth) / 2;
        int top = verticalMargin + (maxHeight - panelHeight) / 3;
        return new ConfigScreenFrame(left, top, left + panelWidth, top + panelHeight, headerHeight, footerHeight,
                gap, padding, well, compact);
    }

    int wellLeft() { return left + 8; }
    int wellRight() { return right - 8; }
    int wellTop() { return top + headerHeight + gap; }
    int wellBottom() { return Math.max(wellTop() + 1, footerTop() - gap); }
    int footerTop() { return bottom - footerHeight; }
    int contentLeft() { return left + 18; }
    int contentRight() { return right - (well ? 20 : 18); }
    int scrollbarX() { return wellRight() - 9; }
    int tabY() { return top + headerHeight - 24; }
    int buttonY() { return footerTop() + (compact ? 5 : 8); }

    int buttonWidth(int count) {
        int available = right - left - 16 - (count - 1) * 8;
        return Math.min(Math.max(1, available / count), Mth.clamp((available - 16) / count, 60, 140));
    }

    void draw(GraphicContext g, Font font, Component title) {
        g.fill(left + 1, top, right - 1, top + 1, BORDER);
        g.fill(left, top + 1, left + 1, bottom - 1, BORDER);
        g.fill(right - 1, top + 1, right, bottom - 1, BORDER);
        g.fill(left + 1, bottom - 1, right - 1, bottom, BORDER);
        g.fill(left + 1, top + 1, right - 1, bottom - 1, 0xEB161A22);
        int headerBottom = top + headerHeight;
        g.fill(left + 1, top + 1, right - 1, headerBottom - 1, BAND);
        g.fill(left + 1, headerBottom - 1, right - 1, headerBottom, DIVIDER);
        g.fill(left + 1, headerBottom, right - 1, headerBottom + 1, 0x40000000);
        if (footerHeight > 0) {
            g.fill(left + 1, footerTop() + 1, right - 1, bottom - 1, BAND);
            g.fill(left + 1, footerTop(), right - 1, footerTop() + 1, DIVIDER);
            g.fill(left + 1, footerTop() - 1, right - 1, footerTop(), 0x40000000);
        }
        g.fill(left + 1, top + 1, right - 1, top + 2, 0x22FFFFFF);
        g.fill(left + 1, top + 2, left + 2, bottom - 1, 0x22FFFFFF);
        int center = (left + right) / 2;
        g.drawCenteredString(font, fit(font, title, right - left - 24), center, top + (compact ? 7 : 10), 0xFFFFFFFF);
        if (!compact) g.fill(center - 10, top + 21, center + 10, top + 23, ACCENT);
        if (well) {
            int x1 = wellLeft(), x2 = wellRight(), y1 = wellTop(), y2 = wellBottom();
            g.fill(x1, y1, x2, y2, 0x59000000);
            g.fill(x1, y1, x2, y1 + 1, 0xFF080A0F);
            g.fill(x1, y1 + 1, x1 + 1, y2, 0xFF080A0F);
            g.fill(x1 + 1, y2 - 1, x2, y2, 0x1FFFFFFF);
            g.fill(x2 - 1, y1 + 1, x2, y2 - 1, 0x1FFFFFFF);
        }
    }

    static Component fit(Font font, Component text, int width) {
        if (font.width(text) <= width) return text;
        String visible = font.plainSubstrByWidth(text.getString(), Math.max(0, width - font.width("…")));
        return ComponentHelper.literal(visible + "…");
    }

    static void outline(GraphicContext g, int left, int top, int right, int bottom, int color) {
        g.fill(left, top, right, top + 1, color);
        g.fill(left, bottom - 1, right, bottom, color);
        g.fill(left, top + 1, left + 1, bottom - 1, color);
        g.fill(right - 1, top + 1, right, bottom - 1, color);
    }

    static final class FooterButton extends Button {
        private final boolean primary;

        FooterButton(int x, int y, int width, Component label, OnPress onPress, boolean primary) {
            //#if MC_VERSION >= 11903
            super(x, y, width, 20, label, onPress, DEFAULT_NARRATION);
            //#else
            //$$ super(x, y, width, 20, label, onPress);
            //#endif
            this.primary = primary;
        }

        //#if MC_VERSION >= 12000
        @Override
        public void renderWidget(net.minecraft.client.gui.GuiGraphics graphics, int mouseX, int mouseY, float delta) {
            draw(GraphicContext.of(graphics));
        }
        //#elseif MC_VERSION >= 11904
        //$$ @Override
        //$$ public void renderWidget(com.mojang.blaze3d.vertex.PoseStack pose, int mouseX, int mouseY, float delta) {
        //$$     draw(GraphicContext.of(pose));
        //$$ }
        //#else
        //$$ @Override
        //$$ public void renderButton(com.mojang.blaze3d.vertex.PoseStack pose, int mouseX, int mouseY, float delta) {
        //$$     draw(GraphicContext.of(pose));
        //$$ }
        //#endif

        private void draw(GraphicContext g) {
            Font font = Minecraft.getInstance().font;
            int x = BasicConfigScreen.widgetX(this);
            int y = BasicConfigScreen.widgetY(this);
            int right = x + getWidth();
            int bottom = y + getHeight();
            boolean highlighted = isHoveredOrFocused();
            int background = BAND;
            int border = DIVIDER;
            if (active && primary) {
                background = highlighted ? 0xFF2B3950 : 0xFF222C3C;
                border = highlighted ? 0xFF7B9EC9 : 0xFF5876A1;
            } else if (active) {
                background = highlighted ? 0xFF292F3A : 0xFF232830;
                border = highlighted ? 0xFF67788E : 0xFF454E60;
            }
            g.fill(x, y, right, bottom, background);
            outline(g, x, y, right, bottom, border);
            g.drawString(font, getMessage(), x + (getWidth() - font.width(getMessage())) / 2,
                    y + (getHeight() - 8) / 2, active ? BODY_COLOR : DISABLED_COLOR, false);
        }
    }
}
