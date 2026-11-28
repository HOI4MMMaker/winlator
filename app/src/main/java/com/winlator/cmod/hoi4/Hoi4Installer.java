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
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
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
    private static final String PROFILE_NAME = "HOI4 RTS";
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
        container.setGraphicsDriverConfig(Hoi4Components.graphicsDriverConfig(driver));
        container.saveData();
    }

    /** Applies our launch defaults to a freshly created container. */
    public static void applyContainerSettings(Context context, Container container) {
        container.setScreenSize("960x544");
        container.setInputType(4);
        container.setEnvVars(Hoi4Game.ENV_VARS);
        container.setFullscreenStretched(true);
        container.setStartupSelection((byte) 1);
        container.setEmulator("FEXCore");
        container.setDXWrapper("dxvk");
        container.setDXWrapperConfig("version=3.2,framerate=0,async=0,asyncCache=0,"
                + "vkd3dVersion=None,vkd3dLevel=12_1,ddrawrapper=none,csmt=3,"
                + "videoMemorySize=2048,strict_shader_math=1,OffscreenRenderingMode=fbo,renderer=gl");
        container.setGraphicsDriver("wrapper");
        container.setGraphicsDriverConfig(
                Hoi4Components.graphicsDriverConfig(Hoi4Components.selectedDriver(context)));
        container.setAudioDriver("alsa-reflector");
        container.setFEXCoreVersion("2507");
        container.setBox64Version("0.3.7");
        container.setBox64Preset("COMPATIBILITY");
        container.setShowFPS(false);
        container.setWineVersion(Hoi4Components.selectedWine(context));
        container.saveData();
    }

    /**
     * Installs the RTS control profile from our assets and returns its id.
     * If the profile is already present it is reused.
     */
    public static int ensureProfile(Context context) {
        Hoi4Prefs prefs = new Hoi4Prefs(context);
        InputControlsManager manager = new InputControlsManager(context);
        ArrayList<ControlsProfile> profiles = manager.getProfiles();

        String asset = null;
        String fingerprint = null;
        try {
            asset = readAsset(context, Hoi4Game.PROFILE_ASSET);
            fingerprint = Integer.toHexString(asset.hashCode()) + "-" + asset.length();
        } catch (Exception e) {
            Log.e(TAG, "Cannot read bundled control profile", e);
        }

        for (ControlsProfile profile : profiles) {
            if (!PROFILE_NAME.equals(profile.getName())) continue;
            prefs.setProfileId(profile.id);
            // The APK may ship a newer layout than the one on the device.
            if (asset != null && !fingerprint.equals(prefs.getProfileFingerprint())) {
                try {
                    JSONObject data = new JSONObject(asset);
                    data.put("id", profile.id);
                    data.put("name", PROFILE_NAME);
                    writeProfile(context, profile.id, data);
                    prefs.setProfileFingerprint(fingerprint);
                } catch (Exception e) {
                    Log.e(TAG, "Cannot refresh control profile", e);
                }
            }
            return profile.id;
        }

        try {
            JSONObject data = new JSONObject(readAsset(context, Hoi4Game.PROFILE_ASSET));
            int maxId = 1000;
            for (ControlsProfile profile : profiles) maxId = Math.max(maxId, profile.id);
            int id = maxId + 1;
            data.put("id", id);
            data.put("name", PROFILE_NAME);
            writeProfile(context, id, data);
            prefs.setProfileId(id);
            if (fingerprint != null) prefs.setProfileFingerprint(fingerprint);
            return id;
        } catch (Exception e) {
            Log.e(TAG, "Cannot install control profile", e);
            return prefs.getProfileId();
        }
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
                MAIN.post(() -> callback.onSuccess(version));
            } catch (Exception e) {
                Log.e(TAG, "Install failed", e);
                if (staging != null) com.winlator.cmod.core.FileUtils.delete(staging);
                String message = e.getMessage();
                if (message == null || message.isEmpty()) message = e.getClass().getSimpleName();
                final String finalMessage = message;
                MAIN.post(() -> callback.onError(finalMessage));
            }
        });
    }

    public static void launch(AppCompatActivity activity, Container container, Hoi4Version version) {
        // Our container defaults (notably the DXVK version) must be applied on
        // every start, otherwise an existing container keeps an old wrapper.
        applyContainerSettings(activity, container);
        Hoi4Components.ensureDriver(activity, Hoi4Components.selectedDriver(activity));
        // The game rewrites dlc_load.json and settings.txt on exit, so our
        // selection is applied again before every start.
        Hoi4Mods.applySaved(activity, container);
        Hoi4GameSettings.applySaved(activity, container);
        int profileId = ensureProfile(activity);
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
