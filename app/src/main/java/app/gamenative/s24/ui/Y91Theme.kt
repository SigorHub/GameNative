package app.gamenative.s24.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/**
 * Y91 v0.4.0 Design System — Approved Theme A: Obsidian × Ice Blue
 * Benchmarked from SteamOS Gaming Mode, PS5/Portal, Nintendo Switch, Beacon, and ROG Armoury Crate SE.
 *
 * Performance & Ergonomics principles:
 * - Zero real-time blur (no Haze, no Modifier.blur) -> 120Hz smooth scrolling, lower heat/RAM
 * - Single strong accent (#38BDF8) for immediate visual hierarchy
 * - S24 Ultra 19.5:9 safe horizontal padding (44.dp) avoiding punch-hole & edge gestures
 * - Minimum 48.dp touch targets everywhere
 */
object Y91Colors {
    val Canvas = Color(0xFF0B0E14)
    val Surface = Color(0xFF141923)
    val SurfaceElevated = Color(0xFF1C2433)
    val SurfaceBorder = Color(0xFF263245)
    val Accent = Color(0xFF38BDF8)
    val AccentDim = Color(0x2E38BDF8)
    val AccentOn = Color(0xFF06131F)
    val TextPrimary = Color(0xFFF1F5F9)
    val TextSecondary = Color(0xFF94A3B8)
    val TextMuted = Color(0xFF64748B)
    val Success = Color(0xFF34D399)
    val Warning = Color(0xFFFBBF24)
    val Danger = Color(0xFFF87171)
    val ScrimDark = Color(0xE60B0E14)
    val ScrimSoft = Color(0x990B0E14)
}

object Y91Dimens {
    /** S24 Ultra landscape horizontal safe inset (avoids camera punch-hole and edge back gestures). */
    val SafeHorizontal = 40.dp
    val TopBarHeight = 56.dp
    val MinTouchTarget = 48.dp
    val PrimaryButtonHeight = 54.dp
    val CardRadius = 14.dp
    val PillRadius = 24.dp
}
