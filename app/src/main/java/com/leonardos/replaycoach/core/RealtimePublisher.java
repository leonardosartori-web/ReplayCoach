package com.leonardos.replaycoach.core;

/**
 * Future boundary for LAN/WebRTC publishing. The local replay pipeline must not
 * depend on a concrete transport implementation.
 */
public interface RealtimePublisher {
    enum State {
        OFFLINE,
        PAIRING,
        CONNECTING,
        DIRECT,
        RELAYED,
        FAILED
    }

    State state();
    void startDirectOnly(String pairingSecret);
    void stop();
}
