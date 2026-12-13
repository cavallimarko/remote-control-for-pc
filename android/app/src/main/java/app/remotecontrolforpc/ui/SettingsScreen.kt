package app.remotecontrolforpc.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.remotecontrolforpc.Graph
import app.remotecontrolforpc.Session
import app.remotecontrolforpc.input.PadSettings

@Composable
fun SettingsScreen(graph: Graph, session: Session) {
    val pcName = session.name
    val s by graph.settings.settings.collectAsStateWithLifecycle()
    val data by graph.data.collectAsStateWithLifecycle()
    fun update(change: (PadSettings) -> PadSettings) = graph.settings.update(change)

    Column(Modifier.verticalScroll(rememberScrollState()).padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Slide("Pointer speed", "%.1f×".format(s.sensitivity), s.sensitivity, 0.5f..3f) { v -> update { it.copy(sensitivity = v) } }
        Slide("Acceleration", "${(s.acceleration * 100).toInt()}%", s.acceleration, 0f..1f) { v -> update { it.copy(acceleration = v) } }
        Slide("Scroll speed", "%.1f×".format(s.scrollSpeed), s.scrollSpeed, 0.3f..3f) { v -> update { it.copy(scrollSpeed = v) } }
        Toggle("Natural scrolling", "Content follows your fingers", s.naturalScroll) { v -> update { it.copy(naturalScroll = v) } }
        Toggle("Tap to click", "One finger left, two right, three middle", s.tapToClick) { v -> update { it.copy(tapToClick = v) } }
        Toggle("Show mouse buttons", "Left and right buttons under the pad", s.showButtons) { v -> update { it.copy(showButtons = v) } }
        Toggle("Edge scrolling", "Drag one finger along the right edge of the pad", s.edgeScroll) { v -> update { it.copy(edgeScroll = v) } }
        Toggle("Haptic feedback", null, s.haptics) { v -> update { it.copy(haptics = v) } }

        UpdateBanner(graph, alwaysShow = true)

        val pc = if (session.bluetooth) null else data.pcs.firstOrNull { it.name == pcName }
        OutlinedButton(
            onClick = { if (pc != null) graph.forget(pc.fingerprint) else session.disconnect() },
            Modifier.fillMaxWidth().padding(top = 16.dp),
        ) { Text(if (session.bluetooth) "Disconnect from $pcName" else "Forget $pcName") }
    }
}

@Composable
private fun Slide(label: String, value: String, current: Float, range: ClosedFloatingPointRange<Float>, onChange: (Float) -> Unit) {
    Column {
        Row(Modifier.fillMaxWidth()) {
            Text(label, Modifier.weight(1f))
            Text(value, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Slider(current, onChange, valueRange = range)
    }
}

@Composable
private fun Toggle(label: String, hint: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(label)
            if (hint != null) Text(hint, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        }
        Switch(checked, onChange)
    }
}
