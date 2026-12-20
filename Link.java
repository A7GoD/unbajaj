package unbajaj;

import android.app.*;
import android.bluetooth.*;
import android.content.*;
import android.os.*;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

public final class Link extends Service {
    private static final UUID TBT = UUID.fromString("0110676e-6972-6565-6e69-676e4543544f");
    private static final UUID GENERAL = UUID.fromString("0210676e-6972-6565-6e69-676e4543544f");
    private static final long TICK_MS = 800;
    private static final long HEARTBEAT_MS = 1000;
    private static final long HEARTBEAT_LOG_MS = 30000;
    private static final int HEARTBEAT_MTU = 58; // 55-byte GENERAL frame plus ATT header
    private static final int MAX_HEARTBEAT_BUSY = 3;
    private static final long ABSENT_GRACE_MS = 12000;
    private static final long ARRIVAL_HOLD_MS = 5000;
    private static final int MAX_WRITE_RETRIES = 3;
    private static final int LOG_BYTES = 24 * 1024;
    static Link current;
    static String state = "Not connected";
    static String delivery = "No turns sent";
    static String diagnostics = "";
    private static Step deliveredArrival; // Keep the event identity across reconnects.
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Simulator simulator = new Simulator();
    private BluetoothAdapter adapter;
    private BluetoothGatt client;
    private BluetoothGattCharacteristic turns, general;
    private BatteryManager battery;
    private BluetoothDevice bike;
    private long retryAt, deadline, absentUntil, writeDeadline, writeRetryAt, stopAt, sessionAt;
    private boolean foreground, automatic, connected, started, pending, stopping;
    private boolean simulationStarted, stopSimulation, pendingActive, pendingSimulation, missingStep;
    private int startId, writeType, writeFailures, writeRetries, reconnectRetries, drops;
    private String pendingLabel, pendingEvent;
    private Step pendingArrival;
    private long arrivalHoldUntil;
    private long connectedAt, gattReadyAt, heartbeatAt, lastHeartbeatLogAt;
    private int heartbeatWriteType, sequence, heartbeatSent, heartbeatBusy;
    private boolean pendingHeartbeat, turnDeferredByHeartbeat, heartbeatTimedOut;
    private String diagnosticReason, heartbeatStatus = "Waiting for GATT";

    @Override public IBinder onBind(Intent i) { return null; }
    private static long now() { return SystemClock.elapsedRealtime(); }
    boolean ready() { return turns != null && !stopping; }
    boolean isStopping() { return stopping; }
    boolean testing() { return simulation() != null; }
    Step simulation() { return ready() && !Directions.active() ? simulator.current(now()) : null; }
    void simulate(int index, boolean all) {
        if (!ready() || Directions.active()) return;
        cancelSimulation();
        simulator.start(index, all, now());
    }
    void cancelSimulation() {
        simulator.stop();
        stopSimulation = simulationStarted || (pending && !pendingHeartbeat && pendingSimulation);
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
                        setState("Connected · Navigation ready");
                        scheduleHeartbeat();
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
        sessionAt = now();
        drops = writeRetries = reconnectRetries = 0;
        heartbeatTimedOut = false;
        heartbeatStatus = "Waiting for GATT";
        noteReason(auto ? "Auto-connect requested" : "Connection requested");
        record("Session started");
        delivery = "No turns sent";
        setState("Connecting…");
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
        arrivalHoldUntil = 0;
        if (!stopping) {
            long time = now();
            stopAt = time + 3000;
            writeRetryAt = Math.min(writeRetryAt, time + TICK_MS);
            noteReason("Manual disconnect");
            record("Manual disconnect requested");
            stopping = true;
        }
        main.removeCallbacks(heartbeat);
        if (!started && (!pending || pendingHeartbeat)) endRide("Disconnected");
        else setState("Disconnecting…");
    }

    void bikeGone() {
        if (current == this && !ready() && !stopping && Presence.enabled(this) && absentUntil == 0)
            absentUntil = now() + ABSENT_GRACE_MS;
    }

    private void close() {
        main.removeCallbacks(heartbeat);
        if (connected) record("GATT link closed · lifetime " + (now() - connectedAt) + " ms");
        BluetoothGatt old = client;
        client = null;
        if (general != null && current == this) setHeartbeatStatus("Offline");
        turns = general = null;
        connected = missingStep = false;
        pending = started = false;
        pendingArrival = null;
        arrivalHoldUntil = 0;
        pendingHeartbeat = turnDeferredByHeartbeat = false;
        sequence = heartbeatSent = heartbeatBusy = 0;
        writeFailures = 0;
        writeRetryAt = 0;
        simulationStarted = false;
        cancelSimulation();
        if (old != null) try { old.close(); } catch (SecurityException | IllegalStateException ignored) {}
    }

    private void retry(String reason) {
        if (!stopping) reconnectRetries++;
        noteReason(reason);
        record(reason + (stopping ? " · Closing GATT" : " · Reconnecting"));
        if (stopping) {
            endRide("Disconnected");
            return;
        }
        close();
        if (Presence.enabled(this) && !Presence.nearby(this) && absentUntil == 0)
            absentUntil = now() + ABSENT_GRACE_MS;
        delivery = "No turns sent";
        setState(reason + " · Retrying");
        retryAt = now() + 5000;
    }

    private void retryWrite(String reason) {
        if (writeFailures == MAX_WRITE_RETRIES) {
            retry(reason + " · Write retry limit reached");
            return;
        }
        writeRetryAt = now() + (TICK_MS << writeFailures);
        writeFailures++;
        writeRetries++;
        noteReason(reason);
        record(reason + " · Write retry " + writeFailures);
    }

    private void noteReason(String reason) {
        diagnosticReason = reason;
        diagnostics = "Drops: " + drops + " · Retries: " + writeRetries + " write, " +
            reconnectRetries + " reconnect · " + reason + " · Heartbeat: " + heartbeatStatus;
    }

    private void setHeartbeatStatus(String status) {
        heartbeatStatus = status;
        noteReason(diagnosticReason);
    }

    private void disableHeartbeat(String reason) {
        general = null;
        main.removeCallbacks(heartbeat);
        setHeartbeatStatus(reason + " (TBT only)");
        record("GENERAL heartbeat disabled · " + reason);
    }

    // Log only fixed descriptions, numeric statuses, counts and elapsed times.
    private void record(String event) {
        if (sessionAt == 0) return;
        try {
            File directory = getExternalFilesDir(null);
            if (directory == null) return;
            File log = new File(directory, "nav-link.txt");
            byte[] line = (now() - sessionAt + " ms " + event + "\n").getBytes(StandardCharsets.UTF_8);
            boolean append = log.length() + line.length <= LOG_BYTES;
            if (!append) {
                File previous = new File(directory, "nav-link.txt.1");
                if (!previous.exists() || previous.delete()) log.renameTo(previous);
            }
            try (FileOutputStream out = new FileOutputStream(log, append)) {
                out.write(line);
            }
        } catch (IOException | RuntimeException ignored) {
            // Diagnostics must not interfere with the ride.
        }
    }

    private void endRide(String reason) {
        main.removeCallbacks(tick);
        if (current == this && !"Disconnected".equals(reason)) record("Session ended · " + reason);
        close();
        if (current == null || current == this) {
            boolean wasCurrent = current == this;
            current = null;
            setState(reason);
            if (wasCurrent) BikeWidget.refresh(this);
            if (!"Disconnected".equals(reason)) noteReason(reason);
        }
        stopSelfResult(startId);
    }

    private void setState(String value) {
        if (value.equals(state)) return;
        state = value;
        if (current == this) BikeWidget.refresh(this);
    }

    @Override public void onDestroy() {
        main.removeCallbacksAndMessages(null);
        close();
        if (current == this) {
            current = null;
            setState("Disconnected");
            BikeWidget.refresh(this);
        }
        if (foreground) stopForeground(STOP_FOREGROUND_REMOVE);
        super.onDestroy();
    }

    private final Runnable tick = new Runnable() {
        public void run() {
            updateSafely();
            if (current == Link.this) main.postDelayed(this, TICK_MS);
        }
    };

    private void updateSafely() {
        try { update(); }
        catch (SecurityException e) { endRide("Allow Nearby devices access"); }
        catch (IllegalStateException e) { retry("Bluetooth unavailable"); }
    }

    private void update() {
        long time = now();
        if (stopping && ((!started && !pending) || time >= stopAt)) {
            if (started || pending) {
                noteReason("Manual disconnect · Stop timed out");
                record("Manual disconnect · Stop timed out");
            }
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
                setState("Turn on Bluetooth");
                return;
            }
            int bond = bike.getBondState();
            if (bond == BluetoothDevice.BOND_BONDING) {
                setState("Confirm pairing on your phone");
                return;
            }
            if (bond != BluetoothDevice.BOND_BONDED) {
                endRide("Pair the bike and reconnect");
                return;
            }
            setState("Connecting…");
            if (!heartbeatTimedOut) setHeartbeatStatus("Waiting for GATT");
            deadline = time + 25000;
            record("Connecting GATT");
            client = bike.connectGatt(this, false, callbacks, BluetoothDevice.TRANSPORT_LE,
                BluetoothDevice.PHY_LE_1M_MASK, main);
            if (client == null) retry("Connection failed");
            return;
        }
        if (turns == null) {
            if (time >= deadline) retry("Connection timed out");
            return;
        }
        if (pending && time >= writeDeadline) {
            // The outstanding write may still own the slot; only a fresh GATT is safe.
            if (pendingHeartbeat) {
                heartbeatTimedOut = true;
                disableHeartbeat("Write timed out");
                retry("Heartbeat write timed out");
            } else {
                retry(pendingLabel + " write timed out");
            }
            return;
        }
        Step test = simulation();
        boolean simulating = test != null;
        Step target = stopping ? null : simulating ? test : Directions.step;
        boolean bridging = !stopping && !simulating && !simulationStarted && target == null &&
            Directions.bridgeGap();
        if (bridging != missingStep) {
            missingStep = bridging;
            record(bridging ? "Maps step gap · Skipping writes" :
                Directions.step != null ? "Maps step gap · Guidance resumed" : "Maps step gap ended");
        }
        if (stopSimulation || (simulationStarted && Directions.active()) ||
                (target != null && target != deliveredArrival)) arrivalHoldUntil = 0;
        // A source can clear its arrival before the cluster finishes animating.
        boolean holdingArrival = !stopping && target == null && time < arrivalHoldUntil;

        // End the old cluster session before changing between test and Maps turns.
        Step send = target;
        if (started && (stopSimulation || simulationStarted != simulating)) send = null;
        boolean alreadyDelivered = send != null && send == deliveredArrival;
        boolean turnReady = !bridging && !holdingArrival && !alreadyDelivered &&
            time >= writeRetryAt && (started || send != null);
        if (pending) {
            if (pendingHeartbeat && turnReady) turnDeferredByHeartbeat = true;
            return;
        }
        if (turnDeferredByHeartbeat) {
            // A heartbeat that occupied a navigation tick must let turns go next.
            turnDeferredByHeartbeat = false;
            if (time >= heartbeatAt) scheduleHeartbeat();
        }
        if (!turnReady) return;

        if (!started && simulating) send = Packet.START;
        boolean arrival = send != null && send.symbol == 72;
        String label = send == null ? "Stop" : send == Packet.START ? "Start" :
            arrival ? "Destination reached" : simulating ? "Test turn" : "Maps turn";
        int status = client.writeCharacteristic(turns,
            Packet.encode(send, simulating ? new Trip(17 * 60 + 42, 6450) : Directions.trip), writeType);
        if (status == BluetoothStatusCodes.ERROR_MISSING_BLUETOOTH_CONNECT_PERMISSION) {
            record("Write rejected (" + status + ")");
            endRide("Allow Nearby devices access");
            return;
        }
        if (status == BluetoothStatusCodes.ERROR_GATT_WRITE_REQUEST_BUSY) {
            retryWrite("Write rejected · GATT busy (" + status + ")");
            return;
        }
        if (status != BluetoothStatusCodes.SUCCESS) {
            retry("Write rejected (" + status + ")");
            return;
        }
        pending = true;
        writeDeadline = now() + 5000;
        pendingLabel = label;
        pendingArrival = arrival ? send : null;
        pendingActive = send != null;
        pendingSimulation = pendingActive && simulating;
        pendingEvent = null;
        if (!pendingActive) {
            if (stopping) pendingEvent = "Navigation stop · Manual disconnect";
            else if (simulationStarted) pendingEvent = "Navigation stop · Simulation ended or changed";
            else if (simulating) pendingEvent = "Navigation stop · Switching to simulation";
            else pendingEvent = Directions.active() ? "Navigation stop · Maps guidance unavailable" :
                "Navigation stop · Maps ended";
        } else if (!started) {
            stopSimulation = false;
            pendingEvent = simulating ? "Simulation started" : "Maps started · First frame is guidance";
        }
    }

    private void scheduleHeartbeat() {
        if (general == null || stopping) return;
        main.removeCallbacks(heartbeat);
        long delay = heartbeatAt - now();
        // If a turn just released the slot, claim it before another navigation tick can do so.
        if (delay <= 0) main.postAtFrontOfQueue(heartbeat);
        else main.postDelayed(heartbeat, delay);
    }

    private final Runnable heartbeat = () -> {
        if (general == null || stopping || pending || turnDeferredByHeartbeat) return;
        int percent = 0;
        if (battery != null) {
            try {
                int capacity = battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY);
                if (capacity >= 0 && capacity <= 100) percent = capacity;
            } catch (RuntimeException ignored) {
                // Treat an unavailable battery reading as zero.
            }
        }
        int status;
        try {
            status = client.writeCharacteristic(general, Packet.heartbeat(++sequence, percent), heartbeatWriteType);
        } catch (SecurityException | IllegalStateException | IllegalArgumentException e) {
            disableHeartbeat("Write unavailable");
            return;
        }
        heartbeatAt = now() + HEARTBEAT_MS;
        if (status == BluetoothStatusCodes.SUCCESS) {
            pending = pendingHeartbeat = true;
            writeDeadline = now() + 5000;
            scheduleHeartbeat();
        } else if (status == BluetoothStatusCodes.ERROR_GATT_WRITE_REQUEST_BUSY) {
            retryHeartbeatBusy(status);
        } else {
            disableHeartbeat("Write rejected (" + status + ")");
        }
    };

    private void retryHeartbeatBusy(int status) {
        if (++heartbeatBusy >= MAX_HEARTBEAT_BUSY) {
            disableHeartbeat("GATT remained busy (" + status + ")");
        } else {
            heartbeatAt = now() + 100;
            scheduleHeartbeat();
        }
    }

    private void heartbeatWritten(int status) {
        pending = pendingHeartbeat = false;
        if (status == BluetoothGatt.GATT_CONNECTION_CONGESTED) {
            retryHeartbeatBusy(status);
        } else if (status != BluetoothGatt.GATT_SUCCESS) {
            disableHeartbeat("Write failed (" + status + ")");
        } else {
            heartbeatBusy = 0;
            long time = now();
            if (++heartbeatSent == 1) setHeartbeatStatus("Active");
            if (heartbeatSent == 1 || time - lastHeartbeatLogAt >= HEARTBEAT_LOG_MS) {
                lastHeartbeatLogAt = time;
                record("GENERAL heartbeat sent · count " + heartbeatSent +
                    " · " + (time - gattReadyAt) + " ms since GATT ready");
            }
            if (time >= heartbeatAt) scheduleHeartbeat();
        }
        if (stopping && !started) endRide("Disconnected");
        // A turn that collided with this heartbeat need not wait another 800 ms.
        else if (turnDeferredByHeartbeat) updateSafely();
    }

    private static int writableType(BluetoothGattCharacteristic characteristic) {
        if (characteristic == null) return 0;
        int properties = characteristic.getProperties();
        if ((properties & BluetoothGattCharacteristic.PROPERTY_WRITE) != 0)
            return BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT;
        if ((properties & BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE) != 0)
            return BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE;
        return 0;
    }

    private void discover(BluetoothGatt g) {
        if (client != g) return;
        try {
            if (!g.discoverServices()) retry("Discovery failed");
        } catch (SecurityException e) {
            endRide("Allow Nearby devices access");
        } catch (IllegalStateException e) {
            retry("Bluetooth unavailable");
        }
    }

    // All callbacks run on main. Discard delayed events from previous connections.
    private final BluetoothGattCallback callbacks = new BluetoothGattCallback() {
        @Override public void onConnectionStateChange(BluetoothGatt g, int status, int next) {
            if (client != g) return;
            record("GATT state " + next + " · status " + status);
            if (next == BluetoothProfile.STATE_DISCONNECTED) {
                if (connected) drops++;
                retry((connected ? "GATT disconnected" : "GATT connection ended") + " (" + status + ")");
            } else if (status != BluetoothGatt.GATT_SUCCESS) {
                retry("GATT connection error (" + status + ")");
            } else if (next == BluetoothProfile.STATE_CONNECTED && !connected) {
                connected = true;
                connectedAt = now();
                setState("Checking cluster…");
                if (Build.VERSION.SDK_INT >= 35) {
                    // Let Android 15+ settle the connection parameters before service discovery.
                    boolean accepted = false;
                    try {
                        accepted = g.requestConnectionPriority(BluetoothGatt.CONNECTION_PRIORITY_BALANCED);
                    } catch (RuntimeException ignored) {}
                    record("Balanced connection priority · " + (accepted ? "Requested" : "Unavailable"));
                    main.postDelayed(() -> discover(g), 300);
                } else {
                    discover(g);
                }
            }
        }
        @Override public void onServicesDiscovered(BluetoothGatt g, int status) {
            if (client != g) return;
            record("Service discovery · status " + status);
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
            record("GATT MTU " + mtu + " · status " + status);
            if (status != 0 || mtu < 51) { retry("Packet size too small"); return; }
            try {
                boolean hasGeneral = false;
                for (BluetoothGattService service : g.getServices()) {
                    if (turns == null) {
                        BluetoothGattCharacteristic candidate = service.getCharacteristic(TBT);
                        writeType = writableType(candidate);
                        if (writeType != 0) turns = candidate;
                    }
                    if (general == null) {
                        BluetoothGattCharacteristic candidate = service.getCharacteristic(GENERAL);
                        hasGeneral |= candidate != null;
                        heartbeatWriteType = writableType(candidate);
                        if (heartbeatWriteType != 0) general = candidate;
                    }
                }
                if (turns == null) {
                    endRide("No writable navigation channel");
                    return;
                }
                absentUntil = 0;
                gattReadyAt = now();
                setState("Connected · Navigation ready");
                record("Navigation channel ready · write type " + writeType);
                if (heartbeatTimedOut) {
                    disableHeartbeat("Previous write timed out");
                } else if (general == null) {
                    disableHeartbeat(hasGeneral ? "GENERAL not writable" : "GENERAL missing");
                } else if (mtu < HEARTBEAT_MTU) {
                    disableHeartbeat("MTU " + mtu + " below " + HEARTBEAT_MTU);
                } else {
                    battery = getSystemService(BatteryManager.class);
                    setHeartbeatStatus("Ready");
                    heartbeatAt = gattReadyAt;
                    scheduleHeartbeat();
                }
            } catch (SecurityException e) {
                endRide("Allow Nearby devices access");
            } catch (IllegalStateException e) {
                retry("Bluetooth unavailable");
            }
        }
        @Override public void onCharacteristicWrite(BluetoothGatt g, BluetoothGattCharacteristic c, int status) {
            if (client != g || !pending) return;
            if (pendingHeartbeat) {
                if (c == general) heartbeatWritten(status);
                return;
            }
            if (c != turns) return;
            pending = false;
            Step arrival = pendingArrival;
            pendingArrival = null;
            if (now() >= heartbeatAt) scheduleHeartbeat();
            if (status == BluetoothGatt.GATT_CONNECTION_CONGESTED) {
                retryWrite("Write congested (" + status + ")");
                return;
            }
            if (status != BluetoothGatt.GATT_SUCCESS) { retry("Write failed (" + status + ")"); return; }
            writeFailures = 0;
            writeRetryAt = 0;
            started = pendingActive;
            simulationStarted = pendingSimulation;
            if (!started) stopSimulation = false;
            if (pendingEvent != null) {
                record(pendingEvent);
                if (!started && !stopping) noteReason(pendingEvent);
            }
            delivery = pendingLabel + (writeType == BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT ?
                " · Bluetooth acknowledged" : " · Sent without response");
            if (arrival != null) {
                deliveredArrival = arrival;
                if (!stopping && !stopSimulation) arrivalHoldUntil = now() + ARRIVAL_HOLD_MS;
                record(delivery);
            }
            if (stopping && !started) endRide("Disconnected");
        }
    };
}
