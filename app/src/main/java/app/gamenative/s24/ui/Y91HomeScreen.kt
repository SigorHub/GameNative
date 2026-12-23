package app.gamenative.s24.ui

import android.app.Activity
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import app.gamenative.data.GameSource
import app.gamenative.data.LibraryItem
import app.gamenative.s24.detect.EngineDetector
import app.gamenative.s24.detect.GameRoot
import app.gamenative.s24.detect.LaunchTargets
import app.gamenative.s24.session.S24State
import app.gamenative.service.SteamService
import app.gamenative.service.epic.EpicService
import app.gamenative.ui.components.rememberCustomGameFolderPicker
import app.gamenative.ui.data.DownloadItemStatus
import app.gamenative.ui.enums.AppFilter
import app.gamenative.ui.enums.LibraryTab
import app.gamenative.ui.model.DownloadsViewModel
import app.gamenative.ui.model.LibraryViewModel
import app.gamenative.ui.screen.PluviaScreen
import app.gamenative.ui.screen.auth.EpicOAuthActivity
import app.gamenative.ui.util.SnackbarManager
import app.gamenative.utils.CustomGameScanner
import app.gamenative.utils.PlatformOAuthHandlers
import app.gamenative.utils.SteamUtils
import com.skydoves.landscapist.ImageOptions
import com.skydoves.landscapist.coil.CoilImage
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

private enum class Y91FilterTab(val label: String) {
    ALL("전체"),
    INSTALLED("설치됨"),
    STEAM("스팀"),
    EPIC("에픽"),
    LOCAL("내 게임"),
}

/**
 * Y91 Home Screen (v0.4.1) — Responsive S24 Ultra Layout (Portrait 384dp & Landscape 832x384dp).
 * Theme A: Obsidian (#0B0E14) × Ice Blue (#38BDF8).
 * Always respects status bar, bottom navigation bar, and punch-hole display cutout while in launcher.
 */
@Composable
fun Y91HomeScreen(
    libraryViewModel: LibraryViewModel = hiltViewModel(),
    downloadsViewModel: DownloadsViewModel = hiltViewModel(),
    onClickPlay: (String, Boolean) -> Unit,
    onTestGraphics: (String) -> Unit,
    onPlayWithDiagnostics: (String) -> Unit,
    onAiDebugRun: (String) -> Unit,
    onNavigateRoute: (String) -> Unit,
    onLogout: () -> Unit,
    onGoOnline: () -> Unit,
    onDownloadsClick: () -> Unit,
    isOffline: Boolean = false,
    isSteamConnected: Boolean = false,
) {
    val context = LocalContext.current
    val lifecycleScope = LocalLifecycleOwner.current.lifecycleScope
    val libState by libraryViewModel.state.collectAsStateWithLifecycle()
    val dlState by downloadsViewModel.state.collectAsStateWithLifecycle()

    var selectedItem by remember { mutableStateOf<LibraryItem?>(null) }
    var activeFilter by remember { mutableStateOf(Y91FilterTab.ALL) }
    var showAccountDialog by remember { mutableStateOf(false) }
    var quickMenuTarget by remember { mutableStateOf<LibraryItem?>(null) }
    var displaySheetItem by remember { mutableStateOf<LibraryItem?>(null) }
    var optimizeSheetItem by remember { mutableStateOf<LibraryItem?>(null) }
    var runnerSheetItem by remember { mutableStateOf<LibraryItem?>(null) }
    var saveSheetItem by remember { mutableStateOf<LibraryItem?>(null) }
    val haptic = LocalHapticFeedback.current

    // Keep detail view inline so back returns immediately to preserved grid scroll position
    selectedItem?.let { item ->
        Y91GameDetailScreen(
            item = item,
            onClickPlay = { bootToContainer -> onClickPlay(item.appId, bootToContainer) },
            onTestGraphics = { onTestGraphics(item.appId) },
            onPlayWithDiagnostics = { onPlayWithDiagnostics(item.appId) },
            onAiDebugRun = { onAiDebugRun(item.appId) },
            onDeleted = {
                selectedItem = null
                CustomGameScanner.invalidateCache()
                CustomGameScanner.invalidateScanCache()
                libraryViewModel.onRefresh()
            },
            onBack = { selectedItem = null },
        )
        return
    }

    // Epic OAuth launcher
    val epicOAuthLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        val code = result.data?.getStringExtra(EpicOAuthActivity.EXTRA_AUTH_CODE)
        if (result.resultCode != Activity.RESULT_OK || code.isNullOrEmpty()) {
            val message = result.data?.getStringExtra(EpicOAuthActivity.EXTRA_ERROR)
                ?: "에픽 로그인이 취소되었습니다."
            SnackbarManager.show(message)
            return@rememberLauncherForActivityResult
        }
        lifecycleScope.launch {
            PlatformOAuthHandlers.handleEpicAuthentication(
                context = context,
                authCode = code,
                coroutineScope = lifecycleScope,
                onLoadingChange = {},
                onError = { msg -> if (!msg.isNullOrEmpty()) SnackbarManager.show(msg) },
                onSuccess = { SnackbarManager.show("에픽 계정에 로그인했습니다.") },
                onDialogClose = {},
            )
        }
    }

    // 1-step custom game folder picker -> instant auto-detect feedback
    val folderPicker = rememberCustomGameFolderPicker(
        onPathSelected = { path ->
            CustomGameScanner.invalidateScanCache()
            libraryViewModel.addCustomGameFolder(path)
            lifecycleScope.launch {
                val info = withContext(Dispatchers.IO) {
                    runCatching {
                        val root = GameRoot.resolve(File(path))
                        val det = EngineDetector.detect(root)
                        "${root.name} 추가 완료 (${det.engine.label})"
                    }.getOrDefault("게임 폴더를 추가했습니다.")
                }
                SnackbarManager.show(info)
                // 폴더만으로는 무엇을 켤지 애매할 때가 많으므로, 고를 것이 둘 이상이면 바로 묻는다.
                val (appId, targets) = withContext(Dispatchers.IO) {
                    runCatching {
                        CustomGameScanner.createLibraryItemFromFolder(File(path).absolutePath)?.appId to LaunchTargets.list(File(path))
                    }.getOrDefault(null to emptyList())
                }
                if (appId != null && targets.size > 1) LaunchTargets.ask(context, appId, File(path), targets)
            }
        },
        onFailure = { msg -> SnackbarManager.show(msg) },
    )

    // [Y91 v0.4.2] Archive-first game installer (primary action on `+ 추가`)
    val openArchiveInstaller = rememberY91ArchiveInstaller(
        onPickLegacyFolder = { folderPicker.launchPicker() },
        onInstallCompleted = {
            CustomGameScanner.invalidateCache()
            CustomGameScanner.invalidateScanCache()
            libraryViewModel.onRefresh()
        },
        onPlayInstalled = { appId ->
            onClickPlay(appId, false)
        },
    )

    fun selectFilter(tab: Y91FilterTab) {
        // [Y91] On-demand login when user taps Steam or Epic tab while not signed in
        if (tab == Y91FilterTab.STEAM && !SteamService.isLoggedIn && !SteamUtils.hasStoredCredentials()) {
            onGoOnline()
            return
        }
        if (tab == Y91FilterTab.EPIC && !EpicService.hasStoredCredentials(context)) {
            epicOAuthLauncher.launch(Intent(context, EpicOAuthActivity::class.java))
            return
        }
        activeFilter = tab
        val wantsInstalled = (tab == Y91FilterTab.INSTALLED)
        val hasInstalled = libState.appInfoSortType.contains(AppFilter.INSTALLED)
        if (wantsInstalled != hasInstalled) {
            libraryViewModel.onFilterChanged(AppFilter.INSTALLED)
        }
        val mapped = when (tab) {
            Y91FilterTab.ALL, Y91FilterTab.INSTALLED -> LibraryTab.ALL
            Y91FilterTab.STEAM -> LibraryTab.STEAM
            Y91FilterTab.EPIC -> LibraryTab.EPIC
            Y91FilterTab.LOCAL -> LibraryTab.LOCAL
        }
        if (libState.currentTab != mapped) {
            libraryViewModel.onTabChanged(mapped)
        }
    }

    LaunchedEffect(libState.currentPaginationPage, libState.lastPaginationPage) {
        if (libState.currentPaginationPage < libState.lastPaginationPage && libState.currentPaginationPage < 4) {
            libraryViewModel.onPageChange(1)
        }
    }

    val activeDownloads = remember(dlState.downloads) {
        dlState.downloads.values.filter {
            it.status == DownloadItemStatus.DOWNLOADING || it.status == DownloadItemStatus.PAUSED
        }
    }
    val downloadProgressPct = remember(activeDownloads) {
        val avg = activeDownloads.mapNotNull { it.progress }.average()
        if (avg.isNaN()) 0 else (avg * 100.0).roundToInt().coerceIn(0, 100)
    }

    val lastAppId = remember(libState.appInfoList) { S24State.lastApp(context) }
    val heroItem = remember(libState.appInfoList, lastAppId) {
        libState.appInfoList.firstOrNull { it.appId == lastAppId }
            ?: libState.appInfoList.firstOrNull { it.gameSource == GameSource.CUSTOM_GAME }
            ?: libState.appInfoList.firstOrNull()
    }

    val epicLoggedIn = remember(showAccountDialog) { EpicService.hasStoredCredentials(context) }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(Y91Colors.Canvas)
            .statusBarsPadding()
            .navigationBarsPadding()
            .displayCutoutPadding(),
    ) {
        val isWide = maxWidth >= 600.dp
        val horizontalPadding = if (isWide) 20.dp else 14.dp
        val gridColumns = when {
            maxWidth >= 820.dp -> 5
            maxWidth >= 600.dp -> 4
            else -> 3
        }

        Column(modifier = Modifier.fillMaxSize()) {
            if (isWide) {
                // ── Landscape Single Compact Bar (48dp) ──
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = horizontalPadding, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Y91BrandWordmark()
                    Y91SearchField(
                        query = libState.searchQuery,
                        onQueryChange = { libraryViewModel.onSearchQuery(it) },
                        modifier = Modifier
                            .weight(1f)
                            .height(40.dp),
                    )
                    Y91DownloadsButton(
                        activeCount = activeDownloads.size,
                        progressPct = downloadProgressPct,
                        compact = false,
                        onClick = onDownloadsClick,
                    )
                    Y91AddGameButton(compact = false, onClick = openArchiveInstaller)
                    Y91IconAction(
                        icon = Icons.Default.Person,
                        contentDescription = "계정",
                        highlighted = isSteamConnected || epicLoggedIn,
                        onClick = { showAccountDialog = true },
                    )
                    Y91RefreshAction(
                        isRefreshing = libState.isRefreshing,
                        onClick = {
                            CustomGameScanner.invalidateScanCache()
                            libraryViewModel.onRefresh()
                        },
                    )
                    Y91IconAction(
                        icon = Icons.Default.Settings,
                        contentDescription = "설정",
                        highlighted = false,
                        onClick = { onNavigateRoute(PluviaScreen.Settings.route) },
                    )
                }
            } else {
                // ── Portrait 2-Row Ergonomic Header (fits 384dp cleanly with zero cramping) ──
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = horizontalPadding, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Y91BrandWordmark()
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Y91AddGameButton(compact = true, onClick = openArchiveInstaller)
                            Y91DownloadsButton(
                                activeCount = activeDownloads.size,
                                progressPct = downloadProgressPct,
                                compact = true,
                                onClick = onDownloadsClick,
                            )
                            Y91IconAction(
                                icon = Icons.Default.Person,
                                contentDescription = "계정",
                                highlighted = isSteamConnected || epicLoggedIn,
                                onClick = { showAccountDialog = true },
                            )
                            Y91RefreshAction(
                                isRefreshing = libState.isRefreshing,
                                onClick = {
                                    CustomGameScanner.invalidateScanCache()
                                    libraryViewModel.onRefresh()
                                },
                            )
                            Y91IconAction(
                                icon = Icons.Default.Settings,
                                contentDescription = "설정",
                                highlighted = false,
                                onClick = { onNavigateRoute(PluviaScreen.Settings.route) },
                            )
                        }
                    }

                    Y91SearchField(
                        query = libState.searchQuery,
                        onQueryChange = { libraryViewModel.onSearchQuery(it) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(42.dp),
                    )
                }
            }

            // ── Main Scrollable Content (Hero + Scrollable Filter Row + Responsive Game Grid) ──
            LazyVerticalGrid(
                columns = GridCells.Fixed(gridColumns),
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(
                    start = horizontalPadding,
                    end = horizontalPadding,
                    top = 4.dp,
                    bottom = 16.dp,
                ),
                horizontalArrangement = Arrangement.spacedBy(if (isWide) 12.dp else 10.dp),
                verticalArrangement = Arrangement.spacedBy(if (isWide) 12.dp else 10.dp),
            ) {
                // Hero Continue Banner (when not searching)
                if (libState.searchQuery.isEmpty() && heroItem != null) {
                    item(span = { GridItemSpan(maxLineSpan) }, key = "y91_hero_banner") {
                        Y91HeroContinueBanner(
                            item = heroItem,
                            compact = !isWide,
                            onPlayNow = { onClickPlay(heroItem.appId, false) },
                            onOpenDetail = { selectedItem = heroItem },
                            onLongPress = {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                quickMenuTarget = heroItem
                            },
                        )
                    }
                }

                // Horizontally scrollable Filter Pills (never wraps or overflows on 384dp portrait!)
                item(span = { GridItemSpan(maxLineSpan) }, key = "y91_filter_bar") {
                    LazyRow(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 2.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        items(Y91FilterTab.entries, key = { it.name }) { tab ->
                            val selected = activeFilter == tab
                            val count = when (tab) {
                                Y91FilterTab.ALL -> libState.allCount
                                Y91FilterTab.STEAM -> libState.steamCount
                                Y91FilterTab.EPIC -> libState.epicCount
                                Y91FilterTab.LOCAL -> libState.localCount
                                Y91FilterTab.INSTALLED -> null
                            }
                            val text = if (count != null && count > 0) "${tab.label} $count" else tab.label
                            Surface(
                                onClick = { selectFilter(tab) },
                                shape = RoundedCornerShape(18.dp),
                                color = if (selected) Y91Colors.Accent else Y91Colors.Surface,
                                border = BorderStroke(
                                    1.dp,
                                    if (selected) Y91Colors.Accent else Y91Colors.SurfaceBorder,
                                ),
                                modifier = Modifier.height(36.dp),
                            ) {
                                Box(
                                    modifier = Modifier.padding(horizontal = 14.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = text,
                                        color = if (selected) Y91Colors.AccentOn else Y91Colors.TextSecondary,
                                        fontSize = 12.sp,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                        maxLines = 1,
                                    )
                                }
                            }
                        }
                    }
                }

                // Empty State
                if (libState.appInfoList.isEmpty() && !libState.isLoading) {
                    item(span = { GridItemSpan(maxLineSpan) }, key = "y91_empty") {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = Y91Colors.Surface,
                            border = BorderStroke(1.dp, Y91Colors.SurfaceBorder),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 8.dp),
                        ) {
                            Column(
                                modifier = Modifier.padding(24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = "표시할 게임이 없습니다",
                                    color = Y91Colors.TextPrimary,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Bold,
                                )
                                Text(
                                    text = "상단 [ + 추가 ] 버튼으로 압축파일(zip·7z·rar 등)을 바로 설치하거나 스팀·에픽 계정에 로그인해 보세요.",
                                    color = Y91Colors.TextSecondary,
                                    fontSize = 12.sp,
                                )
                            }
                        }
                    }
                }

                // Responsive Game Cards (3 columns in S24U Portrait, 4~5 columns in Landscape)
                items(
                    items = libState.appInfoList,
                    key = { it.appId },
                ) { item ->
                    Y91GameCard(
                        item = item,
                        onClick = { selectedItem = item },
                        onLongPress = {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            quickMenuTarget = item
                        },
                    )
                }
            }
        }
    }

    // Long-press quick action menu & Theme A setting sheets from Home
    quickMenuTarget?.let { item ->
        Y91GameQuickActionDialog(
            item = item,
            onPlay = { onClickPlay(item.appId, false) },
            onOpenDetail = { selectedItem = item },
            onOpenDisplay = { displaySheetItem = item },
            onOpenOptimize = { optimizeSheetItem = item },
            onOpenRunner = { runnerSheetItem = item },
            onOpenSave = { saveSheetItem = item },
            onDeleted = {
                CustomGameScanner.invalidateCache()
                CustomGameScanner.invalidateScanCache()
                libraryViewModel.onRefresh()
            },
            onDismiss = { quickMenuTarget = null },
        )
    }

    displaySheetItem?.let { item ->
        Y91DisplaySettingsDialog(
            appId = item.appId,
            gameName = item.name,
            onChanged = { libraryViewModel.onRefresh() },
            onDismiss = { displaySheetItem = null },
        )
    }

    optimizeSheetItem?.let { item ->
        Y91OptimizeDialog(
            appId = item.appId,
            gameName = item.name,
            onChanged = { libraryViewModel.onRefresh() },
            onDismiss = { optimizeSheetItem = null },
        )
    }

    runnerSheetItem?.let { item ->
        Y91RunnerDialog(
            appId = item.appId,
            gameName = item.name,
            onChanged = { libraryViewModel.onRefresh() },
            onDismiss = { runnerSheetItem = null },
        )
    }

    saveSheetItem?.let { item ->
        Y91SaveManagerDialog(
            appId = item.appId,
            gameName = item.name,
            onChanged = { libraryViewModel.onRefresh() },
            onDismiss = { saveSheetItem = null },
        )
    }

    // Compact Steam / Epic Account Dialog
    if (showAccountDialog) {
        AlertDialog(
            onDismissRequest = { showAccountDialog = false },
            containerColor = Y91Colors.Surface,
            titleContentColor = Y91Colors.TextPrimary,
            textContentColor = Y91Colors.TextSecondary,
            title = { Text("스토어 계정 (스팀 · 에픽)", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = Y91Colors.SurfaceElevated,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Steam", color = Y91Colors.TextPrimary, fontWeight = FontWeight.Bold)
                                Text(
                                    text = if (SteamService.isLoggedIn) "로그인됨" else if (isOffline) "오프라인 모드" else "로그인 필요",
                                    color = if (SteamService.isLoggedIn) Y91Colors.Success else Y91Colors.TextSecondary,
                                    fontSize = 12.sp,
                                )
                            }
                            if (SteamService.isLoggedIn) {
                                TextButton(onClick = { showAccountDialog = false; onLogout() }) {
                                    Text("로그아웃", color = Y91Colors.Danger)
                                }
                            } else {
                                TextButton(onClick = { showAccountDialog = false; onGoOnline() }) {
                                    Text("로그인", color = Y91Colors.Accent, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }

                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = Y91Colors.SurfaceElevated,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Epic Games", color = Y91Colors.TextPrimary, fontWeight = FontWeight.Bold)
                                Text(
                                    text = if (epicLoggedIn) "로그인됨" else "로그인 안 됨",
                                    color = if (epicLoggedIn) Y91Colors.Success else Y91Colors.TextSecondary,
                                    fontSize = 12.sp,
                                )
                            }
                            if (epicLoggedIn) {
                                TextButton(
                                    onClick = {
                                        showAccountDialog = false
                                        lifecycleScope.launch {
                                            runCatching { EpicService.logout(context) }
                                            SnackbarManager.show("에픽 계정을 로그아웃했습니다.")
                                        }
                                    },
                                ) {
                                    Text("로그아웃", color = Y91Colors.Danger)
                                }
                            } else {
                                TextButton(
                                    onClick = {
                                        showAccountDialog = false
                                        epicOAuthLauncher.launch(Intent(context, EpicOAuthActivity::class.java))
                                    },
                                ) {
                                    Text("로그인", color = Y91Colors.Accent, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showAccountDialog = false }) {
                    Text("닫기", color = Y91Colors.Accent, fontWeight = FontWeight.Bold)
                }
            },
        )
    }
}

@Composable
private fun Y91BrandWordmark() {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            modifier = Modifier
                .size(10.dp)
                .clip(CircleShape)
                .background(Y91Colors.Accent),
        )
        Text(
            text = "Y91",
            color = Y91Colors.TextPrimary,
            fontSize = 20.sp,
            fontWeight = FontWeight.ExtraBold,
            letterSpacing = 1.sp,
            maxLines = 1,
        )
    }
}

@Composable
private fun Y91SearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = Y91Colors.Surface,
        border = BorderStroke(1.dp, Y91Colors.SurfaceBorder),
        modifier = modifier,
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = Icons.Default.Search,
                contentDescription = null,
                tint = Y91Colors.TextMuted,
                modifier = Modifier.size(18.dp),
            )
            Box(modifier = Modifier.weight(1f)) {
                if (query.isEmpty()) {
                    Text("게임 검색...", color = Y91Colors.TextMuted, fontSize = 13.sp, maxLines = 1)
                }
                BasicTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    singleLine = true,
                    textStyle = TextStyle(color = Y91Colors.TextPrimary, fontSize = 13.sp),
                    cursorBrush = SolidColor(Y91Colors.Accent),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            if (query.isNotEmpty()) {
                IconButton(
                    onClick = { onQueryChange("") },
                    modifier = Modifier.size(28.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "지우기",
                        tint = Y91Colors.TextSecondary,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun Y91DownloadsButton(
    activeCount: Int,
    progressPct: Int,
    compact: Boolean,
    onClick: () -> Unit,
) {
    val active = activeCount > 0
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(10.dp),
        color = if (active) Y91Colors.AccentDim else Y91Colors.Surface,
        border = BorderStroke(1.dp, if (active) Y91Colors.Accent else Y91Colors.SurfaceBorder),
        modifier = if (compact && !active) Modifier.size(38.dp) else Modifier.height(38.dp),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = if (compact && !active) 0.dp else 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally),
        ) {
            Icon(
                imageVector = Icons.Default.Download,
                contentDescription = "다운로드",
                tint = if (active) Y91Colors.Accent else Y91Colors.TextSecondary,
                modifier = Modifier.size(18.dp),
            )
            if (active) {
                Text(
                    text = "$progressPct%",
                    color = Y91Colors.Accent,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                )
            } else if (!compact) {
                Text(
                    text = "다운로드",
                    color = Y91Colors.TextSecondary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun Y91AddGameButton(
    compact: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(10.dp),
        color = Y91Colors.Accent,
        modifier = Modifier.height(38.dp),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = if (compact) 10.dp else 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Icon(
                imageVector = Icons.Default.Add,
                contentDescription = "게임 추가",
                tint = Y91Colors.AccentOn,
                modifier = Modifier.size(17.dp),
            )
            Text(
                text = "추가",
                color = Y91Colors.AccentOn,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun Y91IconAction(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    highlighted: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(10.dp),
        color = Y91Colors.Surface,
        border = BorderStroke(1.dp, if (highlighted) Y91Colors.Accent.copy(alpha = 0.5f) else Y91Colors.SurfaceBorder),
        modifier = Modifier.size(38.dp),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = if (highlighted) Y91Colors.Accent else Y91Colors.TextSecondary,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

@Composable
private fun Y91RefreshAction(
    isRefreshing: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(10.dp),
        color = Y91Colors.Surface,
        border = BorderStroke(1.dp, Y91Colors.SurfaceBorder),
        modifier = Modifier.size(38.dp),
    ) {
        Box(contentAlignment = Alignment.Center) {
            if (isRefreshing) {
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    strokeWidth = 2.dp,
                    color = Y91Colors.Accent,
                )
            } else {
                Icon(
                    imageVector = Icons.Default.Refresh,
                    contentDescription = "새로고침",
                    tint = Y91Colors.TextSecondary,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Y91HeroContinueBanner(
    item: LibraryItem,
    compact: Boolean,
    onPlayNow: () -> Unit,
    onOpenDetail: () -> Unit,
    onLongPress: () -> Unit,
) {
    val artUrl = item.heroImageUrl.ifEmpty { item.headerImageUrl.ifEmpty { item.capsuleImageUrl } }
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = Y91Colors.Surface,
        border = BorderStroke(1.dp, Y91Colors.SurfaceBorder),
        modifier = Modifier
            .fillMaxWidth()
            .height(if (compact) 114.dp else 100.dp)
            .clip(RoundedCornerShape(14.dp))
            .combinedClickable(
                onClick = onOpenDetail,
                onLongClick = onLongPress,
            ),
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            if (artUrl.isNotEmpty()) {
                CoilImage(
                    imageModel = { artUrl },
                    imageOptions = ImageOptions(
                        contentScale = ContentScale.Crop,
                        requestSize = IntSize(800, 280),
                    ),
                    modifier = Modifier.fillMaxSize(),
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.horizontalGradient(
                            colors = listOf(
                                Color(0xF00B0E14),
                                Color(0xCC0B0E14),
                                Color(0x880B0E14),
                            ),
                        ),
                    ),
            )
            if (compact) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "이어하기 · ${sourceBadgeLabel(item.gameSource)}",
                            color = Y91Colors.Accent,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                        )
                        Text(
                            text = item.name,
                            color = Y91Colors.TextPrimary,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                    ) {
                        Button(
                            onClick = onPlayNow,
                            modifier = Modifier.height(36.dp),
                            shape = RoundedCornerShape(10.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Y91Colors.Accent,
                                contentColor = Y91Colors.AccentOn,
                            ),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Default.PlayArrow,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("바로 시작", fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                        }
                    }
                }
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 18.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        Text(
                            text = "이어하기",
                            color = Y91Colors.Accent,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = item.name,
                            color = Y91Colors.TextPrimary,
                            fontSize = 19.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = "${sourceBadgeLabel(item.gameSource)} · S24U 19.5:9",
                            color = Y91Colors.TextSecondary,
                            fontSize = 11.sp,
                            maxLines = 1,
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Button(
                        onClick = onPlayNow,
                        modifier = Modifier.height(44.dp),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Y91Colors.Accent,
                            contentColor = Y91Colors.AccentOn,
                        ),
                        contentPadding = PaddingValues(horizontal = 18.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.PlayArrow,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("바로 시작", fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Y91GameCard(
    item: LibraryItem,
    onClick: () -> Unit,
    onLongPress: () -> Unit,
) {
    val coverUrl = item.capsuleImageUrl.ifEmpty { item.headerImageUrl.ifEmpty { item.heroImageUrl } }
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = Y91Colors.Surface,
        border = BorderStroke(1.dp, Y91Colors.SurfaceBorder),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongPress,
            ),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(2f / 3f)
                    .background(Y91Colors.SurfaceElevated),
            ) {
                if (coverUrl.isNotEmpty()) {
                    CoilImage(
                        imageModel = { coverUrl },
                        imageOptions = ImageOptions(
                            contentScale = ContentScale.Crop,
                            requestSize = IntSize(300, 450),
                        ),
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(8.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = item.name.take(2).uppercase(),
                            color = Y91Colors.Accent,
                            fontSize = 22.sp,
                            fontWeight = FontWeight.ExtraBold,
                        )
                    }
                }

                Surface(
                    shape = RoundedCornerShape(5.dp),
                    color = Color(0xD90B0E14),
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(5.dp),
                ) {
                    Text(
                        text = sourceBadgeLabel(item.gameSource),
                        color = Y91Colors.TextPrimary,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp),
                    )
                }
            }

            Text(
                text = item.name,
                color = Y91Colors.TextPrimary,
                fontSize = 11.sp,
                lineHeight = 14.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(40.dp)
                    .padding(horizontal = 7.dp, vertical = 6.dp),
            )
        }
    }
}

private fun sourceBadgeLabel(source: GameSource): String = when (source) {
    GameSource.STEAM -> "Steam"
    GameSource.EPIC -> "Epic"
    GameSource.CUSTOM_GAME -> "내 게임"
    else -> source.name
}
