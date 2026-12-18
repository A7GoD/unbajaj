package unbajaj;

import android.app.*;
import android.bluetooth.*;
import android.bluetooth.le.*;
import android.content.*;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.*;
import android.provider.Settings;
import android.view.*;
import android.widget.*;
import java.util.*;
import static android.Manifest.permission.*;

public final class Dashboard extends Activity {
    private static final int MINT = 0xffa5f5cd, INK = 0xff0c1919, SOFT = 0xffb6c9c6;
    private SharedPreferences prefs;
    private BluetoothAdapter adapter;
    private LinearLayout column;
    private TextView bike, status, maps, sent;
    private Button connect, change, access, test;
    private final Handler main = new Handler(Looper.getMainLooper());
    private AlertDialog picker;
    private BluetoothLeScanner scanner;
    private final ArrayList<BluetoothDevice> found = new ArrayList<>();
    private ArrayAdapter<String> names;
    private boolean chooseAfterGrant;

    private int dp(int n) { return Math.round(n * getResources().getDisplayMetrics().density); }
    private void add(View view, int top) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.topMargin = dp(top);
        column.addView(view, p);
    }
    private TextView text(String value, int sp, int color, int gap) {
        TextView t = new TextView(this);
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
    private Button button(String name, boolean primary, int gap, View.OnClickListener click) {
        Button b = new Button(this);
        b.setText(name);
        b.setAllCaps(false);
        b.setTextSize(16);
        b.setTextColor(primary ? INK : MINT);
        b.setMinHeight(dp(52));
        b.setTypeface(Typeface.DEFAULT_BOLD);
        GradientDrawable shape = new GradientDrawable();
        shape.setCornerRadius(dp(26));
        shape.setColor(primary ? MINT : 0xff1b3231);
        b.setBackground(new android.graphics.drawable.RippleDrawable(
            android.content.res.ColorStateList.valueOf(0x40000000), shape, null));
        b.setOnClickListener(click);
        add(b, gap);
        return b;
    }

    @Override public void onCreate(Bundle saved) {
        super.onCreate(saved);
        prefs = getSharedPreferences("bike", 0);
        adapter = getSystemService(BluetoothManager.class).getAdapter();
        ScrollView root = new ScrollView(this);
        root.setBackgroundColor(INK);
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            android.graphics.Insets pad = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            v.setPadding(pad.left, pad.top, pad.right, pad.bottom);
            return insets;
        });
        column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setPadding(dp(24), dp(20), dp(24), dp(28));
        root.addView(column);
        setContentView(root);
        text("Unbajaj v2", 20, MINT, 0).setTypeface(Typeface.DEFAULT_BOLD);
        bike = text("", 34, 0xfff0faf7, 36);
        status = text("", 17, SOFT, 6);
        connect = button("", true, 22, v -> {
            if (Link.current != null) Link.current.finishRide();
            else begin(!prefs.contains("address"));
        });
        change = button("Change bike", false, 10, v -> begin(true));
        text("GOOGLE MAPS", 12, MINT, 36);
        maps = text("", 20, 0xfff0faf7, 8);
        access = button("Allow notification access", false, 16, v ->
            startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)));
        text("CLUSTER", 12, MINT, 34);
        sent = text("", 17, SOFT, 8);
        test = button("Test display", false, 14, v -> new AlertDialog.Builder(this)
            .setTitle("Test while parked")
            .setMessage("Show a left turn in 200 m for six seconds, then clear it.")
            .setNegativeButton("Cancel", null).setPositiveButton("Send test", (d, w) -> {
                if (Link.current != null) Link.current.test();
            }).show());
        text("Use only one bike app at a time. Disconnect Ride Connect and Unbajaj before connecting here.", 14, SOFT, 30);
    }

    private final Runnable render = new Runnable() {
        public void run() {
            boolean saved = prefs.contains("address");
            Link link = Link.current;
            bike.setText(prefs.getString("name", "Choose your bike"));
            status.setText(saved ? Link.state : "Turn on the ignition and select your cluster.");
            connect.setText(link != null ? "Disconnect" : saved ? "Connect" : "Find bike");
            change.setVisibility(saved && link == null ? View.VISIBLE : View.GONE);
            maps.setText(Directions.state);
            boolean allowed = getSystemService(NotificationManager.class)
                .isNotificationListenerAccessGranted(new ComponentName(Dashboard.this, Directions.class));
            access.setVisibility(allowed ? View.GONE : View.VISIBLE);
            sent.setText(link != null && link.testing() ? "Testing left turn · 200 m" : Link.delivery);
            test.setVisibility(link != null && link.ready() && !link.testing() && Directions.step == null ?
                View.VISIBLE : View.GONE);
            main.postDelayed(this, 600);
        }
    };
    @Override protected void onResume() { super.onResume(); render.run(); }
    @Override protected void onPause() {
        main.removeCallbacks(render);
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
        if (allowed()) begin(chooseAfterGrant);
        else Toast.makeText(this, "Allow Nearby devices in app settings to connect", Toast.LENGTH_LONG).show();
    }
    private void select(BluetoothDevice device) {
        if (device.getBondState() == BluetoothDevice.BOND_NONE && !device.createBond()) {
            Toast.makeText(this, "Could not start pairing. Check Bluetooth settings.", Toast.LENGTH_LONG).show();
            return;
        }
        prefs.edit().putString("address", device.getAddress())
            .putString("name", device.getName() == null ? device.getAddress() : device.getName()).apply();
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
