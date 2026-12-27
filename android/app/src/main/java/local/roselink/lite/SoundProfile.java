// SPDX-License-Identifier: GPL-3.0-only
package local.roselink.lite;

/** Shared IDs used by the notification, foreground service, and sound center. */
final class SoundProfile {
    static { RustCore.load(); }
    static final int OFF = 0, COMPAT = 1, CAPTURE = 2, LOCAL = 3;
    static final int CUSTOM = 6;
    static final String[] NAMES = {"原声", "均衡", "人声", "重低音", "影院", "现场", "自定义"};
    static final String[] CONTROLS = {"低音增强", "清晰度", "动态压缩", "立体环绕", "电子管暖音", "空间混响", "频谱扩展"};
    private SoundProfile() {}
    private static native int[] values(int index, int[] custom, boolean compat);
    static int[] profile(int index, int[] custom) { return values(index, custom, false); }
    static int[] compatible(int[] levels) { return values(CUSTOM, levels, true); }
    static int next(int current) { return current < 1 || current >= CUSTOM - 1 ? 1 : current + 1; }
    static String title(int preset) { return preset >= 0 && preset < NAMES.length ? NAMES[preset] : "均衡"; }
    static boolean validSession(int session, String owner, String self, int count) {
        return session > 0 && count == 1 && owner != null && !owner.trim().isEmpty() && !owner.equals(self);
    }
}
