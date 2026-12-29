package local.roselink.lite;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.media.AudioAttributes;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.os.Build;
import android.os.Binder;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.widget.Toast;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;

/** The foreground service owns the RFCOMM socket, including when no activity is visible. */
public final class EarphoneService extends Service implements BluetoothController.Listener {
    // Android delivers the manifest receiver and service lifecycle on the main thread.
    // An idle, already-bound UI must reload both its picture and EQ owner together.
    private static EarphoneService running;
    static final String CHANNEL = "earphone_controls";
    static final String ACTION_CONNECT = "local.roselink.lite.CONNECT";
    static final String ACTION_MODE = "local.roselink.lite.MODE";
    static final String ACTION_DISCONNECT = "local.roselink.lite.DISCONNECT";
    static final String EXTRA_ADDRESS = "address", EXTRA_MODE = "mode";
    static final String EXTRA_AUTOMATIC = "automatic";
    static final String EXTRA_PREVIOUS = "previous_profile", EXTRA_CONNECTION = "connection";
    private static final int NOTIFICATION_ID = 77;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final List<BluetoothController.Listener> listeners = new ArrayList<>();
    private final ArrayDeque<String> logs = new ArrayDeque<>();
    private final NoiseModeSelection modes = new NoiseModeSelection();
    private final LocalBinder binder = new LocalBinder();
    private List<BluetoothController.DeviceRecord> devices = new ArrayList<>();
    private DeviceState state = new DeviceState();
    private BluetoothController controller;
    private PhoneEqEngine phoneEq;
    private boolean eqWasEnabled, foregroundWithAudio;
    private int lastRoute, lastPreset;
    private NoiseNotification notification;
    private LiveConnectionNotification liveConnection;
    private android.content.SharedPreferences appearance;
    private final android.content.SharedPreferences.OnSharedPreferenceChangeListener appearanceListener = (prefs, key) -> {
        if (key != null && (key.endsWith(".color") || key.endsWith(".alias") || key.endsWith(".model")
                || key.endsWith(".manufacturer") || key.endsWith(".name") || "active".equals(key)))
            scheduleNotification();
    };
    private boolean foreground, launchingConnection, destroying, notificationScheduled;
    private final Runnable updateNotification = () -> {
        notificationScheduled = false;
        if (foreground && !destroying) {
            getSystemService(NotificationManager.class).notify(NOTIFICATION_ID, buildNotification());
            liveConnection.update(state);
        }
    };
    private final Runnable expireRequest = () -> {
        if (modes.requested() != NoiseModeSelection.UNKNOWN) {
            onLog("通知栏切换尚未获得耳机确认；显示最后一次已确认的模式");
            modes.expire();
            scheduleNotification();
        }
    };

    public final class LocalBinder extends Binder {
        EarphoneService service() { return EarphoneService.this; }
    }
    @Override public void onCreate() {
        super.onCreate();
        NotificationChannel channel = new NotificationChannel(CHANNEL, "耳机模式控制", NotificationManager.IMPORTANCE_LOW);
        channel.setDescription("连接耳机后，在通知栏切换降噪、风噪、通透和普通模式");
        channel.setShowBadge(false);
        channel.setSound(null, null);
        channel.enableVibration(false);
        getSystemService(NotificationManager.class).createNotificationChannel(channel);
        notification = new NoiseNotification(this, this::scheduleNotification);
        getSystemService(NotificationManager.class).cancel(79); // Remove the old separate EQ card on upgrade.
        liveConnection = new LiveConnectionNotification(this, this::onLog, this::scheduleNotification);
        controller = new BluetoothController(this, this);
        appearance = getSharedPreferences(DeviceStore.PREFS, MODE_PRIVATE);
        appearance.registerOnSharedPreferenceChangeListener(appearanceListener);
        phoneEq = new PhoneEqEngine(this, this::onPhoneEqChanged);
        controller.selected(DeviceStore.active(this));
        running = this;
    }
    static void mediaConnected(android.content.Context context, String address) {
        DeviceStore.Entry e = DeviceStore.get(context,address);
        if (e == null || !e.autoConnect || AutoConnection.busy) return;
        EarphoneService service = running;
        if (service != null && (service.destroying || service.state.connected ||
                service.state.connecting || service.launchingConnection || service.phoneEq.isEnabled())) return;
        if (!ProductCatalog.canFollow(e.modelId, e.address, DeviceStore.activeAddress(context))) return;
        try {
            android.bluetooth.BluetoothManager manager = context.getSystemService(android.bluetooth.BluetoothManager.class);
            if (manager == null || manager.getAdapter() == null || manager.getAdapter()
                    .getRemoteDevice(e.address).getBondState() != android.bluetooth.BluetoothDevice.BOND_BONDED) return;
            if (service == null) DeviceStore.select(context,e.address);
            else service.selectProfile(e.address);
        } catch (RuntimeException unavailable) { /* Keep current selection if permission was revoked. */ }
    }
    void connectOnOpen() {
        // Catch media connections made while ColorOS suspended the broadcast receiver.
        // Never choose by a nickname or switch if Android reports more than one output.
        if (Build.VERSION.SDK_INT >= 33 && !AutoConnection.busy && !phoneEq.isEnabled()
                && AutoConnection.permitted(this)) {
            try {
                AudioAttributes music = new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build();
                List<AudioDeviceInfo> devices = getSystemService(AudioManager.class).getAudioDevicesForAttributes(music);
                if (devices.size() == 1) {
                    AudioDeviceInfo output = devices.get(0);
                    if (output.getType() == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                            output.getType() == AudioDeviceInfo.TYPE_BLE_HEADSET ||
                            output.getType() == AudioDeviceInfo.TYPE_BLE_SPEAKER)
                        mediaConnected(this, output.getAddress());
                }
            } catch (RuntimeException unavailable) { /* Some systems don't report route addresses. */ }
        }
        AutoConnection.start(this,AutoConnection.address(this),"打开应用");
    }
    @Override public IBinder onBind(Intent intent) { return binder; }
    @Override public void onConfigurationChanged(android.content.res.Configuration config) {
        super.onConfigurationChanged(config);
        // SystemUI resolves the new XML colors, but bitmap mode icons and text
        // colors in RemoteViews have to be republished by the service.
        if (!destroying) scheduleNotification();
    }
    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent == null ? null : intent.getAction();
        if (SoundEngine.START.equals(action) || PhoneEqEngine.ENABLE.equals(action)
                || SoundEngine.NEXT.equals(action) || SoundEngine.END.equals(action)) {
            if (!DeviceStore.activeAddress(this).equals(intent.getStringExtra(PhoneEqEngine.EXTRA_PROFILE))) {
                finishIfDisconnected(); return START_NOT_STICKY;
            }
        }
        if (SoundEngine.START.equals(action)) {
            try {
                int route = intent.getIntExtra(SoundEngine.ROUTE, SoundProfile.OFF);
                enterForeground(true, route);
                phoneEq.startSound(intent);
            } catch (RuntimeException error) {
                phoneEq.fail("启动失败 · " + (error.getMessage() == null ? "请重新授权" : error.getMessage()));
            }
            finishIfDisconnected();
        } else if (SoundEngine.NEXT.equals(action)) {
            if (phoneEq.route() != SoundProfile.OFF)
                phoneEq.selectSound(SoundProfile.next(phoneEq.preset()), null);
            finishIfDisconnected();
        } else if (SoundEngine.END.equals(action)) {
            phoneEq.disable();
            finishIfDisconnected();
        } else if (PhoneEqEngine.ENABLE.equals(action)) {
            try {
                enterForeground(true, SoundProfile.OFF);
                phoneEq.enable(intent.getIntArrayExtra(PhoneEqEngine.GAINS), intent.getBooleanExtra(PhoneEqEngine.GLOBAL, false));
            } catch (RuntimeException error) {
                phoneEq.fail("无法启用手机 EQ：" + error.getClass().getSimpleName());
            }
            finishIfDisconnected();
        } else if (PhoneEqEngine.STOP.equals(action)) {
            phoneEq.disable();
        } else if (ACTION_CONNECT.equals(action)) {
            String address = intent.getStringExtra(EXTRA_ADDRESS);
            boolean automatic = intent.getBooleanExtra(EXTRA_AUTOMATIC, false);
            DeviceStore.Entry target = DeviceStore.get(this,address);
            // A migrated address was saved by an app with only a Zircon profile.
            // Prefer a known peer name before the first automatic socket is opened.
            if (target != null && target.migrated && AutoConnection.permitted(this)
                    && !state.connected && !state.connecting) {
                try {
                    android.bluetooth.BluetoothManager manager = getSystemService(android.bluetooth.BluetoothManager.class);
                    if (manager != null && manager.getAdapter() != null) {
                        String peer = manager.getAdapter().getRemoteDevice(target.address).getName();
                        if (DeviceStore.observed(this,address,peer,"")) {
                            target = DeviceStore.get(this,address);
                            if (address.equals(DeviceStore.activeAddress(this))) controller.selected(target);
                        }
                    }
                } catch (RuntimeException ignored) { /* Permission revoked or adapter unavailable. */ }
            }
            String previous = intent.getStringExtra(EXTRA_PREVIOUS);
            if (target == null || target.audioOnly || !DeviceCapabilities.canConnect(target.modelId)
                    || previous != null && !previous.equals(DeviceStore.activeAddress(this))
                    || automatic && (!AutoConnection.eligible(this,address) || phoneEq.isEnabled()
                        && !target.address.equals(DeviceStore.activeAddress(this)))) {
                finishIfDisconnected(); return START_NOT_STICKY;
            }
            // Duplicate ACL/A2DP events must never replace an established or in-flight session.
            if (!SessionCore.acceptConnection(automatic, state.connected || state.connecting,
                    AutoConnectPolicy.matches(state.address, address)))
                return START_NOT_STICKY;
            launchingConnection = true;
            AutoConnection.busy = true;
            try {
                selectProfile(target.address);
                // Must enter the foreground before opening the potentially slow Bluetooth socket.
                state.connecting = true;
                state.status = "正在连接…";
                modes.report(false, null);
                enterForeground(phoneEq.isEnabled(), phoneEq.route());
                // Recheck settings after dispatch, including cancellation while Android starts us.
                if (automatic && !AutoConnection.eligible(this, address)) {
                    controller.disconnect();
                    return START_NOT_STICKY;
                }
                if (!automatic) AutoConnection.resumeManually(this);
                onLog(automatic ? "自动连接已保存的耳机" : "手动连接耳机");
                DeviceState pendingConnection = state.copy();
                pendingConnection.connecting = true;
                liveConnection.begin(pendingConnection);
                controller.connect(target);
            } catch (RuntimeException error) {
                onLog("无法启动后台连接：" + error.getClass().getSimpleName());
                controller.disconnect();
                if (!automatic) Toast.makeText(this, "无法启动后台连接，请检查附近设备权限后重试", Toast.LENGTH_LONG).show();
            } finally {
                launchingConnection = false;
                AutoConnection.busy = state.connected || state.connecting;
                finishIfDisconnected();
            }
        } else if (ACTION_MODE.equals(action)) {
            commandFor(intent.getLongExtra(EXTRA_CONNECTION,-1),"noise",intent.getIntExtra(EXTRA_MODE,NoiseModeSelection.UNKNOWN));
            finishIfDisconnected();
        } else if (ACTION_DISCONNECT.equals(action)) {
            if (state.connectionId == intent.getLongExtra(EXTRA_CONNECTION,-1)) disconnect();
            finishIfDisconnected();
        } else if (LiveConnectionNotification.ACTION_DISMISS.equals(action)) {
            liveConnection.cancel();
            finishIfDisconnected();
        } else finishIfDisconnected();
        // Reconnection comes only from an explicit action or a fresh Bluetooth/app-open event.
        return START_NOT_STICKY;
    }
    void addListener(BluetoothController.Listener listener) {
        if (!listeners.contains(listener)) listeners.add(listener);
        listener.onState(state.copy());
        listener.onDevices(new ArrayList<>(devices));
        for (String line : new ArrayList<>(logs)) listener.onLog(line);
    }
    void removeListener(BluetoothController.Listener listener) { listeners.remove(listener); }
    PhoneEqEngine phoneEq() { return phoneEq; }
    private void enterForeground(boolean withEq, int route) {
        if (Build.VERSION.SDK_INT >= 29) {
            int type = 0;
            if (route == SoundProfile.CAPTURE)
                type = ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION | ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK;
            else if (route == SoundProfile.LOCAL)
                type = ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK;
            else if (Build.VERSION.SDK_INT >= 34 && withEq)
                type = ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE;
            if (state.connected || state.connecting || launchingConnection) type |= ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE;
            startForeground(NOTIFICATION_ID, buildNotification(), type);
        } else startForeground(NOTIFICATION_ID, buildNotification());
        foregroundWithAudio = withEq;
        foreground = true;
    }
    private void onPhoneEqChanged() {
        if (destroying) return;
        boolean enabled = phoneEq.isEnabled();
        int route = phoneEq.route();
        boolean leftAudio = foregroundWithAudio && !enabled;
        if (!leftAudio && enabled == eqWasEnabled && lastRoute == route && lastPreset == phoneEq.preset()) return;
        lastRoute = route;
        lastPreset = phoneEq.preset();
        eqWasEnabled = enabled;
        if (leftAudio && foreground && (state.connected || state.connecting)) {
            try { enterForeground(false, SoundProfile.OFF); }
            catch (RuntimeException ignored) { onLog("后台服务类型切换受限"); }
        }
        scheduleNotification();
        if (!enabled) finishIfDisconnected();
    }
    void scan() { controller.scan(); }
    private void applyProfile(String before, String oldModel) {
        DeviceStore.Entry entry = DeviceStore.active(this);
        boolean changed = !before.equals(DeviceStore.activeAddress(this));
        boolean protocolChanged = !oldModel.equals(entry == null ? ModelCatalog.UNKNOWN : entry.controlModel());
        if (changed || protocolChanged) {
            main.removeCallbacks(expireRequest);
            liveConnection.cancel();
            controller.disconnect();
            modes.report(false, null);
            logs.clear();
            if (changed) phoneEq.switchDevice();
        }
        controller.selected(entry);
        scheduleNotification();
        EarphoneModeTile.requestUpdate(this);
    }
    void selectProfile(String address) {
        DeviceStore.Entry entry = DeviceStore.get(this,address);
        if (entry == null) return;
        String before = DeviceStore.activeAddress(this);
        if (before.equals(entry.address)) return;
        String old = state.modelId;
        DeviceStore.select(this,entry.address);
        applyProfile(before,old);
    }
    void saveProfile(BluetoothController.DeviceRecord record) {
        if (record == null || record.bleOnly) return;
        String before = DeviceStore.activeAddress(this), old = state.modelId;
        DeviceStore.save(this,record.address,record.name,record.manufacturerMatch ? record.modelId : "",record.audioOnly);
        applyProfile(before,old);
    }
    void editProfile(String address,String alias,String override,boolean auto,int color) {
        String before = DeviceStore.activeAddress(this), old = state.modelId;
        DeviceStore.edit(this,address,alias,override,auto,color);
        if (before.equals(address)) applyProfile(before,old);
        else onState(state.copy());
    }
    void forgetProfile(String address) {
        if (DeviceStore.get(this,address) == null) return;
        String before = DeviceStore.activeAddress(this), old = state.modelId;
        DeviceStore.forget(this,address);
        applyProfile(before,old);
        AudioProfiles.forget(this,address);
    }
    void refresh() { controller.refresh(); }
    void disconnect() {
        AutoConnection.pause(this);
        controller.disconnect();
    }
    void tileClick(Runnable needsPairing) {
        if (destroying || state.connecting) return;
        if (!DeviceCapabilities.supports(state.modelId,"noise")) { needsPairing.run(); return; }
        if (!state.connected) {
            String remembered = AutoConnection.address(this);
            if (!AutoConnection.available(this, remembered)) { needsPairing.run(); return; }
            startForegroundService(new Intent(this, EarphoneService.class).setAction(ACTION_CONNECT)
                    .putExtra(EXTRA_ADDRESS, remembered).putExtra(EXTRA_PREVIOUS,remembered));
            return;
        }
        int next = DeviceCapabilities.nextMode(state, modes.requested() != NoiseModeSelection.UNKNOWN);
        if (next == NoiseModeSelection.UNKNOWN) {
            if (modes.requested() == NoiseModeSelection.UNKNOWN) controller.refresh();
            return;
        }
        command("noise", next);
    }
    void queryCustomEq() { if (!destroying) controller.queryCustomEq(); }
    void applyCustomEq(int[] gains) { if (!destroying) controller.applyCustomEq(gains); }
    void commandFor(long connection, String key, int value) {
        if (connection == state.connectionId) command(key,value);
    }
    void command(String key, int value) {
        if (destroying || !DeviceCapabilities.allows(state,key,value)
                || !AutoConnectPolicy.matches(state.address,DeviceStore.activeAddress(this))) return;
        if ("noise".equals(key)) {
            if (!modes.request(true, value)) return;
            main.removeCallbacks(expireRequest);
            main.postDelayed(expireRequest, 5000);
            scheduleNotification();
        }
        controller.command(key, value);
    }
    @Override public void onState(DeviceState next) {
        if (destroying) return;
        boolean wasConnected = state.connected;
        boolean wasConnecting = state.connecting;
        boolean tileChanged = !state.address.equals(next.address) || state.connected != next.connected || state.connecting != next.connecting
                || !java.util.Objects.equals(state.values.get("noise"), next.values.get("noise"));
        boolean firstReply = !state.synced && next.synced;
        state = next.copy();
        AutoConnection.busy = launchingConnection || state.connected || state.connecting;
        if (state.connected && (firstReply || !wasConnected && "zircon".equals(state.modelId))) {
            DeviceStore.connected(this,state.address);
            AutoConnection.result(this, state.address, true);
        } else if ((wasConnected || wasConnecting) && !state.connected && !state.connecting && !launchingConnection)
            AutoConnection.result(this, state.address, false);
        modes.report(state.connected, state.values.get("noise"));
        if (modes.requested() == NoiseModeSelection.UNKNOWN) main.removeCallbacks(expireRequest);
        for (BluetoothController.Listener listener : new ArrayList<>(listeners)) listener.onState(state.copy());
        if (tileChanged && (wasConnected || wasConnecting || state.connected || state.connecting))
            EarphoneModeTile.requestUpdate(this);
        if (foreground) {
            if (state.connected || state.connecting || launchingConnection) scheduleNotification();
            else finishIfDisconnected();
        }
    }
    @Override public void onDevices(List<BluetoothController.DeviceRecord> records) {
        devices = new ArrayList<>(records);
        String before = DeviceStore.activeAddress(this), old = state.modelId;
        boolean updated = false;
        for (BluetoothController.DeviceRecord r : records) {
            if (r.bleOnly || (r.address.equals(before) && (state.connected || state.connecting))) continue;
            updated |= DeviceStore.observed(this,r.address,r.name,r.manufacturerMatch ? r.modelId : "");
        }
        if (updated && !state.connected && !state.connecting) applyProfile(before,old);
        for (BluetoothController.Listener listener : new ArrayList<>(listeners)) listener.onDevices(new ArrayList<>(devices));
    }
    @Override public void onLog(String line) {
        if (destroying || line == null) return;
        if (line.length() > 1200) line = line.substring(0, 1200) + "…";
        logs.addLast(line);
        while (logs.size() > 80) logs.removeFirst();
        for (BluetoothController.Listener listener : new ArrayList<>(listeners)) listener.onLog(line);
    }
    private Notification buildNotification() { return notification.build(state, modes, phoneEq.snapshot()); }
    private void scheduleNotification() {
        if (!destroying && foreground && !notificationScheduled) {
            notificationScheduled = true;
            main.postDelayed(updateNotification, 100);
        }
    }
    private void finishIfDisconnected() {
        if (SessionCore.keepService(launchingConnection, state.connecting, state.connected,
                phoneEq != null && phoneEq.isEnabled())) {
            if (launchingConnection || state.connected || state.connecting) return;
            if (liveConnection != null) liveConnection.cancel();
            scheduleNotification();
            return;
        }
        main.removeCallbacks(updateNotification);
        notificationScheduled = false;
        main.removeCallbacks(expireRequest);
        if (liveConnection != null) liveConnection.cancel();
        if (foreground) { stopForeground(STOP_FOREGROUND_REMOVE); foreground = false; foregroundWithAudio = false; }
        stopSelf(); // While the UI is bound, the idle service remains available for scanning.
    }
    @Override public void onDestroy() {
        destroying = true;
        if (running == this) running = null;
        if (appearance != null) appearance.unregisterOnSharedPreferenceChangeListener(appearanceListener);
        AutoConnection.busy = false;
        main.removeCallbacksAndMessages(null);
        listeners.clear();
        if (liveConnection != null) liveConnection.close();
        if (controller != null) controller.close();
        if (phoneEq != null) phoneEq.close();
        if (foreground) stopForeground(STOP_FOREGROUND_REMOVE);
        super.onDestroy();
    }
}
