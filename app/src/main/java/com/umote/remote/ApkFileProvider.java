package com.umote.remote;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;

import java.io.File;
import java.io.FileNotFoundException;

/**
 * Lightweight zero-dependency ContentProvider that serves the privately staged
 * in-app update APK ({@code getCacheDir()/updates/U-Mote-update.apk}) to the
 * Android system PackageInstaller without ever cluttering the user's public
 * Downloads folder.
 */
public final class ApkFileProvider extends ContentProvider {

    public static final String AUTHORITY = "com.umote.remote.apkprovider";
    public static final String STAGED_APK_NAME = "U-Mote-update.apk";
    private static final String MIME_APK = "application/vnd.android.package-archive";

    public static File stagedApkFile(android.content.Context context) {
        File dir = new File(context.getCacheDir(), "updates");
        if (!dir.exists()) {
            //noinspection ResultOfMethodCallIgnored
            dir.mkdirs();
        }
        return new File(dir, STAGED_APK_NAME);
    }

    public static Uri contentUriForStagedApk() {
        return new Uri.Builder()
                .scheme("content")
                .authority(AUTHORITY)
                .appendPath(STAGED_APK_NAME)
                .build();
    }

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public String getType(Uri uri) {
        return MIME_APK;
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection,
                        String[] selectionArgs, String sortOrder) {
        android.content.Context ctx = getContext();
        File file = ctx != null ? stagedApkFile(ctx) : null;
        String[] cols = projection != null
                ? projection
                : new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE};
        MatrixCursor cursor = new MatrixCursor(cols, 1);
        Object[] row = new Object[cols.length];
        for (int i = 0; i < cols.length; i++) {
            if (OpenableColumns.DISPLAY_NAME.equals(cols[i])) {
                row[i] = STAGED_APK_NAME;
            } else if (OpenableColumns.SIZE.equals(cols[i])) {
                row[i] = (file != null && file.isFile()) ? file.length() : 0L;
            } else {
                row[i] = null;
            }
        }
        cursor.addRow(row);
        return cursor;
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        android.content.Context ctx = getContext();
        if (ctx == null) {
            throw new FileNotFoundException("No context available");
        }
        File file = stagedApkFile(ctx);
        if (!file.isFile()) {
            throw new FileNotFoundException("Staged update APK not found");
        }
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        throw new UnsupportedOperationException("Read-only provider");
    }

    @Override
    public int delete(Uri uri, String selection, String[] selectionArgs) {
        throw new UnsupportedOperationException("Read-only provider");
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
        throw new UnsupportedOperationException("Read-only provider");
    }
}
