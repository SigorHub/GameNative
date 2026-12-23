package app.gamenative.s24.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.gamenative.data.GameSource
import app.gamenative.data.LibraryItem
import app.gamenative.s24.archive.GameArchiveInstaller
import app.gamenative.s24.detect.Engine
import app.gamenative.s24.detect.LaunchTarget
import app.gamenative.s24.detect.LaunchTargets
import app.gamenative.s24.display.DisplayAutoConfig
import app.gamenative.s24.display.DisplayScaleMode
import app.gamenative.s24.input.PadPrefs
import app.gamenative.s24.optimize.Goal
import app.gamenative.s24.optimize.LocalOptimize
import app.gamenative.s24.optimize.OptimizeRules
import app.gamenative.s24.profile.AutoProfile
import app.gamenative.s24.profile.RenderFallback
import app.gamenative.s24.profile.UnrealTuner
import app.gamenative.s24.runner.RunnerKind
import app.gamenative.s24.save.SaveBackup
import app.gamenative.s24.session.S24State
import app.gamenative.ui.util.SnackbarManager
import app.gamenative.utils.ContainerUtils
import app.gamenative.utils.CustomGameScanner
import com.winlator.container.Container
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Shared Theme A (Obsidian × Ice Blue) modal container replacing raw Android AlertDialogs.
 */
@Composable
private fun Y91SheetDialog(
    title: String,
    subtitle: String? = null,
    icon: ImageVector,
    onDismiss: () -> Unit,
    content: @Composable () -> Unit,
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = Y91Colors.Surface,
            border = BorderStroke(1.dp, Y91Colors.SurfaceBorder),
            modifier = Modifier
                .fillMaxWidth(0.92f)
                .heightIn(max = 640.dp),
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                // Header
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Y91Colors.SurfaceElevated)
                        .padding(horizontal = 18.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(Y91Colors.AccentDim),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = icon,
                                contentDescription = null,
                                tint = Y91Colors.Accent,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = title,
                                color = Y91Colors.TextPrimary,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (!subtitle.isNullOrBlank()) {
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
                    IconButton(onClick = onDismiss, modifier = Modifier.size(34.dp)) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "닫기",
                            tint = Y91Colors.TextSecondary,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }

                HorizontalDivider(color = Y91Colors.SurfaceBorder, thickness = 1.dp)

                // Scrollable Body
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState())
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    content()
                }
            }
        }
    }
}

@Composable
private fun SheetSectionTitle(text: String, hint: String? = null) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = text,
            color = Y91Colors.TextPrimary,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
        )
        if (!hint.isNullOrBlank()) {
            Text(
                text = hint,
                color = Y91Colors.TextMuted,
                fontSize = 11.sp,
            )
        }
    }
}

@Composable
private fun SelectableChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(10.dp),
        color = if (selected) Y91Colors.AccentDim else Y91Colors.SurfaceElevated,
        border = BorderStroke(1.dp, if (selected) Y91Colors.Accent else Y91Colors.SurfaceBorder),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (selected) {
                Icon(
                    imageVector = Icons.Default.Check,
                    contentDescription = null,
                    tint = Y91Colors.Accent,
                    modifier = Modifier.size(14.dp),
                )
            }
            Text(
                text = label,
                color = if (selected) Y91Colors.Accent else Y91Colors.TextPrimary,
                fontSize = 12.sp,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun SelectableRowCard(
    title: String,
    subtitle: String? = null,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = if (selected) Y91Colors.AccentDim else Y91Colors.SurfaceElevated,
        border = BorderStroke(1.dp, if (selected) Y91Colors.Accent else Y91Colors.SurfaceBorder),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = title,
                    color = if (selected) Y91Colors.Accent else Y91Colors.TextPrimary,
                    fontSize = 13.sp,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        color = Y91Colors.TextSecondary,
                        fontSize = 11.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (selected) {
                Spacer(modifier = Modifier.width(8.dp))
                Box(
                    modifier = Modifier
                        .size(22.dp)
                        .clip(CircleShape)
                        .background(Y91Colors.Accent),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Default.Check,
                        contentDescription = null,
                        tint = Y91Colors.AccentOn,
                        modifier = Modifier.size(14.dp),
                    )
                }
            }
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// 1. Display Settings Dialog (화면 맞춤 · 해상도 · 그래픽 방식 · 언어)
// ─────────────────────────────────────────────────────────────────────────────

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun Y91DisplaySettingsDialog(
    appId: String,
    gameName: String,
    onChanged: () -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var loaded by remember { mutableStateOf(false) }
    var hasContainer by remember { mutableStateOf(false) }
    var onWeb by remember { mutableStateOf(false) }
    var engine by remember { mutableStateOf<Engine?>(null) }
    var scaleMode by remember { mutableStateOf(DisplayScaleMode.FIT) }
    var screenSize by remember { mutableStateOf("1560x720") }
    var language by remember { mutableStateOf("koreana") }
    var rendererIdx by remember { mutableIntStateOf(-1) }
    var reloadTick by remember { mutableIntStateOf(0) }

    LaunchedEffect(appId, reloadTick) {
        withContext(Dispatchers.IO) {
            val container = if (ContainerUtils.hasContainer(context, appId)) {
                runCatching { ContainerUtils.getContainer(context, appId) }.getOrNull()
            } else {
                null
            }
            hasContainer = container != null
            if (container != null) {
                onWeb = container.containerVariant.equals(Container.CONTAINER_VARIANT_HTML5, ignoreCase = true)
                engine = Engine.fromName(container.getExtra(AutoProfile.EXTRA_ENGINE))
                scaleMode = DisplayAutoConfig.getScaleMode(container)
                screenSize = container.screenSize.ifEmpty { "1560x720" }
                language = container.language.ifEmpty { "koreana" }
                rendererIdx = RenderFallback.current(ContainerUtils.toContainerData(container), engine)
            }
            loaded = true
        }
    }

    Y91SheetDialog(
        title = "화면 설정",
        subtitle = gameName,
        icon = Icons.Default.Tv,
        onDismiss = onDismiss,
    ) {
        if (!loaded) {
            Text("설정을 불러오는 중...", color = Y91Colors.TextSecondary, fontSize = 13.sp)
            return@Y91SheetDialog
        }
        if (!hasContainer) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = Y91Colors.SurfaceElevated,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = "게임을 한 번 실행해 초기 프로필이 생성된 뒤에 화면 설정을 바꿀 수 있습니다.",
                    color = Y91Colors.TextSecondary,
                    fontSize = 13.sp,
                    modifier = Modifier.padding(14.dp),
                )
            }
            return@Y91SheetDialog
        }

        // Scale Mode
        SheetSectionTitle("화면 맞춤", "S24 Ultra 19.5:9 화면 채우기 방식")
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val modes = listOf(
                Triple(DisplayScaleMode.FIT, "맞춤 (추천)", "원본 비율 유지 · 화면 잘림 없음"),
                Triple(DisplayScaleMode.FILL, "꽉 채움", "비율 유지 · 여백 없이 화면 채움 (가장자리 일부 잘림)"),
                Triple(DisplayScaleMode.STRETCH, "늘리기", "화면 전체로 늘려 채움"),
            )
            modes.forEach { (mode, label, desc) ->
                SelectableRowCard(
                    title = label,
                    subtitle = desc,
                    selected = scaleMode == mode,
                    onClick = {
                        scope.launch {
                            withContext(Dispatchers.IO) {
                                ContainerUtils.getContainer(context, appId).apply {
                                    DisplayAutoConfig.setScaleMode(this, mode)
                                    saveData()
                                }
                            }
                            scaleMode = mode
                            onChanged()
                            SnackbarManager.show("화면 맞춤을 '${mode.labelKo}'(으)로 변경했습니다.")
                        }
                    },
                )
            }
        }

        if (!onWeb) {
            // Screen Size
            SheetSectionTitle("해상도", "낮을수록 프레임이 부드럽고 발열이 줄어듭니다")
            val sizes = listOf(
                "975x450" to "975x450 (S24U 울트라 성능)",
                "1170x540" to "1170x540 (S24U 초고속 · 프레임↑)",
                "1560x720" to "1560x720 (S24U 추천)",
                "1950x900" to "1950x900 (고화질)",
                "2340x1080" to "2340x1080 (최고화질)",
                "1280x720" to "1280x720 (16:9)",
                "1600x900" to "1600x900 (16:9)",
                "1920x1080" to "1920x1080 (FHD)",
                "800x600" to "800x600 (4:3)",
                "640x480" to "640x480 (고전)",
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                sizes.forEach { (value, label) ->
                    SelectableChip(
                        label = label,
                        selected = screenSize == value,
                        onClick = {
                            scope.launch {
                                val ok = withContext(Dispatchers.IO) {
                                    val c = ContainerUtils.getContainer(context, appId)
                                    val data = ContainerUtils.toContainerData(c).copy(screenSize = value)
                                    val saved = ContainerUtils.applyToContainerGated(context, appId, data, "s24_menu")
                                    if (saved) {
                                        ContainerUtils.getContainer(context, appId).apply {
                                            DisplayAutoConfig.markScreenSizeManual(this)
                                            saveData()
                                        }
                                    }
                                    saved
                                }
                                if (ok) {
                                    screenSize = value
                                    onChanged()
                                    SnackbarManager.show("해상도를 ${value}(으)로 변경했습니다.")
                                } else {
                                    SnackbarManager.show("설정을 저장하지 못했습니다.")
                                }
                            }
                        },
                    )
                }
            }

            // Graphics Renderer Fallback
            val steps = remember(engine) { RenderFallback.steps(engine) }
            SheetSectionTitle("그래픽 방식", "검은 화면이나 튕김이 있을 때 순서대로 바꿔 보세요")
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                steps.forEachIndexed { idx, step ->
                    SelectableRowCard(
                        title = "${idx + 1}. ${step.label}",
                        selected = rendererIdx == idx,
                        onClick = {
                            scope.launch {
                                val ok = withContext(Dispatchers.IO) {
                                    val c = ContainerUtils.getContainer(context, appId)
                                    RenderFallback.use(context, appId, ContainerUtils.toContainerData(c), step)
                                }
                                if (ok) {
                                    rendererIdx = idx
                                    reloadTick++
                                    onChanged()
                                    SnackbarManager.show("그래픽 방식을 '${step.label}'(으)로 변경했습니다.")
                                }
                            }
                        },
                    )
                }
            }

            // Locale / Language
            SheetSectionTitle("게임 언어 (글자 깨짐 방지)")
            val languages = listOf("한국어" to "koreana", "일본어" to "japanese", "영어" to "english")
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                languages.forEach { (label, code) ->
                    SelectableChip(
                        label = label,
                        selected = language.equals(code, ignoreCase = true),
                        onClick = {
                            scope.launch {
                                val ok = withContext(Dispatchers.IO) {
                                    val c = ContainerUtils.getContainer(context, appId)
                                    val data = ContainerUtils.toContainerData(c).copy(language = code)
                                    ContainerUtils.applyToContainerGated(context, appId, data, "s24_menu")
                                }
                                if (ok) {
                                    language = code
                                    onChanged()
                                    SnackbarManager.show("게임 언어를 '${label}'(으)로 변경했습니다.")
                                }
                            }
                        },
                    )
                }
            }
        }

        // [Y91] Customizable 4th HUD shortcut key (default: Space) + position reset
        val padPrefs = remember(appId) { PadPrefs(context, appId) }
        var selectedQuickKey by remember(appId) { mutableStateOf(padPrefs.quickKeyBinding) }
        SheetSectionTitle(
            text = "인게임 빠른 단축키 (우측 상단 4번째 버튼)",
            hint = "게임 중 우측 상단 버튼 묶음을 드래그하면 원하는 위치로 이동할 수 있습니다",
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            PadPrefs.QUICK_KEY_OPTIONS.forEach { (binding, label) ->
                SelectableChip(
                    label = label,
                    selected = selectedQuickKey == binding,
                    onClick = {
                        padPrefs.quickKeyName = binding.name
                        selectedQuickKey = binding
                        SnackbarManager.show("빠른 단축키를 '${label}'(으)로 변경했습니다.")
                    },
                )
            }
        }
        if (padPrefs.hasToolbarPos) {
            Surface(
                onClick = {
                    padPrefs.resetToolbarPos()
                    SnackbarManager.show("우측 상단 버튼 위치를 기본 위치로 초기화했습니다.")
                },
                shape = RoundedCornerShape(10.dp),
                color = Y91Colors.SurfaceElevated,
                border = BorderStroke(1.dp, Y91Colors.SurfaceBorder),
            ) {
                Text(
                    text = "드래그한 버튼 위치 기본값으로 초기화",
                    color = Y91Colors.TextSecondary,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                )
            }
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// 2. Performance & Optimize Dialog (FPS · CPU 번역기 · 자동 튜닝)
// ─────────────────────────────────────────────────────────────────────────────

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun Y91OptimizeDialog(
    appId: String,
    gameName: String,
    onChanged: () -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var hasContainer by remember { mutableStateOf(false) }
    var isUnreal by remember { mutableStateOf(false) }
    var unrealProfile by remember { mutableStateOf<UnrealTuner.Profile?>(null) }
    var fpsCap by remember { mutableIntStateOf(60) }
    var emulator by remember { mutableStateOf("FEXCore") }
    var optSnap by remember { mutableStateOf<LocalOptimize.Snapshot?>(null) }
    var refreshTick by remember { mutableIntStateOf(0) }

    LaunchedEffect(appId, refreshTick) {
        withContext(Dispatchers.IO) {
            val c = if (ContainerUtils.hasContainer(context, appId)) {
                runCatching { ContainerUtils.getContainer(context, appId) }.getOrNull()
            } else {
                null
            }
            hasContainer = c != null
            isUnreal = UnrealTuner.isUnrealGame(context, appId)
            unrealProfile = UnrealTuner.currentProfile(context, appId)
            if (c != null) {
                val limited = c.getExtra("fpsLimiterEnabled").lowercase() !in setOf("false", "0")
                fpsCap = if (limited) c.getExtra("fpsLimiterTarget").toFloatOrNull()?.toInt() ?: 60 else 0
                emulator = c.emulator.ifEmpty { "FEXCore" }
            }
            optSnap = LocalOptimize.snapshot(context, appId)
        }
    }

    Y91SheetDialog(
        title = "성능 최적화",
        subtitle = "$gameName · 100% 기기 내 오프라인 (제한 없음)",
        icon = Icons.Default.Speed,
        onDismiss = onDismiss,
    ) {
        if (isUnreal) {
            SheetSectionTitle(
                text = "언리얼 엔진 GPU · 프레임 부스트",
                hint = "UI·자막 선명도는 유지하면서 3D 렌더 부하(볼륨안개·SSR·그림자)를 낮춰 프레임을 대폭 올립니다",
            )
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                UnrealTuner.Profile.entries.forEach { profile ->
                    SelectableRowCard(
                        title = profile.label,
                        subtitle = profile.desc,
                        selected = unrealProfile == profile,
                        onClick = {
                            scope.launch {
                                val ok = withContext(Dispatchers.IO) {
                                    UnrealTuner.apply(context, appId, profile, adjustContainer = true)
                                }
                                if (ok) {
                                    unrealProfile = profile
                                    refreshTick++
                                    onChanged()
                                    SnackbarManager.show("언리얼 GPU 부스트: '${profile.label}' 적용 완료 (다음 실행부터 반영)")
                                }
                            }
                        },
                    )
                }
            }
        }

        if (hasContainer) {
            SheetSectionTitle("FPS 제한", "낮을수록 발열·배터리가 크게 줄어듭니다")
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val caps = listOf(30 to "30 FPS", 45 to "45 FPS", 60 to "60 FPS", 90 to "90 FPS", 120 to "120 FPS", 0 to "제한 없음")
                caps.forEach { (value, label) ->
                    SelectableChip(
                        label = label,
                        selected = fpsCap == value,
                        onClick = {
                            scope.launch {
                                withContext(Dispatchers.IO) {
                                    ContainerUtils.getContainer(context, appId).apply {
                                        putExtra("fpsLimiterEnabled", value > 0)
                                        if (value > 0) putExtra("fpsLimiterTarget", value)
                                        saveData()
                                    }
                                }
                                fpsCap = value
                                onChanged()
                                SnackbarManager.show(if (value > 0) "FPS 제한을 ${value}으로 설정했습니다." else "FPS 제한을 해제했습니다.")
                            }
                        },
                    )
                }
            }

            SheetSectionTitle("CPU 번역기", "구형 32비트 게임이 안 될 때 Box64로 바꿔 보세요")
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                listOf("FEXCore" to "FEXCore (기본)", "Box64" to "Box64 (32비트 호환)").forEach { (value, label) ->
                    Box(modifier = Modifier.weight(1f)) {
                        SelectableRowCard(
                            title = label,
                            selected = emulator.equals(value, ignoreCase = true),
                            onClick = {
                                scope.launch {
                                    val ok = withContext(Dispatchers.IO) {
                                        val c = ContainerUtils.getContainer(context, appId)
                                        val data = ContainerUtils.toContainerData(c).copy(emulator = value)
                                        ContainerUtils.applyToContainerGated(context, appId, data, "s24_menu")
                                    }
                                    if (ok) {
                                        emulator = value
                                        onChanged()
                                        SnackbarManager.show("CPU 번역기를 ${value}(으)로 변경했습니다.")
                                    }
                                }
                            },
                        )
                    }
                }
            }
        }

        // LocalOptimize On-Device Auto Tuning
        val snap = optSnap
        SheetSectionTitle(
            text = "자동 Optimize (온디바이스 튜닝)",
            hint = "게임을 4분 이상 플레이하고 종료하면 FPS·발열 기록을 보고 다음 실행에 자동 반영합니다",
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SelectableChip(
                label = "꺼짐",
                selected = snap?.goal == null,
                onClick = {
                    scope.launch {
                        withContext(Dispatchers.IO) { LocalOptimize.disableAndRevert(context, appId) }
                        refreshTick++
                        SnackbarManager.show("자동 Optimize를 껐습니다.")
                    }
                },
            )
            Goal.entries.forEach { goal ->
                SelectableChip(
                    label = goal.label,
                    selected = snap?.goal == goal,
                    onClick = {
                        scope.launch {
                            withContext(Dispatchers.IO) { LocalOptimize.setGoal(context, appId, goal) }
                            refreshTick++
                            SnackbarManager.show("자동 Optimize 목표를 '${goal.label}'(으)로 설정했습니다.")
                        }
                    },
                )
            }
        }

        // Last Session Metrics Card
        val last = snap?.last
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = Y91Colors.SurfaceElevated,
            border = BorderStroke(1.dp, Y91Colors.SurfaceBorder),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (last == null) {
                    Text(
                        text = "아직 측정 기록이 없습니다. 게임을 실행한 뒤 종료하면 평균 FPS와 온도 기록이 여기에 표시됩니다.",
                        color = Y91Colors.TextSecondary,
                        fontSize = 12.sp,
                    )
                } else {
                    Text(
                        text = "지난 플레이 (${last.seconds / 60}분 ${last.seconds % 60}초)",
                        color = Y91Colors.Accent,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = "평균 ${"%.0f".format(last.avgFps)} FPS · 하위 1% ${"%.0f".format(last.low1Fps)} FPS" +
                            (if (last.gpuPct >= 0) " · GPU ${last.gpuPct}%" else "") +
                            (if (last.maxBatteryC > 0f) " · ${"%.1f".format(last.maxBatteryC)}℃" else ""),
                        color = Y91Colors.TextPrimary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = "적용 설정: ${OptimizeRules.describe(last.tuning)}",
                        color = Y91Colors.TextSecondary,
                        fontSize = 11.sp,
                    )
                }
                if (!snap?.log.isNullOrEmpty()) {
                    HorizontalDivider(color = Y91Colors.SurfaceBorder, modifier = Modifier.padding(vertical = 4.dp))
                    snap!!.log.take(4).forEach { entry ->
                        Text("• $entry", color = Y91Colors.TextMuted, fontSize = 11.sp)
                    }
                }
            }
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// 3. Runner & Executable Dialog (실행기 · 실행 파일 · 엔진 지정)
// ─────────────────────────────────────────────────────────────────────────────

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun Y91RunnerDialog(
    appId: String,
    gameName: String,
    onChanged: () -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val isCustom = remember(appId) { GameSource.CUSTOM_GAME.matches(appId) }
    var targets by remember { mutableStateOf<List<LaunchTarget>>(emptyList()) }
    var currentExe by remember { mutableStateOf<String?>(null) }
    var currentRunner by remember { mutableStateOf<String?>(null) }
    var currentEngine by remember { mutableStateOf<Engine?>(null) }
    var manualEngine by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(appId) {
        withContext(Dispatchers.IO) {
            currentRunner = S24State.runnerOverride(context, appId)
            manualEngine = S24State.manualEngine(context, appId)
            val c = if (ContainerUtils.hasContainer(context, appId)) {
                runCatching { ContainerUtils.getContainer(context, appId) }.getOrNull()
            } else {
                null
            }
            currentEngine = Engine.fromName(manualEngine) ?: Engine.fromName(c?.getExtra(AutoProfile.EXTRA_ENGINE))
            currentExe = S24State.pickedExe(context, appId) ?: c?.executablePath?.takeIf { it.isNotEmpty() }
            if (isCustom) {
                val folder = CustomGameScanner.getFolderPathFromAppId(appId)?.let(::File)
                if (folder != null && folder.isDirectory) {
                    targets = LaunchTargets.list(folder)
                }
            }
        }
    }

    Y91SheetDialog(
        title = "실행기 · 실행 파일",
        subtitle = gameName,
        icon = Icons.Default.Memory,
        onDismiss = onDismiss,
    ) {
        if (!isCustom) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = Y91Colors.SurfaceElevated,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = "스팀 · 에픽 스토어 게임은 자동으로 최적화된 Wine(S24U 19.5:9)으로 실행됩니다.",
                    color = Y91Colors.TextSecondary,
                    fontSize = 13.sp,
                    modifier = Modifier.padding(14.dp),
                )
            }
            return@Y91SheetDialog
        }

        // Runner selector
        SheetSectionTitle("실행기 선택", "엔진에 맞는 전용 실행기 또는 Wine 호환 모드")
        val runnerOptions = buildList<Triple<String?, String, String>> {
            add(Triple(null, "자동 판별 (추천)", "엔진을 분석해 가장 빠른 실행기를 자동 선택"))
            when (currentEngine) {
                Engine.RM2K -> add(Triple(RunnerKind.EASYRPG.id, "EasyRPG 전용 실행기", "초고속 네이티브 실행 · 낮은 발열"))
                Engine.RGSS1, Engine.RGSS2, Engine.RGSS3 -> add(Triple(RunnerKind.MKXPZ.id, "mkxp-z 전용 실행기", "초고속 네이티브 실행 · 낮은 발열"))
                Engine.MV, Engine.MZ -> add(Triple(RunnerKind.WEBVIEW.id, "WebView 전용 실행기", "브라우저 엔진으로 즉시 실행"))
                else -> Unit
            }
            add(Triple(RunnerKind.WINE.id, "Wine (윈도우 호환)", "3D 게임 · 커스텀 DLL/플러그인 호환"))
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            runnerOptions.forEach { (id, label, desc) ->
                SelectableRowCard(
                    title = label,
                    subtitle = desc,
                    selected = currentRunner == id,
                    onClick = {
                        scope.launch {
                            withContext(Dispatchers.IO) {
                                S24State.setRunnerOverride(context, appId, id)
                                if (ContainerUtils.hasContainer(context, appId)) {
                                    ContainerUtils.getContainer(context, appId).apply {
                                        putExtra(AutoProfile.EXTRA_PROFILE_VERSION, "")
                                        saveData()
                                    }
                                }
                            }
                            currentRunner = id
                            onChanged()
                            SnackbarManager.show("실행기를 '${label}'(으)로 변경했습니다.")
                        }
                    },
                )
            }
        }

        // Executable selector
        if (targets.isNotEmpty()) {
            SheetSectionTitle("실행 파일 (.exe / HTML)", "게임 폴더에서 감지된 실행 후보")
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                targets.forEach { target ->
                    val isSelected = if (target.exe == null) {
                        currentRunner == RunnerKind.WEBVIEW.id
                    } else {
                        currentExe.equals(target.exe, ignoreCase = true)
                    }
                    SelectableRowCard(
                        title = target.label,
                        selected = isSelected,
                        onClick = {
                            scope.launch {
                                withContext(Dispatchers.IO) {
                                    S24State.setPickedExe(context, appId, target.exe)
                                    if (targets.any { it.exe == null }) {
                                        S24State.setRunnerOverride(
                                            context,
                                            appId,
                                            (if (target.exe == null) RunnerKind.WEBVIEW else RunnerKind.WINE).id,
                                        )
                                    }
                                    if (ContainerUtils.hasContainer(context, appId)) {
                                        ContainerUtils.getContainer(context, appId).apply {
                                            putExtra(AutoProfile.EXTRA_PROFILE_VERSION, "")
                                            saveData()
                                        }
                                    }
                                }
                                currentExe = target.exe
                                onChanged()
                                SnackbarManager.show("실행 대상을 '${target.exe ?: "HTML"}'(으)로 변경했습니다.")
                            }
                        },
                    )
                }
            }
        }

        // Manual engine override
        SheetSectionTitle("엔진 종류 직접 지정", "자동 인식이 다를 때만 변경하세요")
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SelectableChip(
                label = "자동 판별",
                selected = manualEngine == null,
                onClick = {
                    scope.launch {
                        withContext(Dispatchers.IO) {
                            S24State.setManualEngine(context, appId, null)
                            if (ContainerUtils.hasContainer(context, appId)) {
                                ContainerUtils.getContainer(context, appId).apply {
                                    putExtra(AutoProfile.EXTRA_PROFILE_VERSION, "")
                                    saveData()
                                }
                            }
                        }
                        manualEngine = null
                        onChanged()
                        SnackbarManager.show("엔진을 자동 판별로 되돌렸습니다.")
                    }
                },
            )
            Engine.entries.forEach { eng ->
                SelectableChip(
                    label = eng.label,
                    selected = manualEngine == eng.name,
                    onClick = {
                        scope.launch {
                            withContext(Dispatchers.IO) {
                                S24State.setManualEngine(context, appId, eng.name)
                                if (ContainerUtils.hasContainer(context, appId)) {
                                    ContainerUtils.getContainer(context, appId).apply {
                                        putExtra(AutoProfile.EXTRA_PROFILE_VERSION, "")
                                        saveData()
                                    }
                                }
                            }
                            manualEngine = eng.name
                            currentEngine = eng
                            onChanged()
                            SnackbarManager.show("엔진을 '${eng.label}'(으)로 지정했습니다. 다음 실행부터 적용됩니다.")
                        }
                    },
                )
            }
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// 4. Save Manager Dialog (외부 세이브 가져오기 + Y91 자동 백업 · 복원)
// ─────────────────────────────────────────────────────────────────────────────

@Composable
fun Y91SaveManagerDialog(
    appId: String,
    gameName: String,
    onChanged: () -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var targetPath by remember { mutableStateOf<String?>(null) }
    var backups by remember { mutableStateOf<List<File>>(emptyList()) }
    var busyMessage by remember { mutableStateOf<String?>(null) }
    var confirmRestoreTarget by remember { mutableStateOf<Pair<File, String>?>(null) }
    var refreshTick by remember { mutableIntStateOf(0) }

    LaunchedEffect(appId, refreshTick) {
        withContext(Dispatchers.IO) {
            targetPath = SaveBackup.describeSaveTarget(context, appId)
            backups = SaveBackup.list(context, appId)
        }
    }

    val fileImportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        busyMessage = "세이브 파일을 가져오는 중..."
        scope.launch {
            val result = SaveBackup.importFromUris(context, appId, uris)
            busyMessage = null
            when (result) {
                is SaveBackup.ImportResult.Imported -> {
                    refreshTick++
                    onChanged()
                    SnackbarManager.show("세이브 ${result.fileCount}개 가져오기 완료 → ${result.targetDescription}")
                }
                is SaveBackup.ImportResult.Failed -> SnackbarManager.show(result.message)
            }
        }
    }

    val folderImportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree(),
    ) { treeUri ->
        if (treeUri == null) return@rememberLauncherForActivityResult
        busyMessage = "세이브 폴더를 가져오는 중..."
        scope.launch {
            val result = SaveBackup.importFromTreeUri(context, appId, treeUri)
            busyMessage = null
            when (result) {
                is SaveBackup.ImportResult.Imported -> {
                    refreshTick++
                    onChanged()
                    SnackbarManager.show("세이브 폴더(${result.fileCount}개 파일) 가져오기 완료 → ${result.targetDescription}")
                }
                is SaveBackup.ImportResult.Failed -> SnackbarManager.show(result.message)
            }
        }
    }

    Y91SheetDialog(
        title = "세이브 관리",
        subtitle = gameName,
        icon = Icons.Default.Save,
        onDismiss = onDismiss,
    ) {
        // Section 1: External Save Import
        SheetSectionTitle(
            text = "외부 세이브 파일 불러오기",
            hint = "기존 세이브는 자동으로 안전 백업한 뒤 가져옵니다 (.sav · .zip · .rpgsave · 폴더 지원)",
        )

        Surface(
            shape = RoundedCornerShape(12.dp),
            color = Y91Colors.SurfaceElevated,
            border = BorderStroke(1.dp, Y91Colors.SurfaceBorder),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (!targetPath.isNullOrBlank()) {
                    Text(
                        text = "적용 위치: $targetPath",
                        color = Y91Colors.Accent,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }

                if (busyMessage != null) {
                    Text(busyMessage!!, color = Y91Colors.TextSecondary, fontSize = 13.sp)
                } else {
                    Button(
                        onClick = { fileImportLauncher.launch(arrayOf("*/*")) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(44.dp),
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Y91Colors.Accent,
                            contentColor = Y91Colors.AccentOn,
                        ),
                    ) {
                        Icon(Icons.Default.FileUpload, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("세이브 파일 / ZIP 가져오기", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    }

                    Surface(
                        onClick = { folderImportLauncher.launch(null) },
                        shape = RoundedCornerShape(10.dp),
                        color = Y91Colors.Surface,
                        border = BorderStroke(1.dp, Y91Colors.SurfaceBorder),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(42.dp),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Default.FolderOpen,
                                contentDescription = null,
                                tint = Y91Colors.TextPrimary,
                                modifier = Modifier.size(17.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "세이브 폴더 통째로 가져오기 (SaveGames 등)",
                                color = Y91Colors.TextPrimary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                }
            }
        }

        // Section 2: Y91 Backup & Restore
        SheetSectionTitle("Y91 백업 · 복원", "문서/Y91/Backups에 안전하게 보관됩니다")

        Surface(
            onClick = {
                if (busyMessage != null) return@Surface
                busyMessage = "세이브를 백업하는 중..."
                scope.launch {
                    val res = SaveBackup.backup(context, appId)
                    busyMessage = null
                    refreshTick++
                    onChanged()
                    SnackbarManager.show(
                        when (res) {
                            is SaveBackup.Result.Saved -> "세이브를 백업했습니다: 문서/Y91/Backups"
                            SaveBackup.Result.Unchanged -> "지난 백업 이후 바뀐 세이브가 없습니다."
                            SaveBackup.Result.NoSaves -> "아직 저장된 세이브 파일이 없습니다."
                            is SaveBackup.Result.Failed -> res.message
                        },
                    )
                }
            },
            shape = RoundedCornerShape(12.dp),
            color = Y91Colors.SurfaceElevated,
            border = BorderStroke(1.dp, Y91Colors.SurfaceBorder),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(Icons.Default.Save, contentDescription = null, tint = Y91Colors.Accent, modifier = Modifier.size(18.dp))
                    Text("지금 세이브 백업하기", color = Y91Colors.TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
                Text("백업", color = Y91Colors.Accent, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
        }

        if (backups.isEmpty()) {
            Text("저장된 백업이 아직 없습니다.", color = Y91Colors.TextMuted, fontSize = 12.sp)
        } else {
            val fmt = remember { SimpleDateFormat("M월 d일 HH:mm", Locale.KOREA) }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                backups.forEach { file ->
                    val tag = when {
                        file.name.startsWith("before-import") -> " (가져오기 직전)"
                        file.name.startsWith("before-restore") -> " (복원 직전)"
                        else -> ""
                    }
                    val label = fmt.format(Date(file.lastModified())) + tag
                    Surface(
                        onClick = { confirmRestoreTarget = file to label },
                        shape = RoundedCornerShape(10.dp),
                        color = Y91Colors.SurfaceElevated,
                        border = BorderStroke(1.dp, Y91Colors.SurfaceBorder),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 11.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Row(
                                modifier = Modifier.weight(1f),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(Icons.Default.Restore, contentDescription = null, tint = Y91Colors.TextSecondary, modifier = Modifier.size(16.dp))
                                Text(label, color = Y91Colors.TextPrimary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Text("복원", color = Y91Colors.Accent, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }

    // Theme A Restore Confirmation
    confirmRestoreTarget?.let { (file, label) ->
        Dialog(onDismissRequest = { confirmRestoreTarget = null }) {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = Y91Colors.Surface,
                border = BorderStroke(1.dp, Y91Colors.SurfaceBorder),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text("$label 백업으로 복원할까요?", color = Y91Colors.TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    Text(
                        text = "현재 세이브는 '복원 직전' 백업으로 안전하게 남겨 둡니다.",
                        color = Y91Colors.TextSecondary,
                        fontSize = 13.sp,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                    ) {
                        TextButton(onClick = { confirmRestoreTarget = null }) {
                            Text("취소", color = Y91Colors.TextSecondary)
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Button(
                            onClick = {
                                confirmRestoreTarget = null
                                busyMessage = "세이브를 복원하는 중..."
                                scope.launch {
                                    val result = SaveBackup.restore(context, appId, file)
                                    busyMessage = null
                                    refreshTick++
                                    onChanged()
                                    SnackbarManager.show(
                                        if (result is SaveBackup.Result.Failed) result.message else "세이브를 복원했습니다.",
                                    )
                                }
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Y91Colors.Accent,
                                contentColor = Y91Colors.AccentOn,
                            ),
                            shape = RoundedCornerShape(10.dp),
                        ) {
                            Text("복원", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// 5. Home Game Card Long-Press Quick Action Menu (바로 실행 · 설정 · 세이브 · 삭제)
// ─────────────────────────────────────────────────────────────────────────────

@Composable
fun Y91GameQuickActionDialog(
    item: LibraryItem,
    onPlay: () -> Unit,
    onOpenDetail: () -> Unit,
    onOpenDisplay: () -> Unit,
    onOpenOptimize: () -> Unit,
    onOpenRunner: () -> Unit,
    onOpenSave: () -> Unit,
    onDeleted: () -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val isCustom = item.gameSource == GameSource.CUSTOM_GAME
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var isDeleting by remember { mutableStateOf(false) }

    val sourceLabel = when (item.gameSource) {
        GameSource.STEAM -> "Steam"
        GameSource.EPIC -> "Epic"
        GameSource.CUSTOM_GAME -> "내 게임"
        else -> item.gameSource.name
    }

    Y91SheetDialog(
        title = item.name,
        subtitle = "$sourceLabel · 빠른 메뉴",
        icon = Icons.Default.PlayArrow,
        onDismiss = onDismiss,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            QuickActionRow(
                icon = Icons.Default.PlayArrow,
                title = "바로 실행",
                tint = Y91Colors.Accent,
                highlighted = true,
                onClick = { onDismiss(); onPlay() },
            )
            QuickActionRow(
                icon = Icons.Default.Info,
                title = "상세 정보 보기",
                onClick = { onDismiss(); onOpenDetail() },
            )
            QuickActionRow(
                icon = Icons.Default.Tv,
                title = "화면 설정",
                onClick = { onDismiss(); onOpenDisplay() },
            )
            QuickActionRow(
                icon = Icons.Default.Speed,
                title = "성능 최적화",
                onClick = { onDismiss(); onOpenOptimize() },
            )
            if (isCustom) {
                QuickActionRow(
                    icon = Icons.Default.Memory,
                    title = "실행기 · 실행 파일",
                    onClick = { onDismiss(); onOpenRunner() },
                )
                QuickActionRow(
                    icon = Icons.Default.Save,
                    title = "세이브 백업 · 파일 가져오기",
                    onClick = { onDismiss(); onOpenSave() },
                )
                HorizontalDivider(color = Y91Colors.SurfaceBorder, modifier = Modifier.padding(vertical = 4.dp))
                QuickActionRow(
                    icon = Icons.Default.DeleteOutline,
                    title = "게임 삭제 (세이브 백업 유지)",
                    tint = Y91Colors.Danger,
                    onClick = { showDeleteConfirm = true },
                )
            }
        }
    }

    if (showDeleteConfirm) {
        Dialog(onDismissRequest = { if (!isDeleting) showDeleteConfirm = false }) {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = Y91Colors.Surface,
                border = BorderStroke(1.dp, Y91Colors.Danger.copy(alpha = 0.4f)),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text("게임 삭제", color = Y91Colors.TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    Text(
                        text = "\"${item.name}\"의 설치 파일과 실행 컨테이너를 삭제합니다.\n문서/Y91/Backups에 저장된 세이브 백업은 유지됩니다.",
                        color = Y91Colors.TextSecondary,
                        fontSize = 13.sp,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                    ) {
                        TextButton(enabled = !isDeleting, onClick = { showDeleteConfirm = false }) {
                            Text("취소", color = Y91Colors.TextSecondary)
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Button(
                            enabled = !isDeleting,
                            onClick = {
                                isDeleting = true
                                scope.launch {
                                    val ok = GameArchiveInstaller.uninstallCustomGame(context, item.appId)
                                    isDeleting = false
                                    showDeleteConfirm = false
                                    onDismiss()
                                    if (ok) {
                                        SnackbarManager.show("\"${item.name}\"을(를) 삭제했습니다.")
                                        onDeleted()
                                    } else {
                                        SnackbarManager.show("게임을 삭제하지 못했습니다.")
                                    }
                                }
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Y91Colors.Danger,
                                contentColor = Color.White,
                            ),
                            shape = RoundedCornerShape(10.dp),
                        ) {
                            Text(if (isDeleting) "삭제 중..." else "삭제", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun QuickActionRow(
    icon: ImageVector,
    title: String,
    tint: Color = Y91Colors.TextPrimary,
    highlighted: Boolean = false,
    onClick: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = if (highlighted) Y91Colors.AccentDim else Y91Colors.SurfaceElevated,
        border = BorderStroke(1.dp, if (highlighted) Y91Colors.Accent else Y91Colors.SurfaceBorder),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(imageVector = icon, contentDescription = null, tint = tint, modifier = Modifier.size(19.dp))
            Text(
                text = title,
                color = tint,
                fontSize = 14.sp,
                fontWeight = if (highlighted) FontWeight.Bold else FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
