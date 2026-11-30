package com.winlator.cmod.hoi4;

import android.content.Context;
import android.util.Log;

import com.winlator.cmod.container.Container;
import com.winlator.cmod.core.FileUtils;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Downloadable content of the game.
 *
 * <p>Every DLC ships with the game as a folder under {@code DLC/} plus a
 * {@code .dlc} descriptor.  The game itself only mounts a DLC after the Steam
 * backend reports it as owned, so the launcher ships the open-source Goldberg
 * Steam emulator ({@code steam_api64.dll}); it reports exactly the DLC listed
 * in {@code steam_settings/configs.app.ini}.  Switching a DLC off removes its
 * id from that list and adds its path to {@code disabled_dlcs} in
 * {@code dlc_load.json} (the latter also covers the free DLC that has no Steam
 * id).</p>
 */
public final class Hoi4Dlcs {
    private static final String TAG = "Hoi4Dlcs";

    public static final String APP_ID = "394360";
    private static final String GOLDBERG_ASSET = Hoi4Game.ASSET_DIR + "/goldberg/steam_api64.dll";
    private static final long GOLDBERG_SIZE = 11_431_336L;
    private static final String STEAM_DLL = "steam_api64.dll";
    private static final String STEAM_BACKUP = "steam_api64_o.dll";
    private static final String SETTINGS_DIR = "steam_settings";
    private static final String CONFIG = "configs.app.ini";
    private static final String APP_ID_FILE = "steam_appid.txt";

    /** One DLC found in the installed game. */
    public static final class Dlc {
        public final String id;
        public final String name;
        public final String steamId;
        public final String path;

        Dlc(String id, String name, String steamId, String path) {
            this.id = id;
            this.name = name;
            this.steamId = steamId;
            this.path = path;
        }

        /** True when the DLC is sold on Steam and can be unlocked by the emulator. */
        public boolean isPaid() {
            return !steamId.isEmpty();
        }
    }

    private Hoi4Dlcs() {
    }

    // ---------------------------------------------------------------- list

    public static List<Dlc> list(Hoi4Version version) {
        List<Dlc> result = new ArrayList<>();
        File dir = dlcDir(version);
        File[] folders = dir.listFiles();
        if (folders == null) return result;
        for (File folder : folders) {
            if (!folder.isDirectory()) continue;
            File descriptor = findDescriptor(folder);
            if (descriptor == null) continue;
            String text = FileUtils.readString(descriptor);
            if (text == null) continue;
            if (text.startsWith("\uFEFF")) text = text.substring(1);
            String name = value(text, "name");
            if (name.isEmpty()) name = folder.getName();
            String steamId = value(text, "steam_id");
            String path = value(text, "path");
            if (path.isEmpty()) path = "dlc/" + folder.getName();
            result.add(new Dlc(folder.getName(), name, steamId, path));
        }
        Collections.sort(result, new Comparator<Dlc>() {
            @Override
            public int compare(Dlc a, Dlc b) {
                return a.name.compareToIgnoreCase(b.name);
            }
        });
        return result;
    }

    private static File dlcDir(Hoi4Version version) {
        File exe = version.getExe();
        File game = exe == null ? null : exe.getParentFile();
        return game == null ? new File(version.getDir(), "DLC") : new File(game, "DLC");
    }

    private static File findDescriptor(File folder) {
        File[] files = folder.listFiles();
        if (files == null) return null;
        for (File file : files) {
            if (file.isFile() && file.getName().toLowerCase(Locale.US).endsWith(".dlc")) {
                return file;
            }
        }
        return null;
    }

    private static String value(String text, String key) {
        Matcher matcher = Pattern.compile("(?m)^[ \\t]*" + key + "[ \\t]*=[ \\t]*\"?([^\"\\r\\n]*)\"?")
                .matcher(text);
        return matcher.find() ? matcher.group(1).trim() : "";
    }

    // ------------------------------------------------------------- enabled

    public static boolean isEnabled(Context context, Dlc dlc) {
        return !new Hoi4Prefs(context).getDisabledDlcs().contains(dlc.id);
    }

    public static int enabledCount(Context context, List<Dlc> dlcs) {
        Set<String> disabled = new Hoi4Prefs(context).getDisabledDlcs();
        int count = 0;
        for (Dlc dlc : dlcs) {
            if (!disabled.contains(dlc.id)) count++;
        }
        return count;
    }

    public static void setEnabled(Context context, Dlc dlc, boolean enabled) {
        Hoi4Prefs prefs = new Hoi4Prefs(context);
        Set<String> disabled = new LinkedHashSet<>(prefs.getDisabledDlcs());
        if (enabled) disabled.remove(dlc.id);
        else disabled.add(dlc.id);
        prefs.setDisabledDlcs(disabled);
    }

    // --------------------------------------------------------------- apply

    /**
     * Installs the Steam emulator, rewrites its DLC list from the launcher
     * selection and mirrors the disabled DLC into {@code dlc_load.json}.
     * Called before every game start; failures are logged, never fatal.
     */
    public static void applySaved(Context context, Container container, Hoi4Version version) {
        if (version == null) return;
        List<Dlc> dlcs = list(version);
        Set<String> disabled = new Hoi4Prefs(context).getDisabledDlcs();

        try {
            ensureEmulator(context, version);
            writeEmulatorSettings(context, version, dlcs, disabled);
        } catch (Exception e) {
            Log.w(TAG, "Cannot configure the Steam emulator", e);
        }

        List<String> paths = new ArrayList<>();
        for (Dlc dlc : dlcs) {
            if (disabled.contains(dlc.id)) paths.add(dlc.path);
        }
        try {
            writeDisabledDlcs(container, paths);
        } catch (Exception e) {
            Log.w(TAG, "Cannot write disabled DLC", e);
        }
    }

    private static void ensureEmulator(Context context, Hoi4Version version) {
        File game = version.getExe().getParentFile();
        if (game == null) return;
        File dll = new File(game, STEAM_DLL);
        if (dll.isFile() && dll.length() == GOLDBERG_SIZE) return;

        File backup = new File(game, STEAM_BACKUP);
        if (dll.isFile() && dll.length() != GOLDBERG_SIZE && !backup.exists()) {
            FileUtils.copy(dll, backup);
        }
        FileUtils.copy(context, GOLDBERG_ASSET, dll);
        if (!dll.isFile() || dll.length() != GOLDBERG_SIZE) {
            Log.w(TAG, "Steam emulator was not extracted");
        }
    }

    private static void writeEmulatorSettings(Context context, Hoi4Version version,
                                              List<Dlc> dlcs, Set<String> disabled)
            throws IOException {
        File game = version.getExe().getParentFile();
        if (game == null) throw new IOException("game directory is unknown");
        File settings = new File(game, SETTINGS_DIR);
        if (!settings.isDirectory() && !settings.mkdirs()) {
            throw new IOException("Cannot create " + settings);
        }

        StringBuilder ini = new StringBuilder();
        ini.append("[app::dlcs]\n");
        ini.append("unlock_all=0\n");
        for (Dlc dlc : dlcs) {
            if (!dlc.isPaid() || disabled.contains(dlc.id)) continue;
            ini.append(dlc.steamId).append('=')
                    .append(dlc.name.replace('=', ' ').replace('\n', ' ').replace('\r', ' '))
                    .append('\n');
        }
        if (!FileUtils.writeString(new File(settings, CONFIG), ini.toString())) {
            throw new IOException("Cannot write " + CONFIG);
        }
        if (!FileUtils.writeString(new File(settings, APP_ID_FILE), APP_ID + "\n")) {
            throw new IOException("Cannot write " + APP_ID_FILE);
        }
    }

    private static void writeDisabledDlcs(Container container, List<String> paths) throws IOException {
        File file = Hoi4Mods.dlcLoadFile(container);
        JSONObject json = new JSONObject();
        if (file.isFile()) {
            try {
                json = new JSONObject(FileUtils.readString(file));
            } catch (Exception ignored) {
            }
        }
        JSONArray array = new JSONArray();
        for (String path : paths) array.put(path);
        try {
            json.put("disabled_dlcs", array);
            if (!json.has("enabled_mods")) json.put("enabled_mods", new JSONArray());
        } catch (Exception e) {
            throw new IOException("Cannot build dlc_load.json", e);
        }
        File dir = file.getParentFile();
        if (dir != null && !dir.isDirectory() && !dir.mkdirs()) {
            throw new IOException("Cannot create " + dir);
        }
        if (!FileUtils.writeString(file, json.toString())) {
            throw new IOException("Cannot write dlc_load.json");
        }
    }
}
