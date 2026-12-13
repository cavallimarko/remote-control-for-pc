package app.remotecontrolforpc.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    data object UpToDate : UpdateState
    data class Available(val release: AppRelease) : UpdateState
    data class Downloading(val release: AppRelease) : UpdateState
    /** The system installer is open, or Android first needs permission to install apps from this one. */
    data class Installing(val release: AppRelease, val needsPermission: Boolean) : UpdateState
    data class Failed(val message: String) : UpdateState
}

/** Checks GitHub Releases for a newer APK, downloads it and hands it to Android's installer (the user confirms the install). */
class AppUpdater(private val context: Context) {
    private val _state = MutableStateFlow<UpdateState>(UpdateState.Idle)
    val state: StateFlow<UpdateState> = _state

    val currentVersion: String =
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: "0.0.0"

    suspend fun check() {
        if (_state.value is UpdateState.Checking || _state.value is UpdateState.Downloading) return
        _state.value = UpdateState.Checking
        _state.value = try {
            val json = withContext(Dispatchers.IO) { get(UpdateLogic.LATEST_URL).toString(Charsets.UTF_8) }
            val release = UpdateLogic.parseRelease(json)
            if (release != null && UpdateLogic.isNewer(currentVersion, release.tag)) UpdateState.Available(release) else UpdateState.UpToDate
        } catch (e: IOException) {
            UpdateState.Failed("Couldn't check for updates: ${e.message ?: "no connection"}")
        }
    }

    suspend fun install(release: AppRelease) {
        _state.value = UpdateState.Downloading(release)
        try {
            val file = withContext(Dispatchers.IO) { download(release) }
            val canInstall = Build.VERSION.SDK_INT < Build.VERSION_CODES.O || context.packageManager.canRequestPackageInstalls()
            if (!canInstall) {
                // One-time switch in Android's settings; the user comes back and taps Install again.
                context.startActivity(
                    Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
                _state.value = UpdateState.Installing(release, needsPermission = true)
                return
            }
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.updates", file)
            context.startActivity(
                Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK),
            )
            _state.value = UpdateState.Installing(release, needsPermission = false)
        } catch (e: IOException) {
            _state.value = UpdateState.Failed("The update failed: ${e.message ?: "download error"}")
        }
    }

    private fun download(release: AppRelease): File {
        val dir = File(context.cacheDir, "updates").apply { mkdirs(); listFiles()?.forEach { it.delete() } }
        val file = File(dir, "update.apk")
        val bytes = get(release.apkUrl)
        if (release.sha256 != null) {
            val actual = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
            if (actual != release.sha256) throw IOException("the download does not match its checksum")
        }
        file.writeBytes(bytes)
        return file
    }

    /** GET with redirects followed (GitHub redirects downloads to its CDN); only https. */
    private fun get(url: String): ByteArray {
        var current = url
        repeat(5) {
            require(current.startsWith("https://")) { "not https" }
            val c = URL(current).openConnection() as HttpURLConnection
            c.connectTimeout = 10_000
            c.readTimeout = 30_000
            c.instanceFollowRedirects = false
            c.setRequestProperty("User-Agent", "RemoteControlForPc-Android")
            c.setRequestProperty("Accept", "application/vnd.github+json, application/octet-stream")
            try {
                when (val code = c.responseCode) {
                    in 200..299 -> return c.inputStream.use { it.readBytes() }
                    301, 302, 303, 307, 308 -> current = c.getHeaderField("Location") ?: throw IOException("bad redirect")
                    else -> throw IOException("HTTP $code")
                }
            } finally {
                c.disconnect()
            }
        }
        throw IOException("too many redirects")
    }
}
