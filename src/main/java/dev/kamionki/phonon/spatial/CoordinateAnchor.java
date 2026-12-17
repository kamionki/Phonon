package dev.kamionki.phonon.spatial;

import dev.kamionki.phonon.config.SoundRule;
import dev.kamionki.phonon.engine.GlobMatcher;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Spatial zone (center block + radius + dimension) that applies sound overrides
 * automatically while the player stands inside it.
 */
public final class CoordinateAnchor {
    public String id = UUID.randomUUID().toString().substring(0, 8);
    public String name = "Base Anchor";
    public String dimension = "minecraft:overworld";
    public int x = 0;
    public int y = 64;
    public int z = 0;
    public int radius = 32;
    public boolean fullVerticalColumn = false;
    public boolean enabled = true;
    public boolean previewWireframe = false;
    public Map<String, SoundRule> sounds = new LinkedHashMap<>();
    public Map<String, SoundRule> wildcards = new LinkedHashMap<>();

    public CoordinateAnchor() {
    }

    public CoordinateAnchor(String name, String dimension, int x, int y, int z, int radius, boolean fullVerticalColumn) {
        this.id = UUID.randomUUID().toString().substring(0, 8);
        this.name = (name == null || name.isBlank()) ? "Base Anchor" : name.trim();
        this.dimension = normalizeDimension(dimension);
        this.x = x;
        this.y = y;
        this.z = z;
        this.radius = Math.max(1, Math.min(512, radius));
        this.fullVerticalColumn = fullVerticalColumn;
    }

    public boolean contains(String playerDimension, double px, double py, double pz) {
        if (!enabled || playerDimension == null) {
            return false;
        }
        if (!normalizeDimension(dimension).equals(normalizeDimension(playerDimension))) {
            return false;
        }
        double dx = px - (x + 0.5);
        double dz = pz - (z + 0.5);
        double rSq = (double) radius * (double) radius;
        if (fullVerticalColumn) {
            return (dx * dx + dz * dz) <= rSq;
        }
        double dy = py - (y + 0.5);
        return (dx * dx + dy * dy + dz * dz) <= rSq;
    }

    public double distanceSqTo(double px, double py, double pz) {
        double dx = px - (x + 0.5);
        double dz = pz - (z + 0.5);
        if (fullVerticalColumn) {
            return dx * dx + dz * dz;
        }
        double dy = py - (y + 0.5);
        return dx * dx + dy * dy + dz * dz;
    }

    public void sanitize() {
        if (id == null || id.isBlank()) {
            id = UUID.randomUUID().toString().substring(0, 8);
        }
        if (name == null || name.isBlank()) {
            name = "Base Anchor";
        }
        dimension = normalizeDimension(dimension);
        radius = Math.max(1, Math.min(512, radius));
        sounds = sanitizeRuleMap(sounds, false);
        wildcards = sanitizeRuleMap(wildcards, true);
    }

    public CoordinateAnchor deepCopy() {
        CoordinateAnchor copy = new CoordinateAnchor(name, dimension, x, y, z, radius, fullVerticalColumn);
        copy.id = this.id;
        copy.enabled = this.enabled;
        copy.previewWireframe = this.previewWireframe;
        copy.sounds.putAll(this.sounds);
        copy.wildcards.putAll(this.wildcards);
        return copy;
    }

    public static String normalizeDimension(String dim) {
        if (dim == null || dim.isBlank()) {
            return "minecraft:overworld";
        }
        String clean = dim.trim().toLowerCase(Locale.ROOT);
        return clean.indexOf(':') < 0 ? "minecraft:" + clean : clean;
    }

    private static Map<String, SoundRule> sanitizeRuleMap(Map<String, SoundRule> input, boolean isWildcard) {
        Map<String, SoundRule> out = new LinkedHashMap<>();
        if (input == null) {
            return out;
        }
        for (Map.Entry<String, SoundRule> e : input.entrySet()) {
            if (e.getKey() == null || e.getKey().isBlank() || e.getValue() == null) {
                continue;
            }
            String key = isWildcard
                    ? GlobMatcher.normalizePattern(e.getKey())
                    : GlobMatcher.normalizeSoundId(e.getKey());
            if (!key.isEmpty()) {
                out.put(key, e.getValue());
            }
        }
        return out;
    }
}
