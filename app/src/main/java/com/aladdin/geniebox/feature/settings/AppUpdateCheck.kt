package com.aladdin.geniebox.feature.settings

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.aladdin.geniebox.R
import com.aladdin.geniebox.app.AppLanguage
import com.aladdin.geniebox.ui.component.FocusableButton
import com.aladdin.geniebox.ui.theme.AccentRed
import com.aladdin.geniebox.ui.theme.TextSecondary
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.URL
import java.net.URLEncoder
import javax.net.ssl.HttpsURLConnection

private const val STORE_URL = "https://apkpure.com/p/com.aladdin.geniebox"
private const val DRIVE_FOLDER_ID = "1elTKk-wbZjLEm1w9u70cKhlouj9YSTEw"
private const val DRIVE_FOLDER_URL = "https://drive.google.com/drive/folders/$DRIVE_FOLDER_ID"
private const val DRIVE_EMBED_URL = "https://drive.google.com/embeddedfolderview?id=$DRIVE_FOLDER_ID#list"
private const val CHECK_INTERVAL_MS = 86_400_000L
private const val RETRY_INTERVAL_MS = 3_600_000L
private const val MAX_HTML_CHARS = 2_000_000
private const val MAX_APK_BYTES = 512L * 1024 * 1024
private const val MAX_REDIRECTS = 5

private val checkLock = Mutex()
private val versionPattern = Regex("""\d{1,9}(?:\.\d{1,9}){1,5}""")
private val latestHeading = Regex(
    """<h2\b[^>]*>\s*(?:What(?:'|&#39;|&apos;|&#x27;)s New in the )?Latest Version\s+(${versionPattern.pattern})\s*</h2>""",
    RegexOption.IGNORE_CASE
)
private val driveFileIdPattern = Regex("""^[A-Za-z0-9_-]{10,128}$""")
private val driveTitlePattern = Regex(
    """<div\b[^>]*class="[^"]*\bflip-entry-title\b[^"]*"[^>]*>([^<]+)</div>""",
    RegexOption.IGNORE_CASE
)
private val driveApkVersionPattern = Regex(
    """(?<![\d.])v?(\d{1,4}(?:\.\d{1,4}){1,3})(?!(?:\d|\.\d))""",
    RegexOption.IGNORE_CASE
)
private val hiddenInputPattern = Regex(
    """<input\b[^>]*type="hidden"[^>]*name="([^"]+)"[^>]*value="([^"]*)"[^>]*>""",
    RegexOption.IGNORE_CASE
)
private val formActionPattern = Regex(
    """<form\b[^>]*id="download-form"[^>]*action="([^"]+)"[^>]*>""",
    RegexOption.IGNORE_CASE
)
private val confirmParamPattern = Regex("""confirm=([0-9A-Za-z_-]+)""")

internal enum class UpdateSource { APKPURE, GOOGLE_DRIVE }

internal data class UpdateCandidate(
    val version: String,
    val source: UpdateSource,
    val url: String,
    val fileId: String? = null
)

internal fun isNewer(remote: String, installed: String): Boolean {
    if (!versionPattern.matches(remote) || !versionPattern.matches(installed)) return false
    val latest = remote.split('.').map(String::toInt)
    val current = installed.split('.').map(String::toInt)
    for (index in 0 until maxOf(latest.size, current.size)) {
        val comparison = latest.getOrElse(index) { 0 }.compareTo(current.getOrElse(index) { 0 })
        if (comparison != 0) return comparison > 0
    }
    return false
}

internal fun isAllowedDriveDownloadHost(host: String): Boolean {
    val lower = host.lowercase()
    return lower == "drive.google.com" ||
        lower == "drive.usercontent.google.com" ||
        lower.endsWith(".googleusercontent.com")
}

private fun readLimitedText(connection: HttpsURLConnection, maxChars: Int): String {
    connection.inputStream.bufferedReader(Charsets.UTF_8).use { reader ->
        val sb = StringBuilder()
        val buffer = CharArray(8192)
        while (sb.length < maxChars) {
            val count = reader.read(buffer)
            if (count < 0) break
            sb.append(buffer, 0, minOf(count, maxChars - sb.length))
        }
        return sb.toString()
    }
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
        val html = readLimitedText(connection, MAX_HTML_CHARS)
        return latestHeading.find(html)?.groupValues?.get(1)
            ?: throw IOException("Latest version heading not found")
    } finally {
        connection.disconnect()
    }
}

internal fun parseDriveFolder(html: String): UpdateCandidate? {
    var best: UpdateCandidate? = null
    val chunks = html.split("""id="entry-""")
    for (i in 1 until chunks.size) {
        val chunk = chunks[i]
        val endId = chunk.indexOf('"')
        if (endId <= 0) continue
        val fileId = chunk.substring(0, endId)
        if (!driveFileIdPattern.matches(fileId)) continue
        val title = driveTitlePattern.find(chunk)?.groupValues?.get(1)?.trim() ?: continue
        if (!title.endsWith(".apk", ignoreCase = true)) continue
        val version = driveApkVersionPattern.find(title)?.groupValues?.get(1) ?: continue
        if (best == null || isNewer(version, best.version)) {
            best = UpdateCandidate(
                version = version,
                source = UpdateSource.GOOGLE_DRIVE,
                url = "https://drive.google.com/file/d/$fileId/view",
                fileId = fileId
            )
        }
    }
    return best
}

private fun fetchLatestDriveUpdate(): UpdateCandidate? {
    val connection = URL(DRIVE_EMBED_URL).openConnection() as HttpsURLConnection
    try {
        connection.connectTimeout = 6_000
        connection.readTimeout = 6_000
        connection.instanceFollowRedirects = true
        if (connection.responseCode != 200 || connection.url.host.lowercase() != "drive.google.com") {
            throw IOException("Google Drive unavailable")
        }
        val html = readLimitedText(connection, MAX_HTML_CHARS)
        if (!html.contains("flip-entries")) {
            throw IOException("Google Drive folder format unrecognized")
        }
        return parseDriveFolder(html)
    } finally {
        connection.disconnect()
    }
}

private fun fetchBestUpdate(installed: String): UpdateCandidate? {
    var anySucceeded = false
    val apkPureVersion = try {
        val version = fetchLatestVersion()
        anySucceeded = true
        version
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    val driveCandidate = try {
        val candidate = fetchLatestDriveUpdate()
        anySucceeded = true
        candidate
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    if (!anySucceeded) {
        throw IOException("All update sources unavailable")
    }

    val apkPureCandidate = apkPureVersion
        ?.takeIf { isNewer(it, installed) }
        ?.let { UpdateCandidate(it, UpdateSource.APKPURE, STORE_URL) }

    val validDriveCandidate = driveCandidate?.takeIf { isNewer(it.version, installed) }

    // 兩邊皆有新版時永遠取較新版；同版時優先導向 APKPure
    return when {
        apkPureCandidate != null && validDriveCandidate != null ->
            if (isNewer(validDriveCandidate.version, apkPureCandidate.version)) validDriveCandidate
            else apkPureCandidate
        apkPureCandidate != null -> apkPureCandidate
        validDriveCandidate != null -> validDriveCandidate
        else -> null
    }
}

private fun openDriveDownloadConnection(startUrl: String): HttpsURLConnection {
    var currentUrl = URL(startUrl)
    repeat(MAX_REDIRECTS) {
        if (!currentUrl.protocol.equals("https", ignoreCase = true) ||
            !isAllowedDriveDownloadHost(currentUrl.host)
        ) {
            throw IOException("Blocked unsafe redirect host")
        }
        val connection = currentUrl.openConnection() as HttpsURLConnection
        connection.connectTimeout = 10_000
        connection.readTimeout = 20_000
        connection.instanceFollowRedirects = false
        val code = connection.responseCode
        if (code in 300..399) {
            val location = connection.getHeaderField("Location")
            connection.disconnect()
            if (location.isNullOrBlank()) throw IOException("Empty redirect location")
            currentUrl = URL(currentUrl, location)
        } else {
            if (code != 200) {
                connection.disconnect()
                throw IOException("HTTP $code")
            }
            return connection
        }
    }
    throw IOException("Too many redirects")
}

private fun buildConfirmUrl(html: String, fileId: String): String? {
    val formAction = formActionPattern.find(html)?.groupValues?.get(1)?.replace("&amp;", "&")
    if (formAction != null) {
        val params = hiddenInputPattern.findAll(html).joinToString("&") { match ->
            val name = URLEncoder.encode(match.groupValues[1], "UTF-8")
            val value = URLEncoder.encode(match.groupValues[2], "UTF-8")
            "$name=$value"
        }
        val separator = if (formAction.contains('?')) "&" else "?"
        val target = if (params.isNotEmpty()) "$formAction$separator$params" else formAction
        val url = runCatching { URL(target) }.getOrNull() ?: return null
        if (url.protocol.equals("https", ignoreCase = true) && isAllowedDriveDownloadHost(url.host)) {
            return target
        }
    }
    val confirmToken = confirmParamPattern.find(html)?.groupValues?.get(1) ?: return null
    return "https://drive.usercontent.google.com/download?id=$fileId&export=download&confirm=$confirmToken"
}

private fun isZipHeader(file: File): Boolean {
    if (!file.exists() || file.length() < 4L) return false
    val header = ByteArray(4)
    file.inputStream().use { if (it.read(header) != 4) return false }
    return header[0] == 0x50.toByte() &&
        header[1] == 0x4B.toByte() &&
        header[2] == 0x03.toByte() &&
        header[3] == 0x04.toByte()
}

private suspend fun downloadAndVerifyDriveApk(
    context: Context,
    candidate: UpdateCandidate,
    installedVersion: String,
    onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit
): File {
    val fileId = candidate.fileId ?: throw IOException("Missing Drive file ID")
    val updatesDir = File(context.cacheDir, "updates").apply { mkdirs() }
    updatesDir.listFiles()?.forEach { it.delete() }

    val partFile = File(updatesDir, "aladdin-geniebox-v${candidate.version}.apk.part")
    val finalFile = File(updatesDir, "aladdin-geniebox-v${candidate.version}.apk")
    val initialUrl = "https://drive.usercontent.google.com/download?id=$fileId&export=download&confirm=t"

    var connection = openDriveDownloadConnection(initialUrl)
    try {
        val contentType = connection.contentType.orEmpty().lowercase()
        if (contentType.contains("text/html")) {
            val html = readLimitedText(connection, 262_144)
            connection.disconnect()
            val confirmUrl = buildConfirmUrl(html, fileId)
                ?: throw IOException("Google Drive virus-scan confirmation could not be parsed")
            connection = openDriveDownloadConnection(confirmUrl)
            if (connection.contentType.orEmpty().lowercase().contains("text/html")) {
                throw IOException("Google Drive returned HTML instead of APK")
            }
        }

        val totalBytes = connection.contentLengthLong
        if (totalBytes > MAX_APK_BYTES) {
            throw IOException("APK exceeds safety size limit")
        }

        connection.inputStream.use { input ->
            FileOutputStream(partFile).use { output ->
                val buffer = ByteArray(32 * 1024)
                var downloaded = 0L
                var lastReported = 0L
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val count = input.read(buffer)
                    if (count < 0) break
                    downloaded += count
                    if (downloaded > MAX_APK_BYTES) {
                        throw IOException("APK exceeds safety size limit")
                    }
                    output.write(buffer, 0, count)
                    if (downloaded - lastReported >= 128 * 1024L || (totalBytes > 0L && downloaded >= totalBytes)) {
                        lastReported = downloaded
                        onProgress(downloaded, totalBytes)
                    }
                }
                if (lastReported != downloaded) {
                    onProgress(downloaded, totalBytes)
                }
                output.fd.sync()
            }
        }
    } catch (e: Throwable) {
        partFile.delete()
        throw e
    } finally {
        connection.disconnect()
    }

    if (!isZipHeader(partFile)) {
        partFile.delete()
        throw IOException("Downloaded file is not a valid APK archive")
    }

    @Suppress("DEPRECATION")
    val archiveInfo = context.packageManager.getPackageArchiveInfo(partFile.absolutePath, 0)
    val archiveVersion = archiveInfo?.versionName.orEmpty()
    if (archiveInfo == null ||
        archiveInfo.packageName != context.packageName ||
        archiveVersion.isBlank() ||
        isNewer(installedVersion, archiveVersion)
    ) {
        partFile.delete()
        throw IOException("Downloaded APK package or version verification failed")
    }

    if (!partFile.renameTo(finalFile)) {
        partFile.delete()
        throw IOException("Failed to finalize downloaded APK")
    }
    return finalFile
}

private fun launchApkInstaller(context: Context, apkFile: File): Boolean = try {
    val apkUri = FileProvider.getUriForFile(
        context,
        "${context.packageName}.fileprovider",
        apkFile
    )
    val installIntent = Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(apkUri, "application/vnd.android.package-archive")
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    context.startActivity(installIntent)
    true
} catch (_: Exception) {
    false
}

private fun openUrlInBrowser(context: Context, url: String) {
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    } catch (_: ActivityNotFoundException) {
        Toast.makeText(context, url, Toast.LENGTH_LONG).show()
    }
}

private fun formatMegabytes(bytes: Long): String =
    String.format(java.util.Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))

@Composable
internal fun AppUpdateCheck(manual: Boolean = false, showAutomaticPrompt: Boolean = false) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var checking by remember { mutableStateOf(false) }
    var latest by remember { mutableStateOf<UpdateCandidate?>(null) }
    var message by remember { mutableStateOf<Int?>(null) }
    var downloading by remember { mutableStateOf(false) }
    var downloadedBytes by remember { mutableLongStateOf(0L) }
    var totalBytes by remember { mutableLongStateOf(-1L) }
    var downloadError by remember { mutableStateOf<Int?>(null) }
    var downloadJob by remember { mutableStateOf<Job?>(null) }
    var pendingInstallFile by remember { mutableStateOf<File?>(null) }

    val installPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        val file = pendingInstallFile ?: return@rememberLauncherForActivityResult
        if (context.packageManager.canRequestPackageInstalls()) {
            pendingInstallFile = null
            if (launchApkInstaller(context, file)) {
                latest = null
                message = null
                downloadError = null
            } else {
                downloadError = R.string.update_download_failed
            }
        } else {
            downloadError = R.string.update_install_permission_needed
        }
    }

    fun installOrRequestPermission(apkFile: File) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !context.packageManager.canRequestPackageInstalls()) {
            pendingInstallFile = apkFile
            downloadError = R.string.update_install_permission_needed
            try {
                installPermissionLauncher.launch(
                    Intent(
                        Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:${context.packageName}")
                    )
                )
            } catch (_: ActivityNotFoundException) {
                pendingInstallFile = null
                downloadError = R.string.update_install_permission_needed
            }
            return
        }
        if (launchApkInstaller(context, apkFile)) {
            latest = null
            message = null
            downloadError = null
        } else {
            downloadError = R.string.update_download_failed
        }
    }

    fun startDriveDownload(candidate: UpdateCandidate) {
        if (downloading) return
        val cachedPending = pendingInstallFile
        if (cachedPending != null && cachedPending.exists()) {
            installOrRequestPermission(cachedPending)
            return
        }
        downloading = true
        downloadedBytes = 0L
        totalBytes = -1L
        downloadError = null
        downloadJob = scope.launch {
            try {
                @Suppress("DEPRECATION")
                val installed = context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()
                val apkFile = withContext(Dispatchers.IO) {
                    downloadAndVerifyDriveApk(context, candidate, installed) { downloaded, total ->
                        downloadedBytes = downloaded
                        totalBytes = total
                    }
                }
                installOrRequestPermission(apkFile)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                downloadError = R.string.update_download_failed
            } finally {
                downloading = false
                downloadJob = null
            }
        }
    }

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
                        @Suppress("DEPRECATION")
                        val installed = context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()
                        val best = fetchBestUpdate(installed)
                        prefs.edit().putLong("last_success", now).remove("last_failure").apply()
                        best
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        prefs.edit().putLong("last_failure", now).apply()
                        throw e
                    }
                }
            }
            if (result != null) {
                latest = result
                downloadError = null
                pendingInstallFile = null
            } else if (manual) {
                message = R.string.update_current
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            if (manual) message = R.string.update_unavailable
        } finally {
            checking = false
        }
    }

    if (manual) {
        FocusableButton(
            text = AppLanguage.text(if (checking) R.string.update_checking else R.string.update_check),
            enabled = !checking && !downloading,
            onClick = { scope.launch { check() } }
        )
    } else {
        LaunchedEffect(Unit) { check() }
    }

    val available = latest
    val status = message
    if ((manual || showAutomaticPrompt) && (available != null || status != null)) {
        val dismiss: () -> Unit = {
            if (!downloading) {
                latest = null
                message = null
                downloadError = null
                pendingInstallFile = null
            }
        }
        AlertDialog(
            onDismissRequest = dismiss,
            title = { Text(AppLanguage.text(R.string.update_check)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (available != null) {
                        val promptRes = if (available.source == UpdateSource.GOOGLE_DRIVE) {
                            R.string.update_available_drive
                        } else {
                            R.string.update_available
                        }
                        Text(AppLanguage.text(promptRes, available.version))
                        if (downloading) {
                            Text(
                                text = AppLanguage.text(R.string.update_downloading, available.version),
                                style = MaterialTheme.typography.bodyMedium,
                                color = TextSecondary
                            )
                            if (totalBytes > 0L) {
                                LinearProgressIndicator(
                                    progress = { (downloadedBytes.toFloat() / totalBytes).coerceIn(0f, 1f) },
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Text(
                                    text = "${formatMegabytes(downloadedBytes)} / ${formatMegabytes(totalBytes)}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = TextSecondary
                                )
                            } else {
                                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                                Text(
                                    text = formatMegabytes(downloadedBytes),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = TextSecondary
                                )
                            }
                        }
                        downloadError?.let { errRes ->
                            Text(
                                text = AppLanguage.text(errRes),
                                style = MaterialTheme.typography.bodyMedium,
                                color = AccentRed
                            )
                        }
                    } else {
                        Text(AppLanguage.text(status ?: R.string.update_unavailable))
                    }
                }
            },
            confirmButton = {
                when {
                    downloading -> {
                        FocusableButton(
                            text = AppLanguage.text(R.string.update_cancel),
                            onClick = { downloadJob?.cancel() }
                        )
                    }
                    available != null && available.source == UpdateSource.GOOGLE_DRIVE -> {
                        FocusableButton(
                            text = AppLanguage.text(R.string.update_download_install),
                            isPrimary = true,
                            onClick = { startDriveDownload(available) }
                        )
                    }
                    available != null || status == R.string.update_unavailable -> {
                        FocusableButton(
                            text = AppLanguage.text(R.string.update_open_store),
                            isPrimary = true,
                            onClick = {
                                openUrlInBrowser(context, available?.url ?: STORE_URL)
                                dismiss()
                            }
                        )
                    }
                }
            },
            dismissButton = {
                if (!downloading) {
                    if (available?.source == UpdateSource.GOOGLE_DRIVE && downloadError != null) {
                        FocusableButton(
                            text = AppLanguage.text(R.string.update_open_drive),
                            onClick = {
                                openUrlInBrowser(context, available.url.ifBlank { DRIVE_FOLDER_URL })
                                dismiss()
                            }
                        )
                    } else {
                        FocusableButton(
                            text = AppLanguage.text(R.string.update_close),
                            onClick = dismiss
                        )
                    }
                }
            }
        )
    }
}
