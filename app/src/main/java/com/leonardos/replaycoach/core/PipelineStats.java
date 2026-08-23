package com.leonardos.replaycoach.core;

public final class PipelineStats {
    public final long encodedFrames;
    public final long renderedFrames;
    public final long droppedFrames;
    public final long bufferedBytes;
    public final long effectiveDelayMs;
    public final int width;
    public final int height;
    public final int targetFps;

    public PipelineStats(
            long encodedFrames,
            long renderedFrames,
            long droppedFrames,
            long bufferedBytes,
            long effectiveDelayMs,
            int width,
            int height,
            int targetFps
    ) {
        this.encodedFrames = encodedFrames;
        this.renderedFrames = renderedFrames;
        this.droppedFrames = droppedFrames;
        this.bufferedBytes = bufferedBytes;
        this.effectiveDelayMs = effectiveDelayMs;
        this.width = width;
        this.height = height;
        this.targetFps = targetFps;
    }

    public static PipelineStats empty() {
        return new PipelineStats(0, 0, 0, 0, 0, 0, 0, 0);
    }
}
