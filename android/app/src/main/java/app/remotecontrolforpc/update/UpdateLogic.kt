package app.remotecontrolforpc.update

import org.json.JSONException
import org.json.JSONObject

/** A newer release found on GitHub, with the APK to install. [sha256] is GitHub's checksum of the file when it published one. */
data class AppRelease(val tag: String, val notes: String, val apkUrl: String, val sha256: String?)

/** Version comparison and release parsing, kept free of Android classes so it can be unit-tested. */
object UpdateLogic {
    const val REPO = "cavallimarko/remote-control-for-pc"
    const val LATEST_URL = "https://api.github.com/repos/$REPO/releases/latest"

    /** "v1.2.3", "1.2" and "1.2.3-beta" give [1,2,3], [1,2] and [1,2,3]; anything else gives null. */
    fun parseVersion(text: String?): List<Int>? {
        var s = text?.trim() ?: return null
        if (s.startsWith("v") || s.startsWith("V")) s = s.substring(1)
        s = s.substringBefore('-').substringBefore('+')
        val parts = s.split('.')
        if (parts.size !in 2..4 || parts.any { it.isEmpty() || it.length > 9 || !it.all { c -> c in '0'..'9' } }) return null
        return parts.map { it.toInt() }
    }

    fun isNewer(current: String, candidate: String): Boolean {
        val c = parseVersion(current) ?: return false
        val n = parseVersion(candidate) ?: return false
        for (i in 0 until maxOf(c.size, n.size)) {
            val a = c.getOrElse(i) { 0 }
            val b = n.getOrElse(i) { 0 }
            if (a != b) return b > a
        }
        return false
    }

    /** The release to offer, or null for a draft, a prerelease, no APK, or JSON that is not a release. */
    fun parseRelease(json: String): AppRelease? {
        try {
            val o = JSONObject(json)
            if (o.optBoolean("draft") || o.optBoolean("prerelease")) return null
            val tag = o.optString("tag_name")
            if (parseVersion(tag) == null) return null
            val assets = o.optJSONArray("assets") ?: return null
            for (i in 0 until assets.length()) {
                val a = assets.getJSONObject(i)
                val url = a.optString("browser_download_url")
                if (!a.optString("name").endsWith(".apk", ignoreCase = true) || !url.startsWith("https://github.com/")) continue
                val digest = a.optString("digest")
                val sha = if (digest.startsWith("sha256:", ignoreCase = true)) digest.substring(7).lowercase() else null
                return AppRelease(tag, o.optString("body"), url, sha)
            }
            return null
        } catch (e: JSONException) {
            return null
        }
    }
}
