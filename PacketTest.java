package unbajaj;

public class PacketTest {
    public static void main(String[] args) {
        byte[] start = Packet.encode(Packet.START);
        byte[] stop = Packet.encode(null);
        if (start.length != 48 || start[0] != 17 || start[1] != 71 || start[47] != 93 ||
            stop[0] != 16 || stop[1] != 0 || stop[47] != 21) throw new AssertionError("Lifecycle");
        byte[] near = Packet.encode(new Step(73, 500, ""));
        if (near[4] != (byte)244 || near[5] != 1 || near[47] != 84) throw new AssertionError("Metres");
        byte[] far = Packet.encode(new Step(74, 2250, "High St"));
        if (far[0] != 1 || far[2] != 25 || far[4] != 2 || far[14] != 7 || far[15] != 'H')
            throw new AssertionError("Kilometres");
        byte[] round = Packet.encode(new Step(85, 100, "Exit 3", 2));
        if ((round[7] & 255) != 32 || (round[47] & 255) != 226)
            throw new AssertionError("Roundabout angle/checksum");
    }
}
