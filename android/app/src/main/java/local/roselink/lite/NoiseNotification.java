package local.roselink.lite;

import android.app.Notification;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.widget.RemoteViews;
import android.view.View;

/** Compact product/battery card and expanded four-mode controls use different RemoteViews. */
final class NoiseNotification {
    private static final int[] MODES = {1, 4, 3, 2};
    private static final int[] KINDS = {0, 3, 2, 1};
    private static final int[] BUTTONS = {R.id.mode_anc, R.id.mode_wind, R.id.mode_transparency, R.id.mode_normal};
    private static final int[] ICONS = {R.id.icon_anc, R.id.icon_wind, R.id.icon_transparency, R.id.icon_normal};
    private static final int[] LABELS = {R.id.label_anc, R.id.label_wind, R.id.label_transparency, R.id.label_normal};
    private final Context context;
    private final Runnable refresh;
    private final Bitmap[][] icons = new Bitmap[4][2];
    private boolean night;

    NoiseNotification(Context context, Runnable refresh) {
        this.context = context;
        this.refresh = refresh;
        updateIcons();
    }
    private void updateIcons() {
        boolean dark = (context.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
        if (icons[0][0] != null && night == dark) return;
        night = dark;
        float density = Math.min(2f, context.getResources().getDisplayMetrics().density);
        int size = Math.round(52 * density);
        for (int i = 0; i < 4; i++) for (int selected = 0; selected < 2; selected++) {
            Bitmap bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
            NoiseModeDrawable drawable = new NoiseModeDrawable(KINDS[i], selected == 1, density, night);
            drawable.setBounds(0, 0, size, size);
            drawable.draw(new Canvas(bitmap));
            icons[i][selected] = bitmap;
        }
    }
    private PendingIntent panel(int request, String action) {
        return PendingIntent.getActivity(context, request,
                new Intent(context, NotificationPanelActivity.class).setAction(action)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }
    private PendingIntent soundCommand(int code, String action, String address) {
        return PendingIntent.getService(context, 31 * code + address.hashCode(),
                new Intent(context, EarphoneService.class).setAction(action)
                    .putExtra(PhoneEqEngine.EXTRA_PROFILE,address),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }
    Notification build(DeviceState state, NoiseModeSelection modes, PhoneEqState audio) {
        updateIcons();
        PendingIntent open = PendingIntent.getActivity(context, 0,
                new Intent(context, MainActivity.class).setAction(LiveConnectionNotification.ACTION_OPEN_CONTROLS)
                        .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        PendingIntent controls = panel(80, NotificationPanelActivity.ACTION_CONTROLS);
        PendingIntent level = panel(81, NotificationPanelActivity.ACTION_LEVEL);
        PendingIntent done = panel(82, NotificationPanelActivity.ACTION_DONE);
        PendingIntent sound = panel(83, NotificationPanelActivity.ACTION_SOUND);
        boolean processing = audio.soundRoute != SoundProfile.OFF;
        String profile = SoundProfile.title(audio.soundPreset);
        PendingIntent disconnect = PendingIntent.getService(context, 20,
                new Intent(context, EarphoneService.class).setAction(EarphoneService.ACTION_DISCONNECT)
                    .setData(android.net.Uri.parse("rosepods:disconnect/" + state.connectionId))
                    .putExtra(EarphoneService.EXTRA_CONNECTION,state.connectionId),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        String title = EarphoneCardContent.title(state);
        if (!state.connected && !state.connecting && state.address.isEmpty()) title = "RosePods · 手机音效";
        int text = context.getColor(R.color.notification_text);
        RemoteViews compact = new RemoteViews(context.getPackageName(), R.layout.notification_compact);
        compact.setTextViewText(R.id.notification_title, title);
        compact.setTextViewText(R.id.notification_batteries, EarphoneCardContent.batteryLine(state));
        NotificationProductImage art = NotificationProductImage.current(context, refresh);
        compact.setImageViewBitmap(R.id.notification_product, art.bitmap);
        compact.setContentDescription(R.id.notification_product, art.description);
        compact.setOnClickPendingIntent(R.id.notification_header, open);
        compact.setOnClickPendingIntent(R.id.notification_switch, controls);
        compact.setOnClickPendingIntent(R.id.notification_disconnect, disconnect);
        compact.setContentDescription(R.id.notification_switch, "打开噪声控制和蝰蛇音效");

        RemoteViews expanded = new RemoteViews(context.getPackageName(), R.layout.notification_expanded);
        expanded.setImageViewBitmap(R.id.notification_product, art.bitmap);
        expanded.setContentDescription(R.id.notification_product, art.description);
        expanded.setTextViewText(R.id.notification_title, title);
        boolean head = DeviceCapabilities.headset(state.modelId);
        boolean hasNoise = DeviceCapabilities.supports(state.modelId,"noise");
        boolean hasCase = DeviceCapabilities.hasCase(state.modelId);
        expanded.setViewVisibility(R.id.battery_panel, state.connected || state.connecting ? View.VISIBLE : View.GONE);
        expanded.setViewVisibility(R.id.battery_column_0, head ? View.GONE : View.VISIBLE);
        expanded.setViewVisibility(R.id.battery_column_1, head ? View.GONE : View.VISIBLE);
        expanded.setViewVisibility(R.id.battery_column_2, head || hasCase ? View.VISIBLE : View.GONE);
        expanded.setTextViewText(R.id.battery_title_2,head ? "耳机" : "充电盒");
        expanded.setViewVisibility(R.id.noise_panel,hasNoise && state.connected ? View.VISIBLE : View.GONE);
        expanded.setViewVisibility(R.id.notification_anc_level,DeviceCapabilities.supports(state.modelId,"deep_anc")
                && state.connected ? View.VISIBLE : View.GONE);
        expanded.setTextViewText(R.id.battery_left, EarphoneCardContent.battery(state.connected, state.leftBattery));
        expanded.setTextViewText(R.id.battery_right, EarphoneCardContent.battery(state.connected, state.rightBattery));
        expanded.setTextViewText(R.id.battery_case, EarphoneCardContent.battery(state.connected, state.caseBattery));
        for (int i = 0; i < MODES.length; i++) {
            boolean selected = modes.confirmed() == MODES[i] || (MODES[i] == 1 && modes.confirmed() == 6);
            String label = NoiseModeSelection.label(MODES[i]);
            expanded.setImageViewBitmap(ICONS[i], icons[i][selected ? 1 : 0]);
            expanded.setTextViewText(LABELS[i], label);
            expanded.setTextColor(LABELS[i], selected ? text : context.getColor(R.color.notification_muted));
            expanded.setViewVisibility(BUTTONS[i], DeviceCapabilities.validValue(state.modelId,"noise",MODES[i])
                    ? View.VISIBLE : View.GONE);
            expanded.setBoolean(BUTTONS[i], "setEnabled", DeviceCapabilities.allows(state,"noise",MODES[i]));
            expanded.setContentDescription(BUTTONS[i], label + (selected ? "，耳机已确认" :
                    DeviceCapabilities.ready(state,"noise") ? "，点击切换" : "，等待读取"));
            expanded.setOnClickPendingIntent(BUTTONS[i], PendingIntent.getService(context, MODES[i],
                    new Intent(context, EarphoneService.class).setAction(EarphoneService.ACTION_MODE)
                            .setData(android.net.Uri.parse("rosepods:mode/" + state.connectionId))
                            .putExtra(EarphoneService.EXTRA_CONNECTION,state.connectionId)
                            .putExtra(EarphoneService.EXTRA_MODE, MODES[i]),
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE));
        }
        expanded.setTextViewText(R.id.notification_anc_value, EarphoneCardContent.ancLevel(state) + "  ⌄");
        expanded.setBoolean(R.id.notification_anc_level, "setEnabled", EarphoneCardContent.canSetAncLevel(state));
        expanded.setFloat(R.id.notification_anc_level, "setAlpha", EarphoneCardContent.canSetAncLevel(state) ? 1f : .45f);
        expanded.setOnClickPendingIntent(R.id.notification_anc_level, level);
        expanded.setOnClickPendingIntent(R.id.notification_more, open);
        expanded.setOnClickPendingIntent(R.id.notification_sound, sound);
        expanded.setOnClickPendingIntent(R.id.notification_done, done);
        String status = state.connecting ? "正在连接耳机…" : "当前：" + NoiseModeSelection.label(modes.confirmed());
        if (!hasNoise && state.connected) status = state.status;
        if (state.connected && modes.requested() != NoiseModeSelection.UNKNOWN)
            status += " · 正在切换" + NoiseModeSelection.label(modes.requested());
        if (!state.connected && !state.connecting) status = "控制通道未连接 · 点击切换声音模式打开面板";
        expanded.setTextViewText(R.id.notification_status, status);
        compact.setBoolean(R.id.notification_disconnect, "setEnabled", state.connected || state.connecting);
        compact.setFloat(R.id.notification_disconnect, "setAlpha", state.connected || state.connecting ? 1f : .45f);
        if (processing) {
            PendingIntent next = soundCommand(84, SoundEngine.NEXT, audio.profileAddress);
            PendingIntent stop = soundCommand(85, SoundEngine.END, audio.profileAddress);
            String source = audio.soundRoute == SoundProfile.LOCAL ? "试听" :
                    audio.soundRoute == SoundProfile.CAPTURE ? "播放捕获" : "兼容";
            String summary = source + " · " + profile;
            expanded.setTextViewText(R.id.notification_sound, "切换 · " + profile);
            expanded.setContentDescription(R.id.notification_sound, summary + "，点击切换下一个音效");
            expanded.setOnClickPendingIntent(R.id.notification_sound, next);
            expanded.setTextViewText(R.id.notification_done, "停止音效");
            expanded.setContentDescription(R.id.notification_done, "停止音效或本地试听");
            expanded.setOnClickPendingIntent(R.id.notification_done, stop);
            expanded.setTextViewText(R.id.notification_more, "选音效");
            expanded.setContentDescription(R.id.notification_more, "选择蝰蛇音效预设");
            expanded.setOnClickPendingIntent(R.id.notification_more, sound);
            expanded.setTextViewText(R.id.notification_status, summary + (state.connected ? "   " + status : ""));
            if (!state.connected && !state.connecting) {
                if (state.address.isEmpty()) title = "RosePods · 音效中心";
                expanded.setTextViewText(R.id.notification_title, title);
                compact.setTextViewText(R.id.notification_title, title);
                compact.setTextViewText(R.id.notification_batteries, summary);
                compact.setTextViewText(R.id.notification_switch, "切换预设");
                compact.setOnClickPendingIntent(R.id.notification_switch, sound);
                compact.setTextViewText(R.id.notification_disconnect, "停止音效");
                compact.setContentDescription(R.id.notification_disconnect, "停止音效或本地试听");
                compact.setBoolean(R.id.notification_disconnect, "setEnabled", true);
                compact.setFloat(R.id.notification_disconnect, "setAlpha", 1f);
                compact.setOnClickPendingIntent(R.id.notification_disconnect, stop);
            }
        }
        return new Notification.Builder(context, EarphoneService.CHANNEL)
                .setSmallIcon(R.drawable.ic_notification).setContentTitle(title)
                .setContentText(processing && !state.connected ? "音效 · " + profile : EarphoneCardContent.batteryLine(state))
                .setContentIntent(processing && !state.connected ? sound : open)
                .setCustomContentView(compact).setCustomBigContentView(expanded)
                .setStyle(new Notification.DecoratedCustomViewStyle())
                .setColor(0xff555552).setOngoing(true).setOnlyAlertOnce(true).setShowWhen(false)
                .setCategory(Notification.CATEGORY_SERVICE).setVisibility(Notification.VISIBILITY_PRIVATE)
                .build();
    }
}
