package com.aladdin.geniebox.input

import android.content.Context
import android.hardware.input.InputManager as AndroidInputManager
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import com.aladdin.geniebox.domain.model.ControllerProfile
import com.aladdin.geniebox.emulator.NativeEmulator
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import com.aladdin.geniebox.data.repository.SettingsRepository
import kotlin.math.abs

enum class InputMode {
    UI_NAVIGATION, // 在首頁、設定等頁面，按鍵完全交給 Compose 導航，並觸發 TV 快捷鍵
    IN_GAME,        // 遊戲運行中，按鍵傳送至原生模擬核心
    PAUSE_MENU     // 暫停選單中，僅 P1 操作 UI，其餘玩家事件阻斷
}

interface UiShortcutListener {
    fun onToggleFavorite() {}
    fun onFocusSearch() {}
    fun onPreviousCategory() {}
    fun onNextCategory() {}
}

/**
 * 抽象玩家事件轉發介面 (符合規格第 10.2 節：預留本機 InputDevice 與 LAN 輸入 adapter 共用介面)
 */
interface PlayerInputSourceAdapter {
    fun sendButton(playerId: Int, retroKey: Int, pressed: Boolean)
    fun sendAnalog(playerId: Int, axis: Int, value: Float)
}

class InputManager(
    private val context: Context,
    private val nativeEmulator: NativeEmulator,
    private val settings: SettingsRepository = SettingsRepository(context)
) : AndroidInputManager.InputDeviceListener, PlayerInputSourceAdapter {

    companion object {
        const val AXIS_DIRECTION_THRESHOLD = 0.5f
        const val SHORTCUT_QUICK_SAVE = 0
        const val SHORTCUT_QUICK_LOAD = 1
        const val SHORTCUT_REWIND = 2

        fun axisToSingleDirection(x: Float, y: Float): Int? = when {
            x < -AXIS_DIRECTION_THRESHOLD -> KeyEvent.KEYCODE_DPAD_LEFT
            x > AXIS_DIRECTION_THRESHOLD -> KeyEvent.KEYCODE_DPAD_RIGHT
            y < -AXIS_DIRECTION_THRESHOLD -> KeyEvent.KEYCODE_DPAD_UP
            y > AXIS_DIRECTION_THRESHOLD -> KeyEvent.KEYCODE_DPAD_DOWN
            else -> null
        }

        fun axesToDirectionButtons(hatX: Float, hatY: Float, stickX: Float, stickY: Float): Int {
            // 十字鍵 (HAT) 優先於左類比軸，防止兩者反向時同時送出對立方向；放開 HAT 後恢復仍按住的方向
            val effectiveX = if (abs(hatX) > AXIS_DIRECTION_THRESHOLD) hatX else stickX
            val effectiveY = if (abs(hatY) > AXIS_DIRECTION_THRESHOLD) hatY else stickY
            var dirButtons = 0
            if (effectiveX < -AXIS_DIRECTION_THRESHOLD) dirButtons = dirButtons or (1 shl RetroPadKey.LEFT)
            else if (effectiveX > AXIS_DIRECTION_THRESHOLD) dirButtons = dirButtons or (1 shl RetroPadKey.RIGHT)
            if (effectiveY < -AXIS_DIRECTION_THRESHOLD) dirButtons = dirButtons or (1 shl RetroPadKey.UP)
            else if (effectiveY > AXIS_DIRECTION_THRESHOLD) dirButtons = dirButtons or (1 shl RetroPadKey.DOWN)
            return dirButtons
        }
    }

    data class PlayerSlot(
        val playerId: Int, // 1, 2, 3, 4
        var deviceId: Int = -1,
        var descriptor: String = "",
        var deviceName: String = "",
        var isConnected: Boolean = false,
        var lastUsedGeneric: Boolean = false,
        var digitalButtons: Int = 0,
        var axisButtons: Int = 0,
        var analogLeftX: Short = 0,
        var analogLeftY: Short = 0,
        var analogRightX: Short = 0,
        var analogRightY: Short = 0
    ) {
        fun clearInput() {
            digitalButtons = 0
            axisButtons = 0
            analogLeftX = 0
            analogLeftY = 0
            analogRightX = 0
            analogRightY = 0
        }
    }

    private val androidInputManager = context.getSystemService(Context.INPUT_SERVICE) as AndroidInputManager
    private val slots = Array(4) { i -> PlayerSlot(playerId = i + 1) }

    private val _playerProfiles = MutableStateFlow<List<ControllerProfile>>(emptyList())
    val playerProfiles: StateFlow<List<ControllerProfile>> = _playerProfiles.asStateFlow()
    private val _disconnections = MutableSharedFlow<Int>(extraBufferCapacity = 4)
    val disconnections = _disconnections.asSharedFlow()
    private var mappingPlayerId: Int? = null
    private var mappingRetroKey: Int? = null
    private var mappingCompleted: (() -> Unit)? = null
    private val controllerMaps = mutableMapOf<Pair<String, Int>, Map<Int, Int>>()
    var introSkipHandler: (() -> Unit)? = null
    var gameShortcutHandler: ((Int) -> Unit)? = null
    private val shortcutKeys = mutableSetOf<Pair<Int, Int>>()

    fun beginButtonMapping(playerId: Int, retroKey: Int, onComplete: () -> Unit) {
        releaseAllInputs()
        mappingPlayerId = playerId
        mappingRetroKey = retroKey
        mappingCompleted = onComplete
    }

    fun cancelButtonMapping() {
        mappingPlayerId = null
        mappingRetroKey = null
        mappingCompleted = null
    }

    fun resetButtonMapping(playerId: Int) {
        val slot = slots.getOrNull(playerId - 1) ?: return
        settings.resetControllerMapping(slot.descriptor, playerId)
        controllerMaps.remove(slot.descriptor to playerId)
        releaseAllInputs()
    }

    private fun keyMap(slot: PlayerSlot): Map<Int, Int> =
        controllerMaps.getOrPut(slot.descriptor to slot.playerId) {
            settings.controllerMapping(slot.descriptor, slot.playerId).ifEmpty { DefaultControllerProfile.DEFAULT_KEY_MAP }
        }

    fun mappedButtonName(playerId: Int, retroKey: Int): String {
        val slot = slots.getOrNull(playerId - 1) ?: return "—"
        val device = if (slot.deviceId != -1) androidInputManager.getInputDevice(slot.deviceId) else null
        val preferGeneric = slot.lastUsedGeneric ||
            (device != null && (device.sources and InputDevice.SOURCE_GAMEPAD) != InputDevice.SOURCE_GAMEPAD)
        val mapping = keyMap(slot)
        val preferredGroup = if (preferGeneric) DefaultControllerProfile.GENERIC_BUTTON_KEYS
            else DefaultControllerProfile.STANDARD_BUTTON_KEYS
        val key = mapping.entries.firstOrNull { it.key in preferredGroup && it.value == retroKey }?.key
            ?: mapping.entries.firstOrNull { it.value == retroKey }?.key
            ?: return "—"
        return KeyEvent.keyCodeToString(key).removePrefix("KEYCODE_")
    }

    var inputMode: InputMode = InputMode.UI_NAVIGATION
        private set

    var uiShortcutListener: UiShortcutListener? = null
    private var deadzone = 0.20f

    init {
        androidInputManager.registerInputDeviceListener(this, null)
        refreshConnectedDevices()
    }

    fun setInputMode(mode: InputMode) {
        inputMode = mode
        if (mode != InputMode.IN_GAME) {
            // 切換至非遊戲模式時，釋放遊戲中所有按鍵，防卡鍵
            releaseAllInputs()
        }
    }

    fun setMenuIntercept(active: Boolean) {
        setInputMode(if (active) InputMode.PAUSE_MENU else InputMode.IN_GAME)
    }

    private fun isGameController(dev: InputDevice): Boolean {
        if (dev.isVirtual) return false
        val sources = dev.sources
        val hasGamepad = (sources and InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD
        if (hasGamepad) return true

        val hasJoystick = (sources and InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK
        if (!hasJoystick) return false

        // 排除同時帶有滑鼠/觸控筆/遙控器特徵的電視藍牙遙控器 (避免搶走 1P)
        val hasMouseOrStylus = (sources and InputDevice.SOURCE_MOUSE) == InputDevice.SOURCE_MOUSE ||
            (sources and InputDevice.SOURCE_STYLUS) == InputDevice.SOURCE_STYLUS
        if (hasMouseOrStylus) return false

        val lowerName = (dev.name ?: "").lowercase()
        if (lowerName.contains("remote") || lowerName.contains("consumer control") || lowerName.contains("airmouse")) {
            return false
        }

        // 至少需具備雙軸方向 (X+Y 或 HAT_X+HAT_Y) 才視為遊戲手把
        val hasXY = dev.getMotionRange(MotionEvent.AXIS_X) != null && dev.getMotionRange(MotionEvent.AXIS_Y) != null
        val hasHat = dev.getMotionRange(MotionEvent.AXIS_HAT_X) != null && dev.getMotionRange(MotionEvent.AXIS_HAT_Y) != null
        return hasXY || hasHat
    }

    fun refreshConnectedDevices() {
        val deviceIds = androidInputManager.inputDeviceIds
        val foundDevices = mutableListOf<InputDevice>()

        for (id in deviceIds) {
            val dev = androidInputManager.getInputDevice(id) ?: continue
            if (isGameController(dev)) {
                foundDevices.add(dev)
            }
        }

        // 具備標準 SOURCE_GAMEPAD 的裝置優先於僅有 SOURCE_JOYSTICK 的裝置
        foundDevices.sortByDescending { (it.sources and InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD }

        val firstSlot = slots.first()
        val currentFirst = foundDevices.firstOrNull { it.id == firstSlot.deviceId }
        val nextFirst = foundDevices.firstOrNull {
            (it.sources and InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD &&
                settings.preferredPlayer(it.descriptor).let { player -> player == null || player == 1 }
        }
        if (currentFirst != null && nextFirst != null &&
            (currentFirst.sources and InputDevice.SOURCE_GAMEPAD) != InputDevice.SOURCE_GAMEPAD &&
            settings.preferredPlayer(currentFirst.descriptor) == null &&
            inputMode == InputMode.UI_NAVIGATION
        ) {
            releaseAllInputs()
            val previousSlot = slots.firstOrNull { it.deviceId == nextFirst.id }
            if (previousSlot != null) previousSlot.deviceId = currentFirst.id
            firstSlot.deviceId = nextFirst.id
        }

        // 自動分配尚未指派的手把到可用槽位
        for (dev in foundDevices) {
            val assigned = slots.firstOrNull { it.deviceId == dev.id }
            if (assigned != null) {
                assigned.descriptor = dev.descriptor
                assigned.deviceName = dev.name ?: ""
                assigned.isConnected = true
            } else {
                val preferred = settings.preferredPlayer(dev.descriptor)?.let { slots[it - 1] }
                val emptySlot = preferred?.takeIf { !it.isConnected || it.deviceId == -1 }
                    ?: slots.firstOrNull { !it.isConnected || it.deviceId == -1 }
                if (emptySlot != null) {
                    emptySlot.deviceId = dev.id
                    emptySlot.descriptor = dev.descriptor
                    emptySlot.deviceName = dev.name ?: ""
                    emptySlot.isConnected = true
                }
            }
        }

        updateProfilesState()
    }

    /**
     * 手動指派或重新排序玩家手把
     */
    fun assignDeviceToPlayer(playerId: Int, deviceId: Int) {
        if (playerId !in 1..4) return
        val slot = slots[playerId - 1]
        val dev = androidInputManager.getInputDevice(deviceId)
        if (dev != null) {
            releaseAllInputs()
            slots.filter { it !== slot && it.deviceId == deviceId }.forEach {
                it.deviceId = -1; it.isConnected = false; it.descriptor = ""; it.deviceName = ""
            }
            slot.deviceId = dev.id
            slot.descriptor = dev.descriptor
            slot.deviceName = dev.name ?: ""
            slot.isConnected = true
            settings.setPreferredPlayer(dev.descriptor, playerId)
        } else {
            slot.deviceId = -1
            slot.descriptor = ""
            slot.deviceName = ""
            slot.isConnected = false
        }
        updateProfilesState()
    }

    /**
     * 按鍵加入機制 (Press Button to Join): 解決同型號 descriptor 相同無法區分之情境
     */
    fun handlePressToJoin(deviceId: Int): Int? {
        val existingSlot = slots.firstOrNull { it.deviceId == deviceId }
        if (existingSlot != null) return existingSlot.playerId

        val dev = androidInputManager.getInputDevice(deviceId) ?: return null
        val nextFree = slots.firstOrNull { !it.isConnected } ?: return null
        nextFree.deviceId = dev.id
        nextFree.descriptor = dev.descriptor
        nextFree.deviceName = dev.name ?: ""
        nextFree.isConnected = true
        updateProfilesState()
        return nextFree.playerId
    }

    fun handleKeyEvent(event: KeyEvent): Boolean {
        introSkipHandler?.let { skip ->
            if (KeyEvent.isGamepadButton(event.keyCode) || event.keyCode in listOf(
                    KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_BACK)) {
                if (event.action == KeyEvent.ACTION_UP) skip()
                return true
            }
        }
        val deviceId = event.deviceId
        val slot = slots.firstOrNull { it.deviceId == deviceId }
        if (slot != null && event.action == KeyEvent.ACTION_DOWN) {
            when (event.keyCode) {
                in DefaultControllerProfile.GENERIC_BUTTON_KEYS -> slot.lastUsedGeneric = true
                in DefaultControllerProfile.STANDARD_BUTTON_KEYS -> slot.lastUsedGeneric = false
            }
        }
        val eventKey = deviceId to event.keyCode
        if (eventKey in shortcutKeys) {
            if (event.action == KeyEvent.ACTION_UP) shortcutKeys.remove(eventKey)
            return true
        }
        if (inputMode == InputMode.IN_GAME && gameShortcutHandler != null) {
            val isP1 = slot != null && slot.playerId == 1
            val selectHeld = isP1 && (slot!!.digitalButtons and (1 shl RetroPadKey.SELECT) != 0)
            val shortcut = when {
                event.keyCode == KeyEvent.KEYCODE_F5 -> SHORTCUT_QUICK_SAVE
                event.keyCode == KeyEvent.KEYCODE_F8 -> SHORTCUT_QUICK_LOAD
                event.keyCode == KeyEvent.KEYCODE_F6 -> SHORTCUT_REWIND
                selectHeld && keyMap(slot!!)[event.keyCode] == RetroPadKey.R -> SHORTCUT_QUICK_SAVE
                selectHeld && keyMap(slot!!)[event.keyCode] == RetroPadKey.L -> SHORTCUT_QUICK_LOAD
                selectHeld && keyMap(slot!!)[event.keyCode] == RetroPadKey.L2 -> SHORTCUT_REWIND
                else -> null
            }
            if (shortcut != null && event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                shortcutKeys += eventKey
                releaseAllInputs()
                gameShortcutHandler?.invoke(shortcut)
                return true
            }
        }

        if (mappingPlayerId != null && KeyEvent.isGamepadButton(event.keyCode)) {
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0 &&
                slot != null && slot.playerId == mappingPlayerId && slot.deviceId == deviceId && slot.isConnected) {
                val target = mappingRetroKey ?: return true
                val mapping = keyMap(slot).toMutableMap()
                val group = DefaultControllerProfile.keyGroupFor(event.keyCode)
                val previousKey = mapping.entries.firstOrNull {
                    (group == null || it.key in group) && it.value == target
                }?.key
                val previousTarget = mapping[event.keyCode]
                if (group != null) {
                    mapping.entries.removeAll { it.key in group && it.value == target }
                } else {
                    mapping.entries.removeAll { it.value == target }
                }
                mapping[event.keyCode] = target
                if (previousKey != null && previousKey != event.keyCode && previousTarget != null) {
                    mapping[previousKey] = previousTarget
                }
                settings.setControllerMapping(slot.descriptor, slot.playerId, mapping)
                controllerMaps[slot.descriptor to slot.playerId] = mapping
                val complete = mappingCompleted
                cancelButtonMapping()
                complete?.invoke()
            }
            return true
        }

        if (event.keyCode == KeyEvent.KEYCODE_BACK && event.action == KeyEvent.ACTION_UP) {
            // 返回鍵交由 Activity 或 BackHandler 統一處理
            return false
        }

        when (inputMode) {
            InputMode.UI_NAVIGATION -> {
                // TV 首頁/設定導航模式：處理 UI 快捷鍵 (Y 收藏, X 搜尋, L1/R1 切換分頁)
                val isFromController = slot != null ||
                    (event.source and InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD ||
                    (event.source and InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK
                if (isFromController && event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                    when (event.keyCode) {
                        KeyEvent.KEYCODE_BUTTON_Y, KeyEvent.KEYCODE_BUTTON_1 -> {
                            uiShortcutListener?.onToggleFavorite()
                            return true
                        }
                        KeyEvent.KEYCODE_BUTTON_X, KeyEvent.KEYCODE_BUTTON_4 -> {
                            uiShortcutListener?.onFocusSearch()
                            return true
                        }
                        KeyEvent.KEYCODE_BUTTON_L1, KeyEvent.KEYCODE_BUTTON_7 -> {
                            uiShortcutListener?.onPreviousCategory()
                            return true
                        }
                        KeyEvent.KEYCODE_BUTTON_R1, KeyEvent.KEYCODE_BUTTON_8 -> {
                            uiShortcutListener?.onNextCategory()
                            return true
                        }
                    }
                }
                // D-Pad, A (確認), B (取消) 等一律回傳 false，讓 Compose 焦點系統正常導航！
                return false
            }
            InputMode.PAUSE_MENU -> {
                // 暫停選單模式：僅允許 P1 與未指派之遙控器/鍵盤控制 UI (回傳 false)，其餘玩家事件阻斷
                if (slot == null || slot.playerId == 1) {
                    return false
                }
                return true
            }
            InputMode.IN_GAME -> {
                // 遊戲運行中模式：僅接收已分配玩家槽位的手把事件，避免飛鼠/未分配裝置誤控 1P
                if (slot == null) return false
                val playerIdx = slot.playerId - 1
                val retroKey = keyMap(slot)[event.keyCode] ?: return false
                val isDown = (event.action == KeyEvent.ACTION_DOWN)

                if (isDown) {
                    slot.digitalButtons = slot.digitalButtons or (1 shl retroKey)
                } else if (event.action == KeyEvent.ACTION_UP) {
                    slot.digitalButtons = slot.digitalButtons and (1 shl retroKey).inv()
                }

                flushPlayerInput(playerIdx)
                return true
            }
        }
    }

    fun handleMotionEvent(event: MotionEvent): Boolean {
        if (inputMode != InputMode.IN_GAME) {
            // 非遊戲中模式，讓類比軸向事件交由系統轉換為焦點滾動
            return false
        }
        if (event.action != MotionEvent.ACTION_MOVE ||
            (event.source and InputDevice.SOURCE_JOYSTICK) != InputDevice.SOURCE_JOYSTICK
        ) {
            return false
        }

        val deviceId = event.deviceId
        val slot = slots.firstOrNull { it.deviceId == deviceId } ?: return false
        val playerIdx = slot.playerId - 1

        val lx = filterDeadzone(event.getAxisValue(MotionEvent.AXIS_X))
        val ly = filterDeadzone(event.getAxisValue(MotionEvent.AXIS_Y))
        val rx = filterDeadzone(event.getAxisValue(MotionEvent.AXIS_Z))
        val ry = filterDeadzone(event.getAxisValue(MotionEvent.AXIS_RZ))

        slot.analogLeftX = (lx * 32767).toInt().toShort()
        slot.analogLeftY = (ly * 32767).toInt().toShort()
        slot.analogRightX = (rx * 32767).toInt().toShort()
        slot.analogRightY = (ry * 32767).toInt().toShort()

        val hatX = event.getAxisValue(MotionEvent.AXIS_HAT_X)
        val hatY = event.getAxisValue(MotionEvent.AXIS_HAT_Y)

        slot.axisButtons = axesToDirectionButtons(hatX, hatY, lx, ly)

        flushPlayerInput(playerIdx)
        return true
    }

    private fun filterDeadzone(value: Float): Float {
        return if (abs(value) < deadzone) 0.0f else value
    }

    private fun flushPlayerInput(port: Int) {
        if (port in 0..3) {
            val s = slots[port]
            nativeEmulator.nativeUpdateInput(
                port = port,
                buttons = s.digitalButtons or s.axisButtons,
                lx = s.analogLeftX,
                ly = s.analogLeftY,
                rx = s.analogRightX,
                ry = s.analogRightY,
                connected = s.isConnected
            )
        }
    }

    fun releaseAllInputs() {
        for (s in slots) {
            s.clearInput()
        }
        nativeEmulator.nativeReleaseAllInputs()
    }

    // AndroidInputManager.InputDeviceListener 回呼
    override fun onInputDeviceAdded(deviceId: Int) {
        refreshConnectedDevices()
    }

    override fun onInputDeviceRemoved(deviceId: Int) {
        val slot = slots.firstOrNull { it.deviceId == deviceId }
        if (slot != null) {
            val wasPlaying = inputMode == InputMode.IN_GAME
            slot.isConnected = false
            slot.lastUsedGeneric = false
            slot.clearInput()
            flushPlayerInput(slot.playerId - 1)
            if (wasPlaying) _disconnections.tryEmit(slot.playerId)
        }
        refreshConnectedDevices()
    }

    override fun onInputDeviceChanged(deviceId: Int) {
        refreshConnectedDevices()
    }

    override fun sendButton(playerId: Int, retroKey: Int, pressed: Boolean) {
        if (playerId !in 1..4) return
        val slot = slots[playerId - 1]
        slot.isConnected = true
        if (pressed) {
            slot.digitalButtons = slot.digitalButtons or (1 shl retroKey)
        } else {
            slot.digitalButtons = slot.digitalButtons and (1 shl retroKey).inv()
        }
        flushPlayerInput(playerId - 1)
    }

    override fun sendAnalog(playerId: Int, axis: Int, value: Float) {
        if (playerId !in 1..4) return
        val slot = slots[playerId - 1]
        slot.isConnected = true
        val clamped = (value.coerceIn(-1.0f, 1.0f) * 32767).toInt().toShort()
        when (axis) {
            RetroPadKey.ANALOG_LEFT_X -> slot.analogLeftX = clamped
            RetroPadKey.ANALOG_LEFT_Y -> slot.analogLeftY = clamped
            RetroPadKey.ANALOG_RIGHT_X -> slot.analogRightX = clamped
            RetroPadKey.ANALOG_RIGHT_Y -> slot.analogRightY = clamped
        }
        flushPlayerInput(playerId - 1)
    }

    private fun updateProfilesState() {
        _playerProfiles.value = slots.map {
            ControllerProfile(
                playerId = it.playerId,
                deviceDescriptor = it.descriptor,
                deviceName = it.deviceName,
                inputDeviceId = it.deviceId,
                isConnected = it.isConnected,
                deadzone = deadzone
            )
        }
    }
}
