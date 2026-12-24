package local.roselink.lite;

/** Java-facing window geometry. The native calculation uses window-local pixels. */
public final class AdaptiveLayoutPolicy {
    static { RustCore.load(); }
    private AdaptiveLayoutPolicy() { }
    public static final class Region {
        public final int left, top, width, height;
        Region(int left, int top, int width, int height) {
            this.left = left; this.top = top; this.width = width; this.height = height;
        }
    }
    public static Region region(int width, int height, boolean separating, boolean vertical,
                                int hingeStart, int hingeEnd, int clearance) {
        int[] bounds = pane(width, height, separating, vertical, hingeStart, hingeEnd, clearance);
        return new Region(bounds[0], bounds[1], bounds[2], bounds[3]);
    }
    private static native int[] pane(int width, int height, boolean separating, boolean vertical,
                                     int hingeStart, int hingeEnd, int clearance);
    public static native boolean twoColumns(float widthDp, float fontScale);
    public static native float eqWidth(float availableDp, float fontScale);
}
