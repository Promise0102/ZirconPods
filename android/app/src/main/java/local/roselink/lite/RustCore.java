package local.roselink.lite;

/** Class initialization serializes loading for activities, services and host JVM tests. */
final class RustCore {
    static { System.loadLibrary("zircon_core"); }
    private RustCore() {}
    static void load() {}
}
