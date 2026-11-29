package com.fangsu.escalator.client;

import com.fangsu.escalator.EscalatorDefinition;
import com.fangsu.mappings.ComponentHelper;
import com.fangsu.ui.ConfigChoiceScreen;
import com.fangsu.ui.ThemedConfigScreen;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

final class EscalatorScreen extends ThemedConfigScreen {
    private static final String KEY = "ui.fangsu.escalator.";

    private final long[] nodes;
    private final BlockPos target;
    private final EscalatorDefinition original;
    private EscalatorDefinition.Style style;
    private EscalatorDefinition.Motion motion;
    private String first;
    private String last;
    private String speed;
    private Component status = text("preview_hint");
    private List<Vec3> dots = List.of();
    private List<BlockPos> conflicts = List.of();
    private UUID token;
    private UUID request;
    private long expires;
    private boolean applying;
    private boolean removing;
    private Button previewButton;
    private Button applyButton;

    EscalatorScreen(long[] nodes, EscalatorDefinition.Settings preset) {
        this(nodes, BlockPos.ZERO, null, preset);
    }

    EscalatorScreen(BlockPos target, EscalatorDefinition original) {
        this(null, target, original, null);
    }

    private EscalatorScreen(long[] nodes, BlockPos target, EscalatorDefinition original, EscalatorDefinition.Settings preset) {
        super(text(original == null ? "build_title" : "edit_title"));
        this.nodes = nodes == null ? null : nodes.clone();
        this.target = target;
        this.original = original;
        if (original == null && preset == null) {
            style = EscalatorStyleRegistry.styles().stream()
                    .filter(value -> value.id().toString().equals("fangsu:escalator_2_glass"))
                    .findFirst().orElseGet(() -> EscalatorStyleRegistry.styles().stream().findFirst().orElse(null));
            first = last = Double.toString(EscalatorDefinition.DEFAULT_LANDING_LENGTH);
            speed = Double.toString(style == null ? 1 : style.speed());
            motion = EscalatorDefinition.Motion.FORWARD;
        } else {
            var settings = original == null ? preset : original.settings();
            style = settings.style();
            first = Double.toString(settings.first());
            last = Double.toString(settings.last());
            speed = Double.toString(settings.speed());
            motion = settings.motion();
        }
    }

    boolean matchesBuild(long[] selected) { return Arrays.equals(nodes, selected); }
    boolean matchesEdit(BlockPos pos, EscalatorDefinition definition) {
        return original != null && target.equals(pos)
                && original.id().equals(definition.id()) && original.revision() == definition.revision();
    }

    @Override public boolean isPauseScreen() { return false; }

    @Override protected void buildFixedWidgets() {
        int x = getPanelLeft(), y = height - 40;
        int width = getPanelRight() - x;
        int column = (width - 8) / 3;
        previewButton = addFixedWidget(themedButton(x, y, column, 18, text("preview"), button -> preview()));
        applyButton = addFixedWidget(primary(themedButton(x + column + 4, y, column, 18,
                text(original == null ? "place" : "apply"), button -> apply())));
        closeButton = addFixedWidget(themedButton(x + 2 * (column + 4), y, column, 18,
                ComponentHelper.translatable("gui.back"), button -> onClose()));
        buttons();
    }

    @Override protected void buildScrollableContent(ContentLayout layout) {
        int x = layout.areaLeft, y = layout.y, width = layout.areaRight - x;
        y = addWrappedText(x, y, width, status, 0xBBC7D6) + 7;
        Button styleButton = addButton(x, y, width, 18, text("style", styleName(style)), button -> chooseStyle());
        addEntry(styleButton, y);
        y += 23;
        y = input(x, y, width, "first_landing", first, value -> first = value);
        y = input(x, y, width, "last_landing", last, value -> last = value);
        y = input(x, y, width, "speed", speed, value -> speed = value);
        addEntry(addButton(x, y, width, 18, text("motion", motionName()), button -> {
            motion = motion.next();
            if (token != null || request != null) invalidate();
            requestRebuild();
        }), y);
        if (original != null) {
            y += 24;
            Button remove = danger(addButton(x, y, width, 18, text(removing ? "confirm_remove" : "remove"), button -> {
                if (removing) sendApply("remove", target());
                else {
                    removing = true;
                    requestRebuild();
                }
            }));
            remove.active = !applying;
            addEntry(remove, y);
        }
    }

    private int input(int x, int y, int width, String field, String value, Consumer<String> edit) {
        Component label = text(field);
        y = addWrappedText(x, y, width, label, 0xBBC7D6) + 2;
        EditBox box = new EditBox(font, x, y, width, 18, label);
        box.setMaxLength(8);
        box.setValue(value);
        box.setResponder(next -> {
            edit.accept(next);
            invalidate();
        });
        addRenderableWidget(box);
        addEntry(box, y);
        return y + 23;
    }

    private void chooseStyle() {
        Map<String, EscalatorDefinition.Style> choices = new LinkedHashMap<>();
        for (var value : EscalatorStyleRegistry.styles()) choices.put(value.id().toString(), value);
        if (style != null) choices.putIfAbsent(style.id().toString(), style);
        List<ConfigChoiceScreen.Choice> rows = new ArrayList<>();
        choices.forEach((id, value) -> rows.add(new ConfigChoiceScreen.Choice(id, styleName(value))));
        Minecraft.getInstance().setScreen(new ConfigChoiceScreen(this, KEY + "style_title", rows, id -> {
            var chosen = choices.get(id);
            if (original == null && (style == null || Double.toString(style.speed()).equals(speed))) {
                speed = Double.toString(chosen.speed());
            }
            style = chosen;
            invalidate();
        }));
    }

    private CompoundTag target() {
        CompoundTag value = new CompoundTag();
        if (original != null) {
            value.putLong("pos", target.asLong());
            value.putUUID("id", original.id());
            value.putInt("revision", original.revision());
        }
        return value;
    }

    private EscalatorDefinition.Settings settings() {
        if (style == null) throw new IllegalArgumentException("style");
        return new EscalatorDefinition.Settings(style, Double.parseDouble(first), Double.parseDouble(last), motion, Double.parseDouble(speed));
    }

    private boolean motionOnly() {
        if (original == null) return false;
        try {
            var value = settings();
            var previous = original.settings();
            return value.style().equals(previous.style()) && value.first() == previous.first()
                    && value.last() == previous.last() && (value.motion() != previous.motion() || value.speed() != previous.speed());
        } catch (IllegalArgumentException error) {
            return false;
        }
    }

    private void preview() {
        try {
            var settings = settings();
            invalidate();
            request = UUID.randomUUID();
            CompoundTag value = target();
            value.putUUID("request", request);
            value.put("settings", settings.write());
            status = text("pending");
            expires = tickNow() + 200;
            EscalatorClient.send("preview", value);
            Minecraft.getInstance().setScreen(null);
        } catch (IllegalArgumentException error) {
            status = text("error.settings");
        }
        requestRebuild();
    }

    private void apply() {
        if (motionOnly()) {
            CompoundTag value = target();
            value.putString("motion", motion.name());
            value.putDouble("speed", settings().speed());
            sendApply("motion", value);
        } else if (token != null && tickNow() < expires) {
            CompoundTag value = new CompoundTag();
            value.putUUID("token", token);
            sendApply("confirm", value);
        } else if (creative()) {
            try {
                CompoundTag value = target();
                value.put("settings", settings().write());
                sendApply("place", value);
            } catch (IllegalArgumentException error) {
                status = text("error.settings");
                requestRebuild();
            }
        }
    }

    private void sendApply(String command, CompoundTag value) {
        if (applying) return;
        applying = true;
        expires = tickNow() + 200;
        status = text("pending");
        EscalatorClient.send(command, value);
        requestRebuild();
    }

    void response(CompoundTag message) {
        if (message.hasUUID("request") && !message.getUUID("request").equals(request)) return;
        switch (message.getString("op")) {
            case "preview" -> {
                token = message.hasUUID("token") ? message.getUUID("token") : null;
                request = null;
                expires = tickNow() + 1200;
                dots = EscalatorClient.dots(message);
                conflicts = Arrays.stream(message.getLongArray("conflicts")).mapToObj(BlockPos::of).toList();
                if (token == null) status = text("error.blocked");
                else if (message.getInt("conflictCount") > 0) {
                    status = text("force_ready", message.getInt("conflictCount"), message.getInt("displaced"));
                } else status = text("ready",
                        String.format(Locale.ROOT, "%.1f", message.getDouble("angle")), message.getInt("cells"));
                var client = Minecraft.getInstance();
                if (client.player != null && client.screen != this) {
                    client.player.displayClientMessage(token == null ? status : status.copy().append(" ")
                            .append(text(original == null ? "resume_build" : "resume_edit")), true);
                }
            }
            case "error" -> {
                applying = false;
                invalidate();
                status = text("error." + message.getString("reason"));
                var player = Minecraft.getInstance().player;
                if (player != null && Minecraft.getInstance().screen != this) player.displayClientMessage(status, true);
            }
            default -> { return; }
        }
        requestRebuild();
    }

    void applied() {
        invalidate();
        var client = Minecraft.getInstance();
        if (client.player != null) client.player.displayClientMessage(text("applied"), true);
        if (client.screen == this) client.setScreen(null);
    }

    List<Vec3> dots() { return tickNow() < expires ? dots : List.of(); }
    List<BlockPos> conflicts() { return tickNow() < expires ? conflicts : List.of(); }

    @Override public void tick() {
        super.tick();
        if ((request != null || token != null || applying) && tickNow() >= expires) {
            applying = false;
            invalidate();
            status = text("error.stale");
            requestRebuild();
        }
        buttons();
    }

    @Override public void onClose() {
        invalidate();
        Minecraft.getInstance().setScreen(null);
    }

    private void invalidate() {
        request = null;
        token = null;
        dots = List.of();
        conflicts = List.of();
        removing = false;
        status = text("preview_hint");
    }

    private void buttons() {
        if (applyButton == null) return;
        previewButton.active = !applying && request == null && style != null;
        applyButton.active = !applying && request == null
                && (token != null && tickNow() < expires || motionOnly() || creative() && style != null);
    }

    private static boolean creative() {
        var player = Minecraft.getInstance().player;
        return player != null && player.isCreative();
    }

    private String motionName() {
        return text("motion." + motion.name().toLowerCase(Locale.ROOT)).getString();
    }

    private static Component text(String key, Object... args) {
        return ComponentHelper.translatable(KEY + key, args);
    }

    private static String styleName(EscalatorDefinition.Style style) {
        if (style == null) return text("no_style").getString();
        return style.name().startsWith(KEY) ? ComponentHelper.translatable(style.name()).getString() : style.name();
    }

    private static long tickNow() {
        var level = Minecraft.getInstance().level;
        return level == null ? 0 : level.getGameTime();
    }
}
