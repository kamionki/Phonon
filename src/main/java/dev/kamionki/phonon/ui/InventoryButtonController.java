package dev.kamionki.phonon.ui;

import dev.kamionki.phonon.PhononClient;
import dev.kamionki.phonon.config.UiSettings;
import dev.kamionki.phonon.ui.theme.PhononTheme;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;

import java.util.List;

/**
 * Renders and handles the right-click draggable Phonon Sound Mixer button on inventory screens.
 */
public final class InventoryButtonController {
    public static final int BUTTON_SIZE = 18;

    private static boolean draggingRightClick = false;
    private static int dragGrabOffsetX = 0;
    private static int dragGrabOffsetY = 0;

    private InventoryButtonController() {
    }

    public static void render(
            AbstractContainerScreen<?> screen,
            GuiGraphics graphics,
            int mouseX,
            int mouseY,
            int leftPos,
            int topPos,
            int imageWidth
    ) {
        UiSettings ui = PhononClient.config().uiSettings;
        if (!ui.inventoryButton.enabled) {
            return;
        }

        int bx = computeButtonX(screen, leftPos, imageWidth, ui.inventoryButton);
        int by = computeButtonY(screen, topPos, ui.inventoryButton);
        boolean hovered = isInside(mouseX, mouseY, bx, by);

        PhononTheme theme = PhononTheme.of(ui.darkMode);
        int bg = draggingRightClick ? theme.accent() : (hovered ? theme.buttonHoverBg() : theme.headerBg());
        int border = (hovered || draggingRightClick) ? theme.accent() : theme.border();

        graphics.fill(bx, by, bx + BUTTON_SIZE, by + BUTTON_SIZE, bg);
        graphics.renderOutline(bx, by, BUTTON_SIZE, BUTTON_SIZE, border);

        // Draw crisp vector speaker glyph inside the 18x18 button
        int iconColor = PhononClient.isPanicSilence()
                ? theme.dangerRed()
                : (draggingRightClick ? 0xFFFFFFFF : theme.textPrimary());
        drawSpeakerGlyph(graphics, bx + 4, by + 4, iconColor, !PhononClient.isPanicSilence());

        if (hovered && !draggingRightClick) {
            String line1 = "Phonon Sound Mixer" + (PhononClient.isPanicSilence() ? " [PANIC SILENCE]" : "");
            String line2 = "Left-click: Open | Hold Right-click: Drag";
            int w = Math.max(Minecraft.getInstance().font.width(line1), Minecraft.getInstance().font.width(line2)) + 10;
            int tx = Mth.clamp(bx + BUTTON_SIZE + 4, 4, screen.width - w - 4);
            int ty = Mth.clamp(by - 2, 4, screen.height - 26);
            graphics.fill(tx, ty, tx + w, ty + 23, theme.panelBg());
            graphics.renderOutline(tx, ty, w, 23, theme.accent());
            graphics.drawString(Minecraft.getInstance().font, Component.literal(line1), tx + 5, ty + 3, theme.textPrimary(), false);
            graphics.drawString(Minecraft.getInstance().font, Component.literal(line2), tx + 5, ty + 13, theme.textSecondary(), false);
        }
    }

    public static boolean onMouseClicked(
            AbstractContainerScreen<?> screen,
            double mouseX,
            double mouseY,
            int button,
            int leftPos,
            int topPos,
            int imageWidth
    ) {
        UiSettings ui = PhononClient.config().uiSettings;
        if (!ui.inventoryButton.enabled) {
            return false;
        }
        int bx = computeButtonX(screen, leftPos, imageWidth, ui.inventoryButton);
        int by = computeButtonY(screen, topPos, ui.inventoryButton);
        if (!isInside(mouseX, mouseY, bx, by)) {
            return false;
        }

        if (button == 0) {
            Minecraft.getInstance().setScreen(new PhononScreen(screen));
            return true;
        }
        if (button == 1) {
            draggingRightClick = true;
            dragGrabOffsetX = (int) Math.round(mouseX) - bx;
            dragGrabOffsetY = (int) Math.round(mouseY) - by;
            return true;
        }
        return false;
    }

    public static boolean onMouseDragged(
            AbstractContainerScreen<?> screen,
            double mouseX,
            double mouseY,
            int button,
            int leftPos,
            int topPos,
            int imageWidth
    ) {
        if (!draggingRightClick || button != 1) {
            return false;
        }
        UiSettings.InventoryButtonSettings btn = PhononClient.config().uiSettings.inventoryButton;
        int newBx = Mth.clamp((int) Math.round(mouseX) - dragGrabOffsetX, 4, Math.max(4, screen.width - BUTTON_SIZE - 4));
        int newBy = Mth.clamp((int) Math.round(mouseY) - dragGrabOffsetY, 4, Math.max(4, screen.height - BUTTON_SIZE - 4));

        btn.relX = newBx - (leftPos + imageWidth);
        btn.relY = newBy - topPos;
        PhononClient.configManager().markDirty();
        return true;
    }

    public static boolean onMouseReleased(int button) {
        if (draggingRightClick && button == 1) {
            draggingRightClick = false;
            PhononClient.configManager().markDirty();
            return true;
        }
        return false;
    }

    public static void resetDrag() {
        draggingRightClick = false;
    }

    public static void drawSpeakerGlyph(GuiGraphics g, int x, int y, int color, boolean showWaves) {
        // Speaker body & cone (10x10 pixel art vector)
        g.fill(x, y + 3, x + 2, y + 7, color);
        g.fill(x + 2, y + 2, x + 4, y + 8, color);
        g.fill(x + 4, y + 1, x + 5, y + 9, color);
        if (showWaves) {
            g.fill(x + 7, y + 3, x + 8, y + 7, color);
            g.fill(x + 9, y + 1, x + 10, y + 3, color);
            g.fill(x + 9, y + 3, x + 10, y + 7, color);
            g.fill(x + 9, y + 7, x + 10, y + 9, color);
        } else {
            // Muted 'X' slash
            g.fill(x + 7, y + 3, x + 8, y + 4, color);
            g.fill(x + 9, y + 3, x + 10, y + 4, color);
            g.fill(x + 8, y + 4, x + 9, y + 6, color);
            g.fill(x + 7, y + 6, x + 8, y + 7, color);
            g.fill(x + 9, y + 6, x + 10, y + 7, color);
        }
    }

    private static int computeButtonX(AbstractContainerScreen<?> screen, int leftPos, int imageWidth, UiSettings.InventoryButtonSettings btn) {
        int raw = leftPos + imageWidth + btn.relX;
        return Mth.clamp(raw, 4, Math.max(4, screen.width - BUTTON_SIZE - 4));
    }

    private static int computeButtonY(AbstractContainerScreen<?> screen, int topPos, UiSettings.InventoryButtonSettings btn) {
        int raw = topPos + btn.relY;
        return Mth.clamp(raw, 4, Math.max(4, screen.height - BUTTON_SIZE - 4));
    }

    private static boolean isInside(double mx, double my, int bx, int by) {
        return mx >= bx && mx < (bx + BUTTON_SIZE) && my >= by && my < (by + BUTTON_SIZE);
    }
}
