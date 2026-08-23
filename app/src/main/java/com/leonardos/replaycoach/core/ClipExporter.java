package com.leonardos.replaycoach.core;

/**
 * Future boundary for keyframe-aligned, retroactive MP4 export.
 */
public interface ClipExporter {
    void save(long beforeMs, long afterMs, Callback callback);

    interface Callback {
        void onSaved(String contentUri);
        void onFailure(String message);
    }
}
