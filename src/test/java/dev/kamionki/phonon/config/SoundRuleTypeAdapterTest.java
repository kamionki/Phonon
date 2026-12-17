package dev.kamionki.phonon.config;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SoundRuleTypeAdapterTest {

    @Test
    void serializesVolumeOnlyRuleAsCompactNumber() {
        SoundRule simple = SoundRule.ofVolume(0.25f);
        String json = ConfigManager.GSON.toJson(simple);
        assertEquals("0.25", json);

        SoundRule parsed = ConfigManager.GSON.fromJson("0.25", SoundRule.class);
        assertEquals(0.25f, parsed.volume(), 1e-4f);
        assertTrue(parsed.isVolumeOnly());
    }

    @Test
    void serializesBoostedVolumeAboveOneHundredPercent() {
        SoundRule boosted = SoundRule.ofVolume(1.75f);
        String json = ConfigManager.GSON.toJson(boosted);
        assertEquals("1.75", json);

        SoundRule parsed = ConfigManager.GSON.fromJson(json, SoundRule.class);
        assertEquals(1.75f, parsed.volume(), 1e-4f);
    }

    @Test
    void serializesAndRoundTripsAdvancedRuleObject() {
        SoundRule advanced = new SoundRule(0.2f, 500, 2, 0.5f, 0.85f, -0.1f, true);
        String json = ConfigManager.GSON.toJson(advanced);
        assertTrue(json.contains("\"cooldownMs\": 500"));
        assertTrue(json.contains("\"maxConcurrent\": 2"));
        assertTrue(json.contains("\"maxPitch\": 0.85"));
        assertTrue(json.contains("\"onlyInAnyAnchor\": true"));

        SoundRule roundTripped = ConfigManager.GSON.fromJson(json, SoundRule.class);
        assertEquals(0.2f, roundTripped.volume(), 1e-4f);
        assertEquals(500, roundTripped.cooldownMs());
        assertEquals(2, roundTripped.maxConcurrent());
        assertEquals(0.85f, roundTripped.maxPitch(), 1e-4f);
        assertEquals(-0.1f, roundTripped.pitchShift(), 1e-4f);
        assertTrue(roundTripped.onlyInAnyAnchor());
        assertFalse(roundTripped.isVolumeOnly());
    }
}
