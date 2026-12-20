package unbajaj;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.text.TextUtils;
import android.util.SizeF;
import android.widget.RemoteViews;

import app.unbajaj.v2.R;

import java.util.LinkedHashMap;
import java.util.Map;

public final class BikeWidget extends AppWidgetProvider {
    private enum State {
        SETUP(R.string.widget_no_bike, R.string.widget_setup, R.string.widget_setup,
            R.drawable.widget_bluetooth_off, null),
        OFFLINE(R.string.widget_offline, R.string.widget_connect, R.string.widget_connect,
            R.drawable.widget_bluetooth, QuickAction.CONNECT),
        CONNECTING(R.string.widget_connecting, R.string.widget_cancel, R.string.widget_cancel,
            R.drawable.widget_bluetooth_off, QuickAction.DISCONNECT),
        CONNECTED(R.string.widget_connected, R.string.widget_disconnect, R.string.widget_end_ride,
            R.drawable.widget_bluetooth_off, QuickAction.DISCONNECT),
        STOPPING(R.string.widget_stopping, R.string.widget_open, R.string.widget_open,
            R.drawable.widget_bluetooth, null);

        final int status;
        final int action;
        final int compactAction;
        final int icon;
        final String intentAction;

        State(int status, int action, int compactAction, int icon, String intentAction) {
            this.status = status;
            this.action = action;
            this.compactAction = compactAction;
            this.icon = icon;
            this.intentAction = intentAction;
        }

        static State read(Context context) {
            String address = context.getSharedPreferences("bike", Context.MODE_PRIVATE)
                .getString("address", null);
            if (TextUtils.isEmpty(address)) return SETUP;

            Link link = Link.current;
            if (link == null) return OFFLINE;
            if (link.isStopping()) return STOPPING;
            return link.ready() ? CONNECTED : CONNECTING;
        }
    }

    public static void refresh(Context context) {
        AppWidgetManager manager = AppWidgetManager.getInstance(context);
        int[] ids = manager.getAppWidgetIds(new ComponentName(context, BikeWidget.class));
        update(context, manager, ids);
    }

    @Override public void onUpdate(Context context, AppWidgetManager manager, int[] ids) {
        update(context, manager, ids);
    }

    @Override public void onAppWidgetOptionsChanged(Context context, AppWidgetManager manager,
            int id, Bundle options) {
        update(context, manager, new int[]{id});
    }

    private static void update(Context context, AppWidgetManager manager, int[] ids) {
        if (ids.length == 0) return;

        State state = State.read(context);
        Intent dashboard = new Intent(context, Dashboard.class)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP
                | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent dashboardTap = PendingIntent.getActivity(context, 0, dashboard,
            PendingIntent.FLAG_IMMUTABLE);
        PendingIntent actionTap = dashboardTap;
        if (state.intentAction != null) {
            Intent action = new Intent(context, QuickAction.class)
                .setAction(state.intentAction)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            actionTap = PendingIntent.getActivity(context, 0, action, PendingIntent.FLAG_IMMUTABLE);
        }

        String status = context.getString(state.status);
        String action = context.getString(state.action);
        String packageName = context.getPackageName();

        RemoteViews compact = new RemoteViews(packageName, R.layout.widget_compact);
        compact.setImageViewResource(R.id.widget_icon, state.icon);
        compact.setTextViewText(R.id.widget_action_label, context.getString(state.compactAction));
        compact.setContentDescription(R.id.widget_action,
            context.getString(R.string.widget_accessibility, status, action));
        compact.setOnClickPendingIntent(R.id.widget_action, actionTap);

        RemoteViews wide = new RemoteViews(packageName, R.layout.widget_wide);
        wide.setImageViewResource(R.id.widget_icon, state.icon);
        wide.setTextViewText(R.id.widget_action_label, action);
        wide.setContentDescription(R.id.widget_action, action);
        wide.setOnClickPendingIntent(R.id.widget_action, actionTap);
        wide.setTextViewText(R.id.widget_status_label, status);
        wide.setContentDescription(R.id.widget_status,
            context.getString(R.string.widget_accessibility, status,
                context.getString(R.string.widget_open_dashboard)));
        wide.setOnClickPendingIntent(R.id.widget_status, dashboardTap);

        // The launcher picks the largest fitting view; keep the wide threshold
        // low enough for narrow two-cell grids, with a one-cell fallback.
        Map<SizeF, RemoteViews> layouts = new LinkedHashMap<>();
        layouts.put(new SizeF(48, 48), compact);
        layouts.put(new SizeF(128, 48), wide);
        manager.updateAppWidget(ids, new RemoteViews(layouts));
    }
}
