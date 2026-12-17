package dev.kamionki.phonon.config;

import dev.kamionki.phonon.engine.GlobMatcher;
import dev.kamionki.phonon.spatial.CoordinateAnchor;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Sound rules, wildcard patterns, and spatial Coordinate Anchors for a profile
 * (either the Global profile or a Server-specific profile).
 */
public final class ProfileData {
    public Map<String, SoundRule> sounds = new LinkedHashMap<>();
    public Map<String, SoundRule> wildcards = new LinkedHashMap<>();
    public List<CoordinateAnchor> anchors = new ArrayList<>();

    public void sanitize() {
        Map<String, SoundRule> cleanSounds = new LinkedHashMap<>();
        if (sounds != null) {
            for (Map.Entry<String, SoundRule> entry : sounds.entrySet()) {
                if (entry.getKey() == null || entry.getValue() == null) continue;
                String id = GlobMatcher.normalizeSoundId(entry.getKey());
                if (!id.isEmpty()) {
                    cleanSounds.put(id, entry.getValue());
                }
            }
        }
        this.sounds = cleanSounds;

        Map<String, SoundRule> cleanWildcards = new LinkedHashMap<>();
        if (wildcards != null) {
            for (Map.Entry<String, SoundRule> entry : wildcards.entrySet()) {
                if (entry.getKey() == null || entry.getValue() == null) continue;
                String pat = GlobMatcher.normalizePattern(entry.getKey());
                if (!pat.isEmpty()) {
                    cleanWildcards.put(pat, entry.getValue());
                }
            }
        }
        this.wildcards = cleanWildcards;

        List<CoordinateAnchor> cleanAnchors = new ArrayList<>();
        if (anchors != null) {
            for (CoordinateAnchor anchor : anchors) {
                if (anchor != null) {
                    anchor.sanitize();
                    cleanAnchors.add(anchor);
                }
            }
        }
        this.anchors = cleanAnchors;
    }
}
