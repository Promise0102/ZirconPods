// SPDX-License-Identifier: GPL-3.0-only
package local.roselink.lite

import android.content.BroadcastReceiver
import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRouting
import android.media.AudioTrack
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.os.Build
import android.os.CancellationSignal
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicReference

/** The decoder supplies native-order PCM. The DSP consumes complete interleaved L/R pairs. */
internal object ViperPcm {
    fun convert(data: ByteBuffer, channels: Int, encoding: Int, stereo: ShortArray): Int {
        require(channels in 1..2 && stereo.size >= 2)
        val bytes = when (encoding) {
            AudioFormat.ENCODING_PCM_8BIT -> 1
            AudioFormat.ENCODING_PCM_16BIT, AudioFormat.ENCODING_DEFAULT -> 2
            AudioFormat.ENCODING_PCM_24BIT_PACKED -> 3
            AudioFormat.ENCODING_PCM_FLOAT, AudioFormat.ENCODING_PCM_32BIT -> 4
            else -> throw IllegalArgumentException("解码器输出的 PCM 编码不受支持")
        }
        require(data.remaining() % (channels * bytes) == 0) { "音频数据不完整" }
        val frames = minOf(stereo.size / 2, data.remaining() / (channels * bytes))
        for (i in 0 until frames) {
            stereo[i * 2] = sample(data, encoding)
            stereo[i * 2 + 1] = if (channels == 1) stereo[i * 2] else sample(data, encoding)
        }
        return frames * 2
    }

    private fun sample(data: ByteBuffer, encoding: Int): Short = when (encoding) {
        AudioFormat.ENCODING_PCM_FLOAT -> (data.float * 32768f).toInt().coerceIn(-32768, 32767).toShort()
        AudioFormat.ENCODING_PCM_8BIT -> (((data.get().toInt() and 255) - 128) shl 8).toShort()
        AudioFormat.ENCODING_PCM_24BIT_PACKED -> { data.get(); data.short }
        AudioFormat.ENCODING_PCM_32BIT -> (data.int shr 16).toShort()
        else -> data.short
    }
}

/** Single-use, local document playback. Only the audio worker owns the decoder and native DSP. */
internal class ViperPlayer(
    private val context: Context,
    private val onStatus: (String) -> Unit,
    private val onFinished: (String) -> Unit
) : AutoCloseable {
    private val main = Handler(Looper.getMainLooper())
    private val audio = context.getSystemService(AudioManager::class.java)
    private val attrs = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
        .apply { if (Build.VERSION.SDK_INT >= 29) setAllowedCapturePolicy(AudioAttributes.ALLOW_CAPTURE_BY_NONE) }
        .build()
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
        .setAudioAttributes(attrs).setWillPauseWhenDucked(true)
        .setOnAudioFocusChangeListener({ change ->
            if (change < 0) stop("其他应用正在使用音频，试听已停止")
        }, main).build()
    private val noisy = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) stop("耳机已断开，试听已停止")
        }
    }
    private val cancel = CancellationSignal()
    private val stopped = AtomicReference<String?>()
    @Volatile private var closed = false
    @Volatile private var params = IntArray(7)
    @Volatile private var output: AudioTrack? = null
    private var worker: Thread? = null
    private class End(val reason: String) : Exception()

    fun configure(levels: IntArray) {
        if (!closed && levels.size == 7 && levels.all { it in 0..100 }) params = levels.clone()
    }

    fun start(uri: Uri, levels: IntArray) {
        check(!closed && worker == null)
        configure(levels)
        worker = Thread({
            val message = try {
                play(uri)
                "试听播放完毕"
            } catch (end: End) {
                end.reason
            } catch (_: SecurityException) {
                "无法读取音频，请重新选择文件"
            } catch (_: Exception) {
                "无法播放，请使用本机可解码的音乐文件"
            }
            main.post { if (!closed) onFinished(stopped.get() ?: message) }
        }, "ZirconPods-ViperPlayer").also { it.isDaemon = true }
        worker!!.start()
    }

    private fun stop(reason: String) {
        if (stopped.compareAndSet(null, reason)) {
            runCatching { output?.setVolume(0f) }
            worker?.interrupt()
            cancel.cancel()
        }
    }

    override fun close() {
        closed = true
        stop("试听已停止")
    }

    private fun checkPlaying() {
        stopped.get()?.let { throw End(it) }
    }

    private fun play(uri: Uri) {
        if (uri.scheme != ContentResolver.SCHEME_CONTENT) throw End("请从系统文件选择器打开本地音频")
        val source = MediaExtractor()
        var hasFocus = false
        var registered = false
        var sink: Sink? = null
        try {
            // Do not pass a URI string to the extractor. Only the selected file descriptor is read.
            context.contentResolver.openAssetFileDescriptor(uri, "r", cancel)?.use { source.setDataSource(it) }
                ?: throw End("音频文件不可用，请重新选择")
            val index = (0 until source.trackCount).firstOrNull {
                source.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: throw End("文件中没有音轨")
            val input = source.getTrackFormat(index)
            source.selectTrack(index)
            checkPlaying()
            val filter = IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY)
            if (Build.VERSION.SDK_INT >= 33) context.registerReceiver(noisy, filter, Context.RECEIVER_NOT_EXPORTED)
            else context.registerReceiver(noisy, filter)
            registered = true
            checkPlaying()
            hasFocus = audio.requestAudioFocus(focus) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
            if (!hasFocus) throw End("未获得音频焦点，请稍后再试")
            decode(source, input) { buffer, format ->
                checkPlaying()
                val rate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                if (rate !in 8000..192000) throw End("不支持此采样率，请选择 8～192 kHz 的音频")
                val channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                if (channels !in 1..2) throw End("请选择单声道或立体声音频")
                val encoding = if (format.containsKey(MediaFormat.KEY_PCM_ENCODING))
                    format.getInteger(MediaFormat.KEY_PCM_ENCODING) else AudioFormat.ENCODING_PCM_16BIT
                val current = sink ?: Sink(rate).also { sink = it; it.open() }
                if (current.rate != rate) throw End("不支持中途切换采样率")
                current.consume(buffer.order(ByteOrder.nativeOrder()), channels, encoding)
            }
            sink?.drain() ?: throw End("未解码到有效音频")
        } finally {
            sink?.close()
            if (hasFocus) runCatching { audio.abandonAudioFocusRequest(focus) }
            if (registered) runCatching { context.unregisterReceiver(noisy) }
            source.release()
        }
    }

    private fun decode(source: MediaExtractor, format: MediaFormat, consume: (ByteBuffer, MediaFormat) -> Unit) {
        val mime = format.getString(MediaFormat.KEY_MIME) ?: throw End("未识别音频格式")
        if (mime == "audio/raw") {
            // WAV extractors already produce PCM. Some phones have no decoder for audio/raw.
            val data = ByteBuffer.allocateDirect(512 * 1024)
            while (true) {
                checkPlaying()
                data.clear()
                val bytes = source.readSampleData(data, 0)
                if (bytes < 0) break
                data.position(0).limit(bytes)
                if (bytes > 0) consume(data, format)
                if (!source.advance()) break
            }
            return
        }
        val codec = MediaCodec.createDecoderByType(mime)
        try {
            codec.configure(format, null, null, 0)
            codec.start()
            val info = MediaCodec.BufferInfo()
            var finished = false
            var decoded: MediaFormat? = null
            var progress = SystemClock.elapsedRealtime()
            while (true) {
                checkPlaying()
                if (!finished) {
                    val id = codec.dequeueInputBuffer(1_000)
                    if (id >= 0) {
                        val buffer = checkNotNull(codec.getInputBuffer(id))
                        buffer.clear()
                        val bytes = source.readSampleData(buffer, 0)
                        if (bytes < 0) {
                            codec.queueInputBuffer(id, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            finished = true
                        } else {
                            val flags = source.sampleFlags
                            if (flags and MediaExtractor.SAMPLE_FLAG_ENCRYPTED != 0) throw End("不支持加密音频")
                            val partial = flags and MediaExtractor.SAMPLE_FLAG_PARTIAL_FRAME != 0
                            codec.queueInputBuffer(id, 0, bytes, source.sampleTime,
                                if (partial) MediaCodec.BUFFER_FLAG_PARTIAL_FRAME else 0)
                            source.advance()
                        }
                    }
                }
                val out = codec.dequeueOutputBuffer(info, 5_000)
                if (out == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) decoded = codec.outputFormat
                if (out >= 0) {
                    try {
                        if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                            val data = checkNotNull(codec.getOutputBuffer(out))
                            data.limit(info.offset + info.size).position(info.offset)
                            consume(data, decoded ?: codec.outputFormat.also { decoded = it })
                            progress = SystemClock.elapsedRealtime()
                        }
                    } finally { codec.releaseOutputBuffer(out, false) }
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                }
                if (SystemClock.elapsedRealtime() - progress > 12_000) throw End("解码超时，请更换文件")
            }
        } finally {
            runCatching { codec.stop() }
            codec.release()
        }
    }

    private fun AudioDeviceInfo.isHeadphone() = type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
        type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES || type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
        type == AudioDeviceInfo.TYPE_USB_HEADSET || type == AudioDeviceInfo.TYPE_USB_DEVICE ||
        (Build.VERSION.SDK_INT >= 28 && type == AudioDeviceInfo.TYPE_HEARING_AID) ||
        (Build.VERSION.SDK_INT >= 31 && type == AudioDeviceInfo.TYPE_BLE_HEADSET)

    private inner class Sink(val rate: Int) : AutoCloseable {
        private val dsp = ViperDsp(rate)
        private val pcm = ShortArray(2048)
        private var applied: IntArray? = null
        private var frames = 0L
        private var track: AudioTrack? = null
        private val listener = AudioRouting.OnRoutingChangedListener { route ->
            if (route === output && route.routedDevice?.isHeadphone() != true)
                stop("耳机输出已切换，试听已停止")
        }

        fun open() {
            val stereo = AudioFormat.CHANNEL_OUT_STEREO
            val encoding = AudioFormat.ENCODING_PCM_16BIT
            val minimum = AudioTrack.getMinBufferSize(rate, stereo, encoding)
            if (minimum <= 0) throw End("手机不支持此采样率")
            val t = AudioTrack.Builder().setAudioAttributes(attrs)
                .setAudioFormat(AudioFormat.Builder().setEncoding(encoding).setSampleRate(rate)
                    .setChannelMask(stereo).build())
                .setTransferMode(AudioTrack.MODE_STREAM)
                .setBufferSizeInBytes(maxOf(minimum, rate / 16 * 4)).build()
            track = t
            output = t
            checkPlaying()
            check(t.state == AudioTrack.STATE_INITIALIZED)
            t.play()
            // Supply at least one full buffer so even a very short clip starts, and
            // validate the actual route while the only queued frames are silence.
            var padding = t.bufferSizeInFrames
            while (padding > 0) {
                val n = minOf(padding, pcm.size / 2)
                write(t, n * 2)
                padding -= n
            }
            val deadline = SystemClock.elapsedRealtime() + 1500
            while (t.routedDevice == null && SystemClock.elapsedRealtime() < deadline) {
                write(t, pcm.size)
                Thread.sleep(5)
            }
            t.addOnRoutingChangedListener(listener, main)
            if (t.routedDevice?.isHeadphone() != true) throw End("请将媒体输出切换到耳机后重试")
            checkPlaying()
            main.post { if (!closed && stopped.get() == null) onStatus("本地播放中 · ${rate} Hz · 立体声") }
        }

        fun consume(data: ByteBuffer, channels: Int, encoding: Int) {
            while (data.hasRemaining()) {
                checkPlaying()
                val count = try { ViperPcm.convert(data, channels, encoding, pcm) }
                    catch (bad: IllegalArgumentException) { throw End(bad.message ?: "无法读取音频") }
                val next = params
                if (applied !== next) { dsp.configure(next); applied = next }
                dsp.process(pcm, count)
                write(checkNotNull(track), count)
            }
        }

        private fun write(t: AudioTrack, count: Int) {
            var offset = 0
            var progress = SystemClock.elapsedRealtime()
            while (offset < count) {
                checkPlaying()
                val written = t.write(pcm, offset, count - offset, AudioTrack.WRITE_NON_BLOCKING)
                when {
                    written < 0 -> throw End("耳机音频输出中断")
                    written == 0 -> {
                        if (SystemClock.elapsedRealtime() - progress > 2500) throw End("等待耳机输出超时")
                        Thread.sleep(6)
                    }
                    else -> { offset += written; progress = SystemClock.elapsedRealtime() }
                }
            }
            frames += count / 2
        }

        fun drain() {
            val t = checkNotNull(track)
            val deadline = SystemClock.elapsedRealtime() + 2500
            while ((t.playbackHeadPosition.toLong() and 0xffffffffL) < frames && SystemClock.elapsedRealtime() < deadline) {
                checkPlaying()
                Thread.sleep(10)
            }
        }

        override fun close() {
            output = null
            track?.let { t ->
                runCatching { t.removeOnRoutingChangedListener(listener) }
                runCatching { t.pause(); t.flush() }
                runCatching { t.release() }
            }
            dsp.close()
        }
    }
}
