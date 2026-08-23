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

    public SessionConfig(int width, int height, int fps, int bitrate, long delayMs) {
        if (width <= 0 || height <= 0 || fps <= 0 || bitrate <= 0 || delayMs < 0) {
            throw new IllegalArgumentException("Invalid session configuration");
        }
        this.width = width;
        this.height = height;
        this.fps = fps;
        this.bitrate = bitrate;
        this.delayMs = delayMs;
    }

    public static SessionConfig production(long delayMs) {
        return new SessionConfig(
                DEFAULT_WIDTH,
                DEFAULT_HEIGHT,
                DEFAULT_FPS,
                DEFAULT_BITRATE,
                delayMs
        );
    }
}
