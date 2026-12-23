package app.gamenative.s24.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.gamenative.s24.archive.ArchiveFormat
import app.gamenative.s24.archive.ArchiveInstallProgress
import app.gamenative.s24.archive.ArchiveInstallResult
import app.gamenative.s24.archive.ArchivePasswordRequiredException
import app.gamenative.s24.archive.GameArchiveExtractor
import app.gamenative.s24.archive.GameArchiveInstaller
import app.gamenative.s24.detect.LaunchTargets
import app.gamenative.ui.util.SnackbarManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

sealed interface ArchiveInstallUiState {
    data object Idle : ArchiveInstallUiState
    data object ChooseSource : ArchiveInstallUiState
    data class Running(val progress: ArchiveInstallProgress) : ArchiveInstallUiState
    data class PasswordRequired(val uris: List<Uri>, val prompt: String) : ArchiveInstallUiState
    data class Completed(val result: ArchiveInstallResult) : ArchiveInstallUiState
    data class Failed(val uris: List<Uri>, val message: String) : ArchiveInstallUiState
}

/**
 * Stateful Y91 archive-first game addition & installation flow:
 * - Tapping `+ 추가` presents **압축파일로 설치 (기본)** as the primary action (supports single or
 *   multi-selected split archives: .zip, .7z, .rar, .tar.*, .lzh, .cab, .001, .part1.rar)
 *   with secondary fallback to **이미 풀린 폴더 추가**.
 * - Live 0%~100% streaming install dialog with auto-detected charset badge, elapsed time,
 *   cancel button, password prompt, optional source-archive deletion, and instant 1-tap Play!
 */
@Composable
fun rememberY91ArchiveInstaller(
    onPickLegacyFolder: () -> Unit,
    onInstallCompleted: (ArchiveInstallResult) -> Unit,
    onPlayInstalled: (String) -> Unit,
): () -> Unit {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var uiState by remember { mutableStateOf<ArchiveInstallUiState>(ArchiveInstallUiState.Idle) }
    var deleteOriginals by remember { mutableStateOf(false) }
    var activeJob by remember { mutableStateOf<Job?>(null) }

    fun startInstall(uris: List<Uri>, password: String? = null) {
        if (uris.isEmpty()) return
        activeJob?.cancel()
        uiState = ArchiveInstallUiState.Running(
            ArchiveInstallProgress(
                fraction = 0.02f,
                stage = "압축파일 준비 중...",
                detail = if (uris.size > 1) "분할 압축 ${uris.size}개 파일" else "",
            ),
        )
        activeJob = scope.launch {
            try {
                val result = GameArchiveInstaller.installFromUris(
                    context = context,
                    uris = uris,
                    password = password,
                    deleteOriginals = deleteOriginals,
                    onProgress = { progress ->
                        uiState = ArchiveInstallUiState.Running(progress)
                    },
                )
                onInstallCompleted(result)
                uiState = ArchiveInstallUiState.Completed(result)
            } catch (_: CancellationException) {
                uiState = ArchiveInstallUiState.Idle
                SnackbarManager.show("압축 설치를 취소했습니다.")
            } catch (e: ArchivePasswordRequiredException) {
                uiState = ArchiveInstallUiState.PasswordRequired(
                    uris = uris,
                    prompt = e.message ?: "암호가 걸린 압축파일입니다. 비밀번호를 입력해 주세요.",
                )
            } catch (e: Exception) {
                uiState = ArchiveInstallUiState.Failed(
                    uris = uris,
                    message = e.message ?: "압축파일을 설치하지 못했습니다.",
                )
            } finally {
                activeJob = null
            }
        }
    }

    // OpenMultipleDocuments lets users select either 1 archive OR multiple split parts (.001, .002 / .part1.rar, .part2.rar)
    val archivePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris: List<Uri> ->
        if (uris.isEmpty()) {
            uiState = ArchiveInstallUiState.Idle
        } else {
            startInstall(uris, password = null)
        }
    }

    when (val state = uiState) {
        ArchiveInstallUiState.Idle -> Unit

        ArchiveInstallUiState.ChooseSource -> {
            Y91AddSourceDialog(
                deleteOriginals = deleteOriginals,
                onDeleteOriginalsChange = { deleteOriginals = it },
                onPickArchive = {
                    uiState = ArchiveInstallUiState.Idle
                    archivePicker.launch(arrayOf("*/*"))
                },
                onPickFolder = {
                    uiState = ArchiveInstallUiState.Idle
                    onPickLegacyFolder()
                },
                onDismiss = { uiState = ArchiveInstallUiState.Idle },
            )
        }

        is ArchiveInstallUiState.Running -> {
            Y91ArchiveProgressDialog(
                progress = state.progress,
                onCancel = {
                    activeJob?.cancel()
                    uiState = ArchiveInstallUiState.Idle
                },
            )
        }

        is ArchiveInstallUiState.PasswordRequired -> {
            Y91ArchivePasswordDialog(
                prompt = state.prompt,
                onSubmit = { pwd -> startInstall(state.uris, password = pwd) },
                onCancel = { uiState = ArchiveInstallUiState.Idle },
            )
        }

        is ArchiveInstallUiState.Completed -> {
            Y91ArchiveCompleteDialog(
                result = state.result,
                onChooseExe = {
                    scope.launch {
                        LaunchTargets.ask(context, state.result.appId, state.result.installDir, state.result.launchTargets)
                    }
                },
                onPlayNow = {
                    val appId = state.result.appId
                    uiState = ArchiveInstallUiState.Idle
                    onPlayInstalled(appId)
                },
                onClose = { uiState = ArchiveInstallUiState.Idle },
            )
        }

        is ArchiveInstallUiState.Failed -> {
            Y91ArchiveErrorDialog(
                message = state.message,
                onRetry = { startInstall(state.uris, password = null) },
                onClose = { uiState = ArchiveInstallUiState.Idle },
            )
        }
    }

    return remember {
        { uiState = ArchiveInstallUiState.ChooseSource }
    }
}

@Composable
private fun Y91AddSourceDialog(
    deleteOriginals: Boolean,
    onDeleteOriginalsChange: (Boolean) -> Unit,
    onPickArchive: () -> Unit,
    onPickFolder: () -> Unit,
    onDismiss: () -> Unit,
) {
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = Y91Colors.Surface,
            border = BorderStroke(1.dp, Y91Colors.SurfaceBorder),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = "게임 추가",
                    color = Y91Colors.TextPrimary,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = "압축파일을 선택하면 한글·일본어 인코딩을 UTF-8로 자동 보정하고 최적 실행기까지 한 번에 설치합니다.",
                    color = Y91Colors.TextSecondary,
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                )

                // Primary Option: Archive Install
                Surface(
                    onClick = onPickArchive,
                    shape = RoundedCornerShape(14.dp),
                    color = Y91Colors.AccentDim,
                    border = BorderStroke(1.2.dp, Y91Colors.Accent),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Archive,
                            contentDescription = null,
                            tint = Y91Colors.Accent,
                            modifier = Modifier.size(26.dp),
                        )
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = "압축파일로 설치 (기본 · 추천)",
                                color = Y91Colors.TextPrimary,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                text = ArchiveFormat.SUPPORTED_EXTENSIONS_LABEL,
                                color = Y91Colors.Accent,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium,
                            )
                            Text(
                                text = "분할 압축은 파일 여러 개를 함께 선택하세요.",
                                color = Y91Colors.TextSecondary,
                                fontSize = 11.sp,
                            )
                        }
                    }
                }

                // Option toggle: delete source archive after successful install
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { onDeleteOriginalsChange(!deleteOriginals) }
                        .padding(horizontal = 4.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(
                        checked = deleteOriginals,
                        onCheckedChange = onDeleteOriginalsChange,
                        colors = CheckboxDefaults.colors(
                            checkedColor = Y91Colors.Accent,
                            checkmarkColor = Y91Colors.AccentOn,
                            uncheckedColor = Y91Colors.TextMuted,
                        ),
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "설치 완료 후 원본 압축파일 삭제",
                            color = Y91Colors.TextPrimary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                        )
                        Text(
                            text = "대용량 게임 설치 시 폰 저장 공간을 아낄 수 있습니다.",
                            color = Y91Colors.TextMuted,
                            fontSize = 10.sp,
                        )
                    }
                }

                // Secondary Option: Existing Unpacked Folder
                Surface(
                    onClick = onPickFolder,
                    shape = RoundedCornerShape(12.dp),
                    color = Y91Colors.SurfaceElevated,
                    border = BorderStroke(1.dp, Y91Colors.SurfaceBorder),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(13.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.FolderOpen,
                            contentDescription = null,
                            tint = Y91Colors.TextSecondary,
                            modifier = Modifier.size(22.dp),
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "이미 풀린 게임 폴더 추가",
                                color = Y91Colors.TextPrimary,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = "기존 방식처럼 기기에 풀어둔 폴더를 바로 연결",
                                color = Y91Colors.TextSecondary,
                                fontSize = 11.sp,
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                ) {
                    TextButton(onClick = onDismiss) {
                        Text("닫기", color = Y91Colors.TextSecondary)
                    }
                }
            }
        }
    }
}

@Composable
private fun Y91ArchiveProgressDialog(
    progress: ArchiveInstallProgress,
    onCancel: () -> Unit,
) {
    var elapsedSeconds by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(1000)
            elapsedSeconds++
        }
    }

    val animated by animateFloatAsState(
        targetValue = progress.fraction.coerceIn(0.01f, 1f),
        animationSpec = tween(durationMillis = 220),
        label = "archiveInstallProgress",
    )
    val pct = (animated * 100f).roundToInt().coerceIn(0, 100)

    Dialog(
        onDismissRequest = {},
        properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false),
    ) {
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = Y91Colors.Surface,
            border = BorderStroke(1.dp, Y91Colors.SurfaceBorder),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Y91 게임 자동 설치",
                        color = Y91Colors.TextSecondary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = "%02d:%02d".format(elapsedSeconds / 60, elapsedSeconds % 60),
                        color = Y91Colors.TextMuted,
                        fontSize = 12.sp,
                    )
                }

                Text(
                    text = "$pct%",
                    color = Y91Colors.Accent,
                    fontSize = 38.sp,
                    fontWeight = FontWeight.ExtraBold,
                )

                LinearProgressIndicator(
                    progress = { animated },
                    color = Y91Colors.Accent,
                    trackColor = Y91Colors.SurfaceElevated,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(8.dp)
                        .clip(RoundedCornerShape(4.dp)),
                )

                Text(
                    text = progress.stage,
                    color = Y91Colors.TextPrimary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )

                if (progress.detectedEncodingLabel != null) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = Y91Colors.AccentDim,
                    ) {
                        Text(
                            text = "인코딩 보정: ${progress.detectedEncodingLabel}",
                            color = Y91Colors.Accent,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        )
                    }
                }

                if (progress.extractedBytes > 0L) {
                    val bytesText = if (progress.totalBytes > 0L && progress.totalBytes >= progress.extractedBytes) {
                        "${GameArchiveExtractor.formatMb(progress.extractedBytes)} / ${GameArchiveExtractor.formatMb(progress.totalBytes)}"
                    } else {
                        "${GameArchiveExtractor.formatMb(progress.extractedBytes)} 해제됨"
                    }
                    Text(
                        text = bytesText,
                        color = Y91Colors.TextSecondary,
                        fontSize = 11.sp,
                    )
                }

                if (progress.detail.isNotEmpty()) {
                    Text(
                        text = progress.detail,
                        color = Y91Colors.TextMuted,
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                Spacer(modifier = Modifier.height(2.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                ) {
                    TextButton(onClick = onCancel) {
                        Text("설치 취소", color = Y91Colors.Danger, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}

@Composable
private fun Y91ArchivePasswordDialog(
    prompt: String,
    onSubmit: (String) -> Unit,
    onCancel: () -> Unit,
) {
    var password by remember { mutableStateOf("") }

    Dialog(onDismissRequest = onCancel) {
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = Y91Colors.Surface,
            border = BorderStroke(1.dp, Y91Colors.SurfaceBorder),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(Icons.Default.Lock, contentDescription = null, tint = Y91Colors.Accent, modifier = Modifier.size(20.dp))
                    Text("압축파일 비밀번호 입력", color = Y91Colors.TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                }
                Text(prompt, color = Y91Colors.TextSecondary, fontSize = 12.sp)
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    singleLine = true,
                    placeholder = { Text("비밀번호", color = Y91Colors.TextMuted) },
                    visualTransformation = PasswordVisualTransformation(),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = Y91Colors.Accent,
                        unfocusedBorderColor = Y91Colors.SurfaceBorder,
                        focusedTextColor = Y91Colors.TextPrimary,
                        unfocusedTextColor = Y91Colors.TextPrimary,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                ) {
                    TextButton(onClick = onCancel) {
                        Text("취소", color = Y91Colors.TextSecondary)
                    }
                    Spacer(modifier = Modifier.width(6.dp))
                    Button(
                        onClick = { if (password.isNotEmpty()) onSubmit(password) },
                        enabled = password.isNotEmpty(),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Y91Colors.Accent,
                            contentColor = Y91Colors.AccentOn,
                        ),
                    ) {
                        Text("해제 시작", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
private fun Y91ArchiveCompleteDialog(
    result: ArchiveInstallResult,
    onChooseExe: () -> Unit,
    onPlayNow: () -> Unit,
    onClose: () -> Unit,
) {
    Dialog(onDismissRequest = onClose) {
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = Y91Colors.Surface,
            border = BorderStroke(1.dp, Y91Colors.SurfaceBorder),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.CheckCircle,
                        contentDescription = null,
                        tint = Y91Colors.Success,
                        modifier = Modifier.size(22.dp),
                    )
                    Text(
                        text = "게임 설치 완료",
                        color = Y91Colors.TextPrimary,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }

                Text(
                    text = result.displayTitle,
                    color = Y91Colors.TextPrimary,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )

                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = Y91Colors.SurfaceElevated,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        SummaryRow("엔진", result.detection.engine.label)
                        SummaryRow("실행기", result.runnerKind.labelKo)
                        SummaryRow("인코딩", result.encodingResult.encoding.labelKo)
                        SummaryRow("설치 크기", "${GameArchiveExtractor.formatMb(result.installedBytes)} (${result.format.label})")
                        if (result.originalsDeleted) {
                            SummaryRow("원본 파일", "정리 완료")
                        }
                    }
                }

                if (result.launchTargets.size > 1) {
                    OutlinedButton(
                        onClick = onChooseExe,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, Y91Colors.SurfaceBorder),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = "실행 파일 직접 고르기 (${result.launchTargets.size}개 감지됨)",
                            color = Y91Colors.TextPrimary,
                            fontSize = 12.sp,
                        )
                    }
                }

                Button(
                    onClick = onPlayNow,
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Y91Colors.Accent,
                        contentColor = Y91Colors.AccentOn,
                    ),
                    contentPadding = PaddingValues(vertical = 12.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(20.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("바로 실행", fontSize = 15.sp, fontWeight = FontWeight.Bold)
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                ) {
                    TextButton(onClick = onClose) {
                        Text("나중에 실행", color = Y91Colors.TextSecondary)
                    }
                }
            }
        }
    }
}

@Composable
private fun Y91ArchiveErrorDialog(
    message: String,
    onRetry: () -> Unit,
    onClose: () -> Unit,
) {
    Dialog(onDismissRequest = onClose) {
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = Y91Colors.Surface,
            border = BorderStroke(1.dp, Y91Colors.SurfaceBorder),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(Icons.Default.ErrorOutline, contentDescription = null, tint = Y91Colors.Danger, modifier = Modifier.size(22.dp))
                    Text("압축 설치 실패", color = Y91Colors.TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                }
                Text(message, color = Y91Colors.TextSecondary, fontSize = 13.sp, lineHeight = 18.sp)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                ) {
                    TextButton(onClick = onClose) {
                        Text("닫기", color = Y91Colors.TextSecondary)
                    }
                    Spacer(modifier = Modifier.width(6.dp))
                    Button(
                        onClick = onRetry,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Y91Colors.Accent,
                            contentColor = Y91Colors.AccentOn,
                        ),
                    ) {
                        Text("다시 시도", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
private fun SummaryRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, color = Y91Colors.TextSecondary, fontSize = 12.sp)
        Spacer(modifier = Modifier.width(12.dp))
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
