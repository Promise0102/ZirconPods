package local.roselink.lite;

/** Pending requests never replace the mode actually reported by the earphones. */
final class NoiseModeSelection {
    static { RustCore.load(); }
    static final int UNKNOWN = -1;
    private int requested = UNKNOWN;
    private int confirmed = UNKNOWN;
    static native boolean valid(int mode);
    static native String label(int mode);
    private static native boolean canRequest(boolean connected, int mode);
    private static native int[] reported(boolean connected, int mode, int requested);
    boolean request(boolean connected, int mode) {
        if (!canRequest(connected, mode)) return false;
        requested = mode;
        return true;
    }
    void report(boolean connected, Integer mode) {
        int[] next = reported(connected, mode == null ? UNKNOWN : mode, requested);
        confirmed = next[0];
        requested = next[1];
    }
    int confirmed() { return confirmed; }
    int requested() { return requested; }
    void expire() { requested = UNKNOWN; }
}
