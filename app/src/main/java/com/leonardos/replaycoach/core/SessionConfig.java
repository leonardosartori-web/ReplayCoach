package com.leonardos.replaycoach.core;

public final class SessionConfig {
    public static final int DEFAULT_WIDTH = 1280;
    public static final int DEFAULT_HEIGHT = 720;
    public static final int DEFAULT_FPS = 30;
    public static final int DEFAULT_BITRATE = 2_500_000;

    public final int width;
    public final int height;
    public final int fps;
    public final int bitrate;
    public final long delayMs;
    /** Camera2 id selected by the user; null lets the pipeline choose the rear camera. */
    public final String cameraId;
    /** Reserved for the audio-enabled capture pipeline. */
    public final boolean audioEnabled;

    public SessionConfig(int width, int height, int fps, int bitrate, long delayMs) {
        this(width, height, fps, bitrate, delayMs, null, false);
    }

    public SessionConfig(
            int width, int height, int fps, int bitrate, long delayMs,
            String cameraId, boolean audioEnabled
    ) {
        if (width <= 0 || height <= 0 || fps <= 0 || bitrate <= 0 || delayMs < 0) {
            throw new IllegalArgumentException("Invalid session configuration");
        }
        this.width = width;
        this.height = height;
        this.fps = fps;
        this.bitrate = bitrate;
        this.delayMs = delayMs;
        this.cameraId = cameraId;
        this.audioEnabled = audioEnabled;
    }

    public static SessionConfig production(long delayMs) {
        return production(delayMs, null, false);
    }

    public static SessionConfig production(long delayMs, String cameraId, boolean audioEnabled) {
        return new SessionConfig(
                DEFAULT_WIDTH,
                DEFAULT_HEIGHT,
                DEFAULT_FPS,
                DEFAULT_BITRATE,
                delayMs, cameraId, audioEnabled
        );
    }
}
