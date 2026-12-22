package app.gamenative.s24.display

import android.content.Context
import app.gamenative.PluviaApp
import app.gamenative.display.GamescopeScalingMode
import app.gamenative.display.GamescopeSettings
import app.gamenative.ui.util.ScreenEffectsConfig
import app.gamenative.ui.util.loadScreenEffectsConfig
import app.gamenative.ui.util.persistScreenEffectsConfig
import com.winlator.container.Container
import com.winlator.renderer.VulkanRenderer
import timber.log.Timber

/**
 * Y91 unified display scale mode shared across Vulkan, ASurface, GL, Gamescope, WebView,
 * and native RPG Maker runners (EasyRPG / mkxp-z).
 */
enum class DisplayScaleMode(
    val id: String,
    val labelKo: String,
    val vulkanMode: Int,
    val screenEffectScalingMode: Int,
    val gamescopeMode: GamescopeScalingMode,
) {
    FIT(
        id = "fit",
        labelKo = "맞춤",
        vulkanMode = VulkanRenderer.SCALE_FIT,
        screenEffectScalingMode = ScreenEffectsConfig.SCALING_MODE_NONE,
        gamescopeMode = GamescopeScalingMode.FIT,
    ),
    FILL(
        id = "fill",
        labelKo = "꽉 채움",
        vulkanMode = VulkanRenderer.SCALE_FILL,
        screenEffectScalingMode = ScreenEffectsConfig.SCALING_MODE_FILL,
        gamescopeMode = GamescopeScalingMode.FILL,
    ),
    STRETCH(
        id = "stretch",
        labelKo = "늘리기",
        vulkanMode = VulkanRenderer.SCALE_STRETCH,
        screenEffectScalingMode = ScreenEffectsConfig.SCALING_MODE_STRETCH,
        gamescopeMode = GamescopeScalingMode.STRETCH,
    ),
    ;

    fun next(): DisplayScaleMode = when (this) {
        FIT -> FILL
        FILL -> STRETCH
        STRETCH -> FIT
    }

    companion object {
        fun fromId(id: String?): DisplayScaleMode = entries.firstOrNull {
            it.id.equals(id, ignoreCase = true)
        } ?: FIT

        fun fromVulkanMode(mode: Int): DisplayScaleMode = when (mode) {
            VulkanRenderer.SCALE_FILL -> FILL
            VulkanRenderer.SCALE_STRETCH -> STRETCH
            else -> FIT
        }
    }
}

/**
 * Applies S24 Ultra 19.5:9 display defaults to ALL containers (Steam, Epic, Custom)
 * including already-installed games, while strictly preserving any manual user override.
 */
object DisplayAutoConfig {
    private const val TAG = "Y91DisplayAuto"
    const val EXTRA_DISPLAY_VERSION = "s24.displayProfileVersion"
    const val EXTRA_MANUAL_OVERRIDE = "s24.displayManualOverride"
    const val EXTRA_SCALE_MODE = "s24.displayScaleMode"
    private const val CURRENT_VERSION = "2"

    fun getScaleMode(container: Container?): DisplayScaleMode {
        if (container == null) return DisplayScaleMode.FIT
        val stored = container.getExtra(EXTRA_SCALE_MODE, "")
        if (stored.isNotEmpty()) return DisplayScaleMode.fromId(stored)
        // Fall back to existing ScreenEffectsConfig if user already set one
        val fx = loadScreenEffectsConfig(container)
        return when (fx.scalingMode) {
            ScreenEffectsConfig.SCALING_MODE_FILL -> DisplayScaleMode.FILL
            ScreenEffectsConfig.SCALING_MODE_STRETCH -> DisplayScaleMode.STRETCH
            else -> DisplayScaleMode.FIT
        }
    }

    fun setScaleMode(container: Container, mode: DisplayScaleMode) {
        container.putExtra(EXTRA_SCALE_MODE, mode.id)
        val fx = loadScreenEffectsConfig(container).copy(scalingMode = mode.screenEffectScalingMode)
        persistScreenEffectsConfig(container, fx)
        container.putExtra(GamescopeSettings.EXTRA_SCALER, mode.gamescopeMode.id)
        container.saveData()
    }

    fun markScreenSizeManual(container: Container) {
        val current = container.getExtra(EXTRA_MANUAL_OVERRIDE, "")
        val parts = current.split(',').map { it.trim() }.filter { it.isNotEmpty() }.toMutableSet()
        parts.add("screenSize")
        container.putExtra(EXTRA_MANUAL_OVERRIDE, parts.joinToString(","))
    }

    fun isScreenSizeManual(container: Container): Boolean = isManual(container, "screenSize")

    private fun isManual(container: Container, key: String): Boolean =
        container.getExtra(EXTRA_MANUAL_OVERRIDE, "")
            .split(',')
            .any { it.trim().equals(key, ignoreCase = true) }

    /**
     * Ensures every container (Steam, Epic, Custom, already-installed or newly-created)
     * uses S24U 19.5:9 defaults unless the user manually chose another screen size.
     */
    fun ensureApplied(context: Context, appId: String, container: Container) {
        if (container.containerVariant.equals(Container.CONTAINER_VARIANT_HTML5, ignoreCase = true)) {
            return
        }
        val defaultSize = PluviaApp.getDefaultScreenSize()
        val isUltraWide = defaultSize == Container.DEFAULT_SCREEN_SIZE_19_5_9
        val alreadyMigrated = container.getExtra(EXTRA_DISPLAY_VERSION, "") == CURRENT_VERSION

        var changed = false

        if (!alreadyMigrated) {
            // Upgrade stock 16:9 1280x720 default to 19.5:9 1560x720 on S24U / ultra-wide devices,
            // preserving any custom/manual resolution (e.g., 640x480, 1920x1080, 800x600).
            if (isUltraWide && !isScreenSizeManual(container) &&
                container.screenSize.equals(Container.DEFAULT_SCREEN_SIZE_16_9, ignoreCase = true)
            ) {
                Timber.tag(TAG).i("Upgrading %s screenSize 1280x720 -> %s", appId, defaultSize)
                container.screenSize = defaultSize
                changed = true
            }

            // [Y91 v0.4.1] Use X11 VulkanRenderer by default so windowed games (e.g. classic Win32 / 2D)
            // auto-promote to centered/fullscreen 19.5:9 instead of sitting in the top-left of Gamescope,
            // and enable direct touch-to-click mouse mode (no broken wireframe gamepad auto-popup).
            if (!isManual(container, "displayServer")) {
                container.displayServer = Container.DISPLAY_SERVER_X11
                changed = true
            }
            if (!isManual(container, "touchscreenMode")) {
                container.isTouchscreenMode = true
                changed = true
            }

            // Ensure Gamescope output resolution matches device aspect if user later switches to Gamescope
            val currentGsOut = container.getExtra(GamescopeSettings.EXTRA_OUTPUT_RESOLUTION, "")
            if (isUltraWide && currentGsOut.isEmpty() && !isWide195(container.screenSize)) {
                container.putExtra(GamescopeSettings.EXTRA_OUTPUT_RESOLUTION, GamescopeSettings.OUTPUT_RESOLUTION_DEVICE)
                changed = true
            }

            container.putExtra(EXTRA_DISPLAY_VERSION, CURRENT_VERSION)
            changed = true
        }

        if (changed) {
            container.saveData()
        }
    }

    private fun isWide195(screenSize: String): Boolean {
        val w = screenSize.substringBefore('x').toIntOrNull() ?: return false
        val h = screenSize.substringAfter('x').toIntOrNull() ?: return false
        return h > 0 && w * 10 >= h * 20
    }
}
