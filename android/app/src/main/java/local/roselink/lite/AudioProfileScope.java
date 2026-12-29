// SPDX-License-Identifier: GPL-3.0-only
package local.roselink.lite;

import java.util.Locale;
import java.util.regex.Pattern;

/** Only the first address may inherit 0.16's three unsuffixed preference files. */
final class AudioProfileScope {
    private static final Pattern ADDRESS = Pattern.compile("[0-9A-F]{2}(:[0-9A-F]{2}){5}");
    static final String PHONE = "phone_eq";
    static final String PRESETS = "custom_eq_presets";
    static final String SOUND = "sound_center";
    final String address;
    final String suffix;

    static String normalize(String address) {
        if (address == null || address.isEmpty()) return "";
        String normalized = address.toUpperCase(Locale.ROOT);
        if (!ADDRESS.matcher(normalized).matches()) throw new IllegalArgumentException("Invalid profile address");
        return normalized;
    }

    AudioProfileScope(String active, String legacy, boolean retired) {
        address = normalize(active);
        String first = normalize(legacy);
        if (!retired && address.equals(first)) suffix = "";
        else suffix = address.isEmpty() ? "_unassigned" : "_device_" + address.replace(":", "");
    }

    String file(String base) { return base + suffix; }

    boolean matches(AudioProfileScope other) {
        // A delayed editor for the pre-pairing state must not write into the first
        // device after it takes ownership, even though the file name is unchanged.
        return address.equals(other.address) && suffix.equals(other.suffix);
    }
}
