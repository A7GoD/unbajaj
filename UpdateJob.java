package unbajaj;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import java.io.IOException;

final class UpdateJob {
    private static final Object LOCK = new Object();
    private static final long DAY_MS = 24 * 60 * 60 * 1000L;
    private static final String CHANNEL = "updates";
    private static final int NOTICE_ID = 2;
    private static Thread worker;
    private static long generation;

    private UpdateJob() {}

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences("updates", Context.MODE_PRIVATE);
    }

    static boolean enabled(Context context) {
        return prefs(context).getBoolean("automatic", true);
    }

    static boolean schedule(Context context) {
        Context app = context.getApplicationContext();
        synchronized (LOCK) {
            if (worker != null) return true;
            long request = generation;
            worker = new Thread(() -> check(app, request), "Update check");
            worker.start();
        }
        return true;
    }

    static boolean setEnabled(Context context, boolean enabled) {
        synchronized (LOCK) {
            prefs(context).edit().putBoolean("automatic", enabled).apply();
            if (!enabled) {
                generation++;
                if (worker != null) worker.interrupt();
                clearNotice(context);
            }
        }
        return true;
    }

    static void clearNotice(Context context) {
        context.getSystemService(NotificationManager.class).cancel(NOTICE_ID);
    }

    private static void check(Context app, long request) {
        try {
            SharedPreferences prefs = prefs(app);
            long now = System.currentTimeMillis();
            long elapsed = now - prefs.getLong("lastAttempt", 0);
            if (!enabled(app) || (elapsed >= 0 && elapsed < DAY_MS)) return;
            ConnectivityManager connectivity = app.getSystemService(ConnectivityManager.class);
            Network network = connectivity == null ? null : connectivity.getActiveNetwork();
            if (network == null) return;
            NetworkCapabilities capabilities = connectivity.getNetworkCapabilities(network);
            if (capabilities == null ||
                    !capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)) return;

            synchronized (LOCK) {
                if (request != generation) return;
                prefs.edit().putLong("lastAttempt", now).apply();
            }
            Release release = Release.check(app);
            synchronized (LOCK) {
                if (request == generation) notice(app, prefs, release);
            }
        } catch (IOException | RuntimeException ignored) {
            // Network and notification failures must never interrupt a ride.
        } finally {
            synchronized (LOCK) {
                worker = null;
            }
        }
    }

    private static void notice(Context context, SharedPreferences prefs, Release release) {
        if (release == null) {
            clearNotice(context);
            return;
        }
        String version = release.version;
        if (version.equals(prefs.getString("lastNotice", null))) return;
        clearNotice(context);
        if (context.checkSelfPermission(
                Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return;

        NotificationManager manager = context.getSystemService(NotificationManager.class);
        if (!manager.areNotificationsEnabled()) return;
        manager.createNotificationChannel(
            new NotificationChannel(CHANNEL, "App updates", NotificationManager.IMPORTANCE_LOW));
        NotificationChannel channel = manager.getNotificationChannel(CHANNEL);
        if (channel == null || channel.getImportance() == NotificationManager.IMPORTANCE_NONE) return;

        PendingIntent open = PendingIntent.getActivity(context, 0,
            new Intent(context, Updates.class).setAction("check"), PendingIntent.FLAG_IMMUTABLE);
        manager.notify(NOTICE_ID, new Notification.Builder(context, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_notify_more)
            .setContentTitle("Unbajaj update available")
            .setContentText("Version " + version + " is available")
            .setContentIntent(open)
            .setAutoCancel(true)
            .build());
        prefs.edit().putString("lastNotice", version).apply();
    }
}
