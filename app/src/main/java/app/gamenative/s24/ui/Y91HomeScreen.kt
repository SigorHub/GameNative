package app.gamenative.s24.ui

import android.app.Activity
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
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
import app.gamenative.R
import app.gamenative.data.GameSource
import app.gamenative.data.LibraryItem
import app.gamenative.s24.detect.EngineDetector
import app.gamenative.s24.detect.GameRoot
import app.gamenative.s24.runner.SmartRunnerRouter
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
 * Y91 Home Screen — Approved Theme A (Obsidian #0B0E14 × Ice Blue #38BDF8).
 * Combines SteamOS Hero Continue Banner + Switch/Beacon Ultra-Light 5-Column Grid + ROG S24U Safe Area.
 * Zero real-time blur (Haze), zero VideoHero/ExoPlayer, explicit Coil thumbnail sizing for 120Hz fluidity.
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

    // Keep detail view inline so back returns immediately to preserved grid scroll position
    selectedItem?.let { item ->
        Y91GameDetailScreen(
            item = item,
            onClickPlay = { bootToContainer -> onClickPlay(item.appId, bootToContainer) },
            onTestGraphics = { onTestGraphics(item.appId) },
            onPlayWithDiagnostics = { onPlayWithDiagnostics(item.appId) },
            onAiDebugRun = { onAiDebugRun(item.appId) },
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

    // Simple 1-step custom game folder picker -> instant auto-detect feedback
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
            }
        },
        onFailure = { msg -> SnackbarManager.show(msg) },
    )

    // Synchronize Y91FilterTab with LibraryViewModel's tab & installed filter cleanly
    fun selectFilter(tab: Y91FilterTab) {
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

    // Ensure full first-page loading on Y91 Home (load all pages seamlessly for instant grid browsing)
    LaunchedEffect(libState.currentPaginationPage, libState.lastPaginationPage) {
        if (libState.currentPaginationPage < libState.lastPaginationPage && libState.currentPaginationPage < 4) {
            libraryViewModel.onPageChange(1)
        }
    }

    // Active downloads summary for top bar chip
    val activeDownloads = remember(dlState.downloads) {
        dlState.downloads.values.filter {
            it.status == DownloadItemStatus.DOWNLOADING || it.status == DownloadItemStatus.PAUSED
        }
    }
    val downloadProgressPct = remember(activeDownloads) {
        val avg = activeDownloads.mapNotNull { it.progress }.average()
        if (avg.isNaN()) 0 else (avg * 100.0).roundToInt().coerceIn(0, 100)
    }

    // Resolve Hero "이어하기" game: last played via S24State, else first installed/local game
    val lastAppId = remember(libState.appInfoList) { S24State.lastApp(context) }
    val heroItem = remember(libState.appInfoList, lastAppId) {
        libState.appInfoList.firstOrNull { it.appId == lastAppId }
            ?: libState.appInfoList.firstOrNull { it.gameSource == GameSource.CUSTOM_GAME }
            ?: libState.appInfoList.firstOrNull()
    }

    val epicLoggedIn = remember(showAccountDialog) { EpicService.hasStoredCredentials(context) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Y91Colors.Canvas)
            .statusBarsPadding(),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // ── Top Single 56dp Bar (SteamOS style, S24U 40dp safe horizontal margins) ──
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(Y91Dimens.TopBarHeight)
                    .padding(horizontal = Y91Dimens.SafeHorizontal),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                // Brand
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
                    )
                }

                // Inline lightweight search pill
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = Y91Colors.Surface,
                    border = BorderStroke(1.dp, Y91Colors.SurfaceBorder),
                    modifier = Modifier
                        .weight(1f)
                        .height(42.dp),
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
                            if (libState.searchQuery.isEmpty()) {
                                Text("게임 검색...", color = Y91Colors.TextMuted, fontSize = 13.sp)
                            }
                            BasicTextField(
                                value = libState.searchQuery,
                                onValueChange = { libraryViewModel.onSearchQuery(it) },
                                singleLine = true,
                                textStyle = TextStyle(color = Y91Colors.TextPrimary, fontSize = 13.sp),
                                cursorBrush = SolidColor(Y91Colors.Accent),
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        if (libState.searchQuery.isNotEmpty()) {
                            IconButton(
                                onClick = { libraryViewModel.onSearchQuery("") },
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

                // Live download status pill
                Surface(
                    onClick = onDownloadsClick,
                    shape = RoundedCornerShape(12.dp),
                    color = if (activeDownloads.isNotEmpty()) Y91Colors.AccentDim else Y91Colors.Surface,
                    border = BorderStroke(
                        1.dp,
                        if (activeDownloads.isNotEmpty()) Y91Colors.Accent else Y91Colors.SurfaceBorder,
                    ),
                    modifier = Modifier.height(42.dp),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Download,
                            contentDescription = "다운로드",
                            tint = if (activeDownloads.isNotEmpty()) Y91Colors.Accent else Y91Colors.TextSecondary,
                            modifier = Modifier.size(17.dp),
                        )
                        Text(
                            text = if (activeDownloads.isNotEmpty()) {
                                "받는 중 ${activeDownloads.size} ($downloadProgressPct%)"
                            } else {
                                "다운로드"
                            },
                            color = if (activeDownloads.isNotEmpty()) Y91Colors.Accent else Y91Colors.TextSecondary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }

                // Add custom game button (1-step folder picker)
                Surface(
                    onClick = { folderPicker.launchPicker() },
                    shape = RoundedCornerShape(12.dp),
                    color = Y91Colors.Accent,
                    modifier = Modifier.height(42.dp),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Add,
                            contentDescription = "게임 추가",
                            tint = Y91Colors.AccentOn,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = "추가",
                            color = Y91Colors.AccentOn,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }

                // Steam/Epic account button
                Surface(
                    onClick = { showAccountDialog = true },
                    shape = RoundedCornerShape(12.dp),
                    color = Y91Colors.Surface,
                    border = BorderStroke(1.dp, Y91Colors.SurfaceBorder),
                    modifier = Modifier.size(42.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Default.Person,
                            contentDescription = "계정",
                            tint = if (isSteamConnected || epicLoggedIn) Y91Colors.Accent else Y91Colors.TextSecondary,
                            modifier = Modifier.size(19.dp),
                        )
                    }
                }

                // Refresh button
                Surface(
                    onClick = {
                        CustomGameScanner.invalidateScanCache()
                        libraryViewModel.onRefresh()
                    },
                    shape = RoundedCornerShape(12.dp),
                    color = Y91Colors.Surface,
                    border = BorderStroke(1.dp, Y91Colors.SurfaceBorder),
                    modifier = Modifier.size(42.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        if (libState.isRefreshing) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = Y91Colors.Accent,
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = "새로고침",
                                tint = Y91Colors.TextSecondary,
                                modifier = Modifier.size(19.dp),
                            )
                        }
                    }
                }

                // Settings button
                Surface(
                    onClick = { onNavigateRoute(PluviaScreen.Settings.route) },
                    shape = RoundedCornerShape(12.dp),
                    color = Y91Colors.Surface,
                    border = BorderStroke(1.dp, Y91Colors.SurfaceBorder),
                    modifier = Modifier.size(42.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Default.Settings,
                            contentDescription = "설정",
                            tint = Y91Colors.TextSecondary,
                            modifier = Modifier.size(19.dp),
                        )
                    }
                }
            }

            // ── Main Scrollable Content (Hero + 5 Filter Pills + 5-Column Ultra-Light Grid) ──
            LazyVerticalGrid(
                columns = GridCells.Fixed(5),
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(
                    start = Y91Dimens.SafeHorizontal,
                    end = Y91Dimens.SafeHorizontal,
                    top = 8.dp,
                    bottom = 24.dp,
                ),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // Hero Continue Banner (only when not searching)
                if (libState.searchQuery.isEmpty() && heroItem != null) {
                    item(span = { GridItemSpan(maxLineSpan) }, key = "y91_hero_banner") {
                        Y91HeroContinueBanner(
                            item = heroItem,
                            onPlayNow = { onClickPlay(heroItem.appId, false) },
                            onOpenDetail = { selectedItem = heroItem },
                        )
                    }
                }

                // 5-Tab Simple Filter Bar
                item(span = { GridItemSpan(maxLineSpan) }, key = "y91_filter_bar") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Y91FilterTab.entries.forEach { tab ->
                            val selected = activeFilter == tab
                            val count = when (tab) {
                                Y91FilterTab.ALL -> libState.allCount
                                Y91FilterTab.STEAM -> libState.steamCount
                                Y91FilterTab.EPIC -> libState.epicCount
                                Y91FilterTab.LOCAL -> libState.localCount
                                Y91FilterTab.INSTALLED -> null
                            }
                            val text = if (count != null && count > 0) "${tab.label} ($count)" else tab.label
                            Surface(
                                onClick = { selectFilter(tab) },
                                shape = RoundedCornerShape(20.dp),
                                color = if (selected) Y91Colors.Accent else Y91Colors.Surface,
                                border = BorderStroke(
                                    1.dp,
                                    if (selected) Y91Colors.Accent else Y91Colors.SurfaceBorder,
                                ),
                                modifier = Modifier.height(40.dp),
                            ) {
                                Box(
                                    modifier = Modifier.padding(horizontal = 16.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = text,
                                        color = if (selected) Y91Colors.AccentOn else Y91Colors.TextSecondary,
                                        fontSize = 13.sp,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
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
                                .padding(top = 12.dp),
                        ) {
                            Column(
                                modifier = Modifier.padding(28.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Text(
                                    text = "표시할 게임이 없습니다",
                                    color = Y91Colors.TextPrimary,
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.Bold,
                                )
                                Text(
                                    text = "오른쪽 위 [ + 추가 ] 버튼으로 PC 게임 폴더를 넣거나, 스팀·에픽 계정에 로그인해 보세요.",
                                    color = Y91Colors.TextSecondary,
                                    fontSize = 13.sp,
                                )
                            }
                        }
                    }
                }

                // 5-Column Ultra-Light Game Cards (keyed stably by appId!)
                items(
                    items = libState.appInfoList,
                    key = { it.appId },
                ) { item ->
                    Y91GameCard(
                        item = item,
                        onClick = { selectedItem = item },
                    )
                }
            }
        }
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
                    // Steam row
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
                            Column {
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

                    // Epic row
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
                            Column {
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
                    Text("닫기", color = Y91Colors.Accent)
                }
            },
        )
    }
}

@Composable
private fun Y91HeroContinueBanner(
    item: LibraryItem,
    onPlayNow: () -> Unit,
    onOpenDetail: () -> Unit,
) {
    val artUrl = item.heroImageUrl.ifEmpty { item.headerImageUrl.ifEmpty { item.capsuleImageUrl } }
    Surface(
        onClick = onOpenDetail,
        shape = RoundedCornerShape(16.dp),
        color = Y91Colors.Surface,
        border = BorderStroke(1.dp, Y91Colors.SurfaceBorder),
        modifier = Modifier
            .fillMaxWidth()
            .height(126.dp),
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            if (artUrl.isNotEmpty()) {
                CoilImage(
                    imageModel = { artUrl },
                    imageOptions = ImageOptions(
                        contentScale = ContentScale.Crop,
                        requestSize = IntSize(960, 320),
                    ),
                    modifier = Modifier.fillMaxSize(),
                )
            }
            // Lightweight static gradient scrim (ZERO blur -> 120Hz smooth!)
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.horizontalGradient(
                            colors = listOf(
                                Y91Colors.ScrimDark,
                                Color(0xCC0B0E14),
                                Color(0x700B0E14),
                            ),
                        ),
                    ),
            )
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 22.dp, vertical = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = "이어하기",
                        color = Y91Colors.Accent,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.6.sp,
                    )
                    Text(
                        text = item.name,
                        color = Y91Colors.TextPrimary,
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = sourceBadgeLabel(item.gameSource) + " · S24U 전체화면",
                        color = Y91Colors.TextSecondary,
                        fontSize = 12.sp,
                    )
                }

                Spacer(modifier = Modifier.width(16.dp))

                Button(
                    onClick = onPlayNow,
                    modifier = Modifier.height(50.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Y91Colors.Accent,
                        contentColor = Y91Colors.AccentOn,
                    ),
                    contentPadding = PaddingValues(horizontal = 22.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.PlayArrow,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("바로 시작", fontSize = 15.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun Y91GameCard(
    item: LibraryItem,
    onClick: () -> Unit,
) {
    val coverUrl = item.capsuleImageUrl.ifEmpty { item.headerImageUrl.ifEmpty { item.heroImageUrl } }
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(Y91Dimens.CardRadius),
        color = Y91Colors.Surface,
        border = BorderStroke(1.dp, Y91Colors.SurfaceBorder),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(3f / 4f)
                    .background(Y91Colors.SurfaceElevated),
            ) {
                if (coverUrl.isNotEmpty()) {
                    CoilImage(
                        imageModel = { coverUrl },
                        imageOptions = ImageOptions(
                            contentScale = ContentScale.Crop,
                            requestSize = IntSize(360, 480),
                        ),
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(10.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = item.name.take(2).uppercase(),
                            color = Y91Colors.Accent,
                            fontSize = 24.sp,
                            fontWeight = FontWeight.ExtraBold,
                        )
                    }
                }

                // Top-left source badge
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = Color(0xCC0B0E14),
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(6.dp),
                ) {
                    Text(
                        text = sourceBadgeLabel(item.gameSource),
                        color = Y91Colors.TextPrimary,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
            }

            Text(
                text = item.name,
                color = Y91Colors.TextPrimary,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 8.dp),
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
