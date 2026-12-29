package local.roselink.lite

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.*

internal data class EqPreset(val id: String, val name: String, val gains: List<Int>)

/** Phone-local user presets. Saving never sends a command to the earphones. */
internal class CustomEqPresets(context: Context) {
    private val profile = AudioProfiles(context)
    private val prefs = profile.presets
    val profileAddress get() = profile.address
    fun load(): List<EqPreset> = PresetCore.decode(prefs.getString("presets", null))
        .map { EqPreset(it.id, it.name, it.gains.toList()) }
    fun favorites(): Set<String> = prefs.getStringSet(FAVORITES, emptySet()).orEmpty().toSet()
    fun favoriteOnly(): Boolean = prefs.getBoolean("favorites_only", false)
    fun setFavoriteOnly(only: Boolean): Boolean =
        profile.isCurrent() && prefs.edit().putBoolean("favorites_only", only).commit()
    fun setFavorite(key: String, favorite: Boolean): Boolean {
        if (!profile.isCurrent()) return false
        val keys = PresetCore.toggle(favorites().toTypedArray(), key, favorite)
        return prefs.edit().putStringSet(FAVORITES, keys.toSet()).commit()
    }
    fun observe(listener: SharedPreferences.OnSharedPreferenceChangeListener) = prefs.registerOnSharedPreferenceChangeListener(listener)
    fun unobserve(listener: SharedPreferences.OnSharedPreferenceChangeListener) = prefs.unregisterOnSharedPreferenceChangeListener(listener)
    fun save(presets: List<EqPreset>, favoriteKeys: Set<String>? = null): Boolean {
        if (!profile.isCurrent()) return false
        val rows = presets.map { PresetCore.Row(it.id, it.name, it.gains.toIntArray()) }
        val snapshot = try {
            PresetCore.encode(rows.toTypedArray(), (favoriteKeys ?: favorites()).toTypedArray())
        } catch (_: IllegalArgumentException) {
            return false
        }
        return prefs.edit().putString("presets", snapshot.json)
            .putStringSet(FAVORITES, snapshot.favorites.toSet()).commit()
    }
    companion object { const val FAVORITES = "favorite_eq_ids" }
}

/** Observe by stable preset identity, so rename/edit, folds and multiple app windows stay consistent. */
@Composable
internal fun rememberEqFavorites(store: CustomEqPresets): Set<String> {
    var keys by remember(store) { mutableStateOf(store.favorites()) }
    DisposableEffect(store) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == CustomEqPresets.FAVORITES) keys = store.favorites()
        }
        store.observe(listener)
        onDispose { store.unobserve(listener) }
    }
    return keys
}

internal data class EqLibraryPreset(val key: String, val name: String, val gains: List<Int>,
    val localId: String? = null, val styleIndex: Int = -1)

internal fun eqLibraryPresets(local: List<EqPreset>, styles: List<EqStyleEntry>): List<EqLibraryPreset> =
    local.map { EqLibraryPreset("local:${it.id}", it.name, it.gains, localId = it.id) } +
    styles.mapIndexed { index, style -> EqLibraryPreset(style.key, "风格 · ${style.curve.name}", style.curve.gains.toList(), styleIndex = index) }

internal fun orderedEqPresets(presets: List<EqLibraryPreset>, favorites: Set<String>, onlyFavorites: Boolean = false): List<EqLibraryPreset> {
    val keys = Array(presets.size) { presets[it].key }
    return PresetCore.visible(keys, favorites.toTypedArray(), onlyFavorites).map { presets[it] }
}
