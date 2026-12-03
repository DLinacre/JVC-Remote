package com.umote.remote;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Seamless in-app APK downloader and installer.
 *
 * Downloads the release APK into the app's private cache directory
 * ({@code getCacheDir()/updates/U-Mote-update.apk}) instead of the user's
 * public Downloads folder, launches the system PackageInstaller directly via
 * {@link ApkFileProvider}, and automatically deletes old staged APKs on startup
 * so zero leftover APK files accumulate on the phone.
 */
final class InAppUpdater {

    private static final int MAX_REDIRECTS = 6;
    private static final int TIMEOUT_MS = 15_000;

    private InAppUpdater() { }

    /**
     * Deletes any previously staged update APK from the private cache directory.
     * Called on every app launch so zero bytes of old APK files remain after an update.
     */
    static void cleanOldStagingFiles(Context context) {
        if (context == null) return;
        try {
            File dir = new File(context.getCacheDir(), "updates");
            File[] files = dir.listFiles();
            if (files != null) {
                for (File f : files) {
                    //noinspection ResultOfMethodCallIgnored
                    f.delete();
                }
            }
        } catch (Exception ignored) { }
    }

    /**
     * Downloads the APK into private cache with a live progress dialog, verifies
     * it against the release's published SHA-256, and only then opens the Android
     * system package installer. A published digest that does not match deletes
     * the download and installs nothing.
     */
    static void downloadAndInstall(final Activity activity, final String downloadUrl,
                                   final String versionName, final String expectedSha256) {
        if (activity == null || activity.isFinishing()) return;
        final String targetUrl = (downloadUrl != null && !downloadUrl.isEmpty())
                ? downloadUrl
                : UpdateChecker.APK_FALLBACK_URL;
        final Handler main = new Handler(Looper.getMainLooper());
        final AtomicBoolean cancelled = new AtomicBoolean(false);

        final float dp = activity.getResources().getDisplayMetrics().density;
        LinearLayout box = new LinearLayout(activity);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (22 * dp);
        box.setPadding(pad, pad, pad, pad);

        TextView title = new TextView(activity);
        title.setText("Updating to U-Mote v" + (versionName != null ? versionName : "latest") + "…");
        title.setTextColor(0xFFF2F4F8);
        title.setTextSize(17f);
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        box.addView(title);

        final TextView subtitle = new TextView(activity);
        subtitle.setText("Downloading directly into private app cache (won't clutter your Downloads folder)…");
        subtitle.setTextColor(0xFF9AA6B5);
        subtitle.setTextSize(12.5f);
        subtitle.setPadding(0, (int) (6 * dp), 0, (int) (14 * dp));
        box.addView(subtitle);

        final ProgressBar bar = new ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(100);
        bar.setIndeterminate(true);
        box.addView(bar, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        final AlertDialog progressDialog = new AlertDialog.Builder(activity)
                .setView(box)
                .setCancelable(false)
                .setNegativeButton("Cancel", (d, w) -> cancelled.set(true))
                .create();
        if (progressDialog.getWindow() != null) {
            progressDialog.getWindow().setBackgroundDrawableResource(R.drawable.bg_dialog_surface);
        }
        progressDialog.show();

        new Thread(() -> {
            File dest = ApkFileProvider.stagedApkFile(activity);
            try {
                downloadHttpsFollowingRedirects(targetUrl, dest, cancelled, (readBytes, totalBytes) -> {
                    main.post(() -> {
                        if (!progressDialog.isShowing()) return;
                        double mbRead = readBytes / (1024.0 * 1024.0);
                        if (totalBytes > 0) {
                            int pct = (int) Math.min(100L, (readBytes * 100L) / totalBytes);
                            double mbTotal = totalBytes / (1024.0 * 1024.0);
                            bar.setIndeterminate(false);
                            bar.setProgress(pct);
                            subtitle.setText(String.format(Locale.US,
                                    "Downloaded %.2f MB / %.2f MB (%d%%) — private cache",
                                    mbRead, mbTotal, pct));
                        } else {
                            subtitle.setText(String.format(Locale.US,
                                    "Downloaded %.2f MB — private cache", mbRead));
                        }
                    });
                });

                if (cancelled.get()) {
                    //noinspection ResultOfMethodCallIgnored
                    dest.delete();
                    // The dialog is not cancelable, so the cancel path is the only thing
                    // that can dismiss it. Without this it stayed on screen for good.
                    main.post(() -> {
                        if (progressDialog.isShowing()) {
                            progressDialog.dismiss();
                        }
                    });
                    return;
                }
                if (!isValidApkFile(dest)) {
                    //noinspection ResultOfMethodCallIgnored
                    dest.delete();
                    throw new IOException("Downloaded file is not a valid APK archive");
                }

                // Integrity: the file must be the exact build the release published.
                if (progressDialog.isShowing()) {
                    main.post(() -> subtitle.setText("Verifying SHA-256\u2026"));
                }
                final UpdateIntegrity.Result integrity =
                        UpdateIntegrity.verify(dest, expectedSha256);
                if (integrity == UpdateIntegrity.Result.MISMATCH
                        || integrity == UpdateIntegrity.Result.UNREADABLE
                        || integrity == UpdateIntegrity.Result.BAD_DIGEST) {
                    final String actual = integrity == UpdateIntegrity.Result.MISMATCH
                            ? UpdateIntegrity.actualDigestOrEmpty(dest)
                            : "";
                    //noinspection ResultOfMethodCallIgnored
                    dest.delete();
                    main.post(() -> {
                        if (progressDialog.isShowing()) {
                            progressDialog.dismiss();
                        }
                        showIntegrityFailureDialog(activity, integrity, expectedSha256, actual);
                    });
                    return;
                }
                main.post(() -> {
                    if (progressDialog.isShowing()) {
                        progressDialog.dismiss();
                    }
                    if (integrity == UpdateIntegrity.Result.VERIFIED) {
                        Toast.makeText(activity,
                                "\u2713 Update verified \u2014 SHA-256 matches the published build",
                                Toast.LENGTH_SHORT).show();
                    }
                    launchSystemPackageInstaller(activity, targetUrl);
                });
            } catch (Exception e) {
                //noinspection ResultOfMethodCallIgnored
                dest.delete();
                if (cancelled.get()) {
                    main.post(() -> {
                        if (progressDialog.isShowing()) {
                            progressDialog.dismiss();
                        }
                    });
                    return;
                }
                main.post(() -> {
                    if (progressDialog.isShowing()) {
                        progressDialog.dismiss();
                    }
                    String reason = e.getMessage();
                    if (reason == null || reason.isEmpty()) {
                        reason = e.getClass().getSimpleName();
                    }
                    Toast.makeText(activity,
                            "In-app download failed: " + reason + " — opening direct link",
                            Toast.LENGTH_LONG).show();
                    try {
                        activity.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(targetUrl)));
                    } catch (Exception ignored) { }
                });
            }
        }, "umote-inapp-updater").start();
    }

    /**
     * A download that does not match the published digest is discarded and the
     * owner is pointed at the release page rather than at an installer that
     * would either fail or install something unexpected.
     */
    private static void showIntegrityFailureDialog(Activity activity,
                                                   UpdateIntegrity.Result result,
                                                   String expected, String actual) {
        if (activity == null || activity.isFinishing()) return;
        final String message;
        if (result == UpdateIntegrity.Result.BAD_DIGEST) {
            message = "This release publishes a SHA-256 that this build cannot read ("
                    + UpdateIntegrity.shortDigest(expected) + "), so U-Mote deleted the download "
                    + "and installed nothing.\n\n"
                    + "That usually means the release metadata changed format. Install this "
                    + "update by hand from the official release page.";
        } else {
            message = "The downloaded update does not match the SHA-256 published for this "
                    + "release, so U-Mote deleted it and installed nothing.\n\n"
                    + "Published: " + UpdateIntegrity.shortDigest(expected) + "\n"
                    + "Downloaded: " + (actual.isEmpty() ? "unreadable" : UpdateIntegrity.shortDigest(actual))
                    + "\n\nThis can mean a corrupted transfer or a tampered download. Download the "
                    + "APK again from the official release page.";
        }
        try {
            new AlertDialog.Builder(activity)
                    .setTitle("Update failed its integrity check")
                    .setMessage(message)
                    .setPositiveButton("Open release page", (d, w) -> {
                        try {
                            activity.startActivity(new Intent(Intent.ACTION_VIEW,
                                    Uri.parse(UpdateChecker.PAGE_URL)));
                        } catch (Exception ignored) { }
                    })
                    .setNegativeButton("Close", null)
                    .show();
        } catch (Exception e) {
            Toast.makeText(activity, "Update failed its integrity check \u2014 download it again "
                    + "from " + UpdateChecker.PAGE_URL, Toast.LENGTH_LONG).show();
        }
    }

    static void launchSystemPackageInstaller(Activity activity, String fallbackUrl) {
        if (activity == null || activity.isFinishing()) return;
        try {
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O
                    && !activity.getPackageManager().canRequestPackageInstalls()) {
                Toast.makeText(activity,
                        "Tap 'Allow from this source' once so U-Mote can install updates directly",
                        Toast.LENGTH_LONG).show();
                Intent permIntent = new Intent(
                        android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:" + activity.getPackageName()));
                activity.startActivityForResult(permIntent, MainActivity.REQUEST_INSTALL_UNKNOWN_APPS);
                return;
            }
            Uri apkUri = ApkFileProvider.contentUriForStagedApk();
            Intent install = new Intent(Intent.ACTION_VIEW);
            install.setDataAndType(apkUri, "application/vnd.android.package-archive");
            install.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            install.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            activity.startActivity(install);
        } catch (Exception e) {
            if (fallbackUrl != null) {
                try {
                    activity.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(fallbackUrl)));
                } catch (Exception ignored) { }
            }
        }
    }

    private interface ProgressListener {
        void onProgress(long readBytes, long totalBytes);
    }

    private static void downloadHttpsFollowingRedirects(
            String startUrl, File dest, AtomicBoolean cancelled, ProgressListener listener) throws IOException {
        String currentUrl = startUrl;
        for (int redirect = 0; redirect <= MAX_REDIRECTS; redirect++) {
            URL url = new URL(currentUrl);
            if (!"https".equalsIgnoreCase(url.getProtocol())) {
                throw new IOException("Refusing non-HTTPS update URL");
            }
            HttpURLConnection conn = (HttpURLConnection) url.openConnection();
            conn.setInstanceFollowRedirects(false);
            conn.setConnectTimeout(TIMEOUT_MS);
            conn.setReadTimeout(TIMEOUT_MS);
            conn.setRequestProperty("Accept", "application/octet-stream, application/vnd.android.package-archive, */*");
            int status = conn.getResponseCode();
            if (status == HttpURLConnection.HTTP_MOVED_PERM
                    || status == HttpURLConnection.HTTP_MOVED_TEMP
                    || status == HttpURLConnection.HTTP_SEE_OTHER
                    || status == 307 || status == 308) {
                String location = conn.getHeaderField("Location");
                conn.disconnect();
                if (location == null || location.isEmpty()) {
                    throw new IOException("Redirect missing Location header");
                }
                currentUrl = new URL(url, location).toString();
                continue;
            }
            if (status != HttpURLConnection.HTTP_OK) {
                conn.disconnect();
                throw new IOException("HTTP " + status);
            }
            long total = conn.getContentLengthLong();
            long readTotal = 0L;
            try (InputStream in = conn.getInputStream();
                 FileOutputStream out = new FileOutputStream(dest)) {
                byte[] buf = new byte[16 * 1024];
                long lastUiUpdate = 0L;
                int n;
                while ((n = in.read(buf)) != -1) {
                    if (cancelled.get()) {
                        return;
                    }
                    out.write(buf, 0, n);
                    readTotal += n;
                    long now = System.currentTimeMillis();
                    if (now - lastUiUpdate >= 80L || readTotal == total) {
                        lastUiUpdate = now;
                        listener.onProgress(readTotal, total);
                    }
                }
                out.flush();
            } finally {
                conn.disconnect();
            }
            // A truncated transfer still starts with the ZIP magic and is big enough to pass
            // isValidApkFile, so without a digest the installer would take a partial file.
            if (total > 0 && readTotal != total) {
                throw new IOException("Download stopped early (" + readTotal + " of " + total
                        + " bytes)");
            }
            return;
        }
        throw new IOException("Too many redirects");
    }

    static boolean isValidApkFile(File file) {
        if (file == null || !file.isFile() || file.length() < 64 * 1024) {
            return false;
        }
        try (FileInputStream fis = new FileInputStream(file)) {
            byte[] magic = new byte[4];
            if (fis.read(magic) != 4) return false;
            return magic[0] == 0x50 && magic[1] == 0x4B && magic[2] == 0x03 && magic[3] == 0x04;
        } catch (IOException e) {
            return false;
        }
    }
}
