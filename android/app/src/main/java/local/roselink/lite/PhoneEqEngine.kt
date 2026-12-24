/* SPDX-License-Identifier: GPL-3.0-only
 * Session routing portions adapted from Equalizer314 AudioSessionReceiver and SessionEffectManager.
 * See third_party/Equalizer314/UPSTREAM.md for pinned sources and modifications. */
package local.roselink.lite

import android.app.*
import android.content.*
import android.media.*
import android.media.audiofx.AudioEffect
import android.os.*

/** Audio effects live inside EarphoneService and share its single foreground notification. */
class PhoneEqEngine(private val context: Context, private val host: Host) {
    fun interface Host { fun onEqChanged() }
    private val state = PhoneEqState()
    private val listeners = mutableSetOf<(PhoneEqState) -> Unit>()
    private val sessions = linkedMapOf<Int, String>()
    private val effects = linkedMapOf<Int, PhoneEqEffect>()
    private val history = ArrayDeque<String>()
    private val main = Handler(Looper.getMainLooper())
    private lateinit var audio: AudioManager
    private var stopping = false
    private val preferences by lazy { context.getSharedPreferences("phone_eq", Context.MODE_PRIVATE) }
    fun isEnabled() = state.enabled
    fun snapshot(): PhoneEqState = state.copy()
    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val id = intent.getIntExtra(AudioEffect.EXTRA_AUDIO_SESSION, -1)
            val owner = intent.getStringExtra(AudioEffect.EXTRA_PACKAGE_NAME)?.take(120).orEmpty()
            when (intent.action) {
                AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION -> {
                    offerSession(id, owner, intent.getIntExtra(AudioEffect.EXTRA_CONTENT_TYPE, AudioEffect.CONTENT_TYPE_MUSIC))
                }
                AudioEffect.ACTION_CLOSE_AUDIO_EFFECT_CONTROL_SESSION -> {
                    if (!SessionCore.acceptPlayer(id, sessions.size, sessions[id], owner, false, 0)) return
                    sessions.remove(id); effects.remove(id)?.release(); note("关闭会话 $id"); publish()
                }
            }
        }
    }
    private val deviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) { if (state.enabled) rebuild() }
        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) { if (state.enabled) rebuild() }
    }
    private val monitor = object : Runnable {
        override fun run() { if (state.enabled && !stopping) { publish(); main.postDelayed(this, 2000) } }
    }
    init {
        audio = context.getSystemService(AudioManager::class.java)
        state.global = preferences.getBoolean("global", false)
        state.gains = SessionCore.restoreGains(preferences.getString("gains", null))
        state.loaded = true
        val filter = IntentFilter(AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION).apply {
            addAction(AudioEffect.ACTION_CLOSE_AUDIO_EFFECT_CONTROL_SESSION)
        }
        if (Build.VERSION.SDK_INT >= 33) context.registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED) else context.registerReceiver(receiver, filter)
        audio.registerAudioDeviceCallback(deviceCallback, main)
    }
    fun enable(gains: IntArray?, global: Boolean) {
        if (Build.VERSION.SDK_INT < 28) { fail("手机端 EQ 需要 Android 9 及以上"); return }
        try {
            require(CustomEqProtocol.valid(gains)) { "曲线必须是十段−6～+6dB增益" }
            state.gains = gains!!.clone(); state.global = global; state.enabled = true
            preferences.edit().putString("gains", gains.contentToString()).putBoolean("global", state.global).apply()
            note("启用：${if (state.global) "全局兼容" else "播放器会话"}；自动余量 ${PhoneEqCurve.headroom(gains)}dB")
            rebuild(); main.removeCallbacks(monitor); main.postDelayed(monitor, 2000)
        } catch (error: Exception) {
            fail("手机 EQ 启动失败：${error.message}")
        }
    }
    fun fail(message: String) {
        state.enabled = false; main.removeCallbacks(monitor); releaseEffects()
        state.status = message; note(message); publish()
    }
    fun addListener(listener: (PhoneEqState) -> Unit) { listeners.add(listener); listener(state.copy()) }
    fun removeListener(listener: (PhoneEqState) -> Unit) { listeners.remove(listener) }
    fun offerSession(id: Int, owner: String, content: Int = AudioEffect.CONTENT_TYPE_MUSIC) {
        val player = owner.take(120)
        if (!SessionCore.acceptPlayer(id, sessions.size, sessions[id], player, true, content)) return
        sessions[id] = player
        note("播放器会话 $id ${owner.take(120).ifEmpty { "未提供包名" }}")
        if (state.enabled && !state.global)
            SessionCore.routes(true, false, hasExternalOutput(), intArrayOf(id)).forEach(::attach)
        publish()
    }
    fun retry() { if (state.enabled) rebuild() else publish() }
    fun disable() {
        state.enabled = false; main.removeCallbacks(monitor); releaseEffects()
        state.status = "手机端 EQ 已停用"; note("用户停用并释放音效"); publish()
    }
    private fun attach(id: Int) {
        effects.remove(id)?.release()
        if (Build.VERSION.SDK_INT < 28) return
        try { effects[id] = PhoneEqEffect.create(id, state.gains); note("会话 $id 已配置 ${effects[id]!!.bands} 频带，参数回读一致") }
        catch (error: Exception) { note("会话 $id 创建失败：${error.javaClass.simpleName} ${error.message?.take(300)}") }
    }
    private fun rebuild() {
        releaseEffects()
        SessionCore.routes(state.enabled, state.global, hasExternalOutput(), sessions.keys.toIntArray()).forEach(::attach)
        publish()
    }
    private fun hasExternalOutput(): Boolean = try {
        audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any {
            it.type in setOf(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_WIRED_HEADSET,
                AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_USB_HEADSET, AudioDeviceInfo.TYPE_USB_DEVICE)
                || (Build.VERSION.SDK_INT >= 31 && it.type in setOf(AudioDeviceInfo.TYPE_BLE_HEADSET, AudioDeviceInfo.TYPE_BLE_SPEAKER))
        }
    } catch (error: Exception) { note("读取输出设备失败：${error.message?.take(200)}"); false }
    private fun publish() {
        state.externalOutput = hasExternalOutput(); state.announcedSessions = sessions.size
        state.effects = effects.values.count { runCatching { it.controlled() }.getOrDefault(false) }
        if (state.enabled) state.status = SessionCore.status(
            state.global, state.externalOutput, sessions.size, effects.size, state.effects)
        state.diagnostic = ("Android ${Build.VERSION.RELEASE} / API ${Build.VERSION.SDK_INT}\n模式：${if (state.global) "全局兼容（0）" else "播放器会话"}\n"
            + "系统可见耳机输出：${state.externalOutput}\n收到会话：${state.announcedSessions}；受控音效：${state.effects}\n"
            + "曲线：${state.gains.joinToString()}；输入余量：${PhoneEqCurve.headroom(state.gains)}dB\n"
            + "当前：${state.status}\n" + history.joinToString("\n"))
        listeners.toList().forEach { it(state.copy()) }
        host.onEqChanged()
    }
    private fun note(message: String) { history.addLast(message); while (history.size > 24) history.removeFirst() }
    private fun releaseEffects() { effects.values.forEach { it.release() }; effects.clear() }
    fun close() {
        stopping = true; state.enabled = false; main.removeCallbacksAndMessages(null); releaseEffects(); listeners.clear()
        context.unregisterReceiver(receiver); audio.unregisterAudioDeviceCallback(deviceCallback)
    }
    companion object {
        const val ENABLE = "local.roselink.lite.PHONE_EQ_ENABLE"
        const val STOP = "local.roselink.lite.PHONE_EQ_STOP"
        const val OPEN = "local.roselink.lite.PHONE_EQ_OPEN"
        const val GAINS = "gains"; const val GLOBAL = "global"
    }
}
