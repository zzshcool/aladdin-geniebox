package com.aladdin.geniebox.feature.settings

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Gamepad
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.documentfile.provider.DocumentFile
import com.aladdin.geniebox.BuildConfig
import com.aladdin.geniebox.R
import com.aladdin.geniebox.app.AppLanguage
import com.aladdin.geniebox.app.GenieApplication
import com.aladdin.geniebox.domain.model.PlatformType
import com.aladdin.geniebox.emulator.CoreRegistry
import com.aladdin.geniebox.input.RetroPadKey
import com.aladdin.geniebox.ui.component.ConsoleNavItem
import com.aladdin.geniebox.ui.component.ConsoleSettingRow
import com.aladdin.geniebox.ui.component.FocusableButton
import com.aladdin.geniebox.ui.component.VirtualGamepadOverlay
import com.aladdin.geniebox.ui.theme.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private enum class SettingsSection(val labelRes: Int, val icon: ImageVector) {
    FOLDERS(R.string.ux_section_folders, Icons.Default.FolderOpen),
    CONTROLS(R.string.ux_section_controls, Icons.Default.Gamepad),
    VIDEO(R.string.ux_section_video, Icons.Default.Tv),
    SAVES(R.string.ux_section_saves, Icons.Default.Save),
    APPEARANCE(R.string.settings_language_appearance, Icons.Default.Tune),
    ABOUT(R.string.ux_section_about, Icons.Default.Info)
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    onNavigateBack: () -> Unit
) {
    val app = GenieApplication.instance
    val context = LocalContext.current
    val currentLanguage = remember { AppLanguage.selectedTag(context) }
    val themeMode by app.settingsRepository.themeMode.collectAsState(initial = 0)
    val coroutineScope = rememberCoroutineScope()
    val isTvDevice = remember { app.settingsRepository.isTvDevice() }
    val hasSafTreePicker = remember(context) {
        hasSystemDocumentPicker(context, Intent.ACTION_OPEN_DOCUMENT_TREE)
    }

    var selectedSectionIndex by rememberSaveable { mutableIntStateOf(0) }
    val sections = remember { SettingsSection.entries }
    val activeSection = sections.getOrElse(selectedSectionIndex) { SettingsSection.FOLDERS }
    val sectionScroll = rememberLazyListState()
    LaunchedEffect(selectedSectionIndex) { sectionScroll.scrollToItem(0) }

    var touchPlatformId by rememberSaveable { mutableStateOf(PlatformType.SFC.id) }
    var touchLandscape by rememberSaveable { mutableStateOf(true) }
    val touchPlatform = PlatformType.fromId(touchPlatformId) ?: PlatformType.SFC
    val touchOpacity by remember(touchPlatform, touchLandscape) {
        app.settingsRepository.touchOpacity(touchPlatform, touchLandscape)
    }.collectAsState(initial = 0.65f)
    val touchScale by remember(touchPlatform, touchLandscape) {
        app.settingsRepository.touchScale(touchPlatform, touchLandscape)
    }.collectAsState(initial = 1f)
    val touchEdge by remember(touchPlatform, touchLandscape) {
        app.settingsRepository.touchEdgeInset(touchPlatform, touchLandscape)
    }.collectAsState(initial = 8f)
    val touchBottom by remember(touchPlatform, touchLandscape) {
        app.settingsRepository.touchBottomInset(touchPlatform, touchLandscape)
    }.collectAsState(initial = 12f)
    val touchVibration by remember(touchPlatform) {
        app.settingsRepository.touchVibration(touchPlatform)
    }.collectAsState(initial = true)

    var actionMessage by remember { mutableStateOf("") }
    var fileOperationRunning by remember { mutableStateOf(false) }
    var ps1BiosReady by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        ps1BiosReady = withContext(Dispatchers.IO) { app.coreRegistry.checkPs1BiosAvailable() }
    }
    var isScanning by remember { mutableStateOf(false) }
    val scanProgress by app.romScanner.progress.collectAsState()
    val introMode by app.settingsRepository.introMode.collectAsState(initial = 1)
    var controlEditor by remember { mutableStateOf(false) }
    var controlDraft by remember { mutableStateOf<Map<String, Triple<Float, Float, Float>>>(emptyMap()) }

    var mappingPlayer by remember { mutableStateOf<Int?>(null) }
    var mappingTarget by remember { mutableStateOf<String?>(null) }
    var mappingRevision by remember { mutableIntStateOf(0) }
    val mappingButtons = remember {
        listOf(
            RetroPadKey.A to "A", RetroPadKey.B to "B", RetroPadKey.X to "X", RetroPadKey.Y to "Y",
            RetroPadKey.L to "L", RetroPadKey.R to "R", RetroPadKey.L2 to "L2", RetroPadKey.R2 to "R2",
            RetroPadKey.L3 to "L3", RetroPadKey.R3 to "R3", RetroPadKey.SELECT to "SELECT", RetroPadKey.START to "START"
        )
    }
    DisposableEffect(Unit) { onDispose { app.inputManager.cancelButtonMapping() } }

    val exportBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/zip")
    ) { uri: Uri? ->
        if (uri != null && !fileOperationRunning) {
            fileOperationRunning = true
            coroutineScope.launch {
                val success = try {
                    withContext(Dispatchers.IO) {
                        context.contentResolver.openOutputStream(uri)?.use { os ->
                            app.storageManager.exportBackup(os)
                        } ?: false
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    false
                } finally {
                    fileOperationRunning = false
                }
                actionMessage = AppLanguage.text(
                    if (success) R.string.ui_saves_and_states_exported_successfully
                    else R.string.ui_export_failed_check_storage_access
                )
            }
        }
    }

    val importBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null && !fileOperationRunning) {
            fileOperationRunning = true
            coroutineScope.launch {
                val success = try {
                    withContext(Dispatchers.IO) {
                        context.contentResolver.openInputStream(uri)?.use { input ->
                            app.storageManager.importBackup(input)
                        } ?: false
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    false
                } finally {
                    fileOperationRunning = false
                }
                actionMessage = AppLanguage.text(
                    if (success) R.string.ui_backup_restored_successfully
                    else R.string.ui_import_failed_the_backup_may_be_damaged_or
                )
            }
        }
    }

    val importBiosLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null && !fileOperationRunning) {
            fileOperationRunning = true
            coroutineScope.launch {
                val success = try {
                    withContext(Dispatchers.IO) {
                        val name = DocumentFile.fromSingleUri(context, uri)?.name
                        val acceptedName = app.coreRegistry.cores[PlatformType.PS1]?.biosFiles
                            ?.firstOrNull { it.equals(name, ignoreCase = true) }
                            ?: return@withContext false
                        val bytes = context.contentResolver.openInputStream(uri)?.use { input ->
                            val data = ByteArray(CoreRegistry.PS1_BIOS_SIZE_BYTES)
                            var count = 0
                            while (count < data.size) {
                                val read = input.read(data, count, data.size - count)
                                if (read <= 0) return@use null
                                count += read
                            }
                            if (input.read() != -1) null else data
                        } ?: return@withContext false
                        app.storageManager.atomicWrite(File(app.storageManager.systemDir, acceptedName), bytes)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    false
                } finally {
                    fileOperationRunning = false
                }
                ps1BiosReady = withContext(Dispatchers.IO) { app.coreRegistry.checkPs1BiosAvailable() }
                actionMessage = AppLanguage.text(if (success) R.string.review_bios_imported else R.string.review_bios_failed)
            }
        }
    }

    val registerSource: (Uri) -> Unit = { uri ->
        coroutineScope.launch {
            try {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                )
            } catch (_: Exception) {
                // 若系統無法取得持久化權限，仍嘗試註冊當次來源
            }
            val sourceId = uri.lastPathSegment?.replace(":", "_") ?: "rom_source"
            val displayName = AppLanguage.text(R.string.ui_game_storage_value_62, sourceId)
            app.romSourceRepository.registerSource(sourceId, displayName, uri.toString())
            actionMessage = AppLanguage.text(R.string.ui_added_value_scanning_your_games, displayName)
            isScanning = true
            var scanError: String? = null
            try {
                val count = app.romScanner.scanSource(sourceId, uri) { prog ->
                    if (prog.isFinished && prog.error != null) scanError = prog.error
                    actionMessage = prog.error ?: AppLanguage.text(R.string.ui_scanning_value_games, prog.scannedCount)
                }
                actionMessage = scanError?.let { AppLanguage.text(R.string.ui_scan_failed_value, it) }
                    ?: AppLanguage.text(R.string.ui_scan_complete_value_games_found, count)
            } catch (e: CancellationException) {
                if (!kotlinx.coroutines.currentCoroutineContext().isActive) throw e
                actionMessage = ""
            } catch (e: Exception) {
                actionMessage = AppLanguage.text(R.string.ui_scan_failed_value, e.message)
            } finally {
                isScanning = false
            }
        }
    }

    val (openSystemOrLocalFolder, openLocalFolder) = rememberRomFolderPicker(
        onFolderSelected = registerSource,
        onMessage = { actionMessage = it }
    )

    val launchDocumentOpen: (Array<String>, (Array<String>) -> Unit) -> Unit = { mimeTypes, launcher ->
        if (!hasSystemDocumentPicker(context, Intent.ACTION_OPEN_DOCUMENT, mimeTypes.firstOrNull())) {
            actionMessage = AppLanguage.text(R.string.tv_file_picker_unavailable)
        } else {
            try {
                launcher(mimeTypes)
            } catch (_: ActivityNotFoundException) {
                actionMessage = AppLanguage.text(R.string.tv_file_picker_unavailable)
            }
        }
    }

    val playerProfiles by app.inputManager.playerProfiles.collectAsState()
    val sources by app.romSourceRepository.getAllSources().collectAsState(initial = emptyList())
    val currentAspect by app.settingsRepository.aspectRatioMode.collectAsState(initial = 0)
    val currentBilinear by app.settingsRepository.bilinearFilter.collectAsState(initial = false)
    val currentShaderMode by app.settingsRepository.shaderMode.collectAsState(initial = 0)
    val audioVolume by app.settingsRepository.audioVolume.collectAsState(initial = 1f)
    val showFpsHud by app.settingsRepository.showFpsHud.collectAsState(initial = false)
    val virtualGamepadMode by app.settingsRepository.virtualGamepadMode.collectAsState(initial = 0)
    val offerResume by app.settingsRepository.autoResume.collectAsState(initial = true)

    BackHandler(onBack = onNavigateBack)

    if (controlEditor) {
        androidx.compose.ui.window.Dialog(
            onDismissRequest = { controlEditor = false },
            properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)
        ) {
            BoxWithConstraints(Modifier.fillMaxSize().background(BgDark), contentAlignment = Alignment.Center) {
                val previewWidth = minOf(maxWidth, if (touchLandscape) maxHeight * 2 else maxHeight / 2)
                val previewHeight = if (touchLandscape) previewWidth / 2 else previewWidth * 2
                Box(Modifier.size(previewWidth, previewHeight)) {
                    VirtualGamepadOverlay(
                        platform = touchPlatform,
                        adapter = app.inputManager,
                        scale = touchScale,
                        edgeInset = touchEdge,
                        bottomInset = touchBottom,
                        layout = controlDraft,
                        editing = true,
                        onLayoutChange = { controlDraft = it },
                        onEditDone = {
                            coroutineScope.launch {
                                app.settingsRepository.setControlLayout(touchPlatform, touchLandscape, null, controlDraft)
                                controlEditor = false
                            }
                        }
                    )
                }
            }
        }
    }

    if (mappingPlayer != null) {
        val player = mappingPlayer!!
        fun closeMapping() {
            app.inputManager.cancelButtonMapping()
            mappingTarget = null
            mappingPlayer = null
        }
        AlertDialog(
            onDismissRequest = { closeMapping() },
            title = { Text(AppLanguage.text(R.string.play_mapping_title, player)) },
            text = {
                Column(
                    Modifier.heightIn(max = 300.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(AppLanguage.text(R.string.play_mapping_hint), color = TextSecondary)
                    mappingTarget?.let {
                        Text(AppLanguage.text(R.string.play_mapping_press, it), color = AladdinGold)
                    }
                    mappingButtons.forEach { (key, label) ->
                        val physical = remember(player, key, mappingRevision) {
                            app.inputManager.mappedButtonName(player, key)
                        }
                        FocusableButton(
                            text = "$label · $physical",
                            modifier = Modifier.fillMaxWidth(),
                            isPrimary = mappingTarget == label,
                            enabled = mappingTarget == null,
                            onClick = {
                                mappingTarget = label
                                app.inputManager.beginButtonMapping(player, key) {
                                    mappingTarget = null
                                    mappingRevision++
                                }
                            }
                        )
                    }
                }
            },
            confirmButton = {
                FocusableButton(text = AppLanguage.text(R.string.play_mapping_done), isPrimary = true, onClick = { closeMapping() })
            },
            dismissButton = {
                TextButton(onClick = {
                    app.inputManager.cancelButtonMapping()
                    app.inputManager.resetButtonMapping(player)
                    mappingTarget = null
                    mappingRevision++
                }) { Text(AppLanguage.text(R.string.play_mapping_reset)) }
            }
        )
    }

    val settingsContent: @Composable (Modifier) -> Unit = { contentModifier ->
        LazyColumn(
            state = sectionScroll,
            modifier = contentModifier,
            contentPadding = PaddingValues(
                horizontal = if (isTvDevice) 32.dp else 16.dp,
                vertical = if (isTvDevice) 20.dp else 16.dp
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (isTvDevice) {
                item {
                    Text(
                        text = AppLanguage.text(activeSection.labelRes),
                        style = MaterialTheme.typography.headlineMedium,
                        color = TextPrimary,
                        modifier = Modifier.padding(bottom = 6.dp)
                    )
                }
            }

            if (actionMessage.isNotEmpty() && (!isTvDevice || scanProgress?.isFinished != false)) {
                item {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 780.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(MaterialTheme.colorScheme.primaryContainer)
                            .padding(horizontal = 14.dp, vertical = 12.dp)
                    ) {
                        Text(
                            text = actionMessage,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                }
            }

            scanProgress?.takeIf {
                !isTvDevice || (activeSection == SettingsSection.FOLDERS && (!it.isFinished || (it.error != null && actionMessage.isEmpty())))
            }?.let { progress ->
                item {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 780.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(CardDark)
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = progress.error ?: AppLanguage.text(
                                if (progress.isFinished) R.string.ui_scan_complete_value_games_found
                                else R.string.ui_scanning_value_games,
                                progress.scannedCount
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextPrimary
                        )
                        if (!progress.isFinished) {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = AladdinGold)
                            Text(progress.currentFile, style = MaterialTheme.typography.labelMedium, color = TextSecondary, maxLines = 1)
                            FocusableButton(
                                text = AppLanguage.text(R.string.opt_cancel_scan),
                                onClick = { app.romScanner.cancelScan() }
                            )
                        }
                    }
                }
            }

            when (activeSection) {
                SettingsSection.FOLDERS -> {
                    item {
                        Column(
                            modifier = Modifier.fillMaxWidth().widthIn(max = 780.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            ConsoleSettingRow(
                                title = AppLanguage.text(R.string.ui_game_folders),
                                subtitle = AppLanguage.text(R.string.ui_add_a_game_folder_from_your_phone_usb),
                                trailing = {
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        FocusableButton(
                                            text = AppLanguage.text(R.string.ui_add_game_folder),
                                            isPrimary = true,
                                            enabled = !isScanning && scanProgress?.isFinished != false,
                                            onClick = openSystemOrLocalFolder
                                        )
                                        if (hasSafTreePicker) {
                                            FocusableButton(
                                                text = AppLanguage.text(R.string.tv_local_source),
                                                enabled = !isScanning && scanProgress?.isFinished != false,
                                                onClick = openLocalFolder
                                            )
                                        }
                                    }
                                }
                            )

                            if (sources.isEmpty()) {
                                Text(
                                    text = AppLanguage.text(R.string.ui_no_game_folders_yet_use_the_button_above),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = TextSecondary,
                                    modifier = Modifier.padding(horizontal = 4.dp)
                                )
                            } else {
                                sources.forEach { src ->
                                    ConsoleSettingRow(
                                        title = src.displayName,
                                        subtitle = AppLanguage.text(
                                            if (src.isConnected) R.string.ui_status_online else R.string.ui_status_disconnected
                                        ),
                                        trailing = {
                                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                FocusableButton(
                                                    text = if (isScanning || scanProgress?.isFinished == false)
                                                        AppLanguage.text(R.string.ui_scanning)
                                                    else AppLanguage.text(R.string.ui_rescan),
                                                    enabled = !isScanning && scanProgress?.isFinished != false,
                                                    onClick = {
                                                        if (!isScanning && scanProgress?.isFinished != false) {
                                                            isScanning = true
                                                            coroutineScope.launch {
                                                                actionMessage = AppLanguage.text(R.string.ui_scanning_value, src.displayName)
                                                                var scanError: String? = null
                                                                try {
                                                                    val count = app.romScanner.scanSource(src.id, Uri.parse(src.treeUri)) { prog ->
                                                                        if (prog.isFinished && prog.error != null) scanError = prog.error
                                                                        actionMessage = prog.error ?: AppLanguage.text(
                                                                            R.string.ui_value_games_found, prog.scannedCount
                                                                        )
                                                                    }
                                                                    actionMessage = scanError?.let {
                                                                        AppLanguage.text(R.string.ui_scan_failed_value, it)
                                                                    } ?: AppLanguage.text(
                                                                        R.string.ui_scan_complete_value_games_found, count
                                                                    )
                                                                } catch (e: CancellationException) {
                                                                    if (!kotlinx.coroutines.currentCoroutineContext().isActive) throw e
                                                                    actionMessage = ""
                                                                } catch (e: Exception) {
                                                                    actionMessage = AppLanguage.text(R.string.ui_scan_failed_value, e.message)
                                                                } finally {
                                                                    isScanning = false
                                                                }
                                                            }
                                                        }
                                                    }
                                                )
                                                FocusableButton(
                                                    text = AppLanguage.text(R.string.ui_remove_folder),
                                                    enabled = !isScanning && scanProgress?.isFinished != false,
                                                    onClick = {
                                                        coroutineScope.launch {
                                                            app.romSourceRepository.removeSource(src.id)
                                                            actionMessage = AppLanguage.text(R.string.ui_removed_value, src.displayName)
                                                        }
                                                    }
                                                )
                                            }
                                        }
                                    )
                                }
                            }

                            ConsoleSettingRow(
                                title = "PS1 BIOS",
                                subtitle = AppLanguage.text(
                                    if (ps1BiosReady) R.string.ui_ready_original_bios
                                    else R.string.ui_original_bios_missing_using_hle_fallback
                                ) + " · " + AppLanguage.text(R.string.review_bios_hint),
                                trailing = {
                                    FocusableButton(
                                        text = AppLanguage.text(R.string.review_import_bios),
                                        enabled = !fileOperationRunning,
                                        onClick = { launchDocumentOpen(arrayOf("*/*"), importBiosLauncher::launch) }
                                    )
                                }
                            )
                        }
                    }
                }

                SettingsSection.CONTROLS -> {
                    item {
                        Column(
                            modifier = Modifier.fillMaxWidth().widthIn(max = 780.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            ConsoleSettingRow(
                                title = AppLanguage.text(R.string.ui_controller_assignment_p1_p4),
                                subtitle = AppLanguage.text(R.string.ui_connect_usb_bluetooth_or_receiver_based_controllers_press),
                                trailing = {
                                    FocusableButton(
                                        text = AppLanguage.text(R.string.ui_rescan_controllers),
                                        onClick = {
                                            app.inputManager.refreshConnectedDevices()
                                            actionMessage = AppLanguage.text(R.string.ui_input_devices_rescanned)
                                        }
                                    )
                                }
                            )

                            FlowRow(
                                modifier = Modifier.fillMaxWidth(),
                                maxItemsInEachRow = 2,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                playerProfiles.forEach { p ->
                                    Row(
                                        modifier = Modifier
                                            .weight(1f)
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(CardDark)
                                            .padding(14.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Column(Modifier.weight(1f).padding(end = 10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                            Text(
                                                text = AppLanguage.text(R.string.ui_player_value, p.playerId),
                                                style = MaterialTheme.typography.titleMedium,
                                                color = if (p.isConnected) AccentGreen else TextSecondary
                                            )
                                            Text(
                                                text = p.deviceName.ifBlank {
                                                    AppLanguage.text(if (p.isConnected) R.string.ui_game_controller else R.string.ui_unassigned)
                                                },
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = TextPrimary,
                                                maxLines = 1
                                            )
                                        }
                                        FocusableButton(
                                            text = AppLanguage.text(R.string.play_button_mapping),
                                            enabled = p.isConnected,
                                            onClick = { mappingPlayer = p.playerId }
                                        )
                                    }
                                }
                            }

                            // 觸控虛擬手把設定僅在手機／平板顯示，TV 端不顯示無效觸控滑桿
                            if (!isTvDevice) {
                                Spacer(Modifier.height(4.dp))
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(CardDark)
                                        .padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Text(
                                        text = AppLanguage.text(R.string.ui_touch_controls),
                                        style = MaterialTheme.typography.titleMedium,
                                        color = TextPrimary
                                    )
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        val gamepadModes = listOf(
                                            AppLanguage.text(R.string.ui_auto_hidden_on_tv),
                                            AppLanguage.text(R.string.ui_always_show),
                                            AppLanguage.text(R.string.ui_always_hide)
                                        )
                                        gamepadModes.forEachIndexed { idx, label ->
                                            FocusableButton(
                                                text = label,
                                                isPrimary = virtualGamepadMode == idx,
                                                onClick = {
                                                    coroutineScope.launch { app.settingsRepository.setVirtualGamepadMode(idx) }
                                                }
                                            )
                                        }
                                    }
                                    ScrollableTabRow(
                                        selectedTabIndex = touchPlatform.ordinal,
                                        containerColor = CardDark,
                                        edgePadding = 0.dp,
                                        divider = {}
                                    ) {
                                        PlatformType.entries.forEach { platform ->
                                            Tab(
                                                selected = platform == touchPlatform,
                                                onClick = { touchPlatformId = platform.id },
                                                text = { Text(AppLanguage.platformName(platform)) }
                                            )
                                        }
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        listOf(true to R.string.control_landscape, false to R.string.control_portrait)
                                            .forEach { (landscape, label) ->
                                                FilterChip(
                                                    selected = touchLandscape == landscape,
                                                    onClick = { touchLandscape = landscape },
                                                    label = { Text(AppLanguage.text(label)) }
                                                )
                                            }
                                    }
                                    TouchControlSlider(AppLanguage.text(R.string.ux_control_opacity), touchOpacity, 0.2f..1f, 100f, "%") {
                                        coroutineScope.launch { app.settingsRepository.setTouchOpacity(touchPlatform, it, touchLandscape) }
                                    }
                                    TouchControlSlider(AppLanguage.text(R.string.ux_control_scale), touchScale, 0.75f..1.4f, 100f, "%") {
                                        coroutineScope.launch { app.settingsRepository.setTouchScale(touchPlatform, it, touchLandscape) }
                                    }
                                    TouchControlSlider(AppLanguage.text(R.string.ux_control_edge), touchEdge, 0f..64f, 1f, "dp") {
                                        coroutineScope.launch { app.settingsRepository.setTouchPosition(touchPlatform, it, touchBottom, touchLandscape) }
                                    }
                                    TouchControlSlider(AppLanguage.text(R.string.ux_control_bottom), touchBottom, 0f..72f, 1f, "dp") {
                                        coroutineScope.launch { app.settingsRepository.setTouchPosition(touchPlatform, touchEdge, it, touchLandscape) }
                                    }
                                    Row(
                                        Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(AppLanguage.text(R.string.ux_control_vibration), color = TextPrimary)
                                        Switch(checked = touchVibration, onCheckedChange = {
                                            coroutineScope.launch { app.settingsRepository.setTouchVibration(touchPlatform, it) }
                                        })
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        FocusableButton(
                                            text = AppLanguage.text(R.string.opt_edit_controls),
                                            isPrimary = true,
                                            onClick = {
                                                coroutineScope.launch {
                                                    controlDraft = app.settingsRepository.controlLayout(touchPlatform, touchLandscape).first()
                                                    app.inputManager.releaseAllInputs()
                                                    controlEditor = true
                                                }
                                            }
                                        )
                                        FocusableButton(
                                            text = AppLanguage.text(R.string.ux_reset_controls),
                                            onClick = {
                                                coroutineScope.launch {
                                                    app.settingsRepository.resetTouchControls(touchPlatform, touchLandscape)
                                                    app.settingsRepository.resetControlLayout(touchPlatform, touchLandscape)
                                                }
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                SettingsSection.VIDEO -> {
                    item {
                        Column(
                            modifier = Modifier.fillMaxWidth().widthIn(max = 780.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(CardDark)
                                    .padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Text(
                                    text = AppLanguage.text(R.string.ui_aspect_ratio),
                                    style = MaterialTheme.typography.titleMedium,
                                    color = TextPrimary
                                )
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    listOf(
                                        AppLanguage.text(R.string.ui_original_default),
                                        AppLanguage.text(R.string.ui_integer_scaling),
                                        AppLanguage.text(R.string.ui_stretch_to_screen)
                                    ).forEachIndexed { idx, label ->
                                        FocusableButton(
                                            text = label,
                                            isPrimary = currentAspect == idx,
                                            onClick = {
                                                coroutineScope.launch {
                                                    app.settingsRepository.setAspectRatioMode(idx)
                                                    app.emulatorSession.setAspectRatioMode(idx)
                                                }
                                            }
                                        )
                                    }
                                }
                            }

                            ConsoleSettingRow(
                                title = AppLanguage.text(R.string.ui_smoothing),
                                subtitle = AppLanguage.text(
                                    if (currentBilinear) R.string.ui_bilinear_smoothing_on
                                    else R.string.ui_nearest_neighbor_pixels_off
                                ),
                                trailing = {
                                    Switch(
                                        checked = currentBilinear,
                                        onCheckedChange = { next ->
                                            coroutineScope.launch {
                                                app.settingsRepository.setBilinearFilter(next)
                                                app.emulatorSession.setFilterMode(next)
                                            }
                                        }
                                    )
                                }
                            )

                            ConsoleSettingRow(
                                title = AppLanguage.text(R.string.ui_show_fps_hud),
                                trailing = {
                                    Switch(
                                        checked = showFpsHud,
                                        onCheckedChange = { next ->
                                            coroutineScope.launch { app.settingsRepository.setShowFpsHud(next) }
                                        }
                                    )
                                }
                            )

                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(CardDark)
                                    .padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Text(
                                    text = AppLanguage.text(R.string.opt_shader),
                                    style = MaterialTheme.typography.titleMedium,
                                    color = TextPrimary
                                )
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    listOf(
                                        R.string.opt_shader_off,
                                        R.string.opt_shader_crt,
                                        R.string.opt_shader_lcd
                                    ).forEachIndexed { mode, labelRes ->
                                        FocusableButton(
                                            text = AppLanguage.text(labelRes),
                                            isPrimary = currentShaderMode == mode,
                                            onClick = {
                                                coroutineScope.launch {
                                                    app.settingsRepository.setShaderMode(mode)
                                                    app.emulatorSession.setShaderMode(mode)
                                                }
                                            }
                                        )
                                    }
                                }
                            }

                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(CardDark)
                                    .padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Text(
                                    text = AppLanguage.text(R.string.opt_volume),
                                    style = MaterialTheme.typography.titleMedium,
                                    color = TextPrimary
                                )
                                com.aladdin.geniebox.ui.component.ConsoleVolumeControls(
                                    volume = audioVolume,
                                    onVolumeChange = { next ->
                                        coroutineScope.launch {
                                            app.settingsRepository.setAudioVolume(next)
                                            app.emulatorSession.setAudioVolume(next)
                                        }
                                    }
                                )
                            }
                        }
                    }
                }

                SettingsSection.SAVES -> {
                    item {
                        Column(
                            modifier = Modifier.fillMaxWidth().widthIn(max = 780.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            ConsoleSettingRow(
                                title = AppLanguage.text(R.string.play_offer_resume),
                                subtitle = AppLanguage.text(R.string.play_auto_save_hint),
                                trailing = {
                                    Switch(
                                        checked = offerResume,
                                        onCheckedChange = { enabled ->
                                            coroutineScope.launch { app.settingsRepository.setAutoResume(enabled) }
                                        }
                                    )
                                }
                            )

                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(CardDark)
                                    .padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Text(
                                    text = AppLanguage.text(R.string.ui_saves_and_backups),
                                    style = MaterialTheme.typography.titleMedium,
                                    color = TextPrimary
                                )
                                Text(
                                    text = AppLanguage.text(R.string.ui_game_saves_and_save_states_stay_in_internal),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = TextSecondary
                                )
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    FocusableButton(
                                        text = AppLanguage.text(R.string.ui_export_save_backup),
                                        enabled = !fileOperationRunning,
                                        onClick = {
                                            if (!hasSystemDocumentPicker(context, Intent.ACTION_CREATE_DOCUMENT, "application/zip")) {
                                                actionMessage = AppLanguage.text(R.string.tv_file_picker_unavailable)
                                            } else {
                                                try {
                                                    exportBackupLauncher.launch("genie_backup_${System.currentTimeMillis()}.zip")
                                                } catch (_: ActivityNotFoundException) {
                                                    actionMessage = AppLanguage.text(R.string.tv_file_picker_unavailable)
                                                }
                                            }
                                        }
                                    )
                                    FocusableButton(
                                        text = AppLanguage.text(R.string.ui_restore_zip_backup),
                                        enabled = !fileOperationRunning,
                                        onClick = {
                                            launchDocumentOpen(
                                                arrayOf("application/zip", "application/x-zip-compressed", "*/*"),
                                                importBackupLauncher::launch
                                            )
                                        }
                                    )
                                    FocusableButton(
                                        text = AppLanguage.text(R.string.ui_clear_rom_cache),
                                        onClick = {
                                            val bytes = app.storageManager.clearRomStagingCache()
                                            actionMessage = AppLanguage.text(
                                                R.string.ui_freed_value_mb_of_cache,
                                                bytes / (1024 * 1024)
                                            )
                                        }
                                    )
                                }
                            }
                        }
                    }
                }

                SettingsSection.APPEARANCE -> {
                    item {
                        Column(
                            modifier = Modifier.fillMaxWidth().widthIn(max = 780.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            ConsoleSettingRow(
                                title = AppLanguage.text(R.string.settings_language),
                                trailing = {
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        FocusableButton(
                                            text = AppLanguage.text(R.string.language_chinese),
                                            isPrimary = currentLanguage == AppLanguage.CHINESE,
                                            onClick = { AppLanguage.selectAndRecreate(context, AppLanguage.CHINESE) }
                                        )
                                        FocusableButton(
                                            text = AppLanguage.text(R.string.language_simplified_chinese),
                                            isPrimary = currentLanguage == AppLanguage.SIMPLIFIED_CHINESE,
                                            onClick = { AppLanguage.selectAndRecreate(context, AppLanguage.SIMPLIFIED_CHINESE) }
                                        )
                                        FocusableButton(
                                            text = AppLanguage.text(R.string.language_english),
                                            isPrimary = currentLanguage == AppLanguage.ENGLISH,
                                            onClick = { AppLanguage.selectAndRecreate(context, AppLanguage.ENGLISH) }
                                        )
                                    }
                                }
                            )

                            ConsoleSettingRow(
                                title = AppLanguage.text(R.string.settings_theme),
                                trailing = {
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        listOf(R.string.theme_system, R.string.theme_light, R.string.theme_dark)
                                            .forEachIndexed { mode, label ->
                                                FocusableButton(
                                                    text = AppLanguage.text(label),
                                                    isPrimary = themeMode == mode,
                                                    onClick = {
                                                        coroutineScope.launch { app.settingsRepository.setThemeMode(mode) }
                                                    }
                                                )
                                            }
                                    }
                                }
                            )

                            ConsoleSettingRow(
                                title = AppLanguage.text(R.string.opt_intro_frequency),
                                trailing = {
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        listOf(R.string.opt_intro_always, R.string.opt_intro_daily, R.string.opt_intro_off)
                                            .forEachIndexed { mode, label ->
                                                FocusableButton(
                                                    text = AppLanguage.text(label),
                                                    isPrimary = introMode == mode,
                                                    onClick = {
                                                        coroutineScope.launch { app.settingsRepository.setIntroMode(mode) }
                                                    }
                                                )
                                            }
                                    }
                                }
                            )
                        }
                    }
                }

                SettingsSection.ABOUT -> {
                    item {
                        Column(
                            modifier = Modifier.fillMaxWidth().widthIn(max = 780.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            ConsoleSettingRow(
                                title = AppLanguage.text(R.string.ui_about_aladdin_geniebox),
                                subtitle = "v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
                                trailing = { AppUpdateCheck(manual = true) }
                            )
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(CardDark)
                                    .padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = AppLanguage.text(R.string.ui_project_license_gnu_general_public_license_v3_0),
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = TextPrimary
                                )
                                Text(
                                    text = AppLanguage.text(R.string.ui_emulator_cores_fceumm_gpl_2_0_gambatte_gpl),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = TextSecondary
                                )
                                Text(
                                    text = AppLanguage.text(R.string.ui_works_offline_with_no_ads_or_telemetry_no),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = TextSecondary
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (isTvDevice) {
        // TV 端雙欄設定頁：左側精簡分類導覽，右側單欄清爽設定列
        Row(modifier = Modifier.fillMaxSize().background(BgDark)) {
            Column(
                modifier = Modifier
                    .width(236.dp)
                    .fillMaxHeight()
                    .background(RailBg)
                    .padding(horizontal = 14.dp, vertical = 18.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                ConsoleNavItem(
                    label = AppLanguage.text(R.string.ui_back_to_library),
                    selected = false,
                    icon = Icons.AutoMirrored.Filled.ArrowBack,
                    onClick = onNavigateBack
                )
                HorizontalDivider(
                    modifier = Modifier.padding(vertical = 8.dp, horizontal = 8.dp),
                    color = DividerDark.copy(alpha = 0.45f)
                )
                sections.forEachIndexed { idx, section ->
                    ConsoleNavItem(
                        label = AppLanguage.text(section.labelRes),
                        selected = selectedSectionIndex == idx,
                        icon = section.icon,
                        onClick = { selectedSectionIndex = idx }
                    )
                }
            }

            settingsContent(Modifier.weight(1f).fillMaxHeight())
        }
    } else {
        Scaffold(
            containerColor = BgDark,
            topBar = {
                Column(Modifier.background(BgDark)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = AppLanguage.text(R.string.ui_settings),
                            style = MaterialTheme.typography.headlineMedium,
                            color = TextPrimary
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (scanProgress?.isFinished == false) {
                                TextButton(onClick = { app.romScanner.cancelScan() }) {
                                    Text(AppLanguage.text(R.string.opt_cancel_scan))
                                }
                            }
                            FocusableButton(
                                text = AppLanguage.text(R.string.ui_back_to_library),
                                onClick = onNavigateBack
                            )
                        }
                    }
                    ScrollableTabRow(
                        selectedTabIndex = selectedSectionIndex,
                        containerColor = BgDark,
                        contentColor = AladdinGold,
                        edgePadding = 12.dp,
                        divider = {}
                    ) {
                        sections.forEachIndexed { idx, section ->
                            Tab(
                                selected = selectedSectionIndex == idx,
                                onClick = { selectedSectionIndex = idx },
                                text = { Text(AppLanguage.text(section.labelRes)) }
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            settingsContent(Modifier.fillMaxSize().padding(innerPadding))
        }
    }
}

@Composable
private fun TouchControlSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    multiplier: Float = 1f,
    unit: String,
    onCommit: (Float) -> Unit
) {
    var draft by remember(value) { mutableFloatStateOf(value) }
    Column {
        Text("$label: ${(draft * multiplier).toInt()}$unit", style = MaterialTheme.typography.bodyMedium, color = TextSecondary)
        Slider(
            modifier = Modifier.semantics { contentDescription = label },
            value = draft.coerceIn(range.start, range.endInclusive),
            onValueChange = { draft = it },
            valueRange = range,
            onValueChangeFinished = { onCommit(draft) }
        )
    }
}
