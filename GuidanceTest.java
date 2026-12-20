package unbajaj;

public class GuidanceTest {
    private static final String LEFT = "Turn left onto Main St";
    private static final String RIGHT = "Turn right onto Elm St";
    private static final int MAX = 5000;

    public static void main(String[] args) {
        Guidance guidance = new Guidance();
        update(guidance, LEFT, "50 m", "turn left", 10, 100, 0);
        check(guidance, update(guidance, LEFT, null, "turn left", 20, 100, 500), 0, 0, false);
        anchor(guidance);
        check(guidance, update(guidance, LEFT, null, "turn left", 101, MAX, 900), 0, 0, false);
        check(guidance, update(guidance, LEFT, null, "turn left", 110, MAX, 950), 0, 0, false);
        check(guidance, update(guidance, LEFT, null, "turn left", 141, MAX, 1000), 73, 40, true);
        check(guidance, update(guidance, LEFT, null, "turn left", 141, MAX, 2000), 73, 40, true);
        check(guidance, update(guidance, LEFT, null, "turn left", 171, MAX, 3000), 73, 10, true);
        check(guidance, update(guidance, RIGHT, null, "turn right", 172, MAX, 3100), 0, 0, false);
        check(guidance, update(guidance, LEFT, null, "turn left", 173, MAX, 3200), 0, 0, false);
        check(guidance, update(guidance, RIGHT, "100 m", "turn right", 180, MAX, 4000), 74, 100, false);
        check(guidance, update(guidance, RIGHT, null, "turn right", 240, MAX, 5000), 74, 40, true);
        check(guidance, update(guidance, RIGHT, "0 m", "turn right", 280, MAX, 6000), 74, 0, false);
        check(guidance, update(guidance, RIGHT, null, "turn right", 281, MAX, 7000), 0, 0, false);

        anchor(guidance);
        check(guidance, update(guidance, LEFT, null, "turn left", 141, MAX, 2000), 73, 40, true);
        check(guidance, update(guidance, LEFT, "45 m", "turn left", 145, MAX, 3000), 73, 45, false);
        check(guidance, update(guidance, LEFT, null, "turn left", 165, MAX, 4000), 73, 25, true);

        anchor(guidance);
        check(guidance, notify(guidance, LEFT, "Rerouting…", "", "turn left", 141, MAX, 2000), 0, 0, false);
        check(guidance, update(guidance, LEFT, null, "turn left", 151, MAX, 3000), 0, 0, false);
        anchor(guidance);
        check(guidance, update(guidance, LEFT, null, "turn left", 141, MAX, 30_899), 73, 40, true);
        check(guidance, update(guidance, LEFT, null, "turn left", 151, MAX, 30_900), 0, 0, false);

        breaksAnchor("Turn left onto Elm St", "", "turn left", 141, MAX);       // changed street
        breaksAnchor(LEFT, "Turn left onto Elm St", "turn left", 141, MAX);      // conflicting streets
        breaksAnchor(LEFT, "Turn right", "turn left", 141, MAX);                // conflicting text
        breaksAnchor(LEFT, "", "turn right", 141, MAX);                        // conflicting icon
        breaksAnchor(LEFT, "", "slight left", 141, MAX);                        // conflicting shape
        breaksAnchor("Sharp left onto Main St", "", "sharp left", 141, MAX);   // changed shape
        breaksAnchor(LEFT, "", "turn left", 141, MAX + 1);                      // changed route length
        breaksAnchor(LEFT, "", "turn left", 100, MAX);                          // regressed past anchor
        breaksAnchor(LEFT, "", "turn left", 181, MAX);                          // exactly at anchor distance
        breaksAnchor(LEFT, "", "turn left", 182, MAX);                          // passed anchor distance
        breaksAnchor(LEFT, "", "turn left", -1, -1);                            // no confirmed progress
        breaksAnchor("Head south", "Head south", "straight", 141, MAX);

        anchor(guidance);
        check(guidance, update(guidance, LEFT, null, "turn left", 141, MAX, 2000), 73, 40, true);
        check(guidance, update(guidance, LEFT, null, "turn left", 131, MAX, 3000), 0, 0, false);
        check(guidance, update(guidance, LEFT, null, "turn left", 151, MAX, 4000), 0, 0, false);
        anchor(guidance);
        check(guidance, notify(guidance, LEFT, "5 km · 12 min · ETA 4:30", "", "turn left", 141, MAX, 2000),
            73, 40, true);
        guidance.reset();
        if (guidance.estimated()) throw new AssertionError("Reset must clear estimated status");
        check(guidance, update(guidance, LEFT, null, "turn left", 151, MAX, 3000), 0, 0, false);

        check(guidance, update(guidance, LEFT, "151 m", "turn left", 101, MAX, 900), 73, 151, false);
        check(guidance, update(guidance, LEFT, null, "turn left", 212, MAX, 2000), 0, 0, false);
        check(guidance, update(guidance, LEFT, "80 m", "turn left", -1, -1, 900), 73, 80, false);
        check(guidance, update(guidance, LEFT, null, "turn left", 141, MAX, 2000), 0, 0, false);

        String round = "At the roundabout take the 2nd exit onto Main St";
        check(guidance, update(guidance, round, "80 m", "roundabout cw 2", 101, MAX, 900), 85, 80, false);
        Step estimatedRound = update(guidance, round, "", "roundabout cw 2", 141, MAX, 2000);
        check(guidance, estimatedRound, 85, 40, true);
        if (estimatedRound.angle != 2) throw new AssertionError("Estimate must preserve roundabout angle");
        check(guidance, update(guidance, round, "", "roundabout cw 3", 151, MAX, 3000), 0, 0, false);
        check(guidance, update(guidance, round, "", "roundabout cw 2", 161, MAX, 4000), 0, 0, false);

        check(guidance, update(guidance, "Turn left", "80 m", "turn left", 101, MAX, 900), 73, 80, false);
        check(guidance, update(guidance, LEFT, null, "turn left", 141, MAX, 2000), 73, 40, true);
        check(guidance, update(guidance, "Turn left", null, "turn left", 151, MAX, 3000), 73, 30, true);
        check(guidance, update(guidance, "Turn left onto Elm St", null, "turn left", 161, MAX, 4000), 0, 0, false);
    }

    private static void anchor(Guidance guidance) {
        guidance.reset();
        check(guidance, update(guidance, LEFT, "80 m", "turn left", 101, MAX, 900), 73, 80, false);
    }

    private static void breaksAnchor(String title, String text, String icon, int progress, int max) {
        Guidance guidance = new Guidance();
        anchor(guidance);
        check(guidance, notify(guidance, title, text, "", icon, progress, max, 2000), 0, 0, false);
        check(guidance, update(guidance, LEFT, null, "turn left", 151, MAX, 3000), 0, 0, false);
    }

    private static Step update(Guidance guidance, String title, String chip, String icon, int progress,
                               int max, long nowMs) {
        return notify(guidance, title, "", chip, icon, progress, max, nowMs);
    }

    private static Step notify(Guidance guidance, String title, String text, String chip, String icon,
                               int progress, int max, long nowMs) {
        Step parsed = Step.notification(title, text, "", chip, title, "", icon);
        return guidance.update(parsed, title, text, "", chip, title, "", icon, progress, max, nowMs);
    }

    private static void check(Guidance guidance, Step step, int symbol, int meters, boolean estimated) {
        if ((step == null ? symbol != 0 : step.symbol != symbol || step.meters != meters) ||
            guidance.estimated() != estimated)
            throw new AssertionError("Expected " + symbol + " at " + meters + " m, estimated=" + estimated +
                "; got " + (step == null ? "no step" : step.symbol + " at " + step.meters + " m") +
                ", estimated=" + guidance.estimated());
    }
}
