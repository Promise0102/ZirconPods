// SPDX-License-Identifier: GPL-3.0-only
package local.roselink.lite

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import local.roselink.lite.SoundProfile.*

/** Main-thread owner. Capture tokens, player identities and local URIs are never persisted. */
internal class SoundEngine(
    private val context: Context,
    private val state: PhoneEqState,
    private val update: () -> Unit
) : AutoCloseable {
    private val prefs = context.getSharedPreferences("sound_center", Context.MODE_PRIVATE)
    private var custom = profile(1, null)
    private var capture: ViperCapture? = null
    private var projection: MediaProjection? = null
    private var player: ViperPlayer? = null
    private var session = 0
    private var owner = ""
    private var generation = 0L

    init {
        val saved = prefs.getString("custom", null)?.split(",")?.map { it.toIntOrNull() ?: -1 }
        if (saved != null && saved.size == 7 && saved.all { it in 0..100 }) custom = saved.toIntArray()
        val selected = prefs.getInt("preset", 1).takeIf { it in 0..CUSTOM } ?: 1
        state.soundPreset = selected
        state.soundLevels = profile(selected, custom)
    }

    fun target(sessions: Map<Int, String>) {
        val candidate = sessions.entries.singleOrNull()
        val allowed = candidate != null && validSession(candidate.key, candidate.value, context.packageName, sessions.size)
        state.soundOwner = if (allowed) candidate!!.value else ""
        state.soundSession = if (allowed) candidate!!.key else 0
        if (state.soundRoute == CAPTURE && (session != state.soundSession || owner != state.soundOwner)) {
            stop("播放器会话已变化，已停止处理并恢复原声")
        }
    }

    fun select(preset: Int, values: IntArray? = null) {
        val levels = profile(preset, values ?: custom)
        if (preset == CUSTOM) custom = levels.clone()
        state.soundPreset = preset
        state.soundLevels = levels
        val editor = prefs.edit().putInt("preset", preset)
        if (preset == CUSTOM) editor.putString("custom", custom.joinToString(","))
        editor.apply()
        preview(levels)
    }

    // Slider previews update the audio worker only. Persistence, repainting the
    // notification and rebuilding platform effects all wait for touch release.
    fun preview(levels: IntArray) {
        capture?.configure(levels)
        player?.configure(levels)
    }

    fun start(intent: Intent) {
        val route = intent.getIntExtra(ROUTE, OFF)
        require(route in COMPAT..LOCAL)
        stop("")
        select(intent.getIntExtra(PRESET, state.soundPreset), intent.getIntArrayExtra(LEVELS))
        val token = generation
        val status: (String) -> Unit = { if (generation == token) { state.soundStatus = it; update() } }
        val finish: (String) -> Unit = { if (generation == token) { stop(it); update() } }
        state.soundRoute = route
        state.soundStatus = "正在准备音效…"
        when (route) {
            LOCAL -> {
                val uri = requireNotNull(intent.data)
                val p = ViperPlayer(context, status, finish)
                player = p
                p.start(uri, state.soundLevels.clone())
            }
            CAPTURE -> {
                check(Build.VERSION.SDK_INT >= 29)
                session = intent.getIntExtra(SESSION, 0)
                owner = intent.getStringExtra(OWNER).orEmpty()
                check(session > 0 && session == state.soundSession && owner == state.soundOwner) {
                    "播放器会话已变化，请重新选择"
                }
                @Suppress("DEPRECATION")
                val grant = requireNotNull(intent.getParcelableExtra<Intent>(GRANT))
                val manager = context.getSystemService(MediaProjectionManager::class.java)
                val project = checkNotNull(manager.getMediaProjection(Activity.RESULT_OK, grant)) { "系统未授权播放捕获" }
                projection = project
                project.registerCallback(object : MediaProjection.Callback() {
                    override fun onStop() = finish("系统已结束播放捕获，已恢复原声")
                }, Handler(Looper.getMainLooper()))
                val c = ViperCapture(context, project, status, finish)
                capture = c
                c.start(session, owner, state.soundLevels.clone())
            }
        }
    }

    fun stop(message: String) {
        generation++
        state.soundRoute = OFF
        state.soundStatus = message
        runCatching { capture?.close() }; capture = null
        runCatching { projection?.stop() }; projection = null
        runCatching { player?.close() }; player = null
        session = 0
        owner = ""
    }

    override fun close() = stop("")

    companion object {
        const val OPEN = "local.roselink.lite.OPEN_SOUND_CENTER"
        const val START = "local.roselink.lite.START_SOUND"
        const val NEXT = "local.roselink.lite.NEXT_SOUND"
        const val END = "local.roselink.lite.END_SOUND"
        const val ROUTE = "sound_route"
        const val PRESET = "sound_preset"
        const val LEVELS = "sound_levels"
        const val GRANT = "projection_grant"
        const val OWNER = "selected_player"
        const val SESSION = "selected_session"
    }
}
