package com.winlator.cmod.hoi4;

import android.content.Context;
import android.util.Log;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Saves the last uncaught exception so the launcher can offer to report it.
 *
 * <p>The system crash dialog is left untouched: our handler writes the trace
 * and then delegates to the previous handler.</p>
 */
public final class Hoi4Crash {
    private static final String TAG = "Hoi4Crash";
    private static final String DIR = "crash";
    private static final String FILE = "last-crash.txt";
    private static final int MAX_READ = 256 * 1024;

    private static boolean installed;

    private Hoi4Crash() {
    }

    public static synchronized void install(Context context) {
        if (installed) return;
        installed = true;
        final Context app = context.getApplicationContext();
        final Thread.UncaughtExceptionHandler previous =
                Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((thread, error) -> {
            try {
                write(app, format(thread, error, System.currentTimeMillis()));
            } catch (Throwable t) {
                Log.w(TAG, "Cannot save the crash report", t);
            }
            if (previous != null) previous.uncaughtException(thread, error);
        });
    }

    static String format(Thread thread, Throwable error, long now) {
        StringWriter buffer = new StringWriter();
        PrintWriter out = new PrintWriter(buffer);
        out.println("Time: " + new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
                .format(new Date(now)));
        out.println("Thread: " + (thread == null ? "?" : thread.getName()));
        out.println();
        if (error != null) error.printStackTrace(out);
        out.flush();
        return buffer.toString();
    }

    private static void write(Context context, String text) throws IOException {
        File dir = new File(context.getFilesDir(), DIR);
        if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("cannot create " + dir);
        File tmp = new File(dir, FILE + ".tmp");
        try (Writer out = new OutputStreamWriter(new FileOutputStream(tmp),
                StandardCharsets.UTF_8)) {
            out.write(text);
        }
        File target = new File(dir, FILE);
        if (!tmp.renameTo(target)) {
            //noinspection ResultOfMethodCallIgnored
            target.delete();
            if (!tmp.renameTo(target)) throw new IOException("cannot replace " + target);
        }
    }

    public static File file(Context context) {
        return new File(new File(context.getFilesDir(), DIR), FILE);
    }

    public static boolean hasReport(Context context) {
        File file = file(context);
        return file.isFile() && file.length() > 0;
    }

    /** Text of the last crash, or an empty string. */
    public static String read(Context context) {
        File file = file(context);
        if (!file.isFile()) return "";
        try (InputStream in = new FileInputStream(file)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int count;
            while ((count = in.read(buffer)) > 0 && out.size() < MAX_READ) {
                out.write(buffer, 0, count);
            }
            return out.toString(StandardCharsets.UTF_8.name());
        } catch (IOException e) {
            return "";
        }
    }

    public static void clear(Context context) {
        //noinspection ResultOfMethodCallIgnored
        file(context).delete();
    }
}
