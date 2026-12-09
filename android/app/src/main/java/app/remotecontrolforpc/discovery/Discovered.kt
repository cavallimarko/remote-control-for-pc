package app.remotecontrolforpc.discovery

import app.remotecontrolforpc.data.SavedPc

/** A PC found on the network by its mDNS announcement. [fingerprintPrefix] is the first 16 hex characters of its certificate fingerprint. */
data class DiscoveredPc(val name: String, val host: String, val port: Int, val fingerprintPrefix: String)

object Discovery {
    const val SERVICE_TYPE = "_pcremote._tcp."

    /** Reads the TXT records the PC announces. Returns null for announcements this app does not understand. */
    fun fromTxt(instanceName: String, host: String, port: Int, txt: Map<String, ByteArray?>): DiscoveredPc? {
        fun text(key: String) = txt[key]?.toString(Charsets.UTF_8)
        if (text("v") != "1") return null
        val fp = text("fp")?.lowercase() ?: return null
        if (!Regex("^[0-9a-f]{16}$").matches(fp)) return null
        if (port !in 1..65535) return null
        val name = text("name")?.trim().takeUnless { it.isNullOrEmpty() } ?: instanceName
        return DiscoveredPc(name.take(60), host, port, fp)
    }

    /** The saved PC this announcement belongs to, matched by certificate fingerprint so a changed IP address does not matter. */
    fun matchSaved(found: DiscoveredPc, saved: List<SavedPc>): SavedPc? =
        saved.firstOrNull { it.fingerprint.startsWith(found.fingerprintPrefix, ignoreCase = true) }
}
