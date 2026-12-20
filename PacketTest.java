package unbajaj;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

public class PacketTest {
    public static void main(String[] args) {
        byte[] start = Packet.encode(Packet.START);
        byte[] stop = Packet.encode(null);
        if (start.length != 48 || start[0] != 17 || start[1] != 71 || start[47] != 93 ||
            stop[0] != 16 || stop[1] != 0 || stop[47] != 21) throw new AssertionError("Lifecycle");
        Trip trip = new Trip(17 * 60 + 42, 6700);
        if (!Arrays.equals(start, Packet.encode(Packet.START, trip)) ||
            !Arrays.equals(stop, Packet.encode(null, trip))) throw new AssertionError("Lifecycle trip data");
        byte[] near = Packet.encode(new Step(73, 500, ""));
        if (near[4] != (byte)244 || near[5] != 1 || near[47] != 84) throw new AssertionError("Metres");
        byte[] far = Packet.encode(new Step(74, 2250, "High St"));
        if (far[0] != 1 || far[2] != 25 || far[4] != 2 || far[14] != 7 || far[15] != 'H')
            throw new AssertionError("Kilometres");
        byte[] round = Packet.encode(new Step(85, 100, "Exit 3", 2));
        if (round[1] != 85 || round[7] != 32 || (round[47] & 255) != 226)
            throw new AssertionError("Roundabout at 100m");
        Step closer = new Step(85, 99, "Exit 3", 2);
        byte[] steady = Packet.encode(closer);
        if (steady[1] != 85 || steady[7] != 32 || (steady[47] & 255) != 225)
            throw new AssertionError("Roundabout at 99m");
        if (!Arrays.equals(steady, Packet.encode(closer, Trip.EMPTY)) ||
            !Arrays.equals(steady, Packet.encode(closer, null))) throw new AssertionError("Unknown trip");

        testTripParsing();
        testHeartbeat();
        testArrival();
        testTripEncoding(closer);
        testGlyphs();
        testSimulator();
    }

    private static void testArrival() {
        Step arrival = Packet.arrival();
        if (arrival == Packet.arrival() || arrival.symbol != 72 || arrival.meters != 0 ||
            !arrival.label.equals("Destination reached")) throw new AssertionError("Arrival factory");
        byte[] expected = new byte[48];
        expected[0] = 17;
        expected[1] = 72;
        expected[12] = 5;
        expected[14] = 19;
        byte[] label = "Destination reached".getBytes(StandardCharsets.US_ASCII);
        System.arraycopy(label, 0, expected, 15, label.length);
        for (int i = 0; i < 47; i++) expected[47] += expected[i];
        if (!Arrays.equals(expected, Packet.encode(arrival, new Trip(123, 456))))
            throw new AssertionError("Arrival packet");
    }

    private static void testHeartbeat() {
        int[] percentages = {-1, 0, 19, 20, 39, 40, 59, 60, 79, 80, 99, 100, 101};
        int[] levels = {0, 0, 0, 1, 1, 2, 2, 3, 3, 4, 4, 4, 4};
        for (int i = 0; i < percentages.length; i++) {
            int sequence = 254 + i;
            byte[] frame = Packet.heartbeat(sequence, percentages[i]);
            if (frame.length != 55 || (frame[0] & 255) != 0xc0 ||
                (frame[1] & 255) != (levels[i] << 3) || frame[4] != 1 ||
                (frame[53] & 255) != (sequence & 255))
                throw new AssertionError("Heartbeat format at " + percentages[i] + "%");
            for (int index = 0; index < frame.length; index++) {
                if (index != 0 && index != 1 && index != 4 && index != 53 && frame[index] != 0)
                    throw new AssertionError("Heartbeat idle field " + index);
            }
        }
    }

    private static void testTripParsing() {
        checkTrip(Trip.parse("Arrive 12:13\u202fam", null, null, 3, 9459, true),
                  13, 9456, "ETA 12:13 AM · 9.5 km remaining");
        checkTrip(Trip.parse(null, null, "18 min · 6,7\u00a0km · 5:42 PM ETA", 3, 9459, true),
                  17 * 60 + 42, 6700, "ETA 5:42 PM · 6.7 km remaining");
        checkTrip(Trip.parse(null, "ETA 18:31", "350 m · Turn left", 3, 9459, false),
                  18 * 60 + 31, -1, "ETA 6:31 PM");
        checkTrip(Trip.parse("Arrive at 12:00 PM", null, null, 3, 100, true),
                  12 * 60, -1, "ETA 12:00 PM");
        checkTrip(Trip.parse("Arrive 00:00", null, null, 75, 90, true), 0, 15, "ETA 12:00 AM · 15 m remaining");
        checkTrip(Trip.parse(null, "1 h 18 min • 1 mi", null, 4, 3, true),
                  -1, 1609, "1.6 km remaining");
        checkTrip(Trip.parse(null, null, "Distance to destination: 500 m", -1, 9459, true),
                  -1, 500, "500 m remaining");
        checkTrip(Trip.parse(null, null, null, 90, 90, true), -1, 0, "0 m remaining");
        checkTrip(Trip.parse("18 min", "6.7 km", "350 m · Turn left · 18 min", 4, 3, true),
                  -1, -1, "");
        checkTrip(Trip.parse("ETA 13:00 PM", "Arrive 24:00", "ETA 18:60", -1, 9459, true),
                  -1, -1, "");
        if (Trip.parse(null, null, null, 0, 0, true) != Trip.EMPTY)
            throw new AssertionError("Missing trip");
    }

    private static void checkTrip(Trip trip, int eta, int remaining, String display) {
        if (trip.etaMinutes != eta || trip.remainingMeters != remaining || !trip.display().equals(display))
            throw new AssertionError("Expected " + display + ", got " + trip.display());
    }

    private static void testTripEncoding(Step step) {
        checkTripFrame(step, new Trip(17 * 60 + 42, 9456), 145, 42, 0x25, 45, 9, 0, 4);
        checkTripFrame(step, new Trip(10 * 60 + 59, 512), 17, 59, 0x2a, 0, 0, 2, 5);
        checkTripFrame(step, new Trip(12 * 60, -1), 145, 0, 0x2c, 0, 0, 0, 5);
        checkTripFrame(step, new Trip(0, -1), 17, 0, 0x2c, 0, 0, 0, 5);
        checkTripFrame(step, new Trip(-1, 1000), 17, 0, 0x20, 0, 1, 0, 4);
    }

    private static void checkTripFrame(Step step, Trip trip, int flags, int minute, int angleAndHour,
                                       int fraction, int wholeLo, int wholeHi, int gpsAndUnit) {
        byte[] frame = Packet.encode(step, trip);
        if (frame.length != 48 || (frame[0] & 255) != flags || frame[1] != step.symbol ||
            frame[2] != 0 || frame[3] != 0 || frame[4] != step.meters || frame[5] != 0 ||
            frame[6] != minute || frame[7] != angleAndHour || frame[8] != fraction ||
            frame[9] != 0 || frame[10] != wholeLo || frame[11] != wholeHi || frame[12] != gpsAndUnit)
            throw new AssertionError("Trip frame: " + trip.display());
        checkChecksum(frame, trip.display());
    }

    private static void testGlyphs() {
        int[] symbols = {67, 68, 69, 70, 71, 73, 74, 75, 76, 78, 79, 80, 81, 82, 85, 86, 88, 90};
        Set<Integer> expected = new HashSet<>();
        for (int symbol : symbols) {
            int sectors = symbol == 78 || symbol == 85 ? 8 : 1;
            for (int angle = 0; angle < sectors; angle++) expected.add(symbol * 8 + angle);
        }
        String[] cw = {"generic", "sharp left", "left", "slight left", "straight",
                       "slight right", "right", "sharp right"};
        for (int i = 0; i < Simulator.ARRIVAL; i++) {
            Step step = Simulator.sample(i, 99);
            String name = Simulator.NAMES[i];
            if (!expected.remove(step.symbol * 8 + step.angle))
                throw new AssertionError("Unexpected or repeated glyph: " + name);
            if ((step.symbol == 85 && !name.equals("Roundabout CW " + cw[step.angle])) ||
                (step.symbol == 78 && !name.equals("Roundabout CCW " + cw[(8 - step.angle) % 8])))
                throw new AssertionError("Roundabout name: " + name);

            byte[] frame = Packet.encode(step);
            checkChecksum(frame, name);
            String label = new String(frame, 15, frame[14], StandardCharsets.US_ASCII);
            String expectedLabel = "Test " + name.replace("Roundabout ", "Round ");
            if (frame[1] != step.symbol ||
                frame[7] != (step.angle << 4) || frame[4] != 99 || !label.equals(expectedLabel))
                throw new AssertionError("Encoded simulator glyph: " + name);
            for (int meters = 1; meters <= 100; meters++) {
                if (Packet.encode(Simulator.sample(i, meters))[1] != step.symbol)
                    throw new AssertionError("Arrow changed at " + meters + "m: " + name);
            }
        }
        if (!expected.isEmpty()) throw new AssertionError("Missing simulator glyphs: " + expected);

        for (int symbol : new int[]{0, 66, 72, 77, 83, 84, 87, 89, 91, 105}) {
            Step unknown = new Step(symbol, 50, "");
            if (Packet.encode(unknown)[1] != symbol)
                throw new AssertionError("Unexpected symbol: " + symbol);
        }
        Step heading = new Step(71, 0, "Head north");
        if (Packet.encode(heading)[1] != 71 || Packet.encode(new Step(73, -1, ""))[1] != 73)
            throw new AssertionError("Near-zero distance");
    }

    private static void checkChecksum(byte[] frame, String name) {
        int sum = 0;
        for (int i = 0; i < 47; i++) sum += frame[i] & 255;
        if ((sum & 255) != (frame[47] & 255)) throw new AssertionError("Checksum: " + name);
    }

    private static void testSimulator() {
        Simulator simulator = new Simulator();
        long now = 12345;
        if (simulator.current(now) != null) throw new AssertionError("Initially stopped");
        simulator.start(5, false, now);
        checkCurrent(simulator, now, 5, 200);
        checkCurrent(simulator, now + 1999, 5, 200);
        checkCurrent(simulator, now + 2000, 5, 100);
        checkCurrent(simulator, now + 3999, 5, 100);
        checkCurrent(simulator, now + 4000, 5, 50);
        checkCurrent(simulator, now + 5999, 5, 50);
        if (simulator.current(now + 6000) != null || simulator.current(now + 12000) != null)
            throw new AssertionError("Selected glyph did not expire");

        simulator.start(5, false, now);
        simulator.stop();
        if (simulator.current(now + 1000) != null) throw new AssertionError("Manual stop");

        simulator.start(5, true, now);
        for (int i = 0; i < Simulator.ARRIVAL; i++) {
            long turnStart = now + i * 6000L;
            checkCurrent(simulator, turnStart, i, 200);
            checkCurrent(simulator, turnStart + 2000, i, 100);
            checkCurrent(simulator, turnStart + 4000, i, 50);
        }
        long finished = now + Simulator.ARRIVAL * 6000L;
        Step arrival = simulator.current(finished);
        if (arrival == null || arrival.symbol != 72 || arrival.meters != 0 ||
            !arrival.label.equals("Destination reached") ||
            simulator.current(finished + 1999) != arrival ||
            simulator.current(finished + 4000) != arrival ||
            simulator.current(finished + 6000) != null || simulator.current(finished + 12000) != null)
            throw new AssertionError("Sweep did not expire");
        simulator.start(Simulator.ARRIVAL, false, finished + 20000);
        Step single = simulator.current(finished + 20000);
        if (single == null || single.symbol != 72 || single == arrival ||
            simulator.current(finished + 25999) != single || simulator.current(finished + 26000) != null)
            throw new AssertionError("Standalone arrival");
    }

    private static void checkCurrent(Simulator simulator, long now, int index, int meters) {
        Step actual = simulator.current(now);
        Step expected = Simulator.sample(index, meters);
        if (actual == null || actual.symbol != expected.symbol || actual.angle != expected.angle ||
            actual.meters != meters || !actual.label.equals(expected.label))
            throw new AssertionError("Simulator at " + now + ": expected " + expected.label + " at " + meters + "m");
    }
}
