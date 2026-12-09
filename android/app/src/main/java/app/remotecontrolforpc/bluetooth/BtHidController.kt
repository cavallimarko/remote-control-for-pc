package app.remotecontrolforpc.bluetooth

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothHidDevice
import android.bluetooth.BluetoothHidDeviceAppSdpSettings
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import app.remotecontrolforpc.input.MotionAccumulator
import app.remotecontrolforpc.input.PcInput
import app.remotecontrolforpc.protocol.KeyStroke
import app.remotecontrolforpc.protocol.MediaKey
import app.remotecontrolforpc.protocol.MouseButton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.Executors
import kotlin.math.abs

data class BtPc(val name: String, val address: String)

sealed interface BtState {
    /** This phone or Android version cannot act as a Bluetooth mouse and keyboard. */
    data class Unsupported(val reason: String) : BtState
    data object NeedsPermission : BtState
    data object Idle : BtState
    data object Starting : BtState

    /** Ready: [pcs] are the already-paired Bluetooth devices the phone can connect to. */
    data class Ready(val pcs: List<BtPc>) : BtState
    data class Connecting(val name: String) : BtState
    data class Connected(val name: String) : BtState
}

/**
 * Bluetooth mode: the phone appears to the PC as an ordinary Bluetooth mouse and keyboard (the HID Device profile, Android 9+),
 * so nothing needs to be installed on the PC. Limits compared with the Wi-Fi mode: text typing covers US-layout ASCII only,
 * and the pointer goes through Windows' normal mouse acceleration.
 *
 * Reports are sent from one thread so their order is kept.
 */
@SuppressLint("MissingPermission")   // the UI requests BLUETOOTH_CONNECT before calling start(); every call below is guarded by hasPermission()
class BtHidController(private val context: Context, private val scope: CoroutineScope) : PcInput {
    private val _state = MutableStateFlow<BtState>(initialState())
    val state: StateFlow<BtState> = _state
    val latencyMs: StateFlow<Int> = MutableStateFlow(-1)

    private val sender = Executors.newSingleThreadExecutor { r -> Thread(r, "bt-hid").apply { isDaemon = true } }
    private val motion = MotionAccumulator()
    private val buttons = mutableSetOf<MouseButton>()
    private val heldUsages = LinkedHashSet<Int>()
    private var heldModifiers = 0
    private var wheelRemainder = 0f
    private var panRemainder = 0f
    private var remX = 0
    private var remY = 0

    @Volatile private var hid: BluetoothHidDevice? = null
    @Volatile private var host: BluetoothDevice? = null
    private var motionJob: Job? = null

    private fun adapter(): BluetoothAdapter? = (context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter

    private fun initialState(): BtState = when {
        Build.VERSION.SDK_INT < Build.VERSION_CODES.P -> BtState.Unsupported("Bluetooth mouse mode needs Android 9 or newer.")
        !context.packageManager.hasSystemFeature(PackageManager.FEATURE_BLUETOOTH) -> BtState.Unsupported("This phone has no Bluetooth.")
        !hasPermission() -> BtState.NeedsPermission
        else -> BtState.Idle
    }

    fun hasPermission(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            ContextCompat.checkSelfPermission(context, android.Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED

    /** Re-evaluates whether Bluetooth mode can run, for example after the permission dialog. */
    fun refresh() {
        if (_state.value is BtState.Idle || _state.value is BtState.NeedsPermission) _state.value = initialState()
    }

    /** Registers the phone as a HID device and lists the PCs it is already paired with. */
    fun start() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return
        val current = initialState()
        if (current !is BtState.Idle) { _state.value = current; return }
        val bt = adapter()
        if (bt == null || !bt.isEnabled) { _state.value = BtState.Unsupported("Turn Bluetooth on and try again."); return }
        if (hid != null) return
        _state.value = BtState.Starting
        val ok = bt.getProfileProxy(context, object : BluetoothProfile.ServiceListener {
            override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
                if (profile != BluetoothProfile.HID_DEVICE) return
                val device = proxy as BluetoothHidDevice
                hid = device
                val sdp = BluetoothHidDeviceAppSdpSettings(
                    "Remote Control for PC", "Phone as mouse and keyboard", "Remote Control for PC", BluetoothHidDevice.SUBCLASS1_COMBO, HidReports.DESCRIPTOR,
                )
                val registered = device.registerApp(sdp, null, null, sender, callback)
                if (!registered) _state.value = BtState.Unsupported("This phone's Bluetooth would not register as a mouse and keyboard.")
            }

            override fun onServiceDisconnected(profile: Int) {
                if (profile == BluetoothProfile.HID_DEVICE) { hid = null; host = null; stopMotion(); _state.value = initialState() }
            }
        }, BluetoothProfile.HID_DEVICE)
        if (!ok) _state.value = BtState.Unsupported("This phone does not support acting as a Bluetooth mouse.")
    }

    /** Connect to a PC that is already paired in Bluetooth settings. */
    fun connect(pc: BtPc) {
        val device = bondedDevices().firstOrNull { it.address == pc.address } ?: return
        _state.value = BtState.Connecting(pc.name)
        hid?.connect(device)
    }

    fun disconnect() {
        releaseAll()
        host?.let { hid?.disconnect(it) }
        host = null
        stopMotion()
        if (hid != null) _state.value = BtState.Ready(pcList())
    }

    /** Leaves Bluetooth mode completely: unregisters the HID service so the phone stops looking like a mouse. */
    fun stop() {
        stopMotion()
        val device = hid
        if (device != null) {
            host?.let { device.disconnect(it) }
            device.unregisterApp()
            adapter()?.closeProfileProxy(BluetoothProfile.HID_DEVICE, device)
        }
        hid = null; host = null
        _state.value = initialState()
    }

    private fun bondedDevices(): List<BluetoothDevice> = if (hasPermission()) adapter()?.bondedDevices?.toList().orEmpty() else emptyList()
    private fun pcList() = bondedDevices().map { BtPc(it.name ?: it.address, it.address) }.sortedBy { it.name.lowercase() }

    private val callback = object : BluetoothHidDevice.Callback() {
        override fun onAppStatusChanged(pluggedDevice: BluetoothDevice?, registered: Boolean) {
            if (registered && _state.value is BtState.Starting) _state.value = BtState.Ready(pcList())
            if (registered && pluggedDevice != null) hid?.connect(pluggedDevice)
        }

        override fun onConnectionStateChanged(device: BluetoothDevice, state: Int) {
            when (state) {
                BluetoothProfile.STATE_CONNECTED -> {
                    host = device
                    resetState()
                    _state.value = BtState.Connected(device.name ?: device.address)
                    startMotion()
                }
                BluetoothProfile.STATE_CONNECTING -> _state.value = BtState.Connecting(device.name ?: device.address)
                BluetoothProfile.STATE_DISCONNECTED -> if (device == host || _state.value is BtState.Connecting) {
                    host = null
                    stopMotion()
                    if (hid != null) _state.value = BtState.Ready(pcList())
                }
            }
        }
    }

    // ---- input ----

    private fun sendReport(id: Int, data: ByteArray) {
        val h = hid ?: return
        val d = host ?: return
        sender.execute { runCatching { h.sendReport(d, id, data) } }
    }

    private fun sendMouse(dx: Int, dy: Int, wheel: Int, pan: Int) = sendReport(HidReports.MOUSE_ID, HidReports.mouse(HidReports.mouseMask(buttons), dx, dy, wheel, pan))

    private fun sendKeyboard() = sendReport(HidReports.KEYBOARD_ID, HidReports.keyboard(heldModifiers, heldUsages.toList()))

    private fun resetState() = synchronized(this) {
        buttons.clear(); heldUsages.clear(); heldModifiers = 0; wheelRemainder = 0f; panRemainder = 0f; remX = 0; remY = 0; motion.clear()
    }

    override fun button(button: MouseButton, down: Boolean) {
        synchronized(this) { if (down) buttons += button else buttons -= button }
        sendMouse(0, 0, 0, 0)
    }

    override fun click(button: MouseButton) { button(button, true); button(button, false) }

    override fun key(key: KeyStroke) {
        val k = HidReports.map(key) ?: return
        synchronized(this) {
            if (k.modifierBit != 0) heldModifiers = if (key.up) heldModifiers and k.modifierBit.inv() else heldModifiers or k.modifierBit
            else if (key.up) heldUsages.remove(k.usage) else heldUsages.add(k.usage)
        }
        sendKeyboard()
    }

    override fun combo(keys: List<KeyStroke>) {
        keys.forEach { key(it.pressed()) }
        keys.asReversed().forEach { key(it.released()) }
    }

    override fun text(text: String) {
        for (c in text) {
            val t = HidReports.typed(c) ?: continue               // anything outside US ASCII cannot be typed over HID
            synchronized(this) {
                heldModifiers = if (t.shift) heldModifiers or 0x02 else heldModifiers and 0x02.inv()
                heldUsages.clear(); heldUsages.add(t.usage)
            }
            sendKeyboard()
            synchronized(this) { heldUsages.clear() }
            sendKeyboard()
        }
        synchronized(this) { heldModifiers = heldModifiers and 0x02.inv() }
        sendKeyboard()
    }

    override fun media(key: MediaKey) {
        sendReport(HidReports.CONSUMER_ID, HidReports.consumer(HidReports.mediaUsage(key)))
        sendReport(HidReports.CONSUMER_ID, HidReports.consumer(0))
    }

    override fun releaseAll() {
        resetState()
        sendMouse(0, 0, 0, 0)
        sendKeyboard()
        sendReport(HidReports.CONSUMER_ID, HidReports.consumer(0))
    }

    override fun addMove(dxPx: Float, dyPx: Float) { if (host != null) motion.addMove(dxPx, dyPx) }
    override fun addScroll(horizontal: Float, vertical: Float) { if (host != null) motion.addScroll(horizontal, vertical) }

    private fun startMotion() {
        motionJob?.cancel()
        motionJob = scope.launch {
            while (isActive) {
                delay(MOTION_INTERVAL_MS)
                val d = motion.drain() ?: continue
                // The accumulator hands out 1/16 px for moves and 1/120 notch for scrolls; HID wants whole pixels and whole notches.
                val totalX = remX + d.moveX
                val totalY = remY + d.moveY
                val dx = totalX / 16; remX = totalX % 16      // keep the sub-pixel remainder so slow movement is not lost
                val dy = totalY / 16; remY = totalY % 16
                wheelRemainder += d.scrollV / 120f
                panRemainder += d.scrollH / 120f
                val wheel = wheelRemainder.toInt(); wheelRemainder -= wheel
                val pan = panRemainder.toInt(); panRemainder -= pan
                if (dx != 0 || dy != 0 || wheel != 0 || pan != 0) sendMouse(dx, dy, wheel, pan)
            }
        }
    }

    private fun stopMotion() { motionJob?.cancel(); motionJob = null }

    private companion object {
        const val MOTION_INTERVAL_MS = 8L
    }
}
