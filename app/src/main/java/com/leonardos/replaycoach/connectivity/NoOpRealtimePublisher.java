package com.leonardos.replaycoach.connectivity;

import com.leonardos.replaycoach.core.RealtimePublisher;

/** Explicit placeholder: it never pretends that a peer is connected. */
public final class NoOpRealtimePublisher implements RealtimePublisher {
    private State state = State.OFFLINE;

    @Override
    public synchronized State state() {
        return state;
    }

    @Override
    public synchronized void startDirectOnly(String pairingSecret) {
        state = State.FAILED;
    }

    @Override
    public synchronized void stop() {
        state = State.OFFLINE;
    }
}
