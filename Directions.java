package unbajaj;

import android.app.Notification;
import android.os.*;
import android.service.notification.*;

public final class Directions extends NotificationListenerService {
    static Step step;
    static String state = "Waiting for notification access";
    private String key;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable stale = () -> clear("Waiting for a fresh Maps update");

    private void clear(String message) {
        main.removeCallbacks(stale);
        key = null;
        step = null;
        state = message;
    }

    @Override public void onListenerConnected() {
        clear("Waiting for Google Maps");
        StatusBarNotification[] active = getActiveNotifications();
        if (active != null) for (StatusBarNotification n : active) onNotificationPosted(n);
    }

    @Override public void onListenerDisconnected() { clear("Notification access disconnected"); }
    @Override public void onNotificationRemoved(StatusBarNotification n) {
        if (n.getKey().equals(key)) clear("Waiting for Google Maps");
    }

    private static String get(Bundle b, String field) {
        CharSequence value = b.getCharSequence(field);
        return value == null ? "" : value.toString();
    }

    @Override public void onNotificationPosted(StatusBarNotification n) {
        if (!"com.google.android.apps.maps".equals(n.getPackageName())) return;
        Notification a = n.getNotification();
        boolean nav = "navigation".equals(a.category) ||
            "navigation_status_notification_group".equals(a.getGroup());
        if (a.actions != null) for (Notification.Action action : a.actions)
            if (action != null && "Exit navigation".equalsIgnoreCase(String.valueOf(action.title))) nav = true;
        if (!nav) {
            onNotificationRemoved(n);
            return;
        }
        Bundle b = a.extras;
        Step next = Step.notification(get(b, Notification.EXTRA_TITLE), get(b, Notification.EXTRA_TEXT),
            get(b, Notification.EXTRA_BIG_TEXT), get(b, "android.shortCriticalText"),
            get(b, "android.ongoingActivityNoti.primaryInfo"), get(b, "android.ongoingActivityNoti.secondaryInfo"), "");
        main.removeCallbacks(stale);
        key = n.getKey();
        step = next;
        state = next == null ? "Maps active · Unrecognized instruction" :
            next.meters + " m   " + next.label;
        main.postDelayed(stale, 60000);
    }
}
