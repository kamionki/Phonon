package dev.kamionki.phonon.engine;

import dev.kamionki.phonon.config.PhononConfig;
import dev.kamionki.phonon.config.ProfileData;
import dev.kamionki.phonon.config.SoundRule;
import dev.kamionki.phonon.spatial.CoordinateAnchor;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Thread-safe, zero-lock hot-path evaluator for Phonon's 6-tier rule precedence stack:
 * 1. Panic Silence
 * 2. Unfocused Window AFK Mode (unless matched by Raid Passthrough Whitelist)
 * 3. Named Coordinate Anchor Overrides (nearest active anchor first)
 * 4. "Any Anchor" Tagged Rules (Server -> Global, active when inside >= 1 anchor)
 * 5. Active Per-Server Profile (Exact -> Highest-specificity Wildcard)
 * 6. Global Default Profile (Exact -> Highest-specificity Wildcard -> Default 100%)
 */
public final class RuleEngine {

    private record CompiledGlobRule(GlobMatcher matcher, SoundRule rule) implements Comparable<CompiledGlobRule> {
        @Override
        public int compareTo(CompiledGlobRule other) {
            return this.matcher.compareTo(other.matcher);
        }
    }

    private record CompiledAnchor(
            String name,
            Map<String, SoundRule> exactRules,
            List<CompiledGlobRule> wildcardRules
    ) {
        SoundRule match(String soundId) {
            SoundRule exact = exactRules.get(soundId);
            if (exact != null) {
                return exact;
            }
            for (CompiledGlobRule glob : wildcardRules) {
                if (glob.matcher.matches(soundId)) {
                    return glob.rule;
                }
            }
            return null;
        }
    }

    private record CompiledTier(
            Map<String, SoundRule> exactRules,
            List<CompiledGlobRule> wildcardRules
    ) {
        static final CompiledTier EMPTY = new CompiledTier(Map.of(), List.of());

        SoundRule match(String soundId) {
            SoundRule exact = exactRules.get(soundId);
            if (exact != null) {
                return exact;
            }
            for (CompiledGlobRule glob : wildcardRules) {
                if (glob.matcher.matches(soundId)) {
                    return glob.rule;
                }
            }
            return null;
        }
    }

    private record Snapshot(
            boolean panicSilence,
            boolean unfocusedAfkMuted,
            List<GlobMatcher> raidPassthroughMatchers,
            List<CompiledAnchor> activeAnchors,
            CompiledTier serverAnyAnchor,
            CompiledTier globalAnyAnchor,
            CompiledTier serverNormal,
            CompiledTier globalNormal
    ) {
        static final Snapshot DEFAULT = new Snapshot(
                false, false, List.of(), List.of(),
                CompiledTier.EMPTY, CompiledTier.EMPTY, CompiledTier.EMPTY, CompiledTier.EMPTY
        );
    }

    private volatile Snapshot snapshot = Snapshot.DEFAULT;

    public void rebuild(
            PhononConfig config,
            String activeServerKey,
            List<CoordinateAnchor> activeAnchorsOrderedNearestFirst,
            boolean panicSilence,
            boolean windowFocused
    ) {
        if (config == null) {
            this.snapshot = Snapshot.DEFAULT;
            return;
        }

        boolean unfocusedAfkMuted = config.uiSettings != null
                && config.uiSettings.unfocusedAfkMute
                && !windowFocused;

        List<GlobMatcher> passthrough = new ArrayList<>();
        if (config.raidPassthrough != null) {
            for (String pat : config.raidPassthrough) {
                if (pat != null && !pat.isBlank()) {
                    passthrough.add(GlobMatcher.compile(pat));
                }
            }
        }
        Collections.sort(passthrough);

        List<CompiledAnchor> compiledAnchors = new ArrayList<>();
        if (activeAnchorsOrderedNearestFirst != null) {
            for (CoordinateAnchor anchor : activeAnchorsOrderedNearestFirst) {
                if (anchor == null || !anchor.enabled) continue;
                compiledAnchors.add(compileAnchor(anchor));
            }
        }

        ProfileData serverProfile = null;
        if (activeServerKey != null && !activeServerKey.isBlank() && config.servers != null) {
            serverProfile = config.servers.get(PhononConfig.normalizeServerKey(activeServerKey));
        }
        ProfileData globalProfile = config.global;

        CompiledTier serverAnyAnchor = compileTier(serverProfile, true);
        CompiledTier serverNormal = compileTier(serverProfile, false);
        CompiledTier globalAnyAnchor = compileTier(globalProfile, true);
        CompiledTier globalNormal = compileTier(globalProfile, false);

        this.snapshot = new Snapshot(
                panicSilence,
                unfocusedAfkMuted,
                List.copyOf(passthrough),
                List.copyOf(compiledAnchors),
                serverAnyAnchor,
                globalAnyAnchor,
                serverNormal,
                globalNormal
        );
    }

    public SoundDecision evaluate(String rawSoundId) {
        String soundId = GlobMatcher.normalizeSoundId(rawSoundId);
        Snapshot snap = this.snapshot;

        RuleMatch baseMatch = resolveProfileRule(snap, soundId);

        // Tier 1: Panic Silence
        if (snap.panicSilence) {
            return new SoundDecision(soundId, baseMatch.rule, 0.0f, "Panic Silence", true);
        }

        // Tier 2: Unfocused / AFK Window Mode with Raid Passthrough Whitelist
        if (snap.unfocusedAfkMuted) {
            if (!matchesAny(snap.raidPassthroughMatchers, soundId)) {
                return new SoundDecision(soundId, baseMatch.rule, 0.0f, "AFK Unfocused", true);
            }
            // Matched Raid Passthrough: play through at rule volume (or 100% if no rule lowered it)
            return new SoundDecision(soundId, baseMatch.rule, baseMatch.rule.volume(), "Raid Passthrough", false);
        }

        return new SoundDecision(soundId, baseMatch.rule, baseMatch.rule.volume(), baseMatch.tier, false);
    }

    public boolean isPanicSilenceActive() {
        return snapshot.panicSilence;
    }

    public boolean isUnfocusedAfkActive() {
        return snapshot.unfocusedAfkMuted;
    }

    private record RuleMatch(SoundRule rule, String tier) {
    }

    private static RuleMatch resolveProfileRule(Snapshot snap, String soundId) {
        boolean insideAnyAnchor = !snap.activeAnchors.isEmpty();

        // Tier 3: Named Coordinate Anchor Overrides (nearest first)
        if (insideAnyAnchor) {
            for (CompiledAnchor anchor : snap.activeAnchors) {
                SoundRule matched = anchor.match(soundId);
                if (matched != null) {
                    return new RuleMatch(matched, "Anchor: " + anchor.name);
                }
            }

            // Tier 4: "Any Anchor" Tagged Rules (Server -> Global)
            SoundRule srvAny = snap.serverAnyAnchor.match(soundId);
            if (srvAny != null) {
                return new RuleMatch(srvAny, "Server (Any Anchor)");
            }
            SoundRule glbAny = snap.globalAnyAnchor.match(soundId);
            if (glbAny != null) {
                return new RuleMatch(glbAny, "Global (Any Anchor)");
            }
        }

        // Tier 5: Per-Server Profile
        SoundRule srv = snap.serverNormal.match(soundId);
        if (srv != null) {
            return new RuleMatch(srv, "Server");
        }

        // Tier 6: Global Default Profile
        SoundRule glb = snap.globalNormal.match(soundId);
        if (glb != null) {
            return new RuleMatch(glb, "Global");
        }

        return new RuleMatch(SoundRule.DEFAULT, "Default");
    }

    private static boolean matchesAny(List<GlobMatcher> matchers, String soundId) {
        for (GlobMatcher m : matchers) {
            if (m.matches(soundId)) {
                return true;
            }
        }
        return false;
    }

    private static CompiledAnchor compileAnchor(CoordinateAnchor anchor) {
        Map<String, SoundRule> exact = new HashMap<>();
        if (anchor.sounds != null) {
            for (Map.Entry<String, SoundRule> e : anchor.sounds.entrySet()) {
                if (e.getKey() != null && e.getValue() != null) {
                    exact.put(GlobMatcher.normalizeSoundId(e.getKey()), e.getValue());
                }
            }
        }
        List<CompiledGlobRule> globs = new ArrayList<>();
        if (anchor.wildcards != null) {
            for (Map.Entry<String, SoundRule> e : anchor.wildcards.entrySet()) {
                if (e.getKey() != null && e.getValue() != null) {
                    globs.add(new CompiledGlobRule(GlobMatcher.compile(e.getKey()), e.getValue()));
                }
            }
        }
        Collections.sort(globs);
        return new CompiledAnchor(anchor.name, Map.copyOf(exact), List.copyOf(globs));
    }

    private static CompiledTier compileTier(ProfileData profile, boolean wantAnyAnchorOnly) {
        if (profile == null) {
            return CompiledTier.EMPTY;
        }
        Map<String, SoundRule> exact = new HashMap<>();
        if (profile.sounds != null) {
            for (Map.Entry<String, SoundRule> e : profile.sounds.entrySet()) {
                SoundRule rule = e.getValue();
                if (e.getKey() == null || rule == null) continue;
                if (rule.onlyInAnyAnchor() == wantAnyAnchorOnly) {
                    exact.put(GlobMatcher.normalizeSoundId(e.getKey()), rule);
                }
            }
        }
        List<CompiledGlobRule> globs = new ArrayList<>();
        if (profile.wildcards != null) {
            for (Map.Entry<String, SoundRule> e : profile.wildcards.entrySet()) {
                SoundRule rule = e.getValue();
                if (e.getKey() == null || rule == null) continue;
                if (rule.onlyInAnyAnchor() == wantAnyAnchorOnly) {
                    globs.add(new CompiledGlobRule(GlobMatcher.compile(e.getKey()), rule));
                }
            }
        }
        Collections.sort(globs);
        if (exact.isEmpty() && globs.isEmpty()) {
            return CompiledTier.EMPTY;
        }
        return new CompiledTier(Map.copyOf(exact), List.copyOf(globs));
    }
}
