package app.gamenative.s24.ui

import android.app.Activity
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.gamenative.data.FavoritesManager
import app.gamenative.data.GameSource
import app.gamenative.data.LibraryItem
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
import com.skydoves.landscapist.ImageOptions
import com.skydoves.landscapist.coil.CoilImage
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Y91 Game Detail Screen — PS5 Split Layout + Nintendo Switch Single Primary Action.
 * Keeps frequently-used controls (Play/Install, Screen, Performance, Runner, Saves, Troubleshooting)
 * within 1-2 taps while offering a 1-tap escape hatch to the full upstream AppScreen for
 * store installation/DLC/uninstall/advanced Winlator settings.
 */
@Composable
fun Y91GameDetailScreen(
    item: LibraryItem,
    onClickPlay: (Boolean) -> Unit,
    onTestGraphics: () -> Unit,
    onPlayWithDiagnostics: () -> Unit,
    onAiDebugRun: () -> Unit,
    onBack: () -> Unit,
) {
    var showAdvancedUpstream by remember(item.appId) { mutableStateOf(false) }

    if (showAdvancedUpstream) {
        BackHandler { showAdvancedUpstream = false }
        AppScreen(
            libraryItem = item,
            onClickPlay = onClickPlay,
            onTestGraphics = onTestGraphics,
            onPlayWithDiagnostics = onPlayWithDiagnostics,
            onAiDebugRun = onAiDebugRun,
            onBack = { showAdvancedUpstream = false },
        )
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
                    runnerLabel = savedRoute?.labelKo ?: "Wine (윈도우 호환)"
                }
                val latestBackup = runCatching { SaveBackup.list(context, item.appId).firstOrNull() }.getOrNull()
                lastBackupText = latestBackup?.let {
                    SimpleDateFormat("M/d HH:mm", Locale.KOREA).format(Date(it.lastModified()))
                }
            } else {
                engineLabel = when (item.gameSource) {
                    GameSource.STEAM -> "Steam"
                    GameSource.EPIC -> "Epic Games"
                    else -> item.gameSource.name
                }
                runnerLabel = "Wine (S24U 19.5:9)"
                runnerReason = "스토어 게임 — S24U 전체화면 프리셋 자동 적용"
            }
        }
    }

    val coverUrl = item.headerImageUrl.ifEmpty { item.heroImageUrl.ifEmpty { item.capsuleImageUrl } }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Y91Colors.Canvas)
            .statusBarsPadding()
            .padding(horizontal = Y91Dimens.SafeHorizontal, vertical = 14.dp),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Top bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Surface(
                    onClick = onBack,
                    shape = RoundedCornerShape(12.dp),
                    color = Y91Colors.Surface,
                    border = BorderStroke(1.dp, Y91Colors.SurfaceBorder),
                    modifier = Modifier.height(44.dp),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "뒤로",
                            tint = Y91Colors.TextPrimary,
                            modifier = Modifier.size(18.dp),
                        )
                        Text("홈으로", color = Y91Colors.TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = { FavoritesManager.toggleFavorite(item.appId) },
                        modifier = Modifier.size(48.dp),
                    ) {
                        Icon(
                            imageVector = if (isFavorite) Icons.Rounded.Star else Icons.Outlined.StarBorder,
                            contentDescription = "즐겨찾기",
                            tint = if (isFavorite) Y91Colors.Warning else Y91Colors.TextSecondary,
                        )
                    }
                    Surface(
                        onClick = { showAdvancedUpstream = true },
                        shape = RoundedCornerShape(12.dp),
                        color = Y91Colors.Surface,
                        border = BorderStroke(1.dp, Y91Colors.SurfaceBorder),
                        modifier = Modifier.height(44.dp),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(Icons.Default.Settings, contentDescription = null, tint = Y91Colors.TextSecondary, modifier = Modifier.size(16.dp))
                            Text("고급 / 설치관리", color = Y91Colors.TextSecondary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            // PS5-style split body
            Row(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(24.dp),
            ) {
                // Left pane: Artwork + clean status metadata
                Column(
                    modifier = Modifier
                        .weight(0.45f)
                        .fillMaxHeight(),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(16f / 9f)
                            .clip(RoundedCornerShape(16.dp))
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
                                .padding(12.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            DetailChip(
                                text = if (isInstalled) "설치됨" else "미설치",
                                accent = isInstalled,
                            )
                            if (engineLabel.isNotEmpty()) {
                                DetailChip(text = engineLabel, accent = false)
                            }
                        }
                    }

                    // Concise metadata card
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = Y91Colors.Surface,
                        border = BorderStroke(1.dp, Y91Colors.SurfaceBorder),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            MetaRow("실행기", runnerLabel)
                            MetaRow("화면", "$screenSize · ${scaleMode.labelKo}")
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

                // Right pane: Single giant primary CTA + 4 grouped action tiles
                Column(
                    modifier = Modifier
                        .weight(0.55f)
                        .fillMaxHeight()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        text = item.name,
                        color = Y91Colors.TextPrimary,
                        fontSize = 24.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )

                    // Single giant Switch-style primary CTA
                    Button(
                        onClick = {
                            if (isInstalled) {
                                onClickPlay(false)
                            } else {
                                // Uninstalled Steam/Epic game -> open upstream install sheet directly
                                showAdvancedUpstream = true
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(Y91Dimens.PrimaryButtonHeight),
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
                        )
                    }

                    // 2x2 Core Control Tiles (Screen / Performance / Runner / Saves)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        DetailActionTile(
                            modifier = Modifier.weight(1f),
                            icon = Icons.Default.Tv,
                            title = "화면",
                            subtitle = "${scaleMode.labelKo} · $screenSize",
                            onClick = {
                                GameMenu.show(context, item.appId)
                                refreshTick++
                            },
                        )
                        DetailActionTile(
                            modifier = Modifier.weight(1f),
                            icon = Icons.Default.Speed,
                            title = "성능 · Optimize",
                            subtitle = "FPS 및 자동 최적화",
                            onClick = {
                                (context as? Activity)?.let { act ->
                                    LocalOptimize.show(act, item.appId)
                                } ?: GameMenu.show(context, item.appId)
                            },
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        DetailActionTile(
                            modifier = Modifier.weight(1f),
                            icon = Icons.Default.Memory,
                            title = "실행기",
                            subtitle = runnerLabel,
                            onClick = {
                                GameMenu.show(context, item.appId)
                                refreshTick++
                            },
                        )
                        DetailActionTile(
                            modifier = Modifier.weight(1f),
                            icon = Icons.Default.Save,
                            title = "세이브 백업",
                            subtitle = if (item.gameSource == GameSource.CUSTOM_GAME) {
                                lastBackupText ?: "백업 · 복원"
                            } else {
                                "스토어 클라우드 사용"
                            },
                            onClick = {
                                if (item.gameSource == GameSource.CUSTOM_GAME) {
                                    GameMenu.show(context, item.appId)
                                    refreshTick++
                                } else {
                                    SnackbarManager.show("스팀·에픽 게임은 클라우드 세이브가 자동 동기화됩니다.")
                                }
                            },
                        )
                    }

                    // Troubleshooting & Diagnostics bar
                    Surface(
                        onClick = {
                            scope.launch {
                                DiagExport.exportAndNotify(context.applicationContext, item.appId)
                            }
                        },
                        shape = RoundedCornerShape(12.dp),
                        color = Y91Colors.Surface,
                        border = BorderStroke(1.dp, Y91Colors.SurfaceBorder),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Icon(Icons.Default.Build, contentDescription = null, tint = Y91Colors.TextSecondary, modifier = Modifier.size(18.dp))
                                Text("문제 해결 · 진단 파일(zip) 저장", color = Y91Colors.TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                            }
                            Text("저장", color = Y91Colors.Accent, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DetailChip(text: String, accent: Boolean) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = if (accent) Y91Colors.Accent else Color(0xCC141923),
    ) {
        Text(
            text = text,
            color = if (accent) Y91Colors.AccentOn else Y91Colors.TextPrimary,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
        )
    }
}

@Composable
private fun MetaRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(label, color = Y91Colors.TextSecondary, fontSize = 12.sp)
        Text(
            text = value,
            color = Y91Colors.TextPrimary,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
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
        modifier = modifier.height(74.dp),
        shape = RoundedCornerShape(14.dp),
        color = Y91Colors.Surface,
        border = BorderStroke(1.dp, Y91Colors.SurfaceBorder),
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(imageVector = icon, contentDescription = null, tint = Y91Colors.Accent, modifier = Modifier.size(22.dp))
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, color = Y91Colors.TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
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
