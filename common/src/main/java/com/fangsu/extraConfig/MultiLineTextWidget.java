package com.fangsu.extraConfig;

import com.fangsu.mappings.ComponentHelper;
import com.fangsu.utils.GraphicContext;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

/**
 * 浠呬綔涓?UI 鎺т欢锛屼笉璐熻矗淇濆瓨
 */
//#if MC_VERSION >= 11903
public class MultiLineTextWidget extends net.minecraft.client.gui.components.MultiLineEditBox {
//#else
//$$public class MultiLineTextWidget extends AbstractMultiLineEditBox {
//#endif

    private boolean customBackground;
    private int customTextColor;

    public MultiLineTextWidget(
            int x, int y, int w, int h,
            String initial,
            java.util.function.Consumer<String> onChanged
    ) {
        //#if MC_VERSION >= 11903
        super(
                Minecraft.getInstance().font,
                x, y, w, h,
                Component.empty(),
                Component.empty()
        );
        this.setValue(initial);
        if (onChanged != null) {
            this.setValueListener(onChanged);
        }
        //#else
        //$$ super(Minecraft.getInstance().font, x, y, w, h, ComponentHelper.empty());
        //$$ this.setValue(initial);
        //$$ if (onChanged != null) {
        //$$     this.setValueListener(onChanged);
        //$$ }
        //#endif
    }

    /**
     * UI 鍏抽棴鏃剁敱 ConfigEntry 涓诲姩璇诲彇
     */
    public String getText() {
        return this.getValue();
    }

    /** 由配置页绘制边框与底色，保留原有编辑、选区和滚动。 */
    public void useCustomBackground(int textColor) {
        customBackground = true;
        customTextColor = textColor;
    }

    //#if MC_VERSION >= 12000
    @Override
    protected void renderBackground(net.minecraft.client.gui.GuiGraphics graphics) {
        if (!customBackground) super.renderBackground(graphics);
    }
    //#elseif MC_VERSION >= 11903
    // 1.19.3/4 的背景方法是私有的。自定义底色时只绘制编辑内容和滚动条。
    //$$ @Override
    //#if MC_VERSION >= 11904
    //$$ public void renderWidget(com.mojang.blaze3d.vertex.PoseStack pose, int mouseX, int mouseY, float delta) {
    //$$     if (!customBackground) {
    //$$         super.renderWidget(pose, mouseX, mouseY, delta);
    //#else
    //$$ public void renderButton(com.mojang.blaze3d.vertex.PoseStack pose, int mouseX, int mouseY, float delta) {
    //$$     if (!customBackground) {
    //$$         super.renderButton(pose, mouseX, mouseY, delta);
    //#endif
    //$$         return;
    //$$     }
    //$$     if (!visible) return;
    //$$     GraphicContext graphics = GraphicContext.of(pose);
    //$$     graphics.enableScissor(getX() + 1, getY() + 1, getX() + getWidth() - 1, getY() + getHeight() - 1);
    //$$     pose.pushPose();
    //$$     try {
    //$$         pose.translate(0, -scrollAmount(), 0);
    //$$         renderContents(pose, mouseX, mouseY, delta);
    //$$     } finally {
    //$$         pose.popPose();
    //$$         graphics.disableScissor();
    //$$     }
    //$$     renderDecorations(pose);
    //$$ }
    //#else
    //$$ @Override
    //$$ public void render(com.mojang.blaze3d.vertex.PoseStack pose, int mouseX, int mouseY, float delta) {
    //$$     if (!customBackground) {
    //$$         super.render(pose, mouseX, mouseY, delta);
    //$$     } else {
    //$$         String text = font.plainSubstrByWidth(getValue(), Math.max(1, getWidth() - 8));
    //$$         GraphicContext.of(pose).drawString(font, text, x + 4, y + (getHeight() - 8) / 2,
    //$$                 customTextColor, false);
    //$$     }
    //$$ }
    //#endif
}

