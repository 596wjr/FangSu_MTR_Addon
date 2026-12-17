package com.fangsu.ui;

import com.fangsu.Main;
import dev.architectury.platform.Platform;

import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.EnumMap;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;

/** 两种侧栏外观共用的客户端配色。调用方也可通过构造器提供调色板。 */
public record SidebarConfigStyle(Finish finish, double depth, Map<Color, Integer> colors, ExtraFinish extraFinish) {
    public enum Finish { FLAT, RAISED }
    public enum ExtraFinish { NATIVE, FLAT, RAISED }

    public enum Color {
        PANEL(0xF5141922), BAR(0xFF1A202B), DIVIDER(0xFF2F3A4E), TEXT(0xFFE8ECF3),
        LABEL(0xFFC9D2E0), HINT(0xFF8E99AB), DISABLED(0xFF687489),
        SECTION(0xFFB7C3D8), SECTION_LINE(0xFF2A3445), ACCENT(0xFF569DFF),
        SELECTION(0xFF1D3350), FIELD(0xFF10151D), HOVER(0xFF232C3B), ACTION(0xFF1E2531),
        SAVE_BACKGROUND(0xFF182231), SAVE_BORDER(0xFF3A6DB5),
        THUMB(0xFF9AA7BD), WARNING(0xFFFFC857), WARNING_BACKGROUND(0xFF2A2415),
        WARNING_TEXT(0xFFF3E3B3), DANGER(0xFFFF5C5C), SHADOW(0x59000000);

        private final int fallback;

        Color(int fallback) {
            this.fallback = fallback;
        }

        private String key() {
            return "color." + name().toLowerCase(Locale.ROOT);
        }
    }

    public static final SidebarConfigStyle DEFAULT = new SidebarConfigStyle(Finish.FLAT, 1, Map.of());

    public SidebarConfigStyle(Finish finish, double depth, Map<Color, Integer> colors) {
        this(finish, depth, colors, finish == Finish.RAISED ? ExtraFinish.RAISED : ExtraFinish.FLAT);
    }

    public SidebarConfigStyle {
        depth = Double.isFinite(depth) ? Math.max(0, Math.min(1, depth)) : 1;
        colors = Map.copyOf(colors);
    }

    public boolean hasDepth() {
        return finish == Finish.RAISED && depth > 0;
    }

    public int color(Color color) {
        return colors.getOrDefault(color, color.fallback);
    }

    public static SidebarConfigStyle load() {
        Path file = Platform.getConfigFolder().resolve("fangsu-sidebar.properties");
        try {
            if (!Files.exists(file)) {
                Files.createDirectories(file.getParent());
                try {
                    Files.writeString(file, example(), StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
                } catch (FileAlreadyExistsException ignored) {
                    // 保留玩家现有配置。
                }
            }
            Properties settings = new Properties();
            try (var reader = Files.newBufferedReader(file)) {
                settings.load(reader);
            }
            Finish finish = "raised".equalsIgnoreCase(settings.getProperty("style", "flat").trim())
                    ? Finish.RAISED : Finish.FLAT;
            Map<Color, Integer> colors = new EnumMap<>(Color.class);
            for (Color color : Color.values()) {
                String property = settings.getProperty(color.key());
                if (property == null) continue;
                String value = property.strip();
                if (value.startsWith("#")) value = value.substring(1);
                if (value.startsWith("0x") || value.startsWith("0X")) value = value.substring(2);
                if (value.length() != 6 && value.length() != 8) continue;
                try {
                    int argb = (int) Long.parseUnsignedLong(value, 16);
                    colors.put(color, value.length() == 6 ? argb | 0xFF000000 : argb);
                } catch (NumberFormatException ignored) {
                    // 单个无效颜色继续使用默认值。
                }
            }
            String extraStyle = settings.getProperty("extra_style", "").trim().toLowerCase(Locale.ROOT);
            ExtraFinish extraFinish = switch (extraStyle) {
                case "native" -> ExtraFinish.NATIVE;
                case "flat" -> ExtraFinish.FLAT;
                case "raised" -> ExtraFinish.RAISED;
                default -> finish == Finish.RAISED ? ExtraFinish.RAISED : ExtraFinish.FLAT;
            };
            return new SidebarConfigStyle(finish, readDepth(settings), colors, extraFinish);
        } catch (IOException | IllegalArgumentException e) {
            Main.LOGGER.debug("[FangSu] Could not load sidebar style", e);
            return DEFAULT;
        }
    }

    private static double readDepth(Properties settings) {
        try {
            return Double.parseDouble(settings.getProperty("depth", "1").trim());
        } catch (NumberFormatException ignored) {
            return 1;
        }
    }

    private static String example() {
        StringBuilder text = new StringBuilder("# FangSu sidebar appearance. Reopen the screen to reload.\n"
                + "# style: flat or raised. Depth: 0 to 1, used by raised.\nstyle=flat\ndepth=1\n\n"
                + "# Extra config controls follow style by default. Choose native, flat, or raised to override.\n"
                + "#extra_style=native\n\n"
                + "# Remove the leading # to override a color. Use RRGGBB or AARRGGBB.\n");
        for (Color color : Color.values()) {
            text.append('#').append(color.key()).append('=')
                    .append(String.format(Locale.ROOT, "%08X", color.fallback)).append('\n');
        }
        return text.toString();
    }
}
