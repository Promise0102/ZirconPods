// SPDX-License-Identifier: GPL-3.0-only
package local.roselink.lite;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

/** Pure policy and the same JNI framing/decoding calls as the Android app. */
public final class MultiDeviceTest {
    private static int count;
    private static void check(boolean condition) {
        count++;
        if (!condition) throw new AssertionError("Multi-device assertion " + count);
    }
    private static void reject(DeviceState state,String key,int value) {
        try { DeviceCapabilities.command(state,key,value); throw new AssertionError("unexpected write " + key); }
        catch (IllegalArgumentException ok) { count++; }
    }
    private static DeviceState connected(String id) {
        DeviceState state = new DeviceState();
        state.modelId = id;
        state.connected = true;
        return state;
    }
    private static void reply(DeviceState state, int... tv) {
        byte[] data = new byte[tv.length + 5];
        data[0] = (byte)0xdd; data[1] = 8; data[2] = (byte)tv.length;
        for(int i = 0;i < tv.length;i++) data[3+i] = (byte)tv[i];
        for(int i = 0;i < data.length-2;i++) data[data.length-2] += data[i];
        data[data.length-1] = (byte)0xaa;
        ZirconProtocol.Decoder decoder = new ZirconProtocol.Decoder();
        check(decoder.accept(data, 3).isEmpty());
        byte[] rest = Arrays.copyOfRange(data,3,data.length);
        for(byte[] payload:decoder.accept(rest,rest.length)) ZirconProtocol.apply(payload,state);
    }
    public static void main(String[] args) {
        int enabled = 0;
        for (String id : ModelCatalog.ids()) {
            boolean control = "rs_common_v2".equals(ModelCatalog.family(id)) && !"auramic".equals(id);
            check(DeviceCapabilities.canConnect(id) == control);
            DeviceState s = connected(id);
            if (!control) {
                check(DeviceCapabilities.queries(id).isEmpty());
                reject(s,"game",1);
                continue;
            }
            enabled++;
            byte[] q=DeviceCapabilities.queries(id).get(0);
            check(q[0] == (byte)0xfa);
            Set<Integer> types=new HashSet<>();
            for (byte item:q) check(types.add(item&255));
            check(types.contains(12) && types.contains(13));
            if (!id.equals("zircon")) {
                check(types.contains(9) == DeviceCapabilities.supports(id,"noise"));
                check(types.contains(0x2b) == DeviceCapabilities.supports(id,"codec"));
                check(types.contains(8) == DeviceCapabilities.supports(id,"wear"));
                check(types.contains(1) == DeviceCapabilities.supports(id,"touch"));
                check(!types.contains(0x3e));
                reply(s,0xfe,0);
                reject(s,"game",0);
                reply(s,0x0c,100,74,33);
                reject(s,"game",1);
                check(!DeviceCapabilities.ready(s,"find"));
                reply(s,0x0d,0,3,1);
                check(DeviceCapabilities.ready(s,"find") == (DeviceCapabilities.supports(id,"find")
                    && !DeviceCapabilities.headset(id)));
            } else check(Arrays.equals(q,ZirconProtocol.queryPayloads().get(0)));
            reply(s,0x0e,0);
            check(Arrays.equals(DeviceCapabilities.command(s,"game",1),new byte[]{14,1}));
            for (ControlSpec base:ZirconProtocol.controls()) {
                ControlSpec opts=DeviceCapabilities.options(id,base);
                check((opts != null)==DeviceCapabilities.supports(id,base.key));
                if (opts != null) for(int val:opts.values) check(DeviceCapabilities.validValue(id,base.key,val));
            }
            s.clearReadings(); s.connected = false;
            reject(s,"game",1);
        }
        check(enabled == 29);
        DeviceState i7=connected("earfeel_i7");
        reply(i7,9,1);
        check(DeviceCapabilities.nextMode(i7,false)==4);
        reject(i7,"deep_anc",1);
        reject(i7,"codec",3);
        reply(i7,0x2b,0);
        check(DeviceCapabilities.allows(i7,"codec",3));
        reply(i7,0x2a,1);
        check(Arrays.equals(DeviceCapabilities.command(i7,"eq",3),new byte[]{42,3}));
        reject(i7,"eq",6);
        check(!EarphoneCardContent.canSetAncLevel(i7));
        DeviceState mk=connected("ceramics_mk2_5736");
        reply(mk,0x2b,0);
        reject(mk,"codec",1);
        reply(mk,12,95,87,48);
        check(!EarphoneCardContent.batteryLine(mk).contains("48%"));
        DeviceState h=connected("magician");
        reply(h,12,11,22,76);
        check(EarphoneCardContent.batteryLine(h).equals("耳机电量：76%"));
        reply(h,0x2b,4);
        reject(h,"codec",2);
        check(Arrays.equals(DeviceCapabilities.command(h,"codec",5),new byte[]{43,5}));
        DeviceState opal=connected("opal");
        reply(opal,9,1);
        check(DeviceCapabilities.nextMode(opal,false)==3);
        reject(opal,"noise",4);
        DeviceState astro=connected("astro_x");
        reply(astro,1,1,3);
        reject(astro,"left_single",8);
        reject(astro,"right_single",3);
        check(DeviceCapabilities.allows(astro,"left_single",6));
        reject(astro,"noise",1);
        check(!DeviceCapabilities.canConnect("unknown"));
        check(!DeviceCapabilities.compatibleChoice("ROSE EarFeel i5","earfeel_i7"));
        check(Advertisement.agrees("ceramics_mk2","ceramics_mk2_8912f"));
        check(!Advertisement.agrees("ceramics_mk2_5736","ceramics_mk2_8912f"));
        check(!Advertisement.agrees("unknown","zircon"));
        check(Advertisement.agreesName("ROSE SportFeel","sportfeel_8912f"));
        check(!Advertisement.agreesName("ROSE SportFeel","earfeel_i7"));
        check(Advertisement.agreesName("SpeakFeel","speakfeel2"));
        check(!Advertisement.agreesName("ROSE Zircon","earfeel_i7"));
        byte[] payload={0x29,0x0f,0,0,1,1,0,0,0,2,0x23,0x45,0x67,(byte)0x89,(byte)0xab};
        byte[] raw=Advertisement.section(0xe5b8,payload);
        check("earfeel_i7".equals(ModelCatalog.identifyManufacturer(raw)));
        check("02:23:45:67:89:AB".equals(Advertisement.classicAddress(raw,"earfeel_i7")));
        check(Advertisement.classicAddress(raw,"zircon").isEmpty());
        check(Advertisement.classicAddress(Arrays.copyOf(raw,16),"earfeel_i7").isEmpty());
        raw[7]=0;
        check(Advertisement.classicAddress(raw,"earfeel_i7").isEmpty());
        check(Advertisement.section(65536,payload).length==0);
        System.out.println("Multiple devices: "+count+" checks passed");
    }
}
