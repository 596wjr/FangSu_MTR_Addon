package com.fangsu.extraConfig;

import com.fangsu.mappings.ComponentHelper;
//#if MC_VERSION >= 12000
import net.minecraft.client.gui.GuiGraphics;
//#endif
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.network.chat.Component;

import java.util.Arrays;
import java.util.List;
import java.util.function.Consumer;

public class CompoundWidget extends AbstractWidget {

    private final List<AbstractWidget> children;
    private AbstractWidget focusedChild;

    public CompoundWidget(AbstractWidget... widgets) {
        //#if MC_VERSION >= 11903
        super(widgets[0].getX(), widgets[0].getY(), calcWidth(widgets), widgets[0].getHeight(), Component.empty());
        //#else
        //$$ super(widgets[0].x, widgets[0].y, calcWidth(widgets), widgets[0].getHeight(), ComponentHelper.empty());
        //#endif
        this.children = Arrays.asList(widgets);
    }

    //#if MC_VERSION >= 12000
    @Override
    public void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partial) {
        for (AbstractWidget w : children) {
            if (w.visible) {
                w.render(g, mouseX, mouseY, partial);
            }
        }
    }
    //#elseif MC_VERSION >= 11904
    //$$@Override
    //$$public void renderWidget(com.mojang.blaze3d.vertex.PoseStack poseStack, int mouseX, int mouseY, float partial) {
    //$$    for (AbstractWidget w : children) {
    //$$        if (w.visible) {
    //$$            w.render(poseStack, mouseX, mouseY, partial);
    //$$        }
    //$$    }
    //$$}
    //#elseif MC_VERSION >= 11903
    //$$@Override
    //$$public void renderButton(com.mojang.blaze3d.vertex.PoseStack poseStack, int mouseX, int mouseY, float partial) {
    //$$    for (AbstractWidget w : children) {
    //$$        if (w.visible) {
    //$$            w.render(poseStack, mouseX, mouseY, partial);
    //$$        }
    //$$    }
    //$$}
    //#else
    //$$@Override
    //$$public void render(com.mojang.blaze3d.vertex.PoseStack poseStack, int mouseX, int mouseY, float partial) {
    //$$    for (AbstractWidget w : children) {
    //$$        if (w.visible) {
    //$$            w.render(poseStack, mouseX, mouseY, partial);
    //$$        }
    //$$    }
    //$$}
    //#endif

    void forEachControl(Consumer<AbstractWidget> visitor) {
        ConfigWidget.visitControls(children, visitor);
    }

    AbstractWidget controlAt(double x, double y) {
        for (AbstractWidget child : children) {
            if (child.visible && child.isMouseOver(x, y)) return child;
        }
        return null;
    }

    AbstractWidget focusedControl() {
        if (focusedChild != null && focusedChild.visible) return focusedChild;
        for (AbstractWidget child : children) {
            if (child.visible && child.active) return child;
        }
        return null;
    }

    //#if MC_VERSION >= 11904
    @Override
    public void setFocused(boolean focused) {
        super.setFocused(focused);
        if (!focused) focusChild(null);
        else if (focusedChild == null) focusChild(focusedControl());
    }
    //#endif

    //#if MC_VERSION >= 11903
    @Override
    public void setY(int y) {
        int delta = y - getY();
        super.setY(y);
        if (delta != 0) for (AbstractWidget child : children) child.setY(child.getY() + delta);
    }
    //#else
    //$$ public void setY(int y) {
    //$$     int delta = y - this.y;
    //$$     this.y = y;
    //$$     if (delta == 0) return;
    //$$     for (AbstractWidget child : children) {
    //$$         if (child instanceof SliderWidget slider) slider.setY(child.y + delta);
    //$$         else child.y += delta;
    //$$     }
    //$$ }
    //#endif

    private void focusChild(AbstractWidget child) {
        focusedChild = child;
        for (AbstractWidget widget : children) ConfigWidget.updateChildFocus(widget, widget == child);
    }

    @Override
    public boolean mouseClicked(double x, double y, int btn) {
        for (AbstractWidget w : children) {
            if (w.visible && w.mouseClicked(x, y, btn)) {
                focusChild(w);
                return true;
            }
        }
        return false;
    }

    @Override
    public boolean mouseDragged(double x, double y, int btn, double dx, double dy) {
        return focusedChild != null && focusedChild.visible && focusedChild.mouseDragged(x, y, btn, dx, dy);
    }

    @Override
    public boolean mouseReleased(double x, double y, int btn) {
        return focusedChild != null && focusedChild.mouseReleased(x, y, btn);
    }

    @Override
    public boolean keyPressed(int key, int sc, int mod) {
        return focusedChild != null && focusedChild.visible && focusedChild.keyPressed(key, sc, mod);
    }

    @Override
    public boolean charTyped(char codePoint, int modifiers) {
        return focusedChild != null && focusedChild.visible && focusedChild.charTyped(codePoint, modifiers);
    }

    //#if MC_VERSION >= 11903
    @Override
    protected void updateWidgetNarration(NarrationElementOutput narration) {
    }
    //#else
    //$$ @Override
    //$$ public void updateNarration(NarrationElementOutput narration) {
    //$$ }
    //#endif

    private static int calcWidth(AbstractWidget[] ws) {
        int minX = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE;
        for (AbstractWidget w : ws) {
            //#if MC_VERSION >= 11903
            minX = Math.min(minX, w.getX());
            maxX = Math.max(maxX, w.getX() + w.getWidth());
            //#else
            //$$ minX = Math.min(minX, w.x);
            //$$ maxX = Math.max(maxX, w.x + w.getWidth());
            //#endif
        }
        return maxX - minX;
    }
}

