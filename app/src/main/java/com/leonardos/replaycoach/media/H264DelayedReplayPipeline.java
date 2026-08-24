package com.leonardos.replaycoach.media;

import android.annotation.SuppressLint;
import android.content.Context;
import android.hardware.camera2.CameraAccessException;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.params.StreamConfigurationMap;
import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaCodecList;
import android.media.MediaFormat;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.SystemClock;
import android.util.Log;
import android.util.Range;
import android.util.Size;
import android.view.Display;
import android.view.Surface;
import android.view.WindowManager;

import com.leonardos.replaycoach.core.PipelineStats;
import com.leonardos.replaycoach.core.ReplayPipeline;
import com.leonardos.replaycoach.core.SessionConfig;
import com.leonardos.replaycoach.core.SessionState;
import com.leonardos.replaycoach.core.VideoProfileSelector;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Proof-of-concept pipeline using only Android platform APIs:
 * Camera2 -> MediaCodec AVC encoder -> compressed delay queue -> AVC decoder.
 * Network transport remains outside this class; clip writing is delegated to
 * Mp4ClipExporter from an immutable ring-buffer snapshot.
 */
public final class H264DelayedReplayPipeline implements ReplayPipeline {
    private static final String TAG = "ReplayCoachPipeline";
    private static final String MIME = MediaFormat.MIMETYPE_VIDEO_AVC;
    private static final int DEQUEUE_TIMEOUT_US = 10_000;
    private static final int MAX_DECODER_START_ATTEMPTS = 2;
    private static final long DECODER_RETRY_DELAY_MS = 250L;
    private static final long MAX_HISTORY_DURATION_US = 65_000_000L;
    private static final long MAX_HISTORY_BYTES = 32L * 1024L * 1024L;

    private final Context context;
    private final Object codecLock = new Object();
    private final BlockingQueue<EncodedAccessUnit> playbackQueue = new LinkedBlockingQueue<>(2_400);
    private final ConcurrentHashMap<Long, Long> captureTimeByPts = new ConcurrentHashMap<>();
    private final AtomicBoolean running = new AtomicBoolean(false);
    private final AtomicLong sequence = new AtomicLong();
    private final AtomicLong encodedFrames = new AtomicLong();
    private final AtomicLong renderedFrames = new AtomicLong();
    private final AtomicLong droppedFrames = new AtomicLong();
    private final AtomicLong effectiveDelayMs = new AtomicLong();
    private final AtomicLong replayGeneration = new AtomicLong();
    private final AtomicBoolean decoderFlushRequested = new AtomicBoolean(false);
    private final AtomicBoolean waitingForKeyframe = new AtomicBoolean(false);
    private final AtomicBoolean failureDelivered = new AtomicBoolean(false);
    private final AtomicBoolean replayCompletionDelivered = new AtomicBoolean(false);

    private volatile long delayMs;
    private volatile PipelineMode mode = PipelineMode.PREVIEW;
    private volatile long replayEndPresentationTimeUs = Long.MIN_VALUE;
    private volatile Listener listener;
    private volatile MediaCodec encoder;
    private volatile MediaCodec decoder;
    private volatile Surface encoderInputSurface;
    private volatile Surface outputSurface;
    private volatile CameraDevice cameraDevice;
    private volatile CameraCaptureSession captureSession;
    private volatile HandlerThread cameraThread;
    private volatile Handler cameraHandler;
    private volatile Thread encoderDrainThread;
    private volatile Thread decoderFeedThread;
    private volatile KeyframeRingBuffer history;
    private final AtomicBoolean firstFrameRendered = new AtomicBoolean(false);
    private final Mp4ClipExporter clipExporter;
    private volatile MediaFormat encodedTrackFormat;
    private volatile FrozenReplay frozenReplay;
    private volatile int orientationHint;
    private volatile SessionConfig activeConfig;

    public H264DelayedReplayPipeline(Context context) {
        this.context = context.getApplicationContext();
        this.clipExporter = new Mp4ClipExporter(this.context);
    }

    @Override
    public synchronized void start(Surface target, SessionConfig config, Listener callback) {
        if (running.get()) {
            return;
        }
        outputSurface = target;
        listener = callback;
        frozenReplay = null;
        mode = PipelineMode.PREVIEW;
        resetStats();
        running.set(true);

        try {
            CameraManager manager = (CameraManager) context.getSystemService(Context.CAMERA_SERVICE);
            String cameraId = selectCamera(manager, config.cameraId);
            SessionConfig selected = selectVideoProfile(manager, cameraId, config.delayMs);
            activeConfig = selected;
            delayMs = 0;
            history = new KeyframeRingBuffer(MAX_HISTORY_DURATION_US, MAX_HISTORY_BYTES);
            orientationHint = calculateOrientationHint(manager, cameraId);
            createEncoder(selected);
            startWorkerThreads();
            openCamera(manager, cameraId, selected);
        } catch (Throwable error) {
            fail("Impossibile avviare la pipeline video", error);
        }
    }

    @Override
    public synchronized boolean beginRecording() {
        if (!running.get() || encodedTrackFormat == null || history == null
                || mode != PipelineMode.PREVIEW) {
            return false;
        }
        history.clear();
        frozenReplay = null;
        mode = PipelineMode.RECORDING;
        requestEncoderKeyframe();
        return true;
    }

    @Override
    public synchronized boolean finishRecordingAndReplay() {
        KeyframeRingBuffer currentHistory = history;
        MediaFormat currentFormat = encodedTrackFormat;
        if (!running.get() || currentHistory == null || currentFormat == null
                || mode != PipelineMode.RECORDING) {
            return false;
        }

        // Stop accepting camera frames before taking the immutable recording snapshot.
        mode = PipelineMode.REPLAYING;
        List<EncodedAccessUnit> recorded = currentHistory.snapshot();
        int firstKeyframe = firstKeyframeIndex(recorded);
        if (firstKeyframe < 0 || recorded.size() - firstKeyframe < 2) {
            mode = PipelineMode.RECORDING;
            return false;
        }
        List<EncodedAccessUnit> playable = recorded.subList(firstKeyframe, recorded.size());
        frozenReplay = new FrozenReplay(
                recorded,
                playable,
                copyTrackFormat(currentFormat),
                orientationHint
        );

        firstFrameRendered.set(false);
        replayCompletionDelivered.set(false);
        delayMs = 0;
        long generation = replayGeneration.incrementAndGet();
        queueReplayPass(playable, generation);
        return true;
    }

    @Override
    public synchronized void resumePreview() {
        if (!running.get()) {
            return;
        }
        mode = PipelineMode.PREVIEW;
        replayGeneration.incrementAndGet();
        delayMs = 0;
        replayEndPresentationTimeUs = Long.MIN_VALUE;
        playbackQueue.clear();
        captureTimeByPts.clear();
        if (history != null) {
            history.clear();
        }
        firstFrameRendered.set(false);
        replayCompletionDelivered.set(false);
        decoderFlushRequested.set(true);
        waitingForKeyframe.set(true);
        requestEncoderKeyframe();
    }

    @Override
    public PipelineStats snapshotStats() {
        KeyframeRingBuffer currentHistory = history;
        SessionConfig currentConfig = activeConfig;
        return new PipelineStats(
                encodedFrames.get(),
                renderedFrames.get(),
                droppedFrames.get(),
                currentHistory == null ? 0 : currentHistory.bytes(),
                effectiveDelayMs.get(),
                currentConfig == null ? 0 : currentConfig.width,
                currentConfig == null ? 0 : currentConfig.height,
                currentConfig == null ? 0 : currentConfig.fps
        );
    }

    @Override
    public void save(long beforeMs, long afterMs, com.leonardos.replaycoach.core.ClipExporter.Callback callback) {
        KeyframeRingBuffer currentHistory = history;
        MediaFormat currentFormat = encodedTrackFormat;
        if (!running.get() || currentHistory == null || currentFormat == null) {
            callback.onFailure("Il buffer video non è ancora pronto.");
            return;
        }
        if (beforeMs <= 0) {
            callback.onFailure("La durata del clip non è valida.");
            return;
        }
        List<EncodedAccessUnit> snapshot = currentHistory.snapshotLast(beforeMs * 1_000L);
        clipExporter.export(snapshot, currentFormat, orientationHint, callback);
    }

    @Override
    public void saveFrozenReplay(com.leonardos.replaycoach.core.ClipExporter.Callback callback) {
        FrozenReplay replay = frozenReplay;
        if (replay == null) {
            callback.onFailure("Non c'è alcun replay da salvare.");
            return;
        }
        clipExporter.export(replay.samples, replay.trackFormat, replay.orientationHint, callback);
    }

    @Override
    public void discardFrozenReplay() {
        frozenReplay = null;
    }

    private void requestEncoderKeyframe() {
        synchronized (codecLock) {
            if (encoder == null) {
                return;
            }
            try {
                Bundle parameters = new Bundle();
                parameters.putInt(MediaCodec.PARAMETER_KEY_REQUEST_SYNC_FRAME, 0);
                encoder.setParameters(parameters);
            } catch (IllegalStateException ignored) {
                // Encoder can be stopping while the UI changes phase.
            }
        }
    }

    private static int firstKeyframeIndex(List<EncodedAccessUnit> units) {
        for (int index = 0; index < units.size(); index++) {
            if (units.get(index).isKeyFrame()) {
                return index;
            }
        }
        return -1;
    }

    @Override
    public synchronized void stop() {
        if (!running.getAndSet(false)) {
            return;
        }
        replayGeneration.incrementAndGet();

        CameraCaptureSession session = captureSession;
        captureSession = null;
        if (session != null) {
            try {
                session.stopRepeating();
                session.abortCaptures();
            } catch (CameraAccessException | IllegalStateException ignored) {
                // Resource shutdown is best effort.
            }
            session.close();
        }

        CameraDevice camera = cameraDevice;
        cameraDevice = null;
        if (camera != null) {
            camera.close();
        }

        joinWorker(encoderDrainThread);
        joinWorker(decoderFeedThread);
        encoderDrainThread = null;
        decoderFeedThread = null;

        synchronized (codecLock) {
            releaseCodec(decoder);
            decoder = null;
            releaseCodec(encoder);
            encoder = null;
        }

        Surface input = encoderInputSurface;
        encoderInputSurface = null;
        if (input != null) {
            input.release();
        }

        HandlerThread thread = cameraThread;
        cameraThread = null;
        cameraHandler = null;
        if (thread != null) {
            thread.quitSafely();
        }

        playbackQueue.clear();
        captureTimeByPts.clear();
        if (history != null) {
            history.clear();
        }
        outputSurface = null;
        encodedTrackFormat = null;
        activeConfig = null;
    }

    private void createEncoder(SessionConfig config) throws IOException {
        MediaFormat format = MediaFormat.createVideoFormat(MIME, config.width, config.height);
        format.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface);
        format.setInteger(MediaFormat.KEY_BIT_RATE, config.bitrate);
        format.setInteger(MediaFormat.KEY_FRAME_RATE, config.fps);
        format.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1);

        String encoderName = new MediaCodecList(MediaCodecList.REGULAR_CODECS)
                .findEncoderForFormat(format);
        if (encoderName == null) {
            throw new IOException("Nessun encoder H.264 accetta il profilo selezionato.");
        }
        MediaCodec created = MediaCodec.createByCodecName(encoderName);
        try {
            MediaCodecInfo.EncoderCapabilities encoderCapabilities = created
                    .getCodecInfo()
                    .getCapabilitiesForType(MIME)
                    .getEncoderCapabilities();
            if (encoderCapabilities.isBitrateModeSupported(
                    MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_VBR)) {
                format.setInteger(
                        MediaFormat.KEY_BITRATE_MODE,
                        MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_VBR
                );
            } else if (encoderCapabilities.isBitrateModeSupported(
                    MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_CBR)) {
                format.setInteger(
                        MediaFormat.KEY_BITRATE_MODE,
                        MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_CBR
                );
            }
            created.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
            encoderInputSurface = created.createInputSurface();
            created.start();
            encoder = created;
        } catch (RuntimeException | Error error) {
            created.release();
            throw error;
        }
    }

    private void startWorkerThreads() {
        encoderDrainThread = new Thread(this::drainEncoderLoop, "replay-encoder-drain");
        decoderFeedThread = new Thread(this::feedDecoderLoop, "replay-decoder-feed");
        encoderDrainThread.start();
        decoderFeedThread.start();
    }

    @SuppressLint("MissingPermission")
    private void openCamera(CameraManager manager, String cameraId, SessionConfig config)
            throws CameraAccessException {
        cameraThread = new HandlerThread("replay-camera");
        cameraThread.start();
        cameraHandler = new Handler(cameraThread.getLooper());

        manager.openCamera(cameraId, new CameraDevice.StateCallback() {
            @Override
            public void onOpened(CameraDevice camera) {
                if (!running.get()) {
                    camera.close();
                    return;
                }
                cameraDevice = camera;
                createCaptureSession(camera, config);
            }

            @Override
            public void onDisconnected(CameraDevice camera) {
                camera.close();
                if (running.get()) {
                    fail("La camera è stata scollegata", null);
                }
            }

            @Override
            public void onError(CameraDevice camera, int error) {
                camera.close();
                if (running.get()) {
                    fail("Errore camera (codice " + error + ")", null);
                }
            }
        }, cameraHandler);
    }

    private String selectCamera(CameraManager manager, String requestedCameraId) throws CameraAccessException {
        if (requestedCameraId != null) {
            for (String id : manager.getCameraIdList()) {
                if (requestedCameraId.equals(id)) {
                    return id;
                }
            }
            throw new IllegalStateException("La fotocamera selezionata non è più disponibile.");
        }
        String fallback = null;
        for (String id : manager.getCameraIdList()) {
            if (fallback == null) {
                fallback = id;
            }
            Integer facing = manager.getCameraCharacteristics(id).get(CameraCharacteristics.LENS_FACING);
            if (facing != null && facing == CameraCharacteristics.LENS_FACING_BACK) {
                return id;
            }
        }
        if (fallback == null) {
            throw new IllegalStateException("No camera available");
        }
        return fallback;
    }

    private SessionConfig selectVideoProfile(
            CameraManager manager,
            String cameraId,
            long requestedDelayMs
    ) throws CameraAccessException {
        CameraCharacteristics characteristics = manager.getCameraCharacteristics(cameraId);
        StreamConfigurationMap streamMap = characteristics.get(
                CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP
        );
        Size[] cameraSizes = streamMap == null ? null : streamMap.getOutputSizes(MediaCodec.class);
        if (cameraSizes == null || cameraSizes.length == 0) {
            throw new IllegalStateException("La camera non espone profili per la registrazione H.264.");
        }
        return VideoProfileSelector.select(
                requestedDelayMs,
                (width, height, fps, bitrate) -> supportsCameraSize(cameraSizes, width, height)
                        && supportsEncoderProfile(width, height, fps, bitrate)
        );
    }

    private static boolean supportsCameraSize(Size[] sizes, int width, int height) {
        for (Size size : sizes) {
            if (size.getWidth() == width && size.getHeight() == height) {
                return true;
            }
        }
        return false;
    }

    private static boolean supportsEncoderProfile(int width, int height, int fps, int bitrate) {
        MediaFormat format = MediaFormat.createVideoFormat(MIME, width, height);
        format.setInteger(
                MediaFormat.KEY_COLOR_FORMAT,
                MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface
        );
        format.setInteger(MediaFormat.KEY_FRAME_RATE, fps);
        format.setInteger(MediaFormat.KEY_BIT_RATE, bitrate);
        return new MediaCodecList(MediaCodecList.REGULAR_CODECS)
                .findEncoderForFormat(format) != null;
    }

    private void createCaptureSession(CameraDevice camera, SessionConfig config) {
        try {
            Surface input = encoderInputSurface;
            if (input == null) {
                throw new IllegalStateException("Encoder input surface is missing");
            }
            camera.createCaptureSession(Collections.singletonList(input), new CameraCaptureSession.StateCallback() {
                @Override
                public void onConfigured(CameraCaptureSession session) {
                    if (!running.get()) {
                        session.close();
                        return;
                    }
                    captureSession = session;
                    try {
                        CaptureRequest.Builder request = camera.createCaptureRequest(CameraDevice.TEMPLATE_RECORD);
                        request.addTarget(input);
                        request.set(CaptureRequest.CONTROL_MODE, CaptureRequest.CONTROL_MODE_AUTO);
                        Range<Integer> fpsRange = selectFpsRange(camera, config.fps);
                        if (fpsRange != null) {
                            request.set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, fpsRange);
                        }
                        session.setRepeatingRequest(request.build(), null, cameraHandler);
                        Listener callback = listener;
                        if (callback != null) {
                            callback.onStateChanged(SessionState.BUFFERING);
                        }
                    } catch (CameraAccessException error) {
                        fail("Impossibile iniziare l'acquisizione", error);
                    }
                }

                @Override
                public void onConfigureFailed(CameraCaptureSession session) {
                    session.close();
                    fail("Il dispositivo non supporta il profilo video selezionato", null);
                }
            }, cameraHandler);
        } catch (CameraAccessException error) {
            fail("Impossibile configurare la sessione camera", error);
        }
    }

    private Range<Integer> selectFpsRange(CameraDevice camera, int targetFps)
            throws CameraAccessException {
        CameraManager manager = (CameraManager) context.getSystemService(Context.CAMERA_SERVICE);
        Range<Integer>[] ranges = manager.getCameraCharacteristics(camera.getId()).get(
                CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES
        );
        if (ranges == null) {
            return null;
        }
        Range<Integer> best = null;
        int bestScore = Integer.MAX_VALUE;
        for (Range<Integer> range : ranges) {
            if (!range.contains(targetFps)) {
                continue;
            }
            int score = (range.getUpper() - range.getLower()) * 10
                    + Math.abs(range.getUpper() - targetFps);
            if (score < bestScore) {
                best = range;
                bestScore = score;
            }
        }
        return best;
    }

    private void drainEncoderLoop() {
        MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
        try {
            while (running.get()) {
                MediaCodec currentEncoder = encoder;
                if (currentEncoder == null) {
                    break;
                }
                int index = currentEncoder.dequeueOutputBuffer(info, DEQUEUE_TIMEOUT_US);
                if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    MediaFormat outputFormat = currentEncoder.getOutputFormat();
                    encodedTrackFormat = outputFormat;
                    createDecoder(createDecoderFormat(outputFormat));
                    continue;
                }
                if (index < 0) {
                    continue;
                }

                ByteBuffer buffer = currentEncoder.getOutputBuffer(index);
                if (buffer != null && info.size > 0) {
                    buffer.position(info.offset);
                    buffer.limit(info.offset + info.size);
                    byte[] bytes = new byte[info.size];
                    buffer.get(bytes);
                    EncodedAccessUnit unit = new EncodedAccessUnit(
                            sequence.incrementAndGet(),
                            monotonicUs(),
                            info.presentationTimeUs,
                            info.flags,
                            bytes
                    );
                    if (!unit.isCodecConfig()) {
                        encodedFrames.incrementAndGet();
                        PipelineMode currentMode = mode;
                        if (currentMode == PipelineMode.RECORDING) {
                            history.append(unit);
                        }
                        if (currentMode == PipelineMode.PREVIEW
                                || currentMode == PipelineMode.RECORDING) {
                            if (!playbackQueue.offer(unit)) {
                                droppedFrames.incrementAndGet();
                            }
                        }
                    }
                }
                currentEncoder.releaseOutputBuffer(index, false);
            }
        } catch (Throwable error) {
            if (running.get()) {
                fail("Errore nella pipeline video", error);
            }
        }
    }

    private void createDecoder(MediaFormat encoderOutputFormat) throws IOException {
        Throwable lastFailure = null;
        for (int attempt = 1; attempt <= MAX_DECODER_START_ATTEMPTS; attempt++) {
            try {
                createDecoderOnce(encoderOutputFormat);
                return;
            } catch (IOException | RuntimeException error) {
                lastFailure = error;
                if (!running.get() || attempt == MAX_DECODER_START_ATTEMPTS) {
                    break;
                }
                Log.w(TAG, "Avvio decoder fallito, nuovo tentativo " + (attempt + 1), error);
                SystemClock.sleep(DECODER_RETRY_DELAY_MS);
            }
        }
        if (lastFailure instanceof IOException) {
            throw (IOException) lastFailure;
        }
        throw (RuntimeException) lastFailure;
    }

    private MediaFormat createDecoderFormat(MediaFormat encoderOutputFormat) {
        MediaFormat decoderFormat = MediaFormat.createVideoFormat(
                MIME,
                encoderOutputFormat.getInteger(MediaFormat.KEY_WIDTH),
                encoderOutputFormat.getInteger(MediaFormat.KEY_HEIGHT)
        );
        copyCodecSpecificData(encoderOutputFormat, decoderFormat, "csd-0");
        copyCodecSpecificData(encoderOutputFormat, decoderFormat, "csd-1");
        copyCodecSpecificData(encoderOutputFormat, decoderFormat, "csd-2");
        decoderFormat.setInteger(MediaFormat.KEY_ROTATION, orientationHint);
        return decoderFormat;
    }

    private static MediaFormat copyTrackFormat(MediaFormat source) {
        MediaFormat copy = MediaFormat.createVideoFormat(
                MIME,
                source.getInteger(MediaFormat.KEY_WIDTH),
                source.getInteger(MediaFormat.KEY_HEIGHT)
        );
        copyCodecSpecificData(source, copy, "csd-0");
        copyCodecSpecificData(source, copy, "csd-1");
        copyCodecSpecificData(source, copy, "csd-2");
        return copy;
    }

    private static void copyCodecSpecificData(
            MediaFormat source,
            MediaFormat destination,
            String key
    ) {
        if (!source.containsKey(key)) {
            return;
        }
        ByteBuffer data = source.getByteBuffer(key);
        if (data != null) {
            ByteBuffer duplicate = data.duplicate();
            byte[] bytes = new byte[duplicate.remaining()];
            duplicate.get(bytes);
            destination.setByteBuffer(key, ByteBuffer.wrap(bytes));
        }
    }

    private static final class FrozenReplay {
        final List<EncodedAccessUnit> samples;
        final List<EncodedAccessUnit> playableSamples;
        final MediaFormat trackFormat;
        final int orientationHint;

        FrozenReplay(
                List<EncodedAccessUnit> samples,
                List<EncodedAccessUnit> playableSamples,
                MediaFormat trackFormat,
                int orientationHint
        ) {
            this.samples = samples;
            this.playableSamples = playableSamples;
            this.trackFormat = trackFormat;
            this.orientationHint = orientationHint;
        }
    }

    private enum PipelineMode {
        PREVIEW,
        RECORDING,
        REPLAYING,
        REVIEW
    }

    private void createDecoderOnce(MediaFormat encoderOutputFormat) throws IOException {
        synchronized (codecLock) {
            if (!running.get() || decoder != null) {
                return;
            }
            MediaCodec created = MediaCodec.createDecoderByType(MIME);
            try {
                created.configure(encoderOutputFormat, outputSurface, null, 0);
                created.start();
                decoder = created;
            } catch (RuntimeException | Error error) {
                created.release();
                throw error;
            }
        }
    }

    private void feedDecoderLoop() {
        MediaCodec.BufferInfo outputInfo = new MediaCodec.BufferInfo();
        EncodedAccessUnit pending = null;
        try {
            while (running.get()) {
                MediaCodec currentDecoder = decoder;
                if (currentDecoder == null) {
                    SystemClock.sleep(5);
                    continue;
                }

                if (decoderFlushRequested.compareAndSet(true, false)) {
                    synchronized (codecLock) {
                        if (decoder != null) {
                            decoder.flush();
                        }
                    }
                    pending = null;
                    continue;
                }

                if (pending == null) {
                    pending = playbackQueue.poll(20, TimeUnit.MILLISECONDS);
                    if (pending != null && waitingForKeyframe.get()) {
                        if (pending.isKeyFrame()) {
                            waitingForKeyframe.set(false);
                        } else {
                            droppedFrames.incrementAndGet();
                            pending = null;
                        }
                    }
                    drainDecoder(currentDecoder, outputInfo);
                    continue;
                }

                long remainingUs = pending.captureTimeUs + delayMs * 1_000L - monotonicUs();
                if (remainingUs > 0) {
                    SystemClock.sleep(Math.min(10, Math.max(1, remainingUs / 1_000L)));
                    drainDecoder(currentDecoder, outputInfo);
                    continue;
                }

                int inputIndex = currentDecoder.dequeueInputBuffer(DEQUEUE_TIMEOUT_US);
                if (inputIndex >= 0) {
                    ByteBuffer input = currentDecoder.getInputBuffer(inputIndex);
                    if (input == null || input.capacity() < pending.data.length) {
                        droppedFrames.incrementAndGet();
                    } else {
                        input.clear();
                        input.put(pending.data);
                        captureTimeByPts.put(pending.presentationTimeUs, pending.captureTimeUs);
                        currentDecoder.queueInputBuffer(
                                inputIndex,
                                0,
                                pending.data.length,
                                pending.presentationTimeUs,
                                pending.flags
                        );
                    }
                    pending = null;
                }
                drainDecoder(currentDecoder, outputInfo);
            }
        } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
        } catch (Throwable error) {
            if (running.get()) {
                fail("Errore durante il replay ritardato", error);
            }
        }
    }

    private void drainDecoder(MediaCodec currentDecoder, MediaCodec.BufferInfo outputInfo) {
        while (running.get()) {
            int outputIndex = currentDecoder.dequeueOutputBuffer(outputInfo, 0);
            if (outputIndex < 0) {
                return;
            }
            currentDecoder.releaseOutputBuffer(outputIndex, true);
            renderedFrames.incrementAndGet();
            Long captureUs = captureTimeByPts.remove(outputInfo.presentationTimeUs);
            if (captureUs != null) {
                effectiveDelayMs.set(Math.max(0, (monotonicUs() - captureUs) / 1_000L));
            }
            if (firstFrameRendered.compareAndSet(false, true)) {
                Listener callback = listener;
                if (callback != null) {
                    callback.onStateChanged(mode == PipelineMode.REPLAYING
                            ? SessionState.REPLAYING
                            : mode == PipelineMode.RECORDING
                            ? SessionState.RECORDING
                            : SessionState.PREVIEW);
                }
            }
        }
    }

    private void completeRecordedReplay(long generation) {
        Listener callback = null;
        synchronized (this) {
            if (!running.get() || generation != replayGeneration.get()
                    || (mode != PipelineMode.REPLAYING && mode != PipelineMode.REVIEW)) {
                return;
            }
            if (replayCompletionDelivered.compareAndSet(false, true)) {
                mode = PipelineMode.REVIEW;
                callback = listener;
            }
            FrozenReplay replay = frozenReplay;
            if (replay != null) {
                queueReplayPass(replay.playableSamples, generation);
            }
        }
        if (callback != null) {
            callback.onStateChanged(SessionState.REVIEW_READY);
        }
    }

    /** Queues one real-time pass. Completion schedules the next pass until save/discard. */
    private void queueReplayPass(List<EncodedAccessUnit> playable, long generation) {
        if (playable.isEmpty()) {
            return;
        }
        playbackQueue.clear();
        captureTimeByPts.clear();
        decoderFlushRequested.set(true);
        waitingForKeyframe.set(false);

        long replayStartedUs = monotonicUs() + 80_000L;
        long firstPtsUs = playable.get(0).presentationTimeUs;
        for (EncodedAccessUnit unit : playable) {
            long scheduledUs = replayStartedUs + Math.max(0, unit.presentationTimeUs - firstPtsUs);
            EncodedAccessUnit replayUnit = new EncodedAccessUnit(
                    unit.sequence,
                    scheduledUs,
                    unit.presentationTimeUs,
                    unit.flags,
                    unit.data
            );
            if (!playbackQueue.offer(replayUnit)) {
                droppedFrames.incrementAndGet();
            }
        }

        replayEndPresentationTimeUs = playable.get(playable.size() - 1).presentationTimeUs;
        long replayDurationMs = Math.max(
                1L,
                (replayEndPresentationTimeUs - firstPtsUs) / 1_000L
        );
        Handler completionHandler = cameraHandler;
        if (completionHandler != null) {
            completionHandler.postDelayed(
                    () -> completeRecordedReplay(generation),
                    replayDurationMs + 350L
            );
        }
    }

    private void fail(String message, Throwable error) {
        if (!failureDelivered.compareAndSet(false, true)) {
            return;
        }
        Log.e(TAG, message, error);
        Listener callback = listener;
        if (callback != null) {
            callback.onError(message, error);
        }
    }

    private void resetStats() {
        sequence.set(0);
        encodedFrames.set(0);
        renderedFrames.set(0);
        droppedFrames.set(0);
        effectiveDelayMs.set(0);
        firstFrameRendered.set(false);
        decoderFlushRequested.set(false);
        waitingForKeyframe.set(false);
        failureDelivered.set(false);
        replayCompletionDelivered.set(false);
        playbackQueue.clear();
        captureTimeByPts.clear();
        encodedTrackFormat = null;
        replayEndPresentationTimeUs = Long.MIN_VALUE;
    }

    @SuppressWarnings("deprecation")
    private int calculateOrientationHint(CameraManager manager, String cameraId)
            throws CameraAccessException {
        CameraCharacteristics characteristics = manager.getCameraCharacteristics(cameraId);
        Integer sensorOrientation = characteristics.get(CameraCharacteristics.SENSOR_ORIENTATION);
        Integer facing = characteristics.get(CameraCharacteristics.LENS_FACING);
        WindowManager windowManager = (WindowManager) context.getSystemService(Context.WINDOW_SERVICE);
        Display display = windowManager.getDefaultDisplay();
        int rotationDegrees;
        switch (display.getRotation()) {
            case Surface.ROTATION_90:
                rotationDegrees = 90;
                break;
            case Surface.ROTATION_180:
                rotationDegrees = 180;
                break;
            case Surface.ROTATION_270:
                rotationDegrees = 270;
                break;
            case Surface.ROTATION_0:
            default:
                rotationDegrees = 0;
                break;
        }
        int sensor = sensorOrientation == null ? 0 : sensorOrientation;
        if (facing != null && facing == CameraCharacteristics.LENS_FACING_FRONT) {
            int result = (sensor + rotationDegrees) % 360;
            return (360 - result) % 360;
        }
        return (sensor - rotationDegrees + 360) % 360;
    }

    private static long monotonicUs() {
        return SystemClock.elapsedRealtimeNanos() / 1_000L;
    }

    private static void releaseCodec(MediaCodec codec) {
        if (codec == null) {
            return;
        }
        try {
            codec.stop();
        } catch (IllegalStateException ignored) {
            // Codec might never have reached started state.
        }
        codec.release();
    }

    private static void joinWorker(Thread worker) {
        if (worker == null || worker == Thread.currentThread()) {
            return;
        }
        worker.interrupt();
        try {
            worker.join(750);
        } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
        }
    }
}
