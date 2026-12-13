package app.remotecontrolforpc

import android.app.Application
import android.os.Build
import app.remotecontrolforpc.data.AppData
import app.remotecontrolforpc.data.SavedPc
import app.remotecontrolforpc.data.SecureStore
import app.remotecontrolforpc.data.SettingsStore
import app.remotecontrolforpc.discovery.DiscoveredPc
import app.remotecontrolforpc.discovery.Discovery
import app.remotecontrolforpc.discovery.PcDiscovery
import app.remotecontrolforpc.bluetooth.BtHidController
import app.remotecontrolforpc.input.PcInput
import app.remotecontrolforpc.net.ConnectionState
import app.remotecontrolforpc.net.RemoteClient
import kotlinx.coroutines.launch
import app.remotecontrolforpc.net.Target
import app.remotecontrolforpc.update.AppUpdater
import app.remotecontrolforpc.protocol.Hex
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

class RemoteControlForPcApp : Application() {
    lateinit var graph: Graph
        private set

    override fun onCreate() {
        super.onCreate()
        graph = Graph(this)
    }
}

/** What the main screen drives: a Wi-Fi connection or a Bluetooth one. */
class Session(
    val name: String,
    val input: PcInput,
    val latencyMs: StateFlow<Int>,
    val note: StateFlow<String>,
    val bluetooth: Boolean,
    val disconnect: () -> Unit,
)

/** The few long-lived objects the screens share. */
class Graph(app: Application) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val secure = SecureStore(app)
    private val _data = MutableStateFlow(secure.load())
    private var lastTarget: Target? = null

    val settings = SettingsStore(app)
    val updater = AppUpdater(app)
    val discovery = PcDiscovery(app)
    val client = RemoteClient(scope, Build.MODEL ?: "Android phone")
    val bluetooth = BtHidController(app, scope)
    private val wifiNote = MutableStateFlow("")

    init {
        scope.launch { updater.check() }          // quietly, once per start; the connect screen shows a banner if there is something newer
        scope.launch { client.transport.collect { wifiNote.value = if (it == RemoteClient.Transport.Tcp) "TCP" else "" } }
    }

    /** The Wi-Fi connection as a session for the main screen. */
    fun wifiSession(pcName: String) = Session(
        name = pcName, input = client, latencyMs = client.latencyMs, bluetooth = false, disconnect = client::disconnect,
        note = wifiNote,
    )

    fun bluetoothSession(pcName: String) = Session(
        name = pcName, input = bluetooth, latencyMs = bluetooth.latencyMs, bluetooth = true, disconnect = bluetooth::disconnect,
        note = MutableStateFlow("Bluetooth"),
    )
    val data: StateFlow<AppData> = _data

    fun connect(pc: SavedPc) = begin(Target.Saved(pc))

    fun pair(host: String, port: Int, fingerprint: String?, oneTimeToken: String?) =
        begin(Target.New(host, port, fingerprint, oneTimeToken))

    /**
     * A PC seen on the network. If it is one we already paired with (same certificate fingerprint), connect with
     * its current address and remember that address; otherwise pair by code, which needs "Add a phone" open on the PC.
     */
    fun connectDiscovered(found: DiscoveredPc) {
        val saved = Discovery.matchSaved(found, _data.value.pcs)
        if (saved == null) {
            pair(found.host, found.port, null, null)
            return
        }
        val updated = saved.copy(host = found.host, port = found.port)
        if (updated != saved) {
            _data.value = _data.value.withPc(updated)
            secure.save(_data.value)
        }
        connect(updated)
    }

    fun retry() { lastTarget?.let(::begin) }

    fun forget(fingerprint: String) {
        _data.value = _data.value.withoutPc(fingerprint)
        secure.save(_data.value)
        client.disconnect()
    }

    /** Reconnects after a failure, for example when the app comes back to the front after the phone or PC slept. */
    fun retryIfFailed() {
        if (client.state.value is ConnectionState.Failed) retry()
    }

    /** Used between reconnect attempts: the PC may have a new address after sleeping, so ask the network who is there. */
    private fun resolve(pc: SavedPc): SavedPc {
        discovery.start()
        val found = discovery.found.value.firstOrNull { Discovery.matchSaved(it, listOf(pc)) != null } ?: return pc
        val updated = pc.copy(host = found.host, port = found.port)
        if (updated != pc) {
            _data.value = _data.value.withPc(updated)
            secure.save(_data.value)
        }
        return updated
    }

    private fun begin(target: Target) {
        lastTarget = target
        client.start(target, Hex.decode(_data.value.deviceIdHex), resolve = ::resolve) { pc ->
            _data.value = _data.value.withPc(pc)
            secure.save(_data.value)
            lastTarget = Target.Saved(pc)          // the one-time token is used up; retry with the device token
        }
    }
}

