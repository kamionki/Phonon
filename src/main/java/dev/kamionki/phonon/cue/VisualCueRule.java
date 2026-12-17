package dev.kamionki.phonon.cue;

import dev.kamionki.phonon.engine.GlobMatcher;

import java.util.Locale;

/**
 * Configures an Audio-to-Visual Cue rule (HUD directional indicator and/or chat ping).
 */
public final class VisualCueRule {
    public String pattern = "minecraft:entity.tnt.primed";
    public String label = "TNT Prime";
    public String color = "#FF5555";
    public boolean hudIndicator = true;
    public boolean chatPing = true;
    public boolean enabled = true;

    public VisualCueRule() {
    }

    public VisualCueRule(String pattern, String label, String color, boolean hudIndicator, boolean chatPing) {
        this.pattern = GlobMatcher.normalizePattern(pattern);
        this.label = (label == null || label.isBlank()) ? this.pattern : label.trim();
        this.color = sanitizeColor(color);
        this.hudIndicator = hudIndicator;
        this.chatPing = chatPing;
        this.enabled = true;
    }

    public void sanitize() {
        pattern = GlobMatcher.normalizePattern(pattern);
        if (label == null || label.isBlank()) {
            label = pattern;
        }
        color = sanitizeColor(color);
    }

    public int rgbColor() {
        String hex = sanitizeColor(color).substring(1);
        try {
            return Integer.parseInt(hex, 16) & 0xFFFFFF;
        } catch (NumberFormatException e) {
            return 0xFF5555;
        }
    }

    public int argbColor(float alpha) {
        int a = Math.max(0, Math.min(255, Math.round(alpha * 255.0f)));
        return (a << 24) | rgbColor();
    }

    private static String sanitizeColor(String raw) {
        if (raw == null) {
            return "#FF5555";
        }
        String trimmed = raw.trim().toUpperCase(Locale.ROOT);
        if (trimmed.startsWith("#")) {
            trimmed = trimmed.substring(1);
        }
        if (trimmed.length() == 6) {
            try {
                Integer.parseInt(trimmed, 16);
                return "#" + trimmed;
            } catch (NumberFormatException ignored) {
            }
        }
        return "#FF5555";
    }
}
