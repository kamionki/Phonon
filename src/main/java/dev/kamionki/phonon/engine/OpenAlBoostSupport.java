package dev.kamionki.phonon.engine;

import org.lwjgl.openal.AL10;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Unlocks >100% OpenAL source amplification (up to 200% / +6dB) via OpenAL Soft's
 * AL_SOFT_gain_clamp_ex extension while falling back safely to 1.0f on unsupported drivers.
 */
public final class OpenAlBoostSupport {
    private static final Logger LOGGER = LoggerFactory.getLogger("Phonon/OpenAL");
    public static final String EXT_GAIN_CLAMP_EX = "AL_SOFT_gain_clamp_ex";
    public static final float MAX_BOOST_GAIN = 2.0f;

    private static volatile Boolean cachedExtensionSupport = null;

    private OpenAlBoostSupport() {
    }

    public static void resetCapabilities() {
        cachedExtensionSupport = null;
    }

    public static boolean isBoostSupported() {
        Boolean cached = cachedExtensionSupport;
        if (cached != null) {
            return cached;
        }
        try {
            boolean present = AL10.alIsExtensionPresent(EXT_GAIN_CLAMP_EX);
            cachedExtensionSupport = present;
            if (present) {
                LOGGER.info("OpenAL extension {} detected: >100% volume boosting (up to 200%) enabled.", EXT_GAIN_CLAMP_EX);
            } else {
                LOGGER.warn("OpenAL extension {} not available on current audio driver; clamping volume sliders at 100%.", EXT_GAIN_CLAMP_EX);
            }
            return present;
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * Adjusts AL_MAX_GAIN on the OpenAL source when gain > 1.0f and returns the safe clamped gain.
     * Must be invoked on the SoundEngine / Channel OpenAL executor thread.
     */
    public static float prepareSourceForGain(int sourceId, float targetGain) {
        float clamped = Math.max(0.0f, Math.min(MAX_BOOST_GAIN, Float.isFinite(targetGain) ? targetGain : 1.0f));
        if (clamped <= 1.0f) {
            return clamped;
        }
        if (!isBoostSupported()) {
            return 1.0f;
        }
        try {
            AL10.alSourcef(sourceId, AL10.AL_MAX_GAIN, MAX_BOOST_GAIN);
            return clamped;
        } catch (Throwable t) {
            return 1.0f;
        }
    }
}
