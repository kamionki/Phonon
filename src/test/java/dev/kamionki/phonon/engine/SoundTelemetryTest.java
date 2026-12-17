package dev.kamionki.phonon.engine;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class SoundTelemetryTest {

    @Test
    void tracksNearbyRecentBlockedPerSecondAndQuickMuffleCandidate() {
        SoundTelemetry telemetry = new SoundTelemetry();
        long now = 100_000L;

        telemetry.recordSoundEvent("minecraft:ui.button.click", "master", -1.0, false, now - 100);
        telemetry.recordSoundEvent("custom:crate_spin", "records", 5.0, false, now - 500);
        telemetry.recordSoundEvent("minecraft:block.piston.extend", "blocks", 8.0, true, now - 200);
        telemetry.recordSoundEvent("minecraft:block.piston.extend", "blocks", 7.0, true, now - 150);

        assertEquals(2, telemetry.getBlockedPerSecond(now));

        telemetry.updateActivePlayingCounts(Map.of("custom:crate_spin", 3), Map.of("custom:crate_spin", 4.5), now);
        List<SoundTelemetry.SoundActivitySnapshot> nearby = telemetry.getNearbyAndActive(now, 48.0);
        assertFalse(nearby.isEmpty());
        assertEquals("custom:crate_spin", nearby.get(0).soundId());
        assertEquals(3, nearby.get(0).activePlayingCount());

        // Quick-muffle ignores UI clicks and already-blocked sounds, picking the active audible sound!
        String candidate = telemetry.findQuickMuffleCandidate(now, Set.of());
        assertEquals("custom:crate_spin", candidate);

        // Once custom:crate_spin is also muted, no unmuted audible sounds remain
        String nextCandidate = telemetry.findQuickMuffleCandidate(now, Set.of("custom:crate_spin"));
        assertNull(nextCandidate);
    }
}
