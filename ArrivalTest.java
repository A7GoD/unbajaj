package unbajaj;

public class ArrivalTest {
    public static void main(String[] args) {
        Arrival arrival = new Arrival();
        check(arrival.update(81, false, 0) == null, "81 m is outside the arrival threshold");
        check(arrival.update(-1, false, 1) == null, "Missing distance does not trigger arrival");
        check(arrival.update(81, true, 2) == null, "Fresh 81 m overrides arrived text");

        Step first = arrival.update(80, false, 3);
        check(first != null && first.symbol == 72, "80 m triggers the destination symbol");
        check(arrival.update(0, true, 1000) == first, "Repeated arrival retains the same step");
        check(arrival.update(-1, false, 2000) == first, "Unknown updates retain the same step");
        check(arrival.holdRemainingMs(2003) == 3000, "Hold starts at first detection");
        check(arrival.holdRemainingMs(5003) == 0, "Hold expires after five seconds");
        check(arrival.step() == first, "Hold expiry alone does not clear an active arrival");

        check(arrival.update(81, true, 5100) == null, "Fresh distance resumes the route");
        check(arrival.holdRemainingMs(5100) == 0, "Resumed route clears the hold");
        check(arrival.update(-1, false, 5200) == null, "Resumed route stays active without fresh evidence");

        Step explicit = arrival.update(-1, true, 5300);
        check(explicit != null && explicit != first, "Arrived text can start a new arrival without distance");
        arrival.reset();
        check(arrival.step() == null && arrival.holdRemainingMs(5300) == 0, "Reset clears arrival and hold");
        check(arrival.update(-1, false, 5400) == null, "An unknown new route starts without arrival");
        Step zero = arrival.update(0, false, 5500);
        check(zero != null && zero != explicit, "Fresh 0 m starts a new arrival after reset");
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
