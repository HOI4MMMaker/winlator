package com.winlator.cmod.hoi4;

import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.StatFs;
import android.provider.DocumentsContract;
import android.provider.OpenableColumns;
import android.util.Log;

import androidx.appcompat.app.AppCompatActivity;

import com.winlator.cmod.MainActivity;
import com.winlator.cmod.R;
import com.winlator.cmod.XServerDisplayActivity;
import com.winlator.cmod.container.Container;
import com.winlator.cmod.container.ContainerManager;
import com.winlator.cmod.contents.ContentsManager;
import com.winlator.cmod.core.Callback;
import com.winlator.cmod.inputcontrols.ControlsProfile;
import com.winlator.cmod.inputcontrols.InputControlsManager;
import com.winlator.cmod.xenvironment.ImageFs;
import com.winlator.cmod.xenvironment.ImageFsInstaller;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.SequenceInputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Engine/container/profile setup and game-version installation.
 *
 * <p>All long operations run on a single background executor; UI callbacks are
 * posted to the main thread.</p>
 */
public final class Hoi4Installer {
    private static final String TAG = "Hoi4Installer";
    private static final long MIN_FREE_BYTES = 1024L * 1024L * 1024L;

    private static final ExecutorService EXECUTOR = Executors.newSingleThreadExecutor();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    public interface Progress {
        /** @param percent 0..100, or -1 when the total size is unknown. */
        void onProgress(int percent, String message);
    }

    public interface InstallCallback {
        void onSuccess(Hoi4Version version);
        void onError(String message);
    }

    private Hoi4Installer() {
    }

    public static boolean isEngineReady(Context context) {
        try {
            ImageFs imageFs = ImageFs.find(context);
            return imageFs.isValid() && imageFs.getVersion() >= ImageFsInstaller.LATEST_VERSION;
        } catch (Exception e) {
            return false;
        }
    }

    /** Installs or updates the Winlator system image, then calls {@code onDone}. */
    public static void ensureEngine(AppCompatActivity activity, Runnable onDone) {
        if (isEngineReady(activity)) {
            onDone.run();
            return;
        }
        ImageFsInstaller.installFromAssets(activity, onDone);
    }

    public static Container findContainer(Context context) {
        for (Container container : new ContainerManager(context).getContainers()) {
            boolean match = Hoi4Game.CONTAINER_NAME.equals(container.getName())
                    || "1".equals(container.getExtra(Hoi4Game.EXTRA_HOI4));
            if (!match) continue;
            if (!"1".equals(container.getExtra(Hoi4Game.EXTRA_HOI4))) {
                container.putExtra(Hoi4Game.EXTRA_HOI4, "1");
                container.saveData();
            }
            return container;
        }
        return null;
    }

    /** Finds our container or creates it from the bundled template. */
    public static void ensureContainer(AppCompatActivity activity, Callback<Container> callback) {
        Container existing = findContainer(activity);
        if (existing != null) {
            // Keep our launch defaults (DXVK version, screen size, input type)
            // in sync even when the container predates them.
            applyContainerSettings(activity, existing);
            callback.call(existing);
            return;
        }
        try {
            String wine = Hoi4Components.selectedWine(activity);
            if (!Hoi4Components.isWineInstalled(activity, wine)) {
                Log.e(TAG, "Wine build is not installed: " + wine);
                callback.call(null);
                return;
            }

            JSONObject data = new JSONObject(readAsset(activity, Hoi4Game.CONTAINER_ASSET));
            data.put("name", Hoi4Game.CONTAINER_NAME);
            data.put("wineVersion", wine);

            ContentsManager contentsManager = new ContentsManager(activity);
            contentsManager.syncContents();

            new ContainerManager(activity).createContainerAsync(data, contentsManager, container -> {
                if (container != null) {
                    applyContainerSettings(activity, container);
                    container.putExtra(Hoi4Game.EXTRA_HOI4, "1");
                    container.saveData();

                    // Fresh installs start in Russian; the user can switch to
                    // English in the launcher's game settings.
                    Hoi4Prefs prefs = new Hoi4Prefs(activity);
                    if (prefs.getGameLanguage().isEmpty()) {
                        prefs.setGameLanguage(Hoi4GameSettings.LANGUAGE_RU);
                    }
                }
                callback.call(container);
            });
        } catch (Exception e) {
            Log.e(TAG, "Cannot create container", e);
            callback.call(null);
        }
    }

    /**
     * Applies the selected Wine build and Vulkan driver to an existing
     * container. The game files and the prefix are kept as they are.
     */
    public static void applyComponents(Context context, Container container) {
        if (container == null) return;
        String wine = Hoi4Components.selectedWine(context);
        String driver = Hoi4Components.selectedDriver(context);
        container.setWineVersion(wine);
        container.setGraphicsDriver("wrapper");
        container.setGraphicsDriverConfig(Hoi4Components.graphicsDriverConfig(context));
        container.saveData();
    }

    /** Applies our launch defaults to a freshly created container. */
    public static void applyContainerSettings(Context context, Container container) {
        container.setScreenSize(Hoi4Game.SCREEN_SIZE);
        container.setInputType(4);
        Hoi4Prefs prefs = new Hoi4Prefs(context);
        container.setEnvVars(Hoi4Game.envVars(prefs));
        if (prefs.isBigCoresOnly()) {
            String big = Hoi4Game.bigCoreList(readCpuCapacities());
            if (!big.isEmpty()) container.setCPUList(big);
        } else {
            // The pref is authoritative for our container; null falls back
            // to all cores in Container.getCPUList(true).
            container.setCPUList(null);
        }
        container.setFullscreenStretched(true);
        container.setStartupSelection((byte) 1);
        container.setEmulator("FEXCore");
        container.setDXWrapper("dxvk");
        container.setDXWrapperConfig(dxvkWrapperConfig(prefs));
        container.setGraphicsDriver("wrapper");
        container.setGraphicsDriverConfig(
                Hoi4Components.graphicsDriverConfig(context));
        container.setAudioDriver("alsa-reflector");
        String fexVersion = prefs.getFexCoreVersion();
        container.setFEXCoreVersion(fexVersion.isEmpty() ? "2511.1" : fexVersion);
        container.setBox64Version("0.3.7");
        // COMPATIBILITY stays: PERFORMANCE measured worse on this device.
        container.setBox64Preset("COMPATIBILITY");
        container.setShowFPS(false);
        container.setWineVersion(Hoi4Components.selectedWine(context));
        container.saveData();
        if (prefs.getGameRefreshRate() > 0) {
            try {
                Hoi4GameSettings.setRefreshRate(container, prefs.getGameRefreshRate());
            } catch (Exception e) {
                Log.w(TAG, "Cannot apply game refresh_rate", e);
            }
        }
        ensureShaderCache(context, container);
    }

    static String dxvkWrapperConfig(Hoi4Prefs prefs) {
        return Hoi4DxvkConfig.config(prefs.getDxvkVersion(), prefs.isDxvkGplAsync());
    }

    /**
     * Seeds the per-container shader caches from a bundle shipped under
     * {@code assets/hoi4/shadercache/} ({@code mesa/} into
     * {@code .cache/mesa_shader_cache}, {@code dxvk/} into {@code .cache}).
     * The bundle is produced on a device by {@code tools/harvest-shader-cache.sh};
     * without it this is a no-op. Existing device cache files are never
     * overwritten, so a warm cache always beats the shipped snapshot.
     */
    private static void ensureShaderCache(Context context, Container container) {
        try {
            ImageFs imageFs = ImageFs.find(context);
            String cacheRoot = imageFs.cache_path + "-" + container.id;
            copyAssetTree(context, "hoi4/shadercache/mesa",
                    new File(cacheRoot, "mesa_shader_cache"));
            copyAssetTree(context, "hoi4/shadercache/dxvk", new File(cacheRoot));
        } catch (Exception e) {
            Log.w(TAG, "Cannot seed shader cache", e);
        }
    }

    private static void copyAssetTree(Context context, String assetDir, File destDir)
            throws IOException {
        String[] entries = context.getAssets().list(assetDir);
        if (entries == null || entries.length == 0) return;
        if (!destDir.exists()) destDir.mkdirs();
        for (String entry : entries) {
            File dest = new File(destDir, entry);
            String assetPath = assetDir + "/" + entry;
            String[] children = context.getAssets().list(assetPath);
            if (children != null && children.length > 0) {
                copyAssetTree(context, assetPath, dest);
            } else if (!dest.exists()) {
                try (InputStream in = context.getAssets().open(assetPath);
                     java.io.FileOutputStream out = new java.io.FileOutputStream(dest)) {
                    byte[] buffer = new byte[8192];
                    int read;
                    while ((read = in.read(buffer)) > 0) out.write(buffer, 0, read);
                }
            }
        }
    }

    /**
     * Per-core {@code cpu_capacity} values from sysfs, or an empty array
     * when sysfs is not readable from the app sandbox.
     */
    private static int[] readCpuCapacities() {
        int cores = Math.max(1, Runtime.getRuntime().availableProcessors());
        int[] capacities = new int[cores];
        try {
            for (int i = 0; i < cores; i++) {
                File file = new File("/sys/devices/system/cpu/cpu" + i + "/cpu_capacity");
                try (FileInputStream in = new FileInputStream(file)) {
                    byte[] buf = new byte[32];
                    int n = in.read(buf);
                    capacities[i] = Integer.parseInt(
                            new String(buf, 0, Math.max(0, n), StandardCharsets.UTF_8).trim());
                }
            }
        } catch (Exception e) {
            return new int[0];
        }
        return capacities;
    }

    /**
     * Installs the bundled control profiles and returns the active one's id.
     *
     * <p>Our own tuned profile plus the four sets shipped in the reference
     * APK v1.2.1 (RTS, template, virtual gamepad, PC gamepad) are written to
     * {@code files/profiles}.  When the APK ships a newer layout, the device
     * copies are rewritten in place so that their ids (and therefore the
     * shortcuts) stay valid.</p>
     */
    public static int ensureProfile(Context context) {
        Hoi4Prefs prefs = new Hoi4Prefs(context);
        InputControlsManager manager = new InputControlsManager(context);
        ArrayList<ControlsProfile> profiles = manager.getProfiles();

        ArrayList<String> assets = new ArrayList<>();
        assets.add(Hoi4Game.PROFILE_ASSET);
        try {
            String[] files = context.getAssets().list(Hoi4Game.PROFILES_ASSET_DIR);
            if (files != null) {
                java.util.Arrays.sort(files);
                for (String file : files) {
                    if (file.endsWith(".icp")) {
                        assets.add(Hoi4Game.PROFILES_ASSET_DIR + "/" + file);
                    }
                }
            }
        } catch (IOException e) {
            Log.e(TAG, "Cannot list bundled control profiles", e);
        }

        ArrayList<String> texts = new ArrayList<>();
        ArrayList<String> names = new ArrayList<>();
        StringBuilder fingerprint = new StringBuilder();
        for (String path : assets) {
            try {
                String text = readAsset(context, path);
                JSONObject data = new JSONObject(text);
                texts.add(text);
                names.add(data.optString("name", "HOI4"));
                fingerprint.append(path).append(':')
                        .append(Integer.toHexString(text.hashCode())).append(':')
                        .append(text.length()).append('|');
            } catch (Exception e) {
                Log.e(TAG, "Cannot read bundled control profile " + path, e);
            }
        }

        boolean refresh = !fingerprint.toString().equals(prefs.getProfileFingerprint());
        int maxId = 1000;
        for (ControlsProfile profile : profiles) maxId = Math.max(maxId, profile.id);
        ArrayList<Integer> ids = new ArrayList<>();
        boolean wroteAny = false;

        for (int i = 0; i < texts.size(); i++) {
            String name = names.get(i);
            ControlsProfile existing = null;
            for (ControlsProfile profile : profiles) {
                if (name.equals(profile.getName())) {
                    existing = profile;
                    break;
                }
            }
            try {
                JSONObject data = new JSONObject(texts.get(i));
                int id;
                if (existing != null) {
                    id = existing.id;
                    if (!refresh) {
                        ids.add(id);
                        continue;
                    }
                } else {
                    id = ++maxId;
                }
                data.put("id", id);
                data.put("name", name);
                writeProfile(context, id, data);
                ids.add(id);
                wroteAny = true;
            } catch (Exception e) {
                Log.e(TAG, "Cannot install control profile " + name, e);
            }
        }

        if (wroteAny) prefs.setProfileFingerprint(fingerprint.toString());

        int active = prefs.getProfileId();
        if (!ids.contains(active)) {
            active = 0;
            for (int i = 0; i < names.size(); i++) {
                if (Hoi4Game.PROFILE_NAME.equals(names.get(i))) {
                    active = ids.get(i);
                    break;
                }
            }
            if (active == 0 && !ids.isEmpty()) active = ids.get(0);
            prefs.setProfileId(active);
        }
        return active;
    }

    private static void writeProfile(Context context, int id, JSONObject data) throws IOException {
        File target = new File(InputControlsManager.getProfilesDir(context),
                "controls-" + id + ".icp");
        try (FileOutputStream out = new FileOutputStream(target)) {
            out.write(data.toString().getBytes(StandardCharsets.UTF_8));
        }
    }

    /**
     * Installs a game version from an archive or a SAF folder tree.
     * The destination is {@code drive_c/Games/HOI4/<id>} inside the container.
     */
    public static void installVersion(Context context, Container container, Uri source,
                                      String displayName, boolean tree,
                                      Progress progress, InstallCallback callback) {
        if (container == null) {
            callback.onError(context.getString(R.string.hoi4_container_required));
            return;
        }
        if (freeBytes(container.getRootDir()) < MIN_FREE_BYTES) {
            callback.onError(context.getString(R.string.hoi4_no_space));
            return;
        }

        Hoi4Versions versions = new Hoi4Versions(context, container);
        String name = displayName == null || displayName.trim().isEmpty()
                ? "version" : displayName.trim();
        if (!tree) name = stripArchiveSuffix(name);
        final String versionName = name;
        String id = versions.uniqueId(versionName);

        EXECUTOR.execute(() -> {
            File staging = null;
            try {
                staging = versions.createStaging(id);
                File game = new File(staging, "game");
                if (!game.mkdirs()) throw new IOException("Cannot create " + game);

                ProgressThrottle throttle = new ProgressThrottle(progress);
                long bytes = tree
                        ? Hoi4Tree.copy(context, source, game, throttle)
                        : Hoi4Archive.extract(context, source, versionName, game, throttle);

                Hoi4Version version = versions.commit(staging, id, versionName, source.toString(), bytes);
                Hoi4Versions.clearStagingActive(staging);
                MAIN.post(() -> callback.onSuccess(version));
            } catch (Exception e) {
                Log.e(TAG, "Install failed", e);
                Hoi4Versions.clearStagingActive(staging);
                if (staging != null) com.winlator.cmod.core.FileUtils.delete(staging);
                String message = e.getMessage();
                if (message == null || message.isEmpty()) message = e.getClass().getSimpleName();
                final String finalMessage = message;
                MAIN.post(() -> callback.onError(finalMessage));
            }
        });
    }

    static InputStream openParts(List<File> parts) throws IOException {
        if (parts == null || parts.isEmpty()) {
            throw new IOException("No archive parts to install");
        }
        final ArrayList<FileInputStream> streams = new ArrayList<>();
        try {
            for (File part : parts) {
                if (part == null) throw new IOException("Archive part is missing");
                streams.add(new FileInputStream(part));
            }
        } catch (IOException e) {
            for (FileInputStream stream : streams) {
                try {
                    stream.close();
                } catch (IOException ignored) {
                }
            }
            throw e;
        }
        Enumeration<InputStream> enumeration = Collections.enumeration(new ArrayList<InputStream>(streams));
        return new SequenceInputStream(enumeration);
    }

    public static Hoi4Version installVersionFromParts(Context context, Container container,
                                                      List<File> parts, long archiveSize,
                                                      String versionName, Progress progress)
            throws IOException {
        if (container == null) {
            throw new IOException(context.getString(R.string.hoi4_container_required));
        }
        if (freeBytes(container.getRootDir()) < MIN_FREE_BYTES) {
            throw new IOException(context.getString(R.string.hoi4_no_space));
        }

        Hoi4Versions versions = new Hoi4Versions(context, container);
        String name = versionName == null || versionName.trim().isEmpty() ? "version" : versionName.trim();
        String id = versions.uniqueId(name);
        File staging = null;
        try {
            staging = versions.createStaging(id);
            File game = new File(staging, "game");
            if (!game.mkdirs()) throw new IOException("Cannot create " + game);

            ProgressThrottle throttle = new ProgressThrottle(progress);
            long written;
            try (InputStream raw = openParts(parts)) {
                written = Hoi4Archive.extractTarZst(raw, archiveSize, game, throttle, name);
            }
            Hoi4Version committed = versions.commit(staging, id, name, "download:" + name, written);
            Hoi4Versions.clearStagingActive(staging);
            return committed;
        } catch (Exception e) {
            Hoi4Versions.clearStagingActive(staging);
            if (staging != null) com.winlator.cmod.core.FileUtils.delete(staging);
            if (e instanceof IOException) throw (IOException) e;
            throw new IOException(e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage(), e);
        }
    }

    public static void launch(AppCompatActivity activity, Container container, Hoi4Version version) {
        // Our container defaults (notably the DXVK version) must be applied on
        // every start, otherwise an existing container keeps an old wrapper.
        applyContainerSettings(activity, container);
        Hoi4Components.ensureDriver(activity, Hoi4Components.selectedDriver(activity));
        // The game rewrites dlc_load.json and settings.txt on exit, so our
        // selection is applied again before every start.
        Hoi4Mods.applySaved(activity, container);
        Hoi4Dlcs.applySaved(activity, container, version);
        Hoi4GameSettings.applySaved(activity, container);
        // Gesture-only controls: no .icp overlay profile is used for HOI4.
        int profileId = 0;
        Hoi4Versions versions = new Hoi4Versions(activity, container);
        versions.writeShortcut(version, profileId);
        new Hoi4Prefs(activity).setLastVersion(version.getId());

        Intent intent = new Intent(activity, XServerDisplayActivity.class);
        intent.putExtra("container_id", container.id);
        intent.putExtra("shortcut_path", versions.getShortcutFile(version.getId()).getAbsolutePath());
        intent.putExtra("shortcut_name", "HOI4 " + version.getName());
        activity.startActivity(intent);
        activity.overridePendingTransition(0, 0);
    }

    public static void openWinlatorSettings(Context context) {
        context.startActivity(new Intent(context, MainActivity.class));
    }

    public static long freeBytes(File dir) {
        try {
            StatFs stat = new StatFs(dir.getAbsolutePath());
            return stat.getAvailableBytes();
        } catch (Exception e) {
            return Long.MAX_VALUE;
        }
    }

    public static String displayName(Context context, Uri uri) {
        String name = queryString(context, uri, OpenableColumns.DISPLAY_NAME);
        if (name != null && !name.isEmpty()) return name;
        String last = uri.getLastPathSegment();
        return last == null ? "version" : last;
    }

    public static String treeDisplayName(Context context, Uri treeUri) {
        try {
            String documentId = DocumentsContract.getTreeDocumentId(treeUri);
            Uri documentUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, documentId);
            String name = queryString(context, documentUri, DocumentsContract.Document.COLUMN_DISPLAY_NAME);
            if (name != null && !name.isEmpty()) return name;
        } catch (Exception ignored) {
        }
        String last = treeUri.getLastPathSegment();
        return last == null ? "version" : last;
    }

    private static String queryString(Context context, Uri uri, String column) {
        try (Cursor cursor = context.getContentResolver().query(uri, new String[]{column},
                null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) {
                int index = cursor.getColumnIndex(column);
                if (index >= 0 && !cursor.isNull(index)) return cursor.getString(index);
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    private static String stripArchiveSuffix(String name) {
        String lower = name.toLowerCase(java.util.Locale.US);
        String[] suffixes = {".tar.gz", ".tar.xz", ".tar.zst", ".tgz", ".txz", ".tzst",
                ".zip", ".7z", ".tar"};
        for (String suffix : suffixes) {
            if (lower.endsWith(suffix)) {
                return name.substring(0, name.length() - suffix.length());
            }
        }
        return name;
    }

    private static String readAsset(Context context, String path) throws IOException {
        try (InputStream in = context.getAssets().open(path);
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[8192];
            int read;
            while ((read = in.read(buffer)) > 0) out.write(buffer, 0, read);
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    private static final class ProgressThrottle implements Hoi4Progress {
        private final Progress target;
        private int lastPercent = -2;
        private long lastPost;

        ProgressThrottle(Progress target) {
            this.target = target;
        }

        @Override
        public void onProgress(long done, long total, String name) {
            int percent = total > 0 ? (int) Math.min(99, done * 100 / total) : -1;
            long now = System.currentTimeMillis();
            if (percent == lastPercent && now - lastPost < 500) return;
            lastPercent = percent;
            lastPost = now;
            String message = name == null ? "" : name;
            MAIN.post(() -> target.onProgress(percent, message));
        }
    }
}
