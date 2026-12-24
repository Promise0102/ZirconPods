package local.roselink.lite;

import java.util.Locale;

/** Android presentation of a GraphicEQ curve validated and sampled in Rust. */
public final class GraphicEqFile {
    static { RustCore.load(); }
    private GraphicEqFile() { }
    public static final int MAX_BYTES = 131072;
    public static final class Curve {
        public final String name, source, license, note;
        public final int[] gains;
        public final int points;
        public final double scale;
        private Curve(String[] metadata, int[] gains, double[] details) {
            name = metadata[0]; source = metadata[1]; license = metadata[2];
            this.gains = gains;
            points = (int) details[0]; scale = details[1];
            String message = "将" + points + "个原始点按对数频率映射到十段，并取整到1dB；不是原滤波器的精确复刻。";
            if (scale < 1) message += String.format(Locale.ROOT, "\n超出±6dB，整条十段曲线按%.3f倍缩放。", scale);
            if (!Double.isNaN(details[2])) message += String.format(Locale.ROOT,
                    "\n文件Preamp %.2fdB不直接采用，手机EQ使用自动输入余量。", details[2]);
            note = message;
        }
    }

    // metadata = name/source/license; details = point count/scale/optional preamp.
    private static native void read(String text, String fallbackName, String[] metadata, int[] gains, double[] details);
    public static Curve parse(String text, String fallbackName) {
        // Bound the JNI conversion too. The file picker checks the byte limit before UTF-8 decoding.
        if (text == null || text.length() > MAX_BYTES) throw new IllegalArgumentException("文件为空或超过128KiB");
        String[] metadata = new String[3];
        int[] gains = new int[CustomEqProtocol.BAND_COUNT];
        double[] details = new double[3];
        read(text, fallbackName == null ? "" : fallbackName, metadata, gains, details);
        return new Curve(metadata, gains, details);
    }
}
