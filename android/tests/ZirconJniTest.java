package local.roselink.lite;

import java.io.ByteArrayOutputStream;
import java.util.Arrays;
import java.util.List;

/** Host tests that exercise callbacks and byte arrays through the actual JNI library. */
public final class ZirconJniTest {
    private static int checks;

    public static void main(String[] args) {
        // First entry may come from the decoder before the UI has loaded any settings.
        ZirconProtocol.Decoder decoder = new ZirconProtocol.Decoder();
        check(decoder.accept(new byte[]{(byte) 0xdd, 0, 0}, 3).isEmpty(), "zero-length block");
        reject(() -> decoder.accept(null, 0));
        reject(() -> decoder.accept(new byte[1], 2));
        reject(() -> ZirconProtocol.frame(0, null));
        reject(() -> ZirconProtocol.frame(0, new byte[256]));
        reject(() -> ZirconProtocol.payload(null, 0));
        reject(() -> ZirconProtocol.payload("not-a-key", 1));
        reject(() -> ZirconProtocol.payload("game", 256));
        check(!ZirconProtocol.apply(null, new DeviceState()), "ignore null payload");
        check(!ZirconProtocol.apply(new byte[]{9, 1}, null), "ignore missing state");
        check(!ZirconProtocol.apply(new byte[256], new DeviceState()), "bounded TV length");

        for (ControlSpec spec : ZirconProtocol.controls()) {
            for (int value : spec.values) {
                DeviceState state = new DeviceState();
                byte[] sent = ZirconProtocol.payload(spec.key, value);
                check(ZirconProtocol.apply(sent, state) && state.values.get(spec.key) == value,
                        spec.key + " wire round trip");
            }
        }

        // One maximum-size packet with 2046 single-byte TV blocks. Each block
        // gets its own local JNI reference and must be returned in order.
        ByteArrayOutputStream chain = new ByteArrayOutputStream();
        chain.write(0xdd);
        chain.write(0);
        for (int i = 0; i < 2046; i++) {
            chain.write(1);
            chain.write(i % 100);
        }
        int checksum = 0;
        for (byte b : chain.toByteArray()) checksum += b;
        chain.write(checksum);
        chain.write(0xaa);
        byte[] large = chain.toByteArray();
        List<byte[]> blocks = decoder.accept(large, large.length);
        check(blocks.size() == 2046, "all LTVs returned");
        for (int i = 0; i < blocks.size(); i++) {
            if (blocks.get(i).length != 1 || blocks.get(i)[0] != i % 100)
                throw new AssertionError("LTV order " + i);
        }
        byte[] pairs = new byte[255];
        pairs[0] = 1;
        for (int i = 1; i < pairs.length; i += 2) {
            pairs[i] = 1;
            pairs[i + 1] = (byte) (i % 9);
        }
        DeviceState state = new DeviceState();
        check(ZirconProtocol.apply(pairs, state) && state.values.get("left_single") == 253 % 9,
                "repeated setting callbacks in order");

        // A borrowed socket buffer can be overwritten immediately after accept.
        byte[] payload = new byte[]{12, 99, 99, 80};
        byte[] bytes = ZirconProtocol.frame(4, payload);
        byte[] rest = Arrays.copyOfRange(bytes, 5, bytes.length);
        check(decoder.accept(bytes, 5).isEmpty(), "ignore unused part of socket buffer");
        Arrays.fill(bytes, (byte) 0);
        ZirconProtocol.Decoder other = new ZirconProtocol.Decoder();
        check(other.accept(rest, rest.length).isEmpty(), "sessions never share pending data");
        check(Arrays.equals(decoder.accept(rest, rest.length).get(0), payload), "pending data owned by decoder");

        ByteArrayOutputStream sequence = new ByteArrayOutputStream();
        byte[] packet = ZirconProtocol.frame(42, new byte[]{9, 3});
        for (int i = 0; i < 2000; i++) sequence.write(packet, 0, packet.length);
        check(decoder.accept(sequence.toByteArray(), sequence.size()).size() == 2000, "large stream split across JNI calls");
        System.out.println("Zircon JNI: " + checks + " checks passed");
    }

    private static void check(boolean passed, String label) {
        if (!passed) throw new AssertionError(label);
        checks++;
    }

    private static void reject(Runnable action) {
        try { action.run(); } catch (IllegalArgumentException expected) { checks++; return; }
        throw new AssertionError("expected IllegalArgumentException");
    }
}
