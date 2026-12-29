// SPDX-License-Identifier: GPL-3.0-only
package local.roselink.lite;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

public final class ModelCatalogTest {
    private static int count;
    private static void expect(String expected, String actual) {
        count++;
        if (!expected.equals(actual))
            throw new AssertionError("Model check " + count + ": expected " + expected + " but got " + actual);
    }
    private static void check(boolean ok) {
        count++;
        if (!ok) throw new AssertionError("Model check " + count + " failed");
    }
    private static void beacon(String expected, int... data) {
        byte[] raw = new byte[data.length];
        for (int i = 0; i < data.length; ++i) raw[i] = (byte)data[i];
        byte[] snapshot = raw.clone();
        expect(expected, ModelCatalog.identifyManufacturer(raw));
        check(Arrays.equals(raw, snapshot));
    }

    public static void main(String[] args) {
        String[] ids = ModelCatalog.ids();
        check(ids.length == 46);
        Set<String> families = new HashSet<>(Arrays.asList("rs_common_v2", "rs_common", "zt", "f8"));
        Set<String> labels = new HashSet<>();
        for (String id : ids) {
            check(ModelCatalog.known(id));
            check(families.contains(ModelCatalog.family(id)));
            String label = ModelCatalog.label(id);
            check(label != null && !label.trim().isEmpty() && labels.add(label));
            expect(id, ModelCatalog.identify("ROSE " + id));
            expect(id, ModelCatalog.identify((id.equals("zircon") ? "" : "ROSE ") + label + "-LE"));
        }
        ids[0] = "tamper";
        check(!"tamper".equals(ModelCatalog.ids()[0]));
        check(!ModelCatalog.known(ModelCatalog.UNKNOWN) && !ModelCatalog.known(null));
        expect("未知型号", ModelCatalog.label(null));
        expect("unknown", ModelCatalog.family("new-version-id"));
        expect("ROSE Zircon", ModelCatalog.label(ModelCatalog.ZIRCON));
        expect("rs_common_v2", ModelCatalog.family("earfeel_i7"));
        expect("rs_common", ModelCatalog.family("sportfree"));
        expect("zt", ModelCatalog.family("earfree_i5"));
        expect("f8", ModelCatalog.family("ceramics_x"));
        expect("zircon", ModelCatalog.identify("ROSE Zircon"));
        expect("zircon", ModelCatalog.identify(" LE-若水时砂 锆势 "));
        expect("zircon", ModelCatalog.identify("ROSESELSA_ZIRCON（LE Audio）"));
        expect("earfeel_i7", ModelCatalog.identify("ＲＯＳＥ ＥａｒＦｅｅｌ－ｉ７"));
        expect("earfeel_i7", ModelCatalog.identify("EarFree i7"));
        expect("earfree_i5", ModelCatalog.identify("EARFEEL i5"));
        expect("openfree", ModelCatalog.identify("OpenFeel"));
        expect("headfree", ModelCatalog.identify("ROSE HeadFeel"));
        expect("ceramics_u", ModelCatalog.identify("琉璃 Ultra"));
        expect("ceramics_mk2", ModelCatalog.identify("Ceramics MKII"));
        expect("ceramics_x", ModelCatalog.identify("ceramics-x-black"));
        expect("ceramics_x_7034", ModelCatalog.identify("ROSE-琉璃 X 7034"));
        expect("earfeel_i7", ModelCatalog.identify("弱水时砂 i7"));
        for (String bad : new String[] {null, "", " ", "unknown", "ROSE", "i7", "i5", "ROSE 4i",
                "ROSE Zircon Pro", "LE ROSE Zircon X", "EarFeel i73", "EarFeel i7 (2)",
                "OtherBrand i7", "My Ceramics X", "SportFeel", "ROSE SpeakFeel", "rosebuds",
                "电脑-Zircon", "ROSE\u0000 Zircon", "耳机🎧", "ROSE MirrorX", "Zircon/EarFeel i7",
                "CERAMICS-X-9999", "Ceramics-MK2-8912", "ROSESELSA EarFree i5 ANC", "BHE-0002"}) {
            expect(ModelCatalog.UNKNOWN, ModelCatalog.identify(bad));
        }
        expect("unknown", ModelCatalog.identifyManufacturer(null));
        beacon("unknown");
        beacon("unknown", 0x0b, 0x11, 0x0a);
        beacon("unknown", 0x11, 0x0b, 0x0a, 0x0b);
        beacon("unknown", 0xff, 0x0b, 0x11, 0x0a, 0x0b);
        beacon("unknown", 0x0a, 0x0b, 0x0a, 0x0b);
        beacon("unknown", 0x0a, 0x0b, 0x0a, 0x0c);
        beacon("unknown", 0x52, 0x53, 0x00, 0x01, 0x00);
        beacon("zircon", 0x0b, 0x11, 0x0a, 0x0b);
        beacon("furina", 0x0b, 0x11, 0x0a, 0x0c);
        beacon("earfeel_i7", 0xb8, 0xe5, 0x29, 0x0f, 0xaa, 0x77, 0xdd);
        beacon("earfree_i3", 0x01, 0x02, 0x03);
        beacon("earfree_i3", 0xf1, 0x02, 0x03, 0x00);
        beacon("earfree_i5", 0x52, 0x53, 0x00, 0x01, 0x00, 0x01);
        beacon("headfree", 0x52, 0x53, 0x00, 0x02, 0x00, 0x02);
        beacon("ceramics_mk2", 0x0b, 0x0e, 0x0a, 0x0c);
        beacon("ceramics_mk2_8912f", 0x0b, 0x0e, 0x20, 0x8b);
        beacon("ceramics_mk2_5736", 0x45, 0xd7, 0xb2, 0x86);
        beacon("ceramics_x", 0x18, 0x84, 0x01, 0x09);
        beacon("ceramics_x_7034", 0x18, 0x84, 0x01, 0x12);
        beacon("ceramics_u", 0x0b, 0x0d, 0x0a, 0x0b);
        beacon("ceramics_u_hsc_2710", 0x0b, 0x13, 0x79, 0x57);
        beacon("sportfree", 0x0b, 0x0a, 0x0a, 0x0f);
        beacon("sportfeel_8912f", 0x5d, 0x2f, 0x61, 0xf0);
        beacon("speakfree", 0x0b, 0x0f, 0x0a, 0x0b);
        beacon("speakfeel2", 0x0b, 0x0e, 0x3c, 0xe6);
        System.out.println("Model catalog: " + count + " checks passed");
    }
}
