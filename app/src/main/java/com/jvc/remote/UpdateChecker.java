package com.jvc.remote;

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
 * notify users about new builds. Instead, on every launch we fetch a tiny
 * {@code version.json} from the public repository (hosted on GitHub's raw
 * CDN, reachable without services on the phone) and compare its
 * {@code version_code} against this build's {@code BuildConfig.VERSION_CODE}.
 *
 * The check is fire-and-forget: it never blocks the UI, fails silently when
 * the phone is offline, and never nags twice about the same version.
 */
final class UpdateChecker {

    private UpdateChecker() {}

    /** Where the phone looks for "is there a newer build?". */
    static final String VERSION_URL =
            "https://raw.githubusercontent.com/DLinacre/JVC-Remote/arena/392a4a00-jvc-remote/apk/version.json";

    /** Public install page (big button, shows changelog). */
    static final String PAGE_URL = "https://jvc-remote.vercel.app";

    /** Fallback direct APK link if the JSON doesn't carry one. */
    static final String APK_FALLBACK_URL =
            "https://raw.githubusercontent.com/DLinacre/JVC-Remote/arena/392a4a00-jvc-remote/apk/JVC-Remote.apk";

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

        Info(int versionCode, String versionName, String downloadUrl, String notes) {
            this.versionCode = versionCode;
            this.versionName = versionName;
            this.downloadUrl = downloadUrl;
            this.notes = notes;
        }
    }

    // ---------- pure helpers (unit-tested, no network) ----------

    /** Parse the version.json payload. Returns an Info or throws on malformed input. */
    static Info parse(String json) throws org.json.JSONException {
        JSONObject o = new JSONObject(json);
        int remoteCode = o.optInt("version_code", 0);
        if (remoteCode <= 0) {
            throw new org.json.JSONException("version_code missing or not positive");
        }
        String download = o.optString("download_url", APK_FALLBACK_URL);
        if (download.isEmpty()) {
            download = APK_FALLBACK_URL;
        }
        return new Info(remoteCode,
                o.optString("version_name", ""),
                download,
                o.optString("notes", ""));
    }

    /** What the comparison means — kept dumb on purpose so tests pin the semantics. */
    static int decide(int remoteCode, int currentCode) {
        return remoteCode > currentCode ? STATUS_AVAILABLE : STATUS_UP_TO_DATE;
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
                conn.setRequestProperty("User-Agent", "JVC-Remote/" + currentCode);
                int code = conn.getResponseCode();
                if (code != HttpURLConnection.HTTP_OK) {
                    post(ui, callback, STATUS_ERROR, null);
                    return;
                }
                byte[] body = readAll(conn.getInputStream());
                final Info info;
                try {
                    info = parse(new String(body, "UTF-8"));
                } catch (org.json.JSONException e) {
                    post(ui, callback, STATUS_ERROR, null);
                    return;
                }
                if (decide(info.versionCode, currentCode) == STATUS_AVAILABLE) {
                    post(ui, callback, STATUS_AVAILABLE, info);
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

    private static byte[] readAll(InputStream in) throws java.io.IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8 * 1024];
        int n;
        while ((n = in.read(buf)) != -1) {
            out.write(buf, 0, n);
        }
        return out.toByteArray();
    }
}
