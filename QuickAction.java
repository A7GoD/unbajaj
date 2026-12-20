package unbajaj;

import android.app.Activity;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.util.Log;
import android.widget.Toast;

import static android.Manifest.permission.BLUETOOTH_CONNECT;

public final class QuickAction extends Activity {
    public static final String CONNECT = "app.unbajaj.v2.action.CONNECT";
    public static final String DISCONNECT = "app.unbajaj.v2.action.DISCONNECT";

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        try {
            Intent intent = getIntent();
            String action = intent == null ? null : intent.getAction();
            Link link = Link.current;
            if (CONNECT.equals(action)) {
                if (link != null && !link.isStopping()) {
                    BikeWidget.refresh(this);
                    return;
                }
                String issue = connect();
                if (issue != null) showSetup(issue);
            } else if (DISCONNECT.equals(action)) {
                if (link != null && !link.isStopping()) disconnect(link);
                else BikeWidget.refresh(this); // Repair stale launcher state after process death.
            }
        } finally {
            finish();
        }
    }

    private String connect() {
        try {
            if (checkSelfPermission(BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
                return "Allow Nearby devices access to connect in Unbajaj.";
            }
            BluetoothManager manager = getSystemService(BluetoothManager.class);
            BluetoothAdapter adapter = manager == null ? null : manager.getAdapter();
            if (adapter == null) return "Bluetooth unavailable. Check Bluetooth settings.";
            if (!adapter.isEnabled()) return "Turn on Bluetooth, then connect in Unbajaj.";

            String address = getSharedPreferences("bike", MODE_PRIVATE).getString("address", "");
            if (!BluetoothAdapter.checkBluetoothAddress(address)) {
                return "Choose and pair your bike in Unbajaj.";
            }
            if (adapter.getRemoteDevice(address).getBondState() != BluetoothDevice.BOND_BONDED) {
                return "Use Change bike in Unbajaj to pair your bike again.";
            }

            startForegroundService(new Intent(this, Link.class));
            return null;
        } catch (ClassCastException e) {
            return "Use Change bike in Unbajaj to select your bike again.";
        } catch (SecurityException e) {
            return "Check Nearby devices access, then connect in Unbajaj.";
        } catch (RuntimeException e) {
            Log.w("QuickAction", "Could not start the bike connection", e);
            return "Could not start the bike connection. Try Connect in Unbajaj.";
        }
    }

    private void disconnect(Link link) {
        try {
            link.finishRide();
        } catch (RuntimeException e) {
            Log.w("QuickAction", "Could not disconnect the bike", e);
            showSetup("Could not disconnect the bike. Try Disconnect in Unbajaj.");
        }
    }

    private void showSetup(String message) {
        Toast.makeText(this, message, Toast.LENGTH_LONG).show();
        try {
            startActivity(new Intent(this, Dashboard.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (RuntimeException e) {
            Log.w("QuickAction", "Could not open Unbajaj", e);
        }
    }
}
