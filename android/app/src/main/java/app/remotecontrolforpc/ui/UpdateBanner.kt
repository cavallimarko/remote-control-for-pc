package app.remotecontrolforpc.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.remotecontrolforpc.Graph
import app.remotecontrolforpc.update.UpdateState
import kotlinx.coroutines.launch

/** Shows an available update with an Install button. With [alwaysShow] (Settings) it also shows the version and a manual check. */
@Composable
fun UpdateBanner(graph: Graph, alwaysShow: Boolean) {
    val updater = graph.updater
    val state by updater.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val actionable = state is UpdateState.Available || state is UpdateState.Downloading || state is UpdateState.Installing
    if (!alwaysShow && !actionable) return

    Card(
        Modifier.fillMaxWidth().padding(bottom = 12.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            when (val s = state) {
                is UpdateState.Available -> {
                    Text("Update available: ${s.release.tag}")
                    TextButton(onClick = { scope.launch { updater.install(s.release) } }) { Text("Download and install") }
                }
                is UpdateState.Downloading -> Text("Downloading ${s.release.tag}…")
                is UpdateState.Installing -> {
                    Text(if (s.needsPermission) "Allow installs from this app in the settings that just opened, then come back and tap Install again." else "Confirm the install in Android's dialog.")
                    TextButton(onClick = { scope.launch { updater.install(s.release) } }) { Text("Install") }
                }
                is UpdateState.Failed -> Text(s.message, color = MaterialTheme.colorScheme.error)
                UpdateState.Checking -> Text("Checking for updates…")
                UpdateState.UpToDate -> Text("You have the latest version (${updater.currentVersion}).")
                UpdateState.Idle -> Text("Version ${updater.currentVersion}")
            }
            if (alwaysShow && !actionable) {
                Row { OutlinedButton(onClick = { scope.launch { updater.check() } }) { Text("Check for updates") } }
            }
        }
    }
}
