package app.remotecontrolforpc.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.remotecontrolforpc.input.Keys
import app.remotecontrolforpc.input.KeyboardController
import app.remotecontrolforpc.input.PcInput
import app.remotecontrolforpc.protocol.MediaKey

@Composable
fun MediaScreen(client: PcInput, kb: KeyboardController) {
    Column(Modifier.verticalScroll(rememberScrollState()).padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Heading("Media")
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Big("⏮", Modifier.weight(1f)) { client.media(MediaKey.Previous) }
            Big("⏯", Modifier.weight(1f)) { client.media(MediaKey.PlayPause) }
            Big("⏭", Modifier.weight(1f)) { client.media(MediaKey.Next) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Big("🔉", Modifier.weight(1f)) { client.media(MediaKey.VolumeDown) }
            Big("🔇", Modifier.weight(1f)) { client.media(MediaKey.Mute) }
            Big("🔊", Modifier.weight(1f)) { client.media(MediaKey.VolumeUp) }
        }

        Heading("Presentation")
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Big("◀ Prev", Modifier.weight(1f), small = true) { kb.press(Keys.PageUp) }
            Big("Black", Modifier.weight(1f), small = true) { kb.chord(Keys.letter('b')!!) }
            Big("Next ▶", Modifier.weight(1f), small = true) { kb.press(Keys.PageDown) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Big("Start (F5)", Modifier.weight(1f), small = true) { kb.press(Keys.f(5)) }
            Big("Exit (Esc)", Modifier.weight(1f), small = true) { kb.press(Keys.Esc) }
        }
    }
}

@Composable
private fun Heading(text: String) =
    Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp))

@Composable
private fun Big(label: String, modifier: Modifier, small: Boolean = false, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        modifier.height(if (small) 64.dp else 88.dp).fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.surfaceVariant, contentColor = MaterialTheme.colorScheme.onSurface),
    ) { Text(label, fontSize = if (small) 16.sp else 28.sp, fontWeight = FontWeight.Medium) }
}
