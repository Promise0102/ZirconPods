/*
 * SPDX-License-Identifier: GPL-3.0-only
 * Portions adapted from Equalizer314 (bearinmindcat and contributors),
 * SessionEffectManager.createSessionDp/applySessionEq and DynamicsProcessingManager.
 * Upstream revision 90dd51a8f3e1333b7ffcfedba4e167ab3f250034.
 * Modified for ZirconPods: ten control points, headroom, bounded fallbacks,
 * normal priority, parameter readback and optional compatibility compressor.
 * Full attribution and license: android/third_party/Equalizer314/.
 */
package local.roselink.lite

import android.media.audiofx.AudioEffect
import android.media.audiofx.DynamicsProcessing
import kotlin.math.abs

internal class PhoneEqEffect private constructor(private val dp: DynamicsProcessing, val bands: Int) {
    fun controlled(): Boolean = dp.hasControl() && dp.enabled
    fun apply(gains: IntArray, dynamics: Int = 0) {
        val plan = PhoneEqCurve.prepare(gains, bands)
        check(dp.hasControl()) { "其他音效应用持有控制权" }
        // Adapted initialization order: limiter -> EQ -> input gain -> enable.
        val limiter = DynamicsProcessing.Limiter(true, true, 0, 1f, 60f, 10f, -1f, 0f)
        for (channel in 0..1) {
            dp.setLimiterByChannelIndex(channel, limiter)
            if (dynamics > 0) {
                val amount = dynamics.coerceIn(0, 100) / 100f
                val mbc = DynamicsProcessing.Mbc(true, true, 1)
                mbc.setBand(0, DynamicsProcessing.MbcBand(true, 20000f, 12f, 135f,
                    1f + 2.5f * amount, -9f - 9f * amount, 5f, -90f, 1f, 0f, 2f * amount))
                dp.setMbcByChannelIndex(channel, mbc)
            }
            val eq = DynamicsProcessing.Eq(true, true, bands)
            for (band in 0 until bands)
                eq.setBand(band, DynamicsProcessing.EqBand(true, plan.cutoff(band), plan.gain(band)))
            dp.setPreEqByChannelIndex(channel, eq)
            dp.setInputGainbyChannel(channel, plan.headroom())
        }
        check(dp.setEnabled(true) == AudioEffect.SUCCESS && dp.enabled) { "系统未启用音效" }
        // Accepted parameters are evidence of configuration, not proof that every playback route uses it.
        for (channel in 0..1) {
            if (dynamics > 0) {
                val mbc = dp.getMbcByChannelIndex(channel)
                check(mbc.isEnabled && abs(mbc.getBand(0).ratio - (1f + .025f * dynamics)) < .05f) {
                    "系统没有接受动态压缩参数"
                }
            }
            val actual = dp.getPreEqByChannelIndex(channel)
            check(actual.bandCount == bands && actual.isEnabled) { "系统返回的EQ结构不一致" }
            for (band in 0 until bands) {
                val returned = actual.getBand(band)
                check(abs(returned.gain - plan.gain(band)) <= .15f) { "系统未接受第${band + 1}段增益" }
                check(abs(returned.cutoffFrequency - plan.cutoff(band)) <= maxOf(2f, returned.cutoffFrequency * .01f)) { "系统改变了频段映射" }
            }
        }
    }
    fun release() { runCatching { dp.release() } }
    companion object {
        fun create(session: Int, gains: IntArray, dynamics: Int = 0): PhoneEqEffect {
            var failure: Exception? = null
            for (count in intArrayOf(64, 32, 10)) {
                var fx: DynamicsProcessing? = null
                try {
                    val config = DynamicsProcessing.Config.Builder(
                        DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION,
                        2, true, count, dynamics > 0, if (dynamics > 0) 1 else 0, false, 0, true
                    ).setPreferredFrameDuration(40f).build()
                    fx = DynamicsProcessing(0, session, config)
                    val effect = PhoneEqEffect(fx, count)
                    effect.apply(gains, dynamics)
                    return effect
                } catch (error: Exception) { failure = error; runCatching { fx?.release() } }
            }
            throw IllegalStateException("系统拒绝音效：${failure?.message ?: "未知错误"}", failure)
        }
    }
}
