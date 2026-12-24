package local.roselink.lite;

/** Exact-device filtering and a finite event cooldown; there is no polling loop. */
final class AutoConnectPolicy {
    static { RustCore.load(); }
    static final long COOLDOWN_MS = cooldownMillis();
    private static native long cooldownMillis();
    static native boolean matches(String remembered, String candidate);
    static native boolean allow(boolean enabled, boolean paused, String remembered, String candidate,
                                boolean busy, long now, long lastAttempt);
}
