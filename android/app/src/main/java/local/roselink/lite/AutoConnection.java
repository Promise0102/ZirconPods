// SPDX-License-Identifier: GPL-3.0-only
package local.roselink.lite;

import android.Manifest;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;

/** The foreground selection wins. An idle app may follow an exact, previously
 * confirmed device on an A2DP event; never steal an active control or audio session. */
final class AutoConnection {
    static volatile boolean busy;
    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(DeviceStore.PREFS, Context.MODE_PRIVATE);
    }
    static boolean enabled(Context c) {
        DeviceStore.Entry e = DeviceStore.active(c);
        return e != null && e.autoConnect;
    }
    static String address(Context c) { return DeviceStore.activeAddress(c); }
    static void setEnabled(Context c, boolean enabled) {
        DeviceStore.Entry e = DeviceStore.active(c);
        if (e != null) DeviceStore.edit(c,e.address,e.alias,e.modelOverride,enabled,e.color);
    }
    static void pause(Context c) {
        String a = address(c);
        if (!a.isEmpty()) prefs(c).edit().putBoolean(a+".paused",true).remove(a+".disconnected").apply();
    }
    static void resumeManually(Context c) {
        String a = address(c);
        prefs(c).edit().remove(a+".paused").remove(a+".attempt").apply();
    }
    static void physicalDisconnect(Context c, String a) {
        if (DeviceStore.get(c,a) != null)
            prefs(c).edit().putBoolean(a+".disconnected",true).remove(a+".attempt").apply();
    }
    static void physicalConnect(Context c, String a) {
        if (prefs(c).getBoolean(a+".disconnected",false))
            prefs(c).edit().remove(a+".paused").remove(a+".disconnected").apply();
    }
    static boolean permitted(Context c) {
        return Build.VERSION.SDK_INT < 31 || (c.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)
                == PackageManager.PERMISSION_GRANTED && c.checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN)
                == PackageManager.PERMISSION_GRANTED);
    }
    static boolean available(Context c, String candidate) {
        DeviceStore.Entry e = DeviceStore.get(c, candidate);
        if (!permitted(c) || e == null || e.audioOnly || !DeviceCapabilities.canConnect(e.modelId)) return false;
        try {
            BluetoothManager manager = c.getSystemService(BluetoothManager.class);
            return manager != null && manager.getAdapter() != null && manager.getAdapter().isEnabled()
                    && manager.getAdapter().getRemoteDevice(e.address).getBondState() == BluetoothDevice.BOND_BONDED;
        } catch (RuntimeException ignored) { return false; }
    }
    static boolean eligible(Context c, String candidate) {
        DeviceStore.Entry e = DeviceStore.get(c,candidate);
        return e != null && !e.audioOnly && e.confirmed && e.autoConnect && DeviceCapabilities.canConnect(e.modelId)
                && !prefs(c).getBoolean(e.address+".paused",false);
    }
    static String status(Context c) {
        DeviceStore.Entry e = DeviceStore.active(c);
        if (e == null) return "先在设备管理中添加耳机";
        if (e.audioOnly || !DeviceCapabilities.canConnect(e.modelId)) return "当前设备仅支持手机音效";
        if (!e.confirmed) return "首次手动连接成功后可自动重连";
        if (!e.autoConnect) return "当前设备已关闭自动连接";
        if (prefs(c).getBoolean(e.address+".paused", false)) return "已手动断开，下次耳机重新连接手机或手动连接后恢复";
        return e.displayName()+" · "+prefs(c).getString(e.address+".result","等待连接触发");
    }
    static boolean start(Context c, String candidate, String reason) {
        DeviceStore.Entry e = DeviceStore.get(c,candidate);
        if (e == null || !eligible(c,candidate)) return false;
        String a = e.address;
        SharedPreferences p = prefs(c);
        long now = System.currentTimeMillis();
        if (!AutoConnectPolicy.allow(e.autoConnect,p.getBoolean(a+".paused",false),a,candidate,
                busy,now,p.getLong(a+".attempt",0)) || !available(c,a)) return false;
        try {
            p.edit().putLong(a+".attempt",now).putString(a+".result",reason+"，正在尝试连接").apply();
            c.startForegroundService(new Intent(c,EarphoneService.class).setAction(EarphoneService.ACTION_CONNECT)
                .putExtra(EarphoneService.EXTRA_ADDRESS,a).putExtra(EarphoneService.EXTRA_AUTOMATIC,true)
                .putExtra(EarphoneService.EXTRA_PREVIOUS,address(c)));
            return true;
        } catch (RuntimeException error) {
            p.edit().putString(a+".result","系统未允许后台连接，请打开应用后重试").apply();
            return false;
        }
    }
    static void result(Context c, String a, boolean connected) {
        if (DeviceStore.get(c,a) != null)
            prefs(c).edit().putString(a+".result", connected ? "控制连接已建立" : "本次连接结束，等待下次触发").apply();
    }
}
