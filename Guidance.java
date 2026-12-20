package unbajaj;

/** Tracks distance to the current maneuver from confirmed Maps progress. Main-thread only. */
final class Guidance {
    private static final int MAX_ANCHOR_METERS = 150;
    private static final int MAX_ESTIMATE_METERS = 60;
    private static final long MAX_ANCHOR_AGE_MS = 30_000;

    private Step anchor;
    private int anchorProgress, lastProgress, routeMax;
    private long anchorTimeMs;
    private String identity;
    private boolean estimated;

    Step update(Step parsed, String title, String text, String big, String chip, String primary,
                String secondary, String icon, int progress, int max, long nowMs) {
        if (Step.routeChanged(title, text, big, chip, primary, secondary)) {
            reset();
            return null;
        }

        estimated = false;
        boolean validProgress = max > 0 && max != 100 && progress >= 0 && progress <= max;
        if (parsed != null) {
            reset();
            if (validProgress && parsed.symbol != 71 && parsed.meters > 0 &&
                parsed.meters <= MAX_ANCHOR_METERS) {
                anchor = parsed;
                anchorProgress = lastProgress = progress;
                routeMax = max;
                anchorTimeMs = nowMs;
                identity = parsed.identity;
            }
            return parsed;
        }

        if (anchor == null) return null;
        if (!validProgress || max != routeMax || progress < lastProgress ||
            nowMs - anchorTimeMs >= MAX_ANCHOR_AGE_MS) {
            reset();
            return null;
        }

        Step current = Step.nearTurn(title, text, big, chip, primary, secondary, icon);
        int traveled = progress - anchorProgress;
        int remaining = anchor.meters - traveled;
        if (current == null || current.symbol != anchor.symbol || current.angle != anchor.angle ||
            (!identity.isEmpty() && !current.identity.isEmpty() && !identity.equals(current.identity)) ||
            remaining <= 0) {
            reset();
            return null;
        }

        lastProgress = progress;
        if (!current.identity.isEmpty()) identity = current.identity;
        if (traveled == 0 || remaining > MAX_ESTIMATE_METERS) return null;
        estimated = true;
        return current.withDistance(remaining);
    }

    void reset() {
        anchor = null;
        estimated = false;
    }

    boolean estimated() { return estimated; }
    long estimateExpiry() { return anchorTimeMs + MAX_ANCHOR_AGE_MS; }
}
