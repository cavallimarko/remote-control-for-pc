package app.remotecontrolforpc.interop

import app.remotecontrolforpc.data.SavedPc
import app.remotecontrolforpc.input.Keys
import app.remotecontrolforpc.net.ConnectionState
import app.remotecontrolforpc.net.PairingLink
import app.remotecontrolforpc.net.RemoteClient
import app.remotecontrolforpc.net.Target
import app.remotecontrolforpc.protocol.Hex
import app.remotecontrolforpc.protocol.MouseButton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.security.SecureRandom

/**
 * Drives the real RemoteClient against the real .NET server (RemoteControlForPc.DevServer) over loopback.
 * Skipped unless RM_LINK is set; scripts/interop-test.ps1 starts the server, sets it, and checks the server's log afterwards.
 */
class ServerInteropTest {
    private val link = System.getenv("RM_LINK")?.let(PairingLink::parse)
    private val out = System.getenv("RM_OUT")?.let(::File)
    private val deviceId = ByteArray(16).also { SecureRandom().nextBytes(it) }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private fun note(line: String) { out?.appendText(line + "\n") }

    private suspend fun RemoteClient.await(timeoutMs: Long = 15_000, until: (ConnectionState) -> Boolean): ConnectionState =
        withTimeout(timeoutMs) {
            while (true) {
                val s = state.value
                if (until(s)) return@withTimeout s
                if (s is ConnectionState.Failed) throw AssertionError("client failed: ${s.message}")
                delay(20)
            }
            @Suppress("UNREACHABLE_CODE") state.value
        }

    @Test fun `full flow against the real server`() = runBlocking {
        assumeTrue("RM_LINK not set", link != null)
        link!!

        // 1. Pair with the one-time token from the QR link, then drive the PC.
        val first = RemoteClient(scope, "Interop phone")
        var saved: SavedPc? = null
        first.start(Target.New(link.host, link.port, link.fingerprint, link.token), deviceId) { saved = it }
        first.await { it is ConnectionState.Connected }
        assertNotNull("pairing should have produced a saved PC", saved)
        assertEquals(link.fingerprint, saved!!.fingerprint)
        assertEquals("INTEROP", saved!!.name)
        note("PAIRED_BY_TOKEN ok")

        first.await { first.transport.value == RemoteClient.Transport.Udp }
        note("TRANSPORT_UDP ok")
        first.addMove(2f, 1f)                                   // 2 px right, 1 px down, over UDP
        delay(100)
        first.addScroll(0f, 120f)                               // one notch up
        delay(100)
        first.click(MouseButton.Left)
        first.combo(listOf(Keys.Ctrl, Keys.letter('z')!!))      // Ctrl+Z as virtual key
        first.text("Zdravo šđčćž")
        first.key(Keys.Esc)
        first.button(MouseButton.Left, true)                    // left held down; the server must release it on disconnect
        first.await { first.latencyMs.value >= 0 }
        note("LATENCY ${first.latencyMs.value}")
        delay(500)
        first.disconnect()
        delay(300)

        // 2. Reconnect with the stored device token only.
        val second = RemoteClient(scope, "Interop phone")
        second.start(Target.Saved(saved!!), deviceId) { }
        second.await { it is ConnectionState.Connected }
        note("RECONNECT_WITH_TOKEN ok")
        second.disconnect()
        delay(200)

        // 3. Pair by code: the phone and the PC must show the same 6 digits.
        val byCode = RemoteClient(scope, "Code phone")
        var savedByCode: SavedPc? = null
        val codeId = ByteArray(16).also { SecureRandom().nextBytes(it) }
        byCode.start(Target.New(link.host, link.port, null, null), codeId) { savedByCode = it }
        val approval = byCode.await { it is ConnectionState.AwaitingApproval || it is ConnectionState.Connected || it is ConnectionState.Failed }
        if (approval is ConnectionState.AwaitingApproval) note("CODE ${approval.code}")
        byCode.await { it is ConnectionState.Connected }
        assertNotNull(savedByCode)
        assertEquals(link.fingerprint, savedByCode!!.fingerprint)
        note("PAIRED_BY_CODE ok")
        byCode.disconnect()
        delay(200)

        // 4. A different certificate than the one we pinned must be refused.
        val wrongPin = RemoteClient(scope, "Pin phone")
        wrongPin.start(Target.Saved(saved!!.copy(fingerprint = "00".repeat(32))), deviceId) { }
        val pinResult = wrongPin.await { it is ConnectionState.Failed }
        assertTrue("got $pinResult", (pinResult as ConnectionState.Failed).message.contains("identity changed"))
        note("PIN_MISMATCH rejected")

        // 5. A device token the server does not know must be refused.
        val unknown = RemoteClient(scope, "Unknown phone")
        unknown.start(Target.Saved(saved!!.copy(tokenHex = Hex.encode(ByteArray(32) { 7 }))), deviceId) { }
        val unknownResult = unknown.await { it is ConnectionState.Failed }
        assertTrue("got $unknownResult", (unknownResult as ConnectionState.Failed).message.contains("doesn't know this phone"))
        assertNotNull(unknownResult.forgetFingerprint)
        note("UNKNOWN_TOKEN rejected")

        // 6. UDP blocked (nothing listens on the port the phone probes): it must fall back to TCP and still move the pointer.
        val noUdp = RemoteClient(scope, "No-UDP phone", udpPort = 9)
        noUdp.start(Target.Saved(saved!!), deviceId) { }
        noUdp.await { it is ConnectionState.Connected }
        noUdp.await(10_000) { noUdp.transport.value == RemoteClient.Transport.Tcp }
        noUdp.addMove(3f, 4f)
        noUdp.addScroll(0f, 240f)
        delay(500)
        note("TRANSPORT_TCP_FALLBACK ok")
        noUdp.disconnect()
        note("DONE")
    }
}
