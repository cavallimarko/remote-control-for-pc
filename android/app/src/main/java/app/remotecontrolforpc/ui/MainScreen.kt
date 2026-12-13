package app.remotecontrolforpc.ui

import android.content.Context
import android.net.wifi.WifiManager
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.remotecontrolforpc.Session
import app.remotecontrolforpc.Graph
import app.remotecontrolforpc.input.KeyboardController
import app.remotecontrolforpc.input.Keys

private enum class Tab(val label: String, val glyph: String) {
    Pad("Pad", "◉"), Keys("Keys", "⌨"), Media("Media", "▶"), Settings("Settings", "⚙")
}

@Composable
fun MainScreen(graph: Graph, session: Session) {
    val client = session.input
    val pcName = session.name
    val settings by graph.settings.settings.collectAsStateWithLifecycle()
    val latency by session.latencyMs.collectAsStateWithLifecycle()
    val note by session.note.collectAsStateWithLifecycle()
    var tab by remember { mutableIntStateOf(0) }
    val keyboard = remember(client) { KeyboardController(client) }
    val context = LocalContext.current
    val view = LocalView.current

    // While connected: keep the screen on and Wi-Fi in low-latency mode (power saving adds 100 ms+ spikes).
    DisposableEffect(Unit) {
        view.keepScreenOn = true
        val lock = lowLatencyWifiLock(context)?.also { runCatching { it.acquire() } }
        onDispose {
            view.keepScreenOn = false
            runCatching { if (lock?.isHeld == true) lock.release() }
        }
    }

    Scaffold(
        containerColor = androidx.compose.material3.MaterialTheme.colorScheme.background,
        topBar = {
            Row(
                Modifier.statusBarsPadding().fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(pcName, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f, fill = false))
                Spacer(Modifier.width(10.dp))
                Box(Modifier.size(9.dp).clip(CircleShape).background(latencyColor(latency)))
                Spacer(Modifier.width(6.dp))
                Text(
                    listOfNotNull(if (latency >= 0) "$latency ms" else if (session.bluetooth) null else "…", note.ifEmpty { null }).joinToString(" · "),
                    color = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.weight(1f))
                // Always reachable, on every tab: the Windows sign-in screen can't be clicked, so Enter has to be one tap away.
                Button(onClick = { client.combo(listOf(Keys.Enter)) }) { Text("⏎ Enter") }
                TextButton(onClick = session.disconnect) { Text("Disconnect") }
            }
        },
        bottomBar = {
            NavigationBar {
                Tab.entries.forEachIndexed { i, t ->
                    NavigationBarItem(selected = tab == i, onClick = { tab = i }, icon = { Text(t.glyph) }, label = { Text(t.label) })
                }
            }
        },
    ) { padding ->
        Box(Modifier.padding(padding).padding(horizontal = 12.dp).fillMaxSize()) {
            when (Tab.entries[tab]) {
                Tab.Pad -> TouchPad(client, settings, Modifier.fillMaxSize().padding(bottom = 8.dp))
                Tab.Keys -> KeysScreen(client, keyboard, settings)
                Tab.Media -> MediaScreen(client, keyboard)
                Tab.Settings -> SettingsScreen(graph, session)
            }
        }
    }
}

private fun latencyColor(ms: Int): Color = when {
    ms < 0 -> Color.Gray
    ms < 30 -> Good
    ms < 80 -> Warn
    else -> Bad
}

private fun lowLatencyWifiLock(context: Context): WifiManager.WifiLock? {
    val wifi = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager ?: return null
    val mode = if (Build.VERSION.SDK_INT >= 29) WifiManager.WIFI_MODE_FULL_LOW_LATENCY else WifiManager.WIFI_MODE_FULL_HIGH_PERF
    return wifi.createWifiLock(mode, "remotecontrolforpc").apply { setReferenceCounted(false) }
}
