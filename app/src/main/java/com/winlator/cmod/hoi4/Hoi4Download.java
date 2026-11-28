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
import java.util.regex.Pattern;

import okhttp3.Call;
import okhttp3.Interceptor;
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

    private static final class Holder {
        private static final Hoi4Download INSTANCE = new Hoi4Download();
    }

    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService executor = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "hoi4-download");
        thread.setDaemon(true);
        return thread;
    });
    private final CopyOnWriteArrayList<Listener> listeners = new CopyOnWriteArrayList<>();
    private final AtomicBoolean cancelled = new AtomicBoolean(false);

    // The interceptor observes every Call the part downloader executes (also
    // across redirects), so cancel() can abort the socket immediately.
    private final OkHttpClient client = new OkHttpClient.Builder()
            .addInterceptor((Interceptor.Chain chain) -> {
                activeCall = chain.call();
                return chain.proceed(chain.request());
            })
            .build();

    private volatile Call activeCall;
    private volatile Status status = new Status(State.IDLE, 0, 0, 0, 0, "", null, null, false);
    private volatile File downloadDir;

    private Hoi4Download() {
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
        if (!begin(false, game.version)) return;
        executor.execute(() -> {
            try {
                installGame(context.getApplicationContext(), container, game);
            } catch (Exception e) {
                finishWithError(context, e);
            } finally {
                activeCall = null;
            }
        });
    }

    /** Downloads one mod archive and enables it in the container. */
    public void startMod(Context context, Container container, Hoi4Manifest.ModEntry mod) {
        if (context == null || container == null || mod == null) {
            throw new IllegalArgumentException("context, container and mod are required");
        }
        if (!begin(true, mod.id)) return;
        executor.execute(() -> {
            try {
                installMod(context.getApplicationContext(), container, mod);
            } catch (Exception e) {
                finishWithError(context, e);
            } finally {
                activeCall = null;
            }
        });
    }

    /** Aborts the current transfer; optionally drops the resumable part files. */
    public void cancel(boolean deleteParts) {
        cancelled.set(true);
        Call call = activeCall;
        if (call != null) call.cancel();
        if (deleteParts) {
            File dir = downloadDir;
            if (dir != null) FileUtils.delete(dir);
        }
    }

    private synchronized boolean begin(boolean mod, String versionId) {
        if (isActive(status.state)) return false;
        cancelled.set(false);
        activeCall = null;
        downloadDir = null;
        publish(new Status(State.DOWNLOADING, 0, 0, 0, 0, "", null, versionId, mod));
        return true;
    }

    private void installGame(Context context, Container container, Hoi4Manifest.Game game)
            throws IOException {
        for (Hoi4Version installed : new Hoi4Versions(context, container).list()) {
            if (game.version.equals(installed.getName()) || game.version.equals(installed.getId())) {
                Status current = status;
                publish(new Status(State.ALREADY_INSTALLED, 100, game.archiveSize, game.archiveSize,
                        current.bytesPerSecond, game.version, null, installed.getId(), false));
                return;
            }
        }

        File downloads = new File(context.getFilesDir(), DOWNLOAD_DIR);
        if (!downloads.isDirectory() && !downloads.mkdirs()) {
            throw new IOException("Cannot create " + downloads);
        }
        String id = safeName(game.version);
        File dir = new File(downloads, id);
        downloadDir = dir;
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
                game.parts, dir, cancelled, partProgress(false, game.version));
        throwIfCancelled();
        publish(State.VERIFYING, context.getString(R.string.hoi4_download_verifying));

        Status downloading = status;
        Hoi4Version installed = Hoi4Installer.installVersionFromParts(
                context, container, parts, game.archiveSize, game.version,
                (percent, message) -> publish(new Status(State.EXTRACTING, percent,
                        downloading.doneBytes, downloading.totalBytes, 0,
                        message, null, game.version, false)));
        throwIfCancelled();
        FileUtils.delete(dir);
        publish(new Status(State.DONE, 100, game.archiveSize, game.archiveSize,
                status.bytesPerSecond, installed.getName(), null, installed.getId(), false));
    }

    private void installMod(Context context, Container container, Hoi4Manifest.ModEntry mod)
            throws IOException {
        File downloads = new File(context.getFilesDir(), DOWNLOAD_DIR);
        String id = safeName(mod.id);
        File dir = new File(new File(downloads, MODS_DIR), id);
        downloadDir = dir;
        if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("Cannot create " + dir);

        Hoi4Manifest.Part part = new Hoi4Manifest.Part(mod.file, mod.sha256, mod.url, mod.size);
        List<Hoi4Manifest.Part> parts = new ArrayList<>();
        parts.add(part);
        // Hoi4PartDownloader resumes the .part file and verifies its SHA-256
        // before promoting it to the final name.
        List<File> files = new Hoi4PartDownloader(client).download(
                parts, dir, cancelled, partProgress(true, mod.name));
        throwIfCancelled();
        publish(State.VERIFYING, context.getString(R.string.hoi4_download_verifying));

        Status downloading = status;
        Hoi4Mods.Mod imported = Hoi4Mods.importMod(context, container,
                Uri.fromFile(files.get(0)), mod.file,
                (done, total, name) -> publish(new Status(State.EXTRACTING,
                        total > 0 ? (int) Math.min(100, done * 100 / total) : -1,
                        done, total, 0, name, null, mod.id, true)));
        throwIfCancelled();

        List<String> enabled = new ArrayList<>(Hoi4Mods.readEnabled(container));
        if (!enabled.contains(imported.entry())) enabled.add(imported.entry());
        Hoi4Mods.writeEnabled(container, enabled);
        Hoi4Prefs prefs = new Hoi4Prefs(context);
        List<String> saved = new ArrayList<>(prefs.getEnabledMods());
        if (!saved.contains(imported.entry())) saved.add(imported.entry());
        prefs.setEnabledMods(saved);

        publish(new Status(State.DONE, 100, Math.max(downloading.doneBytes, mod.size), mod.size,
                status.bytesPerSecond, imported.entry(), null, mod.id, true));
    }

    private Hoi4PartDownloader.Progress partProgress(boolean mod, String name) {
        return (done, total, bytesPerSecond, message) -> publish(new Status(State.DOWNLOADING,
                percent(done, total), done, total, bytesPerSecond,
                message == null || message.isEmpty() ? name : message, null, status.versionId, mod));
    }

    private void finishWithError(Context context, Exception e) {
        String message = e.getMessage();
        if (message == null || message.isEmpty()) message = e.getClass().getSimpleName();
        if (cancelled.get() || e instanceof InterruptedIOException || e instanceof InterruptedException) {
            publish(new Status(State.CANCELLED, status.percent, status.doneBytes,
                    status.totalBytes, status.bytesPerSecond,
                    context.getString(R.string.hoi4_cancel), null, status.versionId, status.mod));
            return;
        }
        publish(new Status(State.ERROR, status.percent, status.doneBytes, status.totalBytes,
                status.bytesPerSecond, status.message, message, status.versionId, status.mod));
    }

    private void throwIfCancelled() throws InterruptedIOException {
        if (cancelled.get()) throw new InterruptedIOException("Cancelled");
    }

    private void publish(State state, String message) {
        Status current = status;
        publish(new Status(state, current.percent, current.doneBytes, current.totalBytes,
                current.bytesPerSecond, message, null, current.versionId, current.mod));
    }

    private void publish(Status value) {
        status = value;
        main.post(() -> {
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

    private static String safeName(String value) {
        String name = UNSAFE.matcher(value == null ? "" : value).replaceAll("-");
        name = name.replaceAll("^-+", "").replaceAll("-+$", "");
        return name.isEmpty() ? "version" : name;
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
