package local.roselink.lite;

/** Shared V2 EQ commands recovered from the original APK; Zircon support needs a real reply. */
public final class CustomEqProtocol {
    private CustomEqProtocol() { }
    public static final int BAND_COUNT = 10;
    public static final int MIN_GAIN = -6, MAX_GAIN = 6;
    public static final String[] FREQUENCIES = {"20", "100", "300", "500", "1k", "2k", "3k", "5k", "8k", "15k"};

    static { RustCore.load(); }
    public static native byte[] query();
    public static native byte[] queryMode();
    public static native byte[] select();
    public static native boolean valid(int[] gains);
    public static native byte[] write(int[] gains);
    public static native int[] parse(byte[] payload);
}
