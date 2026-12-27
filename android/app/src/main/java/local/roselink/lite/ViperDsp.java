// SPDX-License-Identifier: GPL-3.0-only
package local.roselink.lite;

/**
 * Per-stream stereo DSP. Always close the stream, including on route changes.
 * Synchronizing here also prevents a configuration change in the middle of a block.
 */
public final class ViperDsp implements AutoCloseable {
    static { RustCore.load(); }
    private long id;

    public ViperDsp(int sampleRate) {
        if (sampleRate < 8000 || sampleRate > 192000)
            throw new IllegalArgumentException("Sample rate must be 8000..192000 Hz");
        id = createEngine(sampleRate);
        if (id == 0) throw new IllegalStateException("Could not create a DSP stream");
    }

    /** Bass, clarity, dynamics, surround, tube, reverb, spectrum. Each in 0..100. */
    public synchronized void configure(int[] levels) {
        ensureOpen();
        if (levels == null || levels.length != 7) throw new IllegalArgumentException("Expected seven levels");
        for (int value : levels) {
            if (value < 0 || value > 100) throw new IllegalArgumentException("Level outside 0..100");
        }
        setLevels(id, levels);
    }

    /** Process count individual samples (complete LR pairs), leaving the suffix untouched. */
    public synchronized void process(short[] samples, int count) {
        ensureOpen();
        if (samples == null || count < 0 || count > samples.length || (count & 1) != 0)
            throw new IllegalArgumentException("Expected complete stereo frames");
        if (count != 0) render(id, samples, count);
    }

    private void ensureOpen() {
        if (id == 0) throw new IllegalStateException("DSP stream is closed");
    }

    @Override public synchronized void close() {
        if (id != 0) releaseEngine(id);
        id = 0;
    }

    private static native long createEngine(int sampleRate);
    private static native void setLevels(long id, int[] levels);
    private static native void render(long id, short[] samples, int count);
    private static native void releaseEngine(long id);
}
