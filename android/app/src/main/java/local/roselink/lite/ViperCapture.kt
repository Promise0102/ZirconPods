// SPDX-License-Identifier: GPL-3.0-only
package local.roselink.lite

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioRecord
import android.media.AudioRouting
import android.media.AudioTrack
import android.media.audiofx.AudioEffect
import android.media.audiofx.DynamicsProcessing
import android.media.projection.MediaProjection
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import java.util.concurrent.atomic.AtomicReference

/**
 * One explicitly consented playback projection, one announced media session.
 * The caller owns the projection token, callback and foreground service. Never
 * request the microphone, write to disk, affect the system mix or claim focus.
 * Based on the session-local attenuation approach in RootlessViPER4Android
 * v4.8.0 (MutedAudioEffectFactory, RootlessAudioProcessorService). No hidden APIs.
 */
internal class ViperCapture(
    private val context: Context,
    private val projection: MediaProjection,
    private val onStatus: (String) -> Unit,
    private val onFailure: (String) -> Unit
) : AutoCloseable {
    private val main = Handler(Looper.getMainLooper())
    private val next = AtomicReference<IntArray?>()
    private val audio = context.getSystemService(AudioManager::class.java)
    private var worker: Thread? = null
    @Volatile private var closed = false
    @Volatile private var heartbeat = 0L
    @Volatile private var activeRoute = -1
    private var track: AudioTrack? = null
    private var mute: DynamicsProcessing? = null
    private var originalGains = FloatArray(0)
    private val noisy = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY)
                fail("耳机已断开，已结束音效处理")
        }
    }
    private val routing = AudioRouting.OnRoutingChangedListener { output ->
        if (!closed && activeRoute >= 0 && runCatching { output.routedDevice?.id }.getOrNull() != activeRoute)
            fail("音频输出已改变，已恢复原声")
    }
    private val watchdog = object : Runnable {
        override fun run() {
            if (closed || activeRoute < 0) return
            if (SystemClock.elapsedRealtime() - heartbeat > 1500L)
                fail("音频处理超时，已恢复原声")
            else main.postDelayed(this, 500L)
        }
    }

    fun start(session: Int, owner: String, levels: IntArray) {
        check(worker == null && !closed)
        configure(levels)
        val filter = IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY)
        if (Build.VERSION.SDK_INT >= 33)
            context.registerReceiver(noisy, filter, Context.RECEIVER_NOT_EXPORTED)
        else context.registerReceiver(noisy, filter)
        worker = Thread({
            try {
                check(Build.VERSION.SDK_INT >= 29 && session > 0 && owner.isNotBlank()) {
                    "请先使用支持音频会话的播放器开始播放"
                }
                val uid = context.packageManager.getPackageUid(owner, 0)
                check(Process.isApplicationUid(uid) && uid != Process.myUid() &&
                    context.packageManager.getPackagesForUid(uid)?.singleOrNull() == owner) {
                    "无法单独识别播放器，已保留原声"
                }
                runCatching { Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO) }
                pump(session, uid)
            } catch (error: Throwable) {
                if (!closed) {
                    val message = when (error) {
                        is SecurityException -> "请重新授权播放音频捕获"
                        is android.content.pm.PackageManager.NameNotFoundException -> "无法识别播放器，请换用兼容播放器"
                        is IllegalStateException -> error.message?.takeIf { (it.firstOrNull()?.code ?: 0) > 127 }
                        else -> null
                    } ?: "无法处理当前播放器音频，请切换播放器或使用手机 EQ"
                    main.post { fail(message) }
                }
            } finally {
                restore()
                main.removeCallbacks(watchdog)
            }
        }, "zircon-viper")
        worker!!.start()
    }

    fun configure(levels: IntArray) {
        if (!closed) next.set(levels.clone())
    }

    private fun status(message: String) = main.post { if (!closed) onStatus(message) }

    private fun fail(message: String) {
        if (!closed) {
            close()
            onFailure(message)
        }
    }

    override fun close() {
        if (closed) return
        closed = true
        main.removeCallbacks(watchdog)
        runCatching { context.unregisterReceiver(noisy) }
        worker?.interrupt()
        restore()
    }

    // A manual stop or a route change must return the player to its original
    // state even if the capture thread is still inside a platform audio call.
    @Synchronized private fun restore() {
        activeRoute = -1
        track?.let {
            runCatching { it.setVolume(0f) }
            runCatching { it.pause() }
            runCatching { it.flush() }
        }
        val effect = mute ?: return
        mute = null
        runCatching {
            if (effect.hasControl()) {
                effect.setEnabled(false)
                for (i in originalGains.indices) effect.setInputGainbyChannel(i, originalGains[i])
            }
        }
        runCatching { effect.release() }
    }

    @Synchronized private fun engage(session: Int, output: AudioTrack, route: Int) {
        if (closed) return
        check(output.routedDevice?.id == route && session != output.audioSessionId)
        val effect = DynamicsProcessing(0, session, null)
        try {
            check(effect.hasControl() && !effect.enabled) { "播放器已有音效，请先关闭其他均衡器" }
            val channels = effect.channelCount
            check(channels in 1..2) { "仅支持单声道或立体声媒体会话" }
            originalGains = FloatArray(channels) { effect.getInputGainByChannelIndex(it) }
            mute = effect
            effect.setInputGainAllChannelsTo(-120f)
            check(effect.setEnabled(true) == AudioEffect.SUCCESS && validMute()) {
                "系统无法单独控制播放器音量，已保留原声"
            }
            activeRoute = route
            heartbeat = SystemClock.elapsedRealtime()
            main.removeCallbacks(watchdog)
            main.postDelayed(watchdog, 500)
        } finally {
            if (mute !== effect) effect.release()
        }
    }

    @Synchronized private fun validMute(): Boolean {
        val fx = mute ?: return false
        return fx.hasControl() && fx.enabled && originalGains.indices.all {
            fx.getInputGainByChannelIndex(it) <= -90f
        }
    }

    @Synchronized private fun unmuteOutput(output: AudioTrack) {
        if (closed) return
        check(output.routedDevice?.id == activeRoute && validMute())
        check(output.setVolume(1f) == AudioTrack.SUCCESS)
    }

    private fun assertRoute(output: AudioTrack): Int {
        val device = output.routedDevice
        check(device != null && when (device.type) {
            AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_WIRED_HEADSET,
            AudioDeviceInfo.TYPE_USB_HEADSET, AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
            AudioDeviceInfo.TYPE_BLE_HEADSET -> true
            else -> false
        }) { "请先将媒体音频切换到蓝牙或有线耳机" }
        check(audio.mode == AudioManager.MODE_NORMAL) { "通话期间已暂停音效" }
        return device.id
    }

    @SuppressLint("MissingPermission")
    private fun input(uid: Int): AudioRecord {
        val format = AudioFormat.Builder().setEncoding(PCM).setSampleRate(RATE)
            .setChannelMask(AudioFormat.CHANNEL_IN_STEREO).build()
        val size = AudioRecord.getMinBufferSize(RATE, format.channelMask, PCM)
        check(size > 0)
        val config = AudioPlaybackCaptureConfiguration.Builder(projection)
            .addMatchingUsage(AudioAttributes.USAGE_MEDIA).addMatchingUid(uid).build()
        return AudioRecord.Builder().setAudioFormat(format).setBufferSizeInBytes(maxOf(size, BLOCK * 8))
            .setAudioPlaybackCaptureConfig(config).build()
    }

    private fun output(): AudioTrack {
        val format = AudioFormat.Builder().setEncoding(PCM).setSampleRate(RATE)
            .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).build()
        val size = AudioTrack.getMinBufferSize(RATE, format.channelMask, PCM)
        check(size > 0)
        val attrs = AudioAttributes.Builder().setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setAllowedCapturePolicy(AudioAttributes.ALLOW_CAPTURE_BY_NONE).build()
        return AudioTrack.Builder().setAudioAttributes(attrs).setAudioFormat(format)
            .setBufferSizeInBytes(maxOf(size, BLOCK * 4)).setTransferMode(AudioTrack.MODE_STREAM).build()
    }

    private fun write(output: AudioTrack, samples: ShortArray) {
        val start = SystemClock.elapsedRealtime()
        var offset = 0
        while (!closed && offset < samples.size) {
            check(SystemClock.elapsedRealtime() - start < 350L) { "音频输出没有响应" }
            val n = output.write(samples, offset, samples.size - offset, AudioTrack.WRITE_NON_BLOCKING)
            check(n >= 0)
            if (n == 0) Thread.sleep(3) else offset += n
        }
    }

    private fun pump(session: Int, uid: Int) {
        val recorder = input(uid)
        try {
            if (closed) return
            val output = output()
            try {
                synchronized(this) {
                    if (closed) return
                    track = output
                }
                output.addOnRoutingChangedListener(routing, main)
                check(recorder.audioSessionId != session && output.audioSessionId != session)
                recorder.startRecording()
                check(recorder.recordingState == AudioRecord.RECORDSTATE_RECORDING)
                ViperDsp(RATE).use { process(recorder, output, session, it) }
            } finally {
                restore()
                synchronized(this) { track = null }
                runCatching { output.removeOnRoutingChangedListener(routing) }
                runCatching { output.release() }
            }
        } finally {
            runCatching { recorder.stop() }
            runCatching { recorder.release() }
        }
    }

    private fun process(input: AudioRecord, output: AudioTrack, session: Int, dsp: ViperDsp) {
        val pcm = ShortArray(BLOCK)
        val zero = ShortArray(BLOCK)
        var audible = false
        var lastChecked = 0L
        val gate = ViperSignalGate(SystemClock.elapsedRealtime())
        status("等待播放器提供可处理的音频…")
        while (!closed) {
            val start = SystemClock.elapsedRealtime()
            var filled = 0
            while (!closed && filled < BLOCK) {
                check(SystemClock.elapsedRealtime() - start < 1000L) { "未收到播放器音频，已保留原声" }
                val n = input.read(pcm, filled, BLOCK - filled, AudioRecord.READ_NON_BLOCKING)
                check(n >= 0)
                if (n == 0) Thread.sleep(3) else filled += n
            }
            if (closed) break
            next.getAndSet(null)?.let(dsp::configure)
            val now = SystemClock.elapsedRealtime()
            heartbeat = now
            if (activeRoute >= 0 && now - lastChecked >= 100) {
                check(assertRoute(output) == activeRoute && validMute()) { "播放器或输出设备已改变，已恢复原声" }
                lastChecked = now
            }
            when (gate.observe(pcm, BLOCK, now)) {
                ViperSignalGate.Action.ENGAGE -> {
                    // Warm up using zeros. A connected headset alone is insufficient:
                    // Android may still have routed media to the phone speaker.
                    check(output.setVolume(0f) == AudioTrack.SUCCESS)
                    output.play()
                    write(output, zero)
                    while (!closed && output.routedDevice == null && SystemClock.elapsedRealtime() - now < 300L) {
                        Thread.sleep(5)
                        write(output, zero)
                    }
                    if (closed) return
                    engage(session, output, assertRoute(output))
                }
                ViperSignalGate.Action.PLAY -> {
                    dsp.process(pcm, BLOCK)
                    if (!audible) {
                        unmuteOutput(output)
                        audible = true
                        status("蝰蛇音效运行中 · 48 kHz 立体声")
                    }
                    write(output, pcm)
                }
                ViperSignalGate.Action.RESTORE -> {
                    main.removeCallbacks(watchdog)
                    restore()
                    audible = false
                    status("等待继续播放，已恢复原声")
                }
                ViperSignalGate.Action.BLOCKED -> error("播放器未提供可处理的音频，已恢复原声")
                ViperSignalGate.Action.IDLE -> error("播放暂停时间较长，音效已停止")
                ViperSignalGate.Action.WAIT -> if (activeRoute >= 0) write(output, zero)
            }
        }
    }

    private companion object {
        const val RATE = 48_000
        const val BLOCK = RATE / 100 * 2 // 10 ms interleaved stereo samples
        const val PCM = AudioFormat.ENCODING_PCM_16BIT
    }
}
