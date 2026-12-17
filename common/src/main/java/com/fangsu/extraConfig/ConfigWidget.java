package com.fangsu.extraConfig;

import com.fangsu.mappings.ComponentHelper;
import com.fangsu.mappings.LocalComponent;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

public class ConfigWidget extends AbstractWidget {

    private final List<AbstractWidget> children = new ArrayList<>();
    private final int labelWidth;
    private boolean showLabel = true;
    private AbstractWidget focusedChild;
    private int labelColor=0x202020;
    public ConfigWidget setLabelColor(int color) {
        labelColor = color;
        for (AbstractWidget child : children) {
            if (child instanceof ConfigWidget row) row.setLabelColor(color);
        }
        return this;
    }

    public ConfigWidget(
            int x,
            int y,
            int width,
            int height,
            int labelWidth,
            Component title,
            AbstractWidget... widgets
    ) {
        super(x, y, width, height, title);
        this.labelWidth = labelWidth;
        for (AbstractWidget w : widgets) {
            this.children.add(w);
        }
    }

    /** 表单统一绘制标签，外层行包含窄屏下放在字段上方的标题。 */
    public ConfigWidget asFormRow(int labelHeight) {
        showLabel = false;
        height += labelHeight;
        //#if MC_VERSION >= 11903
        super.setY(getY() - labelHeight);
        //#else
        //$$ y -= labelHeight;
        //#endif
        return this;
    }

    /** 遍历现有字段，供配置页自定义绘制。容器继续负责输入事件与焦点转发。 */
    public void forEachControl(Consumer<AbstractWidget> visitor) {
        visitControls(children, visitor);
    }

    static void visitControls(List<AbstractWidget> children, Consumer<AbstractWidget> visitor) {
        for (AbstractWidget child : children) {
            if (child instanceof ConfigWidget row) {
                if (row.visible) row.forEachControl(visitor);
            } else if (child instanceof CompoundWidget compound) {
                if (compound.visible) compound.forEachControl(visitor);
            } else {
                visitor.accept(child);
            }
        }
    }

    public AbstractWidget focusedControl() {
        AbstractWidget child = focusedChild != null && focusedChild.visible ? focusedChild : firstControl();
        if (child instanceof ConfigWidget row) return row.focusedControl();
        return child instanceof CompoundWidget compound ? compound.focusedControl() : child;
    }

    public AbstractWidget controlAt(double x, double y) {
        for (AbstractWidget child : children) {
            if (!child.visible) continue;
            if (child instanceof ConfigWidget row) {
                AbstractWidget control = row.controlAt(x, y);
                if (control != null) return control;
            } else if (child instanceof CompoundWidget compound) {
                AbstractWidget control = compound.controlAt(x, y);
                if (control != null) return control;
            } else if (child.isMouseOver(x, y)) {
                return child;
            }
        }
        return null;
    }

    private AbstractWidget firstControl() {
        for (AbstractWidget child : children) {
            if (child.visible && child.active) return child;
        }
        return null;
    }

    //#if MC_VERSION >= 11904
    @Override
    public void setFocused(boolean focused) {
        super.setFocused(focused);
        if (focused && !showLabel && (focusedChild == null || !focusedChild.visible)) syncFocus(firstControl());
        if (!focused) syncFocus(null);
    }
    //#endif

    public static ConfigWidget fromLocal(
            int x,
            int y,
            int width,
            int height,
            int labelWidth,
            LocalComponent title,
            AbstractWidget... widgets
    ) {
        return new ConfigWidget(x, y, width, height, labelWidth, title.getRaw(), widgets);
    }

    /* ================== 事件转发 ================== */

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (!visible || !active) {
            return false;
        }
        return forwardToChildren(widget -> {
            if (widget.mouseClicked(mouseX, mouseY, button)) {
                syncFocus(widget);
                return true;
            }
            return false;
        });
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (!visible || !active) {
            return false;
        }
        return forwardToChildren(w -> w.mouseReleased(mouseX, mouseY, button));
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dx, double dy) {
        if (!visible || !active) {
            return false;
        }
        return forwardToChildren(w -> w.mouseDragged(mouseX, mouseY, button, dx, dy));
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (!visible || !active) {
            return false;
        }
        return focusedChild != null && focusedChild.visible && focusedChild.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean charTyped(char codePoint, int modifiers) {
        if (!visible || !active) {
            return false;
        }
        return focusedChild != null && focusedChild.visible && focusedChild.charTyped(codePoint, modifiers);
    }

    /* ================== 渲染 ================== */

    //#if MC_VERSION >= 12000
    @Override
    public void renderWidget(net.minecraft.client.gui.GuiGraphics gui, int mouseX, int mouseY, float partialTick) {
        var font = net.minecraft.client.Minecraft.getInstance().font;
        int maxWidth = Math.max(0, labelWidth - 4);
        String label = maxWidth > 0
                ? font.plainSubstrByWidth(getMessage().getString(), maxWidth)
                : getMessage().getString();
        int textY = getY() + (height - 8) / 2;
        if (showLabel) gui.drawString(font, label, getX(), textY, labelColor, false);
        for (AbstractWidget w : children) {
            w.render(gui, mouseX, mouseY, partialTick);
        }
    }
    //#elseif MC_VERSION >= 11904
    //$$@Override
    //$$public void renderWidget(com.mojang.blaze3d.vertex.PoseStack poseStack, int mouseX, int mouseY, float partialTick) {
    //$$    var font = net.minecraft.client.Minecraft.getInstance().font;
    //$$    int maxWidth = Math.max(0, labelWidth - 4);
    //$$    String label = maxWidth > 0
    //$$            ? font.plainSubstrByWidth(getMessage().getString(), maxWidth)
    //$$            : getMessage().getString();
    //$$    int textY = getY() + (height - 8) / 2;
    //$$    if (showLabel) font.draw(poseStack, label, (float) getX(), (float) textY, labelColor);
    //$$    for (AbstractWidget w : children) {
    //$$        w.render(poseStack, mouseX, mouseY, partialTick);
    //$$    }
    //$$}
    //#elseif MC_VERSION >= 11903
    //$$@Override
    //$$public void renderButton(com.mojang.blaze3d.vertex.PoseStack poseStack, int mouseX, int mouseY, float partialTick) {
    //$$    var font = net.minecraft.client.Minecraft.getInstance().font;
    //$$    int maxWidth = Math.max(0, labelWidth - 4);
    //$$    String label = maxWidth > 0
    //$$            ? font.plainSubstrByWidth(getMessage().getString(), maxWidth)
    //$$            : getMessage().getString();
    //$$    int textY = getY() + (height - 8) / 2;
    //$$    if (showLabel) font.draw(poseStack, label, (float) getX(), (float) textY, labelColor);
    //$$    for (AbstractWidget w : children) {
    //$$        w.render(poseStack, mouseX, mouseY, partialTick);
    //$$    }
    //$$}
    //#else
    //$$@Override
    //$$public void render(com.mojang.blaze3d.vertex.PoseStack poseStack, int mouseX, int mouseY, float partialTick) {
    //$$    var font = net.minecraft.client.Minecraft.getInstance().font;
    //$$    int maxWidth = Math.max(0, labelWidth - 4);
    //$$    String label = maxWidth > 0
    //$$            ? font.plainSubstrByWidth(getMessage().getString(), maxWidth)
    //$$            : getMessage().getString();
    //$$    int textY = this.y + (height - 8) / 2;
    //$$    if (showLabel) font.draw(poseStack, label, (float) this.x, (float) textY, labelColor);
    //$$    for (AbstractWidget w : children) {
    //$$        w.render(poseStack, mouseX, mouseY, partialTick);
    //$$    }
    //$$}
    //#endif

    //#if MC_VERSION >= 11903
    @Override
    public void setX(int x) {
        int delta = x - getX();
        super.setX(x);
        if (delta != 0) {
            for (AbstractWidget w : children) {
                w.setX(w.getX() + delta);
            }
        }
    }

    @Override
    public void setY(int y) {
        int delta = y - getY();
        super.setY(y);
        if (delta != 0) {
            for (AbstractWidget w : children) {
                w.setY(w.getY() + delta);
            }
        }
    }
    //#else
    //$$public void setX(int x) {
    //$$    int delta = x - this.x;
    //$$    this.x = x;
    //$$    if (delta != 0) {
    //$$        for (AbstractWidget w : children) {
    //$$            if (w instanceof ConfigWidget row) row.setX(w.x + delta);
    //$$            else w.x += delta;
    //$$        }
    //$$    }
    //$$}
    //$$
    //$$public void setY(int y) {
    //$$    int delta = y - this.y;
    //$$    this.y = y;
    //$$    if (delta != 0) {
    //$$        for (AbstractWidget w : children) {
    //$$             if (w instanceof ConfigWidget row) row.setY(w.y + delta);
    //$$             else if (w instanceof CompoundWidget compound) compound.setY(w.y + delta);
    //$$             else if (w instanceof SliderWidget slider) slider.setY(w.y + delta);
    //$$             else w.y += delta;
    //$$        }
    //$$    }
    //$$}
    //#endif

    //#if MC_VERSION >= 11903
    @Override
    protected void updateWidgetNarration(NarrationElementOutput narration) {
    }
    //#else
    //$$@Override
    //$$public void updateNarration(NarrationElementOutput narration) {
    //$$}
    //#endif

    /**
     * 统一处理子控件事件转发，减少重复代码�?
     */
    private boolean forwardToChildren(java.util.function.Predicate<AbstractWidget> handler) {
        for (AbstractWidget w : children) {
            if (handler.test(w)) {
                return true;
            }
        }
        return false;
    }

    /**
     * 控制同一行配置控件的焦点互斥�?
     */
    private void syncFocus(AbstractWidget focused) {
        focusedChild = focused;
        for (AbstractWidget child : children) updateChildFocus(child, child == focused);
    }

    static void updateChildFocus(AbstractWidget widget, boolean focused) {
        //#if MC_VERSION >= 11904
        widget.setFocused(focused);
        //#else
        //$$ if (widget instanceof ConfigWidget row && !focused) row.syncFocus(null);
        //$$ else if (widget instanceof net.minecraft.client.gui.components.EditBox input) input.setFocus(focused);
        //#endif
    }
}
