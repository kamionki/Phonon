package dev.kamionki.phonon.engine;

import java.util.Collection;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Enforces per-sound rate-limiting (cooldownMs) and overlapping polyphony caps (maxConcurrent).
 */
public final class ThrottleTracker {

    private static final class Bucket {
        boolean hasPlayed = false;
        long lastAcceptedNanos = 0L;
        final Set<Object> activeInstances = Collections.newSetFromMap(new IdentityHashMap<>());
    }

    private final Map<String, Bucket> buckets = new ConcurrentHashMap<>();
    private final Map<Object, String> instanceToSoundId = Collections.synchronizedMap(new IdentityHashMap<>());

    public boolean tryAcquire(
            String rawSoundId,
            Object instanceHandle,
            int cooldownMs,
            int maxConcurrent,
            long nowNanos
    ) {
        if (cooldownMs <= 0 && maxConcurrent <= 0) {
            return true;
        }
        String soundId = GlobMatcher.normalizeSoundId(rawSoundId);
        Bucket bucket = buckets.computeIfAbsent(soundId, k -> new Bucket());

        synchronized (bucket) {
            if (maxConcurrent > 0 && bucket.activeInstances.size() >= maxConcurrent) {
                return false;
            }
            if (cooldownMs > 0 && bucket.hasPlayed) {
                long cooldownNanos = (long) cooldownMs * 1_000_000L;
                if ((nowNanos - bucket.lastAcceptedNanos) < cooldownNanos) {
                    return false;
                }
            }

            bucket.hasPlayed = true;
            bucket.lastAcceptedNanos = nowNanos;
            if (maxConcurrent > 0 && instanceHandle != null) {
                bucket.activeInstances.add(instanceHandle);
                instanceToSoundId.put(instanceHandle, soundId);
            }
            return true;
        }
    }

    public void release(Object instanceHandle) {
        if (instanceHandle == null) {
            return;
        }
        String soundId = instanceToSoundId.remove(instanceHandle);
        if (soundId == null) {
            return;
        }
        Bucket bucket = buckets.get(soundId);
        if (bucket != null) {
            synchronized (bucket) {
                bucket.activeInstances.remove(instanceHandle);
            }
        }
    }

    /**
     * Sweeps any stale sound handles that finished playing in SoundEngine without an explicit stop call.
     */
    public void retainOnlyActive(Collection<?> currentlyPlayingInstances) {
        if (instanceToSoundId.isEmpty()) {
            return;
        }
        Set<Object> liveSet = Collections.newSetFromMap(new IdentityHashMap<>());
        if (currentlyPlayingInstances != null) {
            liveSet.addAll(currentlyPlayingInstances);
        }
        synchronized (instanceToSoundId) {
            var it = instanceToSoundId.entrySet().iterator();
            while (it.hasNext()) {
                var entry = it.next();
                Object handle = entry.getKey();
                if (!liveSet.contains(handle)) {
                    String soundId = entry.getValue();
                    it.remove();
                    Bucket bucket = buckets.get(soundId);
                    if (bucket != null) {
                        synchronized (bucket) {
                            bucket.activeInstances.remove(handle);
                        }
                    }
                }
            }
        }
    }

    public int getActiveCount(String rawSoundId) {
        Bucket bucket = buckets.get(GlobMatcher.normalizeSoundId(rawSoundId));
        if (bucket == null) {
            return 0;
        }
        synchronized (bucket) {
            return bucket.activeInstances.size();
        }
    }

    public void clearAll() {
        buckets.clear();
        instanceToSoundId.clear();
    }
}
