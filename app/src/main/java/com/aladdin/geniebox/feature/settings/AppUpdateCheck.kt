package com.aladdin.geniebox.feature.settings

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import com.aladdin.geniebox.R
import com.aladdin.geniebox.app.AppLanguage
import com.aladdin.geniebox.ui.component.FocusableButton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.URL
import javax.net.ssl.HttpsURLConnection

private const val STORE_URL = "https://apkpure.com/p/com.aladdin.geniebox"
private const val CHECK_INTERVAL_MS = 86_400_000L
private const val RETRY_INTERVAL_MS = 3_600_000L
private val checkLock = Mutex()
private val versionPattern = Regex("""\d{1,9}(?:\.\d{1,9}){1,5}""")
private val latestHeading = Regex("""<h2\b[^>]*>\s*(?:What(?:'|&#39;|&apos;|&#x27;)s New in the )?Latest Version\s+(${versionPattern.pattern})\s*</h2>""", RegexOption.IGNORE_CASE)

private fun isNewer(remote: String, installed: String): Boolean {
    require(versionPattern.matches(remote) && versionPattern.matches(installed))
    val latest = remote.split('.').map(String::toInt)
    val current = installed.split('.').map(String::toInt)
    for (index in 0 until maxOf(latest.size, current.size)) {
        val comparison = latest.getOrElse(index) { 0 }.compareTo(current.getOrElse(index) { 0 })
        if (comparison != 0) return comparison > 0
    }
    return false
}

private fun fetchLatestVersion(): String {
    val connection = URL(STORE_URL).openConnection() as HttpsURLConnection
    try {
        connection.connectTimeout = 6_000
        connection.readTimeout = 6_000
        connection.setRequestProperty("Accept-Language", "en")
        if (connection.responseCode != 200 || connection.url.host !in setOf("apkpure.com", "www.apkpure.com")) {
            throw IOException("APKPure unavailable")
        }
        connection.inputStream.bufferedReader(Charsets.UTF_8).use { reader ->
            val html = StringBuilder()
            val buffer = CharArray(8192)
            while (html.length < 2_000_000) {
                val count = reader.read(buffer)
                if (count < 0) break
                html.append(buffer, 0, count)
            }
            return latestHeading.find(html)?.groupValues?.get(1)
                ?: throw IOException("Latest version heading not found")
        }
    } finally {
        connection.disconnect()
    }
}

@Composable
internal fun AppUpdateCheck(manual: Boolean = false, showAutomaticPrompt: Boolean = false) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var checking by remember { mutableStateOf(false) }
    var latest by remember { mutableStateOf<String?>(null) }
    var message by remember { mutableStateOf<Int?>(null) }
    suspend fun check() {
        checking = true
        try {
            val result = withContext(Dispatchers.IO) {
                checkLock.withLock {
                    val prefs = context.getSharedPreferences("app_update", Context.MODE_PRIVATE)
                    val now = System.currentTimeMillis()
                    if (!manual && (
                            now - prefs.getLong("last_success", 0L) in 0L until CHECK_INTERVAL_MS ||
                                now - prefs.getLong("last_failure", 0L) in 0L until RETRY_INTERVAL_MS
                            )
                    ) {
                        return@withLock null
                    }
                    try {
                        val remote = fetchLatestVersion()
                        prefs.edit().putLong("last_success", now).remove("last_failure").apply()
                        @Suppress("DEPRECATION")
                        val installed = context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()
                        if (isNewer(remote, installed)) remote else null
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        prefs.edit().putLong("last_failure", now).apply()
                        throw e
                    }
                }
            }
            if (result != null) latest = result
            else if (manual) message = R.string.update_current
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) {
            if (manual) message = R.string.update_unavailable
        } finally {
            checking = false
        }
    }

    if (manual) {
        FocusableButton(AppLanguage.text(if (checking) R.string.update_checking else R.string.update_check),
            enabled = !checking, onClick = { scope.launch { check() } })
    } else {
        LaunchedEffect(Unit) { check() }
    }

    val available = latest
    val status = message
    if ((manual || showAutomaticPrompt) && (available != null || status != null)) {
        val dismiss = { latest = null; message = null }
        AlertDialog(
            onDismissRequest = dismiss,
            title = { Text(AppLanguage.text(R.string.update_check)) },
            text = { Text(if (available != null) AppLanguage.text(R.string.update_available, available)
                else AppLanguage.text(status ?: R.string.update_unavailable)) },
            confirmButton = {
                if (available != null || status == R.string.update_unavailable) {
                    FocusableButton(AppLanguage.text(R.string.update_open_store), onClick = {
                        try {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(STORE_URL)))
                            dismiss()
                        } catch (_: android.content.ActivityNotFoundException) {
                            Toast.makeText(context, STORE_URL, Toast.LENGTH_LONG).show()
                        }
                    })
                }
            },
            dismissButton = { FocusableButton(AppLanguage.text(R.string.update_close), onClick = dismiss) }
        )
    }
}
