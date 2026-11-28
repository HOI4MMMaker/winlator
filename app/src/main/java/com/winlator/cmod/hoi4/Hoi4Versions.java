package com.winlator.cmod.hoi4;

import android.content.Context;
import android.util.Log;

import com.winlator.cmod.container.Container;
import com.winlator.cmod.core.FileUtils;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Registry of game versions inside one Wine container.
 *
 * <p>Versions live in {@code drive_c/Games/HOI4/<id>}.  Each one gets its own
 * Winlator shortcut, so switching versions is just picking another shortcut.
 * There are no symlinks and no markers outside the version directory.</p>
 */
public final class Hoi4Versions {
    private static final String TAG = "Hoi4Versions";
    private static final String STAGING = ".staging";
    private static final Set<String> ACTIVE_STAGING = ConcurrentHashMap.newKeySet();

    private final Context context;
    private final Container container;

    public Hoi4Versions(Context context, Container container) {
        this.context = context.getApplicationContext();
        this.container = container;
    }

    public Container getContainer() {
        return container;
    }

    public File getRoot() {
        File root = new File(container.getRootDir(),
                ".wine/drive_c/" + Hoi4Game.GAME_DIR);
        if (!root.isDirectory()) root.mkdirs();
        return root;
    }

    public List<Hoi4Version> list() {
        List<Hoi4Version> versions = new ArrayList<>();
        File[] children = getRoot().listFiles();
        if (children != null) {
            for (File child : children) {
                if (!child.isDirectory() || child.getName().startsWith(".")) continue;
                Hoi4Version version = Hoi4Version.load(child);
                if (version.isValid()) versions.add(version);
            }
        }
        Collections.sort(versions, new Comparator<Hoi4Version>() {
            @Override
            public int compare(Hoi4Version a, Hoi4Version b) {
                int byTime = Long.compare(b.getInstalledAt(), a.getInstalledAt());
                return byTime != 0 ? byTime : a.getName().compareToIgnoreCase(b.getName());
            }
        });
        return versions;
    }

    public Hoi4Version find(String id) {
        if (id == null || id.isEmpty()) return null;
        File dir = new File(getRoot(), id);
        if (!dir.isDirectory()) return null;
        Hoi4Version version = Hoi4Version.load(dir);
        return version.isValid() ? version : null;
    }

    public Hoi4Version getActive(Hoi4Prefs prefs) {
        Hoi4Version version = find(prefs.getLastVersion());
        if (version != null) return version;
        List<Hoi4Version> all = list();
        return all.isEmpty() ? null : all.get(0);
    }

    /** Makes a safe, unique directory name out of a user-visible file/folder name. */
    public String uniqueId(String raw) {
        String base = raw == null ? "" : raw.trim();
        // Do not strip dots here: a folder may be called "1.20.1" and the
        // archive suffixes were already removed by the caller.
        base = base.replaceAll("[^A-Za-z0-9._-]+", "-");
        base = base.replaceAll("^-+", "").replaceAll("-+$", "");
        if (base.isEmpty()) base = "version";
        if (base.length() > 48) base = base.substring(0, 48);
        String id = base;
        for (int n = 2; new File(getRoot(), id).exists(); n++) {
            id = base + "-" + n;
        }
        return id;
    }

    public File createStaging(String id) throws IOException {
        File stagingRoot = new File(getRoot(), STAGING);
        if (!stagingRoot.isDirectory() && !stagingRoot.mkdirs()) {
            throw new IOException("Cannot create " + stagingRoot);
        }
        File staging = new File(stagingRoot, id + "-" + System.currentTimeMillis());
        if (!staging.mkdirs()) throw new IOException("Cannot create " + staging);
        markStagingActive(staging);
        return staging;
    }

    static void markStagingActive(File staging) {
        if (staging != null) ACTIVE_STAGING.add(staging.getAbsolutePath());
    }

    static void clearStagingActive(File staging) {
        if (staging != null) ACTIVE_STAGING.remove(staging.getAbsolutePath());
    }

    static boolean isStagingActive(File staging) {
        return staging != null && ACTIVE_STAGING.contains(staging.getAbsolutePath());
    }

    /**
     * Finishes an install: writes the metadata marker, then atomically renames
     * the staging directory into place.
     */
    public Hoi4Version commit(File staging, String id, String name, String source, long bytes)
            throws IOException {
        File exe = Hoi4Version.findExe(staging);
        if (exe == null) {
            throw new IOException("hoi4.exe was not found in the installed files");
        }

        Hoi4Version version = Hoi4Version.load(staging, id);
        version.setName(name);
        version.setExeRelative(Hoi4Version.relativePath(staging, exe));
        version.setInstalledAt(System.currentTimeMillis());
        version.setSize(bytes > 0 ? bytes : Hoi4Version.directorySize(staging));
        version.setSource(source);
        version.saveMeta();

        File target = new File(getRoot(), id);
        if (target.exists()) throw new IOException("Version " + id + " already exists");

        if (!staging.renameTo(target)) {
            Log.w(TAG, "rename failed, copying " + staging + " -> " + target);
            if (!FileUtils.copy(staging, target)) {
                throw new IOException("Cannot move installed files into place");
            }
            FileUtils.delete(staging);
        }

        Hoi4Version installed = Hoi4Version.load(target, id);
        if (!installed.isValid()) throw new IOException("Installed version is incomplete");
        return installed;
    }

    public void delete(Hoi4Version version) {
        if (version == null) return;
        FileUtils.delete(version.getDir());
        deleteShortcut(version.getId());
    }

    public File getShortcutFile(String id) {
        return new File(container.getDesktopDir(), "hoi4-" + id + ".desktop");
    }

    public void deleteShortcut(String id) {
        File shortcut = getShortcutFile(id);
        if (shortcut.exists()) shortcut.delete();
    }

    public void cleanupStaging(long olderThanMs) {
        cleanupStaging(getRoot(), olderThanMs);
    }

    static void cleanupStaging(File root, long olderThanMs) {
        File stagingRoot = new File(root, STAGING);
        File[] children = stagingRoot.listFiles();
        if (children == null) return;
        long cutoff = System.currentTimeMillis() - Math.max(0, olderThanMs);
        for (File child : children) {
            if (child == null || !child.isDirectory()) continue;
            if (child.lastModified() >= cutoff) continue;
            if (isStagingActive(child)) continue;
            FileUtils.delete(child);
        }
    }

    public void ensureShortcut(Hoi4Version version, int profileId) {
        File shortcut = getShortcutFile(version.getId());
        File exe = version.getExe();
        if (exe == null) return;
        if (shortcut.isFile()) {
            String content = FileUtils.readString(shortcut);
            if (content != null && content.contains(exe.getAbsolutePath())
                    && content.contains(Hoi4Game.EXTRA_PROFILE + "=" + profileId)
                    && content.contains("execArgs=-nolauncher")) return;
        }
        writeShortcut(version, profileId);
    }

    /**
     * Writes a Winlator .desktop shortcut for the version.  The executable path
     * is an absolute Linux path; the engine turns it into a Wine start command.
     */
    public void writeShortcut(Hoi4Version version, int profileId) {
        File exe = version.getExe();
        if (exe == null) return;

        File desktopDir = container.getDesktopDir();
        if (!desktopDir.isDirectory()) desktopDir.mkdirs();

        String winePrefix = "/home/xuser-" + container.id + "/.wine";
        String name = "HOI4 " + version.getName();
        String content = "[Desktop Entry]\n"
                + "Name=" + name + "\n"
                + "Exec=env WINEPREFIX=" + winePrefix + " wine " + exe.getAbsolutePath() + "\n"
                + "Type=Application\n"
                + "Icon=hoi4\n"
                + "StartupWMClass=hoi4.exe\n"
                + "container_id=" + container.id + "\n"
                + "\n"
                + "[Extra Data]\n"
                + Hoi4Game.EXTRA_PROFILE + "=" + profileId + "\n"
                // The Paradox launcher is a heavy CEF app that barely runs under
                // Wine; the game itself reads dlc_load.json, so skip the launcher.
                + "execArgs=-nolauncher\n"
                + "simTouchScreen=1\n"
                + "screenSize=" + container.getScreenSize() + "\n"
                + "fullscreenStretched=1\n"
                + "graphicsFilterMode=2\n"
                + "graphicsPostFXMode=0\n"
                + "graphicsSharpness=100.0\n"
                + "graphicsFpsPreset=0\n"
                + "graphicsColorMode=0\n";

        if (!FileUtils.writeString(getShortcutFile(version.getId()), content)) {
            Log.e(TAG, "Cannot write shortcut " + version.getId());
        }
        copyIcon();
    }

    private void copyIcon() {
        try {
            File iconsDir = container.getIconsDir(64);
            if (!iconsDir.isDirectory()) iconsDir.mkdirs();
            File target = new File(iconsDir, "hoi4.png");
            if (target.isFile() && target.length() > 0) return;
            try (InputStream in = context.getAssets().open(Hoi4Game.ASSET_DIR + "/icon.png");
                 FileOutputStream out = new FileOutputStream(target)) {
                byte[] buffer = new byte[8192];
                int read;
                while ((read = in.read(buffer)) > 0) out.write(buffer, 0, read);
            }
        } catch (IOException e) {
            Log.w(TAG, "Cannot copy shortcut icon", e);
        }
    }
}
