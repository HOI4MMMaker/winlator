package com.winlator.cmod.hoi4;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;

import androidx.core.app.NotificationCompat;
import androidx.core.app.ServiceCompat;

import com.winlator.cmod.R;

import java.util.Locale;

/** Keeps a download alive and shows its progress in a foreground notification. */
public final class Hoi4DownloadService extends Service implements Hoi4Download.Listener {
    public static final String ACTION_CANCEL = "com.winlator.cmod.hoi4.DOWNLOAD_CANCEL";

    private static final String CHANNEL_ID = "hoi4_download";
    private static final int NOTIFICATION_ID = 0x484f4934;
    private static final long WAKE_LOCK_TIMEOUT_MS = 30L * 60L * 1000L;

    private NotificationManager notificationManager;
    private PowerManager.WakeLock wakeLock;
    private boolean started;

    public static void start(Context context) {
        Intent intent = new Intent(context, Hoi4DownloadService.class);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.startForegroundService(intent);
        } else {
            context.startService(intent);
        }
    }

    public static void stop(Context context) {
        context.stopService(new Intent(context, Hoi4DownloadService.class));
    }

    @Override
    public void onCreate() {
        super.onCreate();
        notificationManager = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && notificationManager != null) {
            NotificationChannel channel = new NotificationChannel(CHANNEL_ID,
                    getString(R.string.hoi4_download_channel), NotificationManager.IMPORTANCE_LOW);
            notificationManager.createNotificationChannel(channel);
        }
        startForeground(NOTIFICATION_ID, notification(R.string.hoi4_download_preparing));
        PowerManager power = (PowerManager) getSystemService(POWER_SERVICE);
        if (power != null) {
            wakeLock = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "hoi4:download");
            wakeLock.setReferenceCounted(false);
            wakeLock.acquire(WAKE_LOCK_TIMEOUT_MS);
        }
        Hoi4Download.get().addListener(this);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_CANCEL.equals(intent.getAction())) {
            Hoi4Download.get().cancel(false);
        }
        // A freshly started service may see IDLE, or a terminal status left by
        // the previous transfer: only active work is worth showing right now.
        Hoi4Download.Status initial = Hoi4Download.get().getStatus();
        if (isActive(initial.state) || initial.state == Hoi4Download.State.IDLE) {
            onStatus(initial);
        }
        return START_NOT_STICKY;
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onStatus(Hoi4Download.Status status) {
        Hoi4Download.State state = status.state;
        if (isActive(state)) {
            started = true;
        } else if (isTerminal(state) || (state == Hoi4Download.State.IDLE && started)) {
            finish();
            return;
        }
        Notification notification = notificationWith(status);
        if (notificationManager == null) {
            notificationManager = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        }
        if (notificationManager != null) notificationManager.notify(NOTIFICATION_ID, notification);
    }

    @Override
    public void onDestroy() {
        Hoi4Download.get().removeListener(this);
        releaseWakeLock();
        super.onDestroy();
    }

    private void finish() {
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE);
        stopSelf();
        releaseWakeLock();
    }

    private void releaseWakeLock() {
        PowerManager.WakeLock lock = wakeLock;
        if (lock != null && lock.isHeld()) lock.release();
        wakeLock = null;
    }

    private Notification notification(int textResId) {
        return builder(getString(textResId), -1).build();
    }

    private Notification notificationWith(Hoi4Download.Status status) {
        StringBuilder text = new StringBuilder();
        if (status.percent >= 0) {
            text.append(status.percent).append('%');
        }
        if (status.bytesPerSecond > 0) {
            if (text.length() > 0) text.append(" · ");
            text.append(rate(status.bytesPerSecond));
            String eta = eta(status.doneBytes, status.totalBytes, status.bytesPerSecond);
            if (!eta.isEmpty()) text.append(" · ").append(eta);
        }
        String message = status.message.isEmpty()
                ? getString(R.string.hoi4_download_preparing) : status.message;
        if (text.length() > 0) text.append(" · ");
        text.append(message);
        return builder(text.toString(), status.percent).build();
    }

    private NotificationCompat.Builder builder(String text, int percent) {
        Intent cancelIntent = new Intent(this, Hoi4DownloadService.class).setAction(ACTION_CANCEL);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE;
        PendingIntent cancel = PendingIntent.getService(this, 0, cancelIntent, flags);
        return new NotificationCompat.Builder(this, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.stat_sys_download)
                .setContentTitle(getString(R.string.hoi4_download_notification_title))
                .setContentText(text)
                .setProgress(100, Math.max(0, percent), percent < 0)
                .setOngoing(true)
                .addAction(android.R.drawable.ic_delete, getString(R.string.hoi4_cancel), cancel);
    }

    private static boolean isActive(Hoi4Download.State state) {
        return state == Hoi4Download.State.MANIFEST || state == Hoi4Download.State.DOWNLOADING
                || state == Hoi4Download.State.VERIFYING || state == Hoi4Download.State.EXTRACTING;
    }

    private static boolean isTerminal(Hoi4Download.State state) {
        return state == Hoi4Download.State.DONE || state == Hoi4Download.State.ERROR
                || state == Hoi4Download.State.CANCELLED
                || state == Hoi4Download.State.ALREADY_INSTALLED;
    }

    private static String rate(long bytesPerSecond) {
        double mb = bytesPerSecond / 1048576.0;
        if (mb >= 1.0) return String.format(Locale.US, "%.1f MB/s", mb);
        return String.format(Locale.US, "%.0f KB/s", bytesPerSecond / 1024.0);
    }

    private static String eta(long done, long total, long bytesPerSecond) {
        if (total <= done || bytesPerSecond <= 0) return "";
        long seconds = (total - done) / bytesPerSecond;
        if (seconds < 60) return "~" + Math.max(1, seconds) + "s";
        return "~" + ((seconds + 59) / 60) + "min";
    }
}
