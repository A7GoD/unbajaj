package unbajaj;

import android.app.*;
import android.bluetooth.*;
import android.content.*;
import android.os.*;
import java.util.UUID;

public final class Link extends Service {
    private static final UUID TBT = UUID.fromString("0110676e-6972-6565-6e69-676e4543544f");
    static Link current;
    static String state = "Not connected";
    static String delivery = "No turns sent";
    private final Handler main = new Handler(Looper.getMainLooper());
    private BluetoothGatt client;
    private BluetoothGattCharacteristic turns;
    private BluetoothDevice bike;
    private long retryAt, deadline, testUntil, writeDeadline;
    private boolean started, pending, stopping;
    private int writeType;
    private String pendingLabel;

    @Override public IBinder onBind(Intent i) { return null; }
    private static long now() { return SystemClock.elapsedRealtime(); }
    boolean ready() { return turns != null && !stopping; }
    boolean testing() { return testUntil > now(); }
    void test() {
        if (ready() && Directions.step == null) testUntil = now() + 6000;
    }

    @Override public int onStartCommand(Intent intent, int flags, int id) {
        if (intent != null && "stop".equals(intent.getAction())) {
            finishRide();
            return START_NOT_STICKY;
        }
        if (current != null) return START_STICKY;
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel("ride", "Bike connection", NotificationManager.IMPORTANCE_LOW));
        PendingIntent open = PendingIntent.getActivity(this, 0, new Intent(this, Dashboard.class), PendingIntent.FLAG_IMMUTABLE);
        PendingIntent stop = PendingIntent.getService(this, 1, new Intent(this, Link.class).setAction("stop"), PendingIntent.FLAG_IMMUTABLE);
        try {
            startForeground(1, new Notification.Builder(this, "ride")
                .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
                .setContentTitle("Unbajaj v2").setContentText("Bike link active · Auto-reconnect on")
                .setOngoing(true).setContentIntent(open).addAction(new Notification.Action.Builder(
                    (android.graphics.drawable.Icon)null, "Disconnect", stop).build()).build());
            String address = getSharedPreferences("bike", 0).getString("address", "");
            bike = getSystemService(BluetoothManager.class).getAdapter().getRemoteDevice(address);
        } catch (RuntimeException e) {
            state = "Check Bluetooth access and select your bike";
            stopSelf();
            return START_NOT_STICKY;
        }
        current = this;
        delivery = "No turns sent";
        main.post(tick);
        return START_STICKY;
    }

    void finishRide() {
        stopping = true;
        testUntil = 0;
        if (!started && !pending) stopSelf();
        else main.postDelayed(this::stopSelf, 3000);
    }

    private void close() {
        BluetoothGatt old = client;
        client = null;
        turns = null;
        pending = started = false;
        testUntil = 0;
        if (old != null) try { old.close(); } catch (SecurityException ignored) {}
    }

    private void retry(String reason) {
        close();
        state = reason + " · Retrying";
        retryAt = now() + 5000;
    }

    private void fail(String reason) {
        close();
        state = reason;
        stopSelf();
    }

    @Override public void onDestroy() {
        main.removeCallbacksAndMessages(null);
        close();
        if (stopping) state = "Disconnected";
        current = null;
        super.onDestroy();
    }

    private final Runnable tick = new Runnable() {
        public void run() {
            try { update(); }
            catch (SecurityException e) { fail("Allow Nearby devices access"); return; }
            catch (IllegalStateException e) { retry("Bluetooth unavailable"); }
            main.postDelayed(this, 800);
        }
    };

    private void update() {
        if (stopping && !started && !pending) { stopSelf(); return; }
        if (client == null) {
            if (now() < retryAt || stopping) return;
            if (!getSystemService(BluetoothManager.class).getAdapter().isEnabled()) {
                state = "Turn on Bluetooth";
                return;
            }
            if (bike.getBondState() == BluetoothDevice.BOND_BONDING) {
                state = "Confirm pairing on your phone";
                return;
            }
            if (bike.getBondState() != BluetoothDevice.BOND_BONDED) {
                fail("Pair the bike and reconnect");
                return;
            }
            state = "Connecting…";
            deadline = now() + 25000;
            client = bike.connectGatt(this, false, callbacks, BluetoothDevice.TRANSPORT_LE,
                BluetoothDevice.PHY_LE_1M_MASK, main);
            if (client == null) retry("Connection failed");
            return;
        }
        if (turns == null) {
            if (now() > deadline) retry("Connection timed out");
            return;
        }
        if (pending) {
            if (now() > writeDeadline) retry("Write timed out");
            return;
        }
        if (Directions.step != null) testUntil = 0;
        Step target = stopping ? null : testing() ? Packet.TEST : Directions.step;
        if (!started && target == null) return;
        Step send = started ? target : Packet.START;
        pendingLabel = send == null ? "Stop" : send == Packet.START ? "Start" :
            send == Packet.TEST ? "Test turn" : "Maps turn";
        int status = client.writeCharacteristic(turns, Packet.encode(send), writeType);
        if (status != BluetoothStatusCodes.SUCCESS) {
            retry("Write rejected (" + status + ")");
            return;
        }
        pending = true;
        writeDeadline = now() + 5000;
        started = send != null;
    }

    // All callbacks run on main. Discard delayed events from previous connections.
    private final BluetoothGattCallback callbacks = new BluetoothGattCallback() {
        @Override public void onConnectionStateChange(BluetoothGatt g, int status, int next) {
            if (client != g) return;
            if (status != 0 || next == BluetoothProfile.STATE_DISCONNECTED) {
                retry("Disconnected (" + status + ")");
            } else if (next == BluetoothProfile.STATE_CONNECTED) {
                state = "Checking cluster…";
                if (!g.discoverServices()) retry("Discovery failed");
            }
        }
        @Override public void onServicesDiscovered(BluetoothGatt g, int status) {
            if (client != g) return;
            if (status != 0 || !g.requestMtu(256)) retry("Bluetooth setup failed");
        }
        @Override public void onMtuChanged(BluetoothGatt g, int mtu, int status) {
            if (client != g || turns != null) return;
            if (status != 0 || mtu < 51) { retry("Packet size too small"); return; }
            for (BluetoothGattService service : g.getServices()) {
                BluetoothGattCharacteristic c = service.getCharacteristic(TBT);
                if (c == null) continue;
                int props = c.getProperties();
                if ((props & BluetoothGattCharacteristic.PROPERTY_WRITE) != 0)
                    writeType = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT;
                else if ((props & BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE) != 0)
                    writeType = BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE;
                else break;
                turns = c;
                state = "Connected · Navigation ready";
                return;
            }
            fail("No writable navigation channel");
        }
        @Override public void onCharacteristicWrite(BluetoothGatt g, BluetoothGattCharacteristic c, int status) {
            if (client != g || !pending || !TBT.equals(c.getUuid())) return;
            pending = false;
            if (status != 0) { retry("Write failed (" + status + ")"); return; }
            delivery = pendingLabel + (writeType == BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT ?
                " · Bluetooth acknowledged" : " · Sent without response");
            if (stopping && !started) stopSelf();
        }
    };
}
