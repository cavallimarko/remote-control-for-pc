package app.remotecontrolforpc.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.remotecontrolforpc.input.Keys
import app.remotecontrolforpc.input.KeyboardController
import app.remotecontrolforpc.input.Mod
import app.remotecontrolforpc.input.ModState
import app.remotecontrolforpc.input.PadSettings
import app.remotecontrolforpc.input.TextMirror
import app.remotecontrolforpc.input.PcInput
import app.remotecontrolforpc.protocol.KeyStroke

@Composable
fun KeysScreen(client: PcInput, kb: KeyboardController, settings: PadSettings) {
    val mods by kb.mods.collectAsStateWithLifecycle()
    var field by remember { mutableStateOf(TextFieldValue("")) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }

    Column(Modifier.fillMaxSize().imePadding(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        TouchPad(client, settings, Modifier.weight(1f).fillMaxWidth())

        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Key("Esc") { kb.press(Keys.Esc) }
            Key("Tab") { kb.press(Keys.Tab) }
            Mod.entries.forEach { m ->
                val s = mods[m] ?: ModState.Off
                Key(m.name + if (s == ModState.Locked) " 🔒" else "", selected = s != ModState.Off, onLong = { kb.longPressMod(m) }) { kb.tapMod(m) }
            }
            Key("←") { kb.press(Keys.Left) }
            Key("↑") { kb.press(Keys.Up) }
            Key("↓") { kb.press(Keys.Down) }
            Key("→") { kb.press(Keys.Right) }
            Key("Del") { kb.press(Keys.Delete) }
            Key("Home") { kb.press(Keys.Home) }
            Key("End") { kb.press(Keys.End) }
            Key("PgUp") { kb.press(Keys.PageUp) }
            Key("PgDn") { kb.press(Keys.PageDown) }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            fun ctrl(c: Char) = kb.chord(Keys.Ctrl, Keys.letter(c)!!)
            Key("Copy") { ctrl('c') }
            Key("Paste") { ctrl('v') }
            Key("Cut") { ctrl('x') }
            Key("Undo") { ctrl('z') }
            Key("Select all") { ctrl('a') }
            Key("Alt+Tab") { kb.chord(Keys.Alt, Keys.Tab) }
            Key("Win+D") { kb.chord(Keys.Win, Keys.letter('d')!!) }
            (1..12).forEach { n -> Key("F$n") { kb.press(Keys.f(n)) } }
        }

        // The phone's keyboard types into this field; every change is mirrored to the PC as Backspace and text.
        Box(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.surface).padding(horizontal = 14.dp, vertical = 12.dp),
        ) {
            if (field.text.isEmpty()) Text("Type here to send to the PC", color = MaterialTheme.colorScheme.onSurfaceVariant)
            BasicTextField(
                value = field,
                onValueChange = { next ->
                    kb.apply(TextMirror.diff(field.text, next.text))
                    // Keep the mirror short; a field that has grown long is reset between words, never mid-composition.
                    field = if (next.text.length > 200 && next.composition == null) TextFieldValue("", TextRange.Zero) else next
                },
                modifier = Modifier.fillMaxWidth().focusRequester(focus).onPreviewKeyEvent { e ->
                    // An empty field has nothing to diff, so hardware-style Backspace and Enter arrive as key events.
                    if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    when (e.key) {
                        Key.Backspace -> if (field.text.isEmpty()) { kb.press(Keys.Backspace); true } else false
                        Key.Enter, Key.NumPadEnter -> { kb.press(Keys.Enter); true }
                        else -> false
                    }
                },
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { kb.press(Keys.Enter) }),
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Key(label: String, selected: Boolean = false, onLong: (() -> Unit)? = null, onClick: () -> Unit) {
    val bg = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant
    val fg = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
    Box(
        Modifier
            .heightIn(min = 44.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(bg)
            .combinedClickable(onClick = onClick, onLongClick = onLong)
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center,
    ) { Text(label, color = fg) }
}
