package com.leonardos.replaycoach.media;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.media.MediaCodec;
import android.media.MediaFormat;
import android.media.MediaMuxer;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.ParcelFileDescriptor;
import android.provider.MediaStore;

import com.leonardos.replaycoach.core.ClipExporter;
import com.leonardos.replaycoach.storage.ReplayClipProvider;

import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;

/** Writes an immutable, keyframe-aligned H.264 snapshot into an MP4 container. */
public final class Mp4ClipExporter {
    private static final String MIME_TYPE = "video/mp4";
    private static final String FILE_PREFIX = "ReplayCoach_";

    private final Context context;
    private final AtomicBoolean exportRunning = new AtomicBoolean(false);

    public Mp4ClipExporter(Context context) {
        this.context = context.getApplicationContext();
    }

    public void export(
            List<EncodedAccessUnit> units,
            MediaFormat trackFormat,
            int orientationHint,
            ClipExporter.Callback callback
    ) {
        if (!exportRunning.compareAndSet(false, true)) {
            callback.onFailure("È già in corso il salvataggio di un clip.");
            return;
        }
        new Thread(() -> {
            OutputTarget target = null;
            String savedUri = null;
            String failureMessage = null;
            try {
                List<EncodedAccessUnit> samples = requireDecodableSamples(units);
                target = createOutputTarget();
                writeMp4(target, samples, trackFormat, orientationHint);
                target.closeQuietly();
                target.publish();
                savedUri = target.uri.toString();
            } catch (Throwable error) {
                if (target != null) {
                    target.deleteQuietly();
                }
                failureMessage = error.getMessage() == null
                        ? "Impossibile salvare il clip."
                        : error.getMessage();
            } finally {
                if (target != null) {
                    target.closeQuietly();
                }
                exportRunning.set(false);
            }

            if (savedUri != null) {
                callback.onSaved(savedUri);
            } else {
                callback.onFailure(failureMessage == null
                        ? "Impossibile salvare il clip."
                        : failureMessage);
            }
        }, "replay-mp4-export").start();
    }

    private static List<EncodedAccessUnit> requireDecodableSamples(List<EncodedAccessUnit> units) {
        int firstKeyframe = -1;
        for (int i = 0; i < units.size(); i++) {
            if (units.get(i).isKeyFrame()) {
                firstKeyframe = i;
                break;
            }
        }
        if (firstKeyframe < 0 || units.size() - firstKeyframe < 2) {
            throw new IllegalStateException("Il buffer non contiene ancora un clip completo.");
        }
        return units.subList(firstKeyframe, units.size());
    }

    private OutputTarget createOutputTarget() throws IOException {
        String fileName = FILE_PREFIX
                + new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date())
                + ".mp4";
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ContentResolver resolver = context.getContentResolver();
            ContentValues values = new ContentValues();
            values.put(MediaStore.Video.Media.DISPLAY_NAME, fileName);
            values.put(MediaStore.Video.Media.MIME_TYPE, MIME_TYPE);
            values.put(
                    MediaStore.Video.Media.RELATIVE_PATH,
                    Environment.DIRECTORY_MOVIES + File.separator + "ReplayCoach"
            );
            values.put(MediaStore.Video.Media.IS_PENDING, 1);
            Uri uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values);
            if (uri == null) {
                throw new IOException("Impossibile creare il file nella raccolta video.");
            }
            ParcelFileDescriptor descriptor = resolver.openFileDescriptor(uri, "rw");
            if (descriptor == null) {
                resolver.delete(uri, null, null);
                throw new IOException("Impossibile aprire il nuovo clip.");
            }
            return OutputTarget.mediaStore(resolver, uri, descriptor);
        }

        File baseDirectory = context.getExternalFilesDir(Environment.DIRECTORY_MOVIES);
        if (baseDirectory == null) {
            baseDirectory = context.getFilesDir();
        }
        File directory = new File(baseDirectory, "ReplayCoach");
        if (!directory.exists() && !directory.mkdirs()) {
            throw new IOException("Impossibile creare la cartella dei clip.");
        }
        File file = new File(directory, fileName);
        Uri uri = ReplayClipProvider.uriFor(context, file);
        return OutputTarget.file(uri, file);
    }

    private static void writeMp4(
            OutputTarget target,
            List<EncodedAccessUnit> samples,
            MediaFormat trackFormat,
            int orientationHint
    ) throws IOException {
        MediaMuxer muxer = target.createMuxer();
        boolean started = false;
        try {
            int track = muxer.addTrack(trackFormat);
            if (orientationHint == 0 || orientationHint == 90
                    || orientationHint == 180 || orientationHint == 270) {
                muxer.setOrientationHint(orientationHint);
            }
            muxer.start();
            started = true;

            long basePtsUs = samples.get(0).presentationTimeUs;
            long previousPtsUs = -1;
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            for (EncodedAccessUnit unit : samples) {
                if (unit.isCodecConfig()
                        || (unit.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                    continue;
                }
                long ptsUs = Math.max(0, unit.presentationTimeUs - basePtsUs);
                if (ptsUs <= previousPtsUs) {
                    ptsUs = previousPtsUs + 1;
                }
                previousPtsUs = ptsUs;
                int muxerFlags = unit.isKeyFrame() ? MediaCodec.BUFFER_FLAG_KEY_FRAME : 0;
                info.set(0, unit.data.length, ptsUs, muxerFlags);
                muxer.writeSampleData(track, ByteBuffer.wrap(unit.data), info);
            }
        } finally {
            try {
                if (started) {
                    muxer.stop();
                }
            } finally {
                muxer.release();
            }
        }
    }

    private static final class OutputTarget {
        final Uri uri;
        final File file;
        final ContentResolver resolver;
        final ParcelFileDescriptor descriptor;
        boolean descriptorClosed;

        private OutputTarget(
                Uri uri,
                File file,
                ContentResolver resolver,
                ParcelFileDescriptor descriptor
        ) {
            this.uri = uri;
            this.file = file;
            this.resolver = resolver;
            this.descriptor = descriptor;
        }

        static OutputTarget mediaStore(
                ContentResolver resolver,
                Uri uri,
                ParcelFileDescriptor descriptor
        ) {
            return new OutputTarget(uri, null, resolver, descriptor);
        }

        static OutputTarget file(Uri uri, File file) {
            return new OutputTarget(uri, file, null, null);
        }

        MediaMuxer createMuxer() throws IOException {
            if (descriptor != null) {
                return new MediaMuxer(
                        descriptor.getFileDescriptor(),
                        MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4
                );
            }
            if (file == null) {
                throw new IOException("Destinazione clip non valida.");
            }
            return new MediaMuxer(
                    file.getAbsolutePath(),
                    MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4
            );
        }

        void publish() {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && resolver != null) {
                ContentValues values = new ContentValues();
                values.put(MediaStore.Video.Media.IS_PENDING, 0);
                resolver.update(uri, values, null, null);
            }
        }

        void deleteQuietly() {
            try {
                if (resolver != null) {
                    resolver.delete(uri, null, null);
                } else if (file != null && file.exists()) {
                    //noinspection ResultOfMethodCallIgnored
                    file.delete();
                }
            } catch (RuntimeException ignored) {
                // Preserve the original export error.
            }
        }

        void closeQuietly() {
            if (descriptor != null && !descriptorClosed) {
                try {
                    descriptor.close();
                } catch (IOException ignored) {
                    // Descriptor cleanup is best effort.
                } finally {
                    descriptorClosed = true;
                }
            }
        }
    }
}
