// SPDX-License-Identifier: GPL-3.0-only
package local.roselink.lite

import android.content.Context
import android.content.SharedPreferences

/**
 * Bind for the lifetime of one editor or engine. Keep imported curves and
 * favorite IDs in their original files when upgrading. The DeviceStore remembers
 * which address owns those files. Never copy them to a second pair of earbuds.
 */
internal class AudioProfiles(context: Context) {
    private val app = context.applicationContext
    private val scope = current(app)
    val address get() = scope.address
    val phone get() = file(AudioProfileScope.PHONE)
    val presets get() = file(AudioProfileScope.PRESETS)
    val sound get() = file(AudioProfileScope.SOUND)
    fun isCurrent() = scope.matches(current(app))

    private fun file(name: String): SharedPreferences =
        app.getSharedPreferences(scope.file(name), Context.MODE_PRIVATE)

    companion object {
        private const val META = "rosepods_audio_profiles"
        private const val RETIRED = "legacy_retired"
        private fun current(app: Context) = AudioProfileScope(
            DeviceStore.activeAddress(app), DeviceStore.legacyAddress(app),
            app.getSharedPreferences(META, Context.MODE_PRIVATE).getBoolean(RETIRED, false)
        )

        /** Called after switching away. No Bluetooth unpair, no file-system access. */
        @JvmStatic fun forget(context: Context, address: String) {
            val target = AudioProfileScope.normalize(address)
            if (target.isEmpty()) return
            val app = context.applicationContext
            val legacy = DeviceStore.legacyAddress(app)
            val names = listOf(AudioProfileScope.PHONE, AudioProfileScope.PRESETS, AudioProfileScope.SOUND)
            if (target.equals(legacy, ignoreCase = true)) {
                // Retire before clearing, so even a later re-add starts a fresh
                // profile and can never remount a forgotten editor's old files.
                app.getSharedPreferences(META, Context.MODE_PRIVATE).edit().putBoolean(RETIRED, true).apply()
                for (name in names) app.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear().apply()
            }
            val scoped = AudioProfileScope(target, legacy, true)
            for (name in names) {
                app.getSharedPreferences(scoped.file(name), Context.MODE_PRIVATE).edit().clear().apply()
            }
        }
    }
}
