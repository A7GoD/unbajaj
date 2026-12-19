package unbajaj;

import android.app.*;
import android.bluetooth.*;
import android.content.*;
import android.os.*;
import java.util.UUID;

public final class Link extends Service {
    private static final UUID TBT = UUID.fromString("0110676e-6972-6565-6e69-676e4543544f");
    private static final long ABSENT_GRACE_MS = 12000;
    static Link current;
    static String state = "Not connected";
    static String delivery = "No turns sent";
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Simulator simulator = new Simulator();
    private BluetoothAdapter adapter;
    private BluetoothGatt client;
    private BluetoothGattCharacteristic turns;
    private BluetoothDevice bike;
    private long retryAt, deadline, absentUntil, writeDeadline, stopAt;
    private boolean foreground, automatic, started, pending, stopping;
    private boolean simulationStarted, stopSimulation;
    private int startId, writeType;
    private String pendingLabel;

    @Override public IBinder onBind(Intent i) { return null; }
    private static long now() { return SystemClock.elapsedRealtime(); }
    boolean ready() { return turns != null && !stopping; }
    boolean testing() { return simulation() != null; }
    Step simulation() { return ready() && !Directions.active() ? simulator.current(now()) : null; }
    void simulate(int index, boolean all) {
        if (!ready() || Directions.active()) return;
        cancelSimulation();
        simulator.start(index, all, now());
    }
    void cancelSimulation() {
        simulator.stop();
        stopSimulation = simulationStarted;
    }

    @Override public int onStartCommand(Intent intent, int flags, int id) {
        startId = id;
        String action = intent == null ? null : intent.getAction();
        if ("stop".equals(action)) {
            finishRide();
            return START_NOT_STICKY;
        }
        boolean auto = "auto".equals(action);
        try {
            if (!foreground) showNotification();
            SharedPreferences prefs = getSharedPreferences("bike", 0);
            // An auto start can already be queued when the rider disconnects.
            if ((auto || intent == null) && (stopping || prefs.getBoolean("companion_paused", false))) {
                if (current != this) endRide("Disconnected");
                return restartMode();
            }
            if (auto && (!Presence.enabled(this) || !Presence.nearby(this))) {
                if (current != this) endRide("Waiting for your bike");
                return restartMode();
            }
            if (!auto && intent != null) Presence.resume(this);
            if (current == this) {
                if (!auto && intent != null) {
                    automatic = false;
                    if (stopping) {
                        stopping = false;
                        state = "Connected · Navigation ready";
                    }
                }
                if (auto && !stopping) absentUntil = 0;
                return restartMode();
            }
            BluetoothManager manager = getSystemService(BluetoothManager.class);
            adapter = manager == null ? null : manager.getAdapter();
            if (adapter == null) {
                endRide("Bluetooth unavailable");
                return START_NOT_STICKY;
            }
            String address = prefs.getString("address", "");
            if (!BluetoothAdapter.checkBluetoothAddress(address)) {
                endRide("Select your bike to connect");
                return START_NOT_STICKY;
            }
            bike = adapter.getRemoteDevice(address);
            if (auto && bike.getBondState() != BluetoothDevice.BOND_BONDED) {
                endRide("Pair the bike and reconnect");
                return START_NOT_STICKY;
            }
        } catch (SecurityException e) {
            endRide("Allow Nearby devices access");
            return START_NOT_STICKY;
        } catch (RuntimeException e) {
            endRide("Could not start the bike connection");
            return START_NOT_STICKY;
        }
        current = this;
        automatic = auto;
        stopping = false;
        retryAt = absentUntil = 0;
        delivery = "No turns sent";
        state = "Connecting…";
        main.post(tick);
        return restartMode();
    }

    private int restartMode() {
        return current == this && !automatic && !stopping ? START_STICKY : START_NOT_STICKY;
    }

    private void showNotification() {
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel("ride", "Bike connection", NotificationManager.IMPORTANCE_LOW));
        PendingIntent open = PendingIntent.getActivity(this, 0, new Intent(this, Dashboard.class), PendingIntent.FLAG_IMMUTABLE);
        PendingIntent stop = PendingIntent.getService(this, 1, new Intent(this, Link.class).setAction("stop"), PendingIntent.FLAG_IMMUTABLE);
        startForeground(1, new Notification.Builder(this, "ride")
            .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
            .setContentTitle("Unbajaj v2").setContentText("Bike connection for Maps directions")
            .setOngoing(true).setContentIntent(open).addAction(new Notification.Action.Builder(
                (android.graphics.drawable.Icon)null, "Disconnect", stop).build()).build());
        foreground = true;
    }

    void finishRide() {
        Presence.pause(this);
        cancelSimulation();
        if (!stopping) stopAt = now() + 3000;
        stopping = true;
        if (!started && !pending) endRide("Disconnected");
        else state = "Disconnecting…";
    }

    void bikeGone() {
        if (current == this && !ready() && !stopping && Presence.enabled(this) && absentUntil == 0)
            absentUntil = now() + ABSENT_GRACE_MS;
    }

    private void close() {
        BluetoothGatt old = client;
        client = null;
        turns = null;
        pending = started = false;
        simulationStarted = false;
        cancelSimulation();
        if (old != null) try { old.close(); } catch (SecurityException | IllegalStateException ignored) {}
    }

    private void retry(String reason) {
        if (stopping) {
            endRide("Disconnected");
            return;
        }
        close();
        if (Presence.enabled(this) && !Presence.nearby(this) && absentUntil == 0)
            absentUntil = now() + ABSENT_GRACE_MS;
        state = reason + " · Retrying";
        retryAt = now() + 5000;
    }

    private void endRide(String reason) {
        main.removeCallbacks(tick);
        close();
        if (current == null || current == this) {
            current = null;
            state = reason;
        }
        stopSelfResult(startId);
    }

    @Override public void onDestroy() {
        main.removeCallbacksAndMessages(null);
        close();
        if (current == this) {
            current = null;
            state = "Disconnected";
        }
        if (foreground) stopForeground(STOP_FOREGROUND_REMOVE);
        super.onDestroy();
    }

    private final Runnable tick = new Runnable() {
        public void run() {
            try { update(); }
            catch (SecurityException e) { endRide("Allow Nearby devices access"); }
            catch (IllegalStateException e) { retry("Bluetooth unavailable"); }
            if (current == Link.this) main.postDelayed(this, 800);
        }
    };

    private void update() {
        long time = now();
        if (stopping && ((!started && !pending) || time >= stopAt)) {
            endRide("Disconnected");
            return;
        }
        if (absentUntil != 0) {
            if (ready() || !Presence.enabled(this) || Presence.nearby(this)) absentUntil = 0;
            else if (time >= absentUntil) {
                endRide("Waiting for your bike");
                return;
            }
        }
        if (client == null) {
            if (time < retryAt || stopping) return;
            if (!adapter.isEnabled()) {
                state = "Turn on Bluetooth";
                return;
            }
            int bond = bike.getBondState();
            if (bond == BluetoothDevice.BOND_BONDING) {
                state = "Confirm pairing on your phone";
                return;
            }
            if (bond != BluetoothDevice.BOND_BONDED) {
                endRide("Pair the bike and reconnect");
                return;
            }
            state = "Connecting…";
            deadline = time + 25000;
            client = bike.connectGatt(this, false, callbacks, BluetoothDevice.TRANSPORT_LE,
                BluetoothDevice.PHY_LE_1M_MASK, main);
            if (client == null) retry("Connection failed");
            return;
        }
        if (turns == null) {
            if (time >= deadline) retry("Connection timed out");
            return;
        }
        if (pending) {
            if (time >= writeDeadline) retry("Write timed out");
            return;
        }
        Step test = simulation();
        boolean simulating = test != null;
        Step target = stopping ? null : simulating ? test : Directions.step;
        if (!started && target == null) return;
        // End the old cluster session before changing between test and Maps turns.
        Step send = target;
        if (!started) send = Packet.START;
        else if (stopSimulation || simulationStarted != simulating) send = null;
        pendingLabel = send == null ? "Stop" : send == Packet.START ? "Start" :
            simulating ? "Test turn" : "Maps turn";
        boolean blink = getSharedPreferences("bike", 0).getBoolean("blink", true);
        int status = client.writeCharacteristic(turns, Packet.encode(send, blink), writeType);
        if (status == BluetoothStatusCodes.ERROR_MISSING_BLUETOOTH_CONNECT_PERMISSION) {
            endRide("Allow Nearby devices access");
            return;
        }
        if (status != BluetoothStatusCodes.SUCCESS) {
            retry("Write rejected (" + status + ")");
            return;
        }
        pending = true;
        writeDeadline = time + 5000;
        started = send != null;
        simulationStarted = started && simulating;
        stopSimulation = false;
    }

    // All callbacks run on main. Discard delayed events from previous connections.
    private final BluetoothGattCallback callbacks = new BluetoothGattCallback() {
        @Override public void onConnectionStateChange(BluetoothGatt g, int status, int next) {
            if (client != g) return;
            if (status != 0 || next == BluetoothProfile.STATE_DISCONNECTED) {
                retry("Disconnected (" + status + ")");
            } else if (next == BluetoothProfile.STATE_CONNECTED) {
                state = "Checking cluster…";
                try {
                    if (!g.discoverServices()) retry("Discovery failed");
                } catch (SecurityException e) {
                    endRide("Allow Nearby devices access");
                } catch (IllegalStateException e) {
                    retry("Bluetooth unavailable");
                }
            }
        }
        @Override public void onServicesDiscovered(BluetoothGatt g, int status) {
            if (client != g) return;
            try {
                if (status != 0 || !g.requestMtu(256)) retry("Bluetooth setup failed");
            } catch (SecurityException e) {
                endRide("Allow Nearby devices access");
            } catch (IllegalStateException e) {
                retry("Bluetooth unavailable");
            }
        }
        @Override public void onMtuChanged(BluetoothGatt g, int mtu, int status) {
            if (client != g || turns != null) return;
            if (status != 0 || mtu < 51) { retry("Packet size too small"); return; }
            try {
                for (BluetoothGattService service : g.getServices()) {
                    BluetoothGattCharacteristic c = service.getCharacteristic(TBT);
                    if (c == null) continue;
                    int props = c.getProperties();
                    if ((props & BluetoothGattCharacteristic.PROPERTY_WRITE) != 0)
                        writeType = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT;
                    else if ((props & BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE) != 0)
                        writeType = BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE;
                    else continue;
                    turns = c;
                    absentUntil = 0;
                    state = "Connected · Navigation ready";
                    return;
                }
                endRide("No writable navigation channel");
            } catch (SecurityException e) {
                endRide("Allow Nearby devices access");
            } catch (IllegalStateException e) {
                retry("Bluetooth unavailable");
            }
        }
        @Override public void onCharacteristicWrite(BluetoothGatt g, BluetoothGattCharacteristic c, int status) {
            if (client != g || !pending || !TBT.equals(c.getUuid())) return;
            pending = false;
            if (status != 0) { retry("Write failed (" + status + ")"); return; }
            delivery = pendingLabel + (writeType == BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT ?
                " · Bluetooth acknowledged" : " · Sent without response");
            if (stopping && !started) endRide("Disconnected");
        }
    };
}
