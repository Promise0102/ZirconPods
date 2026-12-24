package local.roselink.lite;

/** A tile advances only from a mode confirmed in this live connection. */
final class NoiseModeCycle {
    static { RustCore.load(); }
    static int next(boolean connected, Integer confirmed, boolean pending) {
        return nextMode(connected, confirmed == null ? NoiseModeSelection.UNKNOWN : confirmed, pending);
    }
    private static native int nextMode(boolean connected, int confirmed, boolean pending);
}
