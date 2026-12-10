package com.winlator.cmod.hoi4;

import android.app.Activity;
import android.util.Log;

import com.winlator.cmod.container.Container;
import com.winlator.cmod.container.ContainerManager;
import com.winlator.cmod.contents.ContentsManager;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * JNI entry points for the Rust launcher, which now runs as this app's
 * NativeActivity LAUNCHER. The Rust side owns UI, downloads, install and
 * launch; these statics only provide the container/profile plumbing that
 * needs the engine's own (main-looper-bound) managers. All work is posted
 * to the UI thread; callers block on the latch from a background thread.
 */
public final class Hoi4RustBridge {
    private static final String TAG = "Hoi4RustBridge";

    private Hoi4RustBridge() {
    }

    /**
     * Finds our container or creates it from the bundled template, exactly
     * like {@link Hoi4Installer#ensureContainer} but callable with any
     * Activity (NativeActivity is not an AppCompatActivity).
     *
     * @return container id, or a negative code: -1 Wine build not installed,
     *         -2 timed out, -3 other failure.
     */
    public static int ensureContainerId(Activity activity) {
        int[] result = {-3};
        CountDownLatch latch = new CountDownLatch(1);
        activity.runOnUiThread(() -> {
            boolean asyncPending = false;
            try {
                Container existing = Hoi4Installer.findContainer(activity);
                if (existing != null) {
                    Hoi4Installer.applyContainerSettings(activity, existing);
                    result[0] = existing.id;
                } else {
                    String wine = Hoi4Components.selectedWine(activity);
                    if (!Hoi4Components.isWineInstalled(activity, wine)) {
                        result[0] = -1;
                    } else {
                        JSONObject data = new JSONObject(readAsset(activity, Hoi4Game.CONTAINER_ASSET));
                        data.put("name", Hoi4Game.CONTAINER_NAME);
                        data.put("wineVersion", wine);

                        ContentsManager contentsManager = new ContentsManager(activity);
                        contentsManager.syncContents();
                        asyncPending = true; // latch released by the callback
                        new ContainerManager(activity).createContainerAsync(data, contentsManager, container -> {
                            if (container != null) {
                                Hoi4Installer.applyContainerSettings(activity, container);
                                container.putExtra(Hoi4Game.EXTRA_HOI4, "1");
                                container.saveData();
                                Hoi4Prefs prefs = new Hoi4Prefs(activity);
                                if (prefs.getGameLanguage().isEmpty()) {
                                    prefs.setGameLanguage(Hoi4GameSettings.LANGUAGE_RU);
                                }
                                result[0] = container.id;
                            }
                            latch.countDown();
                        });
                    }
                }
            } catch (Exception e) {
                Log.e(TAG, "ensureContainerId failed", e);
            }
            if (!asyncPending) latch.countDown();
        });
        try {
            if (!latch.await(180, TimeUnit.SECONDS)) return -2;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return -3;
        }
        return result[0];
    }

    /** Installs the bundled control profiles; returns the active profile id, or -1. */
    public static int ensureProfileId(Activity activity) {
        try {
            return Hoi4Installer.ensureProfile(activity);
        } catch (Exception e) {
            Log.e(TAG, "ensureProfileId failed", e);
            return -1;
        }
    }

    private static String readAsset(Activity activity, String path) throws Exception {
        try (InputStream in = activity.getAssets().open(path);
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[8192];
            int read;
            while ((read = in.read(buffer)) > 0) out.write(buffer, 0, read);
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        }
    }
}
