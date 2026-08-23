package com.leonardos.replaycoach.core;

import android.view.Surface;

public interface ReplayPipeline extends ClipExporter {
    interface Listener {
        void onStateChanged(SessionState state);
        void onError(String userMessage, Throwable cause);
    }

    void start(Surface outputSurface, SessionConfig config, Listener listener);
    boolean beginRecording();
    boolean finishRecordingAndReplay();
    void resumePreview();
    void saveFrozenReplay(Callback callback);
    void discardFrozenReplay();
    PipelineStats snapshotStats();
    void stop();
}
