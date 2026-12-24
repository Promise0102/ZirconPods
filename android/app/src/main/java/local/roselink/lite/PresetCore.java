package local.roselink.lite;

/** Typed boundary for the Rust preset library. SharedPreferences stays on Android. */
final class PresetCore {
    static { RustCore.load(); }
    private PresetCore() {}

    static final class Row {
        final String id, name;
        final int[] gains;

        Row(String id, String name, int[] gains) {
            this.id = id;
            this.name = name;
            this.gains = gains;
        }
    }

    static final class Snapshot {
        final String json;
        final String[] favorites;

        Snapshot(String json, String[] favorites) {
            this.json = json;
            this.favorites = favorites;
        }
    }

    /** Only a missing (null) value receives first-run presets. */
    static native Row[] decode(String json);
    static native Snapshot encode(Row[] rows, String[] favorites);
    static native String[] toggle(String[] favorites, String key, boolean favorite);
    static native int[] visible(String[] keys, String[] favorites, boolean onlyFavorites);
    /** Index in the filtered list. Null active gains mean the effect is disabled. */
    static native int matching(int[][] visibleGains, int[] active);
}
