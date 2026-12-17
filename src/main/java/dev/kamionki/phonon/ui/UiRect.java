package dev.kamionki.phonon.ui;

import dev.kamionki.phonon.config.SoundRule;
import dev.kamionki.phonon.engine.OpenAlBoostSupport;
import dev.kamionki.phonon.ui.theme.PhononTheme;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.util.Mth;

/**
 * Shared UI primitive rendering helpers for Phonon's custom studio mixer screen.
 */
public record UiRect(int x, int y, int w, int h) {

    public boolean contains(double mx, double my) {
        return mx >= x && mx < (x + w) && my >= y && my < (y + h);
    }

    public static UiRect drawButton(
            GuiGraphics g,
            Font font,
            PhononTheme theme,
            int x,
            int y,
            int w,
            int h,
            String label,
            int mouseX,
            int mouseY,
            boolean activeHighlight,
            int customBorderColor
    ) {
        UiRect rect = new UiRect(x, y, w, h);
        boolean hovered = rect.contains(mouseX, mouseY);
        int bg = activeHighlight
                ? theme.accent()
                : (hovered ? theme.buttonHoverBg() : theme.buttonBg());
        int border = customBorderColor != 0
                ? customBorderColor
                : (activeHighlight || hovered ? theme.accent() : theme.border());
        int textCol = activeHighlight ? 0xFFFFFFFF : theme.textPrimary();

        g.fill(x, y, x + w, y + h, bg);
        g.renderOutline(x, y, w, h, border);

        String displayLabel = fitText(font, label, Math.max(4, w - 4));
        int tw = font.width(displayLabel);
        int tx = x + Math.max(2, (w - tw) / 2);
        int ty = y + (h - 8) / 2;
        g.drawString(font, displayLabel, tx, ty, textCol, false);
        return rect;
    }

    /**
     * Draws a compact button with a crisp pixel-aligned Upload / Import vector glyph.
     */
    public static UiRect drawUploadIconButton(
            GuiGraphics g,
            PhononTheme theme,
            int x,
            int y,
            int w,
            int h,
            int mouseX,
            int mouseY
    ) {
        UiRect rect = new UiRect(x, y, w, h);
        boolean hovered = rect.contains(mouseX, mouseY);
        int bg = hovered ? theme.buttonHoverBg() : theme.buttonBg();
        int border = hovered ? theme.accent() : theme.border();
        int iconCol = hovered ? theme.accent() : theme.textPrimary();

        g.fill(x, y, x + w, y + h, bg);
        g.renderOutline(x, y, w, h, border);

        int cx = x + w / 2;
        int topY = y + 2;

        // Upward arrow head + stem
        g.fill(cx - 1, topY, cx + 1, topY + 1, iconCol);
        g.fill(cx - 2, topY + 1, cx + 2, topY + 2, iconCol);
        g.fill(cx - 3, topY + 2, cx + 3, topY + 3, iconCol);
        g.fill(cx - 1, topY + 3, cx + 1, topY + 7, iconCol);

        // Bottom tray U-bracket
        int trayY = y + h - 3;
        g.fill(cx - 4, trayY - 2, cx - 3, trayY + 1, iconCol);
        g.fill(cx + 3, trayY - 2, cx + 4, trayY + 1, iconCol);
        g.fill(cx - 4, trayY, cx + 4, trayY + 1, iconCol);

        return rect;
    }

    public static UiRect drawVolumeSlider(
            GuiGraphics g,
            Font font,
            PhononTheme theme,
            int x,
            int y,
            int w,
            int h,
            float volume,
            int mouseX,
            int mouseY,
            boolean dragging
    ) {
        UiRect rect = new UiRect(x, y, w, h);
        boolean hovered = rect.contains(mouseX, mouseY) || dragging;

        g.fill(x, y, x + w, y + h, theme.sliderTrack());

        float norm = Mth.clamp(volume / SoundRule.MAX_VOLUME, 0.0f, 1.0f);
        int fillW = Math.round(norm * (w - 2));
        int halfW = (w - 2) / 2; // 100% center mark

        if (volume <= 0.001f) {
            g.fill(x + 1, y + h - 2, x + w - 1, y + h - 1, theme.dangerRed());
        } else if (volume <= 1.001f) {
            g.fill(x + 1, y + 1, x + 1 + fillW, y + h - 1, theme.accent());
        } else {
            g.fill(x + 1, y + 1, x + 1 + halfW, y + h - 1, theme.accent());
            g.fill(x + 1 + halfW, y + 1, x + 1 + fillW, y + h - 1, theme.boostAmber());
        }

        // 100% unity-gain center notch
        int notchX = x + 1 + halfW;
        g.fill(notchX, y + 1, notchX + 1, y + h - 1, theme.border());

        // Thumb marker
        int thumbX = Mth.clamp(x + 1 + fillW - 1, x + 1, x + w - 3);
        g.fill(thumbX, y, thumbX + 2, y + h, 0xFFFFFFFF);

        g.renderOutline(x, y, w, h, hovered ? theme.accentHover() : theme.border());

        int pct = Math.round(volume * 100.0f);
        String text = pct == 0 ? "MUTED" : (pct + "%");
        if (pct > 100 && !OpenAlBoostSupport.isBoostSupported()) {
            text = pct + "% (100% cap)";
        }
        int tw = font.width(text);
        int tx = x + (w - tw) / 2;
        int ty = y + (h - 8) / 2;
        int textColor = pct == 0 ? theme.dangerRed() : 0xFFFFFFFF;
        g.drawString(font, text, tx, ty, textColor, true);

        return rect;
    }

    public static float mouseToVolume(double mouseX, int sliderX, int sliderW) {
        double ratio = (mouseX - (sliderX + 1)) / Math.max(1.0, (sliderW - 2));
        float raw = (float) Mth.clamp(ratio, 0.0, 1.0) * SoundRule.MAX_VOLUME;
        if (Math.abs(raw - 1.0f) < 0.03f) {
            return 1.0f;
        }
        return Math.round(raw * 100.0f) / 100.0f;
    }

    private static String fitText(Font font, String text, int maxWidth) {
        if (text == null || text.isEmpty() || font.width(text) <= maxWidth) {
            return text == null ? "" : text;
        }
        int ellipsisW = font.width("…");
        if (maxWidth <= ellipsisW) {
            return font.plainSubstrByWidth(text, maxWidth);
        }
        return font.plainSubstrByWidth(text, maxWidth - ellipsisW) + "…";
    }
}
