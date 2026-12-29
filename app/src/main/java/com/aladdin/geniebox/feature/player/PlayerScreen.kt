package com.aladdin.geniebox.feature.player

import com.aladdin.geniebox.R
import com.aladdin.geniebox.app.AppLanguage
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.PixelCopy
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.content.ActivityNotFoundException
import android.content.Intent
import java.io.File
import java.util.UUID
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.first
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.aladdin.geniebox.app.GenieApplication
import com.aladdin.geniebox.domain.model.EmulationSessionState
import com.aladdin.geniebox.domain.model.Game
import com.aladdin.geniebox.data.repository.CheatEntry
import com.aladdin.geniebox.data.repository.SaveRepository
import com.aladdin.geniebox.emulator.EmulatorSession
import com.aladdin.geniebox.feature.settings.hasSystemDocumentPicker
import com.aladdin.geniebox.input.InputManager
import com.aladdin.geniebox.input.InputMode
import com.aladdin.geniebox.ui.component.FocusableButton
import com.aladdin.geniebox.ui.component.VirtualGamepadOverlay
import com.aladdin.geniebox.ui.theme.*
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellationException
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester

@Composable
fun PlayerScreen(
    game: Game,
    resumeDirectly: Boolean = false,
    onExitGame: () -> Unit
) {
    val app = GenieApplication.instance
    val coroutineScope = rememberCoroutineScope()
    var gameSurface by remember { mutableStateOf<SurfaceView?>(null) }
    val core = app.coreRegistry.cores[game.platform]
    val availableSaves by remember(game.id) { app.saveRepository.getAvailableSavesForGame(game.id) }.collectAsState(initial = emptyList())
    val compatibleSaves = remember(availableSaves, core) {
        availableSaves.filter { SaveRepository.isCompatible(it, core) }
    }
    val playbackSpeed by app.emulatorSession.playbackSpeed.collectAsState()
    val muteFastForward by app.emulatorSession.muteFastForward.collectAsState()
    val nesReduceSlowdown by app.emulatorSession.nesReduceSlowdown.collectAsState()
    var showResumePrompt by remember(game.id) { mutableStateOf(false) }
    var resumeTimestamp by remember(game.id) { mutableLongStateOf(0L) }

    val sessionState by app.emulatorSession.sessionState.collectAsState()
    val showFpsHud by app.settingsRepository.showFpsHud.collectAsState(initial = false)
    val landscape = androidx.compose.ui.platform.LocalConfiguration.current.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
    val touchOpacity by remember(game.platform, landscape) { app.settingsRepository.touchOpacity(game.platform, landscape) }.collectAsState(initial = 0.65f)
    val touchScale by remember(game.platform, landscape) { app.settingsRepository.touchScale(game.platform, landscape) }.collectAsState(initial = 1.0f)
    val touchVibration by remember(game.platform) { app.settingsRepository.touchVibration(game.platform) }.collectAsState(initial = true)

    val touchEdgeInset by remember(game.platform, landscape) { app.settingsRepository.touchEdgeInset(game.platform, landscape) }.collectAsState(initial = 8f)
    val touchBottomInset by remember(game.platform, landscape) { app.settingsRepository.touchBottomInset(game.platform, landscape) }.collectAsState(initial = 12f)
    val savedLayout by remember(game.id, landscape) { app.settingsRepository.controlLayout(game.platform, landscape, game.id) }
        .collectAsState(initial = emptyMap())
    var editingControls by remember { mutableStateOf(false) }
    var draftLayout by remember(game.id, landscape) { mutableStateOf<Map<String, Triple<Float, Float, Float>>>(emptyMap()) }
    val gameAspect by remember(game.id) { app.settingsRepository.gameAspectRatio(game.id) }.collectAsState(initial = 0)
    val gameFilter by remember(game.id) { app.settingsRepository.gameFilter(game.id) }.collectAsState(initial = false)
    val gameShader by remember(game.id) { app.settingsRepository.gameShaderMode(game.id) }.collectAsState(initial = 0)
    val resolutionScale by remember(game.id) { app.settingsRepository.gameResolutionScale(game.id) }.collectAsState(initial = 1)
    val audioVolume by app.settingsRepository.audioVolume.collectAsState(initial = 1f)
    val rewindEnabled by remember(game.id) { app.settingsRepository.rewindEnabled(game.id) }.collectAsState(initial = false)
    val frameSkip by remember(game.id) { app.settingsRepository.frameSkip(game.id) }.collectAsState(initial = false)
    val rewindReady by app.emulatorSession.rewindReady.collectAsState()
    val context = LocalContext.current
    var cheats by remember(game.id) { mutableStateOf<List<CheatEntry>>(emptyList()) }
    var showAddCheatDialog by remember { mutableStateOf(false) }
    var newCheatName by remember { mutableStateOf("") }
    var newCheatCode by remember { mutableStateOf("") }
    LaunchedEffect(game.id) {
        cheats = app.cheatRepository.loadCheats(game.id)
    }


    val playerProfiles by app.inputManager.playerProfiles.collectAsState()
    val hasPhysicalGamepad = remember(playerProfiles) {
        playerProfiles.any { it.isConnected }
    }
    val virtualGamepadMode by app.settingsRepository.virtualGamepadMode.collectAsState(initial = 1)
    val isTvDevice = remember { app.settingsRepository.isTvDevice() }

    var showPauseMenu by remember { mutableStateOf(false) }
    var selectedSaveSlot by remember { mutableIntStateOf(1) }
    var pausePage by remember { mutableStateOf(PauseSubPage.ROOT) }
    var pendingOverwriteSlot by remember { mutableStateOf<Int?>(null) }
    var pendingResetConfirm by remember { mutableStateOf(false) }
    var pauseStatusText by remember { mutableStateOf("") }
    var operationInProgress by remember { mutableStateOf(false) }
    val checkpointSaving by app.emulatorSession.checkpointSaving.collectAsState()
    val menuBusy = operationInProgress || checkpointSaving
    var allowDiscard by remember { mutableStateOf(false) }
    val resumeFocusRequester = remember { FocusRequester() }
    val subPageBackFocusRequester = remember { FocusRequester() }
    val failedBackFocusRequester = remember { FocusRequester() }
    var totalDiscs by remember { mutableIntStateOf(0) }
    var currentDiscIndex by remember { mutableIntStateOf(0) }

    suspend fun saveWithPreview(slot: Int, stop: Boolean): Boolean = withContext(kotlinx.coroutines.NonCancellable) {
        app.emulatorSession.awaitPausedFrame()
        val previousPreview = availableSaves.firstOrNull { it.coreId == core?.coreId && it.slotIndex == slot }?.thumbnailPath
        val saveStartedAt = System.currentTimeMillis()
        val previewDir = withContext(Dispatchers.IO) { app.storageManager.getStateDir(core?.coreId ?: "unknown", game.id) }
        val preview = captureSavePreview(gameSurface, previewDir)
        var previewSaved = false
        try {
            val success = if (stop) {
                val result = app.emulatorSession.stopGame(forceDiscard = false, thumbnailPath = preview)
                previewSaved = app.saveRepository.getSavesForGame(game.id).first().any {
                    it.coreId == core?.coreId && it.slotIndex == 0 && it.timestamp >= saveStartedAt && it.thumbnailPath == preview
                }
                if (!result.success) {
                    pauseStatusText = AppLanguage.text(R.string.ui_save_failed_value_retry_or_leave_without_saving, result.errorMessage)
                }
                result.success
            } else {
                app.emulatorSession.saveManualState(slot, thumbnailPath = preview).also { previewSaved = it }
            }
            if (previewSaved && previousPreview != null) withContext(Dispatchers.IO) { File(previousPreview).delete() }
            success
        } finally {
            if (!previewSaved && preview != null) withContext(kotlinx.coroutines.NonCancellable + Dispatchers.IO) { File(preview).delete() }
        }
    }

    val shouldShowVirtualGamepad = remember(virtualGamepadMode, hasPhysicalGamepad, showPauseMenu, isTvDevice) {
        if (isTvDevice || showPauseMenu) return@remember false
        when (virtualGamepadMode) {
            1 -> true // 強制顯示 (手機外接手把仍可觸控)
            2 -> false // 強制隱藏
            else -> { // 自動：TV 預設隱藏；手機在未接手把時顯示
                if (isTvDevice) false else !hasPhysicalGamepad
            }
        }
    }


    fun runMenuOperation(saving: Boolean = false, action: suspend () -> Unit) {
        if (menuBusy) return
        operationInProgress = true
        coroutineScope.launch {
            try {
                action()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                pauseStatusText = AppLanguage.text(R.string.ux_action_failed, e.localizedMessage ?: "")
                if (saving) allowDiscard = true
            } finally {
                operationInProgress = false
            }
        }
    }

    fun saveSlot(slot: Int) {
        runMenuOperation(saving = true) {
            val ok = saveWithPreview(slot, stop = false)
            allowDiscard = !ok
            pauseStatusText = if (ok) AppLanguage.text(R.string.ui_saved_to_slot_value, slot)
                else AppLanguage.text(R.string.ui_save_failed_not_enough_space_or_unsupported_core)
        }
    }

    suspend fun persistCheats(updated: List<CheatEntry>, message: String? = null) {
        val saved = app.cheatRepository.saveCheats(game.id, updated)
        if (saved) {
            cheats = updated
            app.emulatorSession.applyCheats(updated)
            if (message != null) pauseStatusText = message
        } else {
            pauseStatusText = AppLanguage.text(R.string.ux_action_failed, "")
        }
    }

    fun updateCheats(updated: List<CheatEntry>, message: String? = null) {
        runMenuOperation {
            persistCheats(updated, message)
        }
    }

    val importCheatLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            coroutineScope.launch {
                // 等待由 OpenDocument 觸發的背景 checkpoint 完成，避免被 menuBusy 靜默略過
                app.emulatorSession.checkpointSaving.first { !it }
                runMenuOperation {
                    val result = withContext(Dispatchers.IO) {
                        val maxBytes = 1024 * 1024
                        var tooLarge = false
                        val bytes = context.contentResolver.openInputStream(uri)?.use { input ->
                            val buffer = ByteArray(8192)
                            val out = java.io.ByteArrayOutputStream()
                            var total = 0
                            while (true) {
                                val read = input.read(buffer)
                                if (read < 0) break
                                total += read
                                if (total > maxBytes) {
                                    tooLarge = true
                                    return@use null
                                }
                                out.write(buffer, 0, read)
                            }
                            out.toByteArray()
                        }
                        if (tooLarge) null to true
                        else (bytes?.let { app.cheatRepository.parseChtFile(it.toString(Charsets.UTF_8)) } ?: emptyList()) to false
                    }
                    val (parsed, tooLarge) = result
                    if (tooLarge) {
                        pauseStatusText = AppLanguage.text(R.string.opt_cheat_import_too_large)
                    } else if (parsed.isNullOrEmpty()) {
                        pauseStatusText = AppLanguage.text(R.string.opt_cheat_import_empty)
                    } else {
                        val seenCodes = cheats.map { it.code.trim().lowercase() }.toMutableSet()
                        val uniqueNew = parsed.filter { seenCodes.add(it.code.trim().lowercase()) }
                        if (uniqueNew.isEmpty()) {
                            pauseStatusText = AppLanguage.text(R.string.opt_cheat_imported, 0)
                        } else {
                            persistCheats(cheats + uniqueNew, AppLanguage.text(R.string.opt_cheat_imported, uniqueNew.size))
                        }
                    }
                }
            }
        }
    }

    fun resumeAndClosePauseMenu(): Boolean {
        val resumed = app.emulatorSession.resume()
        if (resumed) {
            showPauseMenu = false
        }
        return resumed
    }

    fun exitFromPlayer(forceDiscard: Boolean = true) {
        if (menuBusy) return
        runMenuOperation {
            app.emulatorSession.stopGame(forceDiscard = forceDiscard)
            showPauseMenu = false
            showResumePrompt = false
            onExitGame()
        }
    }

    fun quickAction(action: Int) {
        if (menuBusy || editingControls ||
            (sessionState !is EmulationSessionState.Running && sessionState !is EmulationSessionState.Paused)
        ) return
        app.emulatorSession.pause()
        showPauseMenu = true
        runMenuOperation(saving = action == InputManager.SHORTCUT_QUICK_SAVE) {
            val ok = when (action) {
                InputManager.SHORTCUT_QUICK_SAVE -> saveWithPreview(1, stop = false)
                InputManager.SHORTCUT_QUICK_LOAD -> app.emulatorSession.loadManualState(1)
                InputManager.SHORTCUT_REWIND -> app.emulatorSession.rewind()
                else -> false
            }
            if (ok) {
                resumeAndClosePauseMenu()
            } else {
                pauseStatusText = AppLanguage.text(R.string.opt_quick_failed)
            }
        }
    }
    val shortcut by rememberUpdatedState<(Int) -> Unit> { quickAction(it) }
    DisposableEffect(game.id) {
        app.inputManager.gameShortcutHandler = { shortcut(it) }
        onDispose { app.inputManager.gameShortcutHandler = null }
    }

    // 統一由工作階段與覆蓋層狀態決定輸入模式，避免失敗頁或載入中被遊戲吃掉按鍵
    LaunchedEffect(
        sessionState,
        showPauseMenu,
        showResumePrompt,
        editingControls,
        showAddCheatDialog,
        pendingOverwriteSlot,
        pendingResetConfirm
    ) {
        val mode = when {
            sessionState is EmulationSessionState.Failed ||
                sessionState is EmulationSessionState.Preparing ||
                sessionState is EmulationSessionState.Loading ||
                sessionState is EmulationSessionState.Stopping ||
                sessionState is EmulationSessionState.Idle -> {
                if (showPauseMenu) showPauseMenu = false
                InputMode.UI_NAVIGATION
            }
            showPauseMenu || showResumePrompt || editingControls || showAddCheatDialog ||
                pendingOverwriteSlot != null || pendingResetConfirm ||
                sessionState is EmulationSessionState.Paused -> InputMode.PAUSE_MENU
            else -> InputMode.IN_GAME
        }
        app.inputManager.setInputMode(mode)
    }

    LaunchedEffect(sessionState is EmulationSessionState.Failed) {
        if (sessionState is EmulationSessionState.Failed && isTvDevice) {
            withFrameNanos { }
            runCatching { failedBackFocusRequester.requestFocus() }
        }
    }

    LaunchedEffect(showPauseMenu, sessionState) {
        if (showPauseMenu && (sessionState is EmulationSessionState.Running || sessionState is EmulationSessionState.Paused)) {
            pausePage = PauseSubPage.ROOT
            totalDiscs = app.emulatorSession.getDiskCount()
            val actualIndex = app.emulatorSession.getCurrentDiskIndex()
            if (actualIndex >= 0) currentDiscIndex = actualIndex
        }
    }

    LaunchedEffect(showPauseMenu, pausePage, sessionState) {
        if (!isTvDevice || !showPauseMenu) return@LaunchedEffect
        if (sessionState !is EmulationSessionState.Running && sessionState !is EmulationSessionState.Paused) return@LaunchedEffect
        withFrameNanos { }
        when (pausePage) {
            PauseSubPage.ROOT -> runCatching { resumeFocusRequester.requestFocus() }
            PauseSubPage.SAVES, PauseSubPage.OPTIONS, PauseSubPage.CHEATS ->
                runCatching { subPageBackFocusRequester.requestFocus() }
        }
    }

    // 啟動遊戲
    LaunchedEffect(game.id) {
        if (app.emulatorSession.pauseActiveGame(game.id)) {
            showPauseMenu = true
            return@LaunchedEffect
        }
        app.emulatorSession.setPlaybackSpeed(app.settingsRepository.gameSpeed(game.id).first())
        app.emulatorSession.setMuteFastForward(app.settingsRepository.muteFastForward.first())
        val resumeSave = app.saveRepository.getAvailableSavesForGame(game.id).first().firstOrNull {
            SaveRepository.isCompatible(it, core, slotIndex = 0)
        }
        if (resumeDirectly && resumeSave != null) {
            app.emulatorSession.startGame(game, autoLoadResumeState = true)
        } else if (app.settingsRepository.autoResume.first() && resumeSave != null) {
            resumeTimestamp = resumeSave.timestamp
            showResumePrompt = true
        } else {
            app.emulatorSession.startGame(game, autoLoadResumeState = false)
        }
    }

    LaunchedEffect(sessionState) {
        if (sessionState is EmulationSessionState.Paused && !operationInProgress &&
            app.emulatorSession.sessionState.value is EmulationSessionState.Paused) {
            showPauseMenu = true
        }
    }

    LaunchedEffect(game.id) {
        app.emulatorSession.checkpointError.collect { error ->
            if (error != null) {
                pauseStatusText = error
                allowDiscard = true
            }
        }
    }

    LaunchedEffect(game.id) {
        app.inputManager.disconnections.collect { player ->
            if (app.emulatorSession.sessionState.value is EmulationSessionState.Running) {
                app.emulatorSession.pause()
                pauseStatusText = AppLanguage.text(R.string.play_controller_disconnected, player)
                showPauseMenu = true
            }
        }
    }

    // 返回鍵攔截：依目前覆蓋層與工作階段決定動作，載入與失敗頁禁止開啟暫停選單
    BackHandler {
        if (editingControls) { editingControls = false; return@BackHandler }
        if (showAddCheatDialog) { showAddCheatDialog = false; return@BackHandler }
        if (pendingOverwriteSlot != null) { pendingOverwriteSlot = null; return@BackHandler }
        if (pendingResetConfirm) { pendingResetConfirm = false; return@BackHandler }
        if (menuBusy) return@BackHandler
        if (showResumePrompt) {
            showResumePrompt = false
            onExitGame()
            return@BackHandler
        }
        when (sessionState) {
            is EmulationSessionState.Failed, is EmulationSessionState.Idle -> {
                exitFromPlayer(forceDiscard = true)
            }
            is EmulationSessionState.Preparing,
            is EmulationSessionState.Loading,
            is EmulationSessionState.Stopping -> {
                // 載入／準備／停止中禁止進入暫停選單，等待當前流程結束
            }
            is EmulationSessionState.Running -> {
                app.emulatorSession.pause()
                showPauseMenu = true
            }
            is EmulationSessionState.Paused -> {
                if (showPauseMenu) {
                    if (pausePage != PauseSubPage.ROOT) {
                        pausePage = PauseSubPage.ROOT
                    } else {
                        resumeAndClosePauseMenu()
                    }
                } else {
                    showPauseMenu = true
                }
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        // 原生 SurfaceView 彩現視窗
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { context ->
                SurfaceView(context).apply {
                    gameSurface = this
                    holder.addCallback(object : SurfaceHolder.Callback {
                        override fun surfaceCreated(holder: SurfaceHolder) {
                            app.emulatorSession.setSurface(holder.surface)
                        }

                        override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
                            app.emulatorSession.setSurface(holder.surface)
                        }

                        override fun surfaceDestroyed(holder: SurfaceHolder) {
                            app.emulatorSession.surfaceDestroyed()
                        }
                    })
                }
            }
        )

        // 手機虛擬手把覆蓋 (依設備模式、外接手把狀態與使用者偏好動態顯示)
        if (shouldShowVirtualGamepad) {
            VirtualGamepadOverlay(
                platform = game.platform,
                adapter = app.inputManager,
                opacity = touchOpacity,
                scale = touchScale,
                edgeInset = touchEdgeInset,
                bottomInset = touchBottomInset,
                layout = savedLayout,
                vibrationEnabled = touchVibration
            )
        }

        if (!isTvDevice && !showPauseMenu && sessionState is EmulationSessionState.Running) {
            IconButton(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 4.dp)
                    .size(48.dp),
                onClick = {
                    showPauseMenu = true
                    app.inputManager.setMenuIntercept(true)
                    app.emulatorSession.pause()
                }
            ) {
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .background(Color.Black.copy(alpha = 0.45f), RoundedCornerShape(10.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Pause,
                        contentDescription = AppLanguage.text(R.string.ui_pause_and_open_the_game_menu),
                        tint = Color.White,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }

        // 浮動診斷 HUD (FPS、音訊狀態)
        if (playbackSpeed > 1f && !showPauseMenu && sessionState is EmulationSessionState.Running) {
            Text(
                text = "${playbackSpeed.toString().removeSuffix(".0")}×",
                color = Color.White,
                modifier = Modifier.align(Alignment.TopEnd).safeDrawingPadding().padding(12.dp)
                    .background(Color.Black.copy(alpha = 0.65f), RoundedCornerShape(6.dp)).padding(8.dp)
            )
        }
        if (showFpsHud && sessionState is EmulationSessionState.Running) {
            FpsHudOverlay(
                performanceFlow = app.emulatorSession.performance,
                modifier = Modifier.align(Alignment.TopStart)
            )
        }

        // 載入 / 準備中狀態
        when (val state = sessionState) {
            is EmulationSessionState.Preparing -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(BgDark.copy(alpha = 0.85f)),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        CircularProgressIndicator(color = AladdinGold)
                        Text(text = state.message, fontSize = 16.sp, color = TextPrimary)
                    }
                }
            }
            is EmulationSessionState.Loading -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(BgDark.copy(alpha = 0.85f)),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        CircularProgressIndicator(color = AladdinGold)
                        Text(text = AppLanguage.text(R.string.ui_starting_value, state.gameTitle), fontSize = 16.sp, color = TextPrimary)
                    }
                }
            }
            is EmulationSessionState.Failed -> {
                // 錯誤不可用狀態展示
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(BgDark.copy(alpha = 0.95f)),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        modifier = Modifier
                            .widthIn(max = 500.dp)
                            .padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        Text(
                            text = AppLanguage.text(R.string.ui_unable_to_start_game),
                            fontSize = 22.sp,
                            fontWeight = FontWeight.Bold,
                            color = AccentRed
                        )
                        Text(
                            text = state.message,
                            fontSize = 15.sp,
                            color = TextSecondary,
                            textAlign = TextAlign.Center
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            FocusableButton(
                                text = AppLanguage.text(R.string.ui_back_to_library),
                                isPrimary = true,
                                modifier = Modifier.focusRequester(failedBackFocusRequester),
                                enabled = !menuBusy,
                                onClick = { exitFromPlayer(forceDiscard = true) }
                            )
                            FocusableButton(
                                text = AppLanguage.text(R.string.ui_retry),
                                enabled = !menuBusy,
                                onClick = {
                                    runMenuOperation {
                                        app.emulatorSession.startGame(game, autoLoadResumeState = false)
                                    }
                                }
                            )
                        }
                    }
                }
            }
            else -> {}
        }

        // 暫停選單 (Quick Menu)：主機側邊覆蓋抽屜，實作於 PauseQuickMenu.kt
        if (showPauseMenu && (sessionState is EmulationSessionState.Running || sessionState is EmulationSessionState.Paused)) {
            val selectedSave = remember(availableSaves, core?.coreId, selectedSaveSlot) {
                availableSaves.firstOrNull { it.coreId == core?.coreId && it.slotIndex == selectedSaveSlot }
            }
            val previousTimestamp by produceState<Long?>(null, selectedSave, core?.version) {
                value = null
                selectedSave?.let { value = app.saveRepository.previousStateTimestamp(it.filePath, core?.version ?: "") }
            }
            PauseQuickMenu(
                game = game,
                core = core,
                isTvDevice = isTvDevice,
                pausePage = pausePage,
                onPausePageChange = { pausePage = it },
                selectedSaveSlot = selectedSaveSlot,
                onSelectSaveSlot = { selectedSaveSlot = it },
                availableSaves = availableSaves,
                compatibleSaves = compatibleSaves,
                previousTimestamp = previousTimestamp,
                gameAspect = gameAspect,
                gameFilter = gameFilter,
                gameShader = gameShader,
                resolutionScale = resolutionScale,
                audioVolume = audioVolume,
                playbackSpeed = playbackSpeed,
                muteFastForward = muteFastForward,
                frameSkip = frameSkip,
                supportsRewind = app.emulatorSession.supportsRewind(game.platform),
                rewindEnabled = rewindEnabled,
                rewindReady = rewindReady,
                nesReduceSlowdown = nesReduceSlowdown,
                cheats = cheats,
                totalDiscs = totalDiscs,
                currentDiscIndex = currentDiscIndex,
                menuBusy = menuBusy,
                pauseStatusText = pauseStatusText,
                allowDiscard = allowDiscard,
                resumeFocusRequester = resumeFocusRequester,
                subPageBackFocusRequester = subPageBackFocusRequester,
                onResume = { resumeAndClosePauseMenu() },
                onSaveAndReturn = {
                    if (!menuBusy) {
                        runMenuOperation(saving = true) {
                            val success = saveWithPreview(0, stop = true)
                            allowDiscard = !success
                            if (success) {
                                showPauseMenu = false
                                onExitGame()
                            }
                        }
                    }
                },
                onRequestReset = { pendingResetConfirm = true },
                onLeaveWithoutSaving = { exitFromPlayer(forceDiscard = true) },
                onSaveSlot = { slot -> saveSlot(slot) },
                onRequestOverwrite = { slot -> pendingOverwriteSlot = slot },
                onLoadSlot = { slot, previous ->
                    runMenuOperation {
                        val ok = app.emulatorSession.loadManualState(slot, previous = previous)
                        if (ok) {
                            allowDiscard = false
                            resumeAndClosePauseMenu()
                        } else {
                            pauseStatusText = AppLanguage.text(R.string.ui_load_failed_empty_slot_or_incompatible_version)
                        }
                    }
                },
                onSelectDisc = { disc ->
                    runMenuOperation {
                        val ok = app.emulatorSession.setDiskIndex(disc)
                        if (ok) {
                            val actual = app.emulatorSession.getCurrentDiskIndex()
                            currentDiscIndex = if (actual >= 0) actual else disc
                        }
                        pauseStatusText = if (ok) AppLanguage.text(R.string.ui_switched_to_disc_value, disc + 1)
                        else AppLanguage.text(R.string.ui_unable_to_change_disc)
                    }
                },
                onSelectAspectRatio = { index ->
                    runMenuOperation {
                        app.settingsRepository.setGameVideo(game.id, index, gameFilter)
                        app.emulatorSession.setAspectRatioMode(index)
                    }
                },
                onToggleFilter = { value ->
                    runMenuOperation {
                        app.settingsRepository.setGameVideo(game.id, gameAspect, value)
                        app.emulatorSession.setFilterMode(value)
                    }
                },
                onSelectShader = { mode ->
                    runMenuOperation {
                        app.settingsRepository.setGameShaderMode(game.id, mode)
                        app.emulatorSession.setShaderMode(mode)
                    }
                },
                onSelectResolutionScale = { scale ->
                    runMenuOperation {
                        app.settingsRepository.setGameResolutionScale(game.id, scale)
                        app.emulatorSession.setInternalResolution(game.platform, scale)
                    }
                },
                onChangeVolume = { next ->
                    app.emulatorSession.setAudioVolume(next)
                    coroutineScope.launch {
                        app.settingsRepository.setAudioVolume(next)
                    }
                },
                onEditControls = {
                    app.inputManager.releaseAllInputs()
                    draftLayout = savedLayout
                    editingControls = true
                },
                onResetControls = {
                    runMenuOperation {
                        app.settingsRepository.resetControlLayout(game.platform, landscape, game.id)
                    }
                },
                onSelectSpeed = { speed ->
                    runMenuOperation {
                        app.settingsRepository.setGameSpeed(game.id, speed)
                        app.emulatorSession.setPlaybackSpeed(speed)
                    }
                },
                onToggleMuteFastForward = { enabled ->
                    runMenuOperation {
                        app.settingsRepository.setMuteFastForward(enabled)
                        app.emulatorSession.setMuteFastForward(enabled)
                    }
                },
                onToggleFrameSkip = { value ->
                    runMenuOperation {
                        app.settingsRepository.setFrameSkip(game.id, value)
                        app.emulatorSession.setFrameSkip(value)
                    }
                },
                onToggleRewind = { value ->
                    runMenuOperation {
                        app.settingsRepository.setRewindEnabled(game.id, value)
                        app.emulatorSession.configureRewind(value)
                    }
                },
                onTriggerRewind = { quickAction(2) },
                onToggleNesReduceSlowdown = { enabled ->
                    runMenuOperation {
                        if (app.emulatorSession.setNesReduceSlowdown(game.id, enabled)) {
                            app.settingsRepository.setNesReduceSlowdown(game.id, enabled)
                        }
                    }
                },
                onRequestAddCheat = {
                    newCheatName = ""
                    newCheatCode = ""
                    showAddCheatDialog = true
                },
                onRequestImportCheats = {
                    if (!hasSystemDocumentPicker(context, Intent.ACTION_OPEN_DOCUMENT, "*/*")) {
                        pauseStatusText = AppLanguage.text(R.string.tv_file_picker_unavailable)
                    } else {
                        try {
                            importCheatLauncher.launch(arrayOf("*/*"))
                        } catch (_: ActivityNotFoundException) {
                            pauseStatusText = AppLanguage.text(R.string.tv_file_picker_unavailable)
                        }
                    }
                },
                onToggleCheat = { id ->
                    val updated = cheats.map { if (it.id == id) it.copy(enabled = !it.enabled) else it }
                    updateCheats(updated)
                },
                onDeleteCheat = { id ->
                    val updated = cheats.filterNot { it.id == id }
                    updateCheats(updated)
                }
            )
        }
        if (showAddCheatDialog) {
            AlertDialog(
                onDismissRequest = { showAddCheatDialog = false },
                title = { Text(AppLanguage.text(R.string.opt_cheat_add)) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(
                            value = newCheatName,
                            onValueChange = { newCheatName = it },
                            singleLine = true,
                            label = { Text(AppLanguage.text(R.string.opt_cheat_name)) },
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = newCheatCode,
                            onValueChange = { newCheatCode = it },
                            singleLine = true,
                            label = { Text(AppLanguage.text(R.string.opt_cheat_code)) },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                },
                confirmButton = {
                    FocusableButton(
                        text = AppLanguage.text(R.string.polish_save_short),
                        isPrimary = true,
                        enabled = newCheatCode.isNotBlank(),
                        onClick = {
                            val trimmedCode = newCheatCode.trim()
                            val trimmedName = newCheatName.trim().ifBlank { trimmedCode.take(24) }
                            val entry = CheatEntry(
                                id = UUID.randomUUID().toString(),
                                name = trimmedName,
                                code = trimmedCode,
                                enabled = true
                            )
                            showAddCheatDialog = false
                            updateCheats(cheats + entry, AppLanguage.text(R.string.opt_cheat_saved))
                        }
                    )
                },
                dismissButton = {
                    FocusableButton(
                        text = AppLanguage.text(R.string.ux_cancel),
                        onClick = { showAddCheatDialog = false }
                    )
                }
            )
        }
        pendingOverwriteSlot?.let { slot ->
            AlertDialog(
                onDismissRequest = { pendingOverwriteSlot = null },
                title = { Text(AppLanguage.text(R.string.polish_overwrite_title, slot)) },
                text = { Text(AppLanguage.text(R.string.polish_overwrite_warning)) },
                confirmButton = {
                    FocusableButton(
                        text = AppLanguage.text(R.string.polish_overwrite),
                        isPrimary = true,
                        onClick = { pendingOverwriteSlot = null; saveSlot(slot) }
                    )
                },
                dismissButton = {
                    FocusableButton(
                        text = AppLanguage.text(R.string.ux_cancel),
                        onClick = { pendingOverwriteSlot = null }
                    )
                }
            )
        }
        if (pendingResetConfirm) {
            AlertDialog(
                onDismissRequest = { pendingResetConfirm = false },
                title = { Text(AppLanguage.text(R.string.ui_restart)) },
                text = { Text(AppLanguage.text(R.string.polish_restart_warning)) },
                confirmButton = {
                    FocusableButton(
                        text = AppLanguage.text(R.string.ui_restart),
                        isPrimary = true,
                        onClick = {
                            pendingResetConfirm = false
                            runMenuOperation {
                                if (app.emulatorSession.reset()) {
                                    resumeAndClosePauseMenu()
                                }
                            }
                        }
                    )
                },
                dismissButton = {
                    FocusableButton(
                        text = AppLanguage.text(R.string.ux_cancel),
                        onClick = { pendingResetConfirm = false }
                    )
                }
            )
        }
        if (editingControls) {
        androidx.compose.ui.window.Dialog(onDismissRequest = { editingControls = false },
            properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
            Box(Modifier.fillMaxSize().background(BgDark)) {
                VirtualGamepadOverlay(platform = game.platform, adapter = app.inputManager,
                    scale = touchScale, edgeInset = touchEdgeInset, bottomInset = touchBottomInset,
                    layout = draftLayout, editing = true, onLayoutChange = { draftLayout = it },
                    onEditDone = { coroutineScope.launch {
                        app.settingsRepository.setControlLayout(game.platform, landscape, game.id, draftLayout)
                        editingControls = false
                    } })
            }
        }
    }
    if (showResumePrompt) {
            AlertDialog(
                onDismissRequest = { if (!menuBusy) onExitGame() },
                title = { Text(AppLanguage.text(R.string.play_resume_title)) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(AppLanguage.text(R.string.play_resume_message, formatShortTimestamp(resumeTimestamp)))
                        if (menuBusy) LinearProgressIndicator(Modifier.fillMaxWidth())
                        if (pauseStatusText.isNotEmpty()) Text(pauseStatusText, color = AccentRed)
                    }
                },
                confirmButton = {
                    FocusableButton(
                        text = AppLanguage.text(R.string.ui_resume_game),
                        isPrimary = true,
                        enabled = !menuBusy,
                        onClick = {
                            runMenuOperation {
                                showResumePrompt = false
                                app.emulatorSession.startGame(game, autoLoadResumeState = true)
                            }
                        }
                    )
                },
                dismissButton = {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FocusableButton(
                            text = AppLanguage.text(R.string.ui_back_to_library),
                            enabled = !menuBusy,
                            onClick = onExitGame
                        )
                        FocusableButton(
                            text = AppLanguage.text(R.string.ui_restart),
                            enabled = !menuBusy,
                            onClick = {
                                runMenuOperation {
                                    showResumePrompt = false
                                    app.emulatorSession.startGame(game, autoLoadResumeState = false)
                                }
                            }
                        )
                    }
                }
            )
        }
    }
}


@Composable
private fun FpsHudOverlay(
    performanceFlow: StateFlow<EmulatorSession.Performance>,
    modifier: Modifier = Modifier
) {
    val performance by performanceFlow.collectAsState()
    Box(
        modifier = modifier
            .padding(16.dp)
            .background(Color.Black.copy(alpha = 0.7f), RoundedCornerShape(4.dp))
            .padding(horizontal = 8.dp, vertical = 4.dp)
    ) {
        Text(
            text = "FPS: ${"%.1f".format(performance.fps)} / ${"%.1f".format(performance.targetFps)}" +
                "\n${"%.1f".format(performance.frameMs)} ms · ${AppLanguage.text(R.string.opt_late_frames, performance.lateFrames)}" +
                "\nAudio: ${performance.audioUnderruns} / ${performance.outputUnderruns}",
            fontSize = 12.sp,
            color = AccentGreen,
            fontWeight = FontWeight.Bold
        )
    }
}

private suspend fun captureSavePreview(surface: SurfaceView?, directory: File): String? {
    if (surface == null || !surface.holder.surface.isValid || surface.width <= 0 || surface.height <= 0) return null
    val scale = 320f / maxOf(surface.width, surface.height)
    val bitmap = Bitmap.createBitmap((surface.width * scale).toInt().coerceAtLeast(1),
        (surface.height * scale).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
    try {
        val result = suspendCoroutine<Int> { continuation ->
            try {
                PixelCopy.request(surface, bitmap, { continuation.resume(it) }, Handler(Looper.getMainLooper()))
            } catch (_: IllegalArgumentException) {
                continuation.resume(PixelCopy.ERROR_SOURCE_INVALID)
            }
        }
        if (result != PixelCopy.SUCCESS) return null
        return withContext(Dispatchers.IO) {
            val cropped = cropBlackBorders(bitmap)
            try {
                directory.mkdirs()
                val file = File.createTempFile("state_", ".png", directory)
                try {
                    val written = file.outputStream().use { cropped.compress(Bitmap.CompressFormat.PNG, 100, it) }
                    if (written) file.absolutePath else { file.delete(); null }
                } catch (_: java.io.IOException) {
                    file.delete()
                    null
                }
            } finally {
                if (cropped !== bitmap) cropped.recycle()
            }
        }
    } catch (_: java.io.IOException) {
        return null
    } finally {
        bitmap.recycle()
    }
}

private fun cropBlackBorders(source: Bitmap): Bitmap {
    val width = source.width
    val height = source.height
    if (width < 16 || height < 16) return source
    val pixels = IntArray(width * height)
    source.getPixels(pixels, 0, width, 0, 0, width, height)

    fun isDark(pixel: Int): Boolean {
        val r = (pixel shr 16) and 0xFF
        val g = (pixel shr 8) and 0xFF
        val b = pixel and 0xFF
        return r <= 8 && g <= 8 && b <= 8
    }

    var left = 0
    while (left < width && (0 until height).all { y -> isDark(pixels[y * width + left]) }) left++
    if (left >= width) return source

    var right = width - 1
    while (right > left && (0 until height).all { y -> isDark(pixels[y * width + right]) }) right--

    var top = 0
    while (top < height && (left..right).all { x -> isDark(pixels[top * width + x]) }) top++

    var bottom = height - 1
    while (bottom > top && (left..right).all { x -> isDark(pixels[bottom * width + x]) }) bottom--

    val cropWidth = right - left + 1
    val cropHeight = bottom - top + 1
    if (cropWidth == width && cropHeight == height) return source
    if (cropWidth < width / 4 || cropHeight < height / 4) return source
    return Bitmap.createBitmap(source, left, top, cropWidth, cropHeight)
}
