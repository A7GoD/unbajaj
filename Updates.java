package unbajaj;

import android.app.Activity;
import android.app.NotificationManager;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.net.ConnectivityManager;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.system.ErrnoException;
import android.system.Os;
import android.view.View;
import android.widget.Button;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;
import java.io.File;
import java.io.IOException;
import java.lang.ref.WeakReference;
import java.net.NoRouteToHostException;
import java.net.UnknownHostException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import static android.Manifest.permission.ACCESS_NETWORK_STATE;
import static android.Manifest.permission.POST_NOTIFICATIONS;
import static unbajaj.Dashboard.MINT;
import static unbajaj.Dashboard.SOFT;

public final class Updates extends Activity {
    static final String ACTION_CHECK = "check";
    private static final int NOTIFICATION_PERMISSION = 1;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final ExecutorService NETWORK = Executors.newSingleThreadExecutor();
    private static final String READY = "Download verified. Tap Install update when you’re ready.";

    private State state;
    private Switch automatic;
    private Button notifications, check, download, install;
    private TextView status;
    private boolean waitingForInstallPermission;

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        state = (State) getLastNonConfigurationInstance();
        if (state == null) {
            state = new State();
            String path = saved == null ? null : saved.getString("download");
            if (path != null) {
                state.apk = new File(path);
                state.apkInode = saved.getLong("downloadInode");
                state.message = READY;
            }
        }
        waitingForInstallPermission = saved != null && saved.getBoolean("installPermission");
        state.screen = new WeakReference<>(this);

        Dashboard.Screen screen = new Dashboard.Screen(this);
        TextView title = screen.text("Updates", 28, MINT, 0);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setAccessibilityHeading(true);
        screen.text("Installed version: v" + Release.installed(this), 17, SOFT, 6);

        automatic = new Switch(this);
        automatic.setText("Check on app launch");
        automatic.setTextColor(0xfff0faf7);
        automatic.setTextSize(17);
        automatic.setMinHeight(screen.dp(48));
        automatic.setSwitchPadding(screen.dp(12));
        int[][] checked = {{android.R.attr.state_checked}, {}};
        automatic.setThumbTintList(new ColorStateList(checked, new int[]{MINT, SOFT}));
        automatic.setTrackTintList(new ColorStateList(checked, new int[]{0xff3c705e, 0xff334745}));
        screen.add(automatic, 22);
        screen.text("At most once a day, skipping offline launches. Updates contact only GitHub; no bike or ride data is shared.", 15, SOFT, 0);
        automatic.setChecked(UpdateJob.enabled(this));
        automatic.setOnClickListener(v -> {
            if (!UpdateJob.setEnabled(this, automatic.isChecked())) {
                automatic.setChecked(UpdateJob.enabled(this));
                Toast.makeText(this, "Couldn’t save the update setting. Try again.", Toast.LENGTH_SHORT).show();
            }
        });
        notifications = screen.button("Enable update notifications", false, 12, v -> enableNotifications());

        status = screen.text("", 17, SOFT, 24);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        check = screen.button("Check now", false, 12, v -> startCheck());
        download = screen.button("", true, 8, v -> state.start(getApplicationContext(), state.release));
        install = screen.button("Install update", true, 8, v -> installUpdate());
        render();
        if (saved == null) checkFromNotification(getIntent());
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        checkFromNotification(intent);
    }

    private void checkFromNotification(Intent intent) {
        if (ACTION_CHECK.equals(intent.getAction())) {
            UpdateJob.clearNotice(this);
            startCheck();
        }
    }

    private void startCheck() {
        if (state.busy) return;
        waitingForInstallPermission = false;
        state.start(getApplicationContext(), null);
    }

    @Override protected void onResume() {
        super.onResume();
        renderNotifications();
        if (waitingForInstallPermission && getPackageManager().canRequestPackageInstalls()) {
            waitingForInstallPermission = false;
            state.message = "Installation allowed. Tap Install update to continue.";
            render();
        }
    }

    @Override public Object onRetainNonConfigurationInstance() { return state; }

    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        if (state.apk != null) {
            out.putString("download", state.apk.getPath());
            out.putLong("downloadInode", state.apkInode);
        }
        out.putBoolean("installPermission", waitingForInstallPermission);
    }

    @Override protected void onDestroy() {
        if (state.screen.get() == this) state.screen.clear();
        super.onDestroy();
    }

    private void render() {
        status.setText(state.message);
        check.setEnabled(!state.busy);
        download.setVisibility(state.release != null && state.apk == null ? View.VISIBLE : View.GONE);
        download.setEnabled(!state.busy);
        if (state.release != null) download.setText("Download v" + state.release.version);
        install.setVisibility(state.apk != null ? View.VISIBLE : View.GONE);
    }

    private void renderNotifications() {
        boolean allowed = getSystemService(NotificationManager.class).areNotificationsEnabled();
        notifications.setVisibility(allowed ? View.GONE : View.VISIBLE);
    }

    private void enableNotifications() {
        SharedPreferences prefs = getPreferences(MODE_PRIVATE);
        if (checkSelfPermission(POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED &&
            (!prefs.getBoolean("askedNotifications", false) ||
                shouldShowRequestPermissionRationale(POST_NOTIFICATIONS))) {
            prefs.edit().putBoolean("askedNotifications", true).apply();
            requestPermissions(new String[]{POST_NOTIFICATIONS}, NOTIFICATION_PERMISSION);
            return;
        }
        try {
            startActivity(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName()));
        } catch (ActivityNotFoundException | SecurityException e) {
            Toast.makeText(this, "Open Unbajaj’s notification settings from Android Settings.", Toast.LENGTH_LONG).show();
        }
    }

    @Override public void onRequestPermissionsResult(int request, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(request, permissions, results);
        if (request == NOTIFICATION_PERMISSION) renderNotifications();
    }

    private void installUpdate() {
        if (state.apk == null || state.busy) return;
        if (Link.current != null) {
            state.message = "Disconnect the bike on Dashboard before installing.";
        } else if (state.apkInode == 0 || inode(state.apk) != state.apkInode) {
            state.apk = null;
            waitingForInstallPermission = false;
            state.message = "Download no longer available. Download the update again.";
        } else if (!getPackageManager().canRequestPackageInstalls()) {
            openInstallSettings();
        } else {
            try {
                UpdateFile.install(this);
                state.message = "Finish the update in Android’s installer.";
            } catch (RuntimeException e) {
                state.message = "Couldn’t open Android’s installer. Check that it’s available and try again.";
            }
        }
        render();
    }

    private void openInstallSettings() {
        try {
            startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.fromParts("package", getPackageName(), null)));
            waitingForInstallPermission = true;
            state.message = "Allow installs from Unbajaj in Settings, then return and tap Install update.";
        } catch (ActivityNotFoundException | SecurityException e) {
            state.message = "Couldn’t open install settings. Look for Install unknown apps in Android Settings.";
        }
    }

    // Downloads replace the shared cache path atomically; bind Install to the verified file.
    private static long inode(File apk) {
        try {
            return Os.stat(apk.getPath()).st_ino;
        } catch (ErrnoException e) {
            return 0;
        }
    }

    private static boolean offline(Context app) {
        ConnectivityManager connections = app.getSystemService(ConnectivityManager.class);
        return connections != null &&
            app.checkSelfPermission(ACCESS_NETWORK_STATE) == PackageManager.PERMISSION_GRANTED &&
            connections.getActiveNetwork() == null;
    }

    // Retain results across rotation. The worker holds only the app context and a weak UI reference.
    private static final class State {
        WeakReference<Updates> screen;
        Release release;
        File apk;
        long apkInode;
        boolean busy;
        String message = "Check GitHub for an update.";

        void start(Context app, Release requested) {
            if (busy) return;
            busy = true;
            release = requested;
            apk = null;
            message = requested == null ? "Checking for updates…" : "Downloading v" + requested.version + "…";
            refresh();
            NETWORK.execute(() -> {
                Release found = requested;
                File verified = null;
                String result;
                try {
                    if (offline(app)) {
                        result = "You’re offline. Reconnect and try again.";
                    } else if (requested == null) {
                        found = Release.check(app);
                        result = found == null ? "You’re up to date." : "Version v" + found.version + " is available.";
                    } else {
                        verified = requested.download(app);
                        result = READY;
                    }
                } catch (UnknownHostException | NoRouteToHostException e) {
                    result = "Can’t reach GitHub. Check your connection and try again.";
                } catch (IOException | RuntimeException e) {
                    result = requested == null ? "Couldn’t check for updates. Try again."
                        : "Couldn’t download or verify the update. Try again.";
                }
                Release checkedRelease = found;
                File downloaded = verified;
                long downloadedInode = downloaded == null ? 0 : inode(downloaded);
                String updateMessage = result;
                MAIN.post(() -> {
                    release = checkedRelease;
                    apk = downloaded;
                    apkInode = downloadedInode;
                    message = updateMessage;
                    busy = false;
                    refresh();
                });
            });
        }

        void refresh() {
            Updates activity = screen.get();
            if (activity != null && !activity.isFinishing()) activity.render();
        }
    }
}
