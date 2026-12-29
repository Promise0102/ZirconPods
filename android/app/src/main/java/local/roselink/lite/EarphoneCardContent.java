package local.roselink.lite;

/** Truthful content shared by notifications, quick controls and native Live Updates. */
final class EarphoneCardContent {
    static { RustCore.load(); }
    private static native String deviceTitle(String name);
    static native String battery(boolean connected, int value);
    static native String line(boolean connected, int box, int left, int right, boolean pairingHint);
    private static native String level(boolean connected, boolean known, int noise);
    private static native boolean canSetLevel(boolean connected, int noise);

    static String title(DeviceState state) {
        return deviceTitle(state.name);
    }
    static String batteryLine(DeviceState state) {
        if (!DeviceCapabilities.canConnect(state.modelId)) return "手机音效 · 未建立耳机控制连接";
        if (state.connected && DeviceCapabilities.headset(state.modelId))
            return "耳机电量：" + battery(true,state.caseBattery);
        if (state.connected && !DeviceCapabilities.hasCase(state.modelId))
            return "左：" + battery(true,state.leftBattery) + "  右：" + battery(true,state.rightBattery);
        return line(state.connected, state.caseBattery, state.leftBattery, state.rightBattery, false);
    }
    static String ancLevel(DeviceState state) {
        Integer noise = state.values.get("noise");
        return level(state.connected, noise != null, noise == null ? NoiseModeSelection.UNKNOWN : noise);
    }
    static boolean canSetAncLevel(DeviceState state) {
        Integer noise = state.values.get("noise");
        return DeviceCapabilities.ready(state,"deep_anc") && canSetLevel(state.connected, noise == null ? NoiseModeSelection.UNKNOWN : noise);
    }
}
