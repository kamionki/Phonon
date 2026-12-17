package dev.kamionki.phonon.engine;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ThrottleTrackerTest {

    @Test
    void enforcesCooldownWindowInMilliseconds() {
        ThrottleTracker tracker = new ThrottleTracker();
        long t0 = 1_000_000_000L;

        assertTrue(tracker.tryAcquire("minecraft:block.piston.extend", new Object(), 500, 0, t0));
        // 200ms later -> blocked
        assertFalse(tracker.tryAcquire("minecraft:block.piston.extend", new Object(), 500, 0, t0 + 200_000_000L));
        // 500ms later -> allowed
        assertTrue(tracker.tryAcquire("minecraft:block.piston.extend", new Object(), 500, 0, t0 + 500_000_000L));
    }

    @Test
    void enforcesMaxConcurrentPolyphonyAndReleasesSlots() {
        ThrottleTracker tracker = new ThrottleTracker();
        Object s1 = new Object();
        Object s2 = new Object();
        Object s3 = new Object();

        assertTrue(tracker.tryAcquire("minecraft:entity.blaze.hurt", s1, 0, 2, 100L));
        assertTrue(tracker.tryAcquire("minecraft:entity.blaze.hurt", s2, 0, 2, 200L));
        assertFalse(tracker.tryAcquire("minecraft:entity.blaze.hurt", s3, 0, 2, 300L));

        tracker.release(s1);
        assertEquals(1, tracker.getActiveCount("minecraft:entity.blaze.hurt"));
        assertTrue(tracker.tryAcquire("minecraft:entity.blaze.hurt", s3, 0, 2, 400L));

        // Sweep test via retainOnlyActive
        tracker.retainOnlyActive(List.of(s3));
        assertEquals(1, tracker.getActiveCount("minecraft:entity.blaze.hurt"));
    }
}
