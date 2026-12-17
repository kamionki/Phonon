package dev.kamionki.phonon.config;

/**
 * Immutable sound rule supporting volume scaling/boosting (0.0 - 2.0),
 * spam rate-limiting (cooldownMs), polyphony cap (maxConcurrent),
 * pitch softening (minPitch, maxPitch, pitchShift), and "Only in Any Anchor" scoping.
 */
public record SoundRule(
        float volume,
        int cooldownMs,
        int maxConcurrent,
        float minPitch,
        float maxPitch,
        float pitchShift,
        boolean onlyInAnyAnchor
) {
    public static final float MIN_VOLUME = 0.0f;
    public static final float MAX_VOLUME = 2.0f;
    public static final float MIN_PITCH_BOUND = 0.5f;
    public static final float MAX_PITCH_BOUND = 2.0f;

    public static final SoundRule DEFAULT = new SoundRule(
            1.0f, 0, 0, MIN_PITCH_BOUND, MAX_PITCH_BOUND, 0.0f, false
    );

    public SoundRule {
        volume = clamp(Float.isFinite(volume) ? volume : 1.0f, MIN_VOLUME, MAX_VOLUME);
        cooldownMs = Math.max(0, Math.min(cooldownMs, 60_000));
        maxConcurrent = Math.max(0, Math.min(maxConcurrent, 255));
        minPitch = clamp(Float.isFinite(minPitch) ? minPitch : MIN_PITCH_BOUND, MIN_PITCH_BOUND, MAX_PITCH_BOUND);
        maxPitch = clamp(Float.isFinite(maxPitch) ? maxPitch : MAX_PITCH_BOUND, minPitch, MAX_PITCH_BOUND);
        pitchShift = clamp(Float.isFinite(pitchShift) ? pitchShift : 0.0f, -1.0f, 1.0f);
    }

    public static SoundRule ofVolume(float volume) {
        return new SoundRule(volume, 0, 0, MIN_PITCH_BOUND, MAX_PITCH_BOUND, 0.0f, false);
    }

    public boolean isVolumeOnly() {
        return cooldownMs == 0
                && maxConcurrent == 0
                && Math.abs(minPitch - MIN_PITCH_BOUND) < 1e-4f
                && Math.abs(maxPitch - MAX_PITCH_BOUND) < 1e-4f
                && Math.abs(pitchShift) < 1e-4f
                && !onlyInAnyAnchor;
    }

    public boolean isDefaultNoOp() {
        return isVolumeOnly() && Math.abs(volume - 1.0f) < 1e-4f;
    }

    public boolean hasPitchModification() {
        return Math.abs(minPitch - MIN_PITCH_BOUND) >= 1e-4f
                || Math.abs(maxPitch - MAX_PITCH_BOUND) >= 1e-4f
                || Math.abs(pitchShift) >= 1e-4f;
    }

    public float applyPitch(float vanillaPitch) {
        float shifted = vanillaPitch + pitchShift;
        return clamp(shifted, minPitch, maxPitch);
    }

    public SoundRule withVolume(float newVolume) {
        return new SoundRule(newVolume, cooldownMs, maxConcurrent, minPitch, maxPitch, pitchShift, onlyInAnyAnchor);
    }

    public SoundRule withCooldownMs(int newCooldownMs) {
        return new SoundRule(volume, newCooldownMs, maxConcurrent, minPitch, maxPitch, pitchShift, onlyInAnyAnchor);
    }

    public SoundRule withMaxConcurrent(int newMaxConcurrent) {
        return new SoundRule(volume, cooldownMs, newMaxConcurrent, minPitch, maxPitch, pitchShift, onlyInAnyAnchor);
    }

    public SoundRule withPitchBounds(float newMinPitch, float newMaxPitch, float newPitchShift) {
        return new SoundRule(volume, cooldownMs, maxConcurrent, newMinPitch, newMaxPitch, newPitchShift, onlyInAnyAnchor);
    }

    public SoundRule withOnlyInAnyAnchor(boolean flag) {
        return new SoundRule(volume, cooldownMs, maxConcurrent, minPitch, maxPitch, pitchShift, flag);
    }

    private static float clamp(float v, float min, float max) {
        return Math.max(min, Math.min(max, v));
    }
}
