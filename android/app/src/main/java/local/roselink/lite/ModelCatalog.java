// SPDX-License-Identifier: GPL-3.0-only
package local.roselink.lite;

import java.util.LinkedHashMap;
import java.util.Map;

/** Device identity hints only. Protocol support must be checked separately. */
public final class ModelCatalog {
    public static final String UNKNOWN = "unknown";
    public static final String ZIRCON = "zircon";
    private static final Map<String, Entry> MODELS = new LinkedHashMap<>();
    static {
        RustCore.load();
        // A single JNI round trip supplies the metadata for every card and picker.
        String[] rows = catalog();
        for (int i = 0; i < rows.length; i += 3) {
            if (MODELS.put(rows[i], new Entry(rows[i + 1], rows[i + 2])) != null)
                throw new IllegalStateException("Duplicate model ID: " + rows[i]);
        }
    }
    private ModelCatalog() {}
    private static final class Entry {
        final String name;
        final String family;
        Entry(String name, String family) { this.name = name; this.family = family; }
    }
    private static native String[] catalog();
    public static native String identify(String name);
    /**
     * One BLE manufacturer-specific section, including its two-byte little-endian
     * company identifier. Do not include the AD length or type. No address data
     * is inspected or retained. Missing, truncated or ambiguous prefixes are unknown.
     */
    public static native String identifyManufacturer(byte[] raw);

    public static boolean known(String id) { return MODELS.containsKey(id); }
    public static String label(String id) {
        Entry model = MODELS.get(id);
        return model == null ? "未知型号" : model.name;
    }
    public static String family(String id) {
        Entry model = MODELS.get(id);
        return model == null ? UNKNOWN : model.family;
    }
    /** A fresh copy in picker order. The unknown sentinel isn't a selectable hardware model. */
    public static String[] ids() { return MODELS.keySet().toArray(new String[0]); }
}
