package io.github.rs0325.ashenfrontier.core.terminal;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

/** 個人端末の各タブビューで共有する軽量な描画ヘルパー。 */
final class TerminalUiHelper {
    private TerminalUiHelper() {}

    static int drawWrapped(GuiGraphics graphics, Font font, Component text,
                           int x, int y, int maxWidth, int color) {
        int cy = y;
        for (FormattedCharSequence line : font.split(text, Math.max(24, maxWidth))) {
            graphics.drawString(font, line, x, cy, color, false);
            cy += 10;
        }
        return cy;
    }

    static String ellipsize(Font font, String text, int maxWidth) {
        if (font.width(text) <= maxWidth) return text;
        int ellipsisW = font.width("…");
        String trimmed = font.plainSubstrByWidth(text, Math.max(0, maxWidth - ellipsisW));
        return trimmed.isEmpty() ? "…" : trimmed + "…";
    }

    static final int COLOR_SCROLLBAR_TRACK = 0xFF18202C;
    static final int COLOR_SCROLLBAR_THUMB = 0xFF4A607D;

    static void drawBorder(GuiGraphics graphics, int x, int y, int w, int h, int color) {
        graphics.hLine(x, x + w - 1, y, color);
        graphics.hLine(x, x + w - 1, y + h - 1, color);
        graphics.vLine(x, y, y + h - 1, color);
        graphics.vLine(x + w - 1, y, y + h - 1, color);
    }

    static void drawScrollbar(GuiGraphics graphics, int x, int y, int visibleH, int contentH, double scroll) {
        drawScrollbar(graphics, x, y, 3, visibleH, contentH, scroll, COLOR_SCROLLBAR_TRACK, COLOR_SCROLLBAR_THUMB);
    }

    static void drawScrollbar(GuiGraphics graphics, int x, int y, int barWidth, int visibleH,
                              int contentH, double scroll, int trackColor, int thumbColor) {
        if (contentH <= visibleH || visibleH <= 0) return;
        graphics.fill(x, y, x + barWidth, y + visibleH, trackColor);
        int thumbH = Math.max(14, (int) Math.round((double) visibleH * visibleH / contentH));
        int maxScroll = Math.max(1, contentH - visibleH);
        int maxOffset = Math.max(0, visibleH - thumbH);
        int thumbY = y + (int) Math.round(Math.clamp(scroll / maxScroll, 0.0, 1.0) * maxOffset);
        graphics.fill(x, thumbY, x + barWidth, thumbY + thumbH, thumbColor);
    }
}
