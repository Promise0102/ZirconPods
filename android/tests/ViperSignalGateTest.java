package local.roselink.lite;

import static local.roselink.lite.ViperSignalGate.Action.*;
import java.util.Arrays;

public final class ViperSignalGateTest {
    private static int checks;
    private static void check(boolean result) {
        if (!result) throw new AssertionError("Gate check " + (checks + 1));
        checks++;
    }

    public static void main(String[] args) {
        short[] quiet = new short[960], music = new short[960];
        Arrays.fill(quiet, (short)2);
        Arrays.fill(music, Short.MIN_VALUE);
        ViperSignalGate gate = new ViperSignalGate(125);
        check(gate.observe(quiet, 960, 150) == WAIT);
        check(gate.observe(quiet, 960, 12125) == BLOCKED);
        gate = new ViperSignalGate(0);
        check(gate.observe(music, 960, 10) == WAIT);
        check(gate.observe(quiet, 960, 20) == WAIT);
        check(gate.observe(music, 960, 30) == WAIT);
        check(gate.observe(music, 960, 40) == ENGAGE);
        for (int i = 0; i < 4; ++i) check(gate.observe(music, 960, 50 + i*10) == WAIT);
        check(gate.observe(music, 960, 90) == PLAY);
        for (int i = 0; i < 23; ++i) check(gate.observe(quiet, 960, 100 + i*10) == PLAY);
        check(gate.observe(quiet, 960, 330) == RESTORE);
        check(gate.observe(quiet, 960, 440) == WAIT);
        check(gate.observe(quiet, 960, 90090) == IDLE);
        gate = new ViperSignalGate(0);
        check(gate.observe(music, 960, 10) == WAIT);
        check(gate.observe(music, 960, 20) == ENGAGE);
        for (int i = 0; i < 27; ++i) check(gate.observe(quiet, 960, 30 + i*10) == WAIT);
        check(gate.observe(quiet, 960, 300) == BLOCKED);
        try {
            gate.observe(quiet, 15, 310);
            throw new AssertionError("accepted partial frame");
        } catch (IllegalArgumentException ok) { checks++; }
        System.out.println("ViPER signal gate: " + checks + " checks passed");
    }
}
