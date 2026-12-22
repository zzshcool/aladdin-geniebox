package com.aladdin.geniebox.feature.setup

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.aladdin.geniebox.R
import com.aladdin.geniebox.app.AppLanguage
import com.aladdin.geniebox.app.GenieApplication
import com.aladdin.geniebox.feature.settings.rememberRomFolderPicker
import com.aladdin.geniebox.ui.component.FocusableButton
import com.aladdin.geniebox.ui.theme.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

@Composable
fun SetupScreen(
    onSetupComplete: () -> Unit
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val app = GenieApplication.instance
    val isTvDevice = remember { app.settingsRepository.isTvDevice() }
    val primaryFocus = remember { FocusRequester() }

    var statusMessage by remember { mutableStateOf("") }
    var isProcessing by remember { mutableStateOf(false) }
    var scannedGames by remember { mutableStateOf<Int?>(null) }

    val handleFolderSelected: (Uri) -> Unit = { uri ->
        scannedGames = null
        isProcessing = true
        statusMessage = AppLanguage.text(R.string.ui_checking_the_folder_and_requesting_persistent_access)
        try {
            val takeFlags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            context.contentResolver.takePersistableUriPermission(uri, takeFlags)
        } catch (_: Exception) {
            // 系統若不支援持久化授權，仍嘗試掃描當次授權來源
        }
        coroutineScope.launch {
            try {
                val sourceId = uri.lastPathSegment?.replace(":", "_") ?: "rom_source"
                app.romSourceRepository.registerSource(
                    id = sourceId,
                    displayName = AppLanguage.text(R.string.ui_game_storage_value, sourceId),
                    treeUri = uri.toString()
                )
                statusMessage = AppLanguage.text(R.string.ui_building_your_library_please_wait)
                var scanError: String? = null
                val count = app.romScanner.scanSource(sourceId, uri) { progress ->
                    if (progress.error != null) scanError = progress.error
                    statusMessage = progress.error ?: AppLanguage.text(
                        R.string.ui_scanning_value_value_games, progress.currentFile, progress.scannedCount
                    )
                }
                if (scanError != null) {
                    statusMessage = AppLanguage.text(R.string.ui_scan_failed_value, scanError)
                } else {
                    scannedGames = count
                    statusMessage = AppLanguage.text(
                        if (count == 0) R.string.ux_scan_empty else R.string.ux_scan_summary, count
                    )
                }
            } catch (e: CancellationException) {
                if (!kotlinx.coroutines.currentCoroutineContext().isActive) throw e
                statusMessage = ""
            } catch (e: Exception) {
                statusMessage = AppLanguage.text(R.string.ui_scan_failed_value, e.localizedMessage)
            } finally {
                isProcessing = false
            }
        }
    }

    val (openFolderPicker, _) = rememberRomFolderPicker(
        onFolderSelected = handleFolderSelected,
        onMessage = { statusMessage = it }
    )

    LaunchedEffect(isTvDevice) {
        if (isTvDevice) {
            withFrameNanos { }
            runCatching { primaryFocus.requestFocus() }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(BgDark)
            .safeDrawingPadding()
            .padding(horizontal = 32.dp, vertical = 24.dp)
            .verticalScroll(rememberScrollState()),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(18.dp),
            modifier = Modifier.widthIn(max = 520.dp)
        ) {
            Image(
                painter = painterResource(R.drawable.ic_launcher),
                contentDescription = null,
                modifier = Modifier
                    .size(64.dp)
                    .clip(RoundedCornerShape(16.dp))
            )

            Text(
                text = AppLanguage.text(R.string.ui_game_folders),
                style = MaterialTheme.typography.headlineLarge,
                color = TextPrimary,
                textAlign = TextAlign.Center
            )

            Text(
                text = AppLanguage.text(R.string.ui_add_a_game_folder_from_your_phone_usb),
                style = MaterialTheme.typography.bodyLarge,
                color = TextSecondary,
                textAlign = TextAlign.Center
            )

            if (isProcessing) {
                LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth(0.7f),
                    color = AladdinGold,
                    trackColor = CardDarkFocused
                )
            }

            if (statusMessage.isNotEmpty()) {
                Text(
                    text = statusMessage,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (isProcessing) AladdinGold else TextSecondary,
                    textAlign = TextAlign.Center
                )
            }

            Spacer(Modifier.height(4.dp))

            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                FocusableButton(
                    text = if (isProcessing) AppLanguage.text(R.string.ui_organizing_your_games)
                    else AppLanguage.text(R.string.ui_add_game_folder),
                    isPrimary = true,
                    enabled = !isProcessing,
                    modifier = Modifier.focusRequester(primaryFocus),
                    onClick = openFolderPicker
                )

                FocusableButton(
                    text = AppLanguage.text(
                        if (scannedGames != null) R.string.ux_continue_library
                        else R.string.ui_explore_the_library
                    ),
                    enabled = !isProcessing,
                    onClick = onSetupComplete
                )
            }
        }
    }
}
