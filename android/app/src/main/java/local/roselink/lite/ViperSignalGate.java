// SPDX-License-Identifier: GPL-3.0-only
package local.roselink.lite;

/** Keeps a blocked or paused capture from suppressing the original player. */
final class ViperSignalGate {
    enum Action { WAIT, ENGAGE, PLAY, RESTORE, BLOCKED, IDLE }
    private static final int RATE = 48_000;
    private static final int ONSET = RATE / 50;       // 20 ms of sustained input
    private static final int SETTLE = RATE / 25;      // discard 40 ms of stale dry buffers
    private static final int SILENCE = RATE * 240 / 1000;
    private int onsetFrames, mutedFrames, quietFrames;
    private boolean muted, confirmed, everPlayed;
    private long lastSignal;

    ViperSignalGate(long startMillis) { lastSignal = startMillis; }

    Action observe(short[] pcm, int count, long now) {
        if (count <= 0 || (count & 1) != 0 || count > pcm.length)
            throw new IllegalArgumentException("invalid stereo block");
        int frames = count / 2;
        // Ignore a tiny dither floor and isolated clicks when opening the gate.
        int peaks = 0;
        for (int i = 0; i < count; ++i) {
            if (Math.abs((int)pcm[i]) > 8 && ++peaks >= 4) break;
        }
        boolean signal = peaks >= 4;
        if (!muted) {
            if (now - lastSignal >= (everPlayed ? 90_000 : 12_000))
                return everPlayed ? Action.IDLE : Action.BLOCKED;
            onsetFrames = signal ? onsetFrames + frames : 0;
            if (onsetFrames < ONSET) return Action.WAIT;
            muted = true;
            confirmed = false;
            onsetFrames = mutedFrames = quietFrames = 0;
            return Action.ENGAGE;
        }
        if (!confirmed) {
            mutedFrames += frames;
            if (mutedFrames <= SETTLE) return Action.WAIT;
        }
        if (signal) {
            confirmed = everPlayed = true;
            quietFrames = 0;
            lastSignal = now;
            return Action.PLAY;
        }
        quietFrames += frames;
        if (quietFrames >= SILENCE) {
            muted = false;
            return confirmed ? Action.RESTORE : Action.BLOCKED;
        }
        // After validation, allow a short reverb tail during quiet passages.
        return confirmed ? Action.PLAY : Action.WAIT;
    }
}
