package unbajaj;

import java.nio.charset.StandardCharsets;

final class Packet {
    static final Step START = new Step(71, 0, "");

    static Step arrival() {
        return new Step(72, 0, "Destination reached");
    }

    static byte[] encode(Step step) {
        return encode(step, Trip.EMPTY);
    }

    static byte[] encode(Step step, Trip trip) {
        byte[] frame = new byte[48];
        int m = step == null ? 0 : step.meters;
        frame[0] = (byte)((step == null ? 0 : 1) | (m < 1000 ? 16 : 0));
        frame[1] = (byte)(step == null ? 0 : step.symbol);
        writeDistance(frame, 2, m);
        frame[7] = (byte)((step == null ? 0 : (step.angle & 15)) << 4);
        frame[12] = 5; // GPS active, with metres as the default destination unit
        if (step != null && step != START && step.symbol != 72 && trip != null) {
            if (trip.etaMinutes >= 0) {
                int hour = trip.etaMinutes / 60;
                if (hour >= 12) frame[0] |= (byte)0x80;
                frame[6] = (byte)(trip.etaMinutes % 60);
                frame[7] |= (byte)((hour + 11) % 12 + 1);
            }
            if (trip.remainingMeters >= 0) {
                writeDistance(frame, 8, trip.remainingMeters);
                if (trip.remainingMeters >= 1000) frame[12] &= ~1;
            }
        }
        if (step != null) {
            String label = step.label.replaceAll("[^a-zA-Z0-9.]+", " ").trim();
            if (label.length() > 31) label = label.substring(0, 31) + ".";
            frame[14] = (byte)label.length();
            System.arraycopy(label.getBytes(StandardCharsets.US_ASCII), 0, frame, 15, label.length());
        }
        for (int i = 0; i < 47; i++) frame[47] += frame[i];
        return frame;
    }

    static byte[] heartbeat(int sequence, int batteryPercent) {
        byte[] frame = new byte[55];
        frame[0] = (byte)0xc0;
        int percent = Math.max(0, Math.min(100, batteryPercent));
        frame[1] = (byte)(Math.min(4, percent / 20) << 3);
        frame[4] = 1; // Idle
        frame[53] = (byte)sequence;
        return frame;
    }

    // N250 TBT: fractions in hundredths, followed by whole units, little endian.
    private static void writeDistance(byte[] frame, int offset, int meters) {
        int whole = meters < 1000 ? meters : meters / 1000;
        frame[offset] = (byte)(meters < 1000 ? 0 : meters % 1000 / 10);
        frame[offset + 2] = (byte)whole;
        frame[offset + 3] = (byte)(whole >> 8);
    }
}
