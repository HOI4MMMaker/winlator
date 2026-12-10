package com.winlator.cmod.hoi4;

import android.content.Context;

import com.winlator.cmod.container.Container;

import java.io.File;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;

/**
 * Watches a game launch for a hang: the process is alive, but the renderer
 * never reaches {@code Done creating device}, so the screen stays black.
 *
 * <p>Only the part of {@code system.log} written after the launch is
 * inspected, otherwise a marker from a previous run would hide the hang.</p>
 */
public final class Hoi4Hang {
    /** How long the game may take to create its device before we call it a hang. */
    public static final long TIMEOUT_MS = 3L * 60L * 1000L;
    /** A launch that returns faster than this is not judged. */
    public static final long MIN_ELAPSED_MS = 15L * 1000L;

    private static final String MARKER = "Done creating device";
    private static final long MAX_READ = 256L * 1024L;

    private Hoi4Hang() {
    }

    /** Remembers the current log size and start time before the game starts. */
    public static void start(Context context) {
        Hoi4Prefs prefs = new Hoi4Prefs(context);
        File log = logFile(context);
        prefs.setHangLogOffset(log != null && log.isFile() ? log.length() : 0L);
        prefs.setHangLaunchAt(System.currentTimeMillis());
    }

    public static boolean isPending(Context context) {
        return new Hoi4Prefs(context).getHangLaunchAt() > 0L;
    }

    public static long launchAt(Context context) {
        return new Hoi4Prefs(context).getHangLaunchAt();
    }

    public static void clear(Context context) {
        Hoi4Prefs prefs = new Hoi4Prefs(context);
        prefs.setHangLaunchAt(0L);
        prefs.setHangLogOffset(0L);
    }

    /** True when the renderer marker appeared after the launch. */
    public static boolean isFinished(Context context) {
        File log = logFile(context);
        if (log == null || !log.isFile()) return false;
        long offset = new Hoi4Prefs(context).getHangLogOffset();
        long length = log.length();
        long start = offset > 0L && offset <= length ? offset : 0L;
        long count = Math.min(MAX_READ, length - start);
        if (count <= 0L) return false;
        try (RandomAccessFile file = new RandomAccessFile(log, "r")) {
            file.seek(start);
            byte[] buffer = new byte[(int) count];
            int read = file.read(buffer);
            if (read <= 0) return false;
            return new String(buffer, 0, read, StandardCharsets.UTF_8).contains(MARKER);
        } catch (Exception e) {
            return false;
        }
    }

    private static File logFile(Context context) {
        Container container = Hoi4Installer.findContainer(context);
        if (container == null) return null;
        return new File(new File(Hoi4Mods.userDir(container), "logs"), "system.log");
    }
}
