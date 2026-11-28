package com.fangsu.train.lcds;

import com.fangsu.mtr.ColorNameTuple;
import com.fangsu.mtr.DrawableRoute;
import com.fangsu.mtr.RouteStopStatus;
import com.fangsu.scripting.G2dTextHelper;
import com.fangsu.scripting.TextUtil;
import com.fangsu.train.DoorOpenRecord;
import com.fangsu.train.LcdBase;
import com.fangsu.train.LcdInfo;
import com.fangsu.train.TrainStatus;
import com.fangsu.utils.ResourceUtil;
import net.minecraft.resources.ResourceLocation;

import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public class MtrLcd extends LcdBase {

    private static final ResourceLocation DISPLAY_LOGO = new ResourceLocation("mtr:textures/block/sign/logo.png");
    private static final Color DISPLAY_CENTER_COLOR = new Color(0xDFDEE5);
    private static final long DISPLAY_LANGUAGE_INTERVAL_MS = 5_000;

    private static Font CJK_FONT;
    private static Font NON_CJK_FONT;
    private static long fontResourceVersion = -1;

    private static void refreshFontVersion() {
        final long version = ResourceUtil.getReloadVersion();
        if (fontResourceVersion != version) {
            CJK_FONT = null;
            NON_CJK_FONT = null;
            fontResourceVersion = version;
        }
    }

    private static synchronized Font getCjkFont() {
        refreshFontVersion();
        if (CJK_FONT == null) CJK_FONT = ResourceUtil.loadFont(new ResourceLocation("mtr:font/noto-serif-cjk-tc-semibold.ttf"));
        return CJK_FONT;
    }

    private static synchronized Font getNonCjkFont() {
        refreshFontVersion();
        if (NON_CJK_FONT == null) NON_CJK_FONT = ResourceUtil.loadFont(new ResourceLocation("mtr:font/noto-sans-semibold.ttf"));
        return NON_CJK_FONT;
    }

    public static boolean isDisplay(String name) {
        return name.toLowerCase(Locale.ROOT).contains("display");
    }

    @Override
    public void draw(Graphics2D g, TrainStatus status, LcdInfo info, Map<String, Object> state, String side, int x, int y, int w, int h, Runnable callback) {
        final Font cjkFont = getCjkFont();
        final Font nonCjkFont = getNonCjkFont();

        if (isDisplay(side)) {
            drawDisplay(g, status, x, y, w, h, cjkFont, nonCjkFont);
            callback.run();
            return;
        }

        if (status.currentRoute == null || status.drawableRoute == null) {
            g.setColor(Color.WHITE);
            g.fillRect(x, y, w, h);
            g.setColor(Color.BLACK);
            drawStationNameCenter(g, x, y, w, h, "无线路信息", "No route loaded", cjkFont, nonCjkFont);
            drawMindTheGap(g, x, y, w, h, cjkFont, nonCjkFont);
            callback.run();
            return;
        }
        g.setColor(Color.WHITE);
        g.fillRect(x, y, w, h);

        int nextStationIndex = status.getThisRoutePlatformsNextIndexGlobal();
        DrawableRoute route = status.drawableRoute;
        List<DrawableRoute.DrawableRouteStation> stations = route.getStations(nextStationIndex);

        if (status.trainStatus == 3 || status.trainStatus == 2 || status.trainStatus == 1) {
            boolean isLeft = side.contains("left");
            boolean isReverse = isLeft == status.isReverse;

            drawRoute(g, x, y, w, h, route, stations, cjkFont, nonCjkFont, isReverse);
            drawRouteName(g, x, y, w, h, cjkFont, nonCjkFont, route.routeColor, route.routeName, isLeft);
            // 线路图屏：一角是线路颜色 + 线路名（上面这行），另一角常驻「请在…落车」
            drawDoorSideBadge(g, x, y, w, h, cjkFont, nonCjkFont, status, side);

        } else if (status.trainStatus == 4) {
            final DrawableRoute.DrawableRouteStation thisStation = findHighlightedStation(stations);
            if (thisStation != null) {
                String cjkName = TextUtil.getCjkMatching(thisStation.stationName, true);
                String nonCjkName = TextUtil.getCjkMatching(thisStation.stationName, false);
                drawStationNameCenter(g, x, y, w, h, cjkName, nonCjkName, cjkFont, nonCjkFont);
                drawMindTheGap(g, x, y, w, h, cjkFont, nonCjkFont);
                // 到站屏的「请在…落车」与线路图屏画在同一个角
                drawDoorSideBadge(g, x, y, w, h, cjkFont, nonCjkFont, status, side);
            } else {
                boolean isLeft = side.contains("left");
                boolean isReverse = isLeft == status.isReverse;
                drawRoute(g, x, y, w, h, route, stations, cjkFont, nonCjkFont, isReverse);
                drawRouteName(g, x, y, w, h, cjkFont, nonCjkFont, route.routeColor, route.routeName, isLeft);
                drawDoorSideBadge(g, x, y, w, h, cjkFont, nonCjkFont, status, side);
            }
        } else {
            g.setColor(Color.BLACK);
            g.drawString("state: " + status.trainStatus, x + 20, y + 20);
            drawStationNameCenter(g, x, y, w, h, "方速MTR扩展", "FangSu MTR Addon", cjkFont, nonCjkFont);
            drawMindTheGap(g, x, y, w, h, cjkFont, nonCjkFont);
        }
//        g.setColor(Color.BLACK);
//        g.drawString("side: " + side, x + 20, y + 60);
//        g.drawString("is_reversed: " + (status.isReverse ? "true" : "false"), x + 20, y + 80);

        callback.run();
    }

    private static DrawableRoute.DrawableRouteStation findHighlightedStation(List<DrawableRoute.DrawableRouteStation> stations) {
        for (DrawableRoute.DrawableRouteStation station : stations) {
            if (station.passingStatus == 2 && station.stopStatus == RouteStopStatus.NORMAL) return station;
        }
        return null;
    }

    private static void drawDisplay(Graphics2D g, TrainStatus status, int x, int y, int w, int h,
                                    Font cjkFont, Font nonCjkFont) {
        final int sideWidth = Math.max(0, (w - h) / 2);
        final int centerWidth = w - 2 * sideWidth;
        g.setColor(Color.WHITE);
        g.fillRect(x, y, w, h);
        g.setColor(DISPLAY_CENTER_COLOR);
        g.fillRect(x + sideWidth, y, centerWidth, h);

        try {
            final BufferedImage logo = ResourceUtil.loadImage(DISPLAY_LOGO);
            final int logoSize = Math.min(centerWidth, (int) Math.round(h * 0.7));
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.drawImage(logo, x + (w - logoSize) / 2, y + (h - logoSize) / 2, logoSize, logoSize, null);
        } catch (IOException ignored) {
            // 资源暂不可用时仍保留中间底色。
        }

        final boolean arrived = status.trainStatus == 4;
        final boolean running = status.trainStatus == 2 || status.trainStatus == 3;
        if ((!arrived && !running) || status.currentRoute == null || status.drawableRoute == null || sideWidth == 0) return;
        final DrawableRoute.DrawableRouteStation station = findHighlightedStation(
                status.drawableRoute.getStations(status.getThisRoutePlatformsNextIndexGlobal()));
        if (station == null) return;

        final long phase = System.currentTimeMillis() / DISPLAY_LANGUAGE_INTERVAL_MS;
        final String cjk = selectDisplayName(station.stationName, true, phase);
        final String nonCjk = selectDisplayName(station.stationName, false, phase);
        g.setColor(Color.BLACK);
        drawDisplayName(g, cjkFont, cjk, arrived ? "" : "下一站：", x, y, sideWidth, h);
        drawDisplayName(g, nonCjkFont, nonCjk, arrived ? "" : "Next Station: ", x + w - sideWidth, y, sideWidth, h);
    }

    private static String selectDisplayName(String stationName, boolean cjk, long phase) {
        final List<String> names = Arrays.stream(TextUtil.getNonExtraParts(stationName).split("\\|"))
                .map(String::strip)
                .filter(name -> !name.isEmpty() && TextUtil.isCjk(name) == cjk)
                .toList();
        return names.isEmpty() ? "" : names.get(Math.floorMod(phase, names.size()));
    }

    private static void drawDisplayName(Graphics2D g, Font font, String name, String prefix, int x, int y, int w, int h) {
        if (name.isEmpty()) return;
        final String text = prefix + name;
        final int maxWidth = w - 2 * Math.min(h / 12, w / 8);
        final float fontSize = h * 0.36f;
        final FontMetrics metrics = g.getFontMetrics(font.deriveFont(Font.PLAIN, fontSize));
        final int baseline = y + (h + metrics.getAscent() - metrics.getDescent()) / 2;
        G2dTextHelper.drawStrUnifiedWithStretch(g, font, text, x + w / 2, baseline, fontSize, maxWidth, 1);
    }

    private void drawRoute(Graphics2D g, int x, int y, int w, int h, DrawableRoute route, List<DrawableRoute.DrawableRouteStation> stations,
                           Font cjkFont, Font nonCjkFont, boolean isReverse) {
        Color routeColor = route.routeColor;
        Color passedColor = Color.GRAY;
        Color blinkColor = Color.decode("0xffcd00");
        boolean blinkState = System.currentTimeMillis() / 1000 % 2 == 0;

        int distant = stations.size() <= 1 ? w : (int) (w * 0.8 / (stations.size() - 1));
        int centralY = y + h / 2;
        int lineSize = h / 11;
        int stationSize = h / 8;
        int interchangeHeight = h / 6;
        int interchangeWidth = h / 8;


        //draw line
        for (int i = 0; i < stations.size(); i++) {
            if (i == 0) continue;
            DrawableRoute.DrawableRouteStation station = stations.get(i);
            int currentX = (int) (x + (isReverse ? w * 0.9 : w * 0.1) + (isReverse ? -1 : 1) * distant * i);
            if (station.passingStatus == 2 || station.passingStatus == 3) {
                g.setColor(routeColor);
            } else g.setColor(passedColor);
            g.fillRect(currentX - (isReverse ? 0 : distant) - 1, centralY - lineSize / 2, distant + 2, lineSize);

            //draw arrow
            if (station.passingStatus == 2 && station.stopStatus == RouteStopStatus.NORMAL) {
                int arrowPos = currentX + (isReverse ? distant / 2 : -distant / 2);
                int arrowSize = lineSize / 2;

                int arrowLeft = isReverse ? -1 : 1;
                int[] baseArrowXPoints = new int[]{
                        arrowPos - arrowSize * arrowLeft, arrowPos + arrowSize / 2 * arrowLeft, arrowPos, arrowPos + arrowSize / 2 * arrowLeft, arrowPos + arrowSize * arrowLeft,
                        arrowPos + arrowSize / 2 * arrowLeft, arrowPos, arrowPos + arrowSize / 2 * arrowLeft, arrowPos - arrowSize * arrowLeft
                };
                int[] baseArrowYPoints = new int[]{
                        centralY - arrowSize / 4, centralY - arrowSize / 4, centralY - arrowSize / 2, centralY - arrowSize / 2, centralY,
                        centralY + arrowSize / 2, centralY + arrowSize / 2, centralY + arrowSize / 4, centralY + arrowSize / 4
                };


                Polygon arrow = new Polygon(
                        baseArrowXPoints, baseArrowYPoints, 9
                );

                g.setColor(Color.black);
                g.setStroke(new BasicStroke(arrowSize / 4f));
                g.drawPolygon(arrow);
                g.setColor(blinkState ? blinkColor : Color.WHITE);
                g.fillPolygon(arrow);
            }
        }

        //draw station
        for (int i = 0; i < stations.size(); i++) {
            DrawableRoute.DrawableRouteStation station = stations.get(i);
            boolean hasPassed = station.passingStatus < 2;
            boolean isInRoute = !(station.passingStatus == 0 || station.passingStatus == 4);
            int currentX = (int) (x + (isReverse ? w * 0.9 : w * 0.1) + (isReverse ? -1 : 1) * distant * i);
            final int labelMargin = Math.max(2, lineSize / 4);
            final int leftRoom = Math.min(distant / 2, currentX - x);
            final int rightRoom = Math.min(distant / 2, x + w - currentX);
            final int centeredWidth = Math.max(1, 2 * (Math.min(leftRoom, rightRoom) - labelMargin));
            final boolean stops = station.stopStatus == RouteStopStatus.NORMAL;
            final boolean showTransfers = stops && !station.transInfo.isEmpty() && !hasPassed;
            if (showTransfers) {
                if (station.transInfo.size() == 1) {
                    var thisTrans = station.transInfo.get(0);
                    g.setColor(isInRoute ? thisTrans.routeColor : passedColor);
                    g.fillRoundRect(currentX - lineSize / 2, centralY - interchangeHeight, lineSize, interchangeHeight, lineSize, lineSize);
                    g.setColor(isInRoute ? Color.BLACK : passedColor);
                    G2dTextHelper.drawStrMultiLinesWithStretch(g, cjkFont, nonCjkFont, currentX,
                            centralY - interchangeHeight - lineSize / 5, stationSize, centeredWidth, 1, 1,
                            thisTrans.routeName.split("\\|"));
                } else {
                    final int badgeWidth = Math.min(interchangeWidth, Math.max(1, rightRoom / 3));
                    final int transferTextWidth = Math.max(1, rightRoom - badgeWidth - labelMargin);
                    for (int j = 0; j < station.transInfo.size(); j++) {
                        ColorNameTuple thisTrans = station.transInfo.get(j);
                        int currentY = (int) (centralY - lineSize * 2 - lineSize * 1.5 * j);
                        g.setColor(isInRoute ? thisTrans.routeColor : passedColor);
                        g.fillRoundRect(currentX, currentY, badgeWidth, lineSize, lineSize, lineSize);
                        g.setColor(isInRoute ? Color.BLACK : passedColor);
                        G2dTextHelper.drawStrMultiLinesWithStretch(g, cjkFont, nonCjkFont,
                                currentX + badgeWidth, currentY - lineSize, lineSize, transferTextWidth, 0,
                                thisTrans.routeName.split("\\|"));
                    }
                    int stationHeight = (int) (lineSize * 0.5 + lineSize * 1.5 * station.transInfo.size());
                    g.setColor(!isInRoute ? passedColor : routeColor);
                    g.fillRoundRect(currentX - stationSize / 2, centralY - stationSize / 2 - stationHeight, stationSize, stationHeight + stationSize, stationSize, stationSize);
                    g.setColor(station.passingStatus == 2 ? blinkState ? blinkColor : Color.WHITE : Color.WHITE);
                    g.fillRoundRect(currentX - lineSize / 2, centralY - lineSize / 2 - stationHeight, lineSize, stationHeight + lineSize, stationSize, stationSize);
                }
            }
            if (stops && (!showTransfers || station.transInfo.size() == 1)) {
                g.setColor(hasPassed || !isInRoute ? passedColor : routeColor);
                g.fillOval(currentX - stationSize / 2, centralY - stationSize / 2, stationSize, stationSize);
                g.setColor(station.passingStatus == 2 ? blinkState ? blinkColor : Color.WHITE : Color.WHITE);
                g.fillOval(currentX - lineSize / 2, centralY - lineSize / 2, lineSize, lineSize);
            }
            g.setColor(hasPassed || !isInRoute || !stops ? passedColor : Color.BLACK);
            G2dTextHelper.drawStrMultiLinesWithStretch(g, cjkFont, nonCjkFont, currentX,
                    (int) (centralY + lineSize * 4.5), lineSize * 2, centeredWidth, 1, 1,
                    station.stationName.split("\\|"));
        }

        //draw route name


    }

    private void drawRouteName(Graphics2D g, int x, int y, int w, int h, Font cjkFont, Font nonCjkFont, Color routeColor, String routeName, boolean onRight) {
        int routeNameTextHeight = h / 8;
        int routeNameColorHeight = h / 12;
        int routeNameColorWidth = h / 6;
        int routeNameBlank = (int) (h * 0.05);
        int centralY = y + h / 15;

        int routeNameTextWidth = G2dTextHelper.getMultiLinesWidth(g, cjkFont, nonCjkFont, routeNameTextHeight, routeName.split("\\|"));
        int currentX = x + (onRight ? w - routeNameBlank * 2 - routeNameTextWidth - routeNameColorWidth : routeNameBlank);

        g.setColor(routeColor);
        g.fillRoundRect(currentX, centralY - routeNameColorHeight / 2, routeNameColorWidth, routeNameColorHeight, routeNameColorHeight, routeNameColorHeight);
        currentX += routeNameColorWidth;
        currentX += routeNameBlank;
        g.setColor(Color.BLACK);
        G2dTextHelper.drawStrMultiLines(g, cjkFont, nonCjkFont, currentX, centralY - routeNameTextHeight, routeNameTextHeight, 0, routeName.split("\\|"));

    }

    /**
     * 画「请在…落车」角标（线路图屏与到站屏共用同一个位置）。
     * <p>
     * 位置固定在<b>线路名牌的对角</b>：{@code drawRouteName(...)} 用 {@code isLeft} 当 {@code onRight}，
     * 所以这里用 {@code !isLeft}。这样「线路颜色 + 线路名」和「请在…落车」永远各占一角，
     * 到站屏也画在同一个角上。
     * <p>
     * 开门方向未知（该站台还没有任何缓存记录、且门也没开）时不画。
     */
    private void drawDoorSideBadge(Graphics2D g, int x, int y, int w, int h,
                                   Font cjkFont, Font nonCjkFont, TrainStatus status, String side) {
        final boolean[] openSides = resolveOpenSides(status);
        final boolean leftOpen = openSides[0];
        final boolean rightOpen = openSides[1];
        if (!leftOpen && !rightOpen) {
            return;
        }
        final boolean isLeft = side.contains("left");
        // 「这边」= 本 LCD 面板所在的一侧
        final boolean doorOnThisSide = (isLeft && leftOpen) || (!isLeft && rightOpen);
        drawDoorOpen(g, x, y, w, h, cjkFont, nonCjkFont, !isLeft, doorOnThisSide);
    }

    /** 实时值必须来自本站；规范帧预测的左右换算统一由 TrainStatus 处理。 */
    private static boolean[] resolveOpenSides(TrainStatus status) {
        final boolean[] result = new boolean[]{false, false};
        final int count = Math.max(status.doorOpenSides.length, status.predictedDoorOpenSides.length);
        for (int car = 0; car < count; car++) {
            final DoorOpenRecord.DoorOpenSide direction = status.getDoorOpenSide(car);
            if (direction == DoorOpenRecord.DoorOpenSide.UNKNOWN || direction == DoorOpenRecord.DoorOpenSide.NONE) continue;
            applyOpenSide(result, direction);
            break;
        }
        return result;
    }

    /** 把单值方向展开成 {@code [leftOpen, rightOpen]}。 */
    private static void applyOpenSide(boolean[] result, DoorOpenRecord.DoorOpenSide side) {
        result[0] = side == DoorOpenRecord.DoorOpenSide.LEFT || side == DoorOpenRecord.DoorOpenSide.BOTH;
        result[1] = side == DoorOpenRecord.DoorOpenSide.RIGHT || side == DoorOpenRecord.DoorOpenSide.BOTH;
    }

    private void drawDoorOpen(Graphics2D g, int x, int y, int w, int h, Font cjkFont, Font nonCjkFont, boolean onRight, boolean isOpen) {
        String cjkText = isOpen ? "请在这边落车" : "请在另一边落车";
        String nonCjkText = isOpen ? "Please exit this side" : "Please exit from the opposite";
        Color blinkColor = isOpen ? Color.GREEN : Color.decode("0xffcd00");
        int doorOpenHeight = h / 7;
        int textHeight = doorOpenHeight / 10 * 8;
        int textWidth = G2dTextHelper.getMultiLinesWidth(g, cjkFont, nonCjkFont, textHeight, cjkText, nonCjkText);
        int blankWidth = doorOpenHeight / 10;
        boolean blinkState = System.currentTimeMillis() / 1000 % 2 == 0;

        int currentX = x + (onRight ? w - blankWidth * 3 - textWidth : blankWidth);
        if (!blinkState) {
            g.setColor(blinkColor);
            g.fillRoundRect(currentX, y + h / 20, textWidth + blankWidth * 2, doorOpenHeight, doorOpenHeight, doorOpenHeight);
        }
        g.setColor(Color.BLACK);
        G2dTextHelper.drawStrMultiLines(g, cjkFont, nonCjkFont, currentX + blankWidth, y + h / 20 + (doorOpenHeight - textHeight) / 2 - textHeight, textHeight, 1, cjkText, nonCjkText);
    }

    private void drawStationNameCenter(Graphics2D g, int x, int y, int w, int h, String cjkName, String nonCjkName, Font cjkFont, Font nonCjkFont) {
        boolean blinkState = System.currentTimeMillis() / 1000 % 2 == 0;

        int generalSize = (int) (h * 0.25f);
        int generalSizeSmall = (int) (generalSize * 0.8f);
        int deltaSize = generalSize - generalSizeSmall;

        int commonY = y + (h / 5 * 4) / 2 - generalSize / 2;
        int smallY = y + (h / 5 * 4) / 2 - generalSizeSmall / 2;
        int gap = h / 10;

        if (cjkName.isEmpty() && nonCjkName.isEmpty()) {
            cjkName = "未命名";
            nonCjkName = "Undefined";
        }
        if (cjkName.isEmpty() || nonCjkName.isEmpty()) {
            String line = cjkName + nonCjkName;
            g.setColor(Color.BLACK);
            g.fillOval(x + w / 10, commonY, generalSize, generalSize);
            g.setColor(blinkState ? Color.WHITE : Color.decode("0xffcd00"));
            g.fillOval(x + w / 10 + deltaSize / 2, smallY, generalSizeSmall, generalSizeSmall);

            g.setColor(Color.BLACK);
            final Font font = TextUtil.isCjk(line) ? cjkFont : nonCjkFont;
            final int textX = x + w / 10 + gap + generalSize;
            G2dTextHelper.drawStrUnifiedWithStretch(g, font, line, textX, commonY + generalSize, generalSize,
                    Math.max(1, x + w - w / 10 - textX), 0);
            return;
        }
        int cjkWidth = G2dTextHelper.getUnifiedStringWidth(g, cjkFont, cjkName, generalSize);
        int nonCjkWidth = G2dTextHelper.getUnifiedStringWidth(g, nonCjkFont, nonCjkName, generalSizeSmall);
        final int availableTextWidth = Math.max(2, w - w / 10 - generalSize - gap * 2);
        if (cjkWidth + nonCjkWidth > availableTextWidth) {
            cjkWidth = Math.max(1, Math.min(availableTextWidth - 1,
                    (int) ((long) cjkWidth * availableTextWidth / (cjkWidth + nonCjkWidth))));
            nonCjkWidth = availableTextWidth - cjkWidth;
        }

        int currentX = x + w / 2 - (cjkWidth + nonCjkWidth + generalSize + gap * 2) / 2;
        g.setColor(Color.BLACK);
        currentX += G2dTextHelper.drawStrUnifiedWithStretch(g, cjkFont, cjkName, currentX,
                commonY + generalSize, generalSize, Math.max(1, cjkWidth), 0);
        currentX += gap;

        g.setColor(Color.BLACK);
        g.fillOval(currentX, commonY, generalSize, generalSize);
        g.setColor(blinkState ? Color.WHITE : Color.decode("0xffcd00"));
        g.fillOval(currentX + deltaSize / 2, smallY, generalSizeSmall, generalSizeSmall);
        currentX += generalSize;

        g.setColor(Color.BLACK);
        currentX += gap;
        G2dTextHelper.drawStrUnifiedWithStretch(g, nonCjkFont, nonCjkName, currentX,
                smallY + generalSizeSmall, generalSizeSmall, Math.max(1, nonCjkWidth), 0);

    }

    private void drawMindTheGap(Graphics2D g, int x, int y, int w, int h, Font cjkFont, Font nonCjkFont) {
        BufferedImage imgMindTheGapLeft, imgMindTheGapRight;
        try {
            imgMindTheGapLeft = ResourceUtil.loadImage(new ResourceLocation("fangsu:lcd/mtr_mind_the_gap_1.png"));
            imgMindTheGapRight = ResourceUtil.loadImage(new ResourceLocation("fangsu:lcd/mtr_mind_the_gap_2.png"));
        } catch (IOException e) {
            imgMindTheGapLeft = null;
            imgMindTheGapRight = null;
        }

        // 底部区域起始比例（0.0 ~ 1.0）
        final float bottomAreaStartRatio = 0.75f;
        // 文字在底部区域内的纵向偏移比例（相对于该区域高度）
        final float textTopOffsetRatio = 0.15f;

        int bottomY = y + (int) (h * bottomAreaStartRatio);
        int bottomHeight = y + h - bottomY;

        // 绘制底部背景色
        g.setColor(Color.decode("0xffcd00"));
        g.fillRect(x, bottomY, w, bottomHeight);

        int generalSize = (int) (h * 0.15f);
        int cjkWidth = G2dTextHelper.getUnifiedStringWidth(g, cjkFont, "请小心月台空隙", generalSize);
        int nonCjkWidth = G2dTextHelper.getUnifiedStringWidth(g, nonCjkFont, "Please mind the gap", generalSize);
        int gapWidth = (int) (h * 0.05f);
        int totalWidth = generalSize + cjkWidth + nonCjkWidth + gapWidth * 3;

        int currentX = x + (w - totalWidth) / 2;
        int currentY = bottomY + (int) (bottomHeight * textTopOffsetRatio); // 等效于 y + h * 0.825f

        g.setColor(Color.BLACK);
        if (imgMindTheGapLeft != null)
            g.drawImage(imgMindTheGapLeft, currentX, currentY, generalSize, generalSize, null);
        currentX += generalSize;
        currentX += gapWidth;
        currentX += G2dTextHelper.drawStrUnified(g, cjkFont, "请小心月台空隙", currentX, currentY + generalSize, generalSize, 0);
        currentX += gapWidth;
        currentX += G2dTextHelper.drawStrUnified(g, nonCjkFont, "Please mind the gap", currentX, currentY + generalSize, generalSize, 0);
        currentX += gapWidth;
        if (imgMindTheGapRight != null)
            g.drawImage(imgMindTheGapRight, currentX, currentY, generalSize, generalSize, null);
    }
}
