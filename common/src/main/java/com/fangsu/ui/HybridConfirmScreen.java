package com.fangsu.ui;

import com.fangsu.mappings.ComponentHelper;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/**
 * 简单确认对话框：消息文本 + [确认] [取消] 两个按钮。
 * onConfirm（确认）/ onCancel（取消按钮）回调自行负责后续流程（继续导入导出或返回）；
 * 按 Esc（onClose）视为完全取消，直接返回 parent 屏。
 */
public class HybridConfirmScreen extends BasicConfigScreen {

    private final Screen parent;
    private final Component message;
    private final Runnable onConfirm;
    private final Runnable onCancel;

    public HybridConfirmScreen(Screen parent, Component message, Runnable onConfirm, Runnable onCancel) {
        super(ComponentHelper.translatable("ui.fangsu.hybrid_creator.confirm.title"));
        this.parent = parent;
        this.message = message;
        this.onConfirm = onConfirm;
        this.onCancel = onCancel;
    }

    @Override
    protected int preferredPanelWidth() { return 280; }

    @Override
    protected int preferredContentHeight() { return 68; }

    @Override
    protected boolean showsContentWell() { return false; }

    @Override
    protected boolean showsFooter() { return false; }

    @Override
    protected void buildScrollableContent(ContentLayout layout) {
        int y = addWrappedText(layout.areaLeft, layout.y, layout.contentWidth, message, ConfigScreenFrame.BODY_COLOR) + 12;
        int buttonWidth = Math.max(1, Math.min(120, (layout.contentWidth - 8) / 2));
        int x = layout.centerX - buttonWidth - 4;
        addEntry(addButton(x, y, buttonWidth, 20,
                ComponentHelper.translatable("ui.fangsu.block.confirm"), button -> onConfirm.run()), y);
        addEntry(addButton(x + buttonWidth + 8, y, buttonWidth, 20,
                ComponentHelper.translatable("ui.fangsu.block.cancel"), button -> onCancel.run()), y);
    }

    @Override
    public void onClose() {
        // X = 完全取消，返回 parent（不走 onCancel——「否」语义是继续流程）
        minecraft.setScreen(parent);
    }
}
