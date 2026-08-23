package com.leonardos.replaycoach.core;

/** Deterministic quality ladder, kept platform-free so it can be unit tested. */
public final class VideoProfileSelector {
    public interface Capability {
        boolean supports(int width, int height, int fps, int bitrate);
    }

    private static final int[][] QUALITY_LADDER = {
            {1280, 720, 30, 2_500_000},
            {960, 540, 30, 1_800_000},
            {1280, 720, 24, 2_200_000},
            {640, 480, 30, 1_200_000},
            {640, 480, 20, 1_000_000}
    };

    private VideoProfileSelector() {
    }

    public static SessionConfig select(long delayMs, Capability capability) {
        for (int[] candidate : QUALITY_LADDER) {
            if (capability.supports(candidate[0], candidate[1], candidate[2], candidate[3])) {
                return new SessionConfig(
                        candidate[0],
                        candidate[1],
                        candidate[2],
                        candidate[3],
                        delayMs
                );
            }
        }
        throw new IllegalStateException("Nessun profilo H.264 compatibile trovato.");
    }
}
