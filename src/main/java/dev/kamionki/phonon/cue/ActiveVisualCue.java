package dev.kamionki.phonon.cue;

/**
 * Live fading visual cue displayed on the HUD around the crosshair.
 */
public record ActiveVisualCue(
        String label,
        int rgbColor,
        double worldX,
        double worldY,
        double worldZ,
        double distanceBlocks,
        long createdAtMs,
        long durationMs
) {
    public boolean isExpired(long nowMs) {
        return (nowMs - createdAtMs) >= durationMs;
    }

    public float alpha(long nowMs) {
        long age = Math.max(0L, nowMs - createdAtMs);
        if (age >= durationMs) {
            return 0.0f;
        }
        float progress = (float) age / (float) durationMs;
        // Stay crisp for first 50%, then smooth ease-out fade
        if (progress < 0.5f) {
            return 1.0f;
        }
        float fade = 1.0f - ((progress - 0.5f) / 0.5f);
        return Math.max(0.0f, Math.min(1.0f, fade));
    }
}
