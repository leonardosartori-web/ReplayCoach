package com.leonardos.replaycoach.storage;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.Environment;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;

/** Minimal read-only provider for clips stored in app-specific storage on Android 8/9. */
public final class ReplayClipProvider extends ContentProvider {
    private static final String PATH_CLIP = "clip";

    public static Uri uriFor(Context context, File file) {
        return new Uri.Builder()
                .scheme("content")
                .authority(context.getPackageName() + ".clips")
                .appendPath(PATH_CLIP)
                .appendPath(file.getName())
                .build();
    }

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public String getType(Uri uri) {
        return "video/mp4";
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        if (!"r".equals(mode)) {
            throw new FileNotFoundException("Replay clips are read-only");
        }
        File file = resolve(uri);
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override
    public Cursor query(
            Uri uri,
            String[] projection,
            String selection,
            String[] selectionArgs,
            String sortOrder
    ) {
        File file;
        try {
            file = resolve(uri);
        } catch (FileNotFoundException error) {
            return new MatrixCursor(projection == null
                    ? new String[] {OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE}
                    : projection);
        }

        String[] columns = projection == null
                ? new String[] {OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE}
                : projection;
        MatrixCursor cursor = new MatrixCursor(columns, 1);
        MatrixCursor.RowBuilder row = cursor.newRow();
        for (String column : columns) {
            if (OpenableColumns.DISPLAY_NAME.equals(column)) {
                row.add(file.getName());
            } else if (OpenableColumns.SIZE.equals(column)) {
                row.add(file.length());
            } else {
                row.add(null);
            }
        }
        return cursor;
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        throw new UnsupportedOperationException("Read-only provider");
    }

    @Override
    public int delete(Uri uri, String selection, String[] selectionArgs) {
        return 0;
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
        return 0;
    }

    private File resolve(Uri uri) throws FileNotFoundException {
        Context context = getContext();
        if (context == null
                || uri.getPathSegments().size() != 2
                || !PATH_CLIP.equals(uri.getPathSegments().get(0))) {
            throw new FileNotFoundException("Invalid clip URI");
        }
        String fileName = uri.getLastPathSegment();
        if (fileName == null || !fileName.endsWith(".mp4")) {
            throw new FileNotFoundException("Invalid clip name");
        }

        File externalMovies = context.getExternalFilesDir(Environment.DIRECTORY_MOVIES);
        if (externalMovies != null) {
            File external = safeChild(new File(externalMovies, "ReplayCoach"), fileName);
            if (external.isFile()) {
                return external;
            }
        }
        File internal = safeChild(new File(context.getFilesDir(), "ReplayCoach"), fileName);
        if (internal.isFile()) {
            return internal;
        }
        throw new FileNotFoundException("Clip not found");
    }

    private static File safeChild(File directory, String name) throws FileNotFoundException {
        try {
            String base = directory.getCanonicalPath() + File.separator;
            File candidate = new File(directory, name).getCanonicalFile();
            if (!candidate.getPath().startsWith(base)) {
                throw new FileNotFoundException("Invalid clip path");
            }
            return candidate;
        } catch (IOException error) {
            throw new FileNotFoundException("Cannot resolve clip path");
        }
    }
}
