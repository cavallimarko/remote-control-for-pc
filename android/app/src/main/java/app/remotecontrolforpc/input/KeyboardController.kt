package app.remotecontrolforpc.input

import app.remotecontrolforpc.protocol.KeyStroke
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Where keyboard actions go. RemoteClient implements it; tests use a fake. */
interface InputSink {
    fun combo(keys: List<KeyStroke>)
    fun text(text: String)
}

enum class Mod(val key: KeyStroke) {
    Ctrl(Keys.Ctrl), Alt(Keys.Alt), Shift(Keys.Shift), Win(Keys.Win)
}

enum class ModState { Off, Sticky, Locked }

/**
 * Turns taps, typed text and modifier toggles into protocol actions. A sticky modifier applies to the next key only;
 * a locked one stays until tapped again.
 */
class KeyboardController(private val sink: InputSink) {
    private val _mods = MutableStateFlow<Map<Mod, ModState>>(emptyMap())
    val mods: StateFlow<Map<Mod, ModState>> = _mods

    fun stateOf(m: Mod): ModState = _mods.value[m] ?: ModState.Off

    fun tapMod(m: Mod) = setMod(m, if (stateOf(m) == ModState.Off) ModState.Sticky else ModState.Off)

    fun longPressMod(m: Mod) = setMod(m, if (stateOf(m) == ModState.Locked) ModState.Off else ModState.Locked)

    fun clearMods() { _mods.value = emptyMap() }

    private fun setMod(m: Mod, s: ModState) {
        _mods.value = if (s == ModState.Off) _mods.value - m else _mods.value + (m to s)
    }

    private fun activeMods(): List<KeyStroke> = Mod.entries.filter { stateOf(it) != ModState.Off }.map { it.key }

    private fun consumeSticky() {
        _mods.value = _mods.value.filterValues { it == ModState.Locked }
    }

    /** A single key press and release, with any active modifiers held around it. */
    fun press(key: KeyStroke) {
        sink.combo(activeMods() + key)
        consumeSticky()
    }

    /** Several keys as one chord, such as Alt+Tab or Win+D. Active modifiers are not added. */
    fun chord(vararg keys: KeyStroke) = sink.combo(keys.toList())

    /** Typed text. With a modifier active, the first letter or digit becomes a shortcut (Ctrl+C), the rest is typed. */
    fun type(text: String) {
        if (text.isEmpty()) return
        val mods = activeMods()
        if (mods.isEmpty()) { sink.text(text); return }

        val first = Keys.letter(text[0])
        if (first == null) { sink.text(text); return }
        sink.combo(mods + first)
        consumeSticky()
        if (text.length > 1) sink.text(text.substring(1))
    }

    /** Applies a diff from the phone's text field. Backspaces ignore modifiers and are capped to avoid floods. */
    fun apply(edit: TextEdit) {
        repeat(minOf(edit.backspaces, MAX_BACKSPACES)) { sink.combo(listOf(Keys.Backspace)) }
        type(edit.insert)
    }

    private companion object {
        const val MAX_BACKSPACES = 64
    }
}
