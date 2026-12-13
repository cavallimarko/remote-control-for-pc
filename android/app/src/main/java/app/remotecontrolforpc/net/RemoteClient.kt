package app.remotecontrolforpc.net

import app.remotecontrolforpc.data.SavedPc
import app.remotecontrolforpc.input.PcInput
import app.remotecontrolforpc.input.MotionAccumulator
import app.remotecontrolforpc.protocol.Frame
import app.remotecontrolforpc.protocol.FrameCodec
import app.remotecontrolforpc.protocol.Hex
import app.remotecontrolforpc.protocol.KeyStroke
import app.remotecontrolforpc.protocol.MediaKey
import app.remotecontrolforpc.protocol.MessageType
import app.remotecontrolforpc.protocol.Messages
import app.remotecontrolforpc.protocol.MotionKind
import app.remotecontrolforpc.protocol.MotionPacket
import app.remotecontrolforpc.protocol.MouseButton
import app.remotecontrolforpc.protocol.PairingCode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.ConnectException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NoRouteToHostException
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.security.SecureRandom
import java.util.concurrent.atomic.AtomicLong
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLException
import javax.net.ssl.SSLSocket

sealed interface ConnectionState {
    data object Idle : ConnectionState
    data class Connecting(val pcName: String) : ConnectionState

    /** Pairing by code: the PC shows the same code and waits for the user to click Allow. */
    data class AwaitingApproval(val code: String) : ConnectionState
    data class Connected(val pcName: String) : ConnectionState

    /** [forgetFingerprint] is set when the only fix is to remove the saved PC and pair again. */
    data class Failed(val message: String, val forgetFingerprint: String? = null) : ConnectionState
}

/** What to connect to: a saved PC, or a new one (from a QR link or a typed address). */
sealed interface Target {
    data class Saved(val pc: SavedPc) : Target
    data class New(val host: String, val port: Int, val fingerprint: String?, val oneTimeToken: String?) : Target
}

private class PairingRefused : Exception()
private class PinMismatch : Exception()
private class ServerError(val code: Int, message: String) : Exception(message)

/**
 * One connection to a PC: TLS control channel plus UDP motion. Input methods are safe to call from any thread
 * and do nothing while not connected.
 */
class RemoteClient(
    private val scope: CoroutineScope,
    private val deviceName: String,
    private val udpPort: Int = UDP_PORT,
) : PcInput {
    private val _state = MutableStateFlow<ConnectionState>(ConnectionState.Idle)
    val state: StateFlow<ConnectionState> = _state

    /** Round-trip time to the PC in milliseconds, or -1 when unknown. */
    private val _latencyMs = MutableStateFlow(-1)
    val latencyMs: StateFlow<Int> = _latencyMs

    /** How pointer motion currently reaches the PC. Probing lasts about two seconds after connecting; Tcp means UDP is blocked. */
    enum class Transport { Probing, Udp, Tcp }
    private val _transport = MutableStateFlow(Transport.Probing)
    val transport: StateFlow<Transport> = _transport

    private val motion = MotionAccumulator()
    @Volatile private var queue: Channel<ByteArray>? = null
    @Volatile private var connected = false
    private var job: Job? = null

    /** Connects (and pairs first, for a new PC). [onPaired] is called with the PC to save as soon as pairing succeeds. */
    fun start(target: Target, deviceId: ByteArray, resolve: (SavedPc) -> SavedPc = { it }, onPaired: (SavedPc) -> Unit) {
        job?.cancel()
        job = scope.launch { run(target, deviceId, onPaired, resolve) }
    }

    fun disconnect() {
        job?.cancel()
        job = null
        connected = false
        _latencyMs.value = -1
        _state.value = ConnectionState.Idle
    }

    // ---- input (phone to PC) ----

    private fun send(frame: ByteArray) { if (connected) queue?.trySend(frame) }

    override fun button(button: MouseButton, down: Boolean) = send(Messages.button(button, down))
    override fun click(button: MouseButton) { button(button, true); button(button, false) }
    override fun key(key: KeyStroke) = send(Messages.key(key))
    override fun combo(keys: List<KeyStroke>) = send(Messages.combo(keys))
    override fun text(text: String) {
        // One frame holds at most MAX_TEXT_BYTES; split long pastes on character boundaries.
        var rest = text
        while (rest.isNotEmpty()) {
            var n = minOf(rest.length, Messages.MAX_TEXT_BYTES / 4)
            if (n < rest.length && rest[n - 1].isHighSurrogate()) n--
            send(Messages.text(rest.substring(0, n)))
            rest = rest.substring(n)
        }
    }
    override fun media(key: MediaKey) = send(Messages.media(key))
    override fun releaseAll() = send(Messages.releaseAll())
    override fun addMove(dxPx: Float, dyPx: Float) { if (connected) motion.addMove(dxPx, dyPx) }
    override fun addScroll(horizontal: Float, vertical: Float) { if (connected) motion.addScroll(horizontal, vertical) }

    // ---- connection ----

    private suspend fun run(initial: Target, deviceId: ByteArray, onPaired: (SavedPc) -> Unit, resolve: (SavedPc) -> SavedPc) {
        var target = initial
        var established = false
        var attempt = 0
        while (true) {
            val name = (target as? Target.Saved)?.pc?.name ?: "PC"
            _state.value = ConnectionState.Connecting(name)
            try {
                session(target, deviceId,
                    onPaired = { pc -> onPaired(pc); target = Target.Saved(pc) },
                    onEstablished = { established = true; attempt = 0 })
                throw IOException("connection closed")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                currentCoroutineContext().ensureActive()
                connected = false
                _latencyMs.value = -1
                // Keep trying for a session that had worked (Wi-Fi hiccups, the PC going to sleep and waking up), for about
                // five minutes. The PC's address may have changed meanwhile, so look it up again before each try.
                val saved = target as? Target.Saved
                if (saved != null && established && e !is ServerError && e !is PinMismatch && attempt < MAX_RETRIES) {
                    attempt++
                    _state.value = ConnectionState.Connecting(saved.pc.name)
                    delay(minOf(1000L shl minOf(attempt - 1, 3), MAX_RETRY_DELAY_MS))
                    target = Target.Saved(runCatching { resolve(saved.pc) }.getOrDefault(saved.pc))
                    continue
                }
                _state.value = failure(e, saved?.pc)
                return
            }
        }
    }

    private suspend fun session(
        target: Target,
        deviceId: ByteArray,
        onPaired: (SavedPc) -> Unit,
        onEstablished: () -> Unit,
    ) = withContext(Dispatchers.IO) {
        val (host, port, expectedFp) = when (target) {
            is Target.Saved -> Triple(target.pc.host, target.pc.port, target.pc.fingerprint)
            is Target.New -> Triple(target.host, target.port, target.fingerprint)
        }
        val trust = PinnedTrustManager(expectedFp)
        val tls = SSLContext.getInstance("TLS").apply { init(null, arrayOf(trust), SecureRandom()) }

        val address = InetAddress.getByName(host)
        val raw = Socket()
        raw.tcpNoDelay = true
        raw.connect(InetSocketAddress(address, port), CONNECT_TIMEOUT_MS)
        val socket = tls.socketFactory.createSocket(raw, host, port, true) as SSLSocket
        currentCoroutineContext().job.invokeOnCompletion { runCatching { socket.close() } }   // unblocks the reader on cancel
        socket.use {
            socket.soTimeout = HANDSHAKE_TIMEOUT_MS
            try {
                socket.startHandshake()
            } catch (e: SSLException) {
                if (trust.rejected) throw PinMismatch()          // the JDK and Android word this error differently; the trust manager knows
                throw e
            }
            val input = socket.inputStream.buffered()
            val output = socket.outputStream

            var pcName = (target as? Target.Saved)?.pc?.name ?: PinnedTrustManager.pcNameFrom(trust.subject, host)

            when (target) {
                is Target.Saved -> output.write(Messages.hello(deviceId, deviceName, Hex.decode(target.pc.tokenHex)))
                is Target.New -> {
                    val nonce = ByteArray(Messages.CLIENT_NONCE_LENGTH).also { SecureRandom().nextBytes(it) }
                    val oneTime = target.oneTimeToken?.toByteArray(Charsets.UTF_8) ?: ByteArray(0)
                    output.write(Messages.pairRequest(deviceId, deviceName, nonce, oneTime))
                    output.flush()
                    if (oneTime.isEmpty()) {
                        _state.value = ConnectionState.AwaitingApproval(PairingCode.compute(trust.certificateDer!!, nonce))
                        socket.soTimeout = APPROVAL_TIMEOUT_MS          // the user has to walk to the PC and click Allow
                    }
                    val reply = readOrThrow(input)
                    if (reply.type != MessageType.PairResult) throw IOException("unexpected reply ${reply.type}")
                    val result = Messages.parsePairResult(reply.payload) ?: throw IOException("bad pairing reply")
                    if (!result.accepted) throw PairingRefused()
                    val pc = SavedPc(trust.fingerprint!!, pcName, host, port, Hex.encode(result.token))
                    onPaired(pc)
                }
            }
            output.flush()
            _state.value = ConnectionState.Connecting(pcName)

            socket.soTimeout = HANDSHAKE_TIMEOUT_MS
            val keyFrame = readOrThrow(input)
            val session = Messages.parseSessionKey(keyFrame.payload).takeIf { keyFrame.type == MessageType.SessionKey }
                ?: throw IOException("expected a session key")
            socket.soTimeout = 0

            DatagramSocket().use { udp ->
                val counter = AtomicLong(1)                         // shared by probes and motion: the PC only accepts rising counters
                udp.connect(InetSocketAddress(address, udpPort))
                val outgoing = Channel<ByteArray>(Channel.UNLIMITED)
                motion.clear()
                _transport.value = Transport.Probing
                queue = outgoing
                connected = true
                _state.value = ConnectionState.Connected(pcName)
                onEstablished()

                val lastPong = AtomicLong(System.nanoTime())
                try {
                    coroutineScope {
                        launch {                                            // writer
                            for (frame in outgoing) { output.write(frame); output.flush() }
                        }
                        launch {                                            // heartbeat and dead-peer detection
                            while (true) {
                                outgoing.trySend(Messages.ping(System.nanoTime()))
                                delay(PING_INTERVAL_MS)
                                if (System.nanoTime() - lastPong.get() > PONG_TIMEOUT_NS) throw SocketTimeoutException("PC stopped responding")
                            }
                        }
                        launch {                                            // is UDP getting through? ask every 300 ms; the PC answers over TCP
                            val started = System.nanoTime()
                            while (true) {
                                val ok = _transport.value == Transport.Udp
                                if (!ok) runCatching { sendUdp(udp, session.key, session.sessionId, counter, MotionKind.Probe, 0, 0) }
                                if (!ok && _transport.value == Transport.Probing && System.nanoTime() - started > PROBE_WINDOW_NS) _transport.value = Transport.Tcp
                                delay(if (_transport.value == Transport.Tcp) PROBE_RETRY_MS else PROBE_INTERVAL_MS)
                            }
                        }
                        launch {                                            // motion at about 120 Hz
                            while (true) {
                                delay(MOTION_INTERVAL_MS)
                                val d = motion.drain() ?: continue
                                if (_transport.value == Transport.Udp) {
                                    try {
                                        if (d.moveX != 0 || d.moveY != 0) sendUdp(udp, session.key, session.sessionId, counter, MotionKind.Move, d.moveX, d.moveY)
                                        if (d.scrollH != 0 || d.scrollV != 0) sendUdp(udp, session.key, session.sessionId, counter, MotionKind.Scroll, d.scrollH, d.scrollV)
                                    } catch (e: IOException) {
                                        // UDP can fail briefly while the network changes; the TCP link decides when we are really gone.
                                    }
                                } else {                                    // UDP not proven to work: same motion as TCP frames
                                    if (d.moveX != 0 || d.moveY != 0) outgoing.trySend(Messages.moveScroll(MotionKind.Move, d.moveX, d.moveY))
                                    if (d.scrollH != 0 || d.scrollV != 0) outgoing.trySend(Messages.moveScroll(MotionKind.Scroll, d.scrollH, d.scrollV))
                                }
                            }
                        }
                        // reader: blocking, ends the session when the PC closes the connection or sends an error
                        withContext(Dispatchers.IO) {
                            while (true) {
                                val f = FrameCodec.read(input) ?: throw IOException("PC closed the connection")
                                when (f.type) {
                                    MessageType.Pong -> Messages.parseTimestamp(f.payload)?.let { sent ->
                                        val now = System.nanoTime()
                                        lastPong.set(now)
                                        _latencyMs.value = ((now - sent) / 1_000_000).toInt().coerceAtLeast(0)
                                    }
                                    MessageType.UdpOk -> _transport.value = Transport.Udp
                                    MessageType.Ping -> Messages.parseTimestamp(f.payload)?.let { outgoing.trySend(Messages.pong(it)) }
                                    MessageType.Error -> Messages.parseError(f.payload)?.let { throw ServerError(it.code, it.text) }
                                    else -> Unit
                                }
                            }
                        }
                    }
                } finally {
                    connected = false
                    queue = null
                    outgoing.close()
                }
            }
        }
    }

    private fun sendUdp(udp: DatagramSocket, key: ByteArray, id: Long, counter: AtomicLong, kind: MotionKind, dx: Int, dy: Int) {
        val bytes = MotionPacket.seal(key, id, counter.getAndIncrement(), kind, dx, dy)
        udp.send(DatagramPacket(bytes, bytes.size))
    }

    private fun readOrThrow(input: java.io.InputStream): Frame {
        val f = FrameCodec.read(input) ?: throw IOException("PC closed the connection")
        if (f.type == MessageType.Error) Messages.parseError(f.payload)?.let { throw ServerError(it.code, it.text) }
        return f
    }

    private fun failure(e: Exception, pc: SavedPc?): ConnectionState.Failed = when (e) {
        is PairingRefused -> ConnectionState.Failed("The PC refused the pairing. Open “Add a phone” on the PC and try again.")
        is ServerError -> when (e.code) {
            1 -> ConnectionState.Failed("The PC doesn't know this phone any more. Remove it and pair again.", pc?.fingerprint)
            2 -> ConnectionState.Failed("Control is paused on the PC. Turn off “Pause control” in its tray menu.")
            3 -> ConnectionState.Failed("Pairing isn't open on the PC. Right-click its tray icon and choose “Add a phone”.")
            4 -> ConnectionState.Failed("The app and the PC program are different versions. Update both.")
            else -> ConnectionState.Failed("The PC said: ${e.message}")
        }
        is PinMismatch -> ConnectionState.Failed("This isn't the PC you paired with: its identity changed. Remove it and pair again.", pc?.fingerprint)
        is SSLException -> ConnectionState.Failed("Secure connection failed: ${e.message}")
        is ConnectException, is NoRouteToHostException, is UnknownHostException ->
            ConnectionState.Failed("Can't reach the PC. Check that it is on the same Wi-Fi and Remote Control for PC is running.")
        is SocketTimeoutException -> ConnectionState.Failed("The PC isn't answering. Check that it is on the same Wi-Fi and Remote Control for PC is running.")
        else -> ConnectionState.Failed(e.message ?: "Connection lost")
    }

    private companion object {
        const val UDP_PORT = 47801
        const val CONNECT_TIMEOUT_MS = 4000
        const val HANDSHAKE_TIMEOUT_MS = 6000
        const val APPROVAL_TIMEOUT_MS = 70_000
        const val PING_INTERVAL_MS = 1000L
        const val PONG_TIMEOUT_NS = 5_000_000_000L
        const val MOTION_INTERVAL_MS = 8L
        const val PROBE_INTERVAL_MS = 300L
        const val PROBE_RETRY_MS = 3000L
        const val PROBE_WINDOW_NS = 2_000_000_000L
        const val MAX_RETRIES = 60
        const val MAX_RETRY_DELAY_MS = 5000L
    }
}
