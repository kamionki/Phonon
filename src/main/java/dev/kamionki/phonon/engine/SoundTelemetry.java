package dev.kamionki.phonon.engine;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentSkipListSet;
import java.util.concurrent.atomic.AtomicLongArray;

/**
 * Tracks discovered sound IDs (including unregistered server plugin sounds),
 * Nearby/Active area sounds, Recent (~15s) transient history, and OpenAL channel stats.
 */
public final class SoundTelemetry {
    public static final long NEARBY_WINDOW_MS = 4_000L;
    public static final long RECENT_WINDOW_MS = 15_000L;

    public record SoundActivitySnapshot(
            String soundId,
            String category,
            int hitCount,
            int activePlayingCount,
            double nearestDistanceBlocks,
            long lastSeenMs,
            boolean lastWasBlocked
    ) {
    }

    private static final class TrackedSound {
        final String soundId;
        volatile String category = "master";
        volatile int recentHits = 0;
        volatile int activePlayingCount = 0;
        volatile double nearestDistance = -1.0;
        volatile long lastSeenMs = 0L;
        volatile long windowResetMs = 0L;
        volatile boolean lastWasBlocked = false;

        TrackedSound(String soundId) {
            this.soundId = soundId;
        }
    }

    private final Set<String> discoveredSounds = new ConcurrentSkipListSet<>();
    private final Map<String, String> soundCategories = new ConcurrentHashMap<>();
    private final Map<String, TrackedSound> activity = new ConcurrentHashMap<>();

    // 20 x 50ms sub-second buckets for smooth 1-second Blocked/s readout
    private static final int BUCKET_COUNT = 20;
    private static final long BUCKET_WIDTH_MS = 50L;
    private final AtomicLongArray blockedBucketEpoch = new AtomicLongArray(BUCKET_COUNT);
    private final AtomicLongArray blockedBucketCount = new AtomicLongArray(BUCKET_COUNT);

    private volatile int activeOpenAlChannels = 0;
    private volatile int maxOpenAlChannels = 255;

    public void registerCatalogSounds(Collection<String> rawIds) {
        if (rawIds == null) return;
        for (String id : rawIds) {
            String norm = GlobMatcher.normalizeSoundId(id);
            if (!norm.isEmpty()) {
                discoveredSounds.add(norm);
            }
        }
    }

    public void recordSoundEvent(
            String rawSoundId,
            String categoryName,
            double distanceBlocks,
            boolean blocked,
            long nowMs
    ) {
        String soundId = GlobMatcher.normalizeSoundId(rawSoundId);
        if (soundId.isEmpty()) {
            return;
        }
        discoveredSounds.add(soundId);
        String cat = (categoryName == null || categoryName.isBlank()) ? "master" : categoryName.toLowerCase();
        soundCategories.put(soundId, cat);

        TrackedSound tracked = activity.computeIfAbsent(soundId, TrackedSound::new);
        synchronized (tracked) {
            if ((nowMs - tracked.windowResetMs) > RECENT_WINDOW_MS) {
                tracked.recentHits = 0;
                tracked.nearestDistance = -1.0;
                tracked.windowResetMs = nowMs;
            }
            tracked.category = cat;
            tracked.recentHits++;
            tracked.lastSeenMs = nowMs;
            tracked.lastWasBlocked = blocked;
            if (distanceBlocks >= 0.0) {
                if (tracked.nearestDistance < 0.0 || (nowMs - tracked.lastSeenMs) > NEARBY_WINDOW_MS || distanceBlocks < tracked.nearestDistance) {
                    tracked.nearestDistance = distanceBlocks;
                } else {
                    // Gently blend toward latest distance so moving players see live distance updates
                    tracked.nearestDistance = tracked.nearestDistance * 0.5 + distanceBlocks * 0.5;
                }
            }
        }

        if (blocked) {
            recordBlocked(nowMs);
        }
    }

    public void updateActivePlayingCounts(Map<String, Integer> activeBySoundId, Map<String, Double> activeNearestDist, long nowMs) {
        for (TrackedSound ts : activity.values()) {
            ts.activePlayingCount = 0;
        }
        if (activeBySoundId != null) {
            for (Map.Entry<String, Integer> entry : activeBySoundId.entrySet()) {
                String id = GlobMatcher.normalizeSoundId(entry.getKey());
                if (id.isEmpty()) continue;
                discoveredSounds.add(id);
                TrackedSound ts = activity.computeIfAbsent(id, TrackedSound::new);
                ts.activePlayingCount = entry.getValue();
                ts.lastSeenMs = Math.max(ts.lastSeenMs, nowMs);
                if (activeNearestDist != null && activeNearestDist.containsKey(entry.getKey())) {
                    ts.nearestDistance = activeNearestDist.get(entry.getKey());
                }
            }
        }
    }

    public void recordBlocked(long nowMs) {
        long epochBucket = nowMs / BUCKET_WIDTH_MS;
        int idx = (int) (epochBucket % BUCKET_COUNT);
        long prevEpoch = blockedBucketEpoch.get(idx);
        if (prevEpoch != epochBucket) {
            blockedBucketEpoch.set(idx, epochBucket);
            blockedBucketCount.set(idx, 1L);
        } else {
            blockedBucketCount.incrementAndGet(idx);
        }
    }

    public int getBlockedPerSecond(long nowMs) {
        long currentBucket = nowMs / BUCKET_WIDTH_MS;
        long sum = 0L;
        for (int i = 0; i < BUCKET_COUNT; i++) {
            long bEpoch = blockedBucketEpoch.get(i);
            if (bEpoch > 0 && (currentBucket - bEpoch) < BUCKET_COUNT) {
                sum += blockedBucketCount.get(i);
            }
        }
        return (int) Math.min(Integer.MAX_VALUE, sum);
    }

    public void updateOpenAlChannelStats(int activeChannels, int maxChannels) {
        this.activeOpenAlChannels = Math.max(0, activeChannels);
        if (maxChannels > 0) {
            this.maxOpenAlChannels = maxChannels;
        }
    }

    public int activeOpenAlChannels() {
        return activeOpenAlChannels;
    }

    public int maxOpenAlChannels() {
        return maxOpenAlChannels;
    }

    public List<String> getAllDiscoveredSounds() {
        return new ArrayList<>(discoveredSounds);
    }

    public String getKnownCategory(String soundId) {
        return soundCategories.getOrDefault(GlobMatcher.normalizeSoundId(soundId), "master");
    }

    public List<SoundActivitySnapshot> getNearbyAndActive(long nowMs, double maxHearingDistance) {
        List<SoundActivitySnapshot> list = new ArrayList<>();
        for (TrackedSound ts : activity.values()) {
            boolean currentlyPlaying = ts.activePlayingCount > 0;
            boolean veryRecent = (nowMs - ts.lastSeenMs) <= NEARBY_WINDOW_MS;
            if (!currentlyPlaying && !veryRecent) {
                continue;
            }
            if (ts.nearestDistance > maxHearingDistance && !currentlyPlaying) {
                continue;
            }
            list.add(toSnapshot(ts));
        }
        list.sort(Comparator
                .comparingInt(SoundActivitySnapshot::activePlayingCount).reversed()
                .thenComparingDouble(s -> s.nearestDistanceBlocks() < 0 ? 9999.0 : s.nearestDistanceBlocks())
                .thenComparing(Comparator.comparingLong(SoundActivitySnapshot::lastSeenMs).reversed()));
        return list;
    }

    public List<SoundActivitySnapshot> getRecentFeed(long nowMs) {
        List<SoundActivitySnapshot> list = new ArrayList<>();
        for (TrackedSound ts : activity.values()) {
            if ((nowMs - ts.lastSeenMs) <= RECENT_WINDOW_MS) {
                list.add(toSnapshot(ts));
            }
        }
        list.sort(Comparator.comparingLong(SoundActivitySnapshot::lastSeenMs).reversed());
        return list;
    }

    /**
     * Finds the best candidate sound for the "Quick-Muffle Nearest / Last Sound" keybind.
     */
    public String findQuickMuffleCandidate(long nowMs, Set<String> alreadyMutedOrIgnored) {
        List<SoundActivitySnapshot> recent = getRecentFeed(nowMs);
        for (SoundActivitySnapshot s : recent) {
            if (s.soundId().startsWith("minecraft:ui.")) {
                continue;
            }
            if (s.lastWasBlocked()) {
                continue;
            }
            if (alreadyMutedOrIgnored != null && alreadyMutedOrIgnored.contains(s.soundId())) {
                continue;
            }
            return s.soundId();
        }
        return null;
    }

    public void clearRuntimeActivity() {
        activity.clear();
        for (int i = 0; i < BUCKET_COUNT; i++) {
            blockedBucketEpoch.set(i, 0L);
            blockedBucketCount.set(i, 0L);
        }
    }

    private static SoundActivitySnapshot toSnapshot(TrackedSound ts) {
        return new SoundActivitySnapshot(
                ts.soundId,
                ts.category,
                ts.recentHits,
                ts.activePlayingCount,
                ts.nearestDistance,
                ts.lastSeenMs,
                ts.lastWasBlocked
        );
    }
}
