package com.leonardos.replaycoach.media;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.List;

/**
 * Compressed in-memory history. Eviction always advances to the next keyframe,
 * so every non-empty snapshot starts from a decodable GOP boundary.
 */
public final class KeyframeRingBuffer {
    private final long maxDurationUs;
    private final long maxBytes;
    private final Deque<EncodedAccessUnit> units = new ArrayDeque<>();
    private long bytes;

    public KeyframeRingBuffer(long maxDurationUs, long maxBytes) {
        if (maxDurationUs <= 0 || maxBytes <= 0) {
            throw new IllegalArgumentException("Ring limits must be positive");
        }
        this.maxDurationUs = maxDurationUs;
        this.maxBytes = maxBytes;
    }

    public synchronized void append(EncodedAccessUnit unit) {
        if (unit.isCodecConfig()) {
            return;
        }
        units.addLast(unit);
        bytes += unit.sizeBytes();
        evictWholeGopsIfNeeded();
    }

    public synchronized List<EncodedAccessUnit> snapshot() {
        if (units.isEmpty()) {
            return Collections.emptyList();
        }
        return Collections.unmodifiableList(new ArrayList<>(units));
    }

    public synchronized List<EncodedAccessUnit> snapshotLast(long durationUs) {
        if (units.isEmpty() || durationUs <= 0) {
            return Collections.emptyList();
        }
        long endUs = units.peekLast().captureTimeUs;
        long requestedStartUs = endUs - durationUs;
        List<EncodedAccessUnit> all = new ArrayList<>(units);
        int firstKeyframe = 0;
        for (int i = 0; i < all.size(); i++) {
            EncodedAccessUnit unit = all.get(i);
            if (unit.captureTimeUs <= requestedStartUs && unit.isKeyFrame()) {
                firstKeyframe = i;
            }
            if (unit.captureTimeUs > requestedStartUs) {
                break;
            }
        }
        return Collections.unmodifiableList(new ArrayList<>(all.subList(firstKeyframe, all.size())));
    }

    public synchronized long bytes() {
        return bytes;
    }

    public synchronized int size() {
        return units.size();
    }

    public synchronized void clear() {
        units.clear();
        bytes = 0;
    }

    private void evictWholeGopsIfNeeded() {
        while (isOverLimit() && !units.isEmpty()) {
            removeFirst();
            while (!units.isEmpty() && !units.peekFirst().isKeyFrame()) {
                removeFirst();
            }
        }
    }

    private boolean isOverLimit() {
        if (bytes > maxBytes) {
            return true;
        }
        if (units.size() < 2) {
            return false;
        }
        return units.peekLast().captureTimeUs - units.peekFirst().captureTimeUs > maxDurationUs;
    }

    private void removeFirst() {
        EncodedAccessUnit removed = units.removeFirst();
        bytes -= removed.sizeBytes();
    }
}
