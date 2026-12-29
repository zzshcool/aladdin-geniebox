package com.aladdin.geniebox.feature.player

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ExitToApp
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.aladdin.geniebox.R
import com.aladdin.geniebox.app.AppLanguage
import com.aladdin.geniebox.data.repository.CheatEntry
import com.aladdin.geniebox.data.repository.SettingsRepository
import com.aladdin.geniebox.domain.model.CoreDescriptor
import com.aladdin.geniebox.domain.model.Game
import com.aladdin.geniebox.domain.model.PlatformType
import com.aladdin.geniebox.domain.model.SaveMetadata
import com.aladdin.geniebox.ui.component.ConsoleKeyHint
import com.aladdin.geniebox.ui.component.ConsoleSettingRow
import com.aladdin.geniebox.ui.component.ConsoleVolumeControls
import com.aladdin.geniebox.ui.component.FocusableButton
import com.aladdin.geniebox.ui.theme.*
import java.io.File
import java.text.DateFormat
import java.util.Date

internal enum class PauseSubPage { ROOT, SAVES, OPTIONS, CHEATS }

internal fun formatShortTimestamp(timestamp: Long): String =
    DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(timestamp))

@Composable
internal fun PauseQuickMenu(
    game: Game,
    core: CoreDescriptor?,
    isTvDevice: Boolean,
    pausePage: PauseSubPage,
    onPausePageChange: (PauseSubPage) -> Unit,
    selectedSaveSlot: Int,
    onSelectSaveSlot: (Int) -> Unit,
    availableSaves: List<SaveMetadata>,
    compatibleSaves: List<SaveMetadata>,
    previousTimestamp: Long?,
    gameAspect: Int,
    gameFilter: Boolean,
    gameShader: Int,
    resolutionScale: Int,
    audioVolume: Float,
    playbackSpeed: Float,
    muteFastForward: Boolean,
    frameSkip: Boolean,
    supportsRewind: Boolean,
    rewindEnabled: Boolean,
    rewindReady: Boolean,
    nesReduceSlowdown: Boolean,
    cheats: List<CheatEntry>,
    totalDiscs: Int,
    currentDiscIndex: Int,
    menuBusy: Boolean,
    pauseStatusText: String,
    allowDiscard: Boolean,
    resumeFocusRequester: FocusRequester,
    subPageBackFocusRequester: FocusRequester,
    onResume: () -> Unit,
    onSaveAndReturn: () -> Unit,
    onRequestReset: () -> Unit,
    onLeaveWithoutSaving: () -> Unit,
    onSaveSlot: (Int) -> Unit,
    onRequestOverwrite: (Int) -> Unit,
    onLoadSlot: (slot: Int, previous: Boolean) -> Unit,
    onSelectDisc: (Int) -> Unit,
    onSelectAspectRatio: (Int) -> Unit,
    onToggleFilter: (Boolean) -> Unit,
    onSelectShader: (Int) -> Unit,
    onSelectResolutionScale: (Int) -> Unit,
    onChangeVolume: (Float) -> Unit,
    onEditControls: () -> Unit,
    onResetControls: () -> Unit,
    onSelectSpeed: (Float) -> Unit,
    onToggleMuteFastForward: (Boolean) -> Unit,
    onToggleFrameSkip: (Boolean) -> Unit,
    onToggleRewind: (Boolean) -> Unit,
    onTriggerRewind: () -> Unit,
    onToggleNesReduceSlowdown: (Boolean) -> Unit,
    onRequestAddCheat: () -> Unit,
    onRequestImportCheats: () -> Unit,
    onToggleCheat: (String) -> Unit,
    onDeleteCheat: (String) -> Unit
) {
    val context = LocalContext.current
    val selectedSave = remember(availableSaves, core?.coreId, selectedSaveSlot) {
        availableSaves.firstOrNull { it.coreId == core?.coreId && it.slotIndex == selectedSaveSlot }
    }
    val savedManualCount = remember(compatibleSaves, core?.coreId) {
        compatibleSaves.count { it.coreId == core?.coreId && it.slotIndex in 1..5 }
    }
    val enabledCheatCount = remember(cheats) { cheats.count { it.enabled } }
    val aspectSummary = AppLanguage.text(
        when (gameAspect) {
            1 -> R.string.ui_integer_scaling
            2 -> R.string.ui_stretch_to_screen
            else -> R.string.ui_original_default
        }
    )
    val speedSummary = "${playbackSpeed.toString().removeSuffix(".0")}×"

    val statusBanner: @Composable ColumnScope.() -> Unit = {
        if (menuBusy) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            Text(
                text = AppLanguage.text(R.string.ux_processing),
                style = MaterialTheme.typography.bodyMedium,
                color = TextSecondary
            )
        } else if (pauseStatusText.isNotEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (allowDiscard) CardDark else MaterialTheme.colorScheme.primaryContainer)
                    .padding(horizontal = 12.dp, vertical = 10.dp)
            ) {
                Text(
                    text = pauseStatusText,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (allowDiscard) AccentRed else MaterialTheme.colorScheme.onPrimaryContainer
                )
            }
        }
    }

    val savesSubPage: @Composable ColumnScope.() -> Unit = {
        PauseSubPageHeader(
            title = AppLanguage.text(R.string.polish_saves),
            enabled = !menuBusy,
            focusRequester = subPageBackFocusRequester,
            onBack = { onPausePageChange(PauseSubPage.ROOT) }
        )

        statusBanner()

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            PauseDrawerCard(horizontalPadding = 12.dp, spacing = 8.dp) {
                if (selectedSave != null) {
                    if (selectedSave.thumbnailPath == null) {
                        Text(
                            text = AppLanguage.text(R.string.play_no_preview),
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary
                        )
                    } else selectedSave.thumbnailPath.let { path ->
                        AsyncImage(
                            model = ImageRequest.Builder(context).data(File(path))
                                .memoryCacheKey("$path:${selectedSave.timestamp}").build(),
                            contentDescription = AppLanguage.text(R.string.play_save_preview),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(144.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(Color.Black)
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = AppLanguage.text(R.string.play_selected_slot, selectedSaveSlot),
                            style = MaterialTheme.typography.labelLarge,
                            color = TextPrimary
                        )
                        Text(
                            text = formatShortTimestamp(selectedSave.timestamp),
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSecondary
                        )
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = AppLanguage.text(R.string.play_selected_slot, selectedSaveSlot),
                            style = MaterialTheme.typography.labelLarge,
                            color = TextPrimary
                        )
                        Text(
                            text = AppLanguage.text(R.string.play_empty_slot),
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary
                        )
                    }
                }
                previousTimestamp?.let { timestamp ->
                    HorizontalDivider(color = DividerDark.copy(alpha = 0.45f))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = AppLanguage.text(R.string.save_previous_time, formatShortTimestamp(timestamp)),
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSecondary,
                            modifier = Modifier.weight(1f)
                        )
                        FocusableButton(
                            text = AppLanguage.text(R.string.save_load_previous),
                            enabled = !menuBusy,
                            onClick = { onLoadSlot(selectedSaveSlot, true) }
                        )
                    }
                }
            }

            ((1..5).toList() + availableSaves.filter { it.slotIndex > 5 }.map { it.slotIndex }.distinct()).forEach { slot ->
                val saved = availableSaves.firstOrNull { it.coreId == core?.coreId && it.slotIndex == slot }
                val compatible = saved != null && saved in compatibleSaves
                val status = when {
                    saved == null -> AppLanguage.text(R.string.play_empty_slot)
                    !compatible -> AppLanguage.text(R.string.play_incompatible_slot)
                    else -> AppLanguage.text(R.string.play_saved_slot)
                }
                PauseSlotCard(
                    slot = slot,
                    status = status,
                    timestampText = saved?.let { formatShortTimestamp(it.timestamp) },
                    selected = slot == selectedSaveSlot,
                    compatible = compatible,
                    enabled = !menuBusy,
                    onClick = { onSelectSaveSlot(slot) }
                )
            }

            if (totalDiscs > 1) {
                PauseDrawerCard {
                    Text(
                        text = AppLanguage.text(R.string.ui_change_disc),
                        style = MaterialTheme.typography.titleMedium,
                        color = TextPrimary
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        (0 until totalDiscs).forEach { disc ->
                            FocusableButton(
                                text = AppLanguage.text(R.string.ui_disc_value, disc + 1),
                                isPrimary = disc == currentDiscIndex,
                                enabled = !menuBusy,
                                onClick = { onSelectDisc(disc) }
                            )
                        }
                    }
                }
            }
        }

        HorizontalDivider(color = DividerDark.copy(alpha = 0.4f))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            FocusableButton(
                text = AppLanguage.text(R.string.polish_save_short),
                modifier = Modifier.weight(1f),
                isPrimary = true,
                enabled = !menuBusy && selectedSaveSlot in 1..5,
                onClick = {
                    if (selectedSave != null) onRequestOverwrite(selectedSaveSlot) else onSaveSlot(selectedSaveSlot)
                }
            )
            FocusableButton(
                text = AppLanguage.text(R.string.polish_load_short),
                modifier = Modifier.weight(1f),
                enabled = !menuBusy && selectedSave != null && selectedSave in compatibleSaves,
                onClick = { onLoadSlot(selectedSaveSlot, false) }
            )
        }
    }

    val optionsSubPage: @Composable ColumnScope.() -> Unit = {
        PauseSubPageHeader(
            title = AppLanguage.text(R.string.opt_game_options),
            enabled = !menuBusy,
            focusRequester = subPageBackFocusRequester,
            onBack = { onPausePageChange(PauseSubPage.ROOT) }
        )

        statusBanner()

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(bottom = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            PauseDrawerCard(spacing = 10.dp) {
                Text(
                    text = AppLanguage.text(R.string.opt_volume),
                    style = MaterialTheme.typography.titleMedium,
                    color = TextPrimary
                )
                ConsoleVolumeControls(
                    volume = audioVolume,
                    enabled = !menuBusy,
                    onVolumeChange = onChangeVolume
                )
            }

            PauseDrawerCard(spacing = 10.dp) {
                Text(
                    text = AppLanguage.text(R.string.opt_game_video),
                    style = MaterialTheme.typography.titleMedium,
                    color = TextPrimary
                )
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(
                        R.string.ui_original_default,
                        R.string.ui_integer_scaling,
                        R.string.ui_stretch_to_screen
                    ).forEachIndexed { index, label ->
                        FocusableButton(
                            text = AppLanguage.text(label),
                            isPrimary = gameAspect == index,
                            enabled = !menuBusy,
                            onClick = { onSelectAspectRatio(index) }
                        )
                    }
                }
            }

            if (game.platform != PlatformType.PSP) {
                PauseDrawerCard(spacing = 10.dp) {
                    Text(
                        text = AppLanguage.text(R.string.opt_shader),
                        style = MaterialTheme.typography.titleMedium,
                        color = TextPrimary
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf(
                            R.string.opt_shader_off,
                            R.string.opt_shader_crt,
                            R.string.opt_shader_lcd
                        ).forEachIndexed { mode, label ->
                            FocusableButton(
                                text = AppLanguage.text(label),
                                isPrimary = gameShader == mode,
                                enabled = !menuBusy,
                                onClick = { onSelectShader(mode) }
                            )
                        }
                    }
                }
            }

            if (game.platform == PlatformType.PS1 || game.platform == PlatformType.PSP) {
                val scales = if (game.platform == PlatformType.PSP) listOf(1, 2, 3) else listOf(1, 2)
                PauseDrawerCard(spacing = 10.dp) {
                    Text(
                        text = AppLanguage.text(R.string.opt_internal_resolution),
                        style = MaterialTheme.typography.titleMedium,
                        color = TextPrimary
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        scales.forEach { scale ->
                            FocusableButton(
                                text = "${scale}×",
                                isPrimary = resolutionScale == scale,
                                enabled = !menuBusy,
                                onClick = { onSelectResolutionScale(scale) }
                            )
                        }
                    }
                    Text(
                        text = AppLanguage.text(R.string.opt_resolution_hint),
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary
                    )
                }
            }

            ConsoleSettingRow(
                title = AppLanguage.text(R.string.opt_filter),
                trailing = {
                    Switch(
                        checked = gameFilter,
                        enabled = !menuBusy,
                        onCheckedChange = onToggleFilter
                    )
                }
            )

            if (!isTvDevice) {
                PauseDrawerCard(spacing = 8.dp) {
                    FocusableButton(
                        text = AppLanguage.text(R.string.opt_edit_controls),
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !menuBusy,
                        onClick = onEditControls
                    )
                    FocusableButton(
                        text = AppLanguage.text(R.string.opt_reset_game_controls),
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !menuBusy,
                        onClick = onResetControls
                    )
                }
            }

            PauseDrawerCard(spacing = 10.dp) {
                Text(
                    text = AppLanguage.text(R.string.play_speed),
                    style = MaterialTheme.typography.titleMedium,
                    color = TextPrimary
                )
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SettingsRepository.GAME_SPEEDS.forEach { speed ->
                        FocusableButton(
                            text = "${speed.toString().removeSuffix(".0")}×",
                            isPrimary = playbackSpeed == speed,
                            enabled = !menuBusy,
                            onClick = { onSelectSpeed(speed) }
                        )
                    }
                }
                Text(
                    text = AppLanguage.text(R.string.play_speed_hint),
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary
                )
            }

            ConsoleSettingRow(
                title = AppLanguage.text(R.string.play_mute_fast_forward),
                trailing = {
                    Switch(
                        checked = muteFastForward,
                        enabled = !menuBusy,
                        onCheckedChange = onToggleMuteFastForward
                    )
                }
            )

            ConsoleSettingRow(
                title = AppLanguage.text(R.string.opt_frame_skip),
                subtitle = AppLanguage.text(R.string.opt_performance_hint),
                trailing = {
                    Switch(
                        checked = frameSkip,
                        enabled = !menuBusy,
                        onCheckedChange = onToggleFrameSkip
                    )
                }
            )

            if (supportsRewind) {
                PauseDrawerCard(spacing = 8.dp) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = AppLanguage.text(R.string.opt_rewind),
                                style = MaterialTheme.typography.titleMedium,
                                color = TextPrimary
                            )
                            Text(
                                text = AppLanguage.text(R.string.opt_rewind_hint),
                                style = MaterialTheme.typography.bodyMedium,
                                color = TextSecondary
                            )
                        }
                        Switch(
                            checked = rewindEnabled,
                            enabled = !menuBusy,
                            onCheckedChange = onToggleRewind
                        )
                    }
                    if (rewindEnabled) {
                        FocusableButton(
                            text = AppLanguage.text(R.string.opt_rewind),
                            enabled = rewindReady && !menuBusy,
                            onClick = onTriggerRewind
                        )
                    }
                }
            }

            if (game.platform == PlatformType.NES) {
                ConsoleSettingRow(
                    title = AppLanguage.text(R.string.play_nes_reduce_slowdown),
                    subtitle = AppLanguage.text(R.string.play_nes_reduce_slowdown_hint),
                    trailing = {
                        Switch(
                            checked = nesReduceSlowdown,
                            enabled = !menuBusy,
                            onCheckedChange = onToggleNesReduceSlowdown
                        )
                    }
                )
            }

            Text(
                text = AppLanguage.text(R.string.opt_shortcuts),
                style = MaterialTheme.typography.bodyMedium,
                color = TextSecondary,
                modifier = Modifier.padding(horizontal = 4.dp)
            )
        }
    }

    val cheatsSubPage: @Composable ColumnScope.() -> Unit = {
        PauseSubPageHeader(
            title = AppLanguage.text(R.string.opt_cheats),
            enabled = !menuBusy,
            focusRequester = subPageBackFocusRequester,
            onBack = { onPausePageChange(PauseSubPage.ROOT) }
        )

        statusBanner()

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FocusableButton(
                text = AppLanguage.text(R.string.opt_cheat_add),
                modifier = Modifier.weight(1f),
                isPrimary = true,
                enabled = !menuBusy,
                onClick = onRequestAddCheat
            )
            FocusableButton(
                text = AppLanguage.text(R.string.opt_cheat_import),
                modifier = Modifier.weight(1f),
                enabled = !menuBusy,
                onClick = onRequestImportCheats
            )
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(bottom = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (cheats.isEmpty()) {
                PauseDrawerCard {
                    Text(
                        text = AppLanguage.text(R.string.opt_cheats_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary
                    )
                }
            } else {
                cheats.forEach { entry ->
                    PauseCheatCard(
                        entry = entry,
                        enabled = !menuBusy,
                        onToggle = { onToggleCheat(entry.id) },
                        onDelete = { onDeleteCheat(entry.id) }
                    )
                }
                Text(
                    text = AppLanguage.text(R.string.opt_cheat_hint),
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSecondary,
                    modifier = Modifier.padding(horizontal = 4.dp)
                )
            }
        }
    }

    val rootMenuPage: @Composable ColumnScope.() -> Unit = {
        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .width(4.dp)
                    .height(36.dp)
                    .clip(CircleShape)
                    .background(platformBrandColor(game.platform))
            )
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = game.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = TextPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = platformShortCode(game.platform),
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSecondary
                )
            }
        }

        statusBanner()

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            FocusableButton(
                text = AppLanguage.text(R.string.ui_resume_game),
                modifier = Modifier.fillMaxWidth().focusRequester(resumeFocusRequester),
                isPrimary = true,
                enabled = !menuBusy,
                onClick = onResume
            )

            PauseDrawerNavRow(
                title = AppLanguage.text(R.string.polish_saves),
                subtitle = "$savedManualCount / 5",
                icon = Icons.Default.Save,
                enabled = !menuBusy,
                onClick = { onPausePageChange(PauseSubPage.SAVES) }
            )
            PauseDrawerNavRow(
                title = AppLanguage.text(R.string.opt_game_options),
                subtitle = "$aspectSummary · $speedSummary",
                icon = Icons.Default.Tune,
                enabled = !menuBusy,
                onClick = { onPausePageChange(PauseSubPage.OPTIONS) }
            )
            PauseDrawerNavRow(
                title = AppLanguage.text(R.string.opt_cheats),
                subtitle = AppLanguage.text(R.string.opt_cheats_summary, enabledCheatCount, cheats.size),
                icon = Icons.Default.Code,
                enabled = !menuBusy,
                onClick = { onPausePageChange(PauseSubPage.CHEATS) }
            )

            HorizontalDivider(
                modifier = Modifier.padding(vertical = 3.dp),
                color = DividerDark.copy(alpha = 0.45f)
            )

            PauseDrawerActionRow(
                title = AppLanguage.text(R.string.ui_save_and_return_to_library),
                icon = Icons.AutoMirrored.Filled.ExitToApp,
                enabled = !menuBusy,
                onClick = onSaveAndReturn
            )
            PauseDrawerActionRow(
                title = AppLanguage.text(R.string.ui_restart),
                icon = Icons.Default.Refresh,
                enabled = !menuBusy,
                onClick = onRequestReset
            )
            PauseDrawerActionRow(
                title = AppLanguage.text(R.string.ui_leave_without_saving),
                icon = Icons.Default.Close,
                enabled = !menuBusy,
                destructive = true,
                onClick = onLeaveWithoutSaving
            )
        }

        if (isTvDevice) {
            HorizontalDivider(color = DividerDark.copy(alpha = 0.35f))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                ConsoleKeyHint("BACK", AppLanguage.text(R.string.ui_resume_game))
            }
        }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.38f))
            .safeDrawingPadding()
    ) {
        val isWide = maxWidth > maxHeight
        if (isWide) {
            Row(modifier = Modifier.fillMaxSize()) {
                Column(
                    modifier = Modifier
                        .width(if (isTvDevice) 416.dp else 360.dp)
                        .fillMaxHeight()
                        .background(RailBg.copy(alpha = 0.96f))
                        .padding(horizontal = 20.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    when (pausePage) {
                        PauseSubPage.ROOT -> rootMenuPage()
                        PauseSubPage.SAVES -> savesSubPage()
                        PauseSubPage.OPTIONS -> optionsSubPage()
                        PauseSubPage.CHEATS -> cheatsSubPage()
                    }
                }
                Box(
                    modifier = Modifier
                        .width(1.dp)
                        .fillMaxHeight()
                        .background(DividerDark.copy(alpha = 0.5f))
                )
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .focusProperties { canFocus = false }
                        .clickable(
                            enabled = !menuBusy && !isTvDevice,
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = onResume
                        )
                )
            }
        } else {
            Column(modifier = Modifier.fillMaxSize()) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .focusProperties { canFocus = false }
                        .clickable(
                            enabled = !menuBusy,
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = onResume
                        )
                )
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .fillMaxHeight(0.76f)
                        .clip(RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp))
                        .background(RailBg.copy(alpha = 0.97f))
                        .padding(horizontal = 18.dp, vertical = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    when (pausePage) {
                        PauseSubPage.ROOT -> rootMenuPage()
                        PauseSubPage.SAVES -> savesSubPage()
                        PauseSubPage.OPTIONS -> optionsSubPage()
                        PauseSubPage.CHEATS -> cheatsSubPage()
                    }
                }
            }
        }
    }
}

@Composable
private fun PauseDrawerCard(
    horizontalPadding: androidx.compose.ui.unit.Dp = 14.dp,
    spacing: androidx.compose.ui.unit.Dp = 8.dp,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(CardDark)
            .padding(horizontal = horizontalPadding, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(spacing),
        content = content
    )
}

@Composable
private fun PauseSubPageHeader(
    title: String,
    enabled: Boolean,
    focusRequester: FocusRequester,
    onBack: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .focusRequester(focusRequester)
            .clip(RoundedCornerShape(10.dp))
            .background(if (isFocused) scheme.primary else Color.Transparent)
            .clickable(enabled = enabled, interactionSource = interactionSource, indication = null, onClick = onBack)
            .padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Icon(
            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
            contentDescription = null,
            tint = if (isFocused) scheme.onPrimary else TextSecondary,
            modifier = Modifier.size(20.dp)
        )
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            color = if (isFocused) scheme.onPrimary else TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun PauseDrawerNavRow(
    title: String,
    subtitle: String,
    icon: ImageVector,
    enabled: Boolean,
    onClick: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()
    val scheme = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(12.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(if (isFocused) CardDarkFocused else CardDark)
            .then(if (isFocused) Modifier.border(2.5.dp, scheme.primary, shape) else Modifier)
            .clickable(enabled = enabled, interactionSource = interactionSource, indication = null, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (isFocused) scheme.primary else TextSecondary,
            modifier = Modifier.size(20.dp)
        )
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = if (enabled) TextPrimary else TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Icon(
            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = if (isFocused) scheme.primary else TextSecondary,
            modifier = Modifier.size(20.dp)
        )
    }
}

@Composable
private fun PauseDrawerActionRow(
    title: String,
    icon: ImageVector,
    enabled: Boolean,
    destructive: Boolean = false,
    onClick: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()
    val scheme = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(10.dp)
    val fgColor = when {
        !enabled -> TextSecondary.copy(alpha = 0.5f)
        isFocused && destructive -> scheme.onError
        isFocused -> scheme.onPrimary
        destructive -> AccentRed
        else -> TextPrimary
    }
    val bgColor = when {
        isFocused && destructive -> AccentRed
        isFocused -> scheme.primary
        else -> Color.Transparent
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 40.dp)
            .clip(shape)
            .background(bgColor)
            .clickable(enabled = enabled, interactionSource = interactionSource, indication = null, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = fgColor,
            modifier = Modifier.size(18.dp)
        )
        Text(
            text = title,
            style = MaterialTheme.typography.labelLarge,
            color = fgColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun PauseSlotCard(
    slot: Int,
    status: String,
    timestampText: String?,
    selected: Boolean,
    compatible: Boolean,
    enabled: Boolean,
    onClick: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()
    val scheme = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(10.dp)
    val bgColor = when {
        selected -> scheme.primaryContainer
        isFocused -> CardDarkFocused
        else -> CardDark
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(bgColor)
            .then(
                when {
                    isFocused -> Modifier.border(2.5.dp, scheme.primary, shape)
                    selected -> Modifier.border(1.dp, scheme.primary.copy(alpha = 0.55f), shape)
                    else -> Modifier
                }
            )
            .clickable(enabled = enabled, interactionSource = interactionSource, indication = null, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Box(
            modifier = Modifier
                .width(3.dp)
                .height(22.dp)
                .clip(CircleShape)
                .background(if (selected) scheme.primary else Color.Transparent)
        )
        Text(
            text = AppLanguage.text(R.string.ui_slot_value, slot),
            style = MaterialTheme.typography.titleMedium,
            color = if (selected) scheme.onPrimaryContainer else TextPrimary,
            modifier = Modifier.weight(1f)
        )
        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                if (compatible) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(AccentGreen)
                    )
                }
                Text(
                    text = status,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (compatible) AccentGreen else TextSecondary
                )
            }
            if (!timestampText.isNullOrEmpty()) {
                Text(
                    text = timestampText,
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSecondary
                )
            }
        }
    }
}

@Composable
private fun PauseCheatCard(
    entry: CheatEntry,
    enabled: Boolean,
    onToggle: () -> Unit,
    onDelete: () -> Unit
) {
    val toggleInteraction = remember { MutableInteractionSource() }
    val toggleFocused by toggleInteraction.collectIsFocusedAsState()
    val deleteInteraction = remember { MutableInteractionSource() }
    val deleteFocused by deleteInteraction.collectIsFocusedAsState()
    val scheme = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(10.dp)
    val bgColor = when {
        entry.enabled -> scheme.primaryContainer
        toggleFocused -> CardDarkFocused
        else -> CardDark
    }
    // 將切換區與刪除鈕拆為不相重疊的同層焦點元件，確保 TV 方向鍵右移能確實抵達刪除鈕
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(bgColor)
            .then(
                when {
                    toggleFocused -> Modifier.border(2.5.dp, scheme.primary, shape)
                    entry.enabled -> Modifier.border(1.dp, scheme.primary.copy(alpha = 0.55f), shape)
                    else -> Modifier
                }
            )
            .padding(end = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .clip(shape)
                .clickable(enabled = enabled, interactionSource = toggleInteraction, indication = null, onClick = onToggle)
                .padding(start = 12.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .height(26.dp)
                    .clip(CircleShape)
                    .background(if (entry.enabled) scheme.primary else Color.Transparent)
            )
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = entry.name,
                    style = MaterialTheme.typography.titleMedium,
                    color = if (entry.enabled) scheme.onPrimaryContainer else TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = AppLanguage.text(if (entry.enabled) R.string.opt_cheat_enabled else R.string.opt_cheat_disabled),
                        style = MaterialTheme.typography.labelSmall,
                        color = if (entry.enabled) AccentGreen else TextSecondary
                    )
                    Text(
                        text = entry.code,
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
        IconButton(
            enabled = enabled,
            interactionSource = deleteInteraction,
            onClick = onDelete,
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .background(if (deleteFocused) AccentRed else Color.Transparent)
                .then(
                    if (deleteFocused) Modifier.border(2.dp, Color.White.copy(alpha = 0.85f), RoundedCornerShape(8.dp))
                    else Modifier
                )
        ) {
            Icon(
                imageVector = Icons.Default.Delete,
                contentDescription = AppLanguage.text(R.string.opt_cheat_delete),
                tint = if (deleteFocused) scheme.onError else TextSecondary,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}
