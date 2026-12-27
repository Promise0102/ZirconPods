// SPDX-License-Identifier: GPL-3.0-only
package local.roselink.lite;

import java.util.Arrays;

public final class ViperDspTest {
    private static int count;

    private static void check(boolean ok, String message) {
        count++;
        if (!ok) throw new AssertionError(message);
    }

    private static void reject(Class<? extends RuntimeException> kind, Runnable block) {
        try {
            block.run();
            throw new AssertionError("Accepted invalid DSP operation");
        } catch (RuntimeException error) {
            check(kind.isInstance(error), error.toString());
        }
    }

    public static void main(String[] args) {
        reject(IllegalArgumentException.class, () -> new ViperDsp(7999));
        reject(IllegalArgumentException.class, () -> new ViperDsp(192001));
        ViperDsp closed = new ViperDsp(48000);
        closed.close();
        closed.close();
        reject(IllegalStateException.class, () -> closed.configure(new int[7]));
        reject(IllegalStateException.class, () -> closed.process(new short[2], 2));

        final short[] source = new short[32006];
        int seed = 37;
        for (int i = 0; i < source.length; ++i) {
            seed = seed * 1664525 + 1013904223;
            source[i] = (short)(seed >> 18);
        }
        source[0] = Short.MIN_VALUE;
        source[1] = Short.MAX_VALUE;
        final int[] all = {50, 80, 60, 35, 70, 20, 40};
        try (ViperDsp dsp = new ViperDsp(44100); ViperDsp dry = new ViperDsp(44100)) {
            reject(IllegalArgumentException.class, () -> dsp.configure(null));
            reject(IllegalArgumentException.class, () -> dsp.configure(new int[6]));
            reject(IllegalArgumentException.class, () -> dsp.configure(new int[8]));
            reject(IllegalArgumentException.class, () -> dsp.configure(new int[]{-1,0,0,0,0,0,0}));
            reject(IllegalArgumentException.class, () -> dsp.configure(new int[]{0,0,0,0,0,0,101}));
            reject(IllegalArgumentException.class, () -> dsp.process(null, 0));
            reject(IllegalArgumentException.class, () -> dsp.process(source, -2));
            reject(IllegalArgumentException.class, () -> dsp.process(source, 3));
            reject(IllegalArgumentException.class, () -> dsp.process(source, source.length + 2));
            dsp.process(new short[0], 0);
            short[] samples = source.clone();
            dsp.process(samples, samples.length);
            check(Arrays.equals(samples, source), "Dry by default");
            for (int i = 0; i < 7; ++i) {
                int[] one = new int[7];
                one[i] = 100;
                dsp.configure(new int[7]);
                dsp.configure(one);
                one[i] = 0; // The native engine must own the configuration after the call.
                samples = source.clone();
                dsp.process(samples, samples.length - 4);
                check(!Arrays.equals(samples, source), "Silent effect " + i);
                int peak = 0;
                for (int k = 0; k < samples.length - 4; k++)
                    peak = Math.max(peak, Math.abs((int)samples[k]));
                check(peak > 1000 && peak <= 30934, "Unexpected peak " + peak);
                check(Arrays.equals(Arrays.copyOfRange(samples, samples.length - 4, samples.length),
                        Arrays.copyOfRange(source, source.length - 4, source.length)), "Suffix modified");
            }

            dsp.configure(all);
            short[] other = source.clone();
            dry.process(other, other.length);
            check(Arrays.equals(other, source), "Two live streams must have independent state");
            dsp.configure(new int[7]);
            dsp.process(other, other.length);
            check(Arrays.equals(other, source), "Bypass is bit-exact");
            dsp.configure(all);
            dry.configure(all);
            samples = source.clone();
            dsp.process(samples, samples.length);
            for (int offset = 0; offset < other.length; offset += 638) {
                short[] block = Arrays.copyOfRange(other, offset, Math.min(offset + 638, other.length));
                dry.process(block, block.length);
                System.arraycopy(block, 0, other, offset, block.length);
            }
            check(Arrays.equals(samples, other), "Chunk boundaries or stale state changed processing");
        }
        int reopened = 0;
        for (int i = 0; i < 40; ++i) {
            try (ViperDsp dsp = new ViperDsp(i % 2 == 0 ? 8000 : 192000)) {
                dsp.configure(all);
                short[] silent = new short[128];
                dsp.process(silent, silent.length);
                if (!Arrays.equals(silent, new short[128])) throw new AssertionError("Stale state");
                reopened++;
            }
        }
        check(reopened == 40, "Released handles must be reusable");
        System.out.println("ViPER DSP: " + count + " checks passed");
    }
}
