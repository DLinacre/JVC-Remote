package com.umote.remote;

import android.os.Handler;
import android.os.Looper;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/**
 * Sideload update checker.
 *
 * The app is not distributed through the Play Store, so there is no store to
 * notify users about new builds. Instead, on every launch we fetch the tiny
 * {@code version.json} attached to the repository's latest GitHub release and
 * compare its {@code version_code} against this build's
 * {@code BuildConfig.VERSION_CODE}. Using the latest-release asset means the
 * check does not depend on the state of the main branch.
 *
 * The check is fire-and-forget: it never blocks the UI, fails silently when
 * the phone is offline, and never nags twice about the same version.
 */
final class UpdateChecker {

    private UpdateChecker() {}

    /** Where the phone looks for "is there a newer build?". */
    static final String VERSION_URL =
            "https://github.com/DLinacre/u-mote/releases/latest/download/version.json";

    /** Public install page (big button, shows changelog). */
    static final String PAGE_URL = "https://u-mote.vercel.app";

    /** Fallback direct APK link if the JSON doesn't carry one. */
    static final String APK_FALLBACK_URL =
            "https://github.com/DLinacre/u-mote/releases/latest/download/U-Mote.apk";

    static final int STATUS_AVAILABLE = 1;
    static final int STATUS_UP_TO_DATE = 2;
    static final int STATUS_ERROR = 3;

    interface Callback {
        /** Called on the main thread. {@code info} is only non-null for STATUS_AVAILABLE. */
        void onResult(int status, Info info);
    }

    static final class Info {
        final int versionCode;
        final String versionName;
        final String downloadUrl;
        final String notes;
        /** SHA-256 of the published APK, or "" when the release did not publish one. */
        final String sha256;

        Info(int versionCode, String versionName, String downloadUrl, String notes) {
            this(versionCode, versionName, downloadUrl, notes, "");
        }

        Info(int versionCode, String versionName, String downloadUrl, String notes, String sha256) {
            this.versionCode = versionCode;
            this.versionName = versionName;
            this.downloadUrl = downloadUrl;
            this.notes = notes;
            this.sha256 = sha256 == null ? "" : sha256;
        }

        boolean hasPublishedDigest() {
            return UpdateIntegrity.looksLikeSha256(sha256);
        }
    }

    /**
     * Fetch release metadata on a background thread.
     *
     * @param currentCode   this build's version code
     * @param callback      always invoked on the main thread (unless the process dies first)
     */
    static void check(final int currentCode, final Callback callback) {
        final Handler ui = new Handler(Looper.getMainLooper());
        Thread t = new Thread(() -> {
            HttpURLConnection conn = null;
            try {
                URL url = new URL(VERSION_URL + "?t=" + System.currentTimeMillis());
                conn = (HttpURLConnection) url.openConnection();
                conn.setConnectTimeout(4000);
                conn.setReadTimeout(4000);
                conn.setInstanceFollowRedirects(true);
                conn.setRequestProperty("Accept", "application/json");
                conn.setRequestProperty("User-Agent", "U-Mote/" + currentCode);
                int code = conn.getResponseCode();
                if (code != HttpURLConnection.HTTP_OK) {
                    post(ui, callback, STATUS_ERROR, null);
                    return;
                }
                byte[] body = readAll(conn.getInputStream());
                JSONObject o = new JSONObject(new String(body, "UTF-8"));
                int remoteCode = o.optInt("version_code", 0);
                String remoteName = o.optString("version_name", "");
                String download = o.optString("download_url", APK_FALLBACK_URL);
                if (download.isEmpty()) {
                    download = APK_FALLBACK_URL;
                }
                String notes = o.optString("notes", "");
                String sha256 = UpdateIntegrity.normalize(o.optString("apk_sha256", ""));

                if (remoteCode > currentCode) {
                    post(ui, callback, STATUS_AVAILABLE,
                            new Info(remoteCode, remoteName, download, notes, sha256));
                } else {
                    post(ui, callback, STATUS_UP_TO_DATE, null);
                }
            } catch (Exception e) {
                post(ui, callback, STATUS_ERROR, null);
            } finally {
                try {
                    if (conn != null) {
                        conn.disconnect();
                    }
                } catch (Exception ignored) {
                    // best effort
                }
            }
        }, "update-check");
        t.setDaemon(true);
        t.start();
    }

    private static void post(Handler ui, Callback callback, int status, Info info) {
        ui.post(() -> callback.onResult(status, info));
    }

    /** version.json is a few hundred bytes; anything larger is not our metadata. */
    private static final int MAX_METADATA_BYTES = 64 * 1024;

    private static byte[] readAll(InputStream in) throws java.io.IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8 * 1024];
        int n;
        while ((n = in.read(buf)) != -1) {
            if (out.size() + n > MAX_METADATA_BYTES) {
                throw new java.io.IOException(
                        "version.json exceeds " + MAX_METADATA_BYTES + " bytes");
            }
            out.write(buf, 0, n);
        }
        return out.toByteArray();
    }
}
