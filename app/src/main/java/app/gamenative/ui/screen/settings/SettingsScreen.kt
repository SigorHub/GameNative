package app.gamenative.ui.screen.settings

import android.content.res.Configuration
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.Gamepad
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.ManageAccounts
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.gamenative.PrefManager
import app.gamenative.R
import app.gamenative.enums.AppTheme
import app.gamenative.ui.component.FocusOnOpen
import app.gamenative.ui.component.focusOnNavigationKey
import app.gamenative.ui.component.barBlurSource
import app.gamenative.ui.component.focusRing
import app.gamenative.ui.component.rememberBarBlurState
import app.gamenative.ui.component.themedBar
import app.gamenative.ui.component.themedHeaderOrNull
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import app.gamenative.s24.diag.DiagExport
import app.gamenative.s24.ui.Y91Colors
import app.gamenative.s24.ui.Y91Dimens
import app.gamenative.ui.util.SnackbarManager
import kotlinx.coroutines.launch
import app.gamenative.ui.theme.PluviaTheme
import app.gamenative.ui.theme.ThemeBackdrop
import app.gamenative.ui.theme.scaleAlpha
import com.materialkolor.PaletteStyle

@Composable
fun SettingsScreen(
    appTheme: AppTheme,
    paletteStyle: PaletteStyle,
    onAppTheme: (AppTheme) -> Unit,
    onPaletteStyle: (PaletteStyle) -> Unit,
    onBack: () -> Unit,
) {
    SettingsScreenContent(
        appTheme = appTheme,
        paletteStyle = paletteStyle,
        onAppTheme = onAppTheme,
        onPaletteStyle = onPaletteStyle,
        onBack = onBack,
    )
}

@Composable
private fun SettingsScreenContent(
    appTheme: AppTheme,
    paletteStyle: PaletteStyle,
    onAppTheme: (AppTheme) -> Unit,
    onPaletteStyle: (PaletteStyle) -> Unit,
    onBack: () -> Unit,
) {
    val scrollState = rememberScrollState()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val rowsFocus = remember { FocusRequester() }
    val backFocus = remember { FocusRequester() }
    FocusOnOpen(rowsFocus, fallback = backFocus)
    var showAdvanced by remember { mutableStateOf(false) }
    var wifiOnly by remember { mutableStateOf(PrefManager.downloadOnWifiOnlySetting) }
    var showFps by remember { mutableStateOf(PrefManager.showFps) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Y91Colors.Canvas)
            .focusOnNavigationKey(rowsFocus, fallback = backFocus),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .padding(horizontal = Y91Dimens.SafeHorizontal),
        ) {
            SettingsHeader(
                onBack = onBack,
                backFocus = backFocus,
                modifier = Modifier.padding(vertical = 12.dp),
            )

            // Scrollable content: frequently-used Y91 Korean controls first; legacy Winlator settings under "고급"
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .focusRequester(rowsFocus)
                    .verticalScroll(scrollState),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = "자주 쓰는 설정",
                    color = Y91Colors.Accent,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                )

                // Wi-Fi only download toggle
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = Y91Colors.Surface,
                    border = BorderStroke(1.dp, Y91Colors.SurfaceBorder),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                wifiOnly = !wifiOnly
                                PrefManager.downloadOnWifiOnlySetting = wifiOnly
                            }
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Wi-Fi에서만 다운로드", color = Y91Colors.TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                            Text("모바일 데이터로 받을 때 한 번 더 확인합니다.", color = Y91Colors.TextSecondary, fontSize = 12.sp)
                        }
                        Switch(
                            checked = wifiOnly,
                            onCheckedChange = {
                                wifiOnly = it
                                PrefManager.downloadOnWifiOnlySetting = it
                            },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = Y91Colors.AccentOn,
                                checkedTrackColor = Y91Colors.Accent,
                            ),
                        )
                    }
                }

                // Default FPS HUD toggle
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = Y91Colors.Surface,
                    border = BorderStroke(1.dp, Y91Colors.SurfaceBorder),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                showFps = !showFps
                                PrefManager.showFps = showFps
                            }
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("게임 중 FPS·온도 HUD 기본 표시", color = Y91Colors.TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                            Text("게임 중 빠른 메뉴에서도 언제든 켜고 끌 수 있습니다.", color = Y91Colors.TextSecondary, fontSize = 12.sp)
                        }
                        Switch(
                            checked = showFps,
                            onCheckedChange = {
                                showFps = it
                                PrefManager.showFps = it
                            },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = Y91Colors.AccentOn,
                                checkedTrackColor = Y91Colors.Accent,
                            ),
                        )
                    }
                }

                // Export diagnostics zip
                Surface(
                    onClick = {
                        scope.launch {
                            DiagExport.exportAndNotify(context.applicationContext, null)
                        }
                    },
                    shape = RoundedCornerShape(14.dp),
                    color = Y91Colors.Surface,
                    border = BorderStroke(1.dp, Y91Colors.SurfaceBorder),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("진단 파일(zip) 저장", color = Y91Colors.TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                            Text("문서/Y91/Diag 폴더에 로그와 설정 요약만 저장합니다.", color = Y91Colors.TextSecondary, fontSize = 12.sp)
                        }
                        Text("저장", color = Y91Colors.Accent, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    }
                }

                // Collapsible Advanced (original GameNative / Winlator settings)
                Surface(
                    onClick = { showAdvanced = !showAdvanced },
                    shape = RoundedCornerShape(14.dp),
                    color = Y91Colors.SurfaceElevated,
                    border = BorderStroke(1.dp, Y91Colors.SurfaceBorder),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column {
                            Text("고급 설정 (에뮬레이션 · 성능 · 인터페이스 · 정보)", color = Y91Colors.TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                            Text(if (showAdvanced) "눌러서 접기" else "세부 Winlator / 드라이버 설정이 필요할 때만 열어보세요.", color = Y91Colors.TextSecondary, fontSize = 12.sp)
                        }
                        Icon(
                            imageVector = if (showAdvanced) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                            contentDescription = null,
                            tint = Y91Colors.Accent,
                        )
                    }
                }

                if (showAdvanced) {
                    SettingsSection(
                        title = stringResource(R.string.settings_emulation_title),
                        icon = Icons.Default.Gamepad,
                        iconTint = Y91Colors.Accent,
                    ) {
                        SettingsGroupEmulation()
                    }

                    SettingsSection(
                        title = stringResource(R.string.settings_accounts_title),
                        icon = Icons.Default.ManageAccounts,
                        iconTint = Y91Colors.Accent,
                    ) {
                        SettingsGroupAccounts()
                    }

                    SettingsSection(
                        title = stringResource(R.string.settings_performance_title),
                        icon = Icons.Default.Speed,
                        iconTint = Y91Colors.Warning,
                    ) {
                        SettingsGroupPerformance()
                    }

                    SettingsSection(
                        title = stringResource(R.string.settings_interface_title),
                        icon = Icons.Default.Palette,
                        iconTint = Y91Colors.Accent,
                    ) {
                        SettingsGroupInterface(
                            appTheme = appTheme,
                            paletteStyle = paletteStyle,
                            onAppTheme = onAppTheme,
                            onPaletteStyle = onPaletteStyle,
                        )
                    }

                    SettingsSection(
                        title = stringResource(R.string.settings_info_title),
                        icon = Icons.Default.Info,
                        iconTint = Y91Colors.Success,
                    ) {
                        SettingsGroupInfo()
                    }

                    SettingsSection(
                        title = stringResource(R.string.settings_debug_title),
                        icon = Icons.Default.BugReport,
                        iconTint = Y91Colors.Warning,
                    ) {
                        SettingsGroupDebug()
                    }
                }

                Spacer(modifier = Modifier.height(32.dp))
            }
        }
    }
}

@Composable
private fun SettingsHeader(
    onBack: () -> Unit,
    backFocus: FocusRequester,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        BackButton(onClick = onBack, modifier = Modifier.focusRequester(backFocus))

        // Title
        Column {
            Text(
                text = stringResource(R.string.settings_title),
                style = MaterialTheme.typography.headlineSmall.copy(
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.5.sp,
                ),
                color = themedHeaderOrNull()?.contentColor ?: MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = stringResource(R.string.settings_subtitle),
                style = MaterialTheme.typography.bodySmall,
                color = PluviaTheme.colors.textMuted,
            )
        }

        Spacer(modifier = Modifier.weight(1f))

        // Settings icon decoration
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(CircleShape)
                .background(
                    Brush.radialGradient(
                        colors = listOf(
                            PluviaTheme.colors.accentCyan.copy(alpha = 0.2f),
                            Color.Transparent,
                        ),
                    ),
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Default.Settings,
                contentDescription = null,
                tint = PluviaTheme.colors.accentCyan.copy(alpha = 0.6f),
                modifier = Modifier.size(24.dp),
            )
        }
    }
}

@Composable
private fun BackButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()
    // the ring marks focus; a theme focus color also tints the fill and icon
    val focusColor = if (PluviaTheme.spec.focus != null) PluviaTheme.colors.focus else null

    val scale by animateFloatAsState(
        targetValue = if (isFocused) 1.1f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium,
        ),
        label = "backButtonScale",
    )

    Box(
        modifier = modifier
            .scale(scale)
            .size(44.dp)
            .clip(CircleShape)
            .background(
                if (isFocused && focusColor != null) {
                    focusColor.copy(alpha = 0.2f)
                } else {
                    PluviaTheme.colors.surfaceElevated
                },
            )
            .then(
                if (isFocused) {
                    Modifier
                } else {
                    Modifier.border(
                        1.dp,
                        PluviaTheme.colors.borderDefault.copy(alpha = 0.3f),
                        CircleShape,
                    )
                },
            )
            .focusRing(interactionSource, CircleShape, width = 2.dp)
            .selectable(
                selected = isFocused,
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
            contentDescription = stringResource(R.string.back),
            tint = if (isFocused && focusColor != null) focusColor else themedHeaderOrNull()?.contentColor?.scaleAlpha(0.8f) ?: Color.White.copy(alpha = 0.8f),
            modifier = Modifier.size(24.dp),
        )
    }
}

@Composable
private fun SettingsSection(
    title: String,
    icon: ImageVector,
    iconTint: Color,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = PluviaTheme.colors.surfaceElevated,
        tonalElevation = 0.dp,
    ) {
        Column(
            modifier = Modifier.padding(top = 16.dp, bottom = 8.dp),
        ) {
            // Section header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // Icon with glow background
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(iconTint.copy(alpha = 0.15f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = iconTint,
                        modifier = Modifier.size(20.dp),
                    )
                }

                Text(
                    text = PluviaTheme.headingText(title),
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontWeight = PluviaTheme.headingWeight(FontWeight.SemiBold),
                        letterSpacing = 0.3.sp,
                    ),
                    color = PluviaTheme.headingColor(Color.White),
                )
            }

            HorizontalDivider(
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                color = PluviaTheme.colors.borderDefault.copy(alpha = 0.2f),
            )

            // Section content
            content()
        }
    }
}

@Preview(uiMode = Configuration.UI_MODE_NIGHT_YES or Configuration.UI_MODE_TYPE_NORMAL)
@Preview(
    uiMode = Configuration.UI_MODE_NIGHT_YES or Configuration.UI_MODE_TYPE_NORMAL,
    device = "spec:width=1920px,height=1080px,dpi=440,orientation=landscape",
)
@Composable
private fun Preview_SettingsScreen() {
    val isPreview = LocalInspectionMode.current
    if (!isPreview) {
        val context = LocalContext.current
        PrefManager.init(context)
    }
    PluviaTheme {
        SettingsScreenContent(
            appTheme = AppTheme.DAY,
            paletteStyle = PaletteStyle.TonalSpot,
            onAppTheme = { },
            onPaletteStyle = { },
            onBack = { },
        )
    }
}
