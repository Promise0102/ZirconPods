package local.roselink.lite;

/** Framework-independent decisions. Android owns sockets, effects and their lifetimes. */
final class SessionCore {
    static { RustCore.load(); }
    private SessionCore() {}

    // One link per controller. Call transition on the main thread only.
    static final int IDLE = 0, CONNECTING = 1, CONNECTED = 2, RESPONDING = 3;
    static final int OPEN = 1, ESTABLISHED = 2, RECEIVED = 3, TIMEOUT = 4, DISCONNECT = 5;
    static native int link(int phase, int event, boolean sameSession);
    static native int timeoutMillis(boolean paired);
    static native boolean isZircon(String name);
    static native String hex(byte[] data);
    static native boolean acceptConnection(boolean automatic, boolean busy, boolean sameDevice);
    static native boolean keepService(boolean launching, boolean connecting, boolean connected, boolean eq);

    // A broadcast can only announce positive session IDs. Output mix 0 is
    // reserved for explicit global mode and never coexists with other effects.
    static native boolean acceptPlayer(int id, int count, String known, String owner, boolean opening, int contentType);
    static native int[] routes(boolean enabled, boolean global, boolean external, int[] announced);
    static native String status(boolean global, boolean external, int players, int attached, int controlled);
    static native int[] restoreGains(String json);
}
