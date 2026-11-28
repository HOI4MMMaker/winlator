package com.winlator.cmod.hoi4;

import okhttp3.Call;
import okhttp3.HttpUrl;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Pattern;

/**
 * Downloads manifest parts with Range resume, fsync and SHA-256 verification.
 * Temporary files are named {@code <name>.part} and are only renamed to their
 * final name once the complete file has been verified.
 */
public final class Hoi4PartDownloader {
    private static final int BUFFER_SIZE = 256 * 1024;
    private static final int MAX_REDIRECTS = 5;
    private static final int MAX_ATTEMPTS = 2;
    private static final long MAX_PART_BYTES = 2L * 1024 * 1024 * 1024;
    private static final Pattern SAFE_NAME = Pattern.compile("[A-Za-z0-9._-]+");
    private static final Pattern SHA256 = Pattern.compile("[0-9a-f]{64}");
    private static final char[] HEX = "0123456789abcdef".toCharArray();

    /** Progress callback; {@code done} includes bytes of all completed parts. */
    public interface Progress {
        void onProgress(long done, long total, long bytesPerSecond, String message);
    }

    private final OkHttpClient client;

    public Hoi4PartDownloader(OkHttpClient client) {
        if (client == null) throw new IllegalArgumentException("client");
        this.client = client;
    }

    /**
     * Downloads all parts into {@code dir} and returns the verified final files
     * in manifest order. Parts already present with the right size and hash are
     * reused without a request.
     */
    public List<File> download(List<Hoi4Manifest.Part> parts, File dir, AtomicBoolean cancelled,
                               Progress progress) throws IOException {
        if (parts == null || dir == null || cancelled == null) {
            throw new IllegalArgumentException("parts, dir and cancelled are required");
        }
        long total = 0;
        for (Hoi4Manifest.Part part : parts) {
            validate(part);
            total = addExact(total, part.size);
        }

        List<File> result = new ArrayList<>(parts.size());
        SpeedMeter speed = new SpeedMeter();
        long done = 0;
        for (Hoi4Manifest.Part part : parts) {
            if (cancelled.get()) throw new InterruptedIOException("Cancelled: " + part.name);
            File target = new File(dir, part.name);
            File partial = new File(dir, part.name + ".part");
            if (matches(target, part)) {
                done += part.size;
                report(progress, done, total, 0, part.name);
                result.add(target);
                continue;
            }
            delete(target);

            boolean verified = false;
            for (int attempt = 0; attempt < MAX_ATTEMPTS && !verified; attempt++) {
                long offset = partial.exists() ? partial.length() : 0;
                if (offset > part.size) {
                    delete(partial);
                    offset = 0;
                }
                fetch(part, partial, offset, done, total, cancelled, progress, speed);
                if (!matches(partial, part)) {
                    delete(partial);
                    if (attempt == MAX_ATTEMPTS - 1) {
                        throw new IOException("checksum mismatch for " + part.name);
                    }
                    continue;
                }
                Files.move(partial.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING);
                verified = true;
                done += part.size;
                report(progress, done, total, speed.bytesPerSecond(), part.name);
                result.add(target);
            }
        }
        return result;
    }

    /** Streams one part into its .part file. Network and cancel errors keep the partial file. */
    private void fetch(Hoi4Manifest.Part part, File partial, long offset, long completed, long total,
                       AtomicBoolean cancelled, Progress progress, SpeedMeter speed) throws IOException {
        // Redirects are handled here so the Range header is always carried over.
        OkHttpClient direct = client.newBuilder().followRedirects(false).build();
        Call call = null;
        long position = offset;
        boolean retriedRange = false;
        int redirects = 0;
        while (true) {
            if (cancelled.get()) throw new InterruptedIOException("Cancelled: " + part.name);
            Request.Builder builder = new Request.Builder().url(part.url).get();
            if (position > 0) builder.header("Range", "bytes=" + position + "-");
            call = direct.newCall(builder.build());
            Response response = call.execute();
            try {
                if (isRedirect(response.code())) {
                    String location = response.header("Location");
                    HttpUrl next = location == null ? null : response.request().url().resolve(location);
                    if (next == null) throw new IOException("Invalid redirect for " + part.name);
                    if (++redirects > MAX_REDIRECTS) throw new IOException("Too many redirects");
                    part = new Hoi4Manifest.Part(part.name, part.sha256, next.toString(), part.size);
                    continue;
                }
                if (response.code() == 416 && position > 0 && !retriedRange) {
                    delete(partial);
                    position = 0;
                    retriedRange = true;
                    continue;
                }
                if (!response.isSuccessful()) {
                    throw new IOException("HTTP " + response.code() + " for " + part.name);
                }

                long start = response.code() == 206 ? position : 0;
                if (start > part.size) throw new IOException("Invalid response range for " + part.name);
                long remaining = part.size - start;
                long length = response.body().contentLength();
                if (length > remaining) throw new IOException("Response larger than " + part.name);

                RandomAccessFile file = new RandomAccessFile(partial, "rw");
                try (InputStream in = response.body().byteStream()) {
                    file.setLength(start);
                    file.seek(start);
                    byte[] buffer = new byte[BUFFER_SIZE];
                    long written = 0;
                    while (true) {
                        if (cancelled.get()) {
                            call.cancel();
                            throw new InterruptedIOException("Cancelled: " + part.name);
                        }
                        int read = in.read(buffer);
                        if (read < 0) break;
                        if (written + read > remaining) {
                            throw new IOException("Response larger than " + part.name);
                        }
                        file.write(buffer, 0, read);
                        written += read;
                        speed.add(read);
                        report(progress, completed + start + written, total,
                                speed.bytesPerSecond(), part.name);
                    }
                    if (cancelled.get()) {
                        call.cancel();
                        throw new InterruptedIOException("Cancelled: " + part.name);
                    }
                    if (written != remaining) {
                        throw new IOException("Truncated response for " + part.name);
                    }
                    file.getFD().sync();
                } finally {
                    file.close();
                }
                return;
            } finally {
                response.close();
            }
        }
    }

    private static boolean isRedirect(int code) {
        return code == 300 || code == 301 || code == 302 || code == 303 || code == 307 || code == 308;
    }

    private static boolean matches(File file, Hoi4Manifest.Part part) throws IOException {
        if (!file.isFile() || file.length() != part.size) return false;
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] buffer = new byte[BUFFER_SIZE];
            try (FileInputStream in = new FileInputStream(file)) {
                int read;
                while ((read = in.read(buffer)) != -1) digest.update(buffer, 0, read);
            }
            StringBuilder hex = new StringBuilder(64);
            for (byte value : digest.digest()) {
                hex.append(HEX[(value >> 4) & 0xf]).append(HEX[value & 0xf]);
            }
            return part.sha256.equals(hex.toString());
        } catch (NoSuchAlgorithmException e) {
            throw new IOException("SHA-256 unavailable", e);
        }
    }

    private static void validate(Hoi4Manifest.Part part) throws IOException {
        if (part == null) throw new IOException("Null part");
        if (!SAFE_NAME.matcher(part.name).matches() || part.name.equals(".") || part.name.equals("..")) {
            throw new IOException("Unsafe part name: " + part.name);
        }
        if (!SHA256.matcher(part.sha256).matches()) throw new IOException("Invalid sha256: " + part.sha256);
        if (part.size <= 0 || part.size > MAX_PART_BYTES) throw new IOException("Invalid part size: " + part.size);
        if (part.url == null || part.url.isEmpty()) throw new IOException("Missing part url");
    }

    private static long addExact(long left, long right) throws IOException {
        try {
            return Math.addExact(left, right);
        } catch (ArithmeticException e) {
            throw new IOException("Part sizes overflow", e);
        }
    }

    private static void delete(File file) throws IOException {
        if (file.exists() && !file.delete()) throw new IOException("Cannot delete " + file);
    }

    private static void report(Progress progress, long done, long total, long bytesPerSecond,
                               String message) {
        if (progress != null) progress.onProgress(done, total, bytesPerSecond, message);
    }

    /** Exponential moving average of the transfer rate with a 2 s time constant. */
    private static final class SpeedMeter {
        private static final double WINDOW_MS = 2000.0;

        private long lastNanos;
        private long pendingBytes;
        private double average;

        void add(long count) {
            long now = System.nanoTime();
            if (lastNanos == 0L) {
                lastNanos = now;
                pendingBytes += count;
                return;
            }
            long elapsedMs = (now - lastNanos) / 1_000_000L;
            if (elapsedMs <= 0) {
                pendingBytes += count;
                return;
            }
            double instant = (pendingBytes + count) * 1000.0 / elapsedMs;
            double alpha = 1.0 - Math.exp(-elapsedMs / WINDOW_MS);
            average += (instant - average) * alpha;
            pendingBytes = 0;
            lastNanos = now;
        }

        long bytesPerSecond() {
            return (long) Math.max(0.0, average);
        }
    }
}
