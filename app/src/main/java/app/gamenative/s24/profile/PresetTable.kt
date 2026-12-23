package app.gamenative.s24.profile

import app.gamenative.s24.detect.Engine
import com.winlator.container.Container
import com.winlator.container.ContainerData
import com.winlator.core.DefaultVersion
import com.winlator.core.envvars.EnvVars

/** 엔진별 기본 설정. 여기 없는 값은 베이스 기본값을 그대로 쓴다. */
data class Preset(
    val screenSize: String,
    val dxwrapper: String,
    val language: String,
    val fpsCap: Int,
    val touchscreenMode: Boolean,
    val emulator: String = Container.DEFAULT_EMULATOR,
    val envVars: Map<String, String> = emptyMap(),
    val execArgs: String = "",
)

object PresetTable {
    // 한국어 값은 "korean"이 아니라 "koreana"다. 다르면 로케일이 적용되지 않는다.
    private const val KOREAN = "koreana"
    private const val JAPANESE = "japanese"

    private val RM2K = Preset("640x480", "cnc-ddraw", JAPANESE, fpsCap = 60, touchscreenMode = true)
    // RGSS DLL은 실행 중에 자기 코드를 푸는 보호가 걸려 있다. FEXCore는 이 코드를 잘못 읽어
    // "No access to memory location"으로 멈추고, Box64는 통과한다.
    // 640x480 게임 창에 제목줄을 더한 크기다. 더 크게 잡으면 창을 스스로 키우는 게임에서 그림 옆에 빈자리가 남는다.
    private val RGSS = Preset("648x512", "dxvk", JAPANESE, fpsCap = 60, touchscreenMode = true, emulator = "Box64")
    // [Y91] S24U 19.5:9 default (1560x720) for wide/3D/store games; Wolf uses 1280x720 (4:3/16:9 fixed windows auto-scaled by renderer).
    private val WOLF = Preset("1280x720", "dxvk", JAPANESE, fpsCap = 60, touchscreenMode = true)
    private val UNITY = Preset(
        Container.DEFAULT_SCREEN_SIZE_19_5_9, "dxvk", KOREAN, fpsCap = 30, touchscreenMode = true,
        envVars = mapOf(
            "DXVK_CONFIG" to "dxvk.numCompilerThreads=3",
            "DXVK_STATE_CACHE" to "1",
            "WINE_LARGE_ADDRESS_AWARE" to "1",
        ),
    )
    private val UNREAL = Preset(
        Container.DEFAULT_SCREEN_SIZE_19_5_9, "dxvk", KOREAN, fpsCap = 60, touchscreenMode = true,
        envVars = mapOf(
            "DXVK_CONFIG" to "dxvk.numCompilerThreads=4",
            "DXVK_ASYNC" to "1",
            "DXVK_STATE_CACHE" to "1",
            "WINE_LARGE_ADDRESS_AWARE" to "1",
        ),
        execArgs = "-dx11",
    )
    private val OTHER = Preset(Container.DEFAULT_SCREEN_SIZE_19_5_9, "dxvk", KOREAN, fpsCap = 60, touchscreenMode = true)

    fun of(engine: Engine): Preset = when (engine) {
        Engine.RM2K -> RM2K
        Engine.RGSS1, Engine.RGSS2, Engine.RGSS3 -> RGSS
        Engine.WOLF -> WOLF
        Engine.UNITY -> UNITY
        Engine.UNREAL -> UNREAL
        Engine.OTHER -> OTHER
        // Wine으로 돌릴 때만 쓴다. NW.js는 GPU 합성을 켜면 Wine에서 검은 화면만 나온다.
        Engine.MV, Engine.MZ -> OTHER.copy(language = JAPANESE, execArgs = "--disable-gpu")
    }

    /** 실행 인자를 따로 정하지 않은 게임에 붙일 인자. 이미 등록해 둔 게임도 이것을 쓴다. */
    fun launchArgs(engine: Engine?): String = engine?.let { of(it).execArgs }.orEmpty()

    fun wine(
        base: ContainerData,
        engine: Engine,
        exe: String,
        languageOverride: String? = null,
    ): ContainerData {
        val preset = of(engine)
        val effectiveLanguage = languageOverride?.takeIf { it.isNotBlank() } ?: preset.language
        val utf8Locale = localeForLanguage(effectiveLanguage)
        val envAdditions = preset.envVars + mapOf(
            "LANG" to utf8Locale,
            "LC_ALL" to utf8Locale,
        )
        val fromWeb = base.containerVariant.equals(Container.CONTAINER_VARIANT_HTML5, ignoreCase = true)
        return base.copy(
            // Container.DEFAULT_VARIANT는 기기를 확인하기 전에 굳은 값일 수 있다. arm64ec Wine은 glibc에서 켜지지 않는다.
            containerVariant = if (fromWeb || (base.containerVariant.equals(Container.GLIBC, true) && "arm64ec" in base.wineVersion)) DefaultVersion.VARIANT else base.containerVariant,
            executablePath = exe,
            screenSize = preset.screenSize,
            dxwrapper = preset.dxwrapper,
            language = effectiveLanguage,
            emulator = preset.emulator,
            suspendPolicy = Container.SUSPEND_POLICY_AUTO,
            touchscreenMode = preset.touchscreenMode,
            envVars = mergeEnvVars(base.envVars, envAdditions),
        )
    }

    fun webView(
        base: ContainerData,
        engine: Engine,
        exe: String,
        languageOverride: String? = null,
    ): ContainerData = base.copy(
        containerVariant = Container.CONTAINER_VARIANT_HTML5,
        executablePath = exe,
        language = languageOverride?.takeIf { it.isNotBlank() } ?: of(engine).language,
        suspendPolicy = Container.SUSPEND_POLICY_AUTO,
    )

    private fun localeForLanguage(language: String): String = when (language.lowercase()) {
        "koreana", "korean" -> "ko_KR.UTF-8"
        "japanese" -> "ja_JP.UTF-8"
        "schinese" -> "zh_CN.UTF-8"
        "tchinese" -> "zh_TW.UTF-8"
        else -> "en_US.UTF-8"
    }

    /** 기존 값 뒤에 더한다. 이미 있는 이름은 사용자가 정한 것이므로 건드리지 않는다. */
    fun mergeEnvVars(existing: String, additions: Map<String, String>): String {
        if (additions.isEmpty()) return existing
        val merged = EnvVars(existing)
        additions.forEach { (name, value) -> if (!merged.has(name)) merged.put(name, value) }
        return merged.toString()
    }
}
