package unbajaj;

public class StepTest {
    public static void main(String[] args) {
        if (Step.notification("Head south", null, null, "", "Head south", "", "straight") != null)
            throw new AssertionError("Duplicate heading without a distance");
        Step turn = Step.notification("Turn left onto High St", null, "", "150 m", "", "", "");
        if (turn == null || turn.symbol != 73 || turn.meters != 150)
            throw new AssertionError("ProgressStyle distance");
        if (Step.notification("Turn right", null, "", "", "", "", "") != null)
            throw new AssertionError("Missing turn distance must not imply turn now");
        check("0 m", "Head south", "", 0, 0);
        check("0 m Turn left onto Main St", "", "turn left", 73, 0);
        check("0 m", "", "turn right", 74, 0);
        check("1 ft", "Turn right", "", 0, 0);
        check("200 m - Turn left onto High St", "", "", 73, 200);
        check("1.2 km", "Keep right at the fork", "", 82, 1200);
        check("1,5 km · NH 48", "30 min · 22 km", "ic_turn_right", 74, 1500);
        check("In 300 ft – Make a U-turn", "", "", 80, 91);
        check("50 m • Turn right then turn left", "", "", 74, 50);
        check("150 m - Left Bank Road", "25 min · 10 km", "", 0, 0);
        check("Rerouting…", "Turn left", "", 0, 0);
        check("100 m - Turn left", "Recalculating route…", "turn left", 0, 0);
        check("40 min · 5 km", "Turn right", "", 0, 0);
        check("5 km · 12 min · ETA 4:30", "Turn right", "turn right", 0, 0);
        check("5 km · ETA 4:30", "Turn right", "turn right", 0, 0);
        check("5 km | 4:30 PM ETA", "Turn right", "turn right", 0, 0);
        check("5 km to destination", "Turn right", "turn right", 0, 0);
        Step withSummary = Step.notification("5 km · 12 min · ETA 4:30", "Turn right", "",
            "80 m", "", "", "turn right");
        if (withSummary == null || withSummary.meters != 80 || !withSummary.label.equals("Turn right"))
            throw new AssertionError("Ignore route summary when actual turn distance is present");
        check("100 m - At the roundabout take the second exit", "", "", 0, 0);
        Step fork = Step.parse("100 m - Keep right at the fork", "", "");
        if (fork == null || fork.symbol != 82) throw new AssertionError("fork wording");
        Step ramp = Step.parse("100 m - Take the ramp to the left", "", "");
        if (ramp == null || ramp.symbol != 75) throw new AssertionError("ramp wording");
        Step conflict = Step.parse("100 m - Turn left", "", "turn right");
        if (conflict != null) throw new AssertionError("direction conflict");
        Step image = Step.parse("100 m", "", "slight left");
        if (image == null || image.symbol != 67 || image.label.isEmpty()) throw new AssertionError("icon maneuver");
        Step round = Step.parse("100 m - At the roundabout take the 3rd exit", "", "roundabout cw 2");
        if (round == null || round.symbol != 85 || round.angle != 2 || !round.label.startsWith("Exit 3"))
            throw new AssertionError("roundabout fusion");
        Step roundStreet = Step.parse("150 m · Main St", "", "roundabout cw 2");
        if (roundStreet == null || roundStreet.symbol != 85 || roundStreet.meters != 150 ||
            roundStreet.angle != 2 || !roundStreet.label.equals("Main St"))
            throw new AssertionError("bitmap-only roundabout with street");
        Step roundExit = Step.parse("150 m", "Take the 2nd exit onto Main St", "roundabout ccw 3");
        if (roundExit == null || roundExit.symbol != 78 || roundExit.meters != 150 ||
            roundExit.angle != 3 || !roundExit.label.equals("Exit 2 Main St"))
            throw new AssertionError("bitmap-only roundabout with ordinal and street");
        if (Step.parse("100 m - At the roundabout take the second exit", "", "") != null)
            throw new AssertionError("roundabout requires matched icon");
        if (Step.notification("100 m - Turn left", "", "", "", "", "", "turn right") != null)
            throw new AssertionError("notification direction conflict");
        Step keep = Step.notification("1 km", "Keep right at the fork", "", "", "", "", "");
        if (keep == null || keep.symbol != 82 || !keep.label.toLowerCase().contains("fork"))
            throw new AssertionError("notification keep label");
        Step split = Step.notification("100 m - At the roundabout", "", "", "take the third exit",
            "", "High St", "roundabout ccw 0");
        if (split == null || split.symbol != 78 || split.angle != 0 || !split.label.equals("Exit 3 High St"))
            throw new AssertionError("split roundabout exit");
        Step cw0 = Step.notification("100 m - At the roundabout", "", "", "", "", "", "roundabout cw 0");
        if (cw0 == null || cw0.symbol != 85 || cw0.angle != 0) throw new AssertionError("unknown angle");
        Step forkUpgrade = Step.notification("100 m - Keep right at the fork", "", "", "", "", "", "fork right");
        if (forkUpgrade == null || forkUpgrade.symbol != 82) throw new AssertionError("same-side fork upgrade");
        check("100 m", "Keep right", "fork right", 82, 100);
        check("100 m", "Keep left", "ramp left", 75, 100);
        check("100 m", "Keep right", "fork left", 0, 0);
        check("100 m", "take the ramp", "fork left", 75, 100);
        check("100 m", "take the ramp", "fork right", 76, 100);
        Step merge = Step.notification("100 m - Merge", "", "", "", "", "", "merge");
        if (merge == null || merge.symbol != 86 || merge.label.equals("Roundabout clockwise"))
            throw new AssertionError("merge classification");
        if (Step.notification("Keep right at the fork", "", "", "", "", "", "fork right") != null)
            throw new AssertionError("missing distance");
        Step uturn = Step.notification("100 m - Make a U-turn", "", "", "", "", "", "u turn left");
        if (uturn == null || uturn.symbol != 79) throw new AssertionError("icon u-turn direction");
        check("100 m", "U-turn", "u turn left", 79, 100);
        Step uturnStreet = Step.parse("100 m", "Make a U-turn onto Right Bank Road", "u turn left");
        if (uturnStreet == null || uturnStreet.symbol != 79 || !uturnStreet.label.equals("Right Bank Road"))
            throw new AssertionError("street name must not set U-turn direction");
        check("100 m", "U-turn right onto Left Bank Road", "u turn left", 0, 0);
        check("100 m", "Turn left onto Sharp Right Lane", "turn left", 73, 100);
    }

    static void check(String title, String text, String icon, int code, int meters) {
        Step s = Step.parse(title, text, icon);
        if (s == null ? code != 0 : code != s.symbol || meters != s.meters)
            throw new AssertionError(title);
    }
}
