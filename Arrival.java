package unbajaj;

final class Arrival {
    private static final int THRESHOLD_METERS = 80;
    private static final long HOLD_MS = 5000;

    private Step step;
    private long detectedAt;

    Step update(int freshRemainingMeters, boolean explicitlyArrived, long nowMs) {
        if (freshRemainingMeters > THRESHOLD_METERS) {
            reset();
        } else if (step == null && (freshRemainingMeters >= 0 || explicitlyArrived)) {
            step = Packet.arrival();
            detectedAt = nowMs;
        }
        return step;
    }

    Step step() { return step; }

    long holdRemainingMs(long nowMs) {
        return step == null ? 0 : Math.max(0, HOLD_MS - (nowMs - detectedAt));
    }

    void reset() {
        step = null;
        detectedAt = 0;
    }
}
