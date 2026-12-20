package unbajaj;

final class Simulator {
    private static final Step[] GLYPHS = {
        new Step(67, 0, "Slight left"),
        new Step(68, 0, "Slight right"),
        new Step(69, 0, "Sharp left"),
        new Step(70, 0, "Sharp right"),
        new Step(71, 0, "Straight"),
        new Step(73, 0, "Turn left"),
        new Step(74, 0, "Turn right"),
        new Step(75, 0, "Ramp left"),
        new Step(76, 0, "Ramp right"),
        new Step(79, 0, "U turn left"),
        new Step(80, 0, "U turn right"),
        new Step(81, 0, "Fork left"),
        new Step(82, 0, "Fork right"),
        new Step(86, 0, "Merge"),
        new Step(88, 0, "Keep right"),
        new Step(90, 0, "Keep left"),
        new Step(85, 0, "Roundabout CW generic"),
        new Step(85, 0, "Roundabout CW sharp left", 1),
        new Step(85, 0, "Roundabout CW left", 2),
        new Step(85, 0, "Roundabout CW slight left", 3),
        new Step(85, 0, "Roundabout CW straight", 4),
        new Step(85, 0, "Roundabout CW slight right", 5),
        new Step(85, 0, "Roundabout CW right", 6),
        new Step(85, 0, "Roundabout CW sharp right", 7),
        new Step(78, 0, "Roundabout CCW generic"),
        new Step(78, 0, "Roundabout CCW sharp right", 1),
        new Step(78, 0, "Roundabout CCW right", 2),
        new Step(78, 0, "Roundabout CCW slight right", 3),
        new Step(78, 0, "Roundabout CCW straight", 4),
        new Step(78, 0, "Roundabout CCW slight left", 5),
        new Step(78, 0, "Roundabout CCW left", 6),
        new Step(78, 0, "Roundabout CCW sharp left", 7),
    };
    static final int ARRIVAL = GLYPHS.length;
    static final String[] NAMES = new String[ARRIVAL + 1];
    static {
        for (int i = 0; i < GLYPHS.length; i++) NAMES[i] = GLYPHS[i].label;
        NAMES[ARRIVAL] = Packet.arrival().label;
    }

    private static final int[] DISTANCES = {200, 100, 50};
    private static final long PHASE_MS = 2000;

    private int first;
    private int count;
    private long startedAt;
    private Step arrival;

    static Step sample(int index, int meters) {
        if (index == ARRIVAL) return Packet.arrival();
        Step glyph = GLYPHS[index];
        // Keep the full direction within the packet's 31-character label limit.
        String label = "Test " + glyph.label.replace("Roundabout ", "Round ");
        return new Step(glyph.symbol, meters, label, glyph.angle);
    }

    void start(int index, boolean all, long nowMs) {
        if (!all && (index < 0 || index >= NAMES.length))
            throw new IndexOutOfBoundsException("Simulator glyph: " + index);
        first = all ? 0 : index;
        count = all ? NAMES.length : 1;
        arrival = all || index == ARRIVAL ? Packet.arrival() : null;
        startedAt = nowMs;
    }

    void stop() {
        count = 0;
    }

    Step current(long nowMs) {
        if (count == 0) return null;
        long phase = Math.max(0, nowMs - startedAt) / PHASE_MS;
        long offset = phase / DISTANCES.length;
        if (offset >= count) {
            stop();
            return null;
        }
        if (first + offset == ARRIVAL) return arrival;
        return sample(first + (int)offset, DISTANCES[(int)(phase % DISTANCES.length)]);
    }
}
