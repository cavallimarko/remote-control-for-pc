package app.remotecontrolforpc.input

import app.remotecontrolforpc.protocol.KeyStroke
import org.junit.Assert.assertEquals
import org.junit.Test

class KeyboardTest {
    private class FakeSink : InputSink {
        val calls = mutableListOf<String>()
        override fun combo(keys: List<KeyStroke>) {
            calls += "combo " + keys.joinToString("+") { "%X%s".format(it.code, if (it.virtual) "v" else "") }
        }
        override fun text(text: String) { calls += "text $text" }
    }

    private val sink = FakeSink()
    private val kb = KeyboardController(sink)

    // ---- TextMirror ----

    @Test fun `appending characters types them`() = assertEquals(TextEdit(0, "lo"), TextMirror.diff("hel", "hello"))

    @Test fun `deleting characters sends backspaces`() = assertEquals(TextEdit(2, ""), TextMirror.diff("hello", "hel"))

    @Test fun `autocorrect replaces only the changed tail`() = assertEquals(TextEdit(1, "ere"), TextMirror.diff("thr", "there"))

    @Test fun `no change is no edit`() = assertEquals(TextEdit(0, ""), TextMirror.diff("same", "same"))

    @Test fun `an emoji counts as one backspace`() {
        assertEquals(TextEdit(1, ""), TextMirror.diff("hi 😀", "hi "))
    }

    @Test fun `replacing one emoji with another does not split the pair`() {
        assertEquals(TextEdit(1, "😁"), TextMirror.diff("a😀", "a😁"))
    }

    // ---- KeyboardController ----

    @Test fun `plain text is sent as text`() {
        kb.type("hello")
        assertEquals(listOf("text hello"), sink.calls)
    }

    @Test fun `sticky ctrl turns the next letter into a shortcut and then clears`() {
        kb.tapMod(Mod.Ctrl)
        kb.type("c")
        kb.type("c")
        assertEquals(listOf("combo 1D+43v", "text c"), sink.calls)
    }

    @Test fun `shortcut letters use virtual keys so they follow the PC layout`() {
        kb.tapMod(Mod.Ctrl)
        kb.type("z")
        assertEquals(listOf("combo 1D+5Av"), sink.calls)       // VK_Z, not a scan code
    }

    @Test fun `locked modifier stays after use`() {
        kb.longPressMod(Mod.Ctrl)
        kb.type("a"); kb.type("v")
        assertEquals(listOf("combo 1D+41v", "combo 1D+56v"), sink.calls)
        assertEquals(ModState.Locked, kb.stateOf(Mod.Ctrl))
    }

    @Test fun `several modifiers combine`() {
        kb.tapMod(Mod.Ctrl); kb.tapMod(Mod.Shift)
        kb.press(Keys.Esc)
        assertEquals(listOf("combo 1D+2A+1"), sink.calls)
        assertEquals(emptyMap<Mod, ModState>(), kb.mods.value)
    }

    @Test fun `tapping a modifier twice turns it off`() {
        kb.tapMod(Mod.Alt); kb.tapMod(Mod.Alt)
        assertEquals(ModState.Off, kb.stateOf(Mod.Alt))
    }

    @Test fun `modifier then punctuation falls back to plain text`() {
        kb.tapMod(Mod.Ctrl)
        kb.type(".")
        assertEquals(listOf("text ."), sink.calls)
    }

    @Test fun `field edits send backspaces without modifiers then the new text`() {
        kb.tapMod(Mod.Ctrl)
        kb.apply(TextEdit(2, "x"))
        assertEquals(listOf("combo E", "combo E", "combo 1D+58v"), sink.calls)
    }

    @Test fun `a runaway backspace count is capped`() {
        kb.apply(TextEdit(10_000, ""))
        assertEquals(64, sink.calls.size)
    }

    @Test fun `chords ignore active modifiers`() {
        kb.tapMod(Mod.Shift)
        kb.chord(Keys.Alt, Keys.Tab)
        assertEquals(listOf("combo 38+F"), sink.calls)
    }

    @Test fun `function key scan codes`() {
        assertEquals(0x3B, Keys.f(1).code); assertEquals(0x44, Keys.f(10).code)
        assertEquals(0x57, Keys.f(11).code); assertEquals(0x58, Keys.f(12).code)
    }
}
