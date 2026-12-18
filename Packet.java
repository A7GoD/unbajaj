package unbajaj;

import java.nio.charset.StandardCharsets;

final class Packet {
    static final Step START = new Step(71, 0, "");
    static final Step TEST = new Step(73, 200, "Display test");

    // N250 TBT: fractions in hundredths, followed by whole units, little endian.
    static byte[] encode(Step step) {
        byte[] frame = new byte[48];
        int m = step == null ? 0 : step.meters;
        int whole = m < 1000 ? m : m / 1000;
        frame[0] = (byte)((step == null ? 0 : 1) | (m < 1000 ? 16 : 0));
        frame[1] = (byte)(step == null ? 0 : step.symbol);
        frame[2] = (byte)(m < 1000 ? 0 : m % 1000 / 10);
        frame[4] = (byte)whole;
        frame[5] = (byte)(whole >> 8);
        frame[7] = (byte)((step == null ? 0 : (step.angle & 15)) << 4);
        frame[12] = 5; // total in metres, GPS active
        if (step != null) {
            String label = step.label.replaceAll("[^a-zA-Z0-9.]+", " ").trim();
            if (label.length() > 31) label = label.substring(0, 31) + ".";
            frame[14] = (byte)label.length();
            System.arraycopy(label.getBytes(StandardCharsets.US_ASCII), 0, frame, 15, label.length());
        }
        for (int i = 0; i < 47; i++) frame[47] += frame[i];
        return frame;
    }
}
