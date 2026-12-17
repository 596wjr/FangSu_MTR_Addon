package com.fangsu.ui;

import com.fangsu.Main;
import com.fangsu.mappings.ComponentHelper;
import com.fangsu.modular.ModularBlock;
import com.fangsu.modular.ModularBlockFactory;
import com.fangsu.modular.ModularCodec;
import com.fangsu.modular.ModularComponent;
import com.fangsu.modular.ModularDocument;
import com.fangsu.modular.ModularScript;
import com.fangsu.utils.GraphicContext;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import org.lwjgl.glfw.GLFW;

//#if MC_VERSION >= 12000
import net.minecraft.client.gui.GuiGraphics;
//#endif

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Supplier;

import static com.fangsu.ui.ModularEditorLayout.*;

/** 可视化程序的全屏编辑器，使用原有的程序文档格式。 */
public class ModularEditingScreen extends Screen {
    private static final int BACKGROUND = 0xFF0F131A;
    private static final int TOPBAR = 0xFF1A202B;
    private static final int PANEL = 0xFF171C26;
    private static final int SECONDARY = 0xFF8E99AB;
    private static final int DIRTY = 0xFFFFC857;
    private static final int DANGER = 0xFFFF5C5C;
    private static final int DRAWER_RAIL = 18;
    private static final int SNAP_RADIUS = 20;
    private static final int RELEASE_RADIUS = 28;
    private static final int WORLD_WIDTH = Integer.MAX_VALUE / 4;

    private final Screen parent;
    private final Consumer<String> setter;
    private final ModularDocument document;
    private final ModularBlockFactory factory = ModularBlockFactory.getInstance();
    private final Set<String> allowedTypes;
    private final String baseline;
    private final boolean loadFailed;

    private final List<ScriptLayout> scripts = new ArrayList<>();
    private final List<PaletteGroup> groups = new ArrayList<>();
    private final List<PaletteItem> paletteItems = new ArrayList<>();
    private ModularEditorLayout layout;
    private Button saveButton;
    private Rect canvas;
    private Rect saveBounds;
    private Rect unsavedBounds;
    private boolean dirty;
    private boolean compact;
    private boolean drawerMode;
    private boolean drawerOpen;
    private int cameraX;
    private int cameraY;
    private boolean cameraPositioned;
    private int paletteScroll;
    private int paletteBottom;
    private long lastPan;
    private long lastAutoPan;
    private boolean panning;
    private double panMouseX;
    private double panMouseY;
    private double panRemainderX;
    private double panRemainderY;

    private Drag drag;
    private boolean dragging;
    private int pressX;
    private int pressY;
    private PartHit clickPart;
    private JoinTarget snapped;

    private PartHit editPart;
    private EditBox input;
    private boolean invalidInput;
    private Part flashedPart;
    private long flashUntil;

    private String hoveredText;
    private long hoverSince;
    private String saveError;

    public ModularEditingScreen(Supplier<String> getter, Consumer<String> setter) {
        this(getter, setter, null);
    }

    public ModularEditingScreen(Supplier<String> getter, Consumer<String> setter, Set<String> allowedTypes) {
        this(ComponentHelper.translatable("modular.fangsu.title"), getter, setter, allowedTypes);
    }

    public ModularEditingScreen(Component title, Supplier<String> getter, Consumer<String> setter, Set<String> allowedTypes) {
        super(title);
        this.parent = Minecraft.getInstance().screen;
        this.setter = setter;
        this.allowedTypes = allowedTypes;
        ModularDocument loaded = new ModularDocument();
        boolean failed = false;
        try {
            String json = getter.get();
            if (json != null && !json.isEmpty()) loaded = ModularCodec.documentFromJson(json);
        } catch (RuntimeException e) {
            failed = true;
            Main.LOGGER.warn("[ModularEditing] could not read program", e);
        }
        document = loaded;
        baseline = ModularCodec.documentToJson(document);
        loadFailed = failed;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    protected void init() {
        super.init();
        cancelEdit();
        clearDrag();
        panning = false;
        compact = height < 200;
        int top = compact ? 18 : 22;
        int dockWidth = Math.max(120, Math.min(168, Math.round(width * 0.28f)));
        drawerMode = width < 380 || width - dockWidth < 260;
        int left = drawerMode ? DRAWER_RAIL : dockWidth;
        canvas = new Rect(left, top, Math.max(0, width - left), Math.max(0, height - top));
        if (!drawerMode) drawerOpen = false;

        layout = new ModularEditorLayout(font);
        buildDocument();
        buildPalette();
        if (!cameraPositioned && !scripts.isEmpty()) {
            Rect first = scripts.get(0).stack().bounds();
            cameraX = first.x() - 16;
            cameraY = first.y() - 16;
        }
        cameraPositioned = true;
        clampCamera();

        Component label = ComponentHelper.translatable("modular.fangsu.save");
        int buttonWidth = Math.min(Math.max(1, width - 12), compact ? 32 : Math.max(40, font.width(label) + 16));
        saveBounds = new Rect(width - buttonWidth - 6, compact ? 3 : 4, buttonWidth, compact ? 12 : 14);
        saveButton = addRenderableWidget(ComponentHelper.button(saveBounds.x(), saveBounds.y(), saveBounds.w(),
                saveBounds.h(), label, button -> saveAndClose()));
    }

    private void buildDocument() {
        scripts.clear();
        for (ModularScript script : document.getScripts()) {
            if (script.size() > 0) {
                scripts.add(new ScriptLayout(script, layout.stack(script.mutableBlocks(), (int) script.getX(),
                        (int) script.getY(), WORLD_WIDTH, false)));
            }
        }
    }

    private void buildPalette() {
        groups.clear();
        paletteItems.clear();
        List<ModularBlockFactory.FamilyInfo> visibleGroups = factory.getFamilies().stream()
                .filter(family -> family.getBlockTypes().stream().anyMatch(this::allowed))
                .toList();
        int rail = drawerMode ? DRAWER_RAIL : visibleGroups.size() > 1 ? 20 : 0;
        int y = canvas.y();
        for (ModularBlockFactory.FamilyInfo family : visibleGroups) {
            groups.add(new PaletteGroup(family, y));
            y += 19;
            for (String type : family.getBlockTypes()) {
                if (!allowed(type)) continue;
                ModularBlock template = factory.getDefaultBlock(type);
                if (template == null) continue;
                Node node = layout.stack(List.of(template), rail + 6, y,
                        Math.max(48, paletteWidth() - rail - 12), true).nodes().get(0);
                paletteItems.add(new PaletteItem(type, node));
                y = node.bounds().bottom() + 8;
            }
        }
        paletteBottom = y;
        clampPalette();
    }

    private boolean allowed(String type) {
        return allowedTypes == null || allowedTypes.isEmpty() || allowedTypes.contains(type);
    }

    private int paletteWidth() {
        return drawerMode ? Math.max(DRAWER_RAIL, Math.min(150, Math.round(width * 0.55f))) : canvas.x();
    }

    private int paletteEdge() {
        return drawerMode && !drawerOpen ? DRAWER_RAIL : paletteWidth();
    }

    private int railWidth() {
        return drawerMode ? DRAWER_RAIL : groups.size() > 1 ? 20 : 0;
    }

    private void clampPalette() {
        int lastHeader = groups.size() > 1 ? groups.get(groups.size() - 1).y() - canvas.y() : 0;
        int limit = Math.max(lastHeader, paletteBottom - height);
        paletteScroll = Math.max(0, Math.min(paletteScroll, limit));
    }

    private int worldX(double x) {
        return (int) Math.floor(x) - canvas.x() + cameraX;
    }

    private int worldY(double y) {
        return (int) Math.floor(y) - canvas.y() + cameraY;
    }

    private int screenX(int x) {
        return x - cameraX + canvas.x();
    }

    private int screenY(int y) {
        return y - cameraY + canvas.y();
    }

    private boolean overPalette(int x, int y) {
        return x >= 0 && x < paletteEdge() && y >= canvas.y() && y < height;
    }

    //#if MC_VERSION >= 12000
    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float tick) {
        super.render(graphics, mouseX, mouseY, tick);
        GraphicContext g = GraphicContext.of(graphics);
    //#else
    //$$ @Override
    //$$ public void render(com.mojang.blaze3d.vertex.PoseStack pose, int mouseX, int mouseY, float tick) {
    //$$     super.render(pose, mouseX, mouseY, tick);
    //$$     GraphicContext g = GraphicContext.of(pose);
    //#endif
        if (dragging) autoPan(mouseX, mouseY);
        Target target = dragging ? targetAt(mouseX, mouseY) : null;
        g.fill(0, 0, width, height, BACKGROUND);
        drawCanvas(g, target);
        drawPalette(g);
        drawTopbar(g);
        if (dragging) {
            if (target instanceof DeleteTarget) drawDeleteOverlay(g);
            drawDragged(g, target, mouseX, mouseY);
        } else if (input != null) {
            drawEditor(g, mouseX, mouseY, tick);
        } else {
            drawHover(g, mouseX, mouseY);
        }
        if (saveError != null) {
            drawTag(g, saveError, saveBounds.x(), canvas.y() + 5, DANGER);
        } else if (loadFailed && !dirty) {
            drawTag(g, translate("modular.fangsu.load_error"), saveBounds.x(), canvas.y() + 5, DANGER);
        }
    }

    private void drawCanvas(GraphicContext g, Target target) {
        if (canvas.w() <= 0 || canvas.h() <= 0) return;
        ModularEditorLayout.fill(g, canvas, CANVAS, 255);
        g.enableScissor(canvas.x(), canvas.y(), canvas.right(), canvas.bottom());
        try {
            int gridX = 16 - Math.floorMod(cameraX, 16);
            int gridY = 16 - Math.floorMod(cameraY, 16);
            for (int y = gridY; y < canvas.h(); y += 16) {
                for (int x = gridX; x < canvas.w(); x += 16) {
                    boolean major = Math.floorMod(x + cameraX, 64) == 0 && Math.floorMod(y + cameraY, 64) == 0;
                    g.fill(canvas.x() + x, canvas.y() + y, canvas.x() + x + 1, canvas.y() + y + 1,
                            major ? 0xFF2A3445 : 0xFF1E2531);
                }
            }
            if (scripts.isEmpty() && !dragging) drawEmpty(g);
            g.pose().pushPose();
            try {
                g.pose().translate(canvas.x() - cameraX, canvas.y() - cameraY, 0);
                Set<ModularBlock> ghosts = dragging ? drag.ghosts() : Set.of();
                for (ScriptLayout script : scripts) layout.drawStack(g, script.stack(), 255, ghosts);
                if (target != null) drawTarget(g, target);
            } finally {
                g.pose().popPose();
            }
            if (input != null) {
                ModularEditorLayout.fill(g, canvas, 0x59141922, 255);
                if (editPart.root() != null) {
                    g.pose().pushPose();
                    try {
                        g.pose().translate(canvas.x() - cameraX, canvas.y() - cameraY, 0);
                        layout.drawStack(g, editPart.root().stack(), 255, Set.of());
                    } finally {
                        g.pose().popPose();
                    }
                }
            }
            if (Util.getMillis() < flashUntil && flashedPart != null) {
                Rect r = flashedPart.bounds();
                outline(g, new Rect(screenX(r.x()), screenY(r.y()), r.w(), r.h()).grow(1), DANGER, 255);
            }
            drawScrollHints(g);
        } finally {
            g.disableScissor();
        }
    }

    private void drawEmpty(GraphicContext g) {
        int w = Math.max(0, Math.min(156, canvas.w() - 12));
        int h = Math.min(44, canvas.h());
        Rect r = new Rect(canvas.x() + (canvas.w() - w) / 2, canvas.y() + (canvas.h() - h) / 2, w, h);
        dashed(g, r, LINE, 255);
        List<FormattedCharSequence> lines = font.split(ComponentHelper.translatable("modular.fangsu.canvas_hint"),
                Math.max(1, w - 12));
        int y = r.y() + Math.max(0, (h - lines.size() * 10) / 2);
        for (FormattedCharSequence line : lines) {
            g.drawString(font, line, r.x() + (w - font.width(line)) / 2, y, SECONDARY, false);
            y += 10;
        }
    }

    private void drawTopbar(GraphicContext g) {
        g.fill(0, 0, width, canvas.y(), TOPBAR);
        g.fill(0, canvas.y() - 1, width, canvas.y(), LINE);
        String status = translate("modular.fangsu.unsaved");
        int statusWidth = dirty ? compact ? 12 : Math.min(saveBounds.x() / 2, font.width(status) + 13) : 0;
        int y = (canvas.y() - 9) / 2;
        String title = layout.ellipsize(getTitle().getString(), Math.max(0, saveBounds.x() - 15 - statusWidth));
        g.drawString(font, title, 7, y, TEXT, false);
        unsavedBounds = null;
        if (dirty && statusWidth > 0) {
            int x = 15 + font.width(title);
            int dotY = (canvas.y() - 5) / 2;
            g.fill(x + 1, dotY, x + 4, dotY + 5, DIRTY);
            g.fill(x, dotY + 1, x + 5, dotY + 4, DIRTY);
            unsavedBounds = new Rect(x - 2, dotY - 3, 9, 11);
            if (!compact) g.drawString(font, layout.ellipsize(status, statusWidth - 10), x + 9, y, SECONDARY, false);
        }

        if (dirty) {
            ModularEditorLayout.fill(g, saveBounds, saveButton.isHoveredOrFocused() ? 0xFF7DB4FF : ACCENT, 255);
        } else {
            ModularEditorLayout.fill(g, saveBounds, PANEL, 255);
            outline(g, saveBounds, saveButton.isHoveredOrFocused() ? SECONDARY : LINE, 255);
        }
        if (getFocused() == saveButton) outline(g, saveBounds.grow(1), TEXT, 255);
        g.drawCenteredString(font, layout.ellipsize(saveButton.getMessage().getString(), saveBounds.w() - 4),
                saveBounds.x() + saveBounds.w() / 2, saveBounds.y() + (saveBounds.h() - 8) / 2,
                dirty ? 0xFF131D2D : TEXT);
    }

    private void drawPalette(GraphicContext g) {
        int right = paletteEdge();
        int top = canvas.y();
        g.fill(0, top, right, height, PANEL);
        g.fill(right - 1, top, right, height, LINE);
        int rail = railWidth();
        if (rail > 0) drawPaletteRail(g, rail);
        if (drawerMode && !drawerOpen || right - rail < 2 || top >= height) return;

        g.enableScissor(rail, top, right - 1, height);
        try {
            g.pose().pushPose();
            try {
                g.pose().translate(0, -paletteScroll, 0);
                for (PaletteGroup group : groups) drawPaletteHeader(g, group, group.y(), rail, right);
                for (PaletteItem item : paletteItems) {
                    Rect r = item.node().bounds();
                    if (r.bottom() + CONNECTOR_HEIGHT >= top + paletteScroll && r.y() < height + paletteScroll) {
                        layout.drawNode(g, item.node(), 255, false, false, Set.of());
                    }
                }
            } finally {
                g.pose().popPose();
            }
            PaletteGroup active = currentGroup();
            if (active != null && paletteScroll > 0) {
                int index = groups.indexOf(active);
                int y = top;
                if (index + 1 < groups.size()) y = Math.min(top, groups.get(index + 1).y() - paletteScroll - 14);
                drawPaletteHeader(g, active, y, rail, right);
            }
            if (height + paletteScroll < paletteBottom) {
                for (int i = 0; i < 8; i++) {
                    g.fill(rail, height - 8 + i, right - 1, height - 7 + i, PANEL & 0xFFFFFF | (32 * i) << 24);
                }
                for (int i = 0; i < 3; i++) g.fill((rail + right) / 2 - 2 + i, height - 6 + i,
                        (rail + right) / 2 + 3 - i, height - 5 + i, SECONDARY);
            }
        } finally {
            g.disableScissor();
        }
    }

    private PaletteGroup currentGroup() {
        PaletteGroup active = null;
        for (PaletteGroup group : groups) {
            if (group.y() > canvas.y() + paletteScroll) break;
            active = group;
        }
        return active;
    }

    private void drawPaletteHeader(GraphicContext g, PaletteGroup group, int y, int left, int right) {
        g.fill(left, y, right - 1, y + 14, PANEL);
        g.fill(left + 6, y + 3, left + 9, y + 13, group.family().getColor().getRGB());
        g.drawString(font, layout.ellipsize(translate(group.family().getNameKey()), right - left - 19),
                left + 13, y + 4, TEXT, false);
    }

    private void drawPaletteRail(GraphicContext g, int rail) {
        g.fill(rail - 1, canvas.y(), rail, height, LINE);
        if (drawerMode) {
            Rect icon = new Rect(4, canvas.y() + 5, 10, 9);
            outline(g, icon, drawerOpen ? TEXT : SECONDARY, 255);
            for (int i = 0; i < 3; i++) g.fill(6, icon.y() + 2 + i * 2, 12, icon.y() + 3 + i * 2, SECONDARY);
        }
        PaletteGroup active = currentGroup();
        for (int i = 0; i < groups.size(); i++) {
            PaletteGroup group = groups.get(i);
            int y = railY(i);
            if (y >= height) break;
            Rect tile = new Rect(2, y, rail - 4, 16);
            ModularEditorLayout.fill(g, tile, group.family().getColor().getRGB(), 255);
            if (group == active) outline(g, tile.grow(1), ACCENT, 255);
            String initial = translate(group.family().getNameKey());
            if (!initial.isEmpty()) g.drawCenteredString(font, initial.substring(0, initial.offsetByCodePoints(0, 1)),
                    rail / 2, y + 4, 0xFFFFFFFF);
        }
    }

    private int railY(int index) {
        return canvas.y() + (drawerMode ? 22 : 4) + index * 20;
    }

    private void drawTarget(GraphicContext g, Target target) {
        if (target instanceof JoinTarget join) {
            Rect marker = join.marker();
            if (join.cavity() != null) {
                ModularEditorLayout.fill(g, join.cavity(), 0x33569DFF, 255);
                ModularEditorLayout.fill(g, new Rect(join.cavity().x() - 2, join.cavity().y(), 2, join.cavity().h()), ACCENT, 255);
                if (join.stack().nodes().isEmpty()) {
                    dashed(g, join.cavity(), ACCENT, 255);
                    g.drawString(font, translate("modular.fangsu.drop.into"), join.cavity().x() + 4,
                            join.cavity().y() + 4, TEXT, false);
                }
            }
            ModularEditorLayout.fill(g, marker.grow(1), 0x66569DFF, 255);
            ModularEditorLayout.fill(g, marker, ACCENT, 255);
            ModularEditorLayout.fill(g, new Rect(marker.x(), marker.y() - 2, 1, 6), ACCENT, 255);
            ModularEditorLayout.fill(g, new Rect(marker.right() - 1, marker.y() - 2, 1, 6), ACCENT, 255);
            connector(g, marker.x(), marker.y() + 2, ACCENT, 255);
        } else if (target instanceof SlotTarget slot) {
            Rect area = slot.part().bounds();
            ModularEditorLayout.fill(g, area, 0x33569DFF, 255);
            outline(g, area.grow(1), ACCENT, 255);
            outline(g, area.grow(2), 0x66569DFF, 255);
            if (slot.part().expression() != null) {
                for (int i = 2; i < area.w(); i += 5) {
                    for (int j = 0; j < area.h() && i + j < area.w(); j++) {
                        g.fill(area.x() + i + j, area.bottom() - j - 1, area.x() + i + j + 1, area.bottom() - j, 0x44569DFF);
                    }
                }
            }
        } else if (target instanceof FreeTarget free) {
            dashed(g, free.area(), ACCENT, 255);
            Rect r = free.area();
            for (int x : new int[]{r.x(), r.right() - 3}) {
                for (int y : new int[]{r.y(), r.bottom() - 3}) ModularEditorLayout.fill(g, new Rect(x, y, 3, 3), ACCENT, 192);
            }
        } else if (target instanceof Rejected rejected && rejected.area() != null) {
            int color = rejected.returning() ? ACCENT : DANGER;
            Rect r = rejected.area().grow(1);
            dashed(g, r, color, 255);
            if (!rejected.returning()) g.drawString(font, "×", r.right() - 5, r.y() - 5, DANGER, false);
        }
    }

    private void drawDeleteOverlay(GraphicContext g) {
        Rect pane = new Rect(0, canvas.y(), paletteEdge(), canvas.h());
        ModularEditorLayout.fill(g, pane, 0x40FF5C5C, 255);
        outline(g, pane, DANGER, 255);
        outline(g, pane.grow(-1), DANGER, 255);
        int x = pane.w() / 2;
        int y = pane.y() + pane.h() / 2 - 7;
        ModularEditorLayout.fill(g, new Rect(x - 5, y + 2, 10, 2), TEXT, 255);
        ModularEditorLayout.fill(g, new Rect(x - 2, y, 4, 2), TEXT, 255);
        outline(g, new Rect(x - 4, y + 5, 8, 9), TEXT, 255);
        if (pane.w() >= 76) {
            g.drawCenteredString(font, translate("modular.fangsu.drop.delete"), x, y + 20, TEXT);
        }
    }

    private void drawDragged(GraphicContext g, Target target, int mouseX, int mouseY) {
        int left = screenX(worldX(mouseX) - drag.offsetX());
        int top = screenY(worldY(mouseY) - drag.offsetY());
        Stack ghost = drag.preview();
        Rect box = new Rect(left, top, ghost.bounds().w(), ghost.bounds().h());
        g.pose().pushPose();
        try {
            g.pose().translate(left + 2, top + 2, 0);
            outline(g, ghost.bounds().grow(1), 0x59000000, 255);
            g.pose().translate(-2, -2, 0);
            layout.drawStack(g, ghost, 230, Set.of());
        } finally {
            g.pose().popPose();
        }
        if (target instanceof DeleteTarget) {
            outline(g, box.grow(1), DANGER, 255);
            String label = ComponentHelper.translatable("modular.fangsu.drop.delete_count", drag.ghosts().size()).getString();
            drawTag(g, label, mouseX + 9, mouseY + 11, DANGER);
        } else if (target instanceof Rejected rejected) {
            drawTag(g, translate(rejected.message()), mouseX + 9, mouseY + 11,
                    rejected.returning() ? TEXT : DANGER);
        } else if (target instanceof FreeTarget) {
            drawTag(g, translate("modular.fangsu.drop.new_script"), left, top - 13, ACCENT);
        } else if (target instanceof SlotTarget slot && slot.part().expression() != null) {
            Rect r = slot.part().bounds();
            drawTag(g, translate("modular.fangsu.drop.replace"), screenX(r.x()), screenY(r.y()) - 13, ACCENT);
        }
    }

    private void drawTag(GraphicContext g, String label, int x, int y, int color) {
        String text = layout.ellipsize(label, Math.max(0, width - 10));
        int w = font.width(text) + 6;
        Rect box = new Rect(Math.max(2, Math.min(x, width - w - 2)), Math.max(1, Math.min(y, height - 13)), w, 12);
        ModularEditorLayout.fill(g, box, TOPBAR, 255);
        outline(g, box, LINE, 255);
        g.drawString(font, text, box.x() + 3, box.y() + 2, color, false);
    }

    private void drawHover(GraphicContext g, int mouseX, int mouseY) {
        String detail = null;
        PaletteItem paletteItem = overPalette(mouseX, mouseY) ? paletteItemAt(mouseX, mouseY) : null;
        if (paletteItem != null) {
            detail = layout.describe(paletteItem.node());
        } else if (canvas.contains(mouseX, mouseY) && !overPalette(mouseX, mouseY)) {
            PartHit hit = partAt(worldX(mouseX), worldY(mouseY));
            if (hit != null) {
                Part part = hit.part();
                String full = part.expression() == null ? layout.display(part.component()) : layout.describe(part.expression());
                if (part.expression() != null || !full.equals(part.text())) detail = full;
            }
        } else if (unsavedBounds != null && unsavedBounds.contains(mouseX, mouseY)) {
            detail = translate("modular.fangsu.unsaved");
        }
        long now = Util.getMillis();
        if (!java.util.Objects.equals(detail, hoveredText)) {
            hoveredText = detail;
            hoverSince = now;
        }
        if (detail == null || now - hoverSince < (paletteItem == null ? 400 : 300)) return;
        if (paletteItem != null) {
            Stack preview = layout.stack(List.of(paletteItem.node().block()), 0, 0, WORLD_WIDTH, true);
            Rect r = preview.bounds();
            if (r.w() + 10 <= width && r.h() + 10 <= height - canvas.y()) {
                int x = Math.max(4, Math.min(mouseX + 10, width - r.w() - 6));
                int y = Math.max(canvas.y() + 4, Math.min(mouseY + 10, height - r.h() - 8));
                Rect popup = new Rect(x - 4, y - 4, r.w() + 8, r.h() + 10);
                ModularEditorLayout.fill(g, popup, TOPBAR, 255);
                outline(g, popup, LINE, 255);
                g.pose().pushPose();
                try {
                    g.pose().translate(x, y, 0);
                    layout.drawStack(g, preview, 255, Set.of());
                } finally {
                    g.pose().popPose();
                }
                return;
            }
        }
        drawWrappedTooltip(g, detail, mouseX + 10, mouseY + 10);
    }

    private void drawWrappedTooltip(GraphicContext g, String text, int x, int y) {
        List<FormattedCharSequence> lines = font.split(ComponentHelper.literal(text), Math.max(1, Math.min(240, width - 14)));
        int shown = Math.min(lines.size(), Math.max(1, (height - canvas.y() - 12) / 10));
        int w = lines.stream().limit(shown).mapToInt(font::width).max().orElse(0) + 8;
        int h = 10 * shown + 6;
        Rect box = new Rect(Math.max(2, Math.min(x, width - w - 2)), Math.max(canvas.y(), Math.min(y, height - h - 2)), w, h);
        ModularEditorLayout.fill(g, box, TOPBAR, 255);
        outline(g, box, LINE, 255);
        for (int i = 0; i < shown; i++) g.drawString(font, lines.get(i), box.x() + 4, box.y() + 3 + i * 10, TEXT, false);
    }

    private Rect worldBounds() {
        int left = 0;
        int top = 0;
        int right = 40;
        int bottom = 40;
        if (!scripts.isEmpty()) {
            Rect first = scripts.get(0).stack().bounds();
            left = first.x();
            top = first.y();
            right = first.right();
            bottom = first.bottom();
            for (ScriptLayout script : scripts) {
                Rect r = script.stack().bounds();
                left = Math.min(left, r.x());
                top = Math.min(top, r.y());
                right = Math.max(right, r.right());
                bottom = Math.max(bottom, r.bottom());
            }
        }
        return new Rect(left, top, right - left, bottom - top);
    }

    private void clampCamera() {
        Rect bounds = worldBounds();
        int xMargin = dragging ? 64 : Math.max(0, canvas.w() - 40);
        int yMargin = dragging ? 64 : Math.max(0, canvas.h() - 40);
        int right = dragging ? bounds.right() + 24 : bounds.right() - Math.min(bounds.w(), 40);
        int bottom = dragging ? bounds.bottom() + 24 : bounds.bottom() - Math.min(bounds.h(), 40);
        cameraX = Math.max(bounds.x() - xMargin, Math.min(cameraX, Math.max(right, bounds.x() - 16)));
        cameraY = Math.max(bounds.y() - yMargin, Math.min(cameraY, Math.max(bottom, bounds.y() - 16)));
    }

    private void drawScrollHints(GraphicContext g) {
        Rect world = worldBounds();
        if (world.bottom() > cameraY + canvas.h() && !scripts.isEmpty()) {
            for (int i = 0; i < 8; i++) g.fill(canvas.x(), canvas.bottom() - 8 + i, canvas.right(), canvas.bottom() - 7 + i,
                    CANVAS & 0xFFFFFF | (20 * i) << 24);
        }
        if (world.right() > cameraX + canvas.w() && !scripts.isEmpty()) {
            for (int i = 0; i < 16; i++) g.fill(canvas.right() - 16 + i, canvas.y(), canvas.right() - 15 + i, canvas.bottom(),
                    CANVAS & 0xFFFFFF | (12 * i) << 24);
        }
        long elapsed = Util.getMillis() - lastPan;
        if (elapsed > 1000 || scripts.isEmpty()) return;
        int alpha = 255 - (int) Math.max(0, elapsed - 750) * 255 / 250;
        drawScrollHint(g, new Rect(canvas.right() - 5, canvas.y() + 2, 3, canvas.h() - 4),
                world.y(), world.h(), cameraY, canvas.h(), true, alpha);
        drawScrollHint(g, new Rect(canvas.x() + 2, canvas.bottom() - 5, canvas.w() - 4, 3),
                world.x(), world.w(), cameraX, canvas.w(), false, alpha);
    }

    private void drawScrollHint(GraphicContext g, Rect track, int start, int span, int camera, int viewport,
                                boolean vertical, int alpha) {
        int length = vertical ? track.h() : track.w();
        if (span <= viewport || length < 20) return;
        int thumb = Math.min(length - 1, Math.max(16, length * viewport / span));
        int offset = (length - thumb) * Math.max(0, Math.min(span - viewport, camera - start)) / (span - viewport);
        ModularEditorLayout.fill(g, track, 0x99080A0F, alpha);
        ModularEditorLayout.fill(g, vertical ? new Rect(track.x(), track.y() + offset, 3, thumb)
                : new Rect(track.x() + offset, track.y(), thumb, 3), 0xFF5A6578, alpha);
    }

    private void autoPan(int x, int y) {
        long now = Util.getMillis();
        if (!canvas.contains(x, y) || overPalette(x, y) || now - lastAutoPan < 16) return;
        lastAutoPan = now;
        int dx = edgeSpeed(x - canvas.x(), canvas.right() - x);
        int dy = edgeSpeed(y - canvas.y(), canvas.bottom() - y);
        if (dx == 0 && dy == 0) return;
        cameraX += dx;
        cameraY += dy;
        clampCamera();
        lastPan = now;
    }

    private int edgeSpeed(int low, int high) {
        if (low < 16 && low <= high) return -12 + low * 6 / 16;
        if (high < 16) return 12 - high * 6 / 16;
        return 0;
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        int x = (int) mouseX;
        int y = (int) mouseY;
        if (input != null) {
            if (button == 0 && inputBounds().contains(x, y)) return input.mouseClicked(mouseX, mouseY, button);
            commitEdit(true);
            return true;
        }
        if (button == 2 && canvas.contains(x, y) && !overPalette(x, y)) {
            panning = true;
            panMouseX = mouseX;
            panMouseY = mouseY;
            panRemainderX = 0;
            panRemainderY = 0;
            return true;
        }
        if (button != 0) return super.mouseClicked(mouseX, mouseY, button);
        if (super.mouseClicked(mouseX, mouseY, button)) return true;

        clearDrag();
        pressX = x;
        pressY = y;
        if (overPalette(x, y)) {
            if (x < railWidth()) {
                clickRail(y);
            } else {
                PaletteItem item = paletteItemAt(x, y);
                if (item != null) {
                    ModularBlock block = factory.createBlock(item.type());
                    if (block != null) {
                        int dx = x - item.node().bounds().x();
                        int dy = y + paletteScroll - item.node().bounds().y();
                        createDrag(List.of(block), null, null, -1, null, dx, dy, true);
                    }
                }
            }
            return true;
        }
        if (!canvas.contains(x, y)) return false;

        int wx = worldX(x);
        int wy = worldY(y);
        PartHit hit = partAt(wx, wy);
        if (hit != null) {
            Node expr = hit.part().expression();
            if (expr == null) {
                clickPart = hit;
            } else {
                createDrag(List.of(expr.block()), hit.root(), null, -1, hit,
                        wx - expr.bounds().x(), wy - expr.bounds().y(), false);
            }
        } else {
            CommandHit command = commandAt(wx, wy);
            if (command != null) {
                Node node = command.stack().nodes().get(command.index());
                List<ModularBlock> source = command.stack().source();
                createDrag(List.copyOf(source.subList(command.index(), source.size())),
                        command.root(), command.stack(), command.index(), null,
                        wx - node.bounds().x(), wy - node.bounds().y(), false);
            }
        }
        return true;
    }

    private void clickRail(int y) {
        if (drawerMode && y < canvas.y() + 20) {
            drawerOpen = !drawerOpen;
            return;
        }
        for (int i = 0; i < groups.size(); i++) {
            if (y < railY(i) || y >= railY(i) + 16) continue;
            paletteScroll = groups.get(i).y() - canvas.y();
            clampPalette();
            if (drawerMode) drawerOpen = true;
            return;
        }
    }

    private PaletteItem paletteItemAt(int x, int y) {
        if (x < railWidth() || x >= paletteEdge() || y < canvas.y() || y >= height) return null;
        if (paletteScroll > 0 && y < canvas.y() + 14) return null;
        for (PaletteItem item : paletteItems) {
            Rect r = item.node().bounds();
            if (r.grow(3).contains(x, y + paletteScroll)) return item;
        }
        return null;
    }

    private void createDrag(List<ModularBlock> moving, ScriptLayout root, Stack origin, int originIndex,
                            PartHit originSlot, int dx, int dy, boolean fromPalette) {
        Set<ModularBlock> ghosts = Collections.newSetFromMap(new IdentityHashMap<>());
        for (ModularBlock block : moving) collectTree(block, ghosts);
        Stack preview = layout.stack(moving, 0, 0, WORLD_WIDTH, false);
        drag = new Drag(moving, root, origin, originIndex, originSlot, dx, dy, preview, ghosts, fromPalette);
    }

    private void collectTree(ModularBlock block, Set<ModularBlock> blocks) {
        if (!blocks.add(block)) return;
        for (ModularComponent c : block.getComponentList()) {
            if (c.hasExpr()) collectTree(c.getExpr(), blocks);
        }
        for (var container : block.getContainers()) {
            for (ModularBlock child : container.getBlockList()) collectTree(child, blocks);
        }
    }

    private void clearDrag() {
        drag = null;
        dragging = false;
        clickPart = null;
        snapped = null;
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dx, double dy) {
        if (input != null && button == 0) return input.mouseDragged(mouseX, mouseY, button, dx, dy);
        if (button == 2 && panning) {
            panRemainderX += panMouseX - mouseX;
            panRemainderY += panMouseY - mouseY;
            int x = (int) panRemainderX;
            int y = (int) panRemainderY;
            cameraX += x;
            cameraY += y;
            panRemainderX -= x;
            panRemainderY -= y;
            panMouseX = mouseX;
            panMouseY = mouseY;
            clampCamera();
            lastPan = Util.getMillis();
            return true;
        }
        if (button != 0 || drag == null) return super.mouseDragged(mouseX, mouseY, button, dx, dy);
        if (!dragging && Math.hypot(mouseX - pressX, mouseY - pressY) > 5) {
            dragging = true;
            if (drag.fromPalette() && drawerMode) drawerOpen = false;
        }
        return true;
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (button == 2) {
            panning = false;
            return true;
        }
        if (button != 0) return super.mouseReleased(mouseX, mouseY, button);
        if (input != null) return input.mouseReleased(mouseX, mouseY, button);
        if (dragging) {
            Target target = targetAt((int) mouseX, (int) mouseY);
            applyTarget(target);
            clearDrag();
            clampCamera();
            return true;
        }
        PartHit clicked = clickPart;
        clearDrag();
        if (clicked != null && !overPalette((int) mouseX, (int) mouseY)
                && clicked.part().bounds().contains(worldX(mouseX), worldY(mouseY))) {
            activatePart(clicked);
            return true;
        }
        return super.mouseReleased(mouseX, mouseY, button);
    }

    private CommandHit commandAt(int x, int y) {
        for (int i = scripts.size() - 1; i >= 0; i--) {
            ScriptLayout root = scripts.get(i);
            CommandHit hit = commandAt(root, root.stack(), x, y);
            if (hit != null) return hit;
        }
        return null;
    }

    private CommandHit commandAt(ScriptLayout root, Stack stack, int x, int y) {
        for (int i = 0; i < stack.nodes().size(); i++) {
            Node node = stack.nodes().get(i);
            Rect bounds = node.bounds();
            if (!bounds.contains(x, y)) {
                int overhang = y - bounds.bottom();
                if (!hasBottom(node.block()) || overhang < 0 || overhang >= CONNECTOR_HEIGHT
                        || x < bounds.x() + 8 + overhang || x >= bounds.x() + 20 - overhang) continue;
            }
            boolean inOpening = false;
            for (Cavity cavity : node.cavities()) {
                if (!cavity.area(node).contains(x, y)) continue;
                CommandHit hit = commandAt(root, cavity.stack(), x, y);
                if (hit != null) return hit;
                inOpening = true;
                break;
            }
            if (!inOpening) return new CommandHit(root, stack, i, node);
        }
        return null;
    }

    private PartHit partAt(int x, int y) {
        for (int i = scripts.size() - 1; i >= 0; i--) {
            ScriptLayout root = scripts.get(i);
            PartHit found = partAt(root, root.stack().nodes(), x, y);
            if (found != null) return found;
            if (commandAt(root, root.stack(), x, y) != null) return null;
        }
        return null;
    }

    private PartHit partAt(ScriptLayout root, List<Node> nodes, int x, int y) {
        for (Node node : nodes) {
            if (!node.bounds().contains(x, y)) continue;
            for (Part part : node.parts()) {
                if (part.component().isLabel() || !part.bounds().contains(x, y)) continue;
                if (part.expression() != null) {
                    PartHit nested = partAt(root, List.of(part.expression()), x, y);
                    if (nested != null) return nested;
                }
                return new PartHit(root, node, part);
            }
            for (Cavity cavity : node.cavities()) {
                if (!cavity.area(node).contains(x, y)) continue;
                PartHit nested = partAt(root, cavity.stack().nodes(), x, y);
                if (nested != null) return nested;
            }
        }
        return null;
    }

    private Target targetAt(int x, int y) {
        if (overPalette(x, y)) {
            snapped = null;
            return drag.fromPalette() ? null : new DeleteTarget();
        }
        if (!canvas.contains(x, y)) {
            snapped = null;
            return new Rejected(null, "modular.fangsu.drop.outside", false);
        }
        int wx = worldX(x);
        int wy = worldY(y);
        ModularBlock first = drag.blocks().get(0);
        if (first.isExpression()) return expressionTarget(wx, wy);
        return commandTarget(wx, wy);
    }

    private Target expressionTarget(int x, int y) {
        PartHit hit = partAt(x, y);
        if (hit == null) return new Rejected(null, "modular.fangsu.drop.expression", false);
        Part part = hit.part();
        if (drag.originSlot() != null && part == drag.originSlot().part()) {
            return new Rejected(part.bounds(), "modular.fangsu.drop.return", true);
        }
        if (drag.ghosts().contains(hit.owner().block())) {
            return new Rejected(part.bounds(), "modular.fangsu.drop.self", false);
        }
        if (!part.component().acceptsShape(drag.blocks().get(0).getShape())) {
            String key = switch (part.component().getKind()) {
                case CHOICE -> "modular.fangsu.drop.choice";
                case BOOLEAN -> "modular.fangsu.drop.boolean";
                case NUMBER -> "modular.fangsu.drop.number";
                default -> "modular.fangsu.drop.expression";
            };
            return new Rejected(part.bounds(), key, false);
        }
        return new SlotTarget(part);
    }

    private Target commandTarget(int x, int y) {
        int left = x - drag.offsetX();
        int top = y - drag.offsetY();
        List<JoinTarget> joins = new ArrayList<>();
        for (ScriptLayout script : scripts) collectJoins(script.stack(), null, 0, joins);
        if (snapped != null && distance(left, top, snapped) <= RELEASE_RADIUS) return snapped;

        JoinTarget best = null;
        double nearest = SNAP_RADIUS;
        for (JoinTarget join : joins) {
            double distance = distance(left, top, join);
            if (distance < nearest || distance == nearest && (best == null || join.depth() >= best.depth())) {
                best = join;
                nearest = distance;
            }
        }
        if (best != null) {
            if (best.reason() != null) {
                snapped = null;
                return new Rejected(best.marker(), best.reason(), best.stack() == drag.origin() && best.index() == drag.originIndex());
            }
            snapped = best;
            return best;
        }
        snapped = null;

        CommandHit pointing = commandAt(x, y);
        if (pointing != null && drag.ghosts().contains(pointing.node().block())) {
            return new Rejected(pointing.node().bounds(), "modular.fangsu.drop.return", true);
        }
        Rect cavity = pointing == null ? draggedCavityAt(x, y) : null;
        if (cavity != null) return new Rejected(cavity, "modular.fangsu.drop.self", false);

        Stack preview = drag.preview();
        return new FreeTarget(new Rect(left, top, preview.bounds().w(), preview.bounds().h()));
    }

    private double distance(int x, int y, JoinTarget target) {
        return Math.hypot(x - target.marker().x(), y - target.marker().y());
    }

    private Rect draggedCavityAt(int x, int y) {
        for (ModularBlock moving : drag.blocks()) {
            for (ScriptLayout root : scripts) {
                Rect cavity = draggedCavityAt(root.stack(), moving, x, y);
                if (cavity != null) return cavity;
            }
        }
        return null;
    }

    private Rect draggedCavityAt(Stack stack, ModularBlock moving, int x, int y) {
        for (Node node : stack.nodes()) {
            if (!node.bounds().contains(x, y)) continue;
            for (Cavity cavity : node.cavities()) {
                Rect area = cavity.area(node);
                if (!area.contains(x, y)) continue;
                if (node.block() == moving) return area;
                Rect found = draggedCavityAt(cavity.stack(), moving, x, y);
                if (found != null) return found;
            }
        }
        return null;
    }

    private void collectJoins(Stack stack, Rect cavity, int depth, List<JoinTarget> target) {
        List<Node> nodes = stack.nodes();
        int count = nodes.size();
        ModularBlock first = drag.blocks().get(0);
        ModularBlock last = drag.blocks().get(drag.blocks().size() - 1);
        int markerWidth = Math.max(48, cavity == null ? stack.bounds().w() : cavity.w());
        for (int i = 0; i <= count; i++) {
            if (stack == drag.origin() && i > drag.originIndex()) break;
            Node previous = i == 0 ? null : nodes.get(i - 1);
            Node next = i == count ? null : nodes.get(i);
            int y = previous == null ? stack.bounds().y() : previous.bounds().bottom();
            String reason = null;
            if (stack == drag.origin() && i == drag.originIndex()) {
                reason = "modular.fangsu.drop.return";
            } else if (previous != null && !hasBottom(previous.block())) {
                reason = "modular.fangsu.drop.cap";
            } else if ((first.isBegin() && (previous != null || cavity != null)) || (next != null && next.block().isBegin())) {
                reason = "modular.fangsu.drop.hat";
            } else if (next != null && !hasBottom(last)) {
                reason = "modular.fangsu.drop.cap";
            }
            target.add(new JoinTarget(stack, i, new Rect(stack.bounds().x(), y, markerWidth, 2), cavity, depth, reason));
        }
        for (Node node : nodes) {
            if (drag.ghosts().contains(node.block())) continue;
            for (Cavity inner : node.cavities()) collectJoins(inner.stack(), inner.area(node), depth + 1, target);
        }
    }

    private void applyTarget(Target target) {
        if (target == null || target instanceof Rejected) return;
        if (target instanceof FreeTarget free && drag.root() != null && drag.origin() == drag.root().stack()
                && drag.originIndex() == 0) {
            drag.root().script().setX(free.area().x());
            drag.root().script().setY(free.area().y());
        } else {
            detachDrag();
            if (target instanceof SlotTarget slot) {
                slot.part().component().setExpr(drag.blocks().get(0));
            } else if (target instanceof JoinTarget join) {
                join.stack().source().addAll(join.index(), drag.blocks());
            } else if (target instanceof FreeTarget free) {
                ModularScript script = new ModularScript(free.area().x(), free.area().y());
                script.mutableBlocks().addAll(drag.blocks());
                document.addScript(script);
            }
        }
        changed();
    }

    private void detachDrag() {
        if (drag.originSlot() != null) {
            drag.originSlot().part().component().clearExpr();
        } else if (drag.origin() != null) {
            List<ModularBlock> blocks = drag.origin().source();
            blocks.subList(drag.originIndex(), blocks.size()).clear();
            if (blocks.isEmpty() && drag.origin() == drag.root().stack()) document.removeScript(drag.root().script());
        }
    }

    private void activatePart(PartHit hit) {
        ModularComponent component = hit.part().component();
        switch (component.getKind()) {
            case BOOLEAN -> {
                component.setBoolean(!component.asBoolean());
                changed();
            }
            case CHOICE -> {
                List<String> items = component.getItems();
                if (items.isEmpty()) return;
                int current = items.indexOf(component.asString());
                component.setString(items.get((current + 1) % items.size()));
                changed();
            }
            case TEXT, NUMBER -> beginEdit(hit);
            default -> { }
        }
    }

    private void beginEdit(PartHit hit) {
        editPart = hit;
        invalidInput = false;
        ModularComponent component = hit.part().component();
        String value = component.getKind() == ModularComponent.Kind.NUMBER ? layout.display(component) : component.asString();
        Rect r = editBounds(value);
        input = new EditBox(font, r.x(), r.y(), r.w(), r.h(),
                ComponentHelper.translatable(component.getKind() == ModularComponent.Kind.NUMBER
                        ? "modular.fangsu.edit.number" : "modular.fangsu.edit.text"));
        input.setBordered(false);
        input.setTextColor(0xFF1B1F27);
        input.setMaxLength(Math.max(32767, value.length()));
        input.setValue(value);
        input.setResponder(text -> {
            invalidInput = false;
            Rect next = editBounds(text);
            input.setWidth(next.w());
            //#if MC_VERSION >= 11903
            input.setX(next.x());
            input.setY(next.y());
            //#else
            //$$ input.x = next.x();
            //$$ input.y = next.y();
            //#endif
        });
        //#if MC_VERSION >= 11904
        input.setFocused(true);
        //#else
        //$$ input.setFocus(true);
        //#endif
    }

    private Rect editBounds(String value) {
        Rect slot = editPart.part().bounds();
        int x = Math.max(canvas.x() + 4, Math.min(screenX(slot.x()), canvas.right() - 20));
        int y = Math.max(canvas.y() + 2, Math.min(screenY(slot.y()), canvas.bottom() - SLOT_HEIGHT - 2));
        int available = Math.max(1, Math.min(240, canvas.right() - x - 4));
        int w = Math.min(available, Math.max(slot.w(), font.width(value) + 8));
        return new Rect(x, y, w, SLOT_HEIGHT);
    }

    private Rect inputBounds() {
        return new Rect(BasicConfigScreen.widgetX(input), BasicConfigScreen.widgetY(input),
                input.getWidth(), input.getHeight());
    }

    private void drawEditor(GraphicContext g, int mouseX, int mouseY, float tick) {
        Rect r = inputBounds();
        int color = invalidInput ? DANGER : ACCENT;
        if (canvas.w() <= 0 || canvas.h() <= 0) return;
        g.enableScissor(canvas.x(), canvas.y(), canvas.right(), canvas.bottom());
        try {
            outline(g, r.grow(2), invalidInput ? 0x66FF5C5C : 0x66569DFF, 255);
            outline(g, r.grow(1), color, 255);
            ModularEditorLayout.fill(g, r, 0xFFF4F7FC, 255);
            input.render(g.asMinecraft(), mouseX, mouseY, tick);
            String hint = translate(invalidInput ? "modular.fangsu.edit.invalid_number"
                    : editPart.part().component().getKind() == ModularComponent.Kind.NUMBER
                    ? "modular.fangsu.edit.number" : "modular.fangsu.edit.text");
            int labelY = r.bottom() + 20 < canvas.bottom() ? r.bottom() + 8 : r.y() - 16;
            drawTag(g, hint, r.x(), Math.max(canvas.y(), labelY), invalidInput ? DANGER : SECONDARY);
        } finally {
            g.disableScissor();
        }
    }

    private boolean commitEdit(boolean discardInvalid) {
        if (input == null) return true;
        ModularComponent component = editPart.part().component();
        String value = input.getValue();
        if (component.getKind() == ModularComponent.Kind.NUMBER) {
            double number;
            try {
                number = Double.parseDouble(value.trim());
            } catch (NumberFormatException e) {
                number = Double.NaN;
            }
            if (!Double.isFinite(number)) {
                if (discardInvalid) {
                    flashedPart = editPart.part();
                    flashUntil = Util.getMillis() + 400;
                    cancelEdit();
                } else {
                    invalidInput = true;
                }
                return false;
            }
            component.setNumber(number);
        } else {
            component.setString(value);
        }
        cancelEdit();
        changed();
        return true;
    }

    private void cancelEdit() {
        input = null;
        editPart = null;
        invalidInput = false;
    }

    //#if MC_VERSION < 12003
    @Override
    public void tick() {
        super.tick();
        if (input != null) input.tick();
    }
    //#endif

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (input == null) return super.keyPressed(keyCode, scanCode, modifiers);
        if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
            cancelEdit();
        } else if (keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER) {
            commitEdit(false);
        } else {
            input.keyPressed(keyCode, scanCode, modifiers);
        }
        return true;
    }

    @Override
    public boolean charTyped(char codePoint, int modifiers) {
        return input == null ? super.charTyped(codePoint, modifiers) : input.charTyped(codePoint, modifiers);
    }

    //#if MC_VERSION < 12003
    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double delta) {
    //#else
    //$$ @Override
    //$$ public boolean mouseScrolled(double mouseX, double mouseY, double horizontal, double delta) {
    //#endif
        if (input != null) return true;
        int x = (int) mouseX;
        int y = (int) mouseY;
        if (overPalette(x, y)) {
            if (!drawerMode || drawerOpen) {
                paletteScroll -= (int) Math.round(delta * 24);
                clampPalette();
            }
            return true;
        }
        if (canvas.contains(x, y)) {
            if (hasShiftDown()) cameraX -= (int) Math.round(delta * 24);
            else cameraY -= (int) Math.round(delta * 24);
            //#if MC_VERSION >= 12003
            //$$ cameraX -= (int) Math.round(horizontal * 24);
            //#endif
            clampCamera();
            lastPan = Util.getMillis();
            return true;
        }
        //#if MC_VERSION < 12003
        return super.mouseScrolled(mouseX, mouseY, delta);
        //#else
        //$$ return super.mouseScrolled(mouseX, mouseY, horizontal, delta);
        //#endif
    }

    private void changed() {
        dirty = !baseline.equals(ModularCodec.documentToJson(document));
        buildDocument();
        clampCamera();
        saveError = null;
    }

    public void saveAndClose() {
        if (!commitEdit(false)) return;
        try {
            if (!loadFailed || dirty) setter.accept(ModularCodec.documentToJson(document));
            onClose();
        } catch (RuntimeException e) {
            Main.LOGGER.error("[ModularEditing] save failed", e);
            saveError = translate("modular.fangsu.save_error");
        }
    }

    @Override
    public void onClose() {
        minecraft.setScreen(parent);
    }

    private record ScriptLayout(ModularScript script, Stack stack) {}
    private record PaletteGroup(ModularBlockFactory.FamilyInfo family, int y) {}
    private record PaletteItem(String type, Node node) {}
    private record PartHit(ScriptLayout root, Node owner, Part part) {}
    private record CommandHit(ScriptLayout root, Stack stack, int index, Node node) {}
    private record Drag(List<ModularBlock> blocks, ScriptLayout root, Stack origin, int originIndex,
                        PartHit originSlot, int offsetX, int offsetY, Stack preview,
                        Set<ModularBlock> ghosts, boolean fromPalette) {}

    private sealed interface Target permits JoinTarget, SlotTarget, FreeTarget, DeleteTarget, Rejected {}
    private record JoinTarget(Stack stack, int index, Rect marker, Rect cavity, int depth, String reason) implements Target {}
    private record SlotTarget(Part part) implements Target {}
    private record FreeTarget(Rect area) implements Target {}
    private record DeleteTarget() implements Target {}
    private record Rejected(Rect area, String message, boolean returning) implements Target {}
}
