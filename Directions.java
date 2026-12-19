package unbajaj;

import android.app.Notification;
import android.os.*;
import android.service.notification.*;
import android.util.Log;
import java.util.LinkedHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicLong;

public final class Directions extends NotificationListenerService {
    static Step step;
    static String state = "Waiting for notification access";
    private static String key;
    private static final String TAG = "UnbajajV2";
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final AtomicLong generation = new AtomicLong();
    private final LinkedHashMap<String, Notification> navigation = new LinkedHashMap<>();
    private Arrows arrows;
    private String lastStatus = "";
    private final Runnable stale = () -> {
        step = null;
        state = "Maps active · Waiting for a fresh update";
        lastStatus = "";
    };

    static boolean active() { return key != null; }

    private void clear(String message) {
        generation.incrementAndGet();
        main.removeCallbacks(stale);
        navigation.clear();
        key = null;
        step = null;
        state = message;
        lastStatus = "";
    }

    @Override public void onListenerConnected() {
        clear("Waiting for Google Maps");
        enqueue(() -> warmArrows());
        StatusBarNotification[] active = getActiveNotifications();
        if (active != null) for (StatusBarNotification n : active) onNotificationPosted(n);
    }

    @Override public void onListenerDisconnected() { clear("Notification access disconnected"); }
    @Override public void onDestroy() {
        clear("Notification access disconnected");
        worker.shutdownNow();
        super.onDestroy();
    }
    @Override public void onNotificationRemoved(StatusBarNotification n) {
        if (n == null || navigation.remove(n.getKey()) == null || !n.getKey().equals(key)) return;
        String latest = null;
        for (String candidate : navigation.keySet()) latest = candidate;
        if (latest == null) clear("Waiting for Google Maps");
        else read(latest, navigation.get(latest));
    }

    private static String get(Bundle b, String field) {
        if (b == null) return "";
        CharSequence value = b.getCharSequence(field);
        return value == null ? "" : value.toString();
    }

    @Override public void onNotificationPosted(StatusBarNotification n) {
        if (n == null || !"com.google.android.apps.maps".equals(n.getPackageName())) return;
        final Notification notification;
        try {
            notification = n.getNotification();
            if ((notification.flags & Notification.FLAG_GROUP_SUMMARY) != 0) {
                onNotificationRemoved(n);
                return;
            }
        } catch (RuntimeException e) { return; }
        boolean nav = "navigation".equals(notification.category) ||
            "navigation_status_notification_group".equals(notification.getGroup());
        if (notification.actions != null) for (Notification.Action action : notification.actions)
            if (action != null && "Exit navigation".equalsIgnoreCase(String.valueOf(action.title))) nav = true;
        if (!nav) {
            onNotificationRemoved(n);
            return;
        }

        navigation.remove(n.getKey());
        navigation.put(n.getKey(), notification);
        Link link = Link.current;
        if (link != null) link.cancelSimulation();
        read(n.getKey(), notification);
    }

    private void read(String notificationKey, Notification notification) {
        final long ticket = generation.incrementAndGet();
        if (!notificationKey.equals(key)) {
            main.removeCallbacks(stale);
            step = null;
            state = "Maps active · Reading instruction";
        }
        key = notificationKey;
        final Bundle extras;
        Bundle copied;
        try { copied = notification.extras == null ? new Bundle() : new Bundle(notification.extras); }
        catch (RuntimeException e) { copied = null; }
        extras = copied;
        enqueue(() -> {
            if (generation.get() != ticket) return;
            String instruction = "";
            Step result = null;
            try {
                warmArrows();
                if (generation.get() != ticket) return;
                instruction = arrows.match(notification);
            } catch (RuntimeException ignored) { }
            if (extras != null) {
                try {
                    result = Step.notification(get(extras, Notification.EXTRA_TITLE), get(extras, Notification.EXTRA_TEXT),
                        get(extras, Notification.EXTRA_BIG_TEXT), get(extras, "android.shortCriticalText"),
                        get(extras, "android.ongoingActivityNoti.primaryInfo"),
                        get(extras, "android.ongoingActivityNoti.secondaryInfo"), instruction);
                } catch (RuntimeException ignored) { result = null; }
            }
            final Step next = result;
            final String matched = instruction;
            main.post(() -> {
                if (generation.get() != ticket) return;
                step = next;
                state = next == null ? "Maps active · Unrecognized instruction" :
                    next.meters + " m   " + next.label;
                String status = matched + "|" + (next == null ? 0 : next.symbol);
                if (!status.equals(lastStatus)) {
                    Log.i(TAG, "matched symbol " + status);
                    lastStatus = status;
                }
                main.removeCallbacks(stale);
                main.postDelayed(stale, 60000);
            });
        });
    }

    private void warmArrows() {
        if (arrows != null) return;
        try {
            arrows = new Arrows(getApplicationContext());
            Log.i(TAG, "template count " + arrows.size());
        } catch (RuntimeException ignored) { arrows = null; }
    }

    private void enqueue(Runnable task) {
        try { worker.execute(task); }
        catch (RejectedExecutionException ignored) { }
    }
}
