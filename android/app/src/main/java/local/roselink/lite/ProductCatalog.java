// SPDX-License-Identifier: GPL-3.0-only
package local.roselink.lite;

import java.util.HashMap;
import java.util.Map;
import java.util.Locale;

/**
 * Offline product index. Identifiers come from ModelCatalog, never from a path
 * supplied by a device. Asset provenance is in third_party/ProductPhotos.
 * Preserve Zircon's black, silver and lilac index order across the upgrade.
 */
final class ProductCatalog {
    private ProductCatalog() {}
    private static final class Photo {
        final String shade, hero, left, right;
        Photo(String shade, String hero, String left, String right) {
            this.shade = shade;
            this.hero = "products/" + hero;
            this.left = left.isEmpty() ? "" : "products/" + left;
            this.right = right.isEmpty() ? "" : "products/" + right;
        }
    }
    private static final Map<String, Photo[]> entries = new HashMap<>();
    private static Photo photo(String shade, String main) { return new Photo(shade,main,"",""); }
    private static Photo photo(String shade, String main, String left, String right) {
        return new Photo(shade,main,left,right);
    }
    private static void put(String model, Photo... variants) {
        if (variants.length == 0 || entries.put(model,variants) != null)
            throw new IllegalArgumentException("Invalid product entry " + model);
    }
    private static void share(String model, String family) {
        Photo[] variants = entries.get(family);
        if (variants == null) throw new IllegalArgumentException("No photos for " + family);
        put(model,variants);
    }
    static {
        put("zircon",
            photo("夜黑", "zircon_0.webp", "zircon_0_left.webp", "zircon_0_right.webp"),
            photo("云灰", "zircon_1.webp", "zircon_1_left.webp", "zircon_1_right.webp"),
            photo("樱紫", "zircon_2.webp", "zircon_2_left.webp", "zircon_2_right.webp"));
        put("earfeel_i7",
            photo("耀黑", "earfeel_i7_0.webp", "earfeel_i7_0_left.webp", "earfeel_i7_0_right.webp"),
            photo("银色", "earfeel_i7_1.webp", "earfeel_i7_1_left.webp", "earfeel_i7_1_right.webp"),
            photo("凝紫", "earfeel_i7_2.webp", "earfeel_i7_2_left.webp", "earfeel_i7_2_right.webp"));
        put("earfree_i5",
            photo("武士灰", "earfree_i5_0.webp"),
            photo("香槟金", "earfree_i5_1.webp"),
            photo("远天蓝", "earfree_i5_2.webp"));
        put("earfree_i3",
            photo("黑色", "earfree_i3_0.webp"),
            photo("白色", "earfree_i3_1.webp"),
            photo("香槟色", "earfree_i3_2.webp"));
        put("ceramics_u",
            photo("墨云黑", "ceramics_u_0.webp", "ceramics_u_0_left.webp", "ceramics_u_0_right.webp"),
            photo("浅云白", "ceramics_u_1.webp", "ceramics_u_1_left.webp", "ceramics_u_1_right.webp"),
            photo("星云灰", "ceramics_u_2.webp", "ceramics_u_2_left.webp", "ceramics_u_2_right.webp"));
        share("ceramics_u_hsc_2710", "ceramics_u");
        put("ceramics_mk2",
            photo("松墨黑", "ceramics_mk2_0.webp", "ceramics_mk2_0_left.webp", "ceramics_mk2_0_right.webp"),
            photo("云峰白", "ceramics_mk2_1.webp", "ceramics_mk2_1_left.webp", "ceramics_mk2_1_right.webp"),
            photo("暮山紫", "ceramics_mk2_2.webp", "ceramics_mk2_2_left.webp", "ceramics_mk2_2_right.webp"));
        share("ceramics_mk2_5736", "ceramics_mk2");
        put("ceramics_mk2_8912f",
            photo("松墨黑", "ceramics_mk2_0.webp", "ceramics_mk2_0_left.webp", "ceramics_mk2_0_right.webp"),
            photo("云峰白", "ceramics_mk2_8912f_1.webp", "ceramics_mk2_8912f_1_left.webp", "ceramics_mk2_8912f_1_right.webp"),
            photo("暮山紫", "ceramics_mk2_8912f_2.webp", "ceramics_mk2_8912f_2_left.webp", "ceramics_mk2_8912f_2_right.webp"));
        put("ceramics_x",
            photo("暗夜黑", "ceramics_x_0.webp"),
            photo("星空灰", "ceramics_x_1.webp"),
            photo("珍珠白", "ceramics_x_2.webp"),
            photo("薄荷绿", "ceramics_x_3.webp"));
        share("ceramics_x_7034", "ceramics_x");
        put("ceramics",
            photo("武士灰", "ceramics_0.webp"),
            photo("恺士白", "ceramics_1.webp"),
            photo("象牙白", "ceramics_2.webp"));
        put("astro_x",
            photo("墨黑", "astro_x_0.webp", "astro_x_0_left.webp", "astro_x_0_right.webp"),
            photo("银灰", "astro_x_1.webp", "astro_x_1_left.webp", "astro_x_1_right.webp"),
            photo("水蓝", "astro_x_2.webp", "astro_x_2_left.webp", "astro_x_2_right.webp"));
        put("openfree",
            photo("夜幕黑", "openfree_0.webp"),
            photo("月影白", "openfree_1.webp"),
            photo("春芽绿", "openfree_2.webp"));
        put("openfeel_mk2",
            photo("檀黑", "openfeel_mk2_0.webp", "openfeel_mk2_0_left.webp", "openfeel_mk2_0_right.webp"),
            photo("缎银", "openfeel_mk2_1.webp", "openfeel_mk2_1_left.webp", "openfeel_mk2_1_right.webp"),
            photo("琉蓝", "openfeel_mk2_2.webp", "openfeel_mk2_2_left.webp", "openfeel_mk2_2_right.webp"));
        put("sportfree",
            photo("雾灰", "sportfree_0.webp", "sportfree_0_left.webp", "sportfree_0_right.webp"),
            photo("藏蓝", "sportfree_1.webp"),
            photo("兰紫", "sportfree_2.webp"));
        share("sportfeel_8912f", "sportfree");
        put("budsfree",
            photo("武士灰", "budsfree_0.webp"),
            photo("香槟色", "budsfree_1.webp"),
            photo("粉色", "budsfree_2.webp"),
            photo("象牙白", "budsfree_3.webp"));
        put("budsfeel_mk2",
            photo("雾夜黑", "budsfeel_mk2_0.webp", "budsfeel_mk2_0_left.webp", "budsfeel_mk2_0_right.webp"),
            photo("流雪银", "budsfeel_mk2_1.webp", "budsfeel_mk2_1_left.webp", "budsfeel_mk2_1_right.webp"),
            photo("冰川蓝", "budsfeel_mk2_2.webp", "budsfeel_mk2_2_left.webp", "budsfeel_mk2_2_right.webp"));
        put("headfree",
            photo("曜黑", "headfree_0.webp"),
            photo("流银", "headfree_1.webp"));
        put("speakfree",
            photo("耀石灰", "speakfree_0.webp"),
            photo("霜月白", "speakfree_1.webp"),
            photo("静谧紫", "speakfree_2.webp"));
        put("speakfeel2",
            photo("霜月白", "speakfree_1.webp"));
        put("openfun",
            photo("黑巫师", "openfun_0.webp"),
            photo("百灵兽", "openfun_1.webp"),
            photo("蓝皮仔", "openfun_2.webp"));
        put("openlink",
            photo("香槟色", "openlink_0.webp"));
        put("swift",
            photo("黑色", "swift_0.webp"),
            photo("儿童款活力橙", "swift_1.webp"),
            photo("儿童款糖果紫", "swift_2.webp"));
        put("swift2",
            photo("沙砾灰", "swift2_0.webp"),
            photo("柔兰紫", "swift2_1.webp"));
        put("cambrian",
            photo("砂石黑", "cambrian_0.jpg"),
            photo("轻纱灰", "cambrian_1.webp"),
            photo("晴山蓝", "cambrian_2.jpg"));
        put("agate",
            photo("玛瑙黑", "agate_0.webp"),
            photo("玛瑙白", "agate_1.webp"),
            photo("玛瑙金", "agate_2.webp"));
        put("agate_x",
            photo("黑色", "agate_x_0.webp"),
            photo("白色", "agate_x_1.webp"),
            photo("金色", "agate_x_2.webp"));
        put("explorer",
            photo("黑色", "explorer_0.webp"),
            photo("粉色", "explorer_1.webp"));
        put("moka",
            photo("黑色", "moka_0.webp"),
            photo("银色", "moka_1.webp"));
        put("auramic",
            photo("黑色", "auramic_0.webp"));
        put("first_angel",
            photo("黑红", "first_angel_0.webp"),
            photo("银白", "first_angel_1.webp"),
            photo("黑金", "first_angel_2.webp"));
        put("coral",
            photo("黑色", "coral_0.webp", "coral_0_left.webp", "coral_0_right.webp"),
            photo("米色", "coral_1.webp", "coral_1_left.webp", "coral_1_right.webp"),
            photo("蓝色", "coral_2.webp", "coral_2_left.webp", "coral_2_right.webp"),
            photo("绿色", "coral_3.webp", "coral_3_left.webp", "coral_3_right.webp"));
        put("mirror",
            photo("深岩黑", "mirror_0.webp", "mirror_0_left.webp", "mirror_0_right.webp"),
            photo("薄暮白", "mirror_1.webp", "mirror_1_left.webp", "mirror_1_right.webp"),
            photo("海沫蓝", "mirror_2.webp", "mirror_2_left.webp", "mirror_2_right.webp"));
        put("opal",
            photo("云烟灰", "opal_0.webp", "opal_0_left.webp", "opal_0_right.webp"),
            photo("梦幻蓝", "opal_1.webp", "opal_1_left.webp", "opal_1_right.webp"));
        put("jasmine",
            photo("霁灰", "jasmine_0.webp", "jasmine_0_left.webp", "jasmine_0_right.webp"),
            photo("雾蓝", "jasmine_1.webp", "jasmine_1_left.webp", "jasmine_1_right.webp"),
            photo("暮紫", "jasmine_2.webp", "jasmine_2_left.webp", "jasmine_2_right.webp"));
        put("hyacinth",
            photo("曜黑", "hyacinth_0.webp", "hyacinth_0_left.webp", "hyacinth_0_right.webp"),
            photo("米白", "hyacinth_1.webp"),
            photo("兰紫", "hyacinth_2.webp"));
        put("furina",
            photo("蓝色", "furina_0.webp", "furina_0_left.webp", "furina_0_right.webp"));
        put("luminous_agumon",
            photo("橙色", "luminous_agumon_0.webp", "luminous_agumon_0_left.webp", "luminous_agumon_0_right.webp"));
        put("luminous_gabumon",
            photo("蓝色", "luminous_gabumon_0.webp", "luminous_gabumon_0_left.webp", "luminous_gabumon_0_right.webp"));
        put("luminous_tailmon",
            photo("粉色", "luminous_tailmon_0.webp", "luminous_tailmon_0_left.webp", "luminous_tailmon_0_right.webp"));
        put("luminous_patamon",
            photo("黄色", "luminous_patamon_0.webp", "luminous_patamon_0_left.webp", "luminous_patamon_0_right.webp"));
    }

    static String[] colors(String model) {
        Photo[] variants = entries.get(model);
        if (variants == null) return new String[0];
        String[] result = new String[variants.length];
        for (int i=0; i<variants.length; i++) result[i] = variants[i].shade;
        return result;
    }
    static int normalize(String model, int color) {
        Photo[] variants = entries.get(model);
        if (variants == null) return 0;
        return Math.max(0,Math.min(color,variants.length-1));
    }
    private static Photo lookup(String model, int color) {
        Photo[] variants = entries.get(model);
        return variants == null ? null : variants[normalize(model,color)];
    }
    static String asset(String model, int color) {
        Photo p = lookup(model,color);
        return p == null ? "" : p.hero;
    }
    static String colorName(String model, int color) {
        Photo p = lookup(model,color);
        return p == null ? "" : p.shade;
    }
    static String ear(String model, int color, boolean left) {
        Photo p = lookup(model,color);
        return p == null ? "" : left ? p.left : p.right;
    }
    static boolean sameSeries(String a, String b) {
        return a != null && (a.equals(b) || entries.containsKey(a) && entries.get(a) == entries.get(b)
                || mk2(a) && mk2(b));
    }
    // When correcting the same physical device, preserve an explicitly chosen
    // color only if both palettes have the same shade. Never copy a bitmap.
    static int correctedColor(String from, String to, int previous, String name) {
        if (sameSeries(from,to)) return normalize(to,previous);
        String shade = colorName(from,previous);
        String[] palette = colors(to);
        for (int i=0; i<palette.length; i++)
            if (palette[i].equals(shade)) return i;
        // v0.17.0's selected dark / silver / lilac positions match both models.
        if (("zircon".equals(from) && "earfeel_i7".equals(to))
                || ("earfeel_i7".equals(from) && "zircon".equals(to))) return normalize(to,previous);
        return initialColor(to,name);
    }
    static boolean canFollow(String model, String address, String current) {
        return ModelCatalog.known(model) && AutoConnectPolicy.matches(address,address)
                && !AutoConnectPolicy.matches(current,address);
    }
    private static boolean mk2(String id) {
        return "ceramics_mk2".equals(id) || "ceramics_mk2_5736".equals(id) || "ceramics_mk2_8912f".equals(id);
    }

    /** Respect only explicit color suffixes used by RoseLink, not a user's alias. */
    static int initialColor(String model, String bluetoothName) {
        String key = bluetoothName == null ? "" : bluetoothName.toLowerCase(Locale.ROOT)
                .replaceAll("[ _-]","").replaceFirst("(ble|leaudio|le)$","");
        if ("ceramics_x".equals(model) || "ceramics_x_7034".equals(model)) {
            if (key.endsWith("gray")) return 1;
            if (key.endsWith("white")) return 2;
            if (key.endsWith("green")) return 3;
        }
        if ("explorer".equals(model) && key.endsWith("pink")) return 1;
        return 0;
    }
}
