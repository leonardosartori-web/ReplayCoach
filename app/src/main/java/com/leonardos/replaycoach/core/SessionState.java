package com.leonardos.replaycoach.core;

public enum SessionState {
    IDLE,
    STARTING,
    PREVIEW,
    RECORDING,
    BUFFERING,
    REPLAYING,
    /** A replay has been frozen and can now be saved or discarded. */
    REVIEW_READY,
    REBUFFERING,
    STOPPING,
    ERROR
}
