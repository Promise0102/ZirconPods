// SPDX-License-Identifier: GPL-3.0-only
package local.roselink.lite;

/** Manufacturer sections are hints, never a reason to pair or open a socket. */
final class Advertisement {
    private Advertisement() {}
    private static final String HEX = "0123456789ABCDEF";
    static byte[] section(int company, byte[] payload) {
        if (company < 0 || company > 65535 || payload == null || payload.length > 254) return new byte[0];
        byte[] result = new byte[payload.length+2];
        result[0] = (byte)company; result[1] = (byte)(company>>>8);
        System.arraycopy(payload,0,result,2,payload.length);
        return result;
    }
    static String classicAddress(byte[] raw, String model) {
        if (raw == null || raw.length < 17 || !DeviceCapabilities.canConnect(model)
                || !model.equals(ModelCatalog.identifyManufacturer(raw)) || raw[7] != 1) return "";
        StringBuilder address = new StringBuilder(17);
        for (int i=11;i<17;i++) {
            if (i>11) address.append(':');
            address.append(HEX.charAt((raw[i] & 255) >> 4)).append(HEX.charAt(raw[i] & 15));
        }
        String a = address.toString();
        return "00:00:00:00:00:00".equals(a) || "FF:FF:FF:FF:FF:FF".equals(a) ? "" : a;
    }
    static boolean agreesName(String name, String model) {
        if (name == null) return false;
        String key = name.toLowerCase(java.util.Locale.ROOT).replaceAll("[ _-]","")
                .replaceFirst("^(roseselsa|rose|弱水时砂)","");
        if (key.equals("sportfeel")) return "sportfeel_8912f".equals(model) || "sportfree".equals(model);
        if (key.equals("speakfeel")) return "speakfeel2".equals(model) || "speakfree".equals(model);
        return agrees(ModelCatalog.identify(name), model);
    }
    static boolean agrees(String first, String second) {
        if (!ModelCatalog.known(first) || !ModelCatalog.known(second)) return false;
        if (first.equals(second)) return true;
        for (String base : new String[]{"ceramics_mk2", "ceramics_u", "ceramics_x"}) {
            if ((first.equals(base) && second.startsWith(base+"_")) ||
                (second.equals(base) && first.startsWith(base+"_"))) return true;
        }
        return false;
    }
}
