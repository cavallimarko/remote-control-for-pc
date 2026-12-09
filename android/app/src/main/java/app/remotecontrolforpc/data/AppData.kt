package app.remotecontrolforpc.data

import org.json.JSONArray
import org.json.JSONObject
import java.security.SecureRandom

/** A paired PC: where it is, the certificate fingerprint we pin, and our secret token for it. */
data class SavedPc(val fingerprint: String, val name: String, val host: String, val port: Int, val tokenHex: String)

data class AppData(val deviceIdHex: String, val pcs: List<SavedPc>) {
    fun withPc(pc: SavedPc) = copy(pcs = pcs.filter { it.fingerprint != pc.fingerprint } + pc)
    fun withoutPc(fingerprint: String) = copy(pcs = pcs.filter { it.fingerprint != fingerprint })

    fun toJson(): String = JSONObject().apply {
        put("deviceId", deviceIdHex)
        put("pcs", JSONArray(pcs.map {
            JSONObject().put("fp", it.fingerprint).put("name", it.name).put("host", it.host).put("port", it.port).put("token", it.tokenHex)
        }))
    }.toString()

    companion object {
        fun fresh() = AppData(ByteArray(16).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }, emptyList())

        /** Returns null if the text is not valid saved data. */
        fun fromJson(text: String): AppData? = try {
            val o = JSONObject(text)
            val arr = o.getJSONArray("pcs")
            AppData(
                o.getString("deviceId"),
                (0 until arr.length()).map {
                    val p = arr.getJSONObject(it)
                    SavedPc(p.getString("fp"), p.getString("name"), p.getString("host"), p.getInt("port"), p.getString("token"))
                },
            )
        } catch (e: org.json.JSONException) {
            null
        }
    }
}
