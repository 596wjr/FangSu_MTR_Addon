package com.fangsu.ui;

import com.fangsu.mappings.ComponentHelper;
import com.fangsu.modular.BlockShape;
import com.fangsu.modular.ContainerObject;
import com.fangsu.modular.ModularBlock;
import com.fangsu.modular.ModularComponent;
import com.fangsu.utils.GraphicContext;
import net.minecraft.client.gui.Font;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/** 积木的像素几何。绘制、点击与吸附都使用同一份布局。 */
final class ModularEditorLayout {
    static final int SLOT_HEIGHT = 12;
    static final int ARM = 12;
    static final int CONNECTOR_HEIGHT = 3;
    static final int CANVAS = 0xFF141922;
    static final int LINE = 0xFF2F3A4E;
    static final int TEXT = 0xFFE8ECF3;
    static final int ACCENT = 0xFF569DFF;
    private static final int[] HAT_INSET = {12, 8, 5, 3, 1, 0};

    private final Font font;

    ModularEditorLayout(Font font) {
        this.font = font;
    }

    Stack stack(List<ModularBlock> blocks, int x, int y, int maxWidth, boolean palette) {
        List<Node> nodes = new ArrayList<>();
        int bottom = y;
        int width = 0;
        for (ModularBlock block : blocks) {
            Node node = node(block, x, bottom, maxWidth, palette, 0);
            nodes.add(node);
            bottom = node.bounds().bottom();
            width = Math.max(width, node.bounds().w());
        }
        return new Stack(blocks, nodes, new Rect(x, y, width, bottom - y));
    }

    private Node node(ModularBlock block, int x, int y, int maxWidth, boolean palette, int depth) {
        boolean expression = block.isExpression();
        int padding = expression ? 4 : 8;
        int minWidth = switch (block.getShape()) {
            case HAT -> 64;
            case REPORTER -> 20;
            case PREDICATE -> 28;
            default -> 48;
        };
        int widthLimit = Math.max(minWidth, maxWidth);
        Run run = measureRun(block, widthLimit - 2 * padding);
        int width = Math.min(widthLimit, Math.max(minWidth, run.width() + 2 * padding));
        int hat = block.isBegin() ? HAT_INSET.length : 0;
        int lineHeight = expression ? run.height() + 4 : Math.max(20, run.height() + 8);
        int bottom = y + hat + lineHeight;
        List<Cavity> cavities = new ArrayList<>();
        if (!expression) {
            for (ContainerObject container : block.getContainers()) {
                Stack inside = stack(container.mutableList(), x + ARM, bottom, widthLimit - ARM, palette);
                int cavityHeight = Math.max(palette ? 10 : 14, inside.bounds().h());
                width = Math.max(width, ARM + Math.max(28, inside.bounds().w()));
                cavities.add(new Cavity(inside, bottom, cavityHeight));
                bottom += cavityHeight + 8;
            }
        }

        List<Part> parts = new ArrayList<>();
        int partX = x + padding;
        int center = y + hat + lineHeight / 2;
        for (Measure part : run.parts()) {
            ModularComponent component = part.component();
            int partWidth = part.width();
            Node nested = component.hasExpr()
                    ? node(component.getExpr(), partX, center - part.height() / 2, partWidth, palette, depth + 1)
                    : null;
            parts.add(new Part(component, part.text(),
                    new Rect(partX, center - part.height() / 2, partWidth, part.height()), nested));
            partX += partWidth + 4;
        }
        return new Node(block, new Rect(x, y, width, bottom - y), y + hat, lineHeight, depth, parts, cavities);
    }

    private Run measureRun(ModularBlock block, int limit) {
        List<Measure> parts = new ArrayList<>();
        int height = SLOT_HEIGHT;
        for (ModularComponent c : block.getComponentList()) {
            String text = display(c);
            if (c.isLabel()) {
                parts.add(new Measure(c, text, font.width(text), SLOT_HEIGHT));
            } else if (c.hasExpr()) {
                Run nested = measureRun(c.getExpr(), Math.max(12, limit - 8));
                int min = c.getExpr().getShape() == BlockShape.PREDICATE ? 28 : 20;
                parts.add(new Measure(c, "", Math.max(min, nested.width() + 8), nested.height() + 4));
                height = Math.max(height, nested.height() + 4);
            } else {
                if (c.getKind() == ModularComponent.Kind.TEXT) text = ellipsize(text, 96);
                int padding = switch (c.getKind()) {
                    case CHOICE -> 14;
                    case BOOLEAN -> 18;
                    default -> 8;
                };
                int min = switch (c.getKind()) {
                    case NUMBER -> 20;
                    case BOOLEAN -> 26;
                    default -> 28;
                };
                parts.add(new Measure(c, text, Math.max(min, font.width(text) + padding), SLOT_HEIGHT));
            }
        }
        // 先缩短字段，再缩短标签。真正的内容由悬停提示或原位编辑显示。
        int excess = runWidth(parts) - limit;
        for (int pass = 0; pass < 2 && excess > 0; pass++) {
            for (int i = parts.size() - 1; i >= 0 && excess > 0; i--) {
                Measure part = parts.get(i);
                if (part.component().isLabel() != (pass == 1)) continue;
                int minimum = pass == 1 ? 6 : part.component().hasExpr() ? 28 : 18;
                int width = Math.max(minimum, part.width() - excess);
                if (width >= part.width()) continue;
                int textWidth = width - (pass == 1 ? 0 : part.component().getKind() == ModularComponent.Kind.CHOICE ? 12 : 6);
                parts.set(i, new Measure(part.component(), ellipsize(part.text(), textWidth), width, part.height()));
                excess -= part.width() - width;
            }
        }
        return new Run(parts, runWidth(parts), height);
    }

    private int runWidth(List<Measure> parts) {
        return parts.stream().mapToInt(Measure::width).sum() + Math.max(0, parts.size() - 1) * 4;
    }

    String display(ModularComponent component) {
        return switch (component.getKind()) {
            case NUMBER -> number(component.asNumber());
            case TEXT -> component.asString();
            case CHOICE -> {
                String option = component.asString();
                if (component.getName().equals("light") || component.getName().equals("disp")) {
                    String key = switch (option) {
                        case "red", "green", "yellow" -> "modular.fangsu.tl.light." + option;
                        default -> option;
                    };
                    yield translate(key);
                }
                yield translate(option);
            }
            case BOOLEAN -> component.getName().equals("on")
                    ? translate(component.asBoolean() ? "options.on" : "options.off")
                    : translate(component.asBoolean() ? "gui.yes" : "gui.no");
            case LABEL -> translate(component.getName());
        };
    }

    private static String number(double value) {
        long whole = (long) value;
        return value == whole && Math.abs(value) < 1E15 ? Long.toString(whole) : Double.toString(value);
    }

    String ellipsize(String text, int width) {
        if (font.width(text) <= width) return text;
        int ellipsis = font.width("…");
        return width < ellipsis ? "" : font.plainSubstrByWidth(text, width - ellipsis) + "…";
    }

    String describe(Node node) {
        return node.parts().stream().map(part -> part.expression() == null ? display(part.component())
                : "[" + describe(part.expression()) + "]").filter(text -> !text.isEmpty())
                .collect(java.util.stream.Collectors.joining(" "));
    }

    static String translate(String key) {
        return ComponentHelper.translatable(key).getString();
    }

    void drawStack(GraphicContext g, Stack stack, int alpha, Set<ModularBlock> dimmed) {
        List<Node> nodes = stack.nodes();
        for (int i = nodes.size() - 1; i >= 0; i--) {
            Node node = nodes.get(i);
            drawNode(g, node, alpha, i > 0, i + 1 < nodes.size(), dimmed);
        }
    }

    void drawNode(GraphicContext g, Node node, int alpha, boolean connectedAbove, boolean connectedBelow,
                  Set<ModularBlock> dimmed) {
        boolean ghost = dimmed.contains(node.block());
        int opacity = ghost ? Math.min(alpha, 89) : alpha;
        Rect bounds = node.bounds();
        int color = node.block().getColor().getRGB();
        if (node.depth() % 2 != 0) color = mix(color, 0xFFFFFFFF, 0.14);
        Rect head = new Rect(bounds.x(), node.headY(), bounds.w(), node.headHeight());
        if (node.block().isExpression()) {
            shape(g, head, node.block().getShape() == BlockShape.PREDICATE ? 3 : 2, color, opacity);
        } else {
            boolean body = !node.cavities().isEmpty();
            boolean tab = !body && hasBottom(node.block());
            band(g, head, color, opacity, !node.block().isBegin(), tab, !body && !tab, connectedAbove, connectedBelow);
            if (node.block().isBegin()) hat(g, bounds.x(), bounds.y(), color, opacity);
            for (Cavity cavity : node.cavities()) {
                Rect inside = cavity.area(node);
                fill(g, inside, 0x26000000, opacity);
                Rect arm = new Rect(bounds.x(), inside.y(), ARM, inside.h());
                fill(g, arm, color, opacity);
                fill(g, new Rect(arm.x(), arm.y(), 1, arm.h()), scale(color, 0.5), opacity);
                fill(g, new Rect(arm.x() + 1, arm.y(), 1, arm.h()), mix(color, 0xFFFFFFFF, 0.22), opacity);
                if (cavity.stack().nodes().isEmpty()) dashed(g, inside, LINE, opacity);
                drawStack(g, cavity.stack(), opacity, dimmed);
                boolean last = cavity == node.cavities().get(node.cavities().size() - 1);
                Rect foot = new Rect(bounds.x(), inside.bottom(), bounds.w(), 8);
                band(g, foot, color, opacity, false, last && hasBottom(node.block()),
                        last && !hasBottom(node.block()), false, connectedBelow);
                connector(g, inside.x(), inside.y(), color, opacity);
                if (!cavity.stack().nodes().isEmpty()) {
                    Node tail = cavity.stack().nodes().get(cavity.stack().nodes().size() - 1);
                    if (hasBottom(tail.block())) connector(g, inside.x(), tail.bounds().bottom(),
                            tail.block().getColor().getRGB(), opacity);
                }
            }
        }

        for (Part part : node.parts()) {
            if (part.expression() != null) {
                drawNode(g, part.expression(), opacity, false, false, dimmed);
            } else if (part.component().isLabel()) {
                int y = part.bounds().y() + 2;
                g.drawString(font, part.text(), part.bounds().x() + 1, y + 1, alpha(scale(color, 0.72), opacity), false);
                g.drawString(font, part.text(), part.bounds().x(), y, alpha(0xFFFFFFFF, opacity), false);
            } else {
                drawSocket(g, part, color, opacity);
            }
        }
        if (ghost) dashed(g, bounds, 0xFF8E99AB, 160);
    }

    private void drawSocket(GraphicContext g, Part part, int blockColor, int opacity) {
        Rect box = part.bounds();
        ModularComponent.Kind kind = part.component().getKind();
        boolean choice = kind == ModularComponent.Kind.CHOICE;
        int fill = choice ? mix(blockColor, 0xFFFFFFFF, 0.20) : scale(blockColor, 0.60);
        int text = choice ? 0xFF1B1F27 : 0xFFFFFFFF;
        int corners = kind == ModularComponent.Kind.BOOLEAN ? 3 : kind == ModularComponent.Kind.NUMBER ? 2 : 1;
        shape(g, box, corners, fill, scale(blockColor, 0.40), opacity);
        int x = kind == ModularComponent.Kind.NUMBER ? box.x() + (box.w() - font.width(part.text())) / 2 : box.x() + 4;
        if (kind == ModularComponent.Kind.BOOLEAN && box.w() >= 24) {
            Rect dot = new Rect(x, box.y() + 4, 4, 4);
            if (part.component().asBoolean()) fill(g, dot, text, opacity);
            else outline(g, dot, text, opacity);
            x += 7;
        }
        g.drawString(font, ellipsize(part.text(), box.right() - x - (choice ? 10 : 3)), x, box.y() + 2, alpha(text, opacity), false);
        if (choice) {
            for (int i = 0; i < 3; i++) fill(g, new Rect(box.right() - 8 + i, box.y() + 5 + i, 5 - 2 * i, 1), text, opacity);
        }
    }

    private static void band(GraphicContext g, Rect r, int color, int opacity, boolean notch, boolean tab, boolean cap,
                             boolean connectedAbove, boolean connectedBelow) {
        int edge = scale(color, 0.50);
        int high = mix(color, 0xFFFFFFFF, 0.22);
        fill(g, new Rect(r.x(), r.y() + 1, 1, r.h() - 2), edge, opacity);
        fill(g, new Rect(r.right() - 1, r.y() + 1, 1, r.h() - 2), edge, opacity);
        fill(g, new Rect(r.x() + 1, r.y() + 1, 1, r.h() - 2), high, opacity);
        fill(g, new Rect(r.x() + 2, r.y() + CONNECTOR_HEIGHT, r.w() - 3, r.h() - CONNECTOR_HEIGHT - 1), color, opacity);
        for (int i = 0; i < CONNECTOR_HEIGHT; i++) {
            int left = notch ? 8 + i : 1;
            int right = notch ? 20 - i : 1;
            int rowColor = i == 0 ? connectedAbove ? high : edge : color;
            fill(g, new Rect(r.x() + 1, r.y() + i, left - 1, 1), rowColor, opacity);
            fill(g, new Rect(r.x() + right, r.y() + i, r.w() - right - 1, 1), rowColor, opacity);
            if (notch) {
                fill(g, new Rect(r.x() + left - 1, r.y() + i, 1, 1), edge, opacity);
                fill(g, new Rect(r.x() + right, r.y() + i, 1, 1), edge, opacity);
            }
        }
        int low = scale(color, 0.72);
        int bottom = r.bottom() - 1;
        int seam = connectedBelow ? low : edge;
        fill(g, new Rect(r.x() + 1, bottom, r.w() - 2, 1), seam, opacity);
        if (cap) fill(g, new Rect(r.x() + 1, bottom - 1, r.w() - 2, 1), low, opacity);
        if (tab) {
            fill(g, new Rect(r.x() + 8, bottom, 12, 1), color, opacity);
            connector(g, r.x(), r.bottom(), color, opacity);
        }
    }

    private static void hat(GraphicContext g, int x, int y, int color, int opacity) {
        for (int i = 0; i < HAT_INSET.length; i++) {
            int inset = HAT_INSET[i];
            fill(g, new Rect(x + inset, y + i, 48 - 2 * inset, 1), scale(color, 0.5), opacity);
            if (i > 0) fill(g, new Rect(x + inset + 1, y + i, 46 - 2 * inset, 1),
                    i < 3 ? mix(color, 0xFFFFFFFF, 0.22) : color, opacity);
        }
        fill(g, new Rect(x + 2, y + HAT_INSET.length, 44, 1), color, opacity);
    }

    static void connector(GraphicContext g, int x, int y, int color, int opacity) {
        for (int i = 0; i < CONNECTOR_HEIGHT; i++) {
            int width = 12 - 2 * i;
            fill(g, new Rect(x + 8 + i, y + i, width, 1), scale(color, 0.5), opacity);
            if (i < CONNECTOR_HEIGHT - 1)
                fill(g, new Rect(x + 9 + i, y + i, width - 2, 1), color, opacity);
        }
    }

    private static void shape(GraphicContext g, Rect rect, int corners, int color, int opacity) {
        shape(g, rect, corners, color, scale(color, 0.50), opacity);
    }

    private static void shape(GraphicContext g, Rect r, int corners, int color, int edge, int opacity) {
        for (int i = 0; i < r.h(); i++) {
            int distance = Math.min(i, r.h() - 1 - i);
            int inset = Math.max(0, corners - distance);
            int width = r.w() - inset * 2;
            fill(g, new Rect(r.x() + inset, r.y() + i, width, 1), edge, opacity);
            if (distance > 0) fill(g, new Rect(r.x() + inset + 1, r.y() + i, width - 2, 1), color, opacity);
        }
    }

    static boolean hasBottom(ModularBlock block) {
        return !block.isEnd() && !block.isStackTerminator();
    }

    static void fill(GraphicContext g, Rect r, int color, int opacity) {
        if (r.w() > 0 && r.h() > 0) g.fill(r.x(), r.y(), r.right(), r.bottom(), alpha(color, opacity));
    }

    static void outline(GraphicContext g, Rect r, int color, int opacity) {
        fill(g, new Rect(r.x(), r.y(), r.w(), 1), color, opacity);
        fill(g, new Rect(r.x(), r.bottom() - 1, r.w(), 1), color, opacity);
        fill(g, new Rect(r.x(), r.y() + 1, 1, r.h() - 2), color, opacity);
        fill(g, new Rect(r.right() - 1, r.y() + 1, 1, r.h() - 2), color, opacity);
    }

    static void dashed(GraphicContext g, Rect r, int color, int opacity) {
        for (int x = r.x(); x < r.right(); x += 5) {
            int w = Math.min(3, r.right() - x);
            fill(g, new Rect(x, r.y(), w, 1), color, opacity);
            fill(g, new Rect(x, r.bottom() - 1, w, 1), color, opacity);
        }
        for (int y = r.y() + 1; y < r.bottom() - 1; y += 5) {
            int h = Math.min(3, r.bottom() - y - 1);
            fill(g, new Rect(r.x(), y, 1, h), color, opacity);
            fill(g, new Rect(r.right() - 1, y, 1, h), color, opacity);
        }
    }

    private static int alpha(int color, int opacity) {
        return (color >>> 24) * opacity / 255 << 24 | color & 0xFFFFFF;
    }

    private static int scale(int color, double amount) {
        return mix(color, 0xFF000000, 1 - amount);
    }

    private static int mix(int from, int to, double amount) {
        int result = 0xFF000000;
        for (int shift = 0; shift < 24; shift += 8) {
            int start = from >> shift & 255;
            int end = to >> shift & 255;
            result |= (int) Math.round(start + (end - start) * amount) << shift;
        }
        return result;
    }

    record Rect(int x, int y, int w, int h) {
        int right() { return x + w; }
        int bottom() { return y + h; }
        boolean contains(int px, int py) { return px >= x && px < right() && py >= y && py < bottom(); }
        Rect grow(int amount) { return new Rect(x - amount, y - amount, w + 2 * amount, h + 2 * amount); }
    }

    record Stack(List<ModularBlock> source, List<Node> nodes, Rect bounds) {}
    record Node(ModularBlock block, Rect bounds, int headY, int headHeight, int depth, List<Part> parts, List<Cavity> cavities) {}
    record Part(ModularComponent component, String text, Rect bounds, Node expression) {}
    record Cavity(Stack stack, int y, int height) {
        Rect area(Node host) {
            return new Rect(host.bounds().x() + ARM, y, host.bounds().w() - ARM, height);
        }
    }
    private record Measure(ModularComponent component, String text, int width, int height) {}
    private record Run(List<Measure> parts, int width, int height) {}
}
