package app.remotecontrolforpc.net

import java.security.MessageDigest
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import javax.net.ssl.X509TrustManager

/**
 * Trusts exactly one certificate: the one whose SHA-256 fingerprint we were given (from the QR code or from pairing earlier).
 * When no fingerprint is known yet (pairing by code) it accepts any certificate and remembers it; the 6-digit code
 * shown on both screens is what lets the user catch an impostor.
 */
class PinnedTrustManager(private val expectedFingerprint: String?) : X509TrustManager {
    @Volatile var certificateDer: ByteArray? = null
        private set
    @Volatile var subject: String? = null
        private set

    /** True when the PC presented a certificate that is not the pinned one. */
    @Volatile var rejected: Boolean = false
        private set

    val fingerprint: String? get() = certificateDer?.let(::fingerprintOf)

    override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) =
        throw CertificateException("client certificates are not used")

    override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {
        val cert = chain?.firstOrNull() ?: throw CertificateException("no certificate")
        val der = cert.encoded
        certificateDer = der
        subject = cert.subjectX500Principal.name
        if (expectedFingerprint != null && !fingerprintOf(der).equals(expectedFingerprint, ignoreCase = true)) {
            rejected = true
            throw CertificateException("certificate does not match the paired PC")
        }
    }

    override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()

    companion object {
        fun fingerprintOf(der: ByteArray): String =
            MessageDigest.getInstance("SHA-256").digest(der).joinToString("") { "%02x".format(it) }

        /** The server certificate's common name is "RemoteControlForPc <PC name>". */
        fun pcNameFrom(subject: String?, fallback: String): String {
            val cn = subject?.split(',')?.map { it.trim() }?.firstOrNull { it.startsWith("CN=", ignoreCase = true) }
                ?.substring(3)?.removePrefix("RemoteControlForPc ")?.trim()
            return if (cn.isNullOrBlank()) fallback else cn
        }
    }
}
