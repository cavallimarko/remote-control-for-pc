package app.remotecontrolforpc.ui

import android.bluetooth.BluetoothAdapter
import android.content.Intent
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.remotecontrolforpc.Graph
import app.remotecontrolforpc.bluetooth.BtState

/** Bluetooth mode: the phone acts as a Bluetooth mouse and keyboard, with nothing to install on the PC. */
@Composable
fun BluetoothScreen(graph: Graph, onBack: () -> Unit) {
    val bt = graph.bluetooth
    val state by bt.state.collectAsStateWithLifecycle()
    val context = LocalContext.current

    val permissions = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)
        arrayOf(android.Manifest.permission.BLUETOOTH_CONNECT, android.Manifest.permission.BLUETOOTH_ADVERTISE)
    else emptyArray()
    val askPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        bt.refresh()
        bt.start()
    }

    LaunchedEffect(Unit) { bt.refresh(); if (bt.state.value is BtState.Idle) bt.start() }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.safeDrawingPadding().padding(horizontal = 20.dp, vertical = 16.dp)) {
            Text("Bluetooth mouse", fontSize = 28.sp, fontWeight = FontWeight.Light)
            Spacer(Modifier.height(12.dp))

            when (val s = state) {
                is BtState.Unsupported -> Text(s.reason, color = MaterialTheme.colorScheme.error)
                BtState.NeedsPermission -> {
                    Text("Allow Bluetooth access so this phone can act as a mouse and keyboard.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(12.dp))
                    Button(onClick = { askPermission.launch(permissions) }, Modifier.fillMaxWidth().height(52.dp)) { Text("Allow") }
                }
                BtState.Idle, BtState.Starting -> Text("Getting Bluetooth ready…", color = MaterialTheme.colorScheme.onSurfaceVariant)
                is BtState.Connecting -> Text("Connecting to ${s.name}…", color = MaterialTheme.colorScheme.onSurfaceVariant)
                is BtState.Connected -> Text("Connected to ${s.name}")
                is BtState.Ready -> {
                    Steps()
                    Spacer(Modifier.height(12.dp))
                    OutlinedButton(
                        onClick = {
                            val intent = Intent(BluetoothAdapter.ACTION_REQUEST_DISCOVERABLE).putExtra(BluetoothAdapter.EXTRA_DISCOVERABLE_DURATION, 120)
                            runCatching { context.startActivity(intent) }
                        },
                        Modifier.fillMaxWidth().height(52.dp),
                    ) { Text("Make this phone visible for 2 minutes") }
                    Spacer(Modifier.height(16.dp))
                    Text("Paired computers", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(8.dp))
                    if (s.pcs.isEmpty()) Text("None yet. Pair from the PC first, then it appears here.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(s.pcs, key = { it.address }) { pc ->
                            Card(
                                Modifier.fillMaxWidth().clickable { bt.connect(pc) },
                                shape = RoundedCornerShape(14.dp),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            ) {
                                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Text(pc.name, fontWeight = FontWeight.SemiBold, fontSize = 17.sp)
                                }
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.weight(1f))
            Text(
                "Limits: typed text works for US-layout letters, digits and punctuation only, and the pointer uses Windows' normal mouse acceleration. " +
                    "Wi-Fi mode has neither limit.",
                color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp,
            )
            Spacer(Modifier.height(12.dp))
            OutlinedButton(onClick = onBack, Modifier.fillMaxWidth()) { Text("Back to Wi-Fi") }
        }
    }
}

@Composable
private fun Steps() {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("1. Tap “Make this phone visible” below.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text("2. On the PC: Settings, Bluetooth & devices, Add device, Bluetooth, and choose this phone.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text("3. Confirm the code on both screens, then tap your PC in the list.", color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
