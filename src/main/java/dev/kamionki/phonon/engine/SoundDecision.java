package dev.kamionki.phonon.engine;

import dev.kamionki.phonon.config.SoundRule;

/**
 * Result of evaluating a sound ID against Phonon's 6-tier RuleEngine.
 */
public record SoundDecision(
        String soundId,
        SoundRule rule,
        float effectiveVolume,
        String matchedTier,
        boolean stateOverridden
) {
    public boolean isEffectivelyZeroVolume() {
        return effectiveVolume <= 1e-4f;
    }

    public boolean shouldSuppressSubtitle(boolean hideMutedSubtitlesSetting) {
        return hideMutedSubtitlesSetting && isEffectivelyZeroVolume();
    }

    public float computePitch(float vanillaPitch) {
        return rule.applyPitch(vanillaPitch);
    }
}
