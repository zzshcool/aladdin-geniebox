package com.aladdin.geniebox.feature.library

import android.content.ActivityNotFoundException
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.aladdin.geniebox.R
import com.aladdin.geniebox.app.AppLanguage
import com.aladdin.geniebox.app.GenieApplication
import com.aladdin.geniebox.domain.model.Game
import com.aladdin.geniebox.domain.model.PlatformType
import com.aladdin.geniebox.feature.settings.hasSystemDocumentPicker
import com.aladdin.geniebox.ui.component.*
import com.aladdin.geniebox.ui.theme.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date

enum class LibraryCategory(private val titleRes: Int, val platform: PlatformType? = null) {
    ALL(R.string.ui_all_games),
    NES(R.string.platform_nes, PlatformType.NES),
    GB(R.string.platform_gb, PlatformType.GB),
    GBA(R.string.platform_gba, PlatformType.GBA),
    SFC(R.string.ui_snes, PlatformType.SFC),
    PS1(R.string.platform_ps1, PlatformType.PS1),
    PSP(R.string.platform_psp, PlatformType.PSP),
    FAVORITES(R.string.ui_favorites),
    RECENT(R.string.ui_recently_played);

    val displayName: String get() = AppLanguage.text(titleRes)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(
    onGameSelect: (Game) -> Unit,
    onContinueGame: (Game) -> Unit,
    onNavigateSettings: () -> Unit,
    onNavigateWelcome: () -> Unit
) {
    val app = GenieApplication.instance
    val coroutineScope = rememberCoroutineScope()
    val isTvDevice = remember { app.settingsRepository.isTvDevice() }
    val configuration = LocalConfiguration.current
    val compactLandscape = !isTvDevice && configuration.screenWidthDp > configuration.screenHeightDp
    val restored = remember { app.settingsRepository.libraryState() }
    val gridState = rememberLazyGridState(restored.optInt("index"), restored.optInt("offset"))
    val cardFocusRequesters = remember { mutableMapOf<String, FocusRequester>() }
    val emptyActionFocus = remember { FocusRequester() }
    val searchCancelFocus = remember { FocusRequester() }
    val platformCategories = remember {
        LibraryCategory.entries.filter { it != LibraryCategory.FAVORITES && it != LibraryCategory.RECENT }
    }
    val tvCycleCategories = remember {
        listOf(
            LibraryCategory.ALL,
            LibraryCategory.RECENT,
            LibraryCategory.FAVORITES,
            LibraryCategory.NES,
            LibraryCategory.GB,
            LibraryCategory.GBA,
            LibraryCategory.SFC,
            LibraryCategory.PS1,
            LibraryCategory.PSP
        )
    }

    var selectedCategory by rememberSaveable {
        mutableStateOf(
            LibraryCategory.entries.firstOrNull { it.name == restored.optString("category") } ?: LibraryCategory.ALL
        )
    }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var isSearchActive by remember { mutableStateOf(false) }
    var focusedGameId by rememberSaveable { mutableStateOf(restored.optString("focused").takeIf { it.isNotEmpty() }) }

    var sortOrder by rememberSaveable { mutableIntStateOf(restored.optInt("sort")) }
    var showSortMenu by remember { mutableStateOf(false) }
    var offlineGame by remember { mutableStateOf<Game?>(null) }
    var actionMenuGame by remember { mutableStateOf<Game?>(null) }
    var editGameId by rememberSaveable { mutableStateOf<String?>(null) }

    val hasActiveLibraryOverlay = showSortMenu || offlineGame != null || actionMenuGame != null ||
        editGameId != null || isSearchActive || searchQuery.isNotEmpty()
    // 返回鍵優先關閉選單、對話框與搜尋；手機端在最外層退回歡迎／設定引導頁，TV 端交由系統退出
    BackHandler(enabled = !isTvDevice || hasActiveLibraryOverlay) {
        when {
            showSortMenu -> showSortMenu = false
            offlineGame != null -> offlineGame = null
            actionMenuGame != null -> actionMenuGame = null
            editGameId != null -> editGameId = null
            isSearchActive || searchQuery.isNotEmpty() -> {
                searchQuery = ""
                isSearchActive = false
            }
            !isTvDevice -> onNavigateWelcome()
        }
    }

    val allGames by remember { app.gameRepository.getAllGames() }.collectAsState(initial = emptyList())
    val favoriteGames by remember { app.gameRepository.getFavoriteGames() }.collectAsState(initial = emptyList())
    val recentGames by remember { app.gameRepository.getRecentGames() }.collectAsState(initial = emptyList())
    val platformCounts by remember(allGames) {
        derivedStateOf { allGames.groupingBy { it.platform }.eachCount() }
    }

    val displayedGames by produceState(
        emptyList<Game>(),
        allGames,
        favoriteGames,
        recentGames,
        selectedCategory,
        searchQuery,
        sortOrder
    ) {
        value = withContext(Dispatchers.Default) {
            val baseList = when (selectedCategory) {
                LibraryCategory.ALL -> allGames
                LibraryCategory.NES -> allGames.filter { it.platform == PlatformType.NES }
                LibraryCategory.GB -> allGames.filter { it.platform == PlatformType.GB }
                LibraryCategory.GBA -> allGames.filter { it.platform == PlatformType.GBA }
                LibraryCategory.SFC -> allGames.filter { it.platform == PlatformType.SFC }
                LibraryCategory.PS1 -> allGames.filter { it.platform == PlatformType.PS1 }
                LibraryCategory.PSP -> allGames.filter { it.platform == PlatformType.PSP }
                LibraryCategory.FAVORITES -> favoriteGames
                LibraryCategory.RECENT -> recentGames
            }
            val filtered = if (searchQuery.trim().isEmpty()) {
                baseList
            } else {
                baseList.filter { g ->
                    com.aladdin.geniebox.data.scanner.PinyinZhuYinIndex.matches(
                        title = g.title,
                        pinyinIndex = g.pinyinIndex,
                        zhuyinIndex = g.zhuyinIndex,
                        query = searchQuery
                    )
                }
            }
            when (sortOrder) {
                1 -> filtered.sortedBy { it.title.lowercase() }
                2 -> filtered.sortedByDescending { it.lastPlayedTime ?: 0L }
                else -> filtered
            }
        }
    }

    val navigation by rememberUpdatedState {
        app.settingsRepository.saveLibraryState(
            selectedCategory.name,
            "",
            sortOrder,
            gridState.firstVisibleItemIndex,
            gridState.firstVisibleItemScrollOffset,
            focusedGameId
        )
    }
    DisposableEffect(Unit) { onDispose { navigation() } }
    LaunchedEffect(Unit) {
        snapshotFlow {
            listOf(
                selectedCategory.name,
                searchQuery,
                sortOrder,
                gridState.firstVisibleItemIndex,
                gridState.firstVisibleItemScrollOffset,
                focusedGameId
            )
        }.collectLatest { delay(350); navigation() }
    }
    val displayedIds = remember(displayedGames) { displayedGames.map { it.id } }
    val displayedIdSet = remember(displayedIds) { displayedIds.toSet() }
    val duplicateTitles = remember(displayedGames) {
        displayedGames.groupingBy { it.title }.eachCount().filterValues { it > 1 }.keys
    }
    val searchPlaceholder = if (selectedCategory == LibraryCategory.ALL) {
        AppLanguage.text(R.string.ui_search_games)
    } else {
        AppLanguage.text(R.string.ux_search_in_category, selectedCategory.displayName)
    }
    LaunchedEffect(displayedIdSet) {
        cardFocusRequesters.keys.retainAll(displayedIdSet)
    }

    val continueEntry by app.latestContinueEntry.collectAsState()
    val continueGame = continueEntry?.first
    val continueSave = continueEntry?.second

    var pendingFocusRestoreId by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(pendingFocusRestoreId) {
        val id = pendingFocusRestoreId ?: return@LaunchedEffect
        withFrameNanos { }
        runCatching { cardFocusRequesters[id]?.requestFocus() }
        pendingFocusRestoreId = null
    }
    LaunchedEffect(isTvDevice, displayedIds, isSearchActive) {
        // 僅在搜尋框主動輸入期間停止搶焦點；從搜尋結果啟動遊戲返回時 (!isSearchActive) 仍恢復焦點
        if (!isTvDevice || isSearchActive) return@LaunchedEffect
        if (displayedIds.isEmpty()) {
            withFrameNanos { }
            if (searchQuery.isNotEmpty()) {
                runCatching { searchCancelFocus.requestFocus() }
            } else {
                runCatching { emptyActionFocus.requestFocus() }
            }
            return@LaunchedEffect
        }
        val restoreGameId = focusedGameId?.takeIf { it in displayedIdSet } ?: displayedIds.firstOrNull()
        if (restoreGameId != null) {
            val index = displayedIds.indexOf(restoreGameId)
            if (index >= 0) {
                if (gridState.layoutInfo.visibleItemsInfo.none { it.key == restoreGameId }) {
                    gridState.scrollToItem(index)
                }
                withFrameNanos { }
                runCatching { cardFocusRequesters[restoreGameId]?.requestFocus() }
            }
        }
    }

    var editTitle by rememberSaveable { mutableStateOf("") }
    var editCover by rememberSaveable { mutableStateOf<String?>(null) }
    var editError by remember { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    val coverPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) try {
            context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            editCover = uri.toString()
        } catch (e: Exception) {
            editError = AppLanguage.text(R.string.ux_action_failed, e.localizedMessage ?: "")
        }
    }
    val openEditDialog: (Game) -> Unit = { game ->
        editGameId = game.id
        editTitle = game.title
        editCover = game.coverUri
        editError = null
    }
    val toggleFavorite: (Game) -> Unit = { game ->
        coroutineScope.launch {
            app.gameRepository.toggleFavorite(game.id, game.isFavorite)
        }
    }

    editGameId?.let { id ->
        val closeEdit = {
            editGameId = null
            if (isTvDevice) pendingFocusRestoreId = id
        }
        AlertDialog(
            onDismissRequest = closeEdit,
            title = { Text(AppLanguage.text(R.string.opt_edit_game)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedTextField(
                        value = editTitle,
                        onValueChange = { editTitle = it },
                        singleLine = true,
                        label = { Text(AppLanguage.text(R.string.opt_game_name)) }
                    )
                    editCover?.let {
                        AsyncImage(
                            model = it,
                            contentDescription = null,
                            modifier = Modifier.height(100.dp).clip(RoundedCornerShape(8.dp))
                        )
                    }
                    TextButton(onClick = {
                        if (!hasSystemDocumentPicker(context, Intent.ACTION_OPEN_DOCUMENT, "image/*")) {
                            editError = AppLanguage.text(R.string.tv_file_picker_unavailable)
                        } else {
                            try {
                                coverPicker.launch(arrayOf("image/*"))
                            } catch (_: ActivityNotFoundException) {
                                editError = AppLanguage.text(R.string.tv_file_picker_unavailable)
                            }
                        }
                    }) { Text(AppLanguage.text(R.string.opt_choose_cover)) }
                    TextButton(onClick = {
                        coroutineScope.launch {
                            app.settingsRepository.setGamePresentation(id, null, null)
                            closeEdit()
                        }
                    }) { Text(AppLanguage.text(R.string.opt_reset_game)) }
                    editError?.let { Text(it, color = AccentRed, style = MaterialTheme.typography.bodyMedium) }
                }
            },
            confirmButton = {
                FocusableButton(
                    text = AppLanguage.text(R.string.polish_save_short),
                    isPrimary = true,
                    enabled = editTitle.isNotBlank(),
                    onClick = {
                        coroutineScope.launch {
                            app.settingsRepository.setGamePresentation(id, editTitle.trim(), editCover)
                            closeEdit()
                        }
                    }
                )
            },
            dismissButton = {
                TextButton(onClick = closeEdit) { Text(AppLanguage.text(R.string.ux_cancel)) }
            }
        )
    }

    actionMenuGame?.let { game ->
        val closeMenu = {
            actionMenuGame = null
            if (isTvDevice) pendingFocusRestoreId = game.id
        }
        AlertDialog(
            onDismissRequest = closeMenu,
            title = { Text(game.title, maxLines = 2, overflow = TextOverflow.Ellipsis) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    FocusableButton(
                        text = AppLanguage.text(R.string.tv_action_play),
                        modifier = Modifier.fillMaxWidth(),
                        isPrimary = true,
                        onClick = {
                            actionMenuGame = null
                            if (game.isAvailable) onGameSelect(game) else offlineGame = game
                        }
                    )
                    FocusableButton(
                        text = AppLanguage.text(
                            if (game.isFavorite) R.string.ux_remove_favorite else R.string.ux_add_favorite,
                            game.title
                        ),
                        modifier = Modifier.fillMaxWidth(),
                        onClick = {
                            toggleFavorite(game)
                            closeMenu()
                        }
                    )
                    FocusableButton(
                        text = AppLanguage.text(R.string.opt_edit_game),
                        modifier = Modifier.fillMaxWidth(),
                        onClick = {
                            actionMenuGame = null
                            openEditDialog(game)
                        }
                    )
                    if (!game.isAvailable) {
                        FocusableButton(
                            text = AppLanguage.text(R.string.ux_remove_offline_game),
                            modifier = Modifier.fillMaxWidth(),
                            onClick = {
                                actionMenuGame = null
                                coroutineScope.launch {
                                    app.gameRepository.removeUnavailableGame(game.id)
                                }
                            }
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = closeMenu) { Text(AppLanguage.text(R.string.ux_cancel)) }
            }
        )
    }

    val currentDisplayedGames by rememberUpdatedState(displayedGames)
    val searchFocusRequester = remember { FocusRequester() }
    val openSearch: () -> Unit = {
        isSearchActive = true
        coroutineScope.launch {
            withFrameNanos { }
            runCatching { searchFocusRequester.requestFocus() }
        }
    }

    DisposableEffect(Unit) {
        app.inputManager.uiShortcutListener = object : com.aladdin.geniebox.input.UiShortcutListener {
            override fun onToggleFavorite() {
                val targetGame = currentDisplayedGames.find { it.id == focusedGameId } ?: return
                toggleFavorite(targetGame)
            }

            override fun onFocusSearch() {
                openSearch()
            }

            override fun onPreviousCategory() {
                val values = if (isTvDevice) tvCycleCategories else platformCategories
                val prevIdx = (values.indexOf(selectedCategory).coerceAtLeast(0) - 1 + values.size) % values.size
                selectedCategory = values[prevIdx]
            }

            override fun onNextCategory() {
                val values = if (isTvDevice) tvCycleCategories else platformCategories
                val nextIdx = (values.indexOf(selectedCategory).coerceAtLeast(0) + 1) % values.size
                selectedCategory = values[nextIdx]
            }
        }
        onDispose { app.inputManager.uiShortcutListener = null }
    }

    val sortMenu: @Composable () -> Unit = {
        Box {
            if (isTvDevice) {
                FocusableButton(text = AppLanguage.text(R.string.ux_sort), onClick = { showSortMenu = true })
            } else {
                IconButton(onClick = { showSortMenu = true }) {
                    Icon(
                        Icons.AutoMirrored.Filled.Sort,
                        contentDescription = AppLanguage.text(R.string.ux_sort),
                        tint = TextSecondary
                    )
                }
            }
            DropdownMenu(expanded = showSortMenu, onDismissRequest = { showSortMenu = false }) {
                listOf(R.string.ux_default_order, R.string.ux_title_order, R.string.ux_recent_order)
                    .forEachIndexed { order, label ->
                        DropdownMenuItem(
                            text = { Text(AppLanguage.text(label)) },
                            onClick = { sortOrder = order; showSortMenu = false }
                        )
                    }
            }
        }
    }

    val libraryBody: @Composable (Modifier) -> Unit = { bodyModifier ->
        Column(modifier = bodyModifier) {
            if (continueGame != null && continueSave != null && searchQuery.isBlank() && selectedCategory == LibraryCategory.ALL) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = if (isTvDevice) 28.dp else 16.dp, vertical = 6.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(CardDark)
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .width(4.dp)
                            .height(34.dp)
                            .clip(CircleShape)
                            .background(platformBrandColor(continueGame.platform))
                    )
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = AppLanguage.text(R.string.opt_continue_game, continueGame.title),
                            style = MaterialTheme.typography.titleMedium,
                            color = TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT)
                                .format(Date(continueSave.timestamp)),
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary
                        )
                    }
                    FocusableButton(
                        text = AppLanguage.text(R.string.ui_resume_game),
                        isPrimary = true,
                        onClick = { onContinueGame(continueGame) }
                    )
                }
            }

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = if (isTvDevice) 28.dp else if (compactLandscape) 12.dp else 16.dp)
            ) {
                if (displayedGames.isEmpty()) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(
                            modifier = Modifier.widthIn(max = 460.dp).verticalScroll(rememberScrollState()),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(56.dp)
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(CardDark),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = when {
                                        searchQuery.isNotEmpty() -> Icons.Default.Search
                                        selectedCategory == LibraryCategory.FAVORITES -> Icons.Default.Favorite
                                        selectedCategory == LibraryCategory.RECENT -> Icons.Default.History
                                        else -> Icons.Default.FolderOpen
                                    },
                                    contentDescription = null,
                                    tint = TextSecondary,
                                    modifier = Modifier.size(26.dp)
                                )
                            }
                            Text(
                                text = when {
                                    searchQuery.isNotEmpty() -> AppLanguage.text(R.string.ui_no_results_for_value, searchQuery)
                                    selectedCategory == LibraryCategory.FAVORITES -> AppLanguage.text(R.string.ui_keep_your_favorites_here)
                                    selectedCategory == LibraryCategory.RECENT -> AppLanguage.text(R.string.ui_your_next_game_starts_here)
                                    allGames.isNotEmpty() -> AppLanguage.text(R.string.ux_platform_empty_title)
                                    else -> AppLanguage.text(R.string.ui_start_your_collection_with_a_folder)
                                },
                                style = MaterialTheme.typography.titleLarge,
                                color = TextPrimary,
                                textAlign = TextAlign.Center
                            )
                            Text(
                                text = when {
                                    searchQuery.isNotEmpty() -> AppLanguage.text(R.string.ui_try_another_name_or_search_by_pinyin)
                                    selectedCategory == LibraryCategory.FAVORITES -> AppLanguage.text(
                                        if (isTvDevice) R.string.ux_favorites_hint_tv else R.string.ux_favorites_hint
                                    )
                                    selectedCategory == LibraryCategory.RECENT -> AppLanguage.text(R.string.ux_recent_hint)
                                    allGames.isNotEmpty() -> AppLanguage.text(R.string.ux_platform_empty_hint)
                                    else -> AppLanguage.text(R.string.ui_add_a_game_folder_from_your_phone_usb)
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = TextSecondary,
                                textAlign = TextAlign.Center
                            )
                            Spacer(Modifier.height(4.dp))
                            FocusableButton(
                                text = if (allGames.isNotEmpty()) AppLanguage.text(R.string.ux_browse_all)
                                else AppLanguage.text(R.string.ui_add_game_folder),
                                isPrimary = true,
                                modifier = Modifier.focusRequester(emptyActionFocus),
                                onClick = {
                                    if (allGames.isNotEmpty()) {
                                        selectedCategory = LibraryCategory.ALL
                                        searchQuery = ""
                                        isSearchActive = false
                                    } else {
                                        onNavigateSettings()
                                    }
                                }
                            )
                        }
                    }
                } else {
                    BoxWithConstraints(Modifier.fillMaxSize()) {
                        val posterHeight = when {
                            isTvDevice -> ((maxHeight - 40.dp) / 2).coerceIn(144.dp, 224.dp)
                            compactLandscape -> maxHeight.coerceIn(136.dp, 210.dp)
                            else -> 220.dp
                        }
                        LazyVerticalGrid(
                            state = gridState,
                            columns = GridCells.Adaptive(minSize = if (isTvDevice) 168.dp else 136.dp),
                            contentPadding = PaddingValues(vertical = if (compactLandscape) 6.dp else 14.dp),
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp),
                            modifier = Modifier.fillMaxSize()
                        ) {
                            items(displayedGames, key = { it.id }) { game ->
                                GamePosterCard(
                                    game = game,
                                    cardHeight = posterHeight,
                                    formatBadge = if (game.title in duplicateTitles) gameFormatBadge(game) else null,
                                    focusRequester = if (isTvDevice) cardFocusRequesters.getOrPut(game.id) { FocusRequester() } else null,
                                    onPlay = {
                                        focusedGameId = game.id
                                        if (game.isAvailable) onGameSelect(game) else offlineGame = game
                                    },
                                    onEdit = { openEditDialog(game) },
                                    onOpenMenu = {
                                        focusedGameId = game.id
                                        actionMenuGame = game
                                    },
                                    onToggleFavorite = { toggleFavorite(game) },
                                    onFocused = { focusedGameId = game.id }
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (isTvDevice) {
        // TV 10-Foot 簡約雙欄主機介面：左側固定導覽（含全部、最近、收藏與各平台），右側海報牆
        Row(modifier = Modifier.fillMaxSize().background(BgDark)) {
            Column(
                modifier = Modifier
                    .width(192.dp)
                    .fillMaxHeight()
                    .background(RailBg)
                    .padding(horizontal = 12.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Image(
                        painter = painterResource(R.drawable.ic_launcher),
                        contentDescription = null,
                        modifier = Modifier.size(26.dp).clip(RoundedCornerShape(7.dp))
                    )
                    Text(
                        text = "GenieBox",
                        style = MaterialTheme.typography.titleMedium,
                        color = TextPrimary
                    )
                }

                Spacer(Modifier.height(4.dp))

                Column(
                    modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    ConsoleNavItem(
                        label = LibraryCategory.ALL.displayName,
                        selected = selectedCategory == LibraryCategory.ALL,
                        icon = Icons.Default.Apps,
                        badge = allGames.size.takeIf { it > 0 }?.toString(),
                        compact = true,
                        onClick = { selectedCategory = LibraryCategory.ALL }
                    )
                    ConsoleNavItem(
                        label = LibraryCategory.RECENT.displayName,
                        selected = selectedCategory == LibraryCategory.RECENT,
                        icon = Icons.Default.History,
                        badge = recentGames.size.takeIf { it > 0 }?.toString(),
                        compact = true,
                        onClick = { selectedCategory = LibraryCategory.RECENT }
                    )
                    ConsoleNavItem(
                        label = LibraryCategory.FAVORITES.displayName,
                        selected = selectedCategory == LibraryCategory.FAVORITES,
                        icon = Icons.Default.Favorite,
                        badge = favoriteGames.size.takeIf { it > 0 }?.toString(),
                        compact = true,
                        onClick = { selectedCategory = LibraryCategory.FAVORITES }
                    )

                    HorizontalDivider(
                        modifier = Modifier.padding(vertical = 5.dp, horizontal = 8.dp),
                        color = DividerDark.copy(alpha = 0.45f)
                    )

                    listOf(
                        LibraryCategory.NES,
                        LibraryCategory.GB,
                        LibraryCategory.GBA,
                        LibraryCategory.SFC,
                        LibraryCategory.PS1,
                        LibraryCategory.PSP
                    ).forEach { category ->
                        val platform = category.platform!!
                        val count = platformCounts[platform] ?: 0
                        val sidebarLabel = when (platform) {
                            PlatformType.NES -> "NES"
                            PlatformType.GB -> "GB / GBC"
                            PlatformType.GBA -> "GBA"
                            PlatformType.SFC -> "SFC"
                            PlatformType.PS1 -> "PS"
                            PlatformType.PSP -> "PSP"
                        }
                        val platformIcon = when (platform) {
                            PlatformType.NES -> R.drawable.ic_platform_nes
                            PlatformType.GB -> R.drawable.ic_platform_gb
                            PlatformType.GBA -> R.drawable.ic_platform_gba
                            PlatformType.SFC -> R.drawable.ic_platform_sfc
                            PlatformType.PS1 -> R.drawable.ic_platform_ps1
                            PlatformType.PSP -> R.drawable.ic_platform_psp
                        }
                        ConsoleNavItem(
                            label = sidebarLabel,
                            selected = selectedCategory == category,
                            iconRes = platformIcon,
                            iconTint = platformBrandColor(platform),
                            badge = count.takeIf { it > 0 }?.toString(),
                            compact = true,
                            onClick = { selectedCategory = category }
                        )
                    }
                }

                HorizontalDivider(
                    modifier = Modifier.padding(vertical = 5.dp, horizontal = 8.dp),
                    color = DividerDark.copy(alpha = 0.45f)
                )

                ConsoleNavItem(
                    label = AppLanguage.text(R.string.ui_search_games),
                    selected = isSearchActive || searchQuery.isNotEmpty(),
                    icon = Icons.Default.Search,
                    compact = true,
                    onClick = openSearch
                )
                ConsoleNavItem(
                    label = AppLanguage.text(R.string.ui_settings),
                    selected = false,
                    icon = Icons.Default.Settings,
                    compact = true,
                    onClick = onNavigateSettings
                )
            }

            Column(modifier = Modifier.weight(1f).fillMaxHeight()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 28.dp, end = 28.dp, top = 18.dp, bottom = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (isSearchActive || searchQuery.isNotEmpty()) {
                        OutlinedTextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            placeholder = { Text(searchPlaceholder) },
                            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                            singleLine = true,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.weight(1f).focusRequester(searchFocusRequester)
                        )
                        FocusableButton(
                            text = AppLanguage.text(R.string.ux_cancel),
                            modifier = Modifier.focusRequester(searchCancelFocus),
                            onClick = { searchQuery = ""; isSearchActive = false }
                        )
                    } else {
                        Text(
                            text = selectedCategory.displayName,
                            style = MaterialTheme.typography.headlineMedium,
                            color = TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(CardDark)
                                .padding(horizontal = 10.dp, vertical = 4.dp)
                        ) {
                            Text(
                                text = displayedGames.size.toString(),
                                style = MaterialTheme.typography.labelMedium,
                                color = TextSecondary
                            )
                        }
                        Spacer(Modifier.weight(1f))
                        sortMenu()
                    }
                }

                libraryBody(Modifier.weight(1f).fillMaxWidth())

                HorizontalDivider(color = DividerDark.copy(alpha = 0.35f))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 28.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(20.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ConsoleKeyHint("OK", AppLanguage.text(R.string.tv_action_play))
                    ConsoleKeyHint("OK+", AppLanguage.text(R.string.tv_hint_options))
                    ConsoleKeyHint("Y", AppLanguage.text(R.string.ui_favorites_34))
                    ConsoleKeyHint("L / R", AppLanguage.text(R.string.tv_hint_switch))
                }
            }
        }
    } else {
        Scaffold(
            containerColor = BgDark,
            topBar = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(BgDark)
                        .padding(horizontal = 16.dp, vertical = if (compactLandscape) 6.dp else 12.dp),
                    verticalArrangement = Arrangement.spacedBy(if (compactLandscape) 6.dp else 10.dp)
                ) {
                    if (compactLandscape) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            IconButton(onClick = onNavigateWelcome) {
                                Icon(
                                    Icons.AutoMirrored.Filled.ArrowBack,
                                    contentDescription = AppLanguage.text(R.string.ui_welcome),
                                    tint = TextSecondary
                                )
                            }
                            if (isSearchActive || searchQuery.isNotEmpty()) {
                                OutlinedTextField(
                                    value = searchQuery,
                                    onValueChange = { searchQuery = it },
                                    placeholder = { Text(searchPlaceholder) },
                                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                                    singleLine = true,
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.weight(1f).height(52.dp).focusRequester(searchFocusRequester)
                                )
                                IconButton(onClick = { searchQuery = ""; isSearchActive = false }) {
                                    Icon(
                                        Icons.Default.Close,
                                        contentDescription = AppLanguage.text(R.string.polish_close_search),
                                        tint = TextSecondary
                                    )
                                }
                            } else {
                                Text(
                                    text = "${selectedCategory.displayName} · ${displayedGames.size}",
                                    style = MaterialTheme.typography.titleLarge,
                                    color = TextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                IconButton(onClick = openSearch) {
                                    Icon(
                                        Icons.Default.Search,
                                        contentDescription = AppLanguage.text(R.string.ui_search_games),
                                        tint = TextSecondary
                                    )
                                }
                            }
                            sortMenu()
                        }
                    } else {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                modifier = Modifier.weight(1f),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Image(
                                    painter = painterResource(R.drawable.ic_launcher),
                                    contentDescription = null,
                                    modifier = Modifier.size(38.dp).clip(RoundedCornerShape(10.dp))
                                )
                                Column {
                                    Text(
                                        text = when (selectedCategory) {
                                            LibraryCategory.FAVORITES -> AppLanguage.text(R.string.ui_favorites)
                                            LibraryCategory.RECENT -> AppLanguage.text(R.string.ui_recently_played)
                                            else -> AppLanguage.text(R.string.ui_library)
                                        },
                                        style = MaterialTheme.typography.titleLarge,
                                        color = TextPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = AppLanguage.text(R.string.ux_game_count, displayedGames.size),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = TextSecondary
                                    )
                                }
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                sortMenu()
                                TextButton(onClick = onNavigateWelcome) {
                                    Text(AppLanguage.text(R.string.ui_welcome))
                                }
                            }
                        }
                        OutlinedTextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            placeholder = {
                                Text(
                                    if (selectedCategory == LibraryCategory.ALL) AppLanguage.text(R.string.ui_search_your_games)
                                    else searchPlaceholder,
                                    color = TextTertiary
                                )
                            },
                            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = TextSecondary) },
                            trailingIcon = {
                                if (searchQuery.isNotEmpty()) {
                                    IconButton(onClick = { searchQuery = "" }) {
                                        Icon(
                                            Icons.Default.Close,
                                            contentDescription = AppLanguage.text(R.string.polish_clear_search)
                                        )
                                    }
                                }
                            },
                            singleLine = true,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth().focusRequester(searchFocusRequester),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = AladdinGold,
                                unfocusedBorderColor = Color.Transparent,
                                focusedContainerColor = CardDark,
                                unfocusedContainerColor = CardDark,
                                focusedTextColor = TextPrimary,
                                unfocusedTextColor = TextPrimary,
                                cursorColor = AladdinGold
                            )
                        )
                    }

                    if (selectedCategory != LibraryCategory.FAVORITES && selectedCategory != LibraryCategory.RECENT) {
                        ScrollableTabRow(
                            selectedTabIndex = platformCategories.indexOf(selectedCategory).coerceAtLeast(0),
                            containerColor = BgDark,
                            contentColor = AladdinGold,
                            edgePadding = 0.dp,
                            divider = {}
                        ) {
                            platformCategories.forEach { category ->
                                val isSelected = category == selectedCategory
                                Tab(
                                    selected = isSelected,
                                    onClick = { selectedCategory = category },
                                    text = {
                                        Text(
                                            text = category.displayName,
                                            style = MaterialTheme.typography.labelLarge,
                                            color = if (isSelected) TextPrimary else TextSecondary
                                        )
                                    }
                                )
                            }
                        }
                    }
                }
            },
            bottomBar = {
                if (!compactLandscape) {
                    NavigationBar(containerColor = RailBg, tonalElevation = 0.dp) {
                        NavigationBarItem(
                            selected = selectedCategory != LibraryCategory.FAVORITES && selectedCategory != LibraryCategory.RECENT,
                            onClick = { selectedCategory = LibraryCategory.ALL },
                            icon = { Icon(Icons.Default.Apps, contentDescription = null) },
                            label = { Text(AppLanguage.text(R.string.ui_library)) }
                        )
                        NavigationBarItem(
                            selected = selectedCategory == LibraryCategory.RECENT,
                            onClick = { selectedCategory = LibraryCategory.RECENT },
                            icon = { Icon(Icons.Default.History, contentDescription = null) },
                            label = { Text(AppLanguage.text(R.string.ui_recent)) }
                        )
                        NavigationBarItem(
                            selected = selectedCategory == LibraryCategory.FAVORITES,
                            onClick = { selectedCategory = LibraryCategory.FAVORITES },
                            icon = { Icon(Icons.Default.Favorite, contentDescription = null) },
                            label = { Text(AppLanguage.text(R.string.ui_favorites_34)) }
                        )
                        NavigationBarItem(
                            selected = false,
                            onClick = onNavigateSettings,
                            icon = { Icon(Icons.Default.Settings, contentDescription = null) },
                            label = { Text(AppLanguage.text(R.string.ui_settings)) }
                        )
                    }
                }
            }
        ) { innerPadding ->
            Row(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
                if (compactLandscape) {
                    Column(
                        modifier = Modifier
                            .width(56.dp)
                            .fillMaxHeight()
                            .background(RailBg)
                            .verticalScroll(rememberScrollState())
                            .padding(vertical = 8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        IconButton(
                            onClick = { selectedCategory = LibraryCategory.ALL },
                            modifier = Modifier.background(
                                if (selectedCategory != LibraryCategory.RECENT && selectedCategory != LibraryCategory.FAVORITES)
                                    AladdinGold.copy(alpha = 0.16f) else Color.Transparent,
                                RoundedCornerShape(10.dp)
                            )
                        ) {
                            Icon(
                                Icons.Default.Apps,
                                contentDescription = AppLanguage.text(R.string.ui_library),
                                tint = if (selectedCategory != LibraryCategory.RECENT && selectedCategory != LibraryCategory.FAVORITES)
                                    AladdinGold else TextSecondary
                            )
                        }
                        IconButton(
                            onClick = { selectedCategory = LibraryCategory.RECENT },
                            modifier = Modifier.background(
                                if (selectedCategory == LibraryCategory.RECENT) AladdinGold.copy(alpha = 0.16f)
                                else Color.Transparent,
                                RoundedCornerShape(10.dp)
                            )
                        ) {
                            Icon(
                                Icons.Default.History,
                                contentDescription = AppLanguage.text(R.string.ui_recently_played),
                                tint = if (selectedCategory == LibraryCategory.RECENT) AladdinGold else TextSecondary
                            )
                        }
                        IconButton(
                            onClick = { selectedCategory = LibraryCategory.FAVORITES },
                            modifier = Modifier.background(
                                if (selectedCategory == LibraryCategory.FAVORITES) AladdinGold.copy(alpha = 0.16f)
                                else Color.Transparent,
                                RoundedCornerShape(10.dp)
                            )
                        ) {
                            Icon(
                                Icons.Default.Favorite,
                                contentDescription = AppLanguage.text(R.string.ui_favorites),
                                tint = if (selectedCategory == LibraryCategory.FAVORITES) AladdinGold else TextSecondary
                            )
                        }
                        IconButton(onClick = onNavigateSettings) {
                            Icon(
                                Icons.Default.Settings,
                                contentDescription = AppLanguage.text(R.string.ui_settings_and_game_folders),
                                tint = TextSecondary
                            )
                        }
                    }
                }
                libraryBody(Modifier.weight(1f).fillMaxHeight())
            }
        }
    }

    offlineGame?.let { game ->
        AlertDialog(
            onDismissRequest = { offlineGame = null },
            title = { Text(AppLanguage.text(R.string.ui_source_offline)) },
            text = { Text(AppLanguage.text(R.string.ux_offline_game_hint, game.title)) },
            confirmButton = {
                FocusableButton(
                    text = AppLanguage.text(R.string.ui_manage_game_folders),
                    isPrimary = true,
                    onClick = { offlineGame = null; onNavigateSettings() }
                )
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = {
                        offlineGame = null
                        coroutineScope.launch {
                            app.gameRepository.removeUnavailableGame(game.id)
                        }
                    }) { Text(AppLanguage.text(R.string.ux_remove_offline_game), color = AccentRed) }
                    TextButton(onClick = { offlineGame = null }) { Text(AppLanguage.text(R.string.ux_cancel)) }
                }
            }
        )
    }
}

@Composable
private fun FormatBadge(text: String, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(4.dp))
            .background(Color.Black.copy(alpha = 0.62f))
            .padding(horizontal = 6.dp, vertical = 2.dp)
    ) {
        Text(
            text = text,
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
            color = Color.White
        )
    }
}

private fun gameFormatBadge(game: Game): String {
    val fileName = game.relativePath.substringAfterLast('/').substringAfterLast('\\')
    val ext = fileName.substringAfterLast('.', "").trim()
    return if (ext.isNotEmpty() && ext.length <= 5) ext.uppercase(java.util.Locale.US)
    else game.entryType.name
}

@Composable
fun GamePosterCard(
    game: Game,
    onPlay: () -> Unit,
    onToggleFavorite: () -> Unit,
    onEdit: () -> Unit = {},
    onOpenMenu: () -> Unit = onEdit,
    onFocused: () -> Unit = {},
    cardHeight: Dp = 220.dp,
    formatBadge: String? = null,
    focusRequester: FocusRequester? = null
) {
    val isTvCard = focusRequester != null
    var coverReady by remember(game.coverUri) { mutableStateOf(false) }
    var longPressHandled by remember { mutableStateOf(false) }

    TvCard(
        modifier = Modifier
            .fillMaxWidth()
            .height(cardHeight)
            .onPreviewKeyEvent { event ->
                if (!isTvCard) return@onPreviewKeyEvent false
                val native = event.nativeKeyEvent
                when (native.keyCode) {
                    android.view.KeyEvent.KEYCODE_MENU -> {
                        if (native.action == android.view.KeyEvent.ACTION_UP) onEdit()
                        true
                    }
                    android.view.KeyEvent.KEYCODE_DPAD_CENTER,
                    android.view.KeyEvent.KEYCODE_ENTER,
                    android.view.KeyEvent.KEYCODE_BUTTON_A,
                    android.view.KeyEvent.KEYCODE_BUTTON_3 -> {
                        when (native.action) {
                            android.view.KeyEvent.ACTION_DOWN -> {
                                if (native.repeatCount == 0) {
                                    longPressHandled = false
                                    false
                                } else {
                                    if (!longPressHandled) {
                                        longPressHandled = true
                                        onOpenMenu()
                                    }
                                    true
                                }
                            }
                            android.view.KeyEvent.ACTION_UP -> {
                                if (longPressHandled) {
                                    longPressHandled = false
                                    true
                                } else false
                            }
                            else -> false
                        }
                    }
                    else -> false
                }
            }
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .onFocusChanged { state -> if (state.isFocused) onFocused() },
        onClick = onPlay,
        onLongClick = if (isTvCard) onOpenMenu else null
    ) { isFocused ->
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .clip(RoundedCornerShape(8.dp))
                .background(platformBrandColor(game.platform))
        ) {
            if (game.coverUri != null) {
                AsyncImage(
                    model = game.coverUri,
                    contentDescription = game.title,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                    onSuccess = { coverReady = true },
                    onError = { coverReady = false }
                )
            }
            if (!coverReady) {
                // 簡約卡匣／盒裝純色預設封面，避免空白灰格與裝飾雜訊
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(12.dp),
                    contentAlignment = Alignment.BottomStart
                ) {
                    Text(
                        text = platformShortCode(game.platform),
                        fontSize = if (cardHeight < 180.dp) 22.sp else 28.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 0.8.sp,
                        color = Color.White.copy(alpha = 0.92f)
                    )
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(6.dp)
                    .align(Alignment.TopStart),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (coverReady) PlatformBadge(platform = game.platform) else Spacer(Modifier.width(1.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (!isTvCard && formatBadge != null) {
                        FormatBadge(text = formatBadge)
                    }
                    if (!game.isAvailable) {
                        OfflineBadge()
                    } else if (isTvCard && game.isFavorite) {
                        Box(
                            modifier = Modifier
                                .size(24.dp)
                                .clip(CircleShape)
                                .background(Color.Black.copy(alpha = 0.55f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Favorite,
                                contentDescription = null,
                                tint = AccentRed,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                    }
                }
            }

            if (isTvCard && formatBadge != null) {
                FormatBadge(
                    text = formatBadge,
                    modifier = Modifier.align(Alignment.BottomEnd).padding(8.dp)
                )
            }

            if (!isTvCard) {
                IconButton(
                    onClick = onEdit,
                    modifier = Modifier
                        .focusProperties { canFocus = false }
                        .align(Alignment.BottomStart)
                        .padding(4.dp)
                        .size(36.dp)
                        .background(Color.Black.copy(alpha = 0.55f), RoundedCornerShape(8.dp))
                ) {
                    Text(
                        "⋯",
                        color = Color.White,
                        fontSize = 18.sp,
                        modifier = Modifier.semantics {
                            contentDescription = AppLanguage.text(R.string.opt_edit_game)
                        }
                    )
                }
                IconButton(
                    onClick = onToggleFavorite,
                    modifier = Modifier
                        .focusProperties { canFocus = false }
                        .align(Alignment.BottomEnd)
                        .padding(4.dp)
                        .size(36.dp)
                        .background(Color.Black.copy(alpha = 0.55f), CircleShape)
                ) {
                    Icon(
                        imageVector = if (game.isFavorite) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
                        contentDescription = AppLanguage.text(
                            if (game.isFavorite) R.string.ux_remove_favorite else R.string.ux_add_favorite,
                            game.title
                        ),
                        tint = if (game.isFavorite) AccentRed else Color.White,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        Text(
            text = game.title,
            modifier = Modifier.height(38.dp),
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = if (isFocused) FontWeight.SemiBold else FontWeight.Medium,
            color = TextPrimary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}
