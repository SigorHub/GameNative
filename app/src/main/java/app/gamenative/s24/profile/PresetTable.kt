package app.gamenative.s24.profile

import app.gamenative.s24.detect.Engine
import com.winlator.container.Container
import com.winlator.container.ContainerData
import com.winlator.core.envvars.EnvVars

/** 엔진별 기본 설정. 여기 없는 값은 베이스 기본값을 그대로 쓴다. */
data class Preset(
    val screenSize: String,
    val dxwrapper: String,
    val language: String,
    val fpsCap: Int,
    val touchscreenMode: Boolean,
    val envVars: Map<String, String> = emptyMap(),
)

object PresetTable {
    // 한국어 값은 "korean"이 아니라 "koreana"다. 다르면 로케일이 적용되지 않는다.
    private const val KOREAN = "koreana"
    private const val JAPANESE = "japanese"

    private val RM2K = Preset("640x480", "cnc-ddraw", JAPANESE, fpsCap = 60, touchscreenMode = false)
    private val RGSS = Preset("640x480", "dxvk", JAPANESE, fpsCap = 60, touchscreenMode = false)
    // [Y91] S24U 19.5:9 default (1560x720) for wide/3D/store games; Wolf uses 1280x720 (4:3/16:9 fixed windows auto-scaled by renderer).
    private val WOLF = Preset("1280x720", "dxvk", JAPANESE, fpsCap = 60, touchscreenMode = false)
    private val UNITY = Preset(
        Container.DEFAULT_SCREEN_SIZE_19_5_9, "dxvk", KOREAN, fpsCap = 30, touchscreenMode = true,
        envVars = mapOf("DXVK_CONFIG" to "dxvk.numCompilerThreads=3"),
    )
    private val OTHER = Preset(Container.DEFAULT_SCREEN_SIZE_19_5_9, "dxvk", KOREAN, fpsCap = 60, touchscreenMode = true)

    fun of(engine: Engine): Preset = when (engine) {
        Engine.RM2K -> RM2K
        Engine.RGSS1, Engine.RGSS2, Engine.RGSS3 -> RGSS
        Engine.WOLF -> WOLF
        Engine.UNITY -> UNITY
        Engine.OTHER -> OTHER
        // Wine으로 돌릴 때만 쓴다. 언어만 게임에 맞춘다.
        Engine.MV, Engine.MZ -> OTHER.copy(language = JAPANESE)
    }

    fun wine(base: ContainerData, engine: Engine, exe: String): ContainerData {
        val preset = of(engine)
        val fromWeb = base.containerVariant.equals(Container.CONTAINER_VARIANT_HTML5, ignoreCase = true)
        return base.copy(
            containerVariant = if (fromWeb) Container.DEFAULT_VARIANT else base.containerVariant,
            executablePath = exe,
            screenSize = preset.screenSize,
            dxwrapper = preset.dxwrapper,
            language = preset.language,
            emulator = Container.DEFAULT_EMULATOR,
            suspendPolicy = Container.SUSPEND_POLICY_AUTO,
            touchscreenMode = preset.touchscreenMode,
            envVars = mergeEnvVars(base.envVars, preset.envVars),
        )
    }

    fun webView(base: ContainerData, engine: Engine, exe: String): ContainerData = base.copy(
        containerVariant = Container.CONTAINER_VARIANT_HTML5,
        executablePath = exe,
        language = of(engine).language,
        suspendPolicy = Container.SUSPEND_POLICY_AUTO,
    )

    /** 기존 값 뒤에 더한다. 이미 있는 이름은 사용자가 정한 것이므로 건드리지 않는다. */
    fun mergeEnvVars(existing: String, additions: Map<String, String>): String {
        if (additions.isEmpty()) return existing
        val merged = EnvVars(existing)
        additions.forEach { (name, value) -> if (!merged.has(name)) merged.put(name, value) }
        return merged.toString()
    }
}
