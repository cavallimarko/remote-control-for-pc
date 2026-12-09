package app.remotecontrolforpc.net

/** The `pcremote://host:port?fp=<64 hex>&t=<token>` link in the QR code the PC shows. */
data class PairingLink(val host: String, val port: Int, val fingerprint: String, val token: String) {
    companion object {
        private val HOST = Regex("^[A-Za-z0-9]([A-Za-z0-9.-]{0,251}[A-Za-z0-9])?$")
        private val FINGERPRINT = Regex("^[0-9a-fA-F]{64}$")
        private val TOKEN = Regex("^[A-Za-z0-9_-]{16,64}$")

        /** Returns null for anything that is not a well-formed link; QR codes can contain anything. */
        fun parse(text: String): PairingLink? {
            val raw = text.trim()
            if (!raw.startsWith("pcremote://")) return null
            val rest = raw.removePrefix("pcremote://")
            val q = rest.indexOf('?')
            if (q < 0) return null
            val authority = rest.substring(0, q)
            val colon = authority.lastIndexOf(':')
            if (colon <= 0) return null
            val host = authority.substring(0, colon)
            val port = authority.substring(colon + 1).toIntOrNull() ?: return null
            if (!HOST.matches(host) || port !in 1..65535) return null

            val params = rest.substring(q + 1).split('&').mapNotNull {
                val i = it.indexOf('=')
                if (i <= 0) null else it.substring(0, i) to it.substring(i + 1)
            }.toMap()
            val fp = params["fp"] ?: return null
            val token = params["t"] ?: return null
            if (!FINGERPRINT.matches(fp) || !TOKEN.matches(token)) return null
            return PairingLink(host, port, fp.lowercase(), token)
        }
    }
}
