package com.aladdin.geniebox.feature.settings

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.storage.StorageManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.aladdin.geniebox.R
import com.aladdin.geniebox.app.AppLanguage
import com.aladdin.geniebox.data.repository.SettingsRepository
import com.aladdin.geniebox.data.storage.LocalDocumentsProvider
import com.aladdin.geniebox.ui.component.FocusableButton
import com.aladdin.geniebox.ui.theme.TextSecondary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

private const val TV_STUB_PACKAGE = "com.android.tv.frameworkpackagestubs"

fun hasSystemDocumentPicker(context: Context, action: String, type: String? = null): Boolean {
    val intent = Intent(action).apply { if (type != null) this.type = type }
    val resolved = intent.resolveActivity(context.packageManager)
    return resolved != null && resolved.packageName != TV_STUB_PACKAGE
}

/**
 * 共用 ROM 資料夾選取器：自動偵測 Android TV 是否缺少 SAF 選擇器並降級至本機資料夾瀏覽。
 */
@Composable
fun rememberRomFolderPicker(
    onFolderSelected: (Uri) -> Unit,
    onMessage: (String) -> Unit
): Pair<() -> Unit, () -> Unit> {
    val context = LocalContext.current
    var showLocalPicker by rememberSaveable { mutableStateOf(false) }
    var showFilePermission by rememberSaveable { mutableStateOf(false) }

    val safTreeLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) onFolderSelected(uri)
    }
    val fileAccessLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (LocalDocumentsProvider.hasAccess(context)) showLocalPicker = true
        else onMessage(AppLanguage.text(R.string.tv_permission_denied))
    }
    val legacyAccessLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) showLocalPicker = true
        else onMessage(AppLanguage.text(R.string.tv_permission_denied))
    }

    val openLocalFolder: () -> Unit = {
        if (LocalDocumentsProvider.hasAccess(context)) showLocalPicker = true
        else showFilePermission = true
    }

    val openSystemOrLocalFolder: () -> Unit = {
        if (!hasSystemDocumentPicker(context, Intent.ACTION_OPEN_DOCUMENT_TREE)) {
            openLocalFolder()
        } else {
            try {
                safTreeLauncher.launch(null)
            } catch (_: ActivityNotFoundException) {
                openLocalFolder()
            }
        }
    }

    if (showFilePermission) {
        AlertDialog(
            onDismissRequest = { showFilePermission = false },
            title = { Text(AppLanguage.text(R.string.tv_local_source)) },
            text = { Text(AppLanguage.text(R.string.tv_permission_explanation)) },
            confirmButton = {
                FocusableButton(
                    text = AppLanguage.text(R.string.tv_open_permission),
                    isPrimary = true,
                    onClick = {
                        showFilePermission = false
                        if (Build.VERSION.SDK_INT >= 30) {
                            try {
                                fileAccessLauncher.launch(
                                    Intent(
                                        Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                                        Uri.parse("package:${context.packageName}")
                                    )
                                )
                            } catch (_: ActivityNotFoundException) {
                                try {
                                    fileAccessLauncher.launch(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
                                } catch (_: ActivityNotFoundException) {
                                    onMessage(AppLanguage.text(R.string.tv_permission_unavailable))
                                }
                            }
                        } else {
                            legacyAccessLauncher.launch(android.Manifest.permission.READ_EXTERNAL_STORAGE)
                        }
                    }
                )
            },
            dismissButton = {
                FocusableButton(text = AppLanguage.text(R.string.tv_cancel), onClick = { showFilePermission = false })
            }
        )
    }

    if (showLocalPicker) {
        LocalFolderPicker(
            onDismiss = { showLocalPicker = false },
            onSelect = { folder ->
                try {
                    val uri = LocalDocumentsProvider.selectFolder(context, folder)
                    showLocalPicker = false
                    onFolderSelected(uri)
                } catch (_: Exception) {
                    onMessage(AppLanguage.text(R.string.tv_folder_unreadable))
                }
            }
        )
    }

    return openSystemOrLocalFolder to openLocalFolder
}

@Composable
fun LocalFolderPicker(onDismiss: () -> Unit, onSelect: (File) -> Unit) {
    val context = LocalContext.current
    val isTv = remember(context) { SettingsRepository.isTvDevice(context) }
    val firstFolderFocus = remember { FocusRequester() }
    var folder by remember { mutableStateOf<File?>(null) }
    var directories by remember { mutableStateOf<List<File>>(emptyList()) }
    var readable by remember { mutableStateOf(false) }
    var volumeNames by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    val listState = rememberLazyListState()
    LaunchedEffect(folder) {
        val result = withContext(Dispatchers.IO) {
            val current = folder
            if (current == null) {
                val volumes = if (Build.VERSION.SDK_INT >= 30) {
                    context.getSystemService(StorageManager::class.java).storageVolumes.mapNotNull { volume ->
                        volume.directory?.let { it to volume.getDescription(context) }
                    }
                } else {
                    (listOf(android.os.Environment.getExternalStorageDirectory()) + File("/storage").listFiles().orEmpty())
                        .map { it to it.name }
                }
                val available = volumes.filter { it.first.isDirectory && it.first.canRead() }
                    .distinctBy { it.first.canonicalPath }
                Triple(available.map { it.first }, false, available.associate { it.first.path to it.second })
            } else {
                current.listFiles()?.filter { it.isDirectory && !it.name.startsWith(".") }
                    ?.sortedBy { it.name.lowercase() }?.let { Triple(it, current.canRead(), emptyMap<String, String>()) }
                    ?: Triple(emptyList<File>(), false, emptyMap())
            }
        }
        directories = result.first
        readable = result.second
        volumeNames = result.third
        listState.scrollToItem(0)
    }
    LaunchedEffect(isTv, folder, directories) {
        if (isTv && directories.isNotEmpty()) {
            withFrameNanos { }
            withFrameNanos { }
            runCatching { firstFolderFocus.requestFocus() }
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = if (isTv) Modifier.widthIn(max = 720.dp).fillMaxWidth(0.9f) else Modifier,
        properties = DialogProperties(usePlatformDefaultWidth = !isTv),
        title = { Text(AppLanguage.text(R.string.tv_local_folder)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = folder?.path ?: AppLanguage.text(R.string.tv_storage_volumes),
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary
                )
                FocusableButton(
                    text = AppLanguage.text(R.string.tv_parent_folder),
                    enabled = folder != null,
                    onClick = {
                        folder = folder?.parentFile?.takeIf {
                            it.path.startsWith("/storage/") && it.path != "/storage/emulated"
                        }
                    }
                )
                LazyColumn(
                    Modifier.height(if (isTv) 220.dp else 240.dp).fillMaxWidth(),
                    state = listState,
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(directories, key = { it.path }) { child ->
                        FocusableButton(
                            text = volumeNames[child.path] ?: child.name,
                            modifier = Modifier.fillMaxWidth().then(
                                if (child == directories.first()) Modifier.focusRequester(firstFolderFocus) else Modifier
                            ),
                            onClick = { readable = false; folder = child }
                        )
                    }
                }
                if (folder != null && !readable) Text(AppLanguage.text(R.string.tv_folder_unreadable))
            }
        },
        confirmButton = {
            FocusableButton(
                text = AppLanguage.text(R.string.tv_use_folder),
                isPrimary = true,
                enabled = readable,
                onClick = { folder?.let(onSelect) }
            )
        },
        dismissButton = { FocusableButton(text = AppLanguage.text(R.string.tv_cancel), onClick = onDismiss) }
    )
}
