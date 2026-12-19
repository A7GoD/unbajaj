package unbajaj;

import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Set;

public class PacketTest {
    public static void main(String[] args) {
        byte[] start = Packet.encode(Packet.START);
        byte[] stop = Packet.encode(null);
        if (start.length != 48 || start[0] != 17 || start[1] != 71 || start[47] != 93 ||
            stop[0] != 16 || stop[1] != 0 || stop[47] != 21) throw new AssertionError("Lifecycle");
        if (Packet.blinks(Packet.START) || Packet.blinks(null)) throw new AssertionError("Lifecycle blink");
        byte[] near = Packet.encode(new Step(73, 500, ""));
        if (near[4] != (byte)244 || near[5] != 1 || near[47] != 84) throw new AssertionError("Metres");
        byte[] far = Packet.encode(new Step(74, 2250, "High St"));
        if (far[0] != 1 || far[2] != 25 || far[4] != 2 || far[14] != 7 || far[15] != 'H')
            throw new AssertionError("Kilometres");
        byte[] round = Packet.encode(new Step(85, 100, "Exit 3", 2));
        if (round[1] != 85 || round[7] != 32 || (round[47] & 255) != 226)
            throw new AssertionError("Roundabout at 100m");
        Step closer = new Step(85, 99, "Exit 3", 2);
        byte[] blink = Packet.encode(closer);
        byte[] steady = Packet.encode(closer, false);
        if (blink[1] != 117 || blink[7] != 32 || blink[47] != 1 ||
            steady[1] != 85 || steady[7] != 32 || (steady[47] & 255) != 225 ||
            closer.symbol != 85 || closer.meters != 99 || closer.angle != 2)
            throw new AssertionError("Roundabout at 99m");

        testGlyphs();
        testSimulator();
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
        for (int i = 0; i < Simulator.NAMES.length; i++) {
            Step step = Simulator.sample(i, 99);
            String name = Simulator.NAMES[i];
            if (!expected.remove(step.symbol * 8 + step.angle))
                throw new AssertionError("Unexpected or repeated glyph: " + name);
            if ((step.symbol == 85 && !name.equals("Roundabout CW " + cw[step.angle])) ||
                (step.symbol == 78 && !name.equals("Roundabout CCW " + cw[(8 - step.angle) % 8])))
                throw new AssertionError("Roundabout name: " + name);

            byte[] frame = Packet.encode(step);
            byte[] steady = Packet.encode(step, false);
            checkChecksum(frame, name);
            checkChecksum(steady, name);
            String label = new String(frame, 15, frame[14], StandardCharsets.US_ASCII);
            String expectedLabel = "Test " + name.replace("Roundabout ", "Round ");
            boolean expectedBlink = step.symbol != 86;
            int expectedSymbol = expectedBlink ? step.symbol + 32 : step.symbol;
            if (Packet.blinks(step) != expectedBlink || frame[1] != expectedSymbol || steady[1] != step.symbol ||
                frame[7] != (step.angle << 4) || frame[4] != 99 || !label.equals(expectedLabel))
                throw new AssertionError("Encoded simulator glyph: " + name);
            Step boundary = Simulator.sample(i, 100);
            if (Packet.blinks(boundary) || Packet.encode(boundary)[1] != step.symbol)
                throw new AssertionError("100m boundary: " + name);
        }
        if (!expected.isEmpty()) throw new AssertionError("Missing simulator glyphs: " + expected);

        for (int symbol : new int[]{0, 66, 72, 77, 83, 84, 87, 89, 91, 105}) {
            Step unknown = new Step(symbol, 50, "");
            if (Packet.blinks(unknown) || Packet.encode(unknown)[1] != symbol)
                throw new AssertionError("Unexpected blink: " + symbol);
        }
        Step heading = new Step(71, 0, "Head north");
        if (Packet.blinks(heading) || Packet.encode(heading)[1] != 71 ||
            Packet.blinks(new Step(73, -1, "")) || !Packet.blinks(new Step(73, 1, "")))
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
        for (int i = 0; i < Simulator.NAMES.length; i++) {
            long turnStart = now + i * 6000L;
            checkCurrent(simulator, turnStart, i, 200);
            checkCurrent(simulator, turnStart + 2000, i, 100);
            checkCurrent(simulator, turnStart + 4000, i, 50);
        }
        long finished = now + Simulator.NAMES.length * 6000L;
        if (simulator.current(finished) != null || simulator.current(finished + 6000) != null)
            throw new AssertionError("Sweep did not expire");
    }

    private static void checkCurrent(Simulator simulator, long now, int index, int meters) {
        Step actual = simulator.current(now);
        Step expected = Simulator.sample(index, meters);
        if (actual == null || actual.symbol != expected.symbol || actual.angle != expected.angle ||
            actual.meters != meters || !actual.label.equals(expected.label))
            throw new AssertionError("Simulator at " + now + ": expected " + expected.label + " at " + meters + "m");
    }
}
