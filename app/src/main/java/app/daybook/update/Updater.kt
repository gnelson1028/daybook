package app.daybook.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings as AndroidSettings
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File

/** What the public releases page says about the newest version (its `version.json`). */
@Serializable
data class UpdateInfo(
    val versionCode: Long,
    val versionName: String,
    val notes: String = "",
)

sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    data object UpToDate : UpdateState
    data class Available(val info: UpdateInfo) : UpdateState
    data class Downloading(val info: UpdateInfo, val progress: Float) : UpdateState
    data class Failed(val info: UpdateInfo?, val message: String) : UpdateState
}

/**
 * Self-update for copies installed outside the Play Store. Checks a public page that holds only the
 * signed app file (no code, nothing personal), downloads it, and hands it to Android's installer,
 * which asks the user to confirm. Android only accepts it if it carries the same signing key.
 */
class Updater(private val context: Context, private val http: OkHttpClient) {
    private val _state = MutableStateFlow<UpdateState>(UpdateState.Idle)
    val state: StateFlow<UpdateState> = _state.asStateFlow()

    private val json = Json { ignoreUnknownKeys = true }
    private val prefs get() = context.getSharedPreferences("updater", Context.MODE_PRIVATE)

    val currentVersionName: String = packageInfo().versionName ?: "?"
    private val currentVersionCode: Long = packageInfo().let {
        if (Build.VERSION.SDK_INT >= 28) it.longVersionCode else @Suppress("DEPRECATION") it.versionCode.toLong()
    }

    private fun packageInfo() = context.packageManager.getPackageInfo(context.packageName, 0)

    /** Checks at most every few hours unless [force]d (the "Check for updates" button). */
    suspend fun check(force: Boolean = false) {
        val s = _state.value
        if (s is UpdateState.Downloading || s is UpdateState.Checking) return
        val last = prefs.getLong("last_check", 0)
        if (!force && System.currentTimeMillis() - last < CHECK_EVERY_MS) {
            // Still show a known update after the app restarts, without asking the network again.
            prefs.getString("latest", null)?.let(::parse)?.let(::publish)
            return
        }
        if (force) _state.value = UpdateState.Checking
        val result = runCatching {
            withContext(Dispatchers.IO) {
                http.newCall(Request.Builder().url("$BASE/version.json").build()).execute().use { r ->
                    check(r.isSuccessful) { "HTTP ${r.code}" }
                    r.body!!.string()
                }
            }
        }
        result.onSuccess { body ->
            val info = parse(body)
            prefs.edit().putLong("last_check", System.currentTimeMillis()).putString("latest", body).apply()
            if (info == null) {
                if (force) _state.value = UpdateState.Failed(null, "Couldn't read the update info")
            } else publish(info)
        }.onFailure {
            if (force) _state.value = UpdateState.Failed(null, "Couldn't reach the update page")
            else if (_state.value is UpdateState.Checking) _state.value = UpdateState.Idle
        }
    }

    private fun parse(body: String) = runCatching { json.decodeFromString<UpdateInfo>(body) }.getOrNull()

    private fun publish(info: UpdateInfo) {
        _state.value = if (info.versionCode > currentVersionCode) UpdateState.Available(info) else UpdateState.UpToDate
    }

    /** Android needs a one-time "Install unknown apps" switch for Daybook before it can install updates. */
    fun canInstall(): Boolean = Build.VERSION.SDK_INT < 26 || context.packageManager.canRequestPackageInstalls()

    fun openInstallPermission(): Intent =
        Intent(AndroidSettings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))

    /** Downloads the new version, then returns the installer screen to open (or null if it failed). */
    suspend fun download(info: UpdateInfo): Intent? {
        _state.value = UpdateState.Downloading(info, 0f)
        val dir = File(context.cacheDir, "updates").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        val file = File(dir, "Daybook-${info.versionName}.apk")
        val ok = runCatching {
            withContext(Dispatchers.IO) {
                http.newCall(Request.Builder().url("$BASE/Daybook.apk").build()).execute().use { r ->
                    check(r.isSuccessful) { "HTTP ${r.code}" }
                    val body = r.body!!
                    val total = body.contentLength().takeIf { it > 0 }
                    body.byteStream().use { input ->
                        file.outputStream().use { out ->
                            val buf = ByteArray(64 * 1024)
                            var done = 0L
                            var lastShown = 0f
                            while (true) {
                                val n = input.read(buf)
                                if (n < 0) break
                                out.write(buf, 0, n)
                                done += n
                                if (total != null) {
                                    val p = done.toFloat() / total
                                    if (p - lastShown >= 0.01f) {
                                        lastShown = p
                                        _state.value = UpdateState.Downloading(info, p)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        if (ok.isFailure) {
            file.delete()
            _state.value = UpdateState.Failed(info, "Download didn't finish")
            return null
        }
        _state.value = UpdateState.Available(info)
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
        return Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    companion object {
        /** Public page that holds only the installable app (the code stays private). */
        const val BASE = "https://github.com/gnelson1028/daybook-releases/releases/latest/download"
        private const val CHECK_EVERY_MS = 6 * 60 * 60 * 1000L
    }
}
