package local.roselink.lite;

/** Finite connection task, followed by ten seconds of completion information. Uses monotonic time. */
final class ConnectionPopupWindow {
    static { RustCore.load(); }
    static final long COMPLETION_MS = completionMillis();
    // ABI with policy.rs: nonnegative values are the first successful connection time.
    private static final long INACTIVE = -2, CONNECTING = -1;
    private long phase = INACTIVE;
    private static native long completionMillis();
    private static native long advance(long phase, boolean connected, boolean connecting, long now);
    private static native long timeLeft(long phase, long now);
    private static native String chipText(boolean connected, int box, int left);
    void begin() { phase = CONNECTING; }
    void cancel() { phase = INACTIVE; }
    boolean update(boolean connected, boolean connecting, long now) {
        phase = advance(phase, connected, connecting, now);
        return phase != INACTIVE;
    }
    long remaining(long now) { return timeLeft(phase, now); }
    static String battery(int value) { return EarphoneCardContent.battery(true, value); }
    static String text(DeviceState state) {
        return EarphoneCardContent.line(state.connected, state.caseBattery, state.leftBattery, state.rightBattery, true);
    }
    static String chip(DeviceState state) {
        return chipText(state.connected, state.caseBattery, state.leftBattery);
    }
}
