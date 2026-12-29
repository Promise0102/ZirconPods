// SPDX-License-Identifier: GPL-3.0-only
package local.roselink.lite;

import java.io.ByteArrayOutputStream;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Policy shared by the UI, socket, Quick Settings and notification. A common
 * SPP UUID alone cannot identify a protocol. Entries are explicit; unlisted
 * hardware is usable for local audio only. See android/设备兼容性.md.
 */
public final class DeviceCapabilities {
    private static final UUID V2 = UUID.fromString("0cf12d31-fac3-4553-bd80-d6832e7b3931");
    private static final Map<String, DeviceCapabilities> TABLE = new HashMap<>();
    private static final DeviceCapabilities NONE = new DeviceCapabilities("", 0, 0, 0, "");
    private static final String[] CODECS = {"AAC / SBC", "LDAC", "LHDC", "LC3", "aptX", "aptX HD", "aptX Adaptive"};
    private static final String[] PRESETS = {"HiFi", "流行", "摇滚", "轻音乐"};
    private static final String[] BASS = {"均衡", "低音", "低音增强"};
    // Hardware feature masks are for original configuration evidence only.
    // B = charging case, D = deep ANC, W = wear, C = ANC cycle, F = finder,
    // V = prompts, H = headband, A = bass/balance EQ labels.
    private final String flags, codecIds;
    private final int anc, presets, actions;
    private DeviceCapabilities(String features, int anc, int presets, int actions, String codecs) {
        this.flags = features; this.anc = anc; this.presets = presets; this.actions = actions; this.codecIds = codecs;
    }
    private static void add(String ids, String flags, int anc, int eqCount, int actions, String codecs) {
        for (String id : ids.split(" ")) TABLE.put(id, new DeviceCapabilities(flags,anc,eqCount,actions,codecs));
    }
    static {
        add("zircon furina", "BDWCFV",4,3,9,"0123");
        add("earfeel_i7", "BWCFV",4,4,9,"0123");
        add("ceramics_u ceramics_u_hsc_2710", "BDCFV",4,4,9,"012");
        // A plain MK2 name may also be the 5736. Don't guess its codec options.
        add("ceramics_mk2", "CFV",4,3,9,"");
        add("ceramics_mk2_5736", "CFV",4,3,9,"");
        add("ceramics_mk2_8912f", "BCFV",4,3,9,"01");
        add("astro_x", "BWFVA",0,3,8,"012");
        add("openfeel_l", "BFVA",0,2,8,"01");
        add("openfeel_mk2", "BFV",0,0,8,"0123");
        add("budsfeel_mk2", "BCFV",4,0,9,"013");
        add("sportfeel_8912f", "BFV",0,4,9,"01");
        add("coral", "BFV",0,0,9,"0123");
        add("first_angel", "HFV",0,2,8,"");
        add("hyacinth", "BFV",0,3,8,"01");
        add("jasmine luminous_agumon luminous_gabumon luminous_patamon luminous_tailmon", "FV",0,0,8,"");
        add("ky01", "BFV",0,3,9,"");
        add("mirror", "BFV",0,3,8,"");
        add("opal", "BFV",3,3,9,"");
        add("magician", "HFV",0,0,0,"0145");
        add("moka", "HV",0,3,0,"01");
        add("speakfree", "HFV",0,3,0,"01456");
        add("speakfeel2", "HFV",0,0,8,"012");
        add("swift2", "HFV",0,0,8,"");
    }
    private boolean has(char ch) { return flags.indexOf(ch) >= 0; }
    private static DeviceCapabilities of(String id) { return TABLE.getOrDefault(id,NONE); }
    public static boolean canConnect(String id) { return TABLE.containsKey(id); }
    public static boolean canWrite(String id) { return canConnect(id); }
    public static boolean experimental(String id) { return canConnect(id) && !"zircon".equals(id); }
    public static boolean hasCase(String id) { return of(id).has('B'); }
    public static boolean headset(String id) { return of(id).has('H'); }
    public static boolean hasLab(String id) {
        DeviceCapabilities c = of(id);
        return c.has('W') || c.has('C') || c.has('D') || c.has('V');
    }
    public static boolean supports(String id, String key) {
        DeviceCapabilities c = of(id);
        if (c == NONE || key == null) return false;
        switch (key) {
            case "game": case "multipoint": return true;
            case "noise": return c.anc > 0;
            case "wear": return c.has('W');
            case "deep_anc": return c.has('D');
            case "anc_cycle": return c.has('C');
            case "prompt_volume": return c.has('V');
            case "find": return c.has('F') && !c.has('H');
            case "touch": return c.actions > 0;
            case "eq": return c.presets > 0;
            case "codec": return !c.codecIds.isEmpty();
            default: return c.actions > 0 && key.matches("(left|right)_(single|double|triple|long)");
        }
    }
    static UUID uuid(String id) {
        if (!canConnect(id)) throw new IllegalArgumentException("该型号尚未接入硬件控制");
        return V2;
    }
    static boolean compatibleChoice(String name, String id) {
        String seen = ModelCatalog.identify(name);
        return !ModelCatalog.known(seen) || !ModelCatalog.known(id)
            || ModelCatalog.family(seen).equals(ModelCatalog.family(id));
    }
    static boolean validValue(String id, String key, int value) {
        if (!supports(id,key) || value < 0) return false;
        DeviceCapabilities c = of(id);
        switch (key) {
            case "noise": return value >= 1 && value <= c.anc;
            case "codec": return value <= 6 && c.codecIds.indexOf('0' + value) >= 0;
            case "eq": return value < c.presets;
            case "find": return value >= 1 && value <= 4;
            case "prompt_volume": return value <= 5;
            case "anc_cycle": return value <= 15 && Integer.bitCount(value) >= 2;
            default: return key.startsWith("left_") || key.startsWith("right_") ? value < c.actions : value <= 1;
        }
    }
    static boolean ready(DeviceState state, String key) {
        if (!state.connected || !supports(state.modelId,key)) return false;
        if ("zircon".equals(state.modelId)) return true;
        // A socket or an FE 00 ACK is never used as evidence of a feature.
        if ("find".equals(key)) return state.values.containsKey("find") || !headset(state.modelId) && !state.firmware.isEmpty()
            && (state.leftBattery >= 0 || state.rightBattery >= 0);
        return state.values.containsKey(key);
    }
    static boolean allows(DeviceState state, String key, int value) {
        return ready(state,key) && validValue(state.modelId,key,value);
    }
    static byte[] command(DeviceState state, String key, int value) {
        if (!allows(state,key,value)) throw new IllegalArgumentException("当前型号或回读状态不支持此项");
        if ("eq".equals(key) && value == 3) return new byte[]{0x2a,3};
        if ("codec".equals(key) && value >= 4) return new byte[]{0x2b,(byte)value};
        return ZirconProtocol.payload(key,value);
    }
    static List<byte[]> queries(String id) {
        if (!canConnect(id)) return Collections.emptyList();
        if ("zircon".equals(id)) return ZirconProtocol.queryPayloads();
        ByteArrayOutputStream query = new ByteArrayOutputStream();
        query.write(0xfa); query.write(0x0d); query.write(0x0c);
        if (supports(id,"noise")) { query.write(9); query.write(0x2c); query.write(0x2d); }
        if (supports(id,"eq")) query.write(0x2a);
        query.write(0x0e); query.write(0x32);
        if (supports(id,"codec")) query.write(0x2b);
        if (supports(id,"touch")) { query.write(1); query.write(7); }
        if (supports(id,"find")) query.write(0x2f);
        if (supports(id,"wear")) query.write(8);
        if (supports(id,"prompt_volume")) query.write(0x2e);
        if (supports(id,"anc_cycle")) query.write(0x36);
        return Collections.singletonList(query.toByteArray());
    }

    static ControlSpec options(String id, ControlSpec spec) {
        DeviceCapabilities c = of(id);
        if (!supports(id,spec.key)) return null;
        if ("noise".equals(spec.key))
            return new ControlSpec(spec.key,spec.title,Arrays.copyOf(spec.labels,c.anc),Arrays.copyOf(spec.values,c.anc));
        if ("codec".equals(spec.key)) {
            int[] values = new int[c.codecIds.length()];
            String[] labels = new String[values.length];
            for (int i=0;i<values.length;i++) {
                values[i] = c.codecIds.charAt(i)-'0'; labels[i] = CODECS[values[i]];
            }
            return new ControlSpec(spec.key,spec.title,labels,values);
        }
        if ("eq".equals(spec.key))
            return new ControlSpec(spec.key,spec.title,Arrays.copyOf(c.has('A') ? BASS : PRESETS,c.presets),
                Arrays.copyOf(new int[]{0,1,2,3},c.presets));
        if (spec.key.startsWith("left_") || spec.key.startsWith("right_"))
            return new ControlSpec(spec.key,spec.title,Arrays.copyOf(spec.labels,c.actions),Arrays.copyOf(spec.values,c.actions));
        return spec;
    }
    static int nextMode(DeviceState s, boolean pending) {
        if (!ready(s,"noise")) return NoiseModeSelection.UNKNOWN;
        int next = NoiseModeCycle.next(true, s.values.get("noise"), pending);
        return next == 4 && !validValue(s.modelId,"noise",4) ? 3 : next;
    }
}
