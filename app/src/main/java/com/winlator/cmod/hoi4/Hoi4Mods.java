package com.winlator.cmod.hoi4;

import android.content.Context;
import android.net.Uri;
import android.util.Log;

import com.winlator.cmod.container.Container;
import com.winlator.cmod.core.FileUtils;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Mods of the game inside the container prefix.
 *
 * <p>The game keeps them in {@code Documents/Paradox Interactive/Hearts of
 * Iron IV/mod}: one {@code <name>.mod} descriptor per mod plus the mod's own
 * folder.  Which mods are active is stored in {@code dlc_load.json}; normally
 * the Paradox launcher writes that file, but under Winlator it is easier to
 * write it ourselves — the game reads it on every start.</p>
 */
public final class Hoi4Mods {
    private static final String TAG = "Hoi4Mods";

    /** Game's user directory inside the prefix. */
    public static final String USER_DIR =
            ".wine/drive_c/users/xuser/Documents/Paradox Interactive/Hearts of Iron IV";

    private static final String DLC_LOAD = "dlc_load.json";
    private static final String DESCRIPTOR = "descriptor.mod";

    /** One installed mod. */
    public static final class Mod {
        public final File file;
        public final String name;
        public final String version;
        public final String supported;
        public boolean enabled;

        Mod(File file, String name, String version, String supported) {
            this.file = file;
            this.name = name;
            this.version = version;
            this.supported = supported;
        }

        /** Value stored in {@code enabled_mods}. */
        public String entry() {
            return "mod/" + file.getName();
        }

        public String meta() {
            StringBuilder sb = new StringBuilder();
            if (!version.isEmpty()) sb.append("v").append(version);
            if (!supported.isEmpty()) {
                if (sb.length() > 0) sb.append(" · ");
                sb.append(supported);
            }
            return sb.toString();
        }
    }

    private Hoi4Mods() {
    }

    public static File userDir(Container container) {
        return new File(container.getRootDir(), USER_DIR);
    }

    public static File modsDir(Container container) {
        return new File(userDir(container), "mod");
    }

    public static File dlcLoadFile(Container container) {
        return new File(userDir(container), DLC_LOAD);
    }

    // ---------------------------------------------------------------- list

    public static List<Mod> list(Container container) {
        List<Mod> mods = new ArrayList<>();
        File[] files = modsDir(container).listFiles();
        if (files == null) return mods;

        List<String> enabled = readEnabled(container);
        for (File file : files) {
            if (!file.isFile()) continue;
            if (!file.getName().toLowerCase(Locale.US).endsWith(".mod")) continue;
            Mod mod = parse(file);
            if (mod == null) continue;
            mod.enabled = enabled.contains(mod.entry());
            mods.add(mod);
        }
        Collections.sort(mods, new Comparator<Mod>() {
            @Override
            public int compare(Mod a, Mod b) {
                return a.name.compareToIgnoreCase(b.name);
            }
        });
        return mods;
    }

    private static Mod parse(File file) {
        String text = FileUtils.readString(file);
        if (text == null) return null;
        if (text.startsWith("\uFEFF")) text = text.substring(1);
        String name = value(text, "name");
        if (name.isEmpty()) name = file.getName().substring(0, file.getName().length() - 4);
        return new Mod(file, name, value(text, "version"), value(text, "supported_version"));
    }

    private static String value(String text, String key) {
        Matcher matcher = Pattern.compile("(?m)^[ \\t]*" + key + "[ \\t]*=[ \\t]*\"?([^\"\\r\\n]*)\"?")
                .matcher(text);
        return matcher.find() ? matcher.group(1).trim() : "";
    }

    // -------------------------------------------------------------- enabled

    public static List<String> readEnabled(Container container) {
        List<String> result = new ArrayList<>();
        File file = dlcLoadFile(container);
        if (!file.isFile()) return result;
        try {
            JSONObject json = new JSONObject(FileUtils.readString(file));
            JSONArray array = json.optJSONArray("enabled_mods");
            if (array != null) {
                for (int i = 0; i < array.length(); i++) result.add(array.optString(i));
            }
        } catch (Exception e) {
            Log.w(TAG, "Cannot read " + DLC_LOAD, e);
        }
        return result;
    }

    /** Writes {@code enabled_mods}, keeping everything else in the file. */
    public static void writeEnabled(Container container, List<String> entries) throws IOException {
        File file = dlcLoadFile(container);
        File dir = file.getParentFile();
        if (dir != null && !dir.isDirectory() && !dir.mkdirs()) {
            throw new IOException("Cannot create " + dir);
        }

        JSONObject json = new JSONObject();
        if (file.isFile()) {
            try {
                json = new JSONObject(FileUtils.readString(file));
            } catch (Exception ignored) {
            }
        }
        JSONArray array = new JSONArray();
        for (String entry : entries) array.put(entry);
        try {
            json.put("enabled_mods", array);
            if (!json.has("disabled_dlcs")) json.put("disabled_dlcs", new JSONArray());
        } catch (Exception e) {
            throw new IOException("Cannot build " + DLC_LOAD, e);
        }
        if (!FileUtils.writeString(file, json.toString())) {
            throw new IOException("Cannot write " + DLC_LOAD);
        }
    }

    /**
     * Re-applies the launcher's mod selection before a game start, so mods
     * stay enabled even if the game or the Paradox launcher rewrote the file.
     */
    public static void applySaved(Context context, Container container) {
        Hoi4Prefs prefs = new Hoi4Prefs(context);
        if (!prefs.isModsConfigured()) return;
        List<String> saved = prefs.getEnabledMods();
        List<String> existing = new ArrayList<>();
        for (Mod mod : list(container)) {
            if (saved.contains(mod.entry())) existing.add(mod.entry());
        }
        try {
            writeEnabled(container, existing);
        } catch (IOException e) {
            Log.w(TAG, "Cannot apply mods", e);
        }
    }

    // --------------------------------------------------------------- import

    /**
     * Imports a mod from a {@code .zip} (or a single {@code .mod} file) into
     * the container's mod folder and returns its descriptor.
     */
    public static Mod importMod(Context context, Container container, Uri uri, String displayName,
                                Hoi4Progress progress) throws IOException {
        File modsDir = ensureModsDir(container);

        String lower = displayName == null ? "" : displayName.toLowerCase(Locale.US);
        if (lower.endsWith(".mod")) {
            File target = uniqueFile(modsDir,
                    sanitize(stripExtension(displayName == null ? "mod" : displayName)) + ".mod");
            copy(context, uri, target);
            Mod mod = parse(target);
            if (mod == null) throw new IOException("bad mod descriptor");
            return mod;
        }

        File tmp = new File(modsDir, ".import-" + System.currentTimeMillis());
        try {
            Hoi4Archive.extract(context, uri, displayName, tmp, progress);
            return installExtracted(modsDir, tmp, displayName);
        } finally {
            FileUtils.delete(tmp);
        }
    }

    /** Imports a mod from a folder picked with the system folder chooser. */
    public static Mod importModTree(Context context, Container container, Uri treeUri,
                                    String displayName, Hoi4Progress progress) throws IOException {
        File modsDir = ensureModsDir(container);
        File tmp = new File(modsDir, ".import-" + System.currentTimeMillis());
        try {
            Hoi4Tree.copy(context, treeUri, tmp, progress);
            return installExtracted(modsDir, tmp, displayName);
        } finally {
            FileUtils.delete(tmp);
        }
    }

    private static File ensureModsDir(Container container) throws IOException {
        File modsDir = modsDir(container);
        if (!modsDir.isDirectory() && !modsDir.mkdirs()) {
            throw new IOException("Cannot create " + modsDir);
        }
        return modsDir;
    }

    /** Moves an extracted mod tree into {@code mod/} and writes its descriptor. */
    private static Mod installExtracted(File modsDir, File tmp, String displayName)
            throws IOException {
        File descriptor = findDescriptor(tmp, 0);
        if (descriptor == null) throw new IOException("descriptor.mod not found in the archive");

        // The outer <name>.mod (when the archive has one) carries extra
        // fields such as remote_file_id, so prefer it over descriptor.mod.
        File outer = findModFile(tmp, 0);
        File textSource = outer != null ? outer : descriptor;
        String text = FileUtils.readString(textSource);
        if (text == null) throw new IOException("cannot read " + textSource.getName());
        if (text.startsWith("\uFEFF")) text = text.substring(1);

        String name = value(text, "name");
        if (name.isEmpty()) name = stripExtension(displayName == null ? "mod" : displayName);
        String folder = uniqueName(modsDir, sanitize(name));

        File target = new File(modsDir, folder);
        File root = descriptor.getParentFile();
        if (root == null) throw new IOException("bad descriptor path");

        if (root.equals(tmp)) {
            if (!tmp.renameTo(target)) {
                FileUtils.copy(tmp, target);
                FileUtils.delete(tmp);
            }
        } else {
            if (!root.renameTo(target)) {
                FileUtils.copy(root, target);
            }
            FileUtils.delete(tmp);
        }

        File modFile = new File(modsDir, folder + ".mod");
        if (!modFile.isFile() && !FileUtils.writeString(modFile, withPath(text, "mod/" + folder))) {
            throw new IOException("Cannot write " + modFile.getName());
        }
        Mod mod = parse(modFile);
        if (mod == null) throw new IOException("Cannot read " + modFile.getName());
        return mod;
    }

    private static File findDescriptor(File dir, int depth) {
        File direct = new File(dir, DESCRIPTOR);
        if (direct.isFile()) return direct;
        if (depth >= 3) return null;
        File[] children = dir.listFiles();
        if (children == null) return null;
        for (File child : children) {
            if (!child.isDirectory() || child.getName().startsWith(".")) continue;
            File nested = findDescriptor(child, depth + 1);
            if (nested != null) return nested;
        }
        return null;
    }

    /** Outer {@code <name>.mod} of an archive, if it has one. */
    private static File findModFile(File dir, int depth) {
        File[] children = dir.listFiles();
        if (children == null) return null;
        for (File child : children) {
            if (child.isFile()) {
                String name = child.getName().toLowerCase(Locale.US);
                if (name.endsWith(".mod") && !name.equals(DESCRIPTOR)) return child;
            }
        }
        if (depth >= 2) return null;
        for (File child : children) {
            if (!child.isDirectory() || child.getName().startsWith(".")) continue;
            // A .mod inside the mod folder is not the outer descriptor.
            if (new File(child, DESCRIPTOR).isFile()) continue;
            File nested = findModFile(child, depth + 1);
            if (nested != null) return nested;
        }
        return null;
    }

    /** Ensures the descriptor has an absolute {@code path=} entry. */
    private static String withPath(String text, String path) {
        String replacement = "path=\"" + path + "\"";
        Matcher matcher = Pattern.compile("(?m)^[ \\t]*path[ \\t]*=.*$").matcher(text);
        if (matcher.find()) return matcher.replaceFirst(replacement);
        String separator = text.endsWith("\n") ? "" : "\n";
        return text + separator + replacement + "\n";
    }

    private static String sanitize(String raw) {
        String base = raw == null ? "" : raw.trim();
        base = base.replaceAll("[^\\p{L}\\p{N}._ -]+", "-");
        base = base.replaceAll("^[-._ ]+", "").replaceAll("[-._ ]+$", "");
        if (base.isEmpty()) base = "mod";
        if (base.length() > 48) base = base.substring(0, 48);
        return base;
    }

    private static String stripExtension(String name) {
        int dot = name.lastIndexOf('.');
        return dot > 0 ? name.substring(0, dot) : name;
    }

    private static File uniqueFile(File dir, String name) {
        File file = new File(dir, name);
        for (int i = 2; file.exists(); i++) {
            String base = stripExtension(name);
            file = new File(dir, base + "-" + i + ".mod");
        }
        return file;
    }

    private static String uniqueName(File dir, String name) {
        String result = name;
        for (int i = 2; new File(dir, result).exists() || new File(dir, result + ".mod").exists(); i++) {
            result = name + "-" + i;
        }
        return result;
    }

    private static void copy(Context context, Uri uri, File target) throws IOException {
        try (InputStream in = context.getContentResolver().openInputStream(uri);
             OutputStream out = new FileOutputStream(target)) {
            if (in == null) throw new IOException("cannot read " + uri);
            byte[] buffer = new byte[65536];
            int read;
            while ((read = in.read(buffer)) != -1) out.write(buffer, 0, read);
        }
    }
}
