package com.leonardos.replaycoach.media;

import android.media.MediaCodec;

import java.util.Arrays;

public final class EncodedAccessUnit {
    public final long sequence;
    public final long captureTimeUs;
    public final long presentationTimeUs;
    public final int flags;
    public final byte[] data;

    public EncodedAccessUnit(
            long sequence,
            long captureTimeUs,
            long presentationTimeUs,
            int flags,
            byte[] data
    ) {
        this.sequence = sequence;
        this.captureTimeUs = captureTimeUs;
        this.presentationTimeUs = presentationTimeUs;
        this.flags = flags;
        this.data = Arrays.copyOf(data, data.length);
    }

    public boolean isKeyFrame() {
        return (flags & MediaCodec.BUFFER_FLAG_KEY_FRAME) != 0;
    }

    public boolean isCodecConfig() {
        return (flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0;
    }

    public int sizeBytes() {
        return data.length;
    }
}
