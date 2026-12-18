package unbajaj;

public class StepTest {
    public static void main(String[] args) {
        Step heading = Step.notification("Head south", null, null, "", "Head south", "", "");
        if (heading == null || heading.symbol != 71 || heading.meters != 0 ||
            !heading.label.equals("Head south")) throw new AssertionError("S23 initial heading");
        Step turn = Step.notification("Turn left onto High St", null, "", "150 m", "", "", "");
        if (turn == null || turn.symbol != 73 || turn.meters != 150)
            throw new AssertionError("ProgressStyle distance");
        if (Step.notification("Turn right", null, "", "", "", "", "") != null)
            throw new AssertionError("Missing turn distance must not imply turn now");
        check("0 m", "Head south", "", 71, 0);
        check("200 m - Turn left onto High St", "", "", 73, 200);
        check("1.2 km", "Keep right at the fork", "", 88, 1200);
        check("1,5 km · NH 48", "30 min · 22 km", "ic_turn_right", 74, 1500);
        check("In 300 ft – Make a U-turn", "", "", 80, 91);
        check("50 m • Turn right then turn left", "", "", 74, 50);
        check("150 m - Left Bank Road", "25 min · 10 km", "", 0, 0);
        check("Rerouting…", "Turn left", "", 0, 0);
        check("40 min · 5 km", "Turn right", "", 0, 0);
        check("100 m - At the roundabout take the second exit", "", "", 0, 0);
    }

    static void check(String title, String text, String icon, int code, int meters) {
        Step s = Step.parse(title, text, icon);
        if (s == null ? code != 0 : code != s.symbol || meters != s.meters)
            throw new AssertionError(title);
    }
}
