package local.roselink.lite;

import java.util.Arrays;

public final class SoundProfileTest {
    private static int checked;
    private static void test(boolean value) {
        if (!value) throw new AssertionError("Sound profile check " + (checked + 1));
        checked++;
    }
    private static void rejects(int id, int[] custom) {
        try { SoundProfile.profile(id,custom); throw new AssertionError("accepted invalid profile"); }
        catch (IllegalArgumentException expected) { checked++; }
    }
    public static void main(String[] args) {
        int[] custom = {88,44,13,55,33,28,90};
        test(Arrays.equals(new int[7], SoundProfile.profile(0,custom)));
        test(Arrays.equals(custom,SoundProfile.profile(6,custom)));
        test(!SoundProfile.validSession(0,"player","self",1));
        test(!SoundProfile.validSession(4,"player","self",2));
        test(!SoundProfile.validSession(4,"self","self",1));
        test(!SoundProfile.validSession(4,null,"self",1));
        test(SoundProfile.validSession(4,"player","self",1));
        for (int i = 0; i <= 6; i++) {
            int[] levels = SoundProfile.profile(i,custom);
            test(levels.length == 7);
            test(CustomEqProtocol.valid(SoundProfile.compatible(levels)));
            test(SoundProfile.next(i) == ((i > 0 && i < 5) ? i+1 : 1));
            try (ViperDsp engine = new ViperDsp(48000)) {
                engine.configure(levels);
                short[] samples = new short[1920];
                for(int n = 0; n < samples.length; n++) samples[n] = (short)(n * 51);
                short[] dry = samples.clone();
                engine.process(samples,samples.length);
                test(Arrays.equals(samples,dry) == (i==0));
                engine.configure(new int[7]);
                engine.process(dry,dry.length);
                test(dry[101] == (short)(101 * 51));
            }
        }
        rejects(-1,null); rejects(6,null); rejects(6,new int[8]); rejects(7,custom);
        custom[6] = 110; rejects(6,custom);
        PhoneEqState state = new PhoneEqState();
        state.soundLevels = SoundProfile.profile(2,null);
        state.soundSession = 22;
        state.soundRoute = SoundProfile.CAPTURE;
        PhoneEqState snapshot = state.copy();
        snapshot.soundLevels[0] = 101;
        test(state.soundLevels[0] != 101 && snapshot.soundRoute == state.soundRoute && snapshot.soundSession == 22);
        System.out.println("Sound center: " + checked + " checks passed");
    }
}
