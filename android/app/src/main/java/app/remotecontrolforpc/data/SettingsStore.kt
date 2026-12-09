package app.remotecontrolforpc.data

import android.content.Context
import app.remotecontrolforpc.input.PadSettings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Touchpad preferences. Not secret, so plain SharedPreferences. */
class SettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences("pad", Context.MODE_PRIVATE)
    private val _settings = MutableStateFlow(read())
    val settings: StateFlow<PadSettings> = _settings

    fun update(change: (PadSettings) -> PadSettings) {
        val next = change(_settings.value)
        _settings.value = next
        prefs.edit()
            .putFloat("sensitivity", next.sensitivity)
            .putFloat("acceleration", next.acceleration)
            .putFloat("scrollSpeed", next.scrollSpeed)
            .putBoolean("natural", next.naturalScroll)
            .putBoolean("tap", next.tapToClick)
            .putBoolean("buttons", next.showButtons)
            .putBoolean("haptics", next.haptics)
            .putBoolean("edge", next.edgeScroll)
            .apply()
    }

    private fun read(): PadSettings {
        val d = PadSettings()
        return PadSettings(
            sensitivity = prefs.getFloat("sensitivity", d.sensitivity),
            acceleration = prefs.getFloat("acceleration", d.acceleration),
            scrollSpeed = prefs.getFloat("scrollSpeed", d.scrollSpeed),
            naturalScroll = prefs.getBoolean("natural", d.naturalScroll),
            tapToClick = prefs.getBoolean("tap", d.tapToClick),
            showButtons = prefs.getBoolean("buttons", d.showButtons),
            haptics = prefs.getBoolean("haptics", d.haptics),
            edgeScroll = prefs.getBoolean("edge", d.edgeScroll),
        )
    }
}
