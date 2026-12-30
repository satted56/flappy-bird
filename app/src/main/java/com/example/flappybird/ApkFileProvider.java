package com.example.flappybird;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;

import java.io.File;
import java.io.FileNotFoundException;

/**
 * Minimal file provider used to hand a downloaded update APK to the system
 * package installer without requiring external libraries.
 */
public final class ApkFileProvider extends ContentProvider {
    static final String AUTHORITY = "com.example.flappybird.apkprovider";
    static final String UPDATE_DIR = "updates";

    static File updateDir(Context context) {
        return new File(context.getCacheDir(), UPDATE_DIR);
    }

    static Uri uriForFile(File file) {
        return new Uri.Builder()
                .scheme("content")
                .authority(AUTHORITY)
                .appendPath(file.getName())
                .build();
    }

    private File resolveFile(Uri uri) throws FileNotFoundException {
        String name = uri.getLastPathSegment();
        if (name == null || name.isEmpty() || name.contains("/") || name.contains("\\")
                || name.equals(".") || name.equals("..")) {
            throw new FileNotFoundException("Invalid update file");
        }
        Context context = getContext();
        if (context == null) throw new FileNotFoundException("No context");
        File dir = updateDir(context);
        File file;
        try {
            file = new File(dir, name).getCanonicalFile();
            String base = dir.getCanonicalPath() + File.separator;
            if (!file.getPath().startsWith(base)) {
                throw new FileNotFoundException("Invalid update file");
            }
        } catch (java.io.IOException e) {
            throw new FileNotFoundException("Invalid update file");
        }
        if (!file.isFile()) throw new FileNotFoundException("Update file missing");
        return file;
    }

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public String getType(Uri uri) {
        return "application/vnd.android.package-archive";
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection,
                        String[] selectionArgs, String sortOrder) {
        File file;
        try {
            file = resolveFile(uri);
        } catch (FileNotFoundException e) {
            return null;
        }
        String[] columns = projection != null ? projection
                : new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE};
        MatrixCursor cursor = new MatrixCursor(columns, 1);
        Object[] values = new Object[columns.length];
        for (int i = 0; i < columns.length; i++) {
            String column = columns[i];
            if (OpenableColumns.DISPLAY_NAME.equals(column)) {
                values[i] = file.getName();
            } else if (OpenableColumns.SIZE.equals(column)) {
                values[i] = file.length();
            }
        }
        cursor.addRow(values);
        return cursor;
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        if (!"r".equals(mode)) throw new FileNotFoundException("Read-only provider");
        File file = resolveFile(uri);
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        throw new UnsupportedOperationException("Not supported");
    }

    @Override
    public int delete(Uri uri, String selection, String[] selectionArgs) {
        throw new UnsupportedOperationException("Not supported");
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
        throw new UnsupportedOperationException("Not supported");
    }
}
