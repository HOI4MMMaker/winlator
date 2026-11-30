package com.winlator.cmod.hoi4;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.Log;

import androidx.core.content.FileProvider;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Launcher self-update: checks {@code apk.json} in the latest GitHub release,
 * downloads the APK with progress and hands it to the system installer.
 *
 * <p>Android never allows a silent self-update without root, so the last step
 * is always the normal package-installer confirmation.</p>
 */
public final class Hoi4Update {
    private static final String TAG = "Hoi4Update";
    private static final String META_URL =
            "https://github.com/HOI4MMMaker/HOI5MMMakit/releases/latest/download/apk.json";
    private static final String AUTHORITY = "com.winlator.cmod.tileprovider";
    private static final long CHECK_INTERVAL_MS = 24L * 60 * 60 * 1000;
    private static final int MAX_META_BYTES = 64 * 1024;

    private static final ExecutorService EXECUTOR = Executors.newSingleThreadExecutor();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    public interface CheckCallback {
        /** {@code update} is null when the launcher is current; {@code error} is null on success. */
        void onResult(Hoi4UpdateMeta.Info update, String error);
    }

    public interface Progress {
        void onProgress(int percent);
    }

    public interface DownloadCallback {
        void onSuccess(File apk);

        void onError(String message);
    }

    private Hoi4Update() {
    }

    /** Installed version code, used to decide whether a release is newer. */
    public static int installedVersionCode(Context context) {
        try {
            PackageInfo info = context.getPackageManager()
                    .getPackageInfo(context.getPackageName(), 0);
            if (Build.VERSION.SDK_INT >= 28) return (int) info.getLongVersionCode();
            return info.versionCode;
        } catch (Exception e) {
            return 0;
        }
    }

    /**
     * Checks the release manifest.  The result is cached for a day unless
     * {@code force} is set; the callback always runs on the main thread.
     */
    public static void check(Context context, boolean force, CheckCallback callback) {
        Context app = context.getApplicationContext();
        EXECUTOR.execute(() -> {
            Hoi4UpdateMeta.Info found = null;
            String error = null;
            try {
                Hoi4Prefs prefs = new Hoi4Prefs(app);
                long now = System.currentTimeMillis();
                boolean due = force || now - prefs.getUpdateCheckedAt() >= CHECK_INTERVAL_MS;
                if (due) {
                    String json = fetchText(META_URL);
                    Hoi4UpdateMeta.Info info = Hoi4UpdateMeta.parse(json);
                    prefs.setUpdateCheckedAt(now);
                    if (info != null && info.versionCode > installedVersionCode(app)) {
                        found = info;
                    }
                }
            } catch (Exception e) {
                Log.w(TAG, "Update check failed", e);
                error = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            }
            Hoi4UpdateMeta.Info result = found;
            String failure = error;
            MAIN.post(() -> callback.onResult(result, failure));
        });
    }

    /** Downloads and verifies the APK, reporting 0..100 progress on the main thread. */
    public static void download(Context context, Hoi4UpdateMeta.Info update,
                                Progress progress, DownloadCallback callback) {
        Context app = context.getApplicationContext();
        EXECUTOR.execute(() -> {
            File target = new File(app.getCacheDir(), "hoi4-update.apk");
            try {
                if (target.exists() && !target.delete()) {
                    throw new IOException("cannot replace the previous download");
                }
                MessageDigest digest = MessageDigest.getInstance("SHA-256");
                HttpURLConnection connection = open(update.url);
                long total = update.size;
                long read = 0;
                int lastPercent = -1;
                try (InputStream in = connection.getInputStream();
                     OutputStream out = new FileOutputStream(target)) {
                    byte[] buffer = new byte[64 * 1024];
                    int count;
                    while ((count = in.read(buffer)) > 0) {
                        out.write(buffer, 0, count);
                        digest.update(buffer, 0, count);
                        read += count;
                        if (total > 0) {
                            int percent = (int) Math.min(100, read * 100 / total);
                            if (percent != lastPercent) {
                                lastPercent = percent;
                                int value = percent;
                                MAIN.post(() -> progress.onProgress(value));
                            }
                        }
                    }
                } finally {
                    connection.disconnect();
                }

                String actual = hex(digest.digest());
                if (!actual.equalsIgnoreCase(update.sha256)) {
                    throw new IOException("checksum mismatch");
                }
                if (update.size > 0 && target.length() != update.size) {
                    throw new IOException("size mismatch");
                }
                MAIN.post(() -> callback.onSuccess(target));
            } catch (Exception e) {
                if (target.exists()) target.delete();
                String message = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
                MAIN.post(() -> callback.onError(message));
            }
        });
    }

    /** True when Android will let this app open the package installer. */
    public static boolean canInstall(Context context) {
        if (Build.VERSION.SDK_INT >= 26) {
            return context.getPackageManager().canRequestPackageInstalls();
        }
        return true;
    }

    /** Opens the per-app "install unknown apps" settings page. */
    public static void openInstallSettings(Context context) {
        Intent intent = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:" + context.getPackageName()));
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        context.startActivity(intent);
    }

    /** Opens the system installer for a verified APK. */
    public static void install(Context context, File apk) {
        Uri uri = FileProvider.getUriForFile(context, AUTHORITY, apk);
        Intent intent = new Intent(Intent.ACTION_VIEW);
        intent.setDataAndType(uri, "application/vnd.android.package-archive");
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
        context.startActivity(intent);
    }

    // ------------------------------------------------------------- network

    private static String fetchText(String address) throws IOException {
        HttpURLConnection connection = open(address);
        try (InputStream in = connection.getInputStream()) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[4096];
            int count;
            while ((count = in.read(buffer)) > 0) {
                out.write(buffer, 0, count);
                if (out.size() > MAX_META_BYTES) throw new IOException("manifest too large");
            }
            return out.toString(StandardCharsets.UTF_8.name());
        } finally {
            connection.disconnect();
        }
    }

    private static HttpURLConnection open(String address) throws IOException {
        String url = address;
        for (int hop = 0; hop < 6; hop++) {
            HttpURLConnection connection = (HttpURLConnection) new URL(url).openConnection();
            connection.setInstanceFollowRedirects(false);
            connection.setConnectTimeout(15000);
            connection.setReadTimeout(30000);
            connection.setRequestProperty("User-Agent", "HOI4-Launcher");
            int code = connection.getResponseCode();
            if (code >= 300 && code < 400) {
                String location = connection.getHeaderField("Location");
                connection.disconnect();
                if (location == null) throw new IOException("bad redirect");
                url = new URL(new URL(url), location).toString();
                continue;
            }
            if (code != 200) {
                connection.disconnect();
                throw new IOException("HTTP " + code);
            }
            return connection;
        }
        throw new IOException("too many redirects");
    }

    private static String hex(byte[] bytes) {
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) sb.append(String.format("%02x", b & 0xff));
        return sb.toString();
    }
}
