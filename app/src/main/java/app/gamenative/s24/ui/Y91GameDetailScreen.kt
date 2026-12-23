package app.gamenative.s24.ui

import android.app.Activity
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.gamenative.data.FavoritesManager
import app.gamenative.data.GameSource
import app.gamenative.data.LibraryItem
import app.gamenative.s24.archive.ArchiveCharsetDetector
import app.gamenative.s24.archive.GameArchiveExtractor
import app.gamenative.s24.archive.GameArchiveInstaller
import app.gamenative.s24.detect.Engine
import app.gamenative.s24.diag.DiagExport
import app.gamenative.s24.display.DisplayAutoConfig
import app.gamenative.s24.display.DisplayScaleMode
import app.gamenative.s24.optimize.LocalOptimize
import app.gamenative.s24.profile.AutoProfile
import app.gamenative.s24.runner.RunnerKind
import app.gamenative.s24.runner.SmartRunnerRouter
import app.gamenative.s24.save.SaveBackup
import app.gamenative.s24.session.S24State
import app.gamenative.service.SteamService
import app.gamenative.service.epic.EpicService
import app.gamenative.ui.screen.library.AppScreen
import app.gamenative.ui.util.SnackbarManager
import app.gamenative.utils.ContainerUtils
import app.gamenative.utils.CustomGameScanner
import app.gamenative.utils.GameMetadataManager
import java.io.File
import com.skydoves.landscapist.ImageOptions
import com.skydoves.landscapist.coil.CoilImage
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Y91 Game Detail Screen (v0.4.1) — Responsive S24 Ultra Layout.
 * - Portrait (< 600dp, e.g. S24U 384dp): clean single-column vertical scroll, full-width 16:9 artwork,
 *   full-width primary CTA, 2x2 readable action tiles, zero text clipping.
 * - Landscape (>= 600dp, e.g. S24U 832x384dp): PS5-style split layout with independent scroll panes.
 * Always keeps bottom navigation bar & status bar insets respected.
 */
@Composable
fun Y91GameDetailScreen(
    item: LibraryItem,
    onClickPlay: (Boolean) -> Unit,
    onTestGraphics: () -> Unit,
    onPlayWithDiagnostics: () -> Unit,
    onAiDebugRun: () -> Unit,
    onBack: () -> Unit,
    onDeleted: () -> Unit = onBack,
) {
    var showAdvancedUpstream by remember(item.appId) { mutableStateOf(false) }

    if (showAdvancedUpstream) {
        BackHandler { showAdvancedUpstream = false }
        Surface(
            color = Y91Colors.Canvas,
            contentColor = Y91Colors.TextPrimary,
            modifier = Modifier
                .fillMaxSize()
                .navigationBarsPadding(),
        ) {
            AppScreen(
                libraryItem = item,
                onClickPlay = onClickPlay,
                onTestGraphics = onTestGraphics,
                onPlayWithDiagnostics = onPlayWithDiagnostics,
                onAiDebugRun = onAiDebugRun,
                onBack = { showAdvancedUpstream = false },
            )
        }
        return
    }

    BackHandler(onBack = onBack)

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val favorites by FavoritesManager.favorites.collectAsState()
    val isFavorite = item.appId in favorites

    var refreshTick by remember { mutableIntStateOf(0) }
    var isInstalled by remember(item.appId) { mutableStateOf(item.gameSource == GameSource.CUSTOM_GAME) }
    var engineLabel by remember(item.appId) { mutableStateOf("") }
    var runnerLabel by remember(item.appId) { mutableStateOf("자동 판별") }
    var runnerReason by remember(item.appId) { mutableStateOf("") }
    var scaleMode by remember(item.appId) { mutableStateOf(DisplayScaleMode.FIT) }
    var screenSize by remember(item.appId) { mutableStateOf("1560x720") }
    var lastResult by remember(item.appId) { mutableStateOf<String?>(null) }
    var lastBackupText by remember(item.appId) { mutableStateOf<String?>(null) }
    var archiveInfoText by remember(item.appId) { mutableStateOf<String?>(null) }
    var isManagedGame by remember(item.appId) { mutableStateOf(false) }
    var showDeleteConfirm by remember(item.appId) { mutableStateOf(false) }
    var isDeleting by remember(item.appId) { mutableStateOf(false) }
    var showDisplaySheet by remember(item.appId) { mutableStateOf(false) }
    var showOptimizeSheet by remember(item.appId) { mutableStateOf(false) }
    var showRunnerSheet by remember(item.appId) { mutableStateOf(false) }
    var showSaveSheet by remember(item.appId) { mutableStateOf(false) }

    LaunchedEffect(item.appId, refreshTick) {
        withContext(Dispatchers.IO) {
            isInstalled = when (item.gameSource) {
                GameSource.CUSTOM_GAME -> true
                GameSource.STEAM -> SteamService.isAppInstalled(item.gameId)
                GameSource.EPIC -> EpicService.isGameInstalled(context, item.gameId)
                else -> false
            }
            val container = if (ContainerUtils.hasContainer(context, item.appId)) {
                runCatching { ContainerUtils.getContainer(context, item.appId) }.getOrNull()
            } else {
                null
            }
            scaleMode = DisplayAutoConfig.getScaleMode(container)
            screenSize = container?.screenSize?.ifEmpty { "1560x720" } ?: "1560x720"
            lastResult = S24State.lastResult(context, item.appId)

            if (item.gameSource == GameSource.CUSTOM_GAME) {
                val decision = runCatching { SmartRunnerRouter.decide(context, item.appId) }.getOrNull()
                if (decision != null) {
                    engineLabel = decision.detection.engine.label
                    runnerLabel = decision.kind.labelKo
                    runnerReason = decision.reason
                } else {
                    val savedEngine = Engine.fromName(container?.getExtra(AutoProfile.EXTRA_ENGINE))
                    engineLabel = savedEngine?.label ?: "내 게임"
                    val savedRoute = RunnerKind.fromId(container?.getExtra(AutoProfile.EXTRA_ROUTE))
                    runnerLabel = savedRoute?.labelKo ?: "Wine"
                }
                val latestBackup = runCatching { SaveBackup.list(context, item.appId).firstOrNull() }.getOrNull()
                lastBackupText = latestBackup?.let {
                    SimpleDateFormat("M/d HH:mm", Locale.KOREA).format(Date(it.lastModified()))
                }
                val folderPath = CustomGameScanner.getFolderPathFromAppId(item.appId)
                val meta = folderPath?.let { GameMetadataManager.read(File(it)) }
                isManagedGame = folderPath != null &&
                    (CustomGameScanner.isManagedFolder(folderPath) || meta?.managedByArchive == true)
                archiveInfoText = meta?.takeIf { it.managedByArchive || it.detectedCharset != null }?.let { m ->
                    buildList {
                        m.installedSizeBytes?.let { add(GameArchiveExtractor.formatMb(it)) }
                        m.archiveFormat?.let { add(it.uppercase(Locale.ROOT)) }
                        m.detectedCharset?.let { enc ->
                            val label = runCatching { ArchiveCharsetDetector.DetectedEncoding.valueOf(enc).labelKo }.getOrNull()
                            add(label ?: enc)
                        }
                    }.joinToString(" · ").takeIf { it.isNotEmpty() }
                }
            } else {
                engineLabel = when (item.gameSource) {
                    GameSource.STEAM -> "Steam"
                    GameSource.EPIC -> "Epic"
                    else -> item.gameSource.name
                }
                runnerLabel = "Wine (S24U 19.5:9)"
                runnerReason = "스토어 게임 — S24U 19.5:9 전체화면 자동 최적화"
            }
        }
    }

    val coverUrl = item.headerImageUrl.ifEmpty { item.heroImageUrl.ifEmpty { item.capsuleImageUrl } }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(Y91Colors.Canvas)
            .statusBarsPadding()
            .navigationBarsPadding()
            .displayCutoutPadding(),
    ) {
        val isWide = maxWidth >= 600.dp
        val hPad = if (isWide) 20.dp else 16.dp

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = hPad, vertical = if (isWide) 8.dp else 10.dp),
        ) {
            // ── Top Bar ──
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(44.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Surface(
                    onClick = onBack,
                    shape = RoundedCornerShape(10.dp),
                    color = Y91Colors.Surface,
                    border = BorderStroke(1.dp, Y91Colors.SurfaceBorder),
                    modifier = Modifier.height(40.dp),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "뒤로",
                            tint = Y91Colors.TextPrimary,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = "홈으로",
                            color = Y91Colors.TextPrimary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                        )
                    }
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(
                        onClick = { FavoritesManager.toggle(item.appId) },
                        modifier = Modifier.size(40.dp),
                    ) {
                        Icon(
                            imageVector = if (isFavorite) Icons.Rounded.Star else Icons.Outlined.StarBorder,
                            contentDescription = "즐겨찾기",
                            tint = if (isFavorite) Y91Colors.Warning else Y91Colors.TextSecondary,
                        )
                    }
                    Surface(
                        onClick = { showAdvancedUpstream = true },
                        shape = RoundedCornerShape(10.dp),
                        color = Y91Colors.Surface,
                        border = BorderStroke(1.dp, Y91Colors.SurfaceBorder),
                        modifier = Modifier.height(40.dp),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 11.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Default.Settings,
                                contentDescription = null,
                                tint = Y91Colors.TextSecondary,
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                text = "고급 · 관리",
                                color = Y91Colors.TextSecondary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(if (isWide) 10.dp else 12.dp))

            val onPrimaryClick = {
                if (isInstalled) {
                    onClickPlay(false)
                } else {
                    showAdvancedUpstream = true
                }
            }

            if (isWide) {
                // ── Landscape Split View (S24U 832x384dp) ──
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(18.dp),
                ) {
                    Column(
                        modifier = Modifier
                            .weight(0.42f)
                            .fillMaxHeight()
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        DetailArtworkBanner(
                            coverUrl = coverUrl,
                            isInstalled = isInstalled,
                            engineLabel = engineLabel,
                        )
                        DetailMetadataCard(
                            runnerLabel = runnerLabel,
                            screenText = "$screenSize · ${scaleMode.labelKo}",
                            lastResult = lastResult,
                            lastBackupText = lastBackupText,
                            archiveInfoText = archiveInfoText,
                            runnerReason = runnerReason,
                        )
                    }

                    Column(
                        modifier = Modifier
                            .weight(0.58f)
                            .fillMaxHeight()
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            text = item.name,
                            color = Y91Colors.TextPrimary,
                            fontSize = 22.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        DetailPrimaryButton(isInstalled = isInstalled, onClick = onPrimaryClick)
                        DetailActionGrid(
                            item = item,
                            scaleMode = scaleMode,
                            screenSize = screenSize,
                            runnerLabel = runnerLabel,
                            lastBackupText = lastBackupText,
                            onOpenDisplay = { showDisplaySheet = true },
                            onOpenOptimize = { showOptimizeSheet = true },
                            onOpenRunner = { showRunnerSheet = true },
                            onOpenSave = { showSaveSheet = true },
                        )
                        DetailDiagnosticsBar(
                            onClick = {
                                scope.launch {
                                    DiagExport.exportAndNotify(context.applicationContext, item.appId)
                                }
                            },
                        )
                        if (item.gameSource == GameSource.CUSTOM_GAME) {
                            DetailDeleteBar(
                                isManaged = isManagedGame,
                                onClick = { showDeleteConfirm = true },
                            )
                        }
                    }
                }
            } else {
                // ── Portrait Single-Column Scroll (S24U 384dp — Zero Cramping!) ──
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    DetailArtworkBanner(
                        coverUrl = coverUrl,
                        isInstalled = isInstalled,
                        engineLabel = engineLabel,
                    )

                    Text(
                        text = item.name,
                        color = Y91Colors.TextPrimary,
                        fontSize = 21.sp,
                        lineHeight = 26.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )

                    DetailPrimaryButton(isInstalled = isInstalled, onClick = onPrimaryClick)

                    DetailActionGrid(
                        item = item,
                        scaleMode = scaleMode,
                        screenSize = screenSize,
                        runnerLabel = runnerLabel,
                        lastBackupText = lastBackupText,
                        onOpenDisplay = { showDisplaySheet = true },
                        onOpenOptimize = { showOptimizeSheet = true },
                        onOpenRunner = { showRunnerSheet = true },
                        onOpenSave = { showSaveSheet = true },
                    )

                    DetailMetadataCard(
                        runnerLabel = runnerLabel,
                        screenText = "$screenSize · ${scaleMode.labelKo}",
                        lastResult = lastResult,
                        lastBackupText = lastBackupText,
                        archiveInfoText = archiveInfoText,
                        runnerReason = runnerReason,
                    )

                    DetailDiagnosticsBar(
                        onClick = {
                            scope.launch {
                                DiagExport.exportAndNotify(context.applicationContext, item.appId)
                            }
                        },
                    )

                    if (item.gameSource == GameSource.CUSTOM_GAME) {
                        DetailDeleteBar(
                            isManaged = isManagedGame,
                            onClick = { showDeleteConfirm = true },
                        )
                    }

                    Spacer(modifier = Modifier.height(8.dp))
                }
            }
        }
    }

    if (showDisplaySheet) {
        Y91DisplaySettingsDialog(
            appId = item.appId,
            gameName = item.name,
            onChanged = { refreshTick++ },
            onDismiss = { showDisplaySheet = false },
        )
    }

    if (showOptimizeSheet) {
        Y91OptimizeDialog(
            appId = item.appId,
            gameName = item.name,
            onChanged = { refreshTick++ },
            onDismiss = { showOptimizeSheet = false },
        )
    }

    if (showRunnerSheet) {
        Y91RunnerDialog(
            appId = item.appId,
            gameName = item.name,
            onChanged = { refreshTick++ },
            onDismiss = { showRunnerSheet = false },
        )
    }

    if (showSaveSheet) {
        Y91SaveManagerDialog(
            appId = item.appId,
            gameName = item.name,
            onChanged = { refreshTick++ },
            onDismiss = { showSaveSheet = false },
        )
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { if (!isDeleting) showDeleteConfirm = false },
            containerColor = Y91Colors.Surface,
            titleContentColor = Y91Colors.TextPrimary,
            textContentColor = Y91Colors.TextSecondary,
            title = { Text(if (isManagedGame) "게임 삭제" else "목록에서 제거", fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    text = if (isManagedGame) {
                        "\"${item.name}\"의 설치 파일과 실행 컨테이너를 모두 삭제합니다.\n문서/Y91/Backups에 저장된 세이브 백업은 유지됩니다."
                    } else {
                        "\"${item.name}\"을(를) Y91 목록과 컨테이너에서 제거합니다. 외부 폴더의 원본 파일은 삭제되지 않습니다."
                    },
                    fontSize = 13.sp,
                )
            },
            confirmButton = {
                TextButton(
                    enabled = !isDeleting,
                    onClick = {
                        isDeleting = true
                        scope.launch {
                            val ok = GameArchiveInstaller.uninstallCustomGame(context, item.appId)
                            isDeleting = false
                            showDeleteConfirm = false
                            if (ok) {
                                SnackbarManager.show("\"${item.name}\"을(를) 삭제했습니다.")
                                onDeleted()
                            } else {
                                SnackbarManager.show("게임을 삭제하지 못했습니다.")
                            }
                        }
                    },
                ) {
                    Text(if (isDeleting) "삭제 중..." else "삭제", color = Y91Colors.Danger, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(enabled = !isDeleting, onClick = { showDeleteConfirm = false }) {
                    Text("취소", color = Y91Colors.TextSecondary)
                }
            },
        )
    }
}

@Composable
private fun DetailArtworkBanner(
    coverUrl: String,
    isInstalled: Boolean,
    engineLabel: String,
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(16f / 9f)
            .clip(RoundedCornerShape(14.dp))
            .background(Y91Colors.Surface),
    ) {
        if (coverUrl.isNotEmpty()) {
            CoilImage(
                imageModel = { coverUrl },
                imageOptions = ImageOptions(
                    contentScale = ContentScale.Crop,
                    requestSize = IntSize(800, 450),
                ),
                modifier = Modifier.fillMaxSize(),
            )
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(Color.Transparent, Color(0xCC0B0E14)),
                    ),
                ),
        )
        Row(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            DetailChip(text = if (isInstalled) "설치됨" else "미설치", accent = isInstalled)
            if (engineLabel.isNotEmpty()) {
                DetailChip(text = engineLabel, accent = false)
            }
        }
    }
}

@Composable
private fun DetailPrimaryButton(
    isInstalled: Boolean,
    onClick: () -> Unit,
) {
    Button(
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .height(52.dp),
        shape = RoundedCornerShape(14.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = Y91Colors.Accent,
            contentColor = Y91Colors.AccentOn,
        ),
    ) {
        Icon(
            imageVector = if (isInstalled) Icons.Default.PlayArrow else Icons.Default.Download,
            contentDescription = null,
            modifier = Modifier.size(22.dp),
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = if (isInstalled) "바로 시작" else "설치하기",
            fontSize = 16.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
        )
    }
}

@Composable
private fun DetailActionGrid(
    item: LibraryItem,
    scaleMode: DisplayScaleMode,
    screenSize: String,
    runnerLabel: String,
    lastBackupText: String?,
    onOpenDisplay: () -> Unit,
    onOpenOptimize: () -> Unit,
    onOpenRunner: () -> Unit,
    onOpenSave: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            DetailActionTile(
                modifier = Modifier.weight(1f),
                icon = Icons.Default.Tv,
                title = "화면 설정",
                subtitle = "${scaleMode.labelKo} · $screenSize",
                onClick = onOpenDisplay,
            )
            DetailActionTile(
                modifier = Modifier.weight(1f),
                icon = Icons.Default.Speed,
                title = "성능 최적화",
                subtitle = "FPS · 자동 튜닝",
                onClick = onOpenOptimize,
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            DetailActionTile(
                modifier = Modifier.weight(1f),
                icon = Icons.Default.Memory,
                title = "실행기 · 실행 파일",
                subtitle = runnerLabel,
                onClick = onOpenRunner,
            )
            DetailActionTile(
                modifier = Modifier.weight(1f),
                icon = Icons.Default.Save,
                title = "세이브",
                subtitle = if (item.gameSource == GameSource.CUSTOM_GAME) {
                    lastBackupText?.let { "$it · 가져오기" } ?: "백업 · 가져오기"
                } else {
                    "클라우드 동기화"
                },
                onClick = {
                    if (item.gameSource == GameSource.CUSTOM_GAME) {
                        onOpenSave()
                    } else {
                        SnackbarManager.show("스팀·에픽 게임은 클라우드 세이브가 자동 동기화됩니다.")
                    }
                },
            )
        }
    }
}

@Composable
private fun DetailMetadataCard(
    runnerLabel: String,
    screenText: String,
    lastResult: String?,
    lastBackupText: String?,
    archiveInfoText: String? = null,
    runnerReason: String,
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = Y91Colors.Surface,
        border = BorderStroke(1.dp, Y91Colors.SurfaceBorder),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            MetaRow("실행기", runnerLabel)
            MetaRow("화면", screenText)
            archiveInfoText?.let { MetaRow("설치 정보", it) }
            lastResult?.let { MetaRow("지난 실행", it) }
            lastBackupText?.let { MetaRow("최근 백업", it) }
            if (runnerReason.isNotEmpty()) {
                Text(
                    text = runnerReason,
                    color = Y91Colors.TextMuted,
                    fontSize = 11.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun DetailDeleteBar(
    isManaged: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = Y91Colors.Surface,
        border = BorderStroke(1.dp, Y91Colors.Danger.copy(alpha = 0.35f)),
        modifier = Modifier
            .fillMaxWidth()
            .height(48.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = Icons.Default.DeleteOutline,
                    contentDescription = null,
                    tint = Y91Colors.Danger,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = if (isManaged) "게임 삭제 (세이브 백업 유지)" else "목록에서 제거",
                    color = Y91Colors.TextPrimary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = "삭제",
                color = Y91Colors.Danger,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun DetailDiagnosticsBar(onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = Y91Colors.Surface,
        border = BorderStroke(1.dp, Y91Colors.SurfaceBorder),
        modifier = Modifier
            .fillMaxWidth()
            .height(48.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = Icons.Default.Build,
                    contentDescription = null,
                    tint = Y91Colors.TextSecondary,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = "문제 해결 · 진단 로그(zip) 저장",
                    color = Y91Colors.TextPrimary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = "저장",
                color = Y91Colors.Accent,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun DetailChip(text: String, accent: Boolean) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = if (accent) Y91Colors.Accent else Color(0xD9141923),
    ) {
        Text(
            text = text,
            color = if (accent) Y91Colors.AccentOn else Y91Colors.TextPrimary,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
        )
    }
}

@Composable
private fun MetaRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = label,
            color = Y91Colors.TextSecondary,
            fontSize = 12.sp,
            maxLines = 1,
            softWrap = false,
        )
        Text(
            text = value,
            color = Y91Colors.TextPrimary,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.End,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun DetailActionTile(
    modifier: Modifier = Modifier,
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        modifier = modifier.height(68.dp),
        shape = RoundedCornerShape(12.dp),
        color = Y91Colors.Surface,
        border = BorderStroke(1.dp, Y91Colors.SurfaceBorder),
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = Y91Colors.Accent,
                modifier = Modifier.size(20.dp),
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = title,
                    color = Y91Colors.TextPrimary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = subtitle,
                    color = Y91Colors.TextSecondary,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
