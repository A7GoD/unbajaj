package unbajaj;

import android.app.*;
import android.bluetooth.*;
import android.bluetooth.le.*;
import android.content.*;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.*;
import android.provider.Settings;
import android.view.*;
import android.widget.*;
import java.util.*;
import static android.Manifest.permission.*;

public final class Dashboard extends Activity {
    static final int MINT = 0xffa5f5cd, SOFT = 0xffb6c9c6;
    private SharedPreferences prefs;
    private BluetoothAdapter adapter;
    private Screen screen;
    private TextView bike, status, maps, sent, diagnostics, simulatorStatus, simulatorStep, simulatorDetails, autoStatus;
    private Button connect, change, access, autoConnect, chooseTurn, playTurn, playAll, stopSimulation;
    private int turnIndex;
    private final Handler main = new Handler(Looper.getMainLooper());
    private AlertDialog picker, simulatorDialog;
    private BluetoothLeScanner scanner;
    private final ArrayList<BluetoothDevice> found = new ArrayList<>();
    private ArrayAdapter<String> names;
    private boolean chooseAfterGrant, resumed;

    static final class Screen {
        private static final int INK = 0xff0c1919;
        private final Activity activity;
        private final LinearLayout column;

        Screen(Activity activity) {
            this.activity = activity;
            activity.getWindow().setDecorFitsSystemWindows(false);
            ScrollView root = new ScrollView(activity);
            root.setBackgroundColor(INK);
            root.setOnApplyWindowInsetsListener((v, insets) -> {
                android.graphics.Insets pad = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                v.setPadding(pad.left, pad.top, pad.right, pad.bottom);
                return insets;
            });
            column = new LinearLayout(activity);
            column.setOrientation(LinearLayout.VERTICAL);
            column.setPadding(dp(24), dp(20), dp(24), dp(28));
            root.addView(column);
            activity.setContentView(root);
        }

        int dp(int n) { return Math.round(n * activity.getResources().getDisplayMetrics().density); }

        void add(View view, int top) {
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
            p.topMargin = dp(top);
            column.addView(view, p);
        }

        TextView text(String value, int sp, int color, int gap) {
            TextView t = new TextView(activity);
            t.setText(value);
            t.setTextSize(sp);
            t.setTextColor(color);
            if (sp <= 13) {
                t.setTypeface(Typeface.DEFAULT_BOLD);
                t.setLetterSpacing(.11f);
            }
            add(t, gap);
            return t;
        }

        Button button(String name, boolean primary, int gap, View.OnClickListener click) {
            Button b = new Button(activity);
            b.setText(name);
            b.setAllCaps(false);
            b.setTextSize(16);
            int[][] states = {{-android.R.attr.state_enabled}, {}};
            b.setTextColor(new ColorStateList(states, new int[]{0xff829b97, primary ? INK : MINT}));
            b.setMinHeight(dp(52));
            b.setTypeface(Typeface.DEFAULT_BOLD);
            b.setPadding(dp(18), dp(10), dp(18), dp(10));
            GradientDrawable shape = new GradientDrawable();
            shape.setCornerRadius(dp(26));
            shape.setColor(new ColorStateList(states, new int[]{0xff172827, primary ? MINT : 0xff1b3231}));
            b.setBackground(new android.graphics.drawable.RippleDrawable(
                ColorStateList.valueOf(primary ? 0x40000000 : 0x36a5f5cd), shape, null));
            b.setOnClickListener(click);
            add(b, gap);
            return b;
        }
    }

    private TextView text(String value, int sp, int color, int gap) {
        return screen.text(value, sp, color, gap);
    }
    private void heading(String title, int gap) {
        text(title, 12, MINT, gap).setAccessibilityHeading(true);
    }
    private Button button(String name, boolean primary, int gap, View.OnClickListener click) {
        return screen.button(name, primary, gap, click);
    }

    @Override public void onCreate(Bundle saved) {
        super.onCreate(saved);
        UpdateJob.schedule(this);
        prefs = getSharedPreferences("bike", 0);
        adapter = getSystemService(BluetoothManager.class).getAdapter();
        screen = new Screen(this);
        text("Unbajaj v2", 20, MINT, 0).setTypeface(Typeface.DEFAULT_BOLD);
        bike = text("", 34, 0xfff0faf7, 22);
        status = text("", 17, SOFT, 6);
        connect = button("", true, 22, v -> {
            if (Link.current != null) Link.current.finishRide();
            else begin(!prefs.contains("address"));
        });
        change = button("Change bike", false, 10, v -> begin(true));
        heading("GOOGLE MAPS", 28);
        maps = text("", 20, 0xfff0faf7, 8);
        access = button("Allow notification access", false, 16, v ->
            startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)));
        heading("CLUSTER", 28);
        sent = text("", 17, SOFT, 8);
        diagnostics = text("", 12, SOFT, 2);

        heading("PARKED NAVIGATION SIMULATOR", 28);
        simulatorStatus = text("", 15, SOFT, 8);
        simulatorStatus.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        simulatorStep = text("", 16, 0xfff0faf7, 6);
        simulatorDetails = text("", 12, SOFT, 2);
        chooseTurn = button("Choose turn", false, 12, v -> pickTurn());
        playTurn = button("Play selected turn", true, 8, v -> confirmSimulation(false));
        stopSimulation = button("Stop simulation", true, 8, v -> {
            Link link = Link.current;
            if (link != null) link.cancelSimulation();
            renderSimulator(link);
        });
        playAll = button("Play all turns", false, 8, v -> confirmSimulation(true));

        heading("SETTINGS", 28);
        autoConnect = button("", false, 14, v -> {
            if (!prefs.contains("address")) return;
            if (Presence.enabled(this)) Presence.disable(this);
            else Presence.enable(this);
            renderAutoConnect(true);
        });
        autoStatus = text("", 14, SOFT, 6);
        autoStatus.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        button("Updates · v" + Release.installed(this), false, 14, v ->
            startActivity(new Intent(this, Updates.class)));
        text("Use only one bike app at a time. Disconnect Ride Connect and Unbajaj before connecting here.", 14, SOFT, 24);
    }

    private void pickTurn() {
        if (simulatorDialog != null) return;
        simulatorDialog = new AlertDialog.Builder(this)
            .setTitle("Choose a turn to preview")
            .setSingleChoiceItems(Simulator.NAMES, turnIndex, (dialog, index) -> {
                turnIndex = index;
                dialog.dismiss();
                renderSimulator(Link.current);
            })
            .setNegativeButton("Cancel", null)
            .setOnDismissListener(dialog -> simulatorDialog = null)
            .show();
    }

    private boolean canSimulate(Link link) {
        return resumed && link != null && link.ready() && !link.testing() && !Directions.active();
    }

    private void confirmSimulation(boolean all) {
        Link link = Link.current;
        if (!canSimulate(link) || simulatorDialog != null) return;
        int index = turnIndex;
        simulatorDialog = new AlertDialog.Builder(this)
            .setTitle("Are you parked?")
            .setMessage("The simulator sends sample directions to the bike console. Only start while parked.")
            .setNegativeButton("Cancel", null)
            .setPositiveButton("I’m parked · Start", (dialog, which) -> {
                if (Link.current == link && canSimulate(link)) link.simulate(index, all);
                else Toast.makeText(this, "Simulation is unavailable now.", Toast.LENGTH_SHORT).show();
                renderSimulator(Link.current);
            })
            .setOnDismissListener(dialog -> simulatorDialog = null)
            .show();
    }

    private void renderSimulator(Link link) {
        Step current = link == null ? null : link.simulation();
        boolean playing = current != null;
        boolean ready = !playing && canSimulate(link);
        String state = playing ? "Simulation running on the console" :
            Directions.active() ? "Preview only · Google Maps navigation is active" :
            ready ? "Ready to play on the console while parked" :
            link == null ? "Preview only · Connect to the bike to play" :
            "Preview only · Waiting for the bike connection";
        updateText(simulatorStatus, state);
        Step step = playing ? current : Simulator.sample(turnIndex, 50);
        String prefix = playing ? "" : "Preview: ";
        boolean arrival = step.symbol == 72;
        updateText(simulatorStep, prefix + step.label +
            (arrival ? "" : " · " + String.format(Locale.getDefault(), "%d m", step.meters)));
        updateText(simulatorDetails, playing && !arrival ? "TEST · ETA 5:42 PM · 6.45 km remaining" : "");
        chooseTurn.setEnabled(!playing);
        playTurn.setVisibility(playing ? View.GONE : View.VISIBLE);
        playTurn.setEnabled(ready);
        stopSimulation.setVisibility(playing ? View.VISIBLE : View.GONE);
        playAll.setEnabled(ready);
    }

    private void renderAutoConnect(boolean saved) {
        autoConnect.setVisibility(saved ? View.VISIBLE : View.GONE);
        autoStatus.setVisibility(saved ? View.VISIBLE : View.GONE);
        if (!saved) return;
        updateText(autoConnect, Presence.enabled(this) ? "Disable auto-connect" : "Enable auto-connect");
        updateText(autoStatus, Presence.status(this) +
            "\nTurn on the bike’s ignition for Android’s companion-device setup. Auto-connect runs when the bike appears.");
    }

    private void updateText(TextView view, String value) {
        if (!value.contentEquals(view.getText())) view.setText(value);
    }

    private final Runnable render = new Runnable() {
        public void run() {
            boolean saved = prefs.contains("address");
            Link link = Link.current;
            updateText(bike, prefs.getString("name", "Choose your bike"));
            updateText(status, saved ? Link.state : "Turn on the ignition and select your cluster.");
            updateText(connect, link != null ? "Disconnect" : saved ? "Connect" : "Find bike");
            change.setVisibility(saved && link == null ? View.VISIBLE : View.GONE);
            updateText(maps, Directions.state);
            boolean allowed = getSystemService(NotificationManager.class)
                .isNotificationListenerAccessGranted(new ComponentName(Dashboard.this, Directions.class));
            access.setVisibility(allowed ? View.GONE : View.VISIBLE);
            updateText(sent, Link.delivery);
            String diagnostic = Link.diagnostics;
            diagnostics.setVisibility(diagnostic == null || diagnostic.isEmpty() ? View.GONE : View.VISIBLE);
            updateText(diagnostics, diagnostic == null ? "" : diagnostic);
            renderSimulator(link);
            renderAutoConnect(saved);
            main.postDelayed(this, 600);
        }
    };
    @Override protected void onResume() {
        super.onResume();
        resumed = true;
        BikeWidget.refresh(this);
        render.run();
    }
    @Override protected void onPause() {
        resumed = false;
        main.removeCallbacks(render);
        if (Link.current != null) Link.current.cancelSimulation();
        if (simulatorDialog != null) simulatorDialog.dismiss();
        if (picker != null) picker.dismiss();
        super.onPause();
    }
    private boolean allowed() {
        return checkSelfPermission(BLUETOOTH_CONNECT) == 0 && checkSelfPermission(BLUETOOTH_SCAN) == 0;
    }
    private void begin(boolean choose) {
        if (!allowed()) {
            chooseAfterGrant = choose;
            requestPermissions(new String[]{BLUETOOTH_CONNECT, BLUETOOTH_SCAN, POST_NOTIFICATIONS}, 1);
            return;
        }
        if (!adapter.isEnabled()) {
            startActivity(new Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE));
            return;
        }
        if (!choose) select(adapter.getRemoteDevice(prefs.getString("address", "")));
        else pick();
    }
    @Override public void onRequestPermissionsResult(int id, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(id, permissions, results);
        if (id != 1) return;
        if (allowed()) begin(chooseAfterGrant);
        else Toast.makeText(this, "Allow Nearby devices in app settings to connect", Toast.LENGTH_LONG).show();
    }
    private void select(BluetoothDevice device) {
        String address = device.getAddress();
        String previous = prefs.getString("address", null);
        boolean changed = previous != null && !previous.equalsIgnoreCase(address);
        if (changed && Link.current != null) {
            Toast.makeText(this, "Disconnect the current bike before changing bikes.", Toast.LENGTH_LONG).show();
            return;
        }
        if (device.getBondState() == BluetoothDevice.BOND_NONE && !device.createBond()) {
            Toast.makeText(this, "Could not start pairing. Check Bluetooth settings.", Toast.LENGTH_LONG).show();
            return;
        }
        if (changed) Presence.disable(this);
        String name = device.getName();
        prefs.edit().putString("address", address)
            .putString("name", name == null ? address : name).apply();
        if (!address.equalsIgnoreCase(previous == null ? "" : previous)) BikeWidget.refresh(this);
        Presence.resume(this);
        startForegroundService(new Intent(this, Link.class));
    }
    private void showDevice(BluetoothDevice device) {
        if (found.contains(device)) return;
        found.add(device);
        String name = device.getName();
        names.add((name == null ? "Unnamed device" : name) +
            (device.getBondState() == BluetoothDevice.BOND_BONDED ? " · Paired" : "") + "\n" + device.getAddress());
    }
    private final ScanCallback scan = new ScanCallback() {
        @Override public void onScanResult(int type, ScanResult result) {
            if (scanner != null && allowed()) showDevice(result.getDevice());
        }
        @Override public void onScanFailed(int error) {
            if (picker != null) picker.setTitle("Scan failed (" + error + ")");
        }
    };
    private final Runnable endScan = () -> {
        if (scanner != null && allowed()) scanner.stopScan(scan);
        scanner = null;
        if (picker != null) picker.setTitle(found.isEmpty() ? "No bikes found" : "Choose your bike");
    };
    private void pick() {
        found.clear();
        names = new ArrayAdapter<>(this, android.R.layout.simple_list_item_1);
        for (BluetoothDevice device : adapter.getBondedDevices()) showDevice(device);
        picker = new AlertDialog.Builder(this).setTitle("Scanning for bikes…")
            .setAdapter(names, (dialog, i) -> select(found.get(i)))
            .setNegativeButton("Cancel", null)
            .setOnDismissListener(dialog -> {
                main.removeCallbacks(endScan);
                endScan.run();
                picker = null;
            }).show();
        scanner = adapter.getBluetoothLeScanner();
        if (scanner != null) scanner.startScan(scan);
        main.postDelayed(endScan, 15000);
    }
}
