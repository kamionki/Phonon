package dev.kamionki.phonon.ui;

import dev.kamionki.phonon.PhononClient;
import dev.kamionki.phonon.cue.ActiveVisualCue;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;

import java.util.List;

/**
 * Renders non-intrusive fair-play directional audio cues around the crosshair
 * and a compact top-screen badge when Panic Silence is active.
 */
public final class VisualCueHudOverlay {
    private static final Identifier HUD_ID = Identifier.fromNamespaceAndPath("phonon", "visual_cues");
    private static final float RING_RADIUS = 40.0f;

    private VisualCueHudOverlay() {
    }

    public static void register() {
        HudElementRegistry.addLast(HUD_ID, VisualCueHudOverlay::render);
    }

    private static void render(GuiGraphics graphics, DeltaTracker deltaTracker) {
        Minecraft client = Minecraft.getInstance();
        if (client.options.hideGui || client.player == null) {
            return;
        }

        Font font = client.font;
        int sw = graphics.guiWidth();
        int sh = graphics.guiHeight();

        // 1. Subtle top pill when temporary Panic Silence is active
        if (PhononClient.isPanicSilence()) {
            String panicText = "PHONON: PANIC SILENCE ON";
            int tw = font.width(panicText);
            int bx = (sw - tw) / 2 - 6;
            int by = 6;
            graphics.fill(bx, by, bx + tw + 12, by + 14, 0xCC181D2A);
            graphics.renderOutline(bx, by, tw + 12, 14, 0xFFFF5C6C);
            graphics.drawString(font, panicText, bx + 6, by + 3, 0xFFFF5C6C, true);
        }

        // 2. Fair-play Audio-to-Visual Directional Cues around crosshair
        long nowMs = System.currentTimeMillis();
        List<ActiveVisualCue> cues = PhononClient.visualCueManager().getActiveHudCues(nowMs);
        if (cues.isEmpty()) {
            return;
        }

        Camera camera = client.gameRenderer.getMainCamera();
        double camX = camera.position().x;
        double camZ = camera.position().z;
        float camYawDeg = camera.yRot();

        int cx = sw / 2;
        int cy = sh / 2;

        for (ActiveVisualCue cue : cues) {
            float alpha = cue.alpha(nowMs);
            if (alpha <= 0.02f) {
                continue;
            }

            double dx = cue.worldX() - camX;
            double dz = cue.worldZ() - camZ;

            // World yaw toward sound in Minecraft coordinates (-Z forward at yaw 180, +Z at yaw 0, -X at yaw 90)
            float targetYawDeg = (float) (Math.toDegrees(Math.atan2(-dx, dz)));
            float relDeg = Mth.wrapDegrees(targetYawDeg - camYawDeg);
            double rad = Math.toRadians(relDeg);

            // Screen offset: relDeg = 0 -> straight ahead (top of ring: y - R); +90 -> right (x + R)
            int ix = cx + Math.round((float) Math.sin(rad) * RING_RADIUS);
            int iy = cy - Math.round((float) Math.cos(rad) * RING_RADIUS);

            int alphaInt = Math.max(12, Math.min(255, Math.round(alpha * 235.0f)));
            int fgColor = (alphaInt << 24) | (cue.rgbColor() & 0xFFFFFF);
            int bgColor = (Math.round(alpha * 185.0f) << 24) | 0x10141D;

            // Directional chevron marker + outer lead dot pointing outward
            int tipX = cx + Math.round((float) Math.sin(rad) * (RING_RADIUS + 6.0f));
            int tipY = cy - Math.round((float) Math.cos(rad) * (RING_RADIUS + 6.0f));
            graphics.fill(tipX - 2, tipY - 2, tipX + 2, tipY + 2, fgColor);
            graphics.fill(ix - 3, iy - 3, ix + 3, iy + 3, fgColor);

            String tag = String.format("%s %.0fm", cue.label(), cue.distanceBlocks());
            int tw = font.width(tag);
            int tx = (relDeg >= 0) ? (tipX + 6) : (tipX - tw - 10);
            int ty = tipY - 5;
            tx = Mth.clamp(tx, 4, sw - tw - 10);
            ty = Mth.clamp(ty, 4, sh - 16);

            graphics.fill(tx, ty, tx + tw + 6, ty + 11, bgColor);
            graphics.renderOutline(tx, ty, tw + 6, 11, fgColor);
            graphics.drawString(font, tag, tx + 3, ty + 2, fgColor, false);
        }
    }
}
