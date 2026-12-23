package app.gamenative.s24.runner

import android.app.Activity
import android.content.Context
import android.content.Intent
import app.gamenative.data.GameSource
import app.gamenative.s24.detect.Detection
import app.gamenative.s24.detect.Engine
import app.gamenative.s24.detect.EngineDetector
import app.gamenative.s24.detect.GameRoot
import app.gamenative.s24.display.DisplayAutoConfig
import app.gamenative.s24.display.DisplayScaleMode
import app.gamenative.s24.session.S24State
import app.gamenative.utils.ContainerUtils
import app.gamenative.utils.CustomGameScanner
import java.io.File
import java.util.Locale
import timber.log.Timber

/**
 * Execution runtimes supported by Y91's smart router.
 */
enum class RunnerKind(val id: String, val labelKo: String) {
    EASYRPG("EASYRPG", "EasyRPG 전용 실행기"),
    MKXPZ("MKXPZ", "mkxp-z 전용 실행기"),
    WEBVIEW("WEBVIEW", "WebView 전용 실행기"),
    WINE("WINE", "Wine (윈도우 호환)"),
    ;

    val isNativeRpgMaker: Boolean get() = this == EASYRPG || this == MKXPZ

    companion object {
        fun fromId(id: String?): RunnerKind? = entries.firstOrNull {
            it.id.equals(id, ignoreCase = true)
        }
    }
}

data class RunnerDecision(
    val kind: RunnerKind,
    val detection: Detection,
    val gameRoot: File,
    val reason: String,
    val nativeAvailable: Boolean,
    val hasWin32PluginRisk: Boolean,
)

/**
 * Dynamically analyzes each game folder and selects the optimal execution engine:
 * - RPG Maker 2000 / 2003 -> EasyRPG Player (falls back to Wine on DynRPG / user override / missing lib)
 * - RPG Maker XP / VX / VX Ace -> mkxp-z (falls back to Wine on user override / missing lib)
 * - RPG Maker MV / MZ -> Built-in WebView (falls back to Wine on user override)
 * - Wolf RPG / Unity / Steam / Epic / Other -> Wine
 */
object SmartRunnerRouter {
    private const val TAG = "Y91SmartRouter"

    const val EXTRA_APP_ID = "y91.app_id"
    const val EXTRA_GAME_PATH = "y91.game_path"
    const val EXTRA_GAME_TITLE = "y91.game_title"
    const val EXTRA_ENGINE = "y91.engine"
    const val EXTRA_RGSS_VERSION = "y91.rgss_version"
    const val EXTRA_SCALE_MODE = "y91.scale_mode"
    const val EXTRA_ENCODING = "y91.encoding"

    const val RESULT_FALLBACK_WINE = 9101
    const val RESULT_SCALE_MODE = "y91.result.scale_mode"
    const val RESULT_ENCODING = "y91.result.encoding"

    fun isEasyRpgAvailable(context: Context): Boolean =
        hasNativeLib(context, "libeasyrpg_android.so") && hasNativeLib(context, "libSDL2.so")

    fun isMkxpZAvailable(context: Context): Boolean =
        hasNativeLib(context, "libmkxp-z.so") && hasNativeLib(context, "libSDL2.so")

    private fun hasNativeLib(context: Context, soName: String): Boolean {
        val dir = context.applicationInfo?.nativeLibraryDir ?: return false
        return File(dir, soName).isFile
    }

    /**
     * Resolves the best runner for [appId]. Returns null for Steam/Epic games (always Wine).
     */
    fun decide(context: Context, appId: String): RunnerDecision? {
        if (!GameSource.CUSTOM_GAME.matches(appId)) return null
        val folderPath = CustomGameScanner.getFolderPathFromAppId(appId) ?: return null
        val folder = File(folderPath).takeIf { it.isDirectory } ?: return null
        val root = GameRoot.resolve(folder)

        val detection = Engine.fromName(S24State.manualEngine(context, appId))
            ?.let { Detection(it, "직접 지정") }
            ?: EngineDetector.detect(root)

        return decideFor(context, appId, root, detection)
    }

    fun decideFor(
        context: Context,
        appId: String,
        root: File,
        detection: Detection,
    ): RunnerDecision {
        val engine = detection.engine
        val manualOverride = RunnerKind.fromId(S24State.runnerOverride(context, appId))
        val wineRequested = S24State.isWineRequested(context, appId) || manualOverride == RunnerKind.WINE

        val easyAvailable = isEasyRpgAvailable(context)
        val mkxpAvailable = isMkxpZAvailable(context)

        val dynRpg = engine == Engine.RM2K && hasDynRpg(root)
        val customRgssDlls = (engine == Engine.RGSS1 || engine == Engine.RGSS2 || engine == Engine.RGSS3) &&
            hasSuspiciousRgssWin32Dlls(root)

        if (wineRequested) {
            return RunnerDecision(
                kind = RunnerKind.WINE,
                detection = detection,
                gameRoot = root,
                reason = "사용자 설정으로 Wine 실행기를 사용합니다.",
                nativeAvailable = true,
                hasWin32PluginRisk = dynRpg || customRgssDlls,
            )
        }

        // Respect explicit native runner override when available
        if (manualOverride == RunnerKind.EASYRPG && easyAvailable) {
            return RunnerDecision(RunnerKind.EASYRPG, detection, root, "직접 선택한 EasyRPG 실행기", true, dynRpg)
        }
        if (manualOverride == RunnerKind.MKXPZ && mkxpAvailable) {
            return RunnerDecision(RunnerKind.MKXPZ, detection, root, "직접 선택한 mkxp-z 실행기", true, customRgssDlls)
        }
        if (manualOverride == RunnerKind.WEBVIEW && engine.isWeb) {
            return RunnerDecision(RunnerKind.WEBVIEW, detection, root, "직접 선택한 WebView 실행기", true, false)
        }

        return when (engine) {
            Engine.MZ, Engine.MV -> RunnerDecision(
                kind = RunnerKind.WEBVIEW,
                detection = detection,
                gameRoot = root,
                reason = "${engine.label} — 내장 WebView로 즉시 실행",
                nativeAvailable = true,
                hasWin32PluginRisk = false,
            )

            Engine.RM2K -> when {
                !easyAvailable -> RunnerDecision(
                    kind = RunnerKind.WINE,
                    detection = detection,
                    gameRoot = root,
                    reason = "EasyRPG 라이브러리 미포함 — Wine으로 자동 실행",
                    nativeAvailable = false,
                    hasWin32PluginRisk = dynRpg,
                )
                dynRpg -> RunnerDecision(
                    kind = RunnerKind.WINE,
                    detection = detection,
                    gameRoot = root,
                    reason = "DynRPG 확장 DLL 감지 — 호환성을 위해 Wine으로 자동 실행",
                    nativeAvailable = true,
                    hasWin32PluginRisk = true,
                )
                else -> RunnerDecision(
                    kind = RunnerKind.EASYRPG,
                    detection = detection,
                    gameRoot = root,
                    reason = "RPG Maker 2000/2003 — EasyRPG 전용 실행기로 즉시 실행",
                    nativeAvailable = true,
                    hasWin32PluginRisk = false,
                )
            }

            Engine.RGSS1, Engine.RGSS2, Engine.RGSS3 -> when {
                !mkxpAvailable -> RunnerDecision(
                    kind = RunnerKind.WINE,
                    detection = detection,
                    gameRoot = root,
                    reason = "mkxp-z 라이브러리 미포함 — Wine으로 자동 실행",
                    nativeAvailable = false,
                    hasWin32PluginRisk = customRgssDlls,
                )
                else -> RunnerDecision(
                    kind = RunnerKind.MKXPZ,
                    detection = detection,
                    gameRoot = root,
                    reason = if (customRgssDlls) {
                        "${engine.label} — mkxp-z로 실행 (안 되면 메뉴에서 Wine 전환 가능)"
                    } else {
                        "${engine.label} — mkxp-z 전용 실행기로 즉시 실행"
                    },
                    nativeAvailable = true,
                    hasWin32PluginRisk = customRgssDlls,
                )
            }

            Engine.WOLF, Engine.UNITY, Engine.UNREAL, Engine.OTHER -> RunnerDecision(
                kind = RunnerKind.WINE,
                detection = detection,
                gameRoot = root,
                reason = "${engine.label} — Wine (${engine.label} 최적화 프리셋)",
                nativeAvailable = true,
                hasWin32PluginRisk = false,
            )
        }
    }

    fun buildLaunchIntent(context: Context, appId: String, title: String, decision: RunnerDecision): Intent? {
        val container = if (ContainerUtils.hasContainer(context, appId)) {
            runCatching { ContainerUtils.getContainer(context, appId) }.getOrNull()
        } else {
            null
        }
        val scaleMode = DisplayAutoConfig.getScaleMode(container).id
        val encoding = container?.getExtra("y91.easyrpgEncoding", "auto").orEmpty().ifEmpty { "auto" }

        return when (decision.kind) {
            RunnerKind.EASYRPG -> Intent(context, org.easyrpg.player.player.EasyRpgPlayerActivity::class.java).apply {
                putExtra(EXTRA_APP_ID, appId)
                putExtra(EXTRA_GAME_PATH, decision.gameRoot.absolutePath)
                putExtra(EXTRA_GAME_TITLE, title)
                putExtra(EXTRA_ENGINE, decision.detection.engine.name)
                putExtra(EXTRA_SCALE_MODE, scaleMode)
                putExtra(EXTRA_ENCODING, encoding)
            }

            RunnerKind.MKXPZ -> Intent(context, com.hatkid.mkxpz.MainActivity::class.java).apply {
                putExtra(EXTRA_APP_ID, appId)
                putExtra(EXTRA_GAME_PATH, decision.gameRoot.absolutePath)
                putExtra(EXTRA_GAME_TITLE, title)
                putExtra(EXTRA_ENGINE, decision.detection.engine.name)
                putExtra(
                    EXTRA_RGSS_VERSION,
                    when (decision.detection.engine) {
                        Engine.RGSS1 -> 1
                        Engine.RGSS2 -> 2
                        else -> 3
                    },
                )
                putExtra(EXTRA_SCALE_MODE, scaleMode)
            }

            else -> null
        }
    }

    fun launchIfNative(activity: Activity, appId: String, title: String, decision: RunnerDecision): Boolean {
        val intent = buildLaunchIntent(activity, appId, title, decision) ?: return false
        Timber.tag(TAG).i("Launching %s via %s (%s)", appId, decision.kind, decision.reason)
        activity.startActivity(intent)
        return true
    }

    private fun hasDynRpg(root: File): Boolean {
        val names = root.list().orEmpty().map { it.lowercase(Locale.ROOT) }.toSet()
        return "dynrpg.dll" in names || "dynplugins" in names || "dynloader.dll" in names
    }

    private val STANDARD_RGSS_DLLS = setOf(
        "rgss100j.dll", "rgss102e.dll", "rgss102j.dll", "rgss103j.dll", "rgss104e.dll",
        "rgss200e.dll", "rgss200j.dll", "rgss202e.dll", "rgss202j.dll",
        "rgss300.dll", "rgss301.dll",
        "openal32.dll", "steam_api.dll", "steam_api64.dll",
        "zlib1.dll", "zlib.dll", "ogg.dll", "vorbis.dll", "vorbisfile.dll",
        "d3dx9_43.dll", "xinput1_3.dll", "msvcr100.dll", "msvcp100.dll",
    )

    private fun hasSuspiciousRgssWin32Dlls(root: File): Boolean {
        val dlls = buildList {
            root.listFiles()?.filter { it.isFile && it.name.endsWith(".dll", true) }?.let(::addAll)
            File(root, "System").listFiles()?.filter { it.isFile && it.name.endsWith(".dll", true) }?.let(::addAll)
        }
        return dlls.any { it.name.lowercase(Locale.ROOT) !in STANDARD_RGSS_DLLS }
    }
}
