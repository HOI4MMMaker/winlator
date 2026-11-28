package com.winlator.cmod.hoi4;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Parsed and validated description of downloadable game and mod archives.
 *
 * <p>The JSON is published next to the release assets; nothing here performs
 * network I/O.  Every rejected field fails with {@link IOException} so callers
 * can show a single "bad manifest" error without handling JSON exceptions.</p>
 */
public final class Hoi4Manifest {
    /** Maximum size of a downloaded manifest file; readers enforce it separately. */
    public static final int MAX_BYTES = 1024 * 1024;

    /** Maximum size of a single downloadable file (GitHub release asset limit). */
    private static final long MAX_PART_BYTES = 2L * 1024 * 1024 * 1024;

    private static final String FORMAT = "tar.zst";
    private static final Pattern SHA256 = Pattern.compile("[0-9a-f]{64}");
    private static final Pattern SAFE_NAME = Pattern.compile("[A-Za-z0-9._-]+");
    private static final Pattern MOD_ID = Pattern.compile("[a-z0-9_-]+");
    private static final String[] MOD_EXTENSIONS = {".zip", ".7z", ".tar", ".tar.gz", ".tar.zst"};

    public static final class Part {
        public final String name;
        public final String sha256;
        public final String url;
        public final long size;

        public Part(String name, String sha256, String url, long size) {
            this.name = name;
            this.sha256 = sha256;
            this.url = url;
            this.size = size;
        }
    }

    public static final class Game {
        public final String version;
        public final String format;
        public final long archiveSize;
        public final long installedSize;
        public final List<Part> parts;

        public Game(String version, String format, long archiveSize, long installedSize, List<Part> parts) {
            this.version = version;
            this.format = format;
            this.archiveSize = archiveSize;
            this.installedSize = installedSize;
            this.parts = parts;
        }
    }

    public static final class ModEntry {
        public final String id;
        public final String name;
        public final String version;
        public final String supported;
        public final String description;
        public final String file;
        public final String sha256;
        public final String url;
        public final long size;
        public final long installedSize;
        public final List<Part> parts;

        public ModEntry(String id, String name, String version, String supported,
                        String description, String file,
                        String sha256, String url, long size, long installedSize, List<Part> parts) {
            this.id = id;
            this.name = name;
            this.version = version;
            this.supported = supported;
            this.description = description;
            this.file = file;
            this.sha256 = sha256;
            this.url = url;
            this.size = size;
            this.installedSize = installedSize;
            this.parts = parts;
        }
    }

    private Hoi4Manifest() {
    }

    public static Game parseGame(String json) throws IOException {
        JSONObject root = parseRoot(json);
        requireFormat(root, true);
        String version = requiredString(root, "version");
        if (version.startsWith("v")) version = version.substring(1);
        if (version.isEmpty()) throw new IOException("Empty game version");
        long archiveSize = requiredPositive(root, "archiveSize");
        long installedSize = nonNegative(root, "installedSize");
        List<Part> parts = parseParts(root, archiveSize);
        return new Game(version, FORMAT, archiveSize, installedSize, parts);
    }

    public static List<ModEntry> parseMods(String json) throws IOException {
        JSONObject root = parseRoot(json);
        // mods.json has no format field in the published schema; validate it when supplied.
        requireFormat(root, false);
        JSONArray array = root.optJSONArray("mods");
        if (array == null) throw new IOException("Missing mods array");
        List<ModEntry> mods = new ArrayList<>(array.length());
        for (int i = 0; i < array.length(); i++) {
            JSONObject item = array.optJSONObject(i);
            if (item == null) throw new IOException("Invalid mod at index " + i);
            String id = requiredString(item, "id");
            if (!MOD_ID.matcher(id).matches()) throw new IOException("Invalid mod id: " + id);
            String name = requiredString(item, "name");
            String version = requiredString(item, "version");
            String supported = item.optString("supported", "");
            String description = item.optString("description", "");
            String file = requiredString(item, "file");
            if (!SAFE_NAME.matcher(file).matches() || !hasArchiveExtension(file)) {
                throw new IOException("Invalid mod file name: " + file);
            }
            long size = requiredPositive(item, "size");
            if (!item.has("parts") && size > MAX_PART_BYTES) {
                throw new IOException("Mod file too large: " + size);
            }
            long installedSize = nonNegative(item, "installedSize");
            String sha256 = requireSha256(item);
            String url = requireHttpsUrl(item);
            List<Part> parts = item.has("parts") ? parseParts(item, size) : null;
            mods.add(new ModEntry(id, name, version, supported, description, file, sha256, url,
                    size, installedSize, parts));
        }
        return mods;
    }

    private static JSONObject parseRoot(String json) throws IOException {
        if (json == null || json.trim().isEmpty()) throw new IOException("Empty manifest");
        try {
            JSONObject root = new JSONObject(json);
            if (root.optInt("schema", 0) != 1) throw new IOException("Unsupported manifest schema");
            if (!"hoi4".equals(root.optString("game", null))) throw new IOException("Unsupported game");
            return root;
        } catch (JSONException e) {
            throw new IOException("Invalid manifest JSON: " + e.getMessage(), e);
        }
    }

    private static void requireFormat(JSONObject root, boolean mandatory) throws IOException {
        String format = root.optString("format", null);
        if (format == null) {
            if (mandatory) throw new IOException("Missing archive format");
            return;
        }
        if (!FORMAT.equals(format)) throw new IOException("Unsupported archive format: " + format);
    }

    private static List<Part> parseParts(JSONObject root, long expectedSize) throws IOException {
        JSONArray array = root.optJSONArray("parts");
        if (array == null || array.length() == 0) throw new IOException("Empty parts list");
        List<Part> parts = new ArrayList<>(array.length());
        long total = 0;
        for (int i = 0; i < array.length(); i++) {
            JSONObject item = array.optJSONObject(i);
            if (item == null) throw new IOException("Invalid part at index " + i);
            String name = requiredString(item, "name");
            if (!SAFE_NAME.matcher(name).matches() || name.equals(".") || name.equals("..")) {
                throw new IOException("Unsafe part name: " + name);
            }
            long size = requiredPositive(item, "size");
            if (size > MAX_PART_BYTES) throw new IOException("Part too large: " + size);
            String sha256 = requireSha256(item);
            String url = requireHttpsUrl(item);
            try {
                total = Math.addExact(total, size);
            } catch (ArithmeticException e) {
                throw new IOException("Part sizes overflow", e);
            }
            parts.add(new Part(name, sha256, url, size));
        }
        if (total != expectedSize) {
            throw new IOException("Part sizes " + total + " do not match archive size " + expectedSize);
        }
        return parts;
    }

    private static String requiredString(JSONObject object, String key) throws IOException {
        String value = object.optString(key, null);
        if (value == null || value.isEmpty()) throw new IOException("Missing " + key);
        return value;
    }

    private static long requiredPositive(JSONObject object, String key) throws IOException {
        long value = object.optLong(key, 0L);
        if (value <= 0) throw new IOException(key + " must be positive");
        return value;
    }

    private static long nonNegative(JSONObject object, String key) throws IOException {
        long value = object.optLong(key, 0L);
        if (value < 0) throw new IOException(key + " must not be negative");
        return value;
    }

    private static String requireSha256(JSONObject object) throws IOException {
        String sha256 = requiredString(object, "sha256");
        if (!SHA256.matcher(sha256).matches()) throw new IOException("Invalid sha256: " + sha256);
        return sha256;
    }

    private static String requireHttpsUrl(JSONObject object) throws IOException {
        String url = requiredString(object, "url");
        if (!url.startsWith("https://")) throw new IOException("URL must use https: " + url);
        return url;
    }

    private static boolean hasArchiveExtension(String file) {
        for (String extension : MOD_EXTENSIONS) {
            if (file.endsWith(extension)) return true;
        }
        return false;
    }
}
