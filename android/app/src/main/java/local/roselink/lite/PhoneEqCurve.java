package local.roselink.lite;

/** Rust owns the control frequencies and the mapping to DynamicsProcessing bands. */
public final class PhoneEqCurve {
    static { RustCore.load(); }
    private PhoneEqCurve() { }

    public static final double[] FREQUENCIES = frequencies();
    private static native double[] frequencies();
    public static native float interpolate(int[] gains, double hz);
    public static native float cutoff(int band, int count);
    public static native float gain(int[] gains, int band, int count);
    public static native float headroom(int[] gains);

    /** One immutable snapshot for both channels and parameter readback. */
    static final class Plan {
        // Packed once by Rust as [headroom, cutoff0, gain0, cutoff1, gain1, ...].
        private final float[] data;
        private Plan(float[] data) { this.data = data; }
        float headroom() { return data[0]; }
        float cutoff(int band) { return data[1 + band * 2]; }
        float gain(int band) { return data[2 + band * 2]; }
    }

    private static native float[] render(int[] gains, int count);
    static Plan prepare(int[] gains, int count) { return new Plan(render(gains, count)); }
}
