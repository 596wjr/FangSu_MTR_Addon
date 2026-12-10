package com.fangsu.ui;

import com.fangsu.items.ItemServiceRail;
import com.fangsu.mappings.ComponentHelper;
import com.fangsu.mtr.rail.ServiceRail;
import com.fangsu.network.ServiceRailPackets;
import net.minecraft.client.Minecraft;
import com.fangsu.utils.GraphicContext;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;

import java.util.function.Consumer;

/** 连接工具和仪表盘共用的参数编辑页。 */
public final class ServiceRailScreen extends BasicConfigScreen {
    private final Screen parent;
    private final ServiceRail.Kind kind;
    private final Consumer<ServiceRail> save;
    private final boolean editNumber;
    private int value;
    private String number;
    private String seconds;
    private EditBox lastInput;
    private TextLabel validationMessage;

    private ServiceRailScreen(Screen parent, ServiceRail settings, boolean editNumber, Consumer<ServiceRail> save) {
        super(ComponentHelper.translatable("item.fangsu." + settings.kind().itemId));
        this.parent = parent;
        this.kind = settings.kind();
        this.save = save;
        this.editNumber = editNumber;
        this.value = settings.value();
        this.number = settings.number();
        this.seconds = Integer.toString(value);
    }

    public static void openTool(InteractionHand hand, ItemStack stack) {
        if (stack.getItem() instanceof ItemServiceRail tool) {
            final Minecraft client = Minecraft.getInstance();
            client.setScreen(new ServiceRailScreen(client.screen, tool.settings(stack), false,
                    settings -> ServiceRailPackets.updateTool(hand, settings)));
        }
    }

    public static void openTrack(ServiceRail settings, Consumer<ServiceRail> save) {
        final Minecraft client = Minecraft.getInstance();
        client.setScreen(new ServiceRailScreen(client.screen, settings, true, save));
    }

    @Override
    protected int preferredPanelWidth() { return 320; }

    @Override
    protected int preferredContentHeight() {
        if (kind == ServiceRail.Kind.BYPASS && editNumber) return 98;
        return kind == ServiceRail.Kind.BYPASS ? 38 : 50;
    }

    @Override
    protected void buildScrollableContent(ContentLayout layout) {
        lastInput = null;
        validationMessage = null;
        final int inputWidth = Math.max(1, Math.min(140, layout.contentWidth));
        final int x = layout.centerX - inputWidth / 2;
        final int y = layout.y;
        if (kind == ServiceRail.Kind.BYPASS) {
            addEntry(createTextLabel(layout.centerX, y, ComponentHelper.translatable("ui.fangsu.service_rail.speed"),
                    TextLabel.Align.CENTER, ConfigScreenFrame.LABEL_COLOR, false), y);
            final Button speedButton = addButton(x, y + 18, inputWidth, 20, speedLabel(), button -> {
                final int next = (ServiceRail.SPEEDS.indexOf(value) + 1) % ServiceRail.SPEEDS.size();
                value = ServiceRail.SPEEDS.get(next);
                button.setMessage(speedLabel());
            });
            addEntry(speedButton, y + 18);
            if (editNumber) {
                addEntry(createTextLabel(layout.centerX, y + 48, ComponentHelper.translatable("ui.fangsu.service_rail.number"),
                        TextLabel.Align.CENTER, ConfigScreenFrame.LABEL_COLOR, false), y + 48);
                addInput(x, y + 66, inputWidth, number, 10, false);
            }
        } else {
            addEntry(createTextLabel(layout.centerX, y, ComponentHelper.translatable("ui.fangsu.service_rail.seconds"),
                    TextLabel.Align.CENTER, ConfigScreenFrame.LABEL_COLOR, false), y);
            addInput(x, y + 18, inputWidth, seconds, 9, true);
        }
        if (lastInput != null) {
            int messageY = widgetY(lastInput) + lastInput.getHeight() + 4;
            Component message = kind == ServiceRail.Kind.BYPASS
                    ? ComponentHelper.translatable("ui.fangsu.service_rail.number_required")
                    : ComponentHelper.translatable("ui.fangsu.service_rail.seconds_invalid", ServiceRail.MAX_SECONDS);
            validationMessage = createTextLabel(layout.centerX, messageY, ConfigScreenFrame.fit(font, message, layout.contentWidth),
                    TextLabel.Align.CENTER, 0xFFFF7A7A, false);
            addEntry(validationMessage, messageY);
        }
        validate();
    }

    private void addInput(int x, int y, int inputWidth, String text, int maxLength, boolean numeric) {
        final EditBox input = new EditBox(font, x, y, inputWidth, 20, title);
        lastInput = input;
        input.setMaxLength(maxLength);
        if (numeric) {
            input.setFilter(value -> value.chars().allMatch(character -> character >= '0' && character <= '9'));
        }
        input.setValue(text);
        input.setResponder(value -> {
            if (numeric) {
                seconds = value;
            } else {
                number = value;
            }
            validate();
        });
        addRenderableWidget(input);
        addEntry(input, y);
    }

    private net.minecraft.network.chat.Component speedLabel() {
        return ComponentHelper.literal(value + " km/h");
    }

    private void validate() {
        closeButton.active = kind == ServiceRail.Kind.BYPASS ? !number.isBlank()
                : !seconds.isEmpty() && Integer.parseInt(seconds) > 0 && Integer.parseInt(seconds) <= ServiceRail.MAX_SECONDS;
    }

    @Override
    public void onClose() {
        Minecraft.getInstance().setScreen(parent);
    }

    @Override
    protected void buildFixedWidgets() {
        closeButton = addFooterButton(0, 1, ComponentHelper.translatable("ui.fangsu.block.close_and_save"), button -> saveAndClose());
    }

    @Override
    protected void renderScrollableEntry(GraphicContext g, AbstractWidget widget, int y, int mouseX, int mouseY, float delta) {
        if (widget == validationMessage && closeButton.active) return;
        super.renderScrollableEntry(g, widget, y, mouseX, mouseY, delta);
        if (widget == lastInput && !closeButton.active) {
            int x = widgetX(widget);
            ConfigScreenFrame.outline(g, x - 1, y - 1, x + widget.getWidth() + 1, y + widget.getHeight() + 1, 0xFFFF5C5C);
        }
    }

    private void saveAndClose() {
        save.accept(new ServiceRail(kind, kind == ServiceRail.Kind.PARKING ? Integer.parseInt(seconds) : value, number.trim()));
        onClose();
    }
}
