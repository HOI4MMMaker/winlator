package com.winlator.cmod.hoi4;

import android.content.Context;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import com.winlator.cmod.contents.ContentProfile;
import com.winlator.cmod.contents.ContentsManager;
import com.winlator.cmod.core.FileUtils;
import com.winlator.cmod.core.TarCompressorUtils;
import com.winlator.cmod.core.WineInfo;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Wine builds and Vulkan drivers used by the HOI4 container.
 *
 * <p>Two Wine builds are supported: {@code proton-9.0-arm64ec}, which ships
 * inside the engine image, and {@code proton-10-arm64ec}, which is installed
 * on demand from an official Winlator content package (never from the
 * reference APK).</p>
 *
 * <p>Vulkan drivers are Turnip builds bundled in {@code assets/hoi4/drivers};
 * they are unpacked into {@code imagefs/contents/adrenotools/<id>}, which is
 * where the engine's adrenotools hook looks for them.</p>
 */
public final class Hoi4Components {
    private static final String TAG = "Hoi4Components";

    /** Wine build shipped inside the engine image. */
    public static final String WINE_9 = "proton-9.0-arm64ec";

    /** Wine build installed as a content package (entry name includes the version code). */
    public static final String WINE_10 = "proton-10-arm64ec";
    public static final String WINE_10_ENTRY = "proton-10-arm64ec-0";

    /** Official Winlator content package with Proton 10 for bionic containers. */
    public static final String WINE_10_URL = "https://github.com/K11MCH1/Winlator101/releases/download/"
            + "wine_col/proton-10-arm64ec.wcp";
    public static final long WINE_10_SIZE = 233435748L;

    /** Stock Vulkan driver of the phone. */
    public static final String DRIVER_SYSTEM = "System";

    /** Bundled Turnip builds, newest first. */
    public static final String[] DRIVERS = {
            Hoi4Device.AUTO,
            DRIVER_SYSTEM,
            "turnip27.0.0_a8xx_r56",
            "turnip27.0.0_a8xx_r56_fd",
            "turnip26.3.0_T30",
            "turnip26.3.0_T30_fd",
            "turnip26.0.0_a8xx",
            "turnip26.0.0_R8"
    };

    /**
     * Suffix marking the Mesa freedreno ICD instead of the adrenotools wrapper.
     *
     * <p>{@code adrenotoolsTurnip=1} loads the wrapper ICD with Turnip behind
     * it; {@code 0} plus a turnip version loads {@code freedreno_icd.aarch64.json},
     * which is the only configuration that removes the wrapper layer.</p>
     */
    public static final String FREEDRENO_SUFFIX = Hoi4DriverConfig.FREEDRENO_SUFFIX;

    /** Driver id without the freedreno marker. */
    public static String baseDriver(String id) {
        return Hoi4DriverConfig.baseDriver(id);
    }

    public static boolean isFreedreno(String id) {
        return Hoi4DriverConfig.isFreedreno(id);
    }

    private static final ExecutorService EXECUTOR = Executors.newSingleThreadExecutor();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    public interface Result {
        void onSuccess(String id);

        void onError(String message);
    }

    private Hoi4Components() {
    }

    // ---------------------------------------------------------------- wine

    /** True when the given Wine build is present and has a runnable {@code bin/wine}. */
    public static boolean isWineInstalled(Context context, String identifier) {
        try {
            if (identifier == null || identifier.isEmpty()) return false;
            ContentsManager manager = new ContentsManager(context);
            manager.syncContents();
            WineInfo info = WineInfo.fromIdentifier(context, manager, identifier);
            if (info.path == null || info.path.isEmpty()) return false;
            if (!new File(info.path, "bin/wine").exists()) return false;
            // WineInfo.fromIdentifier silently falls back to the main Wine build;
            // reject that fallback so "Proton 10 installed" cannot be faked by Proton 9.
            String want = identifier.toLowerCase(Locale.US);
            String got = info.identifier() == null ? "" : info.identifier().toLowerCase(Locale.US);
            if (want.endsWith("-0")) want = want.substring(0, want.length() - 2);
            if (got.endsWith("-0")) got = got.substring(0, got.length() - 2);
            return want.equals(got);
        } catch (Exception e) {
            return false;
        }
    }

    /** The Wine build the container should use, honouring the user's choice. */
    public static String selectedWine(Context context) {
        String stored = new Hoi4Prefs(context).getWineVersion();
        if (stored != null && !stored.isEmpty()) return stored;
        // Proton 10 is the intended default even before it is downloaded:
        // the UI then offers the download instead of silently using Proton 9.
        return WINE_10_ENTRY;
    }

    public static String wineLabel(String identifier) {
        String id = identifier == null ? "" : identifier.toLowerCase(Locale.US);
        if (id.contains("10-arm64ec")) return "Proton 10.0 (arm64ec)";
        return "Proton 9.0 (arm64ec)";
    }

    /**
     * Downloads (or copies) and installs a Wine content package, then reports
     * the entry name of the installed build.
     */
    public static void installWine(Context context, Uri source, Hoi4Installer.Progress progress,
                                   Result result) {
        Context app = context.getApplicationContext();
        EXECUTOR.execute(() -> {
            File packageFile = new File(app.getCacheDir(), "proton-10-arm64ec.wcp");
            try {
                if (source != null) {
                    copyToFile(app, source, packageFile, progress);
                } else {
                    download(WINE_10_URL, packageFile, progress);
                }
                String entry = installPackage(app, Uri.fromFile(packageFile), progress);
                FileUtils.delete(packageFile);
                MAIN.post(() -> result.onSuccess(entry));
            } catch (Exception e) {
                Log.e(TAG, "Wine install failed", e);
                FileUtils.delete(packageFile);
                String message = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
                MAIN.post(() -> result.onError(message));
            }
        });
    }

    private static String installPackage(Context context, Uri uri, Hoi4Installer.Progress progress)
            throws IOException {
        progress.onProgress(-1, null);
        ContentsManager manager = new ContentsManager(context);
        manager.syncContents();

        final AtomicReference<ContentProfile> installed = new AtomicReference<>();
        final AtomicReference<String> failure = new AtomicReference<>();
        ContentsManager.OnInstallFinishedCallback check =
                new ContentsManager.OnInstallFinishedCallback() {
                    @Override
                    public void onFailed(ContentsManager.InstallFailedReason reason, Exception e) {
                        failure.set(reason == null ? "install failed" : reason.name());
                    }

                    @Override
                    public void onSucceed(ContentProfile profile) {
                        // finishInstallContent reports a failed rename through
                        // onFailed and then still calls onSucceed.
                        if (failure.get() == null) installed.set(profile);
                    }
                };

        manager.extraContentFile(uri, check);
        ContentProfile profile = installed.get();
        if (profile == null) {
            throw new IOException(failure.get() == null ? "bad wine package" : failure.get());
        }

        progress.onProgress(-1, null);
        // A previous attempt may have left a partial directory behind;
        // finishInstallContent refuses to overwrite it.
        File installDir = ContentsManager.getInstallDir(context, profile);
        if (installDir.exists()) FileUtils.delete(installDir);
        manager.finishInstallContent(profile, check);
        // Keep the entry lower-case so it matches our constants and the
        // container template; WineInfo.fromIdentifier is case-insensitive.
        String entry = ContentsManager.getEntryName(profile).toLowerCase(Locale.US);

        manager.syncContents();
        if (!isWineInstalled(context, entry)) throw new IOException("wine install incomplete");
        return entry;
    }

    private static void download(String address, File destination, Hoi4Installer.Progress progress)
            throws IOException {
        String url = address;
        for (int hop = 0; hop < 6; hop++) {
            HttpURLConnection connection = (HttpURLConnection) new URL(url).openConnection();
            connection.setInstanceFollowRedirects(false);
            connection.setConnectTimeout(30000);
            connection.setReadTimeout(60000);
            connection.setRequestProperty("User-Agent", "HOI4-Launcher");
            try {
                int code = connection.getResponseCode();
                if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
                    url = connection.getHeaderField("Location");
                    if (url == null) throw new IOException("bad redirect");
                    continue;
                }
                if (code != 200) throw new IOException("HTTP " + code);
                long total = connection.getContentLengthLong();
                try (InputStream in = connection.getInputStream();
                     OutputStream out = new FileOutputStream(destination)) {
                    copy(in, out, total, destination.getName(), progress);
                }
                return;
            } finally {
                connection.disconnect();
            }
        }
        throw new IOException("too many redirects");
    }

    private static void copyToFile(Context context, Uri source, File destination,
                                   Hoi4Installer.Progress progress) throws IOException {
        try (InputStream in = context.getContentResolver().openInputStream(source);
             OutputStream out = new FileOutputStream(destination)) {
            if (in == null) throw new IOException("cannot read file");
            copy(in, out, -1, destination.getName(), progress);
        }
    }

    private static void copy(InputStream in, OutputStream out, long total, String name,
                             Hoi4Installer.Progress progress) throws IOException {
        byte[] buffer = new byte[65536];
        long done = 0;
        int read;
        while ((read = in.read(buffer)) != -1) {
            if (read == 0) continue;
            out.write(buffer, 0, read);
            done += read;
            int percent = total > 0 ? (int) Math.min(99, done * 100 / total) : -1;
            progress.onProgress(percent, name);
        }
        out.flush();
    }

    // -------------------------------------------------------------- drivers

    public static String selectedDriver(Context context) {
        String stored = new Hoi4Prefs(context).getDriverId();
        if (stored == null || stored.isEmpty() || Hoi4Device.AUTO.equals(stored)) {
            return Hoi4Device.recommendedDriver(context);
        }
        return stored;
    }

    public static String driverLabel(String id) {
        if (Hoi4Device.AUTO.equals(id)) return "Auto (recommended for this device)";
        if ("turnip27.0.0_a8xx_r56".equals(id)) return "Turnip 27.0 a8xx r56 (Killdos26, wrapper)";
        if ("turnip27.0.0_a8xx_r56_fd".equals(id)) return "Turnip 27.0 a8xx r56 · freedreno, no wrapper";
        if ("turnip26.3.0_T30".equals(id)) return "Turnip 26.3 T30 (MrPurple, A8xx)";
        if ("turnip26.3.0_T30_fd".equals(id)) return "Turnip 26.3 T30 · freedreno, no wrapper";
        if ("turnip26.0.0_a8xx".equals(id)) return "Turnip 26.0 A8xx (draft)";
        if ("turnip26.0.0_R8".equals(id)) return "Turnip 26.0 R8 (KIMCHI)";
        return "System (stock Adreno)";
    }

    public static boolean isDriverBundled(String id) {
        return !DRIVER_SYSTEM.equals(id);
    }

    public static boolean isDriverInstalled(Context context, String id) {
        String base = baseDriver(id);
        if (DRIVER_SYSTEM.equals(base)) return true;
        return new File(driversDir(context), base + "/meta.json").exists();
    }

    /** Unpacks a bundled driver so that the engine can load it. */
    public static boolean ensureDriver(Context context, String id) {
        String base = baseDriver(id);
        if (DRIVER_SYSTEM.equals(base)) return true;
        File dir = new File(driversDir(context), base);
        if (new File(dir, "meta.json").exists()) return true;
        if (!dir.mkdirs() && !dir.isDirectory()) return false;
        boolean ok = TarCompressorUtils.extract(TarCompressorUtils.Type.ZSTD, context,
                Hoi4Game.ASSET_DIR + "/drivers/" + base + ".tzst", dir);
        if (!ok) FileUtils.delete(dir);
        return ok;
    }

    /** Unpacks a bundled driver in the background and reports when it is ready. */
    public static void installDriverAsync(Context context, String id, Result result) {
        Context app = context.getApplicationContext();
        EXECUTOR.execute(() -> {
            boolean ok = ensureDriver(app, id);
            MAIN.post(() -> {
                if (ok) result.onSuccess(id);
                else result.onError("driver " + id);
            });
        });
    }

    public static String graphicsDriverConfig(String id) {
        return Hoi4DriverConfig.config(id);
    }

    /** Driver config honouring the per-user performance switches. */
    public static String graphicsDriverConfig(Context context) {
        return Hoi4DriverConfig.config(selectedDriver(context),
                new Hoi4Prefs(context).isFrameSyncOff());
    }

    private static File driversDir(Context context) {
        return new File(context.getFilesDir(), "imagefs/contents/adrenotools");
    }
}
