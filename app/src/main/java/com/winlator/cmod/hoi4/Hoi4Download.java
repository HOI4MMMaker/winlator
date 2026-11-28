package com.winlator.cmod.hoi4;

import android.content.Context;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;

import com.winlator.cmod.R;
import com.winlator.cmod.container.Container;
import com.winlator.cmod.core.FileUtils;

import java.io.File;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.regex.Pattern;

import okhttp3.Call;
import okhttp3.OkHttpClient;

/**
 * Single owner of background game/mod downloads.
 *
 * <p>Part files live in {@code filesDir/downloads/<version>/} so a download can
 * be resumed after the process dies.  All callbacks are delivered on the main
 * thread; at most one operation runs at a time.</p>
 */
public final class Hoi4Download {
    /** Headroom kept in addition to the archive and its installed size. */
    public static final long MARGIN_BYTES = 512L * 1024 * 1024;

    private static final String DOWNLOAD_DIR = "downloads";
    private static final String MODS_DIR = "mods";
    private static final Pattern UNSAFE = Pattern.compile("[^A-Za-z0-9._-]+");

    public enum State {
        IDLE, MANIFEST, DOWNLOADING, VERIFYING, EXTRACTING,
        DONE, ALREADY_INSTALLED, ERROR, CANCELLED
    }

    /** Immutable snapshot delivered to listeners; byte counters are cumulative. */
    public static final class Status {
        public final State state;
        public final int percent;
        public final long doneBytes;
        public final long totalBytes;
        public final long bytesPerSecond;
        public final String message;
        public final String error;
        public final String versionId;
        public final boolean mod;

        public Status(State state, int percent, long doneBytes, long totalBytes,
                      long bytesPerSecond, String message, String error,
                      String versionId, boolean mod) {
            this.state = state;
            this.percent = percent;
            this.doneBytes = doneBytes;
            this.totalBytes = totalBytes;
            this.bytesPerSecond = bytesPerSecond;
            this.message = message == null ? "" : message;
            this.error = error;
            this.versionId = versionId;
            this.mod = mod;
        }

        public State getState() { return state; }
        public int getPercent() { return percent; }
        public long getDoneBytes() { return doneBytes; }
        public long getTotalBytes() { return totalBytes; }
        public long getBytesPerSecond() { return bytesPerSecond; }
        public String getMessage() { return message; }
        public String getError() { return error; }
        public String getVersionId() { return versionId; }
        public boolean isMod() { return mod; }
    }

    public interface Listener {
        void onStatus(Status status);
    }

    /** Indirection for the main thread, so the pure logic is testable on a JVM. */
    interface Scheduler {
        void post(Runnable runnable);
    }

    /** State of one transfer; cancellation never leaks into the next one. */
    private static final class Operation {
        final long id;
        final boolean mod;
        final String versionId;
        final AtomicBoolean cancelled = new AtomicBoolean(false);
        final AtomicBoolean deleteParts = new AtomicBoolean(false);
        volatile Call call;
        volatile File dir;

        Operation(long id, boolean mod, String versionId) {
            this.id = id;
            this.mod = mod;
            this.versionId = versionId;
        }
    }

    private static final class Holder {
        private static final Hoi4Download INSTANCE = new Hoi4Download();
    }

    private final Scheduler scheduler;
    private final ExecutorService executor = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "hoi4-download");
        thread.setDaemon(true);
        return thread;
    });
    private final ThreadLocal<Operation> running = new ThreadLocal<>();
    private final CopyOnWriteArrayList<Listener> listeners = new CopyOnWriteArrayList<>();
    private final AtomicLong generation = new AtomicLong();
    private final Object operationLock = new Object();

    // The interceptor observes every Call the part downloader executes (also
    // across redirects), so cancel() can abort the socket immediately.
    private final OkHttpClient client = new OkHttpClient.Builder()
            .addInterceptor(chain -> {
                Operation op = running.get();
                if (op != null) op.call = chain.call();
                return chain.proceed(chain.request());
            })
            .build();

    private volatile Operation operation;
    private volatile Context appContext;
    private volatile Status status = new Status(State.IDLE, 0, 0, 0, 0, "", null, null, false);

    private Hoi4Download() {
        this(runnable -> new Handler(Looper.getMainLooper()).post(runnable));
    }

    Hoi4Download(Scheduler scheduler) {
        this.scheduler = scheduler;
    }

    public static Hoi4Download get() {
        return Holder.INSTANCE;
    }

    /** Space needed to download the missing archive bytes and unpack them. */
    public static long requiredFree(long archiveSize, long alreadyOnDisk, long installedSize) {
        long missing = Math.max(0L, archiveSize - Math.max(0L, alreadyOnDisk));
        return addSaturated(addSaturated(missing, Math.max(0L, installedSize)), MARGIN_BYTES);
    }

    public Status getStatus() {
        return status;
    }

    public void addListener(Listener listener) {
        if (listener != null && !listeners.contains(listener)) listeners.add(listener);
    }

    public void removeListener(Listener listener) {
        if (listener != null) listeners.remove(listener);
    }

    /** Starts (or resumes) the download of a game version described by the manifest. */
    public void startGame(Context context, Container container, Hoi4Manifest.Game game) {
        if (context == null || container == null || game == null) {
            throw new IllegalArgumentException("context, container and game are required");
        }
        Context app = context.getApplicationContext();
        appContext = app;
        Operation op = begin(false, game.version);
        if (op == null) return;
        executor.execute(() -> {
            running.set(op);
            try {
                installGame(app, container, game, op);
            } catch (Exception e) {
                finishWithError(app, op, e);
            } finally {
                running.remove();
                op.call = null;
                deleteParts(op);
            }
        });
    }

    /** Downloads one mod archive and enables it in the container. */
    public void startMod(Context context, Container container, Hoi4Manifest.ModEntry mod) {
        if (context == null || container == null || mod == null) {
            throw new IllegalArgumentException("context, container and mod are required");
        }
        Context app = context.getApplicationContext();
        appContext = app;
        Operation op = begin(true, mod.id);
        if (op == null) return;
        executor.execute(() -> {
            running.set(op);
            try {
                installMod(app, container, mod, op);
            } catch (Exception e) {
                finishWithError(app, op, e);
            } finally {
                running.remove();
                op.call = null;
                deleteParts(op);
            }
        });
    }

    /** Aborts the current transfer; optionally drops the resumable part files. */
    public void cancel(boolean deleteParts) {
        Operation op;
        synchronized (operationLock) {
            op = operation;
            if (op == null) return;
            op.cancelled.set(true);
            if (deleteParts) op.deleteParts.set(true);
        }
        Call call = op.call;
        if (call != null) call.cancel();
        Status current = status;
        if (current.state == State.CANCELLED) return;
        Context context = appContext;
        String message = context == null ? null : context.getString(R.string.hoi4_cancel);
        // Published immediately: listeners and the service must not keep
        // showing an active transfer while the worker is unwinding.
        publish(null, new Status(State.CANCELLED, current.percent, current.doneBytes,
                current.totalBytes, current.bytesPerSecond, message, null,
                op.versionId, op.mod));
    }

    /** Returns null when another (non-cancelled) transfer is still active. */
    Operation begin(boolean mod, String versionId) {
        synchronized (operationLock) {
            Operation current = operation;
            if (current != null && isActive(status.state) && !current.cancelled.get()) return null;
            Operation next = new Operation(generation.incrementAndGet(), mod, versionId);
            operation = next;
            publish(next, new Status(State.DOWNLOADING, 0, 0, 0, 0, "", null, versionId, mod));
            return next;
        }
    }

    private void installGame(Context context, Container container,
                             Hoi4Manifest.Game game, Operation op) throws IOException {
        for (Hoi4Version installed : new Hoi4Versions(context, container).list()) {
            if (game.version.equals(installed.getName()) || game.version.equals(installed.getId())) {
                publish(op, new Status(State.ALREADY_INSTALLED, 100,
                        game.archiveSize, game.archiveSize, 0, game.version, null,
                        installed.getId(), false));
                return;
            }
        }
        throwIfCancelled(op);

        File downloads = new File(context.getFilesDir(), DOWNLOAD_DIR);
        if (!downloads.isDirectory() && !downloads.mkdirs()) {
            throw new IOException("Cannot create " + downloads);
        }
        String id = requireSafeName(game.version);
        File dir = downloadDir(downloads, id);
        op.dir = dir;
        removeOtherDownloads(downloads, id);
        if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("Cannot create " + dir);

        long onDisk = alreadyOnDisk(dir, game.parts);
        long required = requiredFree(game.archiveSize, onDisk, game.installedSize);
        File root = container.getRootDir();
        if (root == null) throw new IOException(context.getString(R.string.hoi4_container_required));
        long available = Math.min(Hoi4Installer.freeBytes(root), Hoi4Installer.freeBytes(downloads));
        if (available < required) {
            throw new IOException(context.getString(R.string.hoi4_no_space));
        }

        List<File> parts = new Hoi4PartDownloader(client).download(
                game.parts, dir, op.cancelled, partProgress(op, false, game.version));
        throwIfCancelled(op);
        publish(op, State.VERIFYING, context.getString(R.string.hoi4_download_verifying));

        Status downloading = status;
        Hoi4Version installed = Hoi4Installer.installVersionFromParts(
                context, container, parts, game.archiveSize, game.version,
                (percent, message) -> publish(op, new Status(State.EXTRACTING, percent,
                        downloading.doneBytes, downloading.totalBytes, 0,
                        message, null, game.version, false)));
        if (op.cancelled.get()) {
            // Hoi4Installer cannot be interrupted mid-extraction through its
            // API; don't leave a version the user has already cancelled.
            if (installed != null) new Hoi4Versions(context, container).delete(installed);
            throw new InterruptedIOException("Cancelled");
        }
        FileUtils.delete(dir);
        publish(op, new Status(State.DONE, 100, game.archiveSize, game.archiveSize,
                status.bytesPerSecond, installed.getName(), null, installed.getId(), false));
    }

    private void installMod(Context context, Container container,
                            Hoi4Manifest.ModEntry mod, Operation op) throws IOException {
        File downloads = new File(context.getFilesDir(), DOWNLOAD_DIR);
        File modsRoot = new File(downloads, MODS_DIR);
        String id = requireSafeName(mod.id);
        File dir = downloadDir(modsRoot, id);
        op.dir = dir;
        if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("Cannot create " + dir);

        Hoi4Manifest.Part part = new Hoi4Manifest.Part(mod.file, mod.sha256, mod.url, mod.size);
        List<Hoi4Manifest.Part> parts = new ArrayList<>();
        parts.add(part);
        // Hoi4PartDownloader resumes the .part file and verifies its SHA-256
        // before promoting it to the final name.
        List<File> files = new Hoi4PartDownloader(client).download(
                parts, dir, op.cancelled, partProgress(op, true, mod.name));
        throwIfCancelled(op);
        publish(op, State.VERIFYING, context.getString(R.string.hoi4_download_verifying));

        Status downloading = status;
        Hoi4Mods.Mod imported = Hoi4Mods.importMod(context, container,
                Uri.fromFile(files.get(0)), mod.file,
                (done, total, name) -> publish(op, new Status(State.EXTRACTING,
                        total > 0 ? (int) Math.min(100, done * 100 / total) : -1,
                        done, total, 0, name, null, mod.id, true)));
        throwIfCancelled(op);

        List<String> enabled = new ArrayList<>(Hoi4Mods.readEnabled(container));
        if (!enabled.contains(imported.entry())) enabled.add(imported.entry());
        Hoi4Mods.writeEnabled(container, enabled);
        Hoi4Prefs prefs = new Hoi4Prefs(context);
        List<String> saved = new ArrayList<>(prefs.getEnabledMods());
        if (!saved.contains(imported.entry())) saved.add(imported.entry());
        prefs.setEnabledMods(saved);

        // The archive is only needed for this install; keeping EaW's 1.4 GB
        // zip around would waste space on the phone.
        FileUtils.delete(dir);

        publish(op, new Status(State.DONE, 100, Math.max(downloading.doneBytes, mod.size), mod.size,
                status.bytesPerSecond, imported.entry(), null, mod.id, true));
    }

    private Hoi4PartDownloader.Progress partProgress(Operation op, boolean mod, String name) {
        return (done, total, bytesPerSecond, message) -> publish(op, new Status(State.DOWNLOADING,
                percent(done, total), done, total, bytesPerSecond,
                message == null || message.isEmpty() ? name : message, null, op.versionId, mod));
    }

    private void finishWithError(Context context, Operation op, Exception e) {
        if (op.cancelled.get() || e instanceof InterruptedIOException
                || e instanceof InterruptedException) {
            if (status.state == State.CANCELLED) return;
            String message = context == null ? null : context.getString(R.string.hoi4_cancel);
            publish(op, new Status(State.CANCELLED, status.percent, status.doneBytes,
                    status.totalBytes, status.bytesPerSecond, message, null,
                    op.versionId, op.mod));
            return;
        }
        String message = e.getMessage();
        if (message == null || message.isEmpty()) message = e.getClass().getSimpleName();
        publish(op, new Status(State.ERROR, status.percent, status.doneBytes, status.totalBytes,
                status.bytesPerSecond, status.message, message, op.versionId, op.mod));
    }

    private static void throwIfCancelled(Operation op) throws InterruptedIOException {
        if (op.cancelled.get()) throw new InterruptedIOException("Cancelled");
    }

    private static void deleteParts(Operation op) {
        File dir = op.dir;
        if (op.deleteParts.get() && dir != null) FileUtils.delete(dir);
    }

    private void publish(Operation op, State state, String message) {
        Status current = status;
        publish(op, new Status(state, current.percent, current.doneBytes, current.totalBytes,
                current.bytesPerSecond, message, null, current.versionId, current.mod));
    }

    private void publish(Operation op, Status value) {
        if (op != null) {
            if (op.id != generation.get()) return; // stale worker after cancel/restart
            if (op.cancelled.get() && isActive(value.state)) return;
        }
        status = value;
        scheduler.post(() -> {
            for (Listener listener : listeners) listener.onStatus(value);
        });
    }

    private static boolean isActive(State state) {
        return state == State.MANIFEST || state == State.DOWNLOADING
                || state == State.VERIFYING || state == State.EXTRACTING;
    }

    private static int percent(long done, long total) {
        if (total <= 0) return -1;
        if (done >= total) return 100;
        return (int) (done * 100 / total);
    }

    private static long addSaturated(long left, long right) {
        long sum = left + right;
        if ((sum ^ left) < 0 && (sum ^ right) < 0) return Long.MAX_VALUE;
        return sum;
    }

    /** Rejects empty names and pure dot segments, which resolve to a parent. */
    static String safeName(String value) {
        String name = UNSAFE.matcher(value == null ? "" : value).replaceAll("-");
        name = name.replaceAll("^[.-]+", "").replaceAll("[.-]+$", "");
        if (name.isEmpty()) throw new IllegalArgumentException("Unsafe download name: " + value);
        return name;
    }

    /** Manifest fields are validated by IOException so callers get one error path. */
    private static String requireSafeName(String value) throws IOException {
        try {
            return safeName(value);
        } catch (IllegalArgumentException e) {
            throw new IOException(e.getMessage(), e);
        }
    }

    /** Resolves a download directory and verifies it cannot escape its parent. */
    static File downloadDir(File base, String name) throws IOException {
        File dir = new File(base, name);
        String root = base.getCanonicalPath();
        String path = dir.getCanonicalPath();
        if (!path.startsWith(root + File.separator)) {
            throw new IOException("Unsafe download directory: " + name);
        }
        return dir;
    }

    private static long alreadyOnDisk(File dir, List<Hoi4Manifest.Part> parts) {
        long result = 0;
        for (Hoi4Manifest.Part part : parts) {
            File complete = new File(dir, part.name);
            if (complete.isFile() && complete.length() == part.size) {
                result = addSaturated(result, part.size);
                continue;
            }
            File partial = new File(dir, part.name + ".part");
            if (partial.isFile()) {
                result = addSaturated(result, Math.min(part.size, partial.length()));
            }
        }
        return result;
    }

    private static void removeOtherDownloads(File downloads, String keep) {
        File[] children = downloads.listFiles();
        if (children == null) return;
        for (File child : children) {
            if (child.isDirectory() && !child.getName().equals(keep)
                    && !child.getName().equals(MODS_DIR)) {
                FileUtils.delete(child);
            }
        }
    }
}
