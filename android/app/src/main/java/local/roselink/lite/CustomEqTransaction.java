package local.roselink.lite;

/** Per-connection storage and display text for the Rust readback state machine. */
public final class CustomEqTransaction {
    static { RustCore.load(); }

    // Stable ABI with device_eq.rs. Only the phase index is interpreted here.
    public enum Phase { IDLE, READING, READY, VERIFYING, SELECTING, CONFIRMED, MISMATCH, TIMEOUT }
    private static final Phase[] PHASES = Phase.values();
    private static final int READ = 0, APPLY = 1, BANDS = 2, MODE = 3, TIMEOUT = 4, RESET = 5;
    private final int[] state = new int[1 + CustomEqProtocol.BAND_COUNT];
    private static native boolean isBusy(int phase);
    private static native boolean transition(int[] state, int event, int arg, int[] reported, int[] desired);

    public Phase phase() { return PHASES[state[0]]; }
    public boolean busy() { return isBusy(state[0]); }
    public boolean beginRead(boolean connected) {
        return transition(state, READ, connected ? 1 : 0, null, null);
    }
    public boolean beginApply(boolean connected, int[] reported, int[] desired) {
        return transition(state, APPLY, connected ? 1 : 0, reported, desired);
    }
    /** True requests selecting custom mode, only after a matching band readback. */
    public boolean bands(int[] reported) { return transition(state, BANDS, 0, reported, null); }
    public void mode(int value) { transition(state, MODE, value, null, null); }
    public void timeout() { transition(state, TIMEOUT, 0, null, null); }
    public void reset() { transition(state, RESET, 0, null, null); }
    public String label() {
        switch (phase()) {
            case READING: return "正在读取耳机的十段 EQ…";
            case READY: return "已读取十段 EQ；可尝试应用并核对耳机回复";
            case VERIFYING: return "已发送曲线，等待耳机回读确认…";
            case SELECTING: return "曲线已回读一致，等待自定义模式确认…";
            case CONFIRMED: return "耳机已回读相同曲线，并报告自定义模式";
            case MISMATCH: return "耳机回读曲线不一致，未确认应用成功";
            case TIMEOUT: return "未在时限内获得确认；请重读或导出日志，不能据此认定固件支持或不支持";
            default: return "锆势固件兼容性待验证，请先读取耳机 EQ";
        }
    }
}
