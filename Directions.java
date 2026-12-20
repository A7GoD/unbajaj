package unbajaj;

import android.app.Notification;
import android.os.*;
import android.service.notification.*;
import android.util.Log;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicLong;
import java.util.regex.Pattern;

public final class Directions extends NotificationListenerService {
    static Step step;
    static Trip trip = Trip.EMPTY;
    static String state = "Waiting for notification access";
    private static String key;
    private static long gapUntil;
    private static final String TAG = "UnbajajV2";
    private static final long REMOVAL_MS = 1500;
    private static final long GAP_MS = 3000;
    private static final long TRIP_GAP_MS = 5000;
    private static final long RECHECK_MS = 60000;
    private static final String PROGRESS_STYLE = "android.app.Notification$ProgressStyle";
    private static final String DISTANCE = "\\d+(?:[.,]\\d+)?\\s*(?:km|m|mi|ft|metres?|meters?|miles?|feet)\\b";
    private static final String DURATION = "\\d+(?:[.,]\\d+)?\\s*(?:min(?:ute)?s?|h|hr?s?|hours?)\\b";
    private static final String ARRIVAL_TIME = "(?:(?:arrive(?: at)?|arrival(?: time)?|eta)\\s*:?\\s*"
        + "\\d{1,2}:\\d{2}|\\d{1,2}:\\d{2}(?:\\s*(?:am|pm))?\\s+eta\\b)";
    private static final Pattern ROUTE_SUMMARY = Pattern.compile(
        "(?i)^(?:" + ARRIVAL_TIME + "|" + DURATION + "|"
        + DISTANCE + "\\s+(?:remaining|to (?:the )?destination)\\b|"
        + DISTANCE + "\\s*[-–—·•,|;]\\s*(?:" + DURATION + "|" + ARRIVAL_TIME + ")"
        + "|(?:distance to (?:the )?destination|remaining distance)\\s*:?\\s*" + DISTANCE + ").*");
    private static final Pattern HEADING = Pattern.compile(
        "(?i)^head (?:north|south|east|west|(?:north|south)[ -]?(?:east|west))\\b.*");
    private static final Pattern CANCELED = Pattern.compile(
        "(?i)^(?:navigation (?:was |has been )?(?:cancelled|canceled|ended|stopped)|" +
        "(?:cancelled|canceled|ended|stopped) navigation)\\b.*");
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final AtomicLong generation = new AtomicLong();
    private final LinkedHashSet<String> navigation = new LinkedHashSet<>();
    private final Guidance guidance = new Guidance();
    private final Arrival arrival = new Arrival();
    private Arrows arrows;
    private Step lastStep;
    private int totalMeters = -1;
    private long etaUntil, remainingUntil;
    private String message = "Waiting for notification access";
    private String lastStatus = "";
    private final Runnable recheck = this::recheckActive;
    private final Runnable finishRemoval = this::finishRemoval;
    private final Runnable expireTrip = this::expireTrip;
    private final Runnable expireEstimate = () -> {
        if (step == null || !guidance.estimated()) return;
        step = lastStep = null;
        guidance.reset();
        publish("Maps active · Waiting for a fresh distance");
        logStatus("Estimated instruction expired");
    };

    static boolean active() { return key != null; }

    static boolean bridgeGap() {
        return active() && step == null && SystemClock.elapsedRealtime() < gapUntil;
    }

    private void clear(String message) {
        generation.incrementAndGet();
        main.removeCallbacks(recheck);
        main.removeCallbacks(finishRemoval);
        navigation.clear();
        key = null;
        resetRoute();
        publish(message);
        lastStatus = "";
    }

    private void resetRoute() {
        main.removeCallbacks(expireEstimate);
        step = null;
        lastStep = null;
        gapUntil = 0;
        guidance.reset();
        arrival.reset();
        totalMeters = -1;
        resetTrip();
    }

    private void resetTrip() {
        etaUntil = remainingUntil = 0;
        main.removeCallbacks(expireTrip);
        trip = Trip.EMPTY;
    }

    private void beginGap() {
        main.removeCallbacks(expireEstimate);
        if (step != null && arrival.step() == null) {
            gapUntil = SystemClock.elapsedRealtime() + GAP_MS;
            step = null;
        }
    }

    private void publish(String message) {
        this.message = message;
        String summary = trip.display();
        state = summary.isEmpty() ? message : message + " · " + summary;
    }

    private void logStatus(String status) {
        if (!status.equals(lastStatus)) {
            Log.i(TAG, status);
            lastStatus = status;
        }
    }

    @Override public void onListenerConnected() {
        clear("Waiting for Google Maps");
        enqueue(() -> warmArrows());
        StatusBarNotification[] active = activeNotifications(null);
        if (active != null) for (StatusBarNotification n : active) onNotificationPosted(n);
    }

    @Override public void onListenerDisconnected() { clear("Notification access disconnected"); }
    @Override public void onDestroy() {
        clear("Notification access disconnected");
        worker.shutdownNow();
        super.onDestroy();
    }
    @Override public void onNotificationRemoved(StatusBarNotification n) {
        if (n != null) remove(n.getKey());
    }

    private void remove(String removedKey) {
        if (!navigation.remove(removedKey) || !removedKey.equals(key)) return;
        String latest = null;
        for (String candidate : navigation) latest = candidate;
        generation.incrementAndGet();
        main.removeCallbacks(recheck);
        beginGap();
        long now = SystemClock.elapsedRealtime();
        if (arrival.step() == null) {
            updateTrip(Trip.EMPTY, now);
            publish("Maps active · Waiting for an update");
        }
        logStatus("Navigation notification temporarily missing");
        if (latest == null) {
            main.postDelayed(finishRemoval, Math.max(REMOVAL_MS, arrival.holdRemainingMs(now)));
        } else {
            // Keep blocking tests while this key is active, without replaying its superseded turn.
            key = latest;
            main.postDelayed(recheck, RECHECK_MS);
        }
    }

    private void finishRemoval() {
        if (navigation.isEmpty()) {
            clear("Waiting for Google Maps");
            logStatus("Navigation ended");
        }
    }

    private StatusBarNotification[] activeNotifications(String[] keys) {
        try {
            return keys == null ? getActiveNotifications() : getActiveNotifications(keys);
        } catch (RuntimeException e) {
            return null;
        }
    }

    private void recheckActive() {
        String current = key;
        if (current == null) return;
        String[] keys = navigation.toArray(new String[0]);
        StatusBarNotification[] active = activeNotifications(keys);
        // Prune missing fallbacks before removing the selected notification.
        for (String candidate : keys) {
            if (!candidate.equals(current) && !contains(active, candidate)) remove(candidate);
        }
        if (contains(active, current)) main.postDelayed(recheck, RECHECK_MS);
        else remove(current);
    }

    private static boolean contains(StatusBarNotification[] active, String candidate) {
        if (active != null) for (StatusBarNotification n : active) {
            if (n != null && candidate.equals(n.getKey())) return true;
        }
        return false;
    }

    private static String get(Bundle b, String field) {
        if (b == null) return "";
        CharSequence value = b.getCharSequence(field);
        return value == null ? "" : value.toString();
    }

    @Override public void onNotificationPosted(StatusBarNotification n) {
        if (n == null || !"com.google.android.apps.maps".equals(n.getPackageName())) return;
        final Notification notification;
        try {
            notification = n.getNotification();
            if ((notification.flags & Notification.FLAG_GROUP_SUMMARY) != 0) {
                onNotificationRemoved(n);
                return;
            }
        } catch (RuntimeException e) { return; }
        boolean nav = "navigation".equals(notification.category) ||
            "navigation_status_notification_group".equals(notification.getGroup());
        if (notification.actions != null) for (Notification.Action action : notification.actions)
            if (action != null && "Exit navigation".equalsIgnoreCase(String.valueOf(action.title))) nav = true;
        if (!nav) {
            onNotificationRemoved(n);
            return;
        }

        navigation.remove(n.getKey());
        navigation.add(n.getKey());
        Link link = Link.current;
        if (link != null) link.cancelSimulation();
        read(n.getKey(), notification);
    }

    private void read(String notificationKey, Notification notification) {
        final long ticket = generation.incrementAndGet();
        main.removeCallbacks(finishRemoval);
        main.removeCallbacks(recheck);
        main.postDelayed(recheck, RECHECK_MS);
        if (key == null) publish("Maps active · Reading instruction");
        beginGap();
        key = notificationKey;
        final Bundle extras;
        Bundle copied;
        try { copied = notification.extras == null ? new Bundle() : new Bundle(notification.extras); }
        catch (RuntimeException e) { copied = null; }
        extras = copied;
        // Maps' short-lived final notification can disappear before bitmap matching finishes.
        try {
            if ("Arriving".equalsIgnoreCase(get(extras, Notification.EXTRA_TITLE).trim())) {
                apply(new Reading(extras), null, "");
                return;
            }
        } catch (RuntimeException ignored) { /* Fall back to the guarded worker. */ }
        enqueue(() -> {
            if (generation.get() != ticket) return;
            Reading payload;
            try {
                payload = new Reading(extras);
            } catch (RuntimeException ignored) {
                payload = new Reading(null);
            }
            String icon = "";
            try {
                warmArrows();
                if (generation.get() != ticket) return;
                if (arrows != null) icon = arrows.match(notification);
            } catch (RuntimeException ignored) { }
            Step parsed;
            try {
                parsed = Step.notification(payload.title, payload.text, payload.big, payload.chip,
                    payload.primary, payload.secondary, icon);
            } catch (RuntimeException ignored) {
                parsed = null;
            }
            Reading reading = payload;
            String matched = icon;
            Step result = parsed;
            main.post(() -> {
                if (generation.get() != ticket) return;
                apply(reading, result, matched);
            });
        });
    }

    private void apply(Reading reading, Step parsed, String icon) {
        String routeStatus = reading.routeStatus();
        if ("Navigation ended".equals(routeStatus)) {
            clear("Waiting for Google Maps");
            logStatus(routeStatus);
            return;
        }
        if ("Rerouting".equals(routeStatus)) {
            resetRoute();
            publish("Maps active · " + routeStatus);
            logStatus(routeStatus);
            return;
        }
        long now = SystemClock.elapsedRealtime();
        if (reading.max >= 0 && totalMeters >= 0 && reading.max != totalMeters) resetRoute();
        if (reading.max >= 0) totalMeters = reading.max;
        Trip metadata = Trip.parse(reading.sub, reading.info, reading.summary, -1, -1, false);
        Trip body = Trip.parse("", "", reading.routeText, -1, -1, false);
        Trip progress = Trip.parse("", "", "", reading.progress, reading.max, reading.max >= 0);
        // A fresh route distance above the threshold takes precedence over an arrival signal.
        int freshRemaining = Math.max(Math.max(metadata.remainingMeters, body.remainingMeters),
            progress.remainingMeters);
        Step reached = arrival.update(freshRemaining, "Arrived".equals(routeStatus), now);
        if (reached != null) {
            step = reached;
            lastStep = null;
            gapUntil = 0;
            guidance.reset();
            resetTrip();
            publish("Destination reached");
            logStatus("Destination reached");
            return;
        }
        int bodyRemaining = body.remainingMeters >= 0 ? body.remainingMeters : progress.remainingMeters;
        updateTrip(new Trip(metadata.etaMinutes >= 0 ? metadata.etaMinutes : body.etaMinutes,
            metadata.remainingMeters >= 0 ? metadata.remainingMeters : bodyRemaining), now);

        Step next = guidance.update(parsed, reading.title, reading.text, reading.big,
            reading.chip, reading.primary, reading.secondary, icon, reading.progress, reading.max, now);
        if (next != null && next.meters < 0) next = null;
        if (next == null && lastStep != null && reading.conflicts(lastStep, icon)) {
            gapUntil = 0;
            lastStep = null;
            guidance.reset();
        }

        step = next;
        if (next != null) {
            gapUntil = 0;
            lastStep = next;
            boolean estimated = guidance.estimated();
            if (estimated) main.postDelayed(expireEstimate, guidance.estimateExpiry() - now);
            publish((estimated ? "~" : "") + next.meters + " m   " + next.label);
            logStatus(estimated ? "Estimated instruction" : "Instruction available");
        } else {
            String heading = reading.heading();
            publish(heading.isEmpty() ? "Maps active · Waiting for a turn and distance" :
                "Maps active · " + heading + " · Waiting for distance");
            logStatus("Instruction unavailable");
        }
    }

    private void updateTrip(Trip incoming, long now) {
        etaUntil = missingUntil(incoming.etaMinutes, trip.etaMinutes, etaUntil, now);
        remainingUntil = missingUntil(incoming.remainingMeters, trip.remainingMeters, remainingUntil, now);
        int eta = etaUntil > now ? trip.etaMinutes : incoming.etaMinutes;
        int remaining = remainingUntil > now ? trip.remainingMeters : incoming.remainingMeters;
        setTrip(eta, remaining);
        scheduleTripExpiry(now);
    }

    private static void setTrip(int eta, int remaining) {
        trip = eta < 0 && remaining < 0 ? Trip.EMPTY : new Trip(eta, remaining);
    }

    private static long missingUntil(int incoming, int previous, long until, long now) {
        if (incoming >= 0 || previous < 0) return 0;
        return until == 0 ? now + TRIP_GAP_MS : until;
    }

    private void expireTrip() {
        long now = SystemClock.elapsedRealtime();
        int eta = trip.etaMinutes;
        int remaining = trip.remainingMeters;
        if (etaUntil != 0 && etaUntil <= now) {
            eta = -1;
            etaUntil = 0;
        }
        if (remainingUntil != 0 && remainingUntil <= now) {
            remaining = -1;
            remainingUntil = 0;
        }
        setTrip(eta, remaining);
        scheduleTripExpiry(now);
        publish(message);
    }

    private void scheduleTripExpiry(long now) {
        main.removeCallbacks(expireTrip);
        long next = Long.MAX_VALUE;
        if (etaUntil > now) next = etaUntil;
        if (remainingUntil > now) next = Math.min(next, remainingUntil);
        if (next != Long.MAX_VALUE) main.postDelayed(expireTrip, next - now);
    }

    private static final class Reading {
        final String title, text, big, chip, primary, secondary, sub, info, summary, routeText;
        final int progress, max;

        Reading(Bundle extras) {
            title = instruction(get(extras, Notification.EXTRA_TITLE));
            String body = clean(get(extras, Notification.EXTRA_TEXT));
            boolean routeBody = ROUTE_SUMMARY.matcher(body).matches();
            text = routeBody ? "" : body;
            routeText = routeBody ? body : "";
            big = instruction(get(extras, Notification.EXTRA_BIG_TEXT));
            chip = instruction(get(extras, "android.shortCriticalText"));
            primary = instruction(get(extras, "android.ongoingActivityNoti.primaryInfo"));
            secondary = instruction(get(extras, "android.ongoingActivityNoti.secondaryInfo"));
            sub = get(extras, Notification.EXTRA_SUB_TEXT);
            info = get(extras, Notification.EXTRA_INFO_TEXT);
            summary = get(extras, Notification.EXTRA_SUMMARY_TEXT);

            boolean progressStyle = extras != null && PROGRESS_STYLE.equals(get(extras, Notification.EXTRA_TEMPLATE))
                && !extras.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE);
            int traveled = progressStyle ? extras.getInt(Notification.EXTRA_PROGRESS, -1) : -1;
            int total = progressStyle ? extras.getInt(Notification.EXTRA_PROGRESS_MAX, -1) : -1;
            boolean valid = traveled >= 0 && total > 0 && total != 100 && traveled <= total;
            progress = valid ? traveled : -1;
            max = valid ? total : -1;
        }

        private static String instruction(String value) {
            String cleaned = clean(value);
            return ROUTE_SUMMARY.matcher(cleaned).matches() ? "" : cleaned;
        }

        private static String clean(String value) {
            return value.replaceAll("\\p{Cf}", "").replaceAll("[\\p{Zs}\\s]+", " ").trim();
        }

        private String[] instructions() {
            return new String[]{title, text, big, chip, primary, secondary};
        }

        String routeStatus() {
            String[] fields = instructions();
            for (String field : fields) if (CANCELED.matcher(field).matches()) return "Navigation ended";
            if (Step.routeChanged(fields)) return "Rerouting";
            if ("Arriving".equalsIgnoreCase(title)) return "Arrived";
            for (String field : fields) {
                String status = field.toLowerCase(Locale.ROOT);
                if (status.matches("^(re[- ]?routing|recalculating|finding (a |an )?new route)\\b.*")) return "Rerouting";
                if (status.matches("^(you(?:'ve|’ve| have) arrived|arrived|reached (your |the )?destination|"
                    + "destination reached|you(?:'re|’re| are) at your destination)\\b.*")) return "Arrived";
            }
            return "";
        }

        String heading() {
            for (String field : instructions()) if (HEADING.matcher(field).matches()) return field;
            return "";
        }

        boolean conflicts(Step previous, String icon) {
            Step current = Step.nearTurn(title, text, big, chip, primary, secondary, icon);
            if (current != null) return current.symbol != previous.symbol || current.angle != previous.angle;
            if (icon.startsWith("roundabout cw ") &&
                (previous.symbol != 85 || !icon.equals("roundabout cw " + previous.angle))) return true;
            if (icon.startsWith("roundabout ccw ") &&
                (previous.symbol != 78 || !icon.equals("roundabout ccw " + previous.angle))) return true;
            if (differentDirection(Step.symbol(icon), previous.symbol)) return true;
            for (String field : instructions()) {
                String maneuver = field.replaceFirst("(?i)^(?:in )?" + DISTANCE + "\\s*[-–—·•,:]?\\s*", "");
                if (differentDirection(Step.symbol(maneuver), previous.symbol)) return true;
                if (maneuver.matches("(?i).*\\b(roundabout|rotary)\\b.*") &&
                    previous.symbol != 78 && previous.symbol != 85) return true;
            }
            return false;
        }

        private static boolean differentDirection(int direction, int previous) {
            return direction != 0 && direction != previous;
        }
    }

    private void warmArrows() {
        if (arrows != null) return;
        try {
            arrows = new Arrows(getApplicationContext());
        } catch (RuntimeException ignored) { arrows = null; }
    }

    private void enqueue(Runnable task) {
        try { worker.execute(task); }
        catch (RejectedExecutionException ignored) { }
    }
}
