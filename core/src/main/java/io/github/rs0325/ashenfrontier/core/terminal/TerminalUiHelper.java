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

    static void drawBorder(GuiGraphics graphics, int x, int y, int w, int h, int color) {
        graphics.hLine(x, x + w - 1, y, color);
        graphics.hLine(x, x + w - 1, y + h - 1, color);
        graphics.vLine(x, y, y + h - 1, color);
        graphics.vLine(x + w - 1, y, y + h - 1, color);
    }
}
