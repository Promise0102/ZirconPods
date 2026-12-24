package local.roselink.lite;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * Clean implementation recovered from the supplied RoseLink APK, libapp.so.
 * This is static evidence, not a claim of testing against a physical Zircon.
 * Addresses below refer to ARM64 virtual addresses in that original library.
 * A Dart Smi immediate is twice its integer value; constants were checked against
 * raw instructions, not just the experimental decompiler's reconstructed code.
 */
public final class ZirconProtocol {
    static { RustCore.load(); }
    private ZirconProtocol() { }

    private static final String[] GESTURE_KEYS = {"left_single", "left_double", "left_triple", "left_long",
            "right_single", "right_double", "right_triple", "right_long"};
    private static final String[] GESTURE_NAMES = {"左耳单击", "左耳双击", "左耳三击", "左耳长按",
            "右耳单击", "右耳双击", "右耳三击", "右耳长按"};
    private static final String[] ACTIONS = {"无操作", "播放 / 暂停", "上一曲", "下一曲", "音量 +", "音量 −",
            "游戏模式", "语音助手", "切换降噪"};

    /** Options are limited to ZirconDeviceConfig's own arrays, not every shared sender method. */
    public static ControlSpec[] controls() {
        List<ControlSpec> all = new ArrayList<>();
        // Zircon ctor 0x6d27f0, pp+0x88c0: anc, normal, trans, wind.
        all.add(new ControlSpec("noise", "降噪模式", new String[]{"降噪", "普通", "通透", "抗风噪"}, new int[]{1, 2, 3, 4}));
        // pp+0x8108: POP/HIFI/ROCK; their UI ordinal 0/1 differs from wire HIFI=0/POP=1.
        all.add(new ControlSpec("eq", "声音预设", new String[]{"HiFi", "流行", "摇滚"}, new int[]{0, 1, 2}));
        // Zircon ctor 0x6d2a48, pp+0x86e0: AAC/SBC, LDAC, LHDC, LC3.
        all.add(new ControlSpec("codec", "音频编码", new String[]{"AAC / SBC", "LDAC", "LHDC", "LC3"}, new int[]{0, 1, 2, 3}));
        all.add(toggle("game", "游戏低延迟"));
        all.add(toggle("wear", "入耳检测"));
        all.add(toggle("touch", "触控开关"));
        all.add(toggle("multipoint", "双设备连接"));
        all.add(toggle("deep_anc", "极限降噪"));
        // Zircon ctor 0x6d2ee0: pp+0x8628 = one/two/three/long, both ears.
        // pp+0x8708 = IntValueModels action 0..8; raw array recovery cross-checks DAE.
        for (int i = 0; i < GESTURE_KEYS.length; i++) {
            all.add(new ControlSpec(GESTURE_KEYS[i], GESTURE_NAMES[i], ACTIONS, new int[]{0,1,2,3,4,5,6,7,8}));
        }
        return all.toArray(new ControlSpec[0]);
    }

    private static ControlSpec toggle(String key, String title) {
        return new ControlSpec(key, title, new String[]{"关闭", "开启"}, new int[]{0, 1});
    }

    // The public API is shared with the host regression tests. Only the labels
    // above and storage of already-validated device readings live on the JVM.
    public static native byte[] frame(int sequence, byte[] payload);
    public static native byte[] payload(String key, int value);
    private static native byte[] query();
    public static List<byte[]> queryPayloads() { return Collections.singletonList(query()); }
    public static native boolean apply(byte[] payload, DeviceState state);

    // Called from protocol.rs. Report changes only when a reading has changed.
    private static boolean put(DeviceState state, String key, int value) {
        Integer previous = state.values.put(key, value);
        return previous == null || previous != value;
    }

    private static boolean batteries(DeviceState state, int left, int right, int box) {
        boolean changed = left != state.leftBattery || right != state.rightBattery || box != state.caseBattery;
        state.leftBattery = left; state.rightBattery = right; state.caseBattery = box;
        return changed;
    }

    private static boolean firmware(DeviceState state, String version) {
        boolean changed = !version.equals(state.firmware);
        state.firmware = version;
        return changed;
    }

    private static boolean curve(DeviceState state, int[] gains) {
        // A duplicate readback can still confirm a pending operation.
        state.customEq = gains;
        state.customEqRevision++;
        return true;
    }

    // Element 0 is the new stream tail. Remaining elements are complete TV blocks.
    private static native byte[][] decode(byte[] pending, byte[] chunk);

    /** One instance per RFCOMM session. No native handles or cross-session state. */
    public static final class Decoder {
        private static final int CHUNK = 4096;
        private byte[] pending = new byte[0];
        public void reset() { pending = new byte[0]; }

        public List<byte[]> accept(byte[] input, int length) {
            if (input == null || length < 0 || length > input.length) throw new IllegalArgumentException("input length");
            List<byte[]> out = new ArrayList<>();
            for (int start = 0; start < length;) {
                int end = start + Math.min(CHUNK, length - start);
                byte[] chunk = start == 0 && end == input.length ? input : Arrays.copyOfRange(input, start, end);
                byte[][] result = decode(pending, chunk);
                pending = result[0];
                for (int i = 1; i < result.length; i++) out.add(result[i]);
                start = end;
            }
            return out;
        }
    }
}
