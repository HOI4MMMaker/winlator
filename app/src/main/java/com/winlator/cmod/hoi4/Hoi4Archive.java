package com.winlator.cmod.hoi4;

import android.content.Context;
import android.content.res.AssetFileDescriptor;
import android.net.Uri;
import android.provider.OpenableColumns;

import com.github.luben.zstd.ZstdInputStream;

import org.apache.commons.compress.archivers.sevenz.SevenZArchiveEntry;
import org.apache.commons.compress.archivers.sevenz.SevenZFile;
import org.apache.commons.compress.archivers.tar.TarArchiveEntry;
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream;
import org.apache.commons.compress.archivers.zip.ZipArchiveEntry;
import org.apache.commons.compress.archivers.zip.ZipArchiveInputStream;
import org.apache.commons.compress.compressors.gzip.GzipCompressorInputStream;
import org.tukaani.xz.XZInputStream;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Locale;

/**
 * Extracts a game archive into a directory.
 *
 * <p>Supported containers: ZIP, 7Z, TAR, TAR.GZ/TGZ, TAR.XZ/TXZ and
 * TAR.ZST/TZST.  The format is chosen by file name and, when the name is not
 * conclusive, by the first bytes of the file.</p>
 *
 * <p>Entry names are sanitised: absolute paths and {@code ..} components are
 * rejected, so an archive cannot write outside the target directory.</p>
 */
public final class Hoi4Archive {
    private static final int BUFFER = 64 * 1024;

    private enum Format {ZIP, SEVEN_Z, TAR, TAR_GZ, TAR_XZ, TAR_ZST}

    private Hoi4Archive() {
    }

    public static long extractTarZst(InputStream raw, long sourceSize, File destination,
                                     Hoi4Progress progress, String label) throws IOException {
        if (!destination.isDirectory() && !destination.mkdirs()) {
            throw new IOException("Cannot create " + destination);
        }
        try (CountingInputStream counting = new CountingInputStream(
                new BufferedInputStream(raw, BUFFER), sourceSize, progress, label);
             ZstdInputStream zstd = new ZstdInputStream(counting);
             TarArchiveInputStream tar = new TarArchiveInputStream(zstd)) {
            return extractTar(tar, destination, progress, label);
        }
    }

    public static long extract(Context context, Uri uri, String displayName,
                               File destination, Hoi4Progress progress) throws IOException {
        if (!destination.isDirectory() && !destination.mkdirs()) {
            throw new IOException("Cannot create " + destination);
        }

        long sourceSize = querySize(context, uri);
        Format format = detect(context, uri, displayName);
        String label = displayName == null ? "" : displayName;

        switch (format) {
            case ZIP:
                try (InputStream raw = open(context, uri);
                     CountingInputStream counting = new CountingInputStream(raw, sourceSize, progress, label);
                     ZipArchiveInputStream zip = new ZipArchiveInputStream(counting, "UTF-8", true, false)) {
                    return extractZip(zip, destination, progress, label);
                }
            case SEVEN_Z:
                return extractSevenZ(context, uri, destination, sourceSize, progress, label);
            case TAR:
                try (InputStream raw = open(context, uri);
                     CountingInputStream counting = new CountingInputStream(raw, sourceSize, progress, label);
                     TarArchiveInputStream tar = new TarArchiveInputStream(counting)) {
                    return extractTar(tar, destination, progress, label);
                }
            case TAR_GZ:
                try (InputStream raw = open(context, uri);
                     CountingInputStream counting = new CountingInputStream(raw, sourceSize, progress, label);
                     GzipCompressorInputStream gzip = new GzipCompressorInputStream(counting);
                     TarArchiveInputStream tar = new TarArchiveInputStream(gzip)) {
                    return extractTar(tar, destination, progress, label);
                }
            case TAR_XZ:
                try (InputStream raw = open(context, uri);
                     CountingInputStream counting = new CountingInputStream(raw, sourceSize, progress, label);
                     XZInputStream xz = new XZInputStream(counting);
                     TarArchiveInputStream tar = new TarArchiveInputStream(xz)) {
                    return extractTar(tar, destination, progress, label);
                }
            case TAR_ZST:
                try (InputStream raw = open(context, uri);
                     CountingInputStream counting = new CountingInputStream(raw, sourceSize, progress, label);
                     ZstdInputStream zstd = new ZstdInputStream(counting);
                     TarArchiveInputStream tar = new TarArchiveInputStream(zstd)) {
                    return extractTar(tar, destination, progress, label);
                }
            default:
                throw new IOException("Unsupported archive format");
        }
    }

    private static InputStream open(Context context, Uri uri) throws IOException {
        InputStream in = context.getContentResolver().openInputStream(uri);
        if (in == null) throw new IOException("Cannot open " + uri);
        return new BufferedInputStream(in, BUFFER);
    }

    private static long extractZip(ZipArchiveInputStream zip, File destination,
                                   Hoi4Progress progress, String label) throws IOException {
        long written = 0;
        ZipArchiveEntry entry;
        while ((entry = zip.getNextZipEntry()) != null) {
            String name = sanitize(entry.getName());
            if (name == null) continue;
            File out = safeFile(destination, name);
            if (entry.isDirectory()) {
                if (!out.isDirectory() && !out.mkdirs()) throw new IOException("Cannot create " + out);
                continue;
            }
            if (entry.isUnixSymlink()) continue;
            File parent = out.getParentFile();
            if (parent != null && !parent.isDirectory() && !parent.mkdirs()) {
                throw new IOException("Cannot create " + parent);
            }
            long size = 0;
            try (OutputStream os = new BufferedOutputStream(new FileOutputStream(out), BUFFER)) {
                byte[] buffer = new byte[BUFFER];
                int read;
                while ((read = zip.read(buffer)) > 0) {
                    os.write(buffer, 0, read);
                    size += read;
                }
            }
            written += size;
            if (entry.getTime() > 0) out.setLastModified(entry.getTime());
        }
        return written;
    }

    static long extractTar(TarArchiveInputStream tar, File destination,
                                   Hoi4Progress progress, String label) throws IOException {
        long written = 0;
        TarArchiveEntry entry;
        while ((entry = tar.getNextTarEntry()) != null) {
            String rawName = entry.getName();
            if (isUnsafeEntryName(rawName)) {
                throw new IOException("Archive entry escapes destination: " + rawName);
            }
            String name = sanitize(rawName);
            if (name == null) continue;
            File out = safeFile(destination, name);
            if (entry.isDirectory()) {
                if (!out.isDirectory() && !out.mkdirs()) throw new IOException("Cannot create " + out);
                continue;
            }
            if (entry.isSymbolicLink() || entry.isLink()) continue;
            File parent = out.getParentFile();
            if (parent != null && !parent.isDirectory() && !parent.mkdirs()) {
                throw new IOException("Cannot create " + parent);
            }
            long size = 0;
            try (OutputStream os = new BufferedOutputStream(new FileOutputStream(out), BUFFER)) {
                byte[] buffer = new byte[BUFFER];
                int read;
                while ((read = tar.read(buffer)) > 0) {
                    os.write(buffer, 0, read);
                    size += read;
                }
            }
            written += size;
            if (entry.getModTime() != null) out.setLastModified(entry.getModTime().getTime());
        }
        return written;
    }

    private static long extractSevenZ(Context context, Uri uri, File destination,
                                      long sourceSize, Hoi4Progress progress, String label)
            throws IOException {
        File temp = File.createTempFile("hoi4-", ".7z", context.getCacheDir());
        long written = 0;
        try {
            try (InputStream raw = open(context, uri);
                 CountingInputStream in = new CountingInputStream(raw, sourceSize, progress, label);
                 OutputStream out = new BufferedOutputStream(new FileOutputStream(temp), BUFFER)) {
                byte[] buffer = new byte[BUFFER];
                int read;
                while ((read = in.read(buffer)) > 0) out.write(buffer, 0, read);
            }
            try (SevenZFile sevenZ = new SevenZFile(temp)) {
                SevenZArchiveEntry entry;
                byte[] buffer = new byte[BUFFER];
                while ((entry = sevenZ.getNextEntry()) != null) {
                    String name = sanitize(entry.getName());
                    if (name == null) continue;
                    File out = safeFile(destination, name);
                    if (entry.isDirectory()) {
                        if (!out.isDirectory() && !out.mkdirs()) throw new IOException("Cannot create " + out);
                        continue;
                    }
                    File parent = out.getParentFile();
                    if (parent != null && !parent.isDirectory() && !parent.mkdirs()) {
                        throw new IOException("Cannot create " + parent);
                    }
                    long size = 0;
                    try (OutputStream os = new BufferedOutputStream(new FileOutputStream(out), BUFFER)) {
                        int read;
                        while ((read = sevenZ.read(buffer)) > 0) {
                            os.write(buffer, 0, read);
                            size += read;
                        }
                    }
                    written += size;
                    progress.onProgress(written, 0, name);
                }
            }
        } finally {
            temp.delete();
        }
        return written;
    }

    private static Format detect(Context context, Uri uri, String displayName) throws IOException {
        String name = displayName == null ? "" : displayName.toLowerCase(Locale.US);
        if (name.endsWith(".zip")) return Format.ZIP;
        if (name.endsWith(".7z")) return Format.SEVEN_Z;
        if (name.endsWith(".tar.gz") || name.endsWith(".tgz")) return Format.TAR_GZ;
        if (name.endsWith(".tar.xz") || name.endsWith(".txz")) return Format.TAR_XZ;
        if (name.endsWith(".tar.zst") || name.endsWith(".tzst")) return Format.TAR_ZST;
        if (name.endsWith(".tar")) return Format.TAR;

        try (InputStream in = open(context, uri)) {
            in.mark(600);
            byte[] head = new byte[512];
            int read = 0;
            while (read < head.length) {
                int n = in.read(head, read, head.length - read);
                if (n <= 0) break;
                read += n;
            }
            in.reset();
            if (read >= 4 && head[0] == 'P' && head[1] == 'K'
                    && (head[2] == 3 || head[2] == 5) && (head[3] == 4 || head[3] == 6)) {
                return Format.ZIP;
            }
            if (read >= 6 && head[0] == 0x37 && head[1] == 0x7A && head[2] == (byte) 0xBC
                    && head[3] == (byte) 0xAF && head[4] == 0x27 && head[5] == 0x1C) {
                return Format.SEVEN_Z;
            }
            if (read >= 2 && head[0] == (byte) 0x1F && head[1] == (byte) 0x8B) {
                return Format.TAR_GZ;
            }
            if (read >= 6 && head[0] == (byte) 0xFD && head[1] == '7' && head[2] == 'z'
                    && head[3] == 'X' && head[4] == 'Z' && head[5] == 0) {
                return Format.TAR_XZ;
            }
            if (read >= 4 && head[0] == 0x28 && head[1] == (byte) 0xB5
                    && head[2] == 0x2F && head[3] == (byte) 0xFD) {
                return Format.TAR_ZST;
            }
            if (read >= 262 && head[257] == 'u' && head[258] == 's' && head[259] == 't'
                    && head[260] == 'a' && head[261] == 'r') {
                return Format.TAR;
            }
        }
        throw new IOException("Unknown archive format; use ZIP, 7Z, TAR, TAR.GZ, TAR.XZ or TAR.ZST");
    }

    private static File safeFile(File destination, String name) throws IOException {
        File out = new File(destination, name);
        String base = destination.getCanonicalPath();
        String path = out.getCanonicalPath();
        if (!path.equals(base) && !path.startsWith(base + File.separator)) {
            throw new IOException("Archive entry escapes destination: " + name);
        }
        return out;
    }

    static String sanitize(String raw) {
        if (raw == null) return null;
        String name = raw.replace('\\', '/');
        while (name.startsWith("/")) name = name.substring(1);
        String[] parts = name.split("/");
        StringBuilder result = new StringBuilder();
        for (String part : parts) {
            if (part.isEmpty() || part.equals(".")) continue;
            if (part.equals("..")) return null;
            if (result.length() > 0) result.append('/');
            result.append(part);
        }
        return result.length() == 0 ? null : result.toString();
    }

    private static boolean isUnsafeEntryName(String raw) {
        if (raw == null) return false;
        String name = raw.replace('\\', '/');
        if (name.startsWith("/")) return true;
        for (String part : name.split("/")) {
            if (part.equals("..")) return true;
        }
        return false;
    }

    private static long querySize(Context context, Uri uri) {
        try (AssetFileDescriptor fd = context.getContentResolver().openAssetFileDescriptor(uri, "r")) {
            if (fd != null) return fd.getLength();
        } catch (Exception ignored) {
        }
        try (android.database.Cursor cursor = context.getContentResolver().query(
                uri, new String[]{OpenableColumns.SIZE}, null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) {
                int index = cursor.getColumnIndex(OpenableColumns.SIZE);
                if (index >= 0 && !cursor.isNull(index)) return cursor.getLong(index);
            }
        } catch (Exception ignored) {
        }
        return 0;
    }

    private static final class CountingInputStream extends FilterInputStream {
        private final long total;
        private final Hoi4Progress progress;
        private final String label;
        private long count;
        private long lastReport;

        CountingInputStream(InputStream in, long total, Hoi4Progress progress, String label) {
            super(in);
            this.total = total;
            this.progress = progress;
            this.label = label;
        }

        @Override
        public int read() throws IOException {
            int value = super.read();
            if (value >= 0) {
                count++;
                report();
            }
            return value;
        }

        @Override
        public int read(byte[] buffer, int offset, int length) throws IOException {
            int read = super.read(buffer, offset, length);
            if (read > 0) {
                count += read;
                report();
            }
            return read;
        }

        private void report() {
            if (progress != null && (count - lastReport >= 1048576 || count == total)) {
                lastReport = count;
                progress.onProgress(count, total, label);
            }
        }
    }
}
