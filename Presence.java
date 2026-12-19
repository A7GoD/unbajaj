package unbajaj;

import android.app.Activity;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.bluetooth.le.ScanFilter;
import android.companion.AssociationInfo;
import android.companion.AssociationRequest;
import android.companion.BluetoothDeviceFilter;
import android.companion.BluetoothLeDeviceFilter;
import android.companion.CompanionDeviceManager;
import android.companion.CompanionDeviceService;
import android.companion.DeviceNotAssociatedException;
import android.content.Context;
import android.content.Intent;
import android.content.IntentSender;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.widget.Toast;
import java.lang.ref.WeakReference;
import java.util.Locale;

import static android.Manifest.permission.BLUETOOTH_CONNECT;

/** System-managed observation of the bike selected in the app. Call on the main thread. */
@SuppressWarnings("deprecation") // The address-based observation API supports SDK 33–34.
public final class Presence extends CompanionDeviceService {
    private static final String ENABLED = "companion_enabled";
    private static final String WATCHED = "companion_address";
    private static final String ID = "companion_id";
    private static final String PAUSED = "companion_paused";
    private static final String ACCESS = "Allow Nearby devices access for auto-connect";
    private static final int SETUP_REQUEST = 220;
    private static Context app;
    private static SharedPreferences prefs;
    private static Setup pending;
    private static boolean nearby;
    private static String issue;
    private static final SharedPreferences.OnSharedPreferenceChangeListener BIKE_CHANGED =
        (preferences, key) -> {
            if (key == null || "address".equals(key)) checkSelectedBike();
        };

    private static void init(Context context) {
        if (prefs != null) return;
        app = context.getApplicationContext();
        prefs = app.getSharedPreferences("bike", 0);
        prefs.registerOnSharedPreferenceChangeListener(BIKE_CHANGED);
        checkSelectedBike();
        if (!active()) return;
        // Android persists the observer; re-register once to validate/restore it after restart.
        try {
            manager().startObservingDevicePresence(address());
        } catch (RuntimeException e) {
            clearObservation();
            issue = "Auto-connect setup is unavailable · Set up again";
        }
    }

    private static String address() {
        return prefs.getString("address", "").toUpperCase(Locale.ROOT);
    }

    private static String address(AssociationInfo association) {
        return association.getDeviceMacAddress() == null ? "" :
            association.getDeviceMacAddress().toString().toUpperCase(Locale.ROOT);
    }

    private static CompanionDeviceManager manager() {
        return app.getSystemService(CompanionDeviceManager.class);
    }

    private static boolean active() {
        return prefs.getBoolean(ENABLED, false) && address().equals(prefs.getString(WATCHED, null));
    }

    private static boolean allowed() {
        return app.checkSelfPermission(BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED;
    }

    private static void checkSelectedBike() {
        String selected = address();
        if (pending != null && !pending.address.equals(selected)) pending = null;
        String watched = prefs.getString(WATCHED, null);
        if (watched != null && !watched.equals(selected)) {
            issue = null;
            clearObservation();
            if (issue == null) issue = "Auto-connect is off for the new bike";
        } else if (watched != null && !prefs.getBoolean(ENABLED, false)) {
            clearObservation();
        }
    }

    private static void show(String message) {
        issue = message;
        Toast.makeText(app, message, Toast.LENGTH_LONG).show();
    }

    private static void clearObservation() {
        nearby = false;
        String watched = prefs.getString(WATCHED, null);
        prefs.edit().remove(ENABLED).remove(ID).remove(PAUSED).apply();
        if (watched == null) return;
        try {
            manager().stopObservingDevicePresence(watched);
        } catch (DeviceNotAssociatedException ignored) {
            // Removing the association also removes its observer.
        } catch (RuntimeException e) {
            // Retain the address so a later call can retry cleanup.
            issue = "Android could not stop watching for the bike";
            return;
        }
        prefs.edit().remove(WATCHED).apply();
    }

    public static boolean enabled(Context context) {
        init(context);
        return active();
    }

    public static void enable(Activity activity) {
        init(activity);
        checkSelectedBike();
        if (pending != null || active()) return;
        String selected = address();
        if (!BluetoothAdapter.checkBluetoothAddress(selected)) {
            show("Select your bike before enabling auto-connect");
            return;
        }
        if (!allowed()) {
            show(ACCESS);
            return;
        }
        CompanionDeviceManager cdm = manager();
        if (cdm == null || !app.getPackageManager().hasSystemFeature(
                PackageManager.FEATURE_COMPANION_DEVICE_SETUP)) {
            show("This phone does not support companion auto-connect");
            return;
        }
        if (prefs.contains(WATCHED)) {
            show("Android could not stop watching for the previous bike");
            return;
        }
        issue = null;
        try {
            for (AssociationInfo association : cdm.getMyAssociations()) {
                if (selected.equals(address(association))) {
                    observe(cdm, association, selected);
                    return;
                }
            }
            ScanFilter scan = new ScanFilter.Builder().setDeviceAddress(selected).build();
            AssociationRequest request = new AssociationRequest.Builder()
                // The exact classic filter also lets Android find a bonded, non-advertising bike.
                .addDeviceFilter(new BluetoothDeviceFilter.Builder().setAddress(selected).build())
                .addDeviceFilter(new BluetoothLeDeviceFilter.Builder().setScanFilter(scan).build())
                .setSingleDevice(true).build();
            pending = new Setup(activity, cdm, selected);
            cdm.associate(request, app.getMainExecutor(), pending);
        } catch (RuntimeException e) {
            pending = null;
            show(e instanceof SecurityException ? "Android denied companion setup" :
                "Could not set up auto-connect · Try again");
        }
    }

    private static void observe(CompanionDeviceManager cdm, AssociationInfo association,
                                String selected) {
        prefs.edit().putBoolean(ENABLED, true).putString(WATCHED, selected)
            .putInt(ID, association.getId()).remove(PAUSED).apply();
        try {
            cdm.startObservingDevicePresence(selected);
        } catch (RuntimeException e) {
            clearObservation();
            show(e instanceof SecurityException ? "Android denied bike presence access" :
                "Could not watch for the bike · Try again");
        }
    }

    private static final class Setup extends CompanionDeviceManager.Callback {
        private final WeakReference<Activity> activity;
        private final CompanionDeviceManager cdm;
        private final String address;

        Setup(Activity activity, CompanionDeviceManager cdm, String address) {
            this.activity = new WeakReference<>(activity);
            this.cdm = cdm;
            this.address = address;
        }

        @Override public void onAssociationPending(IntentSender sender) {
            if (pending != this || !address.equals(Presence.address())) return;
            Activity owner = activity.get();
            if (owner == null || owner.isFinishing() || owner.isDestroyed()) {
                onFailure(null);
                return;
            }
            try {
                owner.startIntentSenderForResult(sender, SETUP_REQUEST, null, 0, 0, 0);
            } catch (IntentSender.SendIntentException | RuntimeException e) {
                onFailure(null);
            }
        }

        @Override public void onAssociationCreated(AssociationInfo association) {
            boolean current = pending == this && address.equals(Presence.address());
            if (pending == this) pending = null;
            if (current && address.equals(Presence.address(association)) && allowed()) {
                observe(cdm, association, address);
                return;
            }
            // A late confirmation must not opt in after disable or a bike change.
            if (association.getId() != prefs.getInt(ID, -1)) {
                try { cdm.disassociate(association.getId()); }
                catch (RuntimeException ignored) {}
            }
            if (current) show(allowed() ? "Android returned a different bike" : ACCESS);
        }

        @Override public void onFailure(CharSequence error) {
            if (pending != this) return;
            pending = null;
            if (address.equals(Presence.address())) {
                show(allowed() ? "Auto-connect setup canceled or unsuccessful · Try again with the ignition on" :
                    ACCESS);
            }
        }
    }

    public static void disable(Context context) {
        init(context);
        pending = null;
        issue = null;
        clearObservation();
    }

    public static void pause(Context context) {
        init(context);
        if (active()) prefs.edit().putBoolean(PAUSED, true).apply();
    }

    public static void resume(Context context) {
        init(context);
        prefs.edit().remove(PAUSED).apply();
        if (active()) issue = null;
    }

    public static boolean nearby(Context context) {
        init(context);
        return active() && nearby;
    }

    public static String status(Context context) {
        init(context);
        if (pending != null) return "Confirm auto-connect in Android’s companion setup";
        if (active() && !allowed()) return ACCESS;
        if (issue != null) return issue;
        if (!active()) return "Auto-connect off";
        if (prefs.getBoolean(PAUSED, false)) return "Auto-connect paused until the bike leaves range";
        String name = prefs.getString("name", "your bike");
        return nearby ? "Auto-connect on · " + name + " nearby" : "Auto-connect on · Waiting for " + name;
    }

    private boolean matches(AssociationInfo association) {
        init(this);
        if (!active()) {
            checkSelectedBike();
            return false;
        }
        return association.getId() == prefs.getInt(ID, -1) && address().equals(address(association));
    }

    @Override public void onDeviceAppeared(AssociationInfo association) {
        if (!matches(association)) return;
        nearby = true;
        if (prefs.getBoolean(PAUSED, false) || Link.current != null) return;
        try {
            if (!allowed()) {
                show(ACCESS);
                return;
            }
            BluetoothManager bluetooth = getSystemService(BluetoothManager.class);
            BluetoothAdapter adapter = bluetooth == null ? null : bluetooth.getAdapter();
            if (adapter == null || adapter.getRemoteDevice(address()).getBondState() !=
                    BluetoothDevice.BOND_BONDED) {
                show("Pair the bike to use auto-connect");
                return;
            }
            startForegroundService(new Intent(this, Link.class).setAction("auto"));
            issue = null;
        } catch (SecurityException e) {
            show(allowed() ? "Android denied the automatic bike connection · Connect manually" : ACCESS);
        } catch (IllegalStateException e) {
            show("Android could not start auto-connect · Connect manually");
        }
    }

    @Override public void onDeviceDisappeared(AssociationInfo association) {
        if (!matches(association)) return;
        nearby = false;
        prefs.edit().remove(PAUSED).apply();
        Link link = Link.current;
        if (link != null) link.bikeGone();
    }
}
