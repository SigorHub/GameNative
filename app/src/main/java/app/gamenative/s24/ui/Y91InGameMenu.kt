package app.gamenative.s24.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ExitToApp
import androidx.compose.material.icons.filled.Gamepad
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.gamenative.s24.display.DisplayScaleMode

/**
 * SteamOS-inspired right 30% Quick Access Menu (QAM) for Y91.
 * Surfaces the 5 most frequent in-game controls first (Scale Mode, FPS, Touch Controls,
 * Performance HUD, Keyboard, Exit), with a 1-tap escape hatch to the full upstream QuickMenu
 * for advanced tools (FSR, LSFG, Gamescope, controller editor).
 */
@Composable
fun Y91InGameMenu(
    isVisible: Boolean,
    scaleMode: DisplayScaleMode,
    onScaleModeChange: (DisplayScaleMode) -> Unit,
    showFpsControls: Boolean,
    fpsLimiterEnabled: Boolean,
    fpsTarget: Int,
    onFpsSelect: (Int) -> Unit, // 0 = unlimited
    touchControlsVisible: Boolean,
    onToggleTouchControls: () -> Unit,
    hudEnabled: Boolean,
    onToggleHud: () -> Unit,
    onOpenKeyboard: (() -> Unit)? = null,
    onOpenAdvancedMenu: () -> Unit,
    onExitGame: () -> Unit,
    onDismiss: () -> Unit,
) {
    AnimatedVisibility(
        visible = isVisible,
        enter = fadeIn(),
        exit = fadeOut(),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0x70000000))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDismiss,
                ),
        )
    }

    AnimatedVisibility(
        visible = isVisible,
        enter = slideInHorizontally(initialOffsetX = { it }),
        exit = slideOutHorizontally(targetOffsetX = { it }),
    ) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.CenterEnd) {
            Surface(
                modifier = Modifier
                    .fillMaxHeight()
                    .width(340.dp)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {},
                    ),
                color = Y91Colors.Canvas,
                border = BorderStroke(1.dp, Y91Colors.SurfaceBorder),
                shape = RoundedCornerShape(topStart = 20.dp, bottomStart = 20.dp),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(start = 18.dp, end = 24.dp, top = 16.dp, bottom = 16.dp),
                ) {
                    // Header
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column {
                            Text(
                                text = "Y91 빠른 메뉴",
                                color = Y91Colors.TextPrimary,
                                fontSize = 18.sp,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                text = "화면을 가리지 않고 바로 조절",
                                color = Y91Colors.TextSecondary,
                                fontSize = 12.sp,
                            )
                        }
                        IconButton(onClick = onDismiss, modifier = Modifier.size(48.dp)) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "닫기",
                                tint = Y91Colors.TextSecondary,
                            )
                        }
                    }

                    HorizontalDivider(
                        color = Y91Colors.SurfaceBorder,
                        modifier = Modifier.padding(vertical = 10.dp),
                    )

                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        // 1. Live Display Scale Mode (Fit / Fill / Stretch)
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = "화면 맞춤 (실시간 적용)",
                                color = Y91Colors.TextSecondary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                DisplayScaleMode.entries.forEach { mode ->
                                    val selected = mode == scaleMode
                                    Surface(
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(48.dp)
                                            .clickable { onScaleModeChange(mode) },
                                        shape = RoundedCornerShape(12.dp),
                                        color = if (selected) Y91Colors.Accent else Y91Colors.Surface,
                                        border = BorderStroke(
                                            1.dp,
                                            if (selected) Y91Colors.Accent else Y91Colors.SurfaceBorder,
                                        ),
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Text(
                                                text = mode.labelKo,
                                                color = if (selected) Y91Colors.AccentOn else Y91Colors.TextPrimary,
                                                fontSize = 13.sp,
                                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        // 2. FPS Limiter
                        if (showFpsControls) {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    text = "FPS 제한",
                                    color = Y91Colors.TextSecondary,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                val options = listOf(30 to "30", 40 to "40", 60 to "60", 0 to "무제한")
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    options.forEach { (fps, label) ->
                                        val selected = if (fps == 0) !fpsLimiterEnabled else (fpsLimiterEnabled && fpsTarget == fps)
                                        Surface(
                                            modifier = Modifier
                                                .weight(1f)
                                                .height(48.dp)
                                                .clickable { onFpsSelect(fps) },
                                            shape = RoundedCornerShape(12.dp),
                                            color = if (selected) Y91Colors.AccentDim else Y91Colors.Surface,
                                            border = BorderStroke(
                                                1.dp,
                                                if (selected) Y91Colors.Accent else Y91Colors.SurfaceBorder,
                                            ),
                                        ) {
                                            Box(contentAlignment = Alignment.Center) {
                                                Text(
                                                    text = label,
                                                    color = if (selected) Y91Colors.Accent else Y91Colors.TextPrimary,
                                                    fontSize = 13.sp,
                                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // 3. Quick Toggles
                        QamToggleRow(
                            icon = Icons.Default.Gamepad,
                            title = "터치 버튼",
                            checked = touchControlsVisible,
                            onToggle = onToggleTouchControls,
                        )
                        QamToggleRow(
                            icon = Icons.Default.Speed,
                            title = "성능 HUD (FPS·온도)",
                            checked = hudEnabled,
                            onToggle = onToggleHud,
                        )

                        if (onOpenKeyboard != null) {
                            QamActionRow(
                                icon = Icons.Default.Keyboard,
                                title = "키보드 열기",
                                onClick = {
                                    onDismiss()
                                    onOpenKeyboard()
                                },
                            )
                        }

                        HorizontalDivider(color = Y91Colors.SurfaceBorder)

                        QamActionRow(
                            icon = Icons.Default.Tune,
                            title = "고급 도구 (효과·패드 편집·Gamescope)",
                            onClick = onOpenAdvancedMenu,
                        )
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    // Bottom primary exit button
                    Button(
                        onClick = onExitGame,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Color(0x29F87171),
                            contentColor = Y91Colors.Danger,
                        ),
                        border = BorderStroke(1.dp, Y91Colors.Danger.copy(alpha = 0.55f)),
                    ) {
                        Icon(
                            imageVector = Icons.Default.ExitToApp,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "게임 종료",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun QamToggleRow(
    icon: ImageVector,
    title: String,
    checked: Boolean,
    onToggle: () -> Unit,
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .height(52.dp)
            .clickable(onClick = onToggle),
        shape = RoundedCornerShape(12.dp),
        color = Y91Colors.Surface,
        border = BorderStroke(1.dp, Y91Colors.SurfaceBorder),
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(imageVector = icon, contentDescription = null, tint = Y91Colors.Accent, modifier = Modifier.size(20.dp))
                Text(text = title, color = Y91Colors.TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            }
            Switch(
                checked = checked,
                onCheckedChange = { onToggle() },
                colors = SwitchDefaults.colors(
                    checkedThumbColor = Y91Colors.AccentOn,
                    checkedTrackColor = Y91Colors.Accent,
                    uncheckedThumbColor = Y91Colors.TextSecondary,
                    uncheckedTrackColor = Y91Colors.SurfaceElevated,
                ),
            )
        }
    }
}

@Composable
private fun QamActionRow(
    icon: ImageVector,
    title: String,
    onClick: () -> Unit,
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .height(50.dp)
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(12.dp),
        color = Y91Colors.Surface,
        border = BorderStroke(1.dp, Y91Colors.SurfaceBorder),
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(imageVector = icon, contentDescription = null, tint = Y91Colors.TextSecondary, modifier = Modifier.size(20.dp))
            Text(text = title, color = Y91Colors.TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
        }
    }
}
