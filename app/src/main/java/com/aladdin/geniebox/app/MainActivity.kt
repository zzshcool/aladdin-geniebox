package com.aladdin.geniebox.app

import android.annotation.SuppressLint
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import kotlin.math.abs
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import com.aladdin.geniebox.domain.model.Game
import com.aladdin.geniebox.domain.model.EmulationSessionState
import com.aladdin.geniebox.feature.library.LibraryScreen
import com.aladdin.geniebox.feature.player.PlayerScreen
import com.aladdin.geniebox.feature.settings.SettingsScreen
import com.aladdin.geniebox.feature.setup.SetupScreen
import com.aladdin.geniebox.input.InputManager
import com.aladdin.geniebox.input.InputMode
import com.aladdin.geniebox.ui.theme.AladdinGenieBoxTheme
import com.aladdin.geniebox.ui.component.BrandIntro

sealed class AppDestination {
    data object Intro : AppDestination()
    data object Setup : AppDestination()
    data object Library : AppDestination()
    data class Player(val game: Game) : AppDestination()
    data object Settings : AppDestination()
    data object Restoring : AppDestination()
}

class MainActivity : ComponentActivity() {

    companion object {
        private const val AXIS_REPEAT_INITIAL_DELAY_MS = 320L
        private const val AXIS_REPEAT_INTERVAL_MS = 180L
    }

    private val app get() = GenieApplication.instance
    private val axisRepeatHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private val axisRepeats = mutableMapOf<Int, Pair<Int, Runnable>>()

    private fun stopAxisRepeat(deviceId: Int) {
        axisRepeats.remove(deviceId)?.second?.let(axisRepeatHandler::removeCallbacks)
    }

    private fun stopAllAxisRepeats() {
        axisRepeats.keys.toList().forEach(::stopAxisRepeat)
    }

    private fun updateAxisRepeat(event: MotionEvent, keyCode: Int?) {
        val deviceId = event.deviceId
        if (keyCode != null && axisRepeats[deviceId]?.first == keyCode) return
        stopAxisRepeat(deviceId)
        if (keyCode == null) return
        val repeat = object : Runnable {
            private var firstMove = true

            override fun run() {
                if (app.inputManager.inputMode == InputMode.IN_GAME || InputDevice.getDevice(deviceId) == null) {
                    stopAxisRepeat(deviceId)
                    return
                }
                val now = SystemClock.uptimeMillis()
                for (action in listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) {
                    dispatchKeyEvent(KeyEvent(now, now, action, keyCode, 0, 0, deviceId, 0, 0, InputDevice.SOURCE_DPAD))
                }
                if (axisRepeats[deviceId]?.second === this) {
                    axisRepeatHandler.postDelayed(
                        this,
                        if (firstMove) AXIS_REPEAT_INITIAL_DELAY_MS else AXIS_REPEAT_INTERVAL_MS
                    )
                    firstMove = false
                }
            }
        }
        axisRepeats[deviceId] = keyCode to repeat
        repeat.run()
    }

    override fun attachBaseContext(newBase: android.content.Context) {
        super.attachBaseContext(AppLanguage.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // 保持螢幕長亮，防止電視盒進入休眠
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        // 設定全螢幕沉浸模式
        hideSystemUi()

        setContent {
            val themeMode by app.settingsRepository.themeMode.collectAsState(initial = 0)
            AladdinGenieBoxTheme(themeMode = themeMode) {
                val libraryStateHolder = rememberSaveableStateHolder()
                val sources by app.romSourceRepository.getAllSources().collectAsState(initial = emptyList())
                var setupCompletedOrSkipped by rememberSaveable { mutableStateOf(false) }
                var currentDestination by rememberSaveable { mutableStateOf<String>("DEFAULT") }
                var activeGameId by rememberSaveable { mutableStateOf(app.emulatorSession.activeGame?.id) }
                var activeGame by remember { mutableStateOf(app.emulatorSession.activeGame) }
                var introCompleted by rememberSaveable { mutableStateOf(app.emulatorSession.activeGame != null) }
                var introReady by remember { mutableStateOf(introCompleted) }
                var resumeDirectly by rememberSaveable { mutableStateOf(false) }
                LaunchedEffect(Unit) {
                    if (!introCompleted && !app.settingsRepository.shouldPlayIntro()) {
                        introCompleted = true
                        setupCompletedOrSkipped = true
                        if (currentDestination == "DEFAULT") currentDestination = "LIBRARY"
                    }
                    introReady = true
                }
                LaunchedEffect(activeGameId) {
                    val id = activeGameId
                    if (id == null) {
                        activeGame = null
                    } else {
                        activeGame = app.emulatorSession.activeGame?.takeIf { it.id == id }
                            ?: app.gameRepository.getGameById(id)
                        if (activeGame == null) {
                            activeGameId = null
                            currentDestination = "LIBRARY"
                        }
                    }
                }

                // 首次若無來源且未跳過，顯示 Setup；否則顯示 Library
                val isSetupNeeded = sources.isEmpty() && !setupCompletedOrSkipped
                val targetDestination = when {
                    !introCompleted -> AppDestination.Intro
                    currentDestination == "SETUP" -> AppDestination.Setup
                    isSetupNeeded && currentDestination == "DEFAULT" -> AppDestination.Setup
                    currentDestination == "SETTINGS" -> AppDestination.Settings
                    currentDestination == "PLAYER" && activeGame != null -> AppDestination.Player(activeGame!!)
                    currentDestination == "PLAYER" && activeGameId != null -> AppDestination.Restoring
                    else -> AppDestination.Library
                }
                com.aladdin.geniebox.feature.settings.AppUpdateCheck(
                    showAutomaticPrompt = targetDestination is AppDestination.Library
                )
                val entryAlpha = remember { Animatable(1f) }
                LaunchedEffect(targetDestination) {
                    if (targetDestination is AppDestination.Player || targetDestination is AppDestination.Intro) {
                        entryAlpha.snapTo(1f)
                    } else {
                        entryAlpha.snapTo(0f)
                        entryAlpha.animateTo(1f, tween(180))
                    }
                }

                // 同步輸入模式 (Finding 11) + Android 11+ 遊戲低延遲模式 (HDMI ALLM)
                LaunchedEffect(targetDestination) {
                    val isPlayer = targetDestination is AppDestination.Player
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        window.setPreferMinimalPostProcessing(isPlayer)
                    }
                    when (targetDestination) {
                        is AppDestination.Player -> app.inputManager.setInputMode(
                            when (app.emulatorSession.sessionState.value) {
                                is EmulationSessionState.Running -> InputMode.IN_GAME
                                is EmulationSessionState.Paused -> InputMode.PAUSE_MENU
                                else -> InputMode.UI_NAVIGATION
                            }
                        )
                        else -> app.inputManager.setInputMode(InputMode.UI_NAVIGATION)
                    }
                }

                Box(Modifier.fillMaxSize().graphicsLayer {
                    alpha = if (targetDestination is AppDestination.Player) 1f else entryAlpha.value
                }) {
                when (targetDestination) {
                    is AppDestination.Intro -> if (introReady) BrandIntro(onFinished = {
                        introCompleted = true
                        if (currentDestination == "DEFAULT" && activeGameId == null) {
                            setupCompletedOrSkipped = true
                            currentDestination = "LIBRARY"
                        }
                    })
                    is AppDestination.Setup -> {
                        SetupScreen(
                            onSetupComplete = {
                                setupCompletedOrSkipped = true
                                currentDestination = "LIBRARY"
                            }
                        )
                    }
                    is AppDestination.Library -> {
                        libraryStateHolder.SaveableStateProvider("library") {
                        LibraryScreen(
                            onGameSelect = { game ->
                                resumeDirectly = false
                                activeGame = game
                                activeGameId = game.id
                                currentDestination = "PLAYER"
                            },
                            onContinueGame = { game ->
                                resumeDirectly = true
                                activeGame = game
                                activeGameId = game.id
                                currentDestination = "PLAYER"
                            },
                            onNavigateSettings = {
                                currentDestination = "SETTINGS"
                            },
                            onNavigateWelcome = {
                                currentDestination = "SETUP"
                            }
                        )
                    }
                    }
                    is AppDestination.Player -> {
                        PlayerScreen(
                            game = targetDestination.game,
                            resumeDirectly = resumeDirectly,
                            onExitGame = {
                                activeGame = null
                                activeGameId = null
                                currentDestination = "LIBRARY"
                            }
                        )
                    }
                    is AppDestination.Settings -> {
                        SettingsScreen(
                            onNavigateBack = {
                                currentDestination = "LIBRARY"
                            }
                        )
                    }
                    is AppDestination.Restoring -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        app.emulatorSession.enterForeground()
        hideSystemUi()
        // 回到前景時自動核對外接儲存設備狀態 (Finding 14)
        app.storageCoordinator.checkSourcesAvailability(autoScanNewSources = true)
    }

    override fun onPause() {
        stopAllAxisRepeats()
        super.onPause()
        // 切到背景時自動暫停模擬與音訊，釋放手把按鍵 (Finding 10)
        app.emulatorSession.enterBackground()
        app.inputManager.releaseAllInputs()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            hideSystemUi()
        } else {
            stopAllAxisRepeats()
            app.inputManager.releaseAllInputs()
        }
    }

    // androidx.core.app.ComponentActivity 將 dispatchKeyEvent 標記為 LIBRARY_GROUP_PREFIX，攔截手把全域按鍵仍需覆寫並轉送
    @SuppressLint("RestrictedApi")
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val handled = app.inputManager.handleKeyEvent(event)
        if (handled) {
            return true
        }
        // 公版 USB 手把在 UI / 暫停選單中將 BUTTON_3 (Cross/A) 視為確認、BUTTON_2 (Circle/B) 視為返回
        if (app.inputManager.inputMode != InputMode.IN_GAME) {
            val mappedCode = when (event.keyCode) {
                KeyEvent.KEYCODE_BUTTON_3 -> KeyEvent.KEYCODE_DPAD_CENTER
                KeyEvent.KEYCODE_BUTTON_2 -> KeyEvent.KEYCODE_BACK
                else -> null
            }
            if (mappedCode != null) {
                val translated = KeyEvent(
                    event.downTime, event.eventTime, event.action, mappedCode,
                    event.repeatCount, event.metaState, event.deviceId, event.scanCode,
                    event.flags, event.source
                )
                return super.dispatchKeyEvent(translated)
            }
        }
        return super.dispatchKeyEvent(event)
    }

    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
        val handled = app.inputManager.handleMotionEvent(event)
        if (handled) {
            stopAxisRepeat(event.deviceId)
            return true
        }
        // 非遊戲模式 (首頁 / 設定 / 暫停選單)：將公版手把的 AXIS_X / AXIS_Y 轉為 DPAD 焦點移動
        if (app.inputManager.inputMode != InputMode.IN_GAME &&
            event.action == MotionEvent.ACTION_MOVE &&
            (event.source and InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK
        ) {
            val hatX = event.getAxisValue(MotionEvent.AXIS_HAT_X)
            val hatY = event.getAxisValue(MotionEvent.AXIS_HAT_Y)
            // 若手把已送出標準 HAT 軸則交由系統原本處理，避免重複觸發
            if (abs(hatX) < InputManager.AXIS_DIRECTION_THRESHOLD &&
                abs(hatY) < InputManager.AXIS_DIRECTION_THRESHOLD
            ) {
                val x = event.getAxisValue(MotionEvent.AXIS_X)
                val y = event.getAxisValue(MotionEvent.AXIS_Y)
                val keyCode = InputManager.axisToSingleDirection(x, y)
                updateAxisRepeat(event, keyCode)
                if (keyCode != null) return true
            } else {
                stopAxisRepeat(event.deviceId)
            }
        }
        return super.dispatchGenericMotionEvent(event)
    }

    private fun hideSystemUi() {
        val isTvDevice = app.settingsRepository.isTvDevice()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.decorView.windowInsetsController?.let { controller ->
                controller.hide(WindowInsets.Type.statusBars())
                if (isTvDevice) {
                    controller.hide(WindowInsets.Type.navigationBars())
                    controller.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                } else {
                    controller.show(WindowInsets.Type.navigationBars())
                }
            }
        } else {
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility = if (isTvDevice) (
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                or View.SYSTEM_UI_FLAG_FULLSCREEN
                or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
            ) else (
                View.SYSTEM_UI_FLAG_FULLSCREEN
                or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
            )
        }
    }
}
