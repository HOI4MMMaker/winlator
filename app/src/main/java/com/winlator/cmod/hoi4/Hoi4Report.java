package com.winlator.cmod.hoi4;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;

import androidx.core.content.FileProvider;

import com.winlator.cmod.R;
import com.winlator.cmod.container.Container;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Builds the support bundle: launcher state, the last crash and the game logs.
 *
 * <p>Reports are delivered through a public ntfy topic; a GitHub Action in the
 * release repository turns them into issues.  The APK holds no GitHub token.
 * The same bundle can still be shared by hand when the relay is unavailable.</p>
 */
public final class Hoi4Report {
    /** Marks a report for a frozen game rather than an exception. */
    public static final String REASON_HANG = "hang";

    private static final String AUTHORITY = "com.winlator.cmod.tileprovider";
    private static final String REPO = "HOI4MMMaker/HOI5MMMakit";
    private static final long MAX_LOG_BYTES = 256 * 1024;
    private static final String[] LOG_NAMES = {
            "error.log", "system.log", "game.log", "code_revisions.log"
    };

    private Hoi4Report() {
    }

    /** Creates {@code cache/reports/hoi4-logs-*.zip} and returns it. */
    public static File build(Context context) throws IOException {
        Context app = context.getApplicationContext();
        File dir = new File(app.getCacheDir(), "reports");
        if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("cannot create " + dir);
        String stamp = new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(new Date());
        File zip = new File(dir, "hoi4-logs-" + stamp + ".zip");

        String summary = summary(app);
        List<File> logs = gameLogs(app);
        File crash = Hoi4Crash.file(app);

        try (ZipOutputStream out = new ZipOutputStream(new FileOutputStream(zip))) {
            add(out, "report.txt", summary + "\n" + crashSection(app));
            for (File log : logs) {
                add(out, "game-logs/" + log.getName(), read(log, MAX_LOG_BYTES));
            }
            if (crash.isFile()) {
                add(out, "crash/last-crash.txt", read(crash, MAX_LOG_BYTES));
            }
        }
        return zip;
    }

    /** Short device/app state, also used as the issue description. */
    public static String summary(Context context) {
        StringBuilder sb = new StringBuilder();
        sb.append("HOI4 launcher report\n");
        sb.append("Generated: ").append(new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
                .format(new Date())).append('\n');
        sb.append("App: ").append(appVersion(context)).append('\n');
        sb.append("Package: ").append(context.getPackageName()).append('\n');
        sb.append("Android: ").append(Build.VERSION.RELEASE)
                .append(" (SDK ").append(Build.VERSION.SDK_INT).append(")\n");
        sb.append("Device: ").append(Build.MANUFACTURER).append(' ').append(Build.MODEL)
                .append(" (").append(Build.DEVICE).append(")\n");
        String[] abis = Build.SUPPORTED_ABIS;
        if (abis != null && abis.length > 0) sb.append("ABI: ").append(abis[0]).append('\n');
        sb.append("Locale: ").append(Locale.getDefault()).append('\n');

        Hoi4Prefs prefs = new Hoi4Prefs(context);
        try {
            sb.append("Free space: ")
                    .append(Hoi4Version.formatSize(Hoi4Installer.freeBytes(
                            context.getFilesDir()))).append('\n');
        } catch (Exception ignored) {
        }
        String driver = Hoi4Components.selectedDriver(context);
        String driverPref = prefs.getDriverId();
        sb.append("Driver: ").append(driverPref == null || driverPref.isEmpty()
                || Hoi4Device.AUTO.equals(driverPref) ? "auto → " : "")
                .append(Hoi4Components.driverLabel(driver)).append('\n');
        sb.append("Wine: ").append(Hoi4Components.wineLabel(
                Hoi4Components.selectedWine(context))).append('\n');

        Container container = Hoi4Installer.findContainer(context);
        sb.append("Container: ").append(container == null ? "missing" : "ready").append('\n');
        Hoi4Version version = null;
        if (container != null) {
            try {
                version = new Hoi4Versions(context, container).getActive(prefs);
            } catch (Exception ignored) {
            }
        }
        if (version == null) {
            sb.append("Game: not installed\n");
        } else {
            sb.append("Game: ").append(version.getName());
            String meta = version.getDisplayMeta();
            if (!meta.isEmpty()) sb.append(" · ").append(meta);
            sb.append('\n');
        }
        if (version != null) {
            try {
                List<Hoi4Dlcs.Dlc> dlcs = Hoi4Dlcs.list(version);
                sb.append("DLC: ").append(Hoi4Dlcs.enabledCount(context, dlcs))
                        .append('/').append(dlcs.size()).append(" enabled\n");
            } catch (Exception ignored) {
            }
        }
        if (container != null) {
            try {
                List<Hoi4Mods.Mod> mods = Hoi4Mods.list(container);
                sb.append("Mods: ").append(Hoi4Mods.readEnabled(container).size())
                        .append('/').append(mods.size()).append(" enabled\n");
            } catch (Exception ignored) {
            }
        }
        return sb.toString();
    }

    /** Prefilled GitHub issue with the summary, crash and log tails. */
    public static String issueUrl(Context context) {
        return issueUrl(context, null);
    }

    /** Prefilled issue, marked {@code [hang]} when the game froze. */
    public static String issueUrl(Context context, String reason) {
        String body = reasonLine(reason) + reportBody(context)
                + "\n\nFull archive: attach the zip from “Share” if needed.";
        return Hoi4ReportText.issueUrl(REPO, issueTitle(context, reason), body);
    }

    /** Everything the relay puts into the issue body. */
    public static String reportBody(Context context) {
        StringBuilder body = new StringBuilder(summary(context));
        String crash = Hoi4Crash.read(context);
        if (!crash.isEmpty()) {
            body.append("\n--- last crash ---\n").append(Hoi4ReportText.tail(crash,
                    Hoi4ReportText.MAX_TAIL));
        }
        for (File log : gameLogs(context)) {
            String text = read(log, 64 * 1024);
            if (text.trim().isEmpty()) continue;
            body.append("\n--- ").append(log.getName()).append(" ---\n")
                    .append(Hoi4ReportText.tail(text, Hoi4ReportText.MAX_TAIL));
        }
        return body.toString();
    }

    /**
     * ntfy.sh rejects messages over 4 KB, so the automatic report keeps the
     * summary, the crash and the tail of {@code error.log}.
     */
    public static String compactBody(Context context) {
        return compactBody(context, null);
    }

    /** Compact body for the relay; a hang also carries the tail of system.log. */
    public static String compactBody(Context context, String reason) {
        StringBuilder body = new StringBuilder(summary(context));
        String crash = Hoi4Crash.read(context);
        if (!crash.isEmpty()) {
            body.append("\n--- last crash ---\n").append(Hoi4ReportText.tail(crash, 1000));
        }
        for (File log : gameLogs(context)) {
            String name = log.getName();
            boolean wanted = name.equals("error.log")
                    || (REASON_HANG.equals(reason) && name.equals("system.log"));
            if (!wanted) continue;
            String text = read(log, 64 * 1024);
            if (!text.trim().isEmpty()) {
                body.append("\n--- ").append(name).append(" ---\n")
                        .append(Hoi4ReportText.tail(text, 1200));
            }
        }
        return Hoi4ReportText.limitBytes(body.toString(), 3200);
    }

    /** True when the build points at a report relay. */
    public static boolean hasRelay(Context context) {
        String endpoint = context.getString(R.string.hoi4_report_endpoint).trim();
        String topic = context.getString(R.string.hoi4_report_topic).trim();
        return endpoint.startsWith("https://") && !topic.isEmpty();
    }

    public interface UploadCallback {
        /** {@code issueUrl} is set on success, {@code error} otherwise. */
        void onDone(String issueUrl, String error);
    }

    /**
     * Sends the report to the relay, which creates the GitHub issue with its
     * own token.  The app never holds a GitHub credential.
     */
    public static void upload(Context context, UploadCallback callback) {
        upload(context, null, callback);
    }

    /**
     * Sends the report to the relay, marking it as a hang when requested.
     */
    public static void upload(Context context, String reason, UploadCallback callback) {
        Context app = context.getApplicationContext();
        String endpoint = app.getString(R.string.hoi4_report_endpoint).trim();
        String topic = app.getString(R.string.hoi4_report_topic).trim();
        String key = app.getString(R.string.hoi4_report_key).trim();
        new Thread(() -> {
            String issueUrl = null;
            String error = null;
            try {
                JSONObject payload = new JSONObject();
                String title = issueTitle(app, reason);
                String body = compactBody(app, reason);
                String ident = Long.toString(System.currentTimeMillis(), 36) + "-"
                        + Integer.toHexString((title + body).hashCode());
                payload.put("topic", topic);
                payload.put("title", title);
                payload.put("message", Hoi4ReportText.limitBytes(
                        "Report-ID: " + ident + "\n" + reasonLine(reason) + body, 3900));
                String base = endpoint.endsWith("/") ? endpoint : endpoint + "/";
                HttpURLConnection connection = (HttpURLConnection) new URL(base)
                        .openConnection();
                connection.setRequestMethod("POST");
                connection.setConnectTimeout(15000);
                connection.setReadTimeout(30000);
                connection.setDoOutput(true);
                connection.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                connection.setRequestProperty("User-Agent", "HOI4-Launcher");
                if (!key.isEmpty()) connection.setRequestProperty("X-App-Key", key);
                try (OutputStream out = connection.getOutputStream()) {
                    out.write(payload.toString().getBytes(StandardCharsets.UTF_8));
                }
                int code = connection.getResponseCode();
                String text = readStream(code >= 400
                        ? connection.getErrorStream() : connection.getInputStream(), 64 * 1024);
                connection.disconnect();
                if (code != 200 && code != 201) {
                    throw new IOException("HTTP " + code
                            + (text.isEmpty() ? "" : ": " + Hoi4ReportText.tail(text, 160)));
                }
                JSONObject reply = new JSONObject(text);
                issueUrl = reply.optString("url", "");
            } catch (Exception e) {
                error = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            }
            String result = issueUrl;
            String failure = error;
            new Handler(Looper.getMainLooper()).post(() -> callback.onDone(result, failure));
        }).start();
    }

    /** Stable id of a crash text, so the same report is not sent twice. */
    public static String fingerprint(String text) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(text.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(hash.length * 2);
            for (byte b : hash) sb.append(String.format("%02x", b & 0xff));
            return sb.toString();
        } catch (Exception e) {
            return Integer.toHexString(text.hashCode());
        }
    }

    public static void openIssue(Context context, String url) {
        Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        context.startActivity(intent);
    }

    /** Android share sheet with the zip, e.g. Telegram or mail. */
    public static void share(Context context, File zip) {
        Uri uri = FileProvider.getUriForFile(context, AUTHORITY, zip);
        Intent send = new Intent(Intent.ACTION_SEND);
        send.setType("application/zip");
        send.putExtra(Intent.EXTRA_STREAM, uri);
        send.putExtra(Intent.EXTRA_SUBJECT, "HOI4 logs");
        send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        Intent chooser = Intent.createChooser(send, context.getString(R.string.hoi4_logs_share));
        chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        context.startActivity(chooser);
    }

    // ------------------------------------------------------------- helpers

    private static String issueTitle(Context context, String reason) {
        String prefix = REASON_HANG.equals(reason) ? "[hang] " : "[log] ";
        return prefix + appVersion(context) + " · " + Build.MODEL;
    }

    private static String reasonLine(String reason) {
        if (!REASON_HANG.equals(reason)) return "";
        return "Reason: hang — no “Done creating device” in system.log after 3 min\n\n";
    }

    private static String appVersion(Context context) {
        try {
            PackageInfo info = context.getPackageManager()
                    .getPackageInfo(context.getPackageName(), 0);
            long code = Build.VERSION.SDK_INT >= 28 ? info.getLongVersionCode() : info.versionCode;
            return info.versionName + " (versionCode " + code + ")";
        } catch (Exception e) {
            return "unknown";
        }
    }

    private static String crashSection(Context context) {
        String crash = Hoi4Crash.read(context);
        return crash.isEmpty() ? "" : "\n--- last crash ---\n" + crash;
    }

    private static List<File> gameLogs(Context context) {
        List<File> logs = new ArrayList<>();
        Container container = Hoi4Installer.findContainer(context);
        if (container == null) return logs;
        File dir = new File(Hoi4Mods.userDir(container), "logs");
        for (String name : LOG_NAMES) {
            File file = new File(dir, name);
            if (file.isFile() && file.length() > 0) logs.add(file);
        }
        return logs;
    }

    private static void add(ZipOutputStream out, String name, String text) throws IOException {
        out.putNextEntry(new ZipEntry(name));
        out.write(text.getBytes(StandardCharsets.UTF_8));
        out.closeEntry();
    }

    private static String read(File file, long max) {
        try (InputStream in = new FileInputStream(file)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int count;
            while ((count = in.read(buffer)) > 0 && out.size() < max) {
                out.write(buffer, 0, count);
            }
            return out.toString(StandardCharsets.UTF_8.name());
        } catch (IOException e) {
            return "";
        }
    }

    private static String readStream(InputStream in, int max) {
        if (in == null) return "";
        try (InputStream stream = in) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int count;
            while ((count = stream.read(buffer)) > 0 && out.size() < max) {
                out.write(buffer, 0, count);
            }
            return out.toString(StandardCharsets.UTF_8.name());
        } catch (IOException e) {
            return "";
        }
    }
}
