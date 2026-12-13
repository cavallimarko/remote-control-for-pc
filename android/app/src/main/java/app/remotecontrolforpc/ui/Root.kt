package app.remotecontrolforpc.ui

import android.content.Context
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
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.remotecontrolforpc.bluetooth.BtState
import app.remotecontrolforpc.discovery.Discovery
import app.remotecontrolforpc.net.ConnectionState
import app.remotecontrolforpc.net.PairingLink
import com.google.mlkit.common.MlKitException
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import app.remotecontrolforpc.Graph

@Composable
fun Root(graph: Graph) {
    val state by graph.client.state.collectAsStateWithLifecycle()
    val bt by graph.bluetooth.state.collectAsStateWithLifecycle()
    var showBluetooth by remember { mutableStateOf(false) }
    val connected = state as? ConnectionState.Connected
    val btConnected = bt as? BtState.Connected
    when {
        connected != null -> MainScreen(graph, remember(connected.pcName) { graph.wifiSession(connected.pcName) })
        btConnected != null -> MainScreen(graph, remember(btConnected.name) { graph.bluetoothSession(btConnected.name) })
        showBluetooth -> BluetoothScreen(graph, onBack = { graph.bluetooth.stop(); showBluetooth = false })
        else -> ConnectScreen(graph, state, onBluetooth = { showBluetooth = true })
    }
}

@Composable
private fun ConnectScreen(graph: Graph, state: ConnectionState, onBluetooth: () -> Unit) {
    val data by graph.data.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var showAddress by remember { mutableStateOf(false) }
    var scanError by remember { mutableStateOf<String?>(null) }
    val found by graph.discovery.found.collectAsStateWithLifecycle()
    DisposableEffect(Unit) {
        graph.discovery.start()
        onDispose { graph.discovery.stop() }
    }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.safeDrawingPadding().padding(horizontal = 20.dp, vertical = 16.dp)) {
            Text("Remote Control for PC", fontSize = 32.sp, fontWeight = FontWeight.Light)
            Spacer(Modifier.height(16.dp))
            UpdateBanner(graph, alwaysShow = false)

            when (state) {
                is ConnectionState.Connecting -> Busy("Connecting to ${state.pcName}…") { graph.client.disconnect() }
                is ConnectionState.AwaitingApproval -> Approval(state.code) { graph.client.disconnect() }
                else -> {
                    if (state is ConnectionState.Failed) {
                        ErrorCard(state, onRetry = graph::retry, onForget = { state.forgetFingerprint?.let(graph::forget) })
                        Spacer(Modifier.height(16.dp))
                    }
                    scanError?.let { Text(it, color = MaterialTheme.colorScheme.error); Spacer(Modifier.height(8.dp)) }

                    val savedElsewhere = data.pcs.filter { pc -> found.none { Discovery.matchSaved(it, listOf(pc)) != null } }
                    if (found.isEmpty() && data.pcs.isEmpty()) {
                        Text(
                            "Looking for PCs on this Wi-Fi… On the PC, right-click the Remote Control for PC tray icon and choose “Add a phone”. " +
                                "If it doesn't show up here, scan the QR code it displays.",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    LazyColumn(Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (found.isNotEmpty()) {
                            item { Text("On this network", color = MaterialTheme.colorScheme.onSurfaceVariant) }
                            items(found, key = { "found-" + it.fingerprintPrefix }) { pc ->
                                val saved = Discovery.matchSaved(pc, data.pcs)
                                PcCard(pc.name, pc.host, if (saved != null) "Paired" else "Tap to pair", onClick = { scanError = null; graph.connectDiscovered(pc) }) {
                                    if (saved != null) TextButton(onClick = { graph.forget(saved.fingerprint) }) { Text("Remove") }
                                }
                            }
                        }
                        if (savedElsewhere.isNotEmpty()) {
                            item { Text("Saved, not seen on this network", color = MaterialTheme.colorScheme.onSurfaceVariant) }
                            items(savedElsewhere, key = { it.fingerprint }) { pc ->
                                PcCard(pc.name, pc.host, null, onClick = { scanError = null; graph.connect(pc) }) {
                                    TextButton(onClick = { graph.forget(pc.fingerprint) }) { Text("Remove") }
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(20.dp))
                    Button(
                        onClick = {
                            scanError = null
                            scanQr(context, onLink = { graph.pair(it.host, it.port, it.fingerprint, it.token) }, onError = { scanError = it })
                        },
                        Modifier.fillMaxWidth().height(52.dp),
                    ) { Text("Scan QR code from PC") }
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(onClick = { showAddress = true }, Modifier.fillMaxWidth().height(52.dp)) { Text("Enter address") }
                    TextButton(onClick = onBluetooth, Modifier.fillMaxWidth()) { Text("No PC software? Use Bluetooth instead") }
                }
            }
        }
    }

    if (showAddress) AddressDialog(onDismiss = { showAddress = false }) { host -> showAddress = false; graph.pair(host, 47800, null, null) }
}

@Composable
private fun PcCard(name: String, host: String, badge: String?, onClick: () -> Unit, trailing: @Composable () -> Unit) {
    Card(
        Modifier.fillMaxWidth().clickable(onClick = onClick),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(name, fontWeight = FontWeight.SemiBold, fontSize = 17.sp)
                Text(if (badge != null) "$host · $badge" else host, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            trailing()
        }
    }
}

@Composable
private fun Busy(text: String, onCancel: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = 48.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        CircularProgressIndicator()
        Spacer(Modifier.height(16.dp))
        Text(text)
        Spacer(Modifier.height(24.dp))
        OutlinedButton(onClick = onCancel) { Text("Cancel") }
    }
}

@Composable
private fun Approval(code: String, onCancel: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = 32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text("Check the PC", fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(8.dp))
        Text("It should show this code. If it does, click Allow there.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(24.dp))
        Text("${code.take(3)} ${code.drop(3)}", fontSize = 48.sp, fontWeight = FontWeight.Light, color = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.height(8.dp))
        Text("Different code or none? Cancel: someone else may be on the network.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(24.dp))
        OutlinedButton(onClick = onCancel) { Text("Cancel") }
    }
}

@Composable
private fun ErrorCard(state: ConnectionState.Failed, onRetry: () -> Unit, onForget: () -> Unit) {
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
        Column(Modifier.padding(16.dp)) {
            Text(state.message)
            Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = onRetry) { Text("Try again") }
                if (state.forgetFingerprint != null) TextButton(onClick = onForget) { Text("Remove this PC") }
            }
        }
    }
}

@Composable
private fun AddressDialog(onDismiss: () -> Unit, onConnect: (String) -> Unit) {
    var host by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Enter the PC's address") },
        text = {
            Column {
                Text("Open “Add a phone” on the PC first, then type the address it shows (like 192.168.1.24).", color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(host, { host = it.trim() }, singleLine = true, label = { Text("Address") })
            }
        },
        confirmButton = { TextButton(enabled = host.isNotBlank(), onClick = { onConnect(host) }) { Text("Pair") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

private fun scanQr(context: Context, onLink: (PairingLink) -> Unit, onError: (String) -> Unit) {
    val options = GmsBarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_QR_CODE).build()
    GmsBarcodeScanning.getClient(context, options).startScan()
        .addOnSuccessListener { barcode ->
            val link = PairingLink.parse(barcode.rawValue ?: "")
            if (link != null) onLink(link) else onError("That QR code isn't from Remote Control for PC.")
        }
        .addOnFailureListener { e ->
            if ((e as? MlKitException)?.errorCode != MlKitException.CODE_SCANNER_CANCELLED) {
                onError("Couldn't scan: ${e.message ?: "scanner unavailable"}. You can enter the address instead.")
            }
        }
}
