package com.leonardos.replaycoach.core;

import android.view.Surface;

import java.util.Objects;

public final class ReplaySessionController implements ReplayPipeline.Listener {
    public interface Listener {
        void onStateChanged(SessionState state);
        void onError(String message);
    }

    private final ReplayPipeline pipeline;
    private final Listener listener;
    private SessionState state = SessionState.IDLE;

    public ReplaySessionController(ReplayPipeline pipeline, Listener listener) {
        this.pipeline = Objects.requireNonNull(pipeline);
        this.listener = Objects.requireNonNull(listener);
    }

    public synchronized void start(Surface surface) {
        start(surface, SessionConfig.production(0));
    }

    public synchronized void start(Surface surface, SessionConfig config) {
        if (state != SessionState.IDLE && state != SessionState.ERROR) {
            return;
        }
        transition(SessionState.STARTING);
        pipeline.start(surface, config, this);
    }

    public synchronized void stop() {
        if (state == SessionState.IDLE || state == SessionState.STOPPING) {
            return;
        }
        transition(SessionState.STOPPING);
        pipeline.discardFrozenReplay();
        pipeline.stop();
        transition(SessionState.IDLE);
    }

    public synchronized SessionState state() {
        return state;
    }

    public PipelineStats stats() {
        return pipeline.snapshotStats();
    }

    public synchronized boolean startRecording() {
        if (state != SessionState.PREVIEW) {
            return false;
        }
        if (!pipeline.beginRecording()) {
            return false;
        }
        transition(SessionState.RECORDING);
        return true;
    }

    public synchronized boolean finishRecordingAndReplay() {
        if (state != SessionState.RECORDING) {
            return false;
        }
        if (!pipeline.finishRecordingAndReplay()) {
            return false;
        }
        transition(SessionState.REPLAYING);
        return true;
    }

    public synchronized void saveLastClip(ClipExporter.Callback callback) {
        if (state != SessionState.REVIEW_READY) {
            callback.onFailure("Ferma il replay per poterlo salvare.");
            return;
        }
        pipeline.saveFrozenReplay(new ClipExporter.Callback() {
            @Override
            public void onSaved(String contentUri) {
                synchronized (ReplaySessionController.this) {
                    pipeline.discardFrozenReplay();
                    // The export outlives camera resources. If the Activity was stopped while
                    // saving, do not resurrect a pipeline that has already been shut down.
                    if (state == SessionState.REVIEW_READY) {
                        pipeline.resumePreview();
                        transition(SessionState.PREVIEW);
                    }
                }
                callback.onSaved(contentUri);
            }

            @Override
            public void onFailure(String message) {
                callback.onFailure(message);
            }
        });
    }

    public synchronized void discardReplay() {
        pipeline.discardFrozenReplay();
        if (state == SessionState.REVIEW_READY) {
            pipeline.resumePreview();
            transition(SessionState.PREVIEW);
        }
    }

    @Override
    public synchronized void onStateChanged(SessionState pipelineState) {
        if (state == SessionState.STOPPING || state == SessionState.IDLE) {
            return;
        }
        transition(pipelineState);
    }

    @Override
    public synchronized void onError(String userMessage, Throwable cause) {
        transition(SessionState.ERROR);
        pipeline.discardFrozenReplay();
        pipeline.stop();
        listener.onError(userMessage);
    }

    private void transition(SessionState next) {
        state = next;
        listener.onStateChanged(next);
    }
}
