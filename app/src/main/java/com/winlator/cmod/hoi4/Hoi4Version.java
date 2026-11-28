package com.winlator.cmod.hoi4;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.Locale;
import java.util.Properties;

/**
 * One installed game version.
 *
 * <p>Layout on disk:</p>
 * <pre>
 *   &lt;container&gt;/.wine/drive_c/Games/HOI4/&lt;id&gt;/
 *       meta.properties
 *       hoi4.exe
 *       common/ history/ ...
 * </pre>
 *
 * <p>{@code meta.properties} is written only after a successful install, so its
 * presence is the "installation complete" marker.  The executable may live in
 * a sub-directory if the source archive contained one; {@code exe} stores the
 * path relative to the version directory.</p>
 */
public final class Hoi4Version {
    private static final String META = "meta.properties";

    private final File dir;
    private final String id;
    private String name;
    private String exeRelative;
    private long installedAt;
    private long size;
    private String source;

    private Hoi4Version(File dir, String id) {
        this.dir = dir;
        this.id = id;
        this.name = id;
    }

    public File getDir() {
        return dir;
    }

    public String getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getSource() {
        return source;
    }

    public long getInstalledAt() {
        return installedAt;
    }

    public long getSize() {
        return size;
    }

    public File getExe() {
        if (exeRelative == null || exeRelative.isEmpty()) return null;
        File exe = new File(dir, exeRelative);
        return exe.isFile() ? exe : null;
    }

    public String getExeRelative() {
        return exeRelative == null ? "" : exeRelative;
    }

    public boolean isValid() {
        return dir.isDirectory() && getExe() != null;
    }

    public File getMetaFile() {
        return new File(dir, META);
    }

    public String getDisplayMeta() {
        String when = installedAt > 0
                ? java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM)
                        .format(new java.util.Date(installedAt))
                : "";
        String bytes = size > 0 ? formatSize(size) : "";
        if (when.isEmpty()) return bytes;
        if (bytes.isEmpty()) return when;
        return bytes + " · " + when;
    }

    /**
     * Reads a version directory.  If the metadata file is missing (for example
     * the user copied a game folder manually), the executable is located and a
     * transient model is returned; the next install/refresh writes metadata.
     */
    public static Hoi4Version load(File dir) {
        return load(dir, dir.getName());
    }

    public static Hoi4Version load(File dir, String id) {
        Hoi4Version version = new Hoi4Version(dir, id);
        File metaFile = new File(dir, META);
        if (metaFile.isFile()) {
            Properties props = new Properties();
            try (FileInputStream in = new FileInputStream(metaFile)) {
                props.load(in);
                version.name = props.getProperty("name", version.id);
                version.exeRelative = props.getProperty("exe", "");
                version.installedAt = parseLong(props.getProperty("installedAt"));
                version.size = parseLong(props.getProperty("size"));
                version.source = props.getProperty("source", "");
            } catch (IOException ignored) {
            }
        }
        if (version.exeRelative == null || version.exeRelative.isEmpty()
                || !new File(dir, version.exeRelative).isFile()) {
            File exe = findExe(dir);
            if (exe != null) {
                version.exeRelative = relativePath(dir, exe);
            }
        }
        if (version.installedAt == 0) {
            version.installedAt = dir.lastModified();
        }
        return version;
    }

    public void saveMeta() {
        Properties props = new Properties();
        props.setProperty("id", id);
        props.setProperty("name", name == null ? id : name);
        props.setProperty("exe", exeRelative == null ? "" : exeRelative);
        props.setProperty("installedAt", Long.toString(installedAt));
        props.setProperty("size", Long.toString(size));
        props.setProperty("source", source == null ? "" : source);
        File meta = getMetaFile();
        File parent = meta.getParentFile();
        if (parent != null && !parent.isDirectory()) parent.mkdirs();
        try (FileOutputStream out = new FileOutputStream(meta)) {
            props.store(out, "HOI4 launcher version metadata");
        } catch (IOException ignored) {
        }
    }

    void setExeRelative(String exeRelative) {
        this.exeRelative = exeRelative;
    }

    void setInstalledAt(long installedAt) {
        this.installedAt = installedAt;
    }

    void setSize(long size) {
        this.size = size;
    }

    void setSource(String source) {
        this.source = source;
    }

    /**
     * Finds {@code hoi4.exe} at the root or in one of the first two levels of
     * sub-directories.  Hidden directories and macOS resource forks are skipped.
     */
    public static File findExe(File root) {
        return findExe(root, 0);
    }

    private static File findExe(File dir, int depth) {
        if (dir == null || !dir.isDirectory() || depth > 2) return null;
        File direct = new File(dir, Hoi4Game.EXE_NAME);
        if (direct.isFile()) return direct;
        File[] children = dir.listFiles();
        if (children == null) return null;
        for (File child : children) {
            if (!child.isDirectory()) continue;
            String n = child.getName();
            if (n.startsWith(".") || n.equals("__MACOSX") || n.equalsIgnoreCase("docs")) continue;
            File found = findExe(child, depth + 1);
            if (found != null) return found;
        }
        return null;
    }

    public static String relativePath(File base, File file) {
        String basePath = base.getAbsolutePath();
        String filePath = file.getAbsolutePath();
        if (filePath.startsWith(basePath + File.separator)) {
            return filePath.substring(basePath.length() + 1).replace(File.separatorChar, '/');
        }
        return file.getName();
    }

    public static long directorySize(File dir) {
        if (dir == null || !dir.exists()) return 0;
        if (dir.isFile()) return dir.length();
        long total = 0;
        File[] children = dir.listFiles();
        if (children != null) {
            for (File child : children) total += directorySize(child);
        }
        return total;
    }

    public static String formatSize(long bytes) {
        if (bytes <= 0) return "";
        double gb = bytes / 1073741824.0;
        if (gb >= 1.0) return String.format(Locale.US, "%.1f GB", gb);
        double mb = bytes / 1048576.0;
        if (mb >= 1.0) return String.format(Locale.US, "%.0f MB", mb);
        return String.format(Locale.US, "%.0f KB", bytes / 1024.0);
    }

    private static long parseLong(String value) {
        if (value == null) return 0;
        try {
            return Long.parseLong(value);
        } catch (NumberFormatException e) {
            return 0;
        }
    }
}
