package dev.kamionki.phonon.config;

import dev.kamionki.phonon.cue.VisualCueRule;
import dev.kamionki.phonon.engine.GlobMatcher;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Root persisted configuration model stored at config/phonon.json.
 */
public final class PhononConfig {
    public int schemaVersion = 1;
    public UiSettings uiSettings = new UiSettings();
    public Set<String> guiBlacklist = new LinkedHashSet<>();
    public List<String> raidPassthrough = new ArrayList<>();
    public List<VisualCueRule> visualCues = new ArrayList<>();
    public ProfileData global = new ProfileData();
    public Map<String, ProfileData> servers = new LinkedHashMap<>();

    public static PhononConfig createDefault() {
        PhononConfig cfg = new PhononConfig();
        cfg.guiBlacklist.add("minecraft:ui.button.click");
        cfg.guiBlacklist.add("minecraft:ui.toast.in");
        cfg.guiBlacklist.add("minecraft:ui.toast.out");

        // Default Raid Passthrough Whitelist for Unfocused / AFK Window Mode
        cfg.raidPassthrough.add("minecraft:entity.tnt.primed");
        cfg.raidPassthrough.add("minecraft:entity.generic.explode");
        cfg.raidPassthrough.add("minecraft:entity.dragon_fireball.explode");
        cfg.raidPassthrough.add("minecraft:entity.ender_pearl.throw");
        cfg.raidPassthrough.add("minecraft:entity.player.teleport");
        cfg.raidPassthrough.add("minecraft:entity.player.attack.*");
        cfg.raidPassthrough.add("minecraft:entity.player.hurt*");
        cfg.raidPassthrough.add("minecraft:block.stone.break");
        cfg.raidPassthrough.add("minecraft:block.anvil.*");
        cfg.raidPassthrough.add("minecraft:entity.experience_orb.pickup");

        // Default Fair-Play Audio-to-Visual Cues
        cfg.visualCues.add(new VisualCueRule(
                "minecraft:entity.tnt.primed", "TNT Prime", "#FF5555", true, true
        ));
        cfg.visualCues.add(new VisualCueRule(
                "minecraft:entity.generic.explode", "Explosion", "#FF8833", true, false
        ));
        cfg.visualCues.add(new VisualCueRule(
                "minecraft:entity.ender_pearl.throw", "Ender Pearl", "#B266FF", true, false
        ));
        return cfg;
    }

    public ProfileData getOrCreateServerProfile(String serverKey) {
        String key = normalizeServerKey(serverKey);
        return servers.computeIfAbsent(key, k -> new ProfileData());
    }

    public void sanitize() {
        schemaVersion = 1;
        if (uiSettings == null) {
            uiSettings = new UiSettings();
        }
        uiSettings.sanitize();

        Set<String> cleanBlacklist = new LinkedHashSet<>();
        if (guiBlacklist != null) {
            for (String s : guiBlacklist) {
                if (s != null && !s.isBlank()) {
                    cleanBlacklist.add(GlobMatcher.normalizeSoundId(s));
                }
            }
        }
        this.guiBlacklist = cleanBlacklist;

        List<String> cleanPassthrough = new ArrayList<>();
        if (raidPassthrough != null) {
            for (String p : raidPassthrough) {
                if (p != null && !p.isBlank()) {
                    cleanPassthrough.add(GlobMatcher.normalizePattern(p));
                }
            }
        }
        this.raidPassthrough = cleanPassthrough;

        List<VisualCueRule> cleanCues = new ArrayList<>();
        if (visualCues != null) {
            for (VisualCueRule cue : visualCues) {
                if (cue != null) {
                    cue.sanitize();
                    cleanCues.add(cue);
                }
            }
        }
        this.visualCues = cleanCues;

        if (global == null) {
            global = new ProfileData();
        }
        global.sanitize();

        Map<String, ProfileData> cleanServers = new LinkedHashMap<>();
        if (servers != null) {
            for (Map.Entry<String, ProfileData> entry : servers.entrySet()) {
                if (entry.getKey() == null || entry.getKey().isBlank() || entry.getValue() == null) {
                    continue;
                }
                entry.getValue().sanitize();
                cleanServers.put(normalizeServerKey(entry.getKey()), entry.getValue());
            }
        }
        this.servers = cleanServers;
    }

    public static String normalizeServerKey(String raw) {
        if (raw == null || raw.isBlank()) {
            return "default";
        }
        String key = raw.trim().toLowerCase(Locale.ROOT);
        if (key.endsWith(":25565")) {
            key = key.substring(0, key.length() - ":25565".length());
        }
        return key;
    }
}
