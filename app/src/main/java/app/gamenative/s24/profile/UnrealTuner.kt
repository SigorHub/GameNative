package app.gamenative.s24.profile

import android.content.Context
import app.gamenative.s24.detect.Engine
import app.gamenative.s24.detect.EngineDetector
import app.gamenative.s24.detect.GameRoot
import app.gamenative.s24.save.SaveBackup
import app.gamenative.utils.ContainerUtils
import app.gamenative.utils.CustomGameScanner
import com.winlator.core.envvars.EnvVars
import com.winlator.fexcore.FEXCorePreset
import java.io.File
import timber.log.Timber

/**
 * 100% offline, on-device Unreal Engine 4/5 GPU & FPS tuner for S24 Ultra (Adreno 750 + Turnip + DXVK).
 *
 * CRITICAL: UE4/UE5 Shipping builds (`*-Win64-Shipping.exe`) IGNORE `Engine.ini [SystemSettings]`!
 * Only `Scalability.ini` (`[ShadowQuality@0]`, `[PostProcessQuality@0]`, `[EffectsQuality@0]`, etc.)
 * + `GameUserSettings.ini` (`[ScalabilityGroups]`, `sg.ResolutionQuality`, `ResolutionSizeX/Y`)
 * are loaded in Shipping builds. Combining `Scalability.ini` with Turnip (`TU_DEBUG=noconform`)
 * and DXVK relaxed barriers cuts Adreno 750 GPU load dramatically (22 FPS -> 45~60 FPS).
 */
object UnrealTuner {
    private const val TAG = "Y91UnrealTuner"
    const val EXTRA_PROFILE = "y91.unrealProfile"
    private const val EXTRA_TUNER_VERSION = "y91.unrealTunerVer"
    private const val CURRENT_TUNER_VERSION = "2"

    enum class Profile(val id: String, val label: String, val desc: String) {
        PERFORMANCE(
            id = "PERFORMANCE",
            label = "최대 프레임 (60 FPS 목표 · 추천)",
            desc = "Scalability.ini 초경량 + 3D 60% 스케일 + 975x450 + Turnip GPU 부스트",
        ),
        BALANCED(
            id = "BALANCED",
            label = "균형 (40~50 FPS)",
            desc = "Scalability.ini 경량 + 3D 75% 스케일 + 1170x540 + Turnip GPU 부스트",
        ),
        QUALITY(
            id = "QUALITY",
            label = "원본 화질",
            desc = "UE4 기본 화질 + 1560x720 (GPU 부하 높음)",
        ),
        ;

        companion object {
            fun fromId(id: String?): Profile? = entries.firstOrNull { it.id.equals(id, ignoreCase = true) }
        }
    }

    fun isUnrealGame(context: Context, appId: String): Boolean {
        val container = if (ContainerUtils.hasContainer(context, appId)) {
            runCatching { ContainerUtils.getContainer(context, appId) }.getOrNull()
        } else {
            null
        }
        if (container?.getExtra(AutoProfile.EXTRA_ENGINE) == Engine.UNREAL.name) return true
        val folder = CustomGameScanner.getFolderPathFromAppId(appId)?.let(::File)?.takeIf { it.isDirectory }
            ?: return false
        return EngineDetector.detect(GameRoot.resolve(folder)).engine == Engine.UNREAL
    }

    fun currentProfile(context: Context, appId: String): Profile? {
        if (!ContainerUtils.hasContainer(context, appId)) return null
        val container = runCatching { ContainerUtils.getContainer(context, appId) }.getOrNull() ?: return null
        return Profile.fromId(container.getExtra(EXTRA_PROFILE))
    }

    /** Applies [Profile.BALANCED] (or upgrades v1 -> v2 with Scalability.ini + Turnip boost) before launch. */
    suspend fun ensureDefaultApplied(context: Context, appId: String): Boolean {
        if (!isUnrealGame(context, appId)) return false
        val container = if (ContainerUtils.hasContainer(context, appId)) {
            runCatching { ContainerUtils.getContainer(context, appId) }.getOrNull()
        } else {
            null
        }
        val currentVer = container?.getExtra(EXTRA_TUNER_VERSION).orEmpty()
        val existingProfile = Profile.fromId(container?.getExtra(EXTRA_PROFILE))
        if (existingProfile != null && currentVer == CURRENT_TUNER_VERSION) return false
        return apply(context, appId, existingProfile ?: Profile.BALANCED, adjustContainer = true)
    }

    suspend fun apply(
        context: Context,
        appId: String,
        profile: Profile,
        adjustContainer: Boolean = true,
    ): Boolean {
        val folder = CustomGameScanner.getFolderPathFromAppId(appId)?.let(::File)?.takeIf { it.isDirectory }
            ?: return false
        val root = GameRoot.resolve(folder)
        val projectName = SaveBackup.detectUnrealProjectName(root)
        val container = ContainerUtils.getOrCreateContainer(context, appId)

        val configDirs = buildList {
            add(File(container.rootDir, ".wine/drive_c/users/xuser/AppData/Local/$projectName/Saved/Config/WindowsNoEditor"))
            if (File(root, projectName).isDirectory) {
                add(File(root, "$projectName/Saved/Config/WindowsNoEditor"))
            }
        }

        val (resW, resH) = when (profile) {
            Profile.PERFORMANCE -> 975 to 450
            Profile.BALANCED -> 1170 to 540
            Profile.QUALITY -> 1560 to 720
        }

        for (dir in configDirs) {
            writeConfigFiles(dir, profile, resW, resH)
        }

        if (adjustContainer) {
            val targetScreen = "${resW}x${resH}"
            val data = ContainerUtils.toContainerData(container).let { cur ->
                val env = EnvVars(cur.envVars)
                env.put("DXVK_ASYNC", "1")
                env.put("DXVK_GPLASYNCCACHE", "1")
                env.put("DXVK_STATE_CACHE", "1")
                env.put("WINE_LARGE_ADDRESS_AWARE", "1")
                env.put(
                    "DXVK_CONFIG",
                    "dxvk.numCompilerThreads=4;dxvk.enableAsync=true;d3d11.relaxedBarriers=True;d3d11.invariantPosition=False",
                )
                env.put("TU_DEBUG", "noconform")
                env.put("MESA_VK_WSI_PRESENT_MODE", "immediate")
                cur.copy(
                    screenSize = targetScreen,
                    fexcorePreset = FEXCorePreset.PERFORMANCE,
                    envVars = env.toString(),
                )
            }
            ContainerUtils.applyToContainerGated(context, appId, data, "s24_unreal_tuner")
        }

        ContainerUtils.getContainer(context, appId).apply {
            putExtra(EXTRA_PROFILE, profile.id)
            putExtra(EXTRA_TUNER_VERSION, CURRENT_TUNER_VERSION)
            if (adjustContainer) {
                putExtra("fpsLimiterEnabled", true)
                putExtra("fpsLimiterTarget", 60)
            }
            saveData()
        }
        Timber.tag(TAG).i("Applied Unreal v%s profile %s (%dx%d) for %s (project=%s)", CURRENT_TUNER_VERSION, profile.id, resW, resH, appId, projectName)
        return true
    }

    internal fun writeConfigFiles(
        configDir: File,
        profile: Profile,
        resW: Int = 1170,
        resH: Int = 540,
    ) {
        configDir.mkdirs()
        val gusFile = File(configDir, "GameUserSettings.ini")
        val scalabilityFile = File(configDir, "Scalability.ini")

        when (profile) {
            Profile.PERFORMANCE -> {
                upsertIniSections(
                    gusFile,
                    mapOf(
                        "ScalabilityGroups" to linkedMapOf(
                            "sg.ResolutionQuality" to "60.000000",
                            "sg.ViewDistanceQuality" to "0",
                            "sg.AntiAliasingQuality" to "0",
                            "sg.ShadowQuality" to "0",
                            "sg.PostProcessQuality" to "0",
                            "sg.TextureQuality" to "1",
                            "sg.EffectsQuality" to "0",
                            "sg.FoliageQuality" to "0",
                            "sg.ShadingQuality" to "0",
                        ),
                        "/Script/Engine.GameUserSettings" to linkedMapOf(
                            "bUseVSync" to "False",
                            "bUseDynamicResolution" to "False",
                            "ResolutionSizeX" to resW.toString(),
                            "ResolutionSizeY" to resH.toString(),
                            "LastUserConfirmedResolutionSizeX" to resW.toString(),
                            "LastUserConfirmedResolutionSizeY" to resH.toString(),
                            "DesiredScreenWidth" to resW.toString(),
                            "DesiredScreenHeight" to resH.toString(),
                            "FullscreenMode" to "1",
                            "LastConfirmedFullscreenMode" to "1",
                            "PreferredFullscreenMode" to "1",
                            "FrameRateLimit" to "60.000000",
                        ),
                    ),
                )
                // UE4 Shipping ALWAYS reads Scalability.ini for active sg.*Quality levels!
                scalabilityFile.writeText(
                    """
                    [AntiAliasingQuality@0]
                    r.PostProcessAAQuality=0

                    [ViewDistanceQuality@0]
                    r.SkeletalMeshLODBias=1
                    r.ViewDistanceScale=0.5

                    [ShadowQuality@0]
                    r.LightFunctionQuality=0
                    r.ShadowQuality=0
                    r.Shadow.CSM.MaxCascades=1
                    r.Shadow.MaxResolution=256
                    r.Shadow.RadiusThreshold=0.06
                    r.Shadow.DistanceScale=0.4
                    r.Shadow.CSM.TransitionScale=0
                    r.DistanceFieldShadowing=0
                    r.DistanceFieldAO=0
                    r.CapsuleShadows=0

                    [PostProcessQuality@0]
                    r.MotionBlurQuality=0
                    r.AmbientOcclusionMipLevelFactor=1.0
                    r.AmbientOcclusionMaxQuality=0
                    r.AmbientOcclusionLevels=0
                    r.DepthOfFieldQuality=0
                    r.RenderTargetPoolMin=256
                    r.LensFlareQuality=0
                    r.SceneColorFringeQuality=0
                    r.EyeAdaptationQuality=0
                    r.BloomQuality=0
                    r.FastBlurThreshold=0
                    r.Upscale.Quality=1
                    r.Tonemapper.GrainQuantization=0
                    r.LightShaftQuality=0
                    r.Filter.SizeScale=0.5
                    r.Tonemapper.Quality=0
                    r.SSR.Quality=0
                    r.SSS.Scale=0
                    r.SSS.SampleSet=0

                    [EffectsQuality@0]
                    r.TranslucencyLightingVolumeDim=24
                    r.RefractionQuality=0
                    r.SSR.Quality=0
                    r.SceneColorFormat=3
                    r.DetailMode=0
                    r.TranslucencyVolumeBlur=0
                    r.MaterialQualityLevel=0
                    r.VolumetricFog=0
                    r.EmitterSpawnRateScale=0.25

                    [FoliageQuality@0]
                    foliage.DensityScale=0.2
                    grass.DensityScale=0.2

                    [ShadingQuality@0]
                    r.HairStrands.SkyLighting.SampleCount=4
                    r.AnisotropicMaterials=0
                    """.trimIndent().replace("\n", "\r\n") + "\r\n",
                )
            }

            Profile.BALANCED -> {
                upsertIniSections(
                    gusFile,
                    mapOf(
                        "ScalabilityGroups" to linkedMapOf(
                            "sg.ResolutionQuality" to "75.000000",
                            "sg.ViewDistanceQuality" to "1",
                            "sg.AntiAliasingQuality" to "1",
                            "sg.ShadowQuality" to "1",
                            "sg.PostProcessQuality" to "1",
                            "sg.TextureQuality" to "2",
                            "sg.EffectsQuality" to "1",
                            "sg.FoliageQuality" to "1",
                            "sg.ShadingQuality" to "1",
                        ),
                        "/Script/Engine.GameUserSettings" to linkedMapOf(
                            "bUseVSync" to "False",
                            "bUseDynamicResolution" to "False",
                            "ResolutionSizeX" to resW.toString(),
                            "ResolutionSizeY" to resH.toString(),
                            "LastUserConfirmedResolutionSizeX" to resW.toString(),
                            "LastUserConfirmedResolutionSizeY" to resH.toString(),
                            "DesiredScreenWidth" to resW.toString(),
                            "DesiredScreenHeight" to resH.toString(),
                            "FullscreenMode" to "1",
                            "LastConfirmedFullscreenMode" to "1",
                            "PreferredFullscreenMode" to "1",
                            "FrameRateLimit" to "60.000000",
                        ),
                    ),
                )
                scalabilityFile.writeText(
                    """
                    [AntiAliasingQuality@1]
                    r.PostProcessAAQuality=2

                    [ShadowQuality@1]
                    r.LightFunctionQuality=0
                    r.ShadowQuality=2
                    r.Shadow.CSM.MaxCascades=1
                    r.Shadow.MaxResolution=512
                    r.Shadow.DistanceScale=0.6
                    r.DistanceFieldShadowing=0
                    r.DistanceFieldAO=0

                    [PostProcessQuality@1]
                    r.MotionBlurQuality=0
                    r.AmbientOcclusionLevels=0
                    r.DepthOfFieldQuality=0
                    r.LensFlareQuality=0
                    r.BloomQuality=1
                    r.LightShaftQuality=0
                    r.SSR.Quality=0
                    r.SSS.Scale=0

                    [EffectsQuality@1]
                    r.RefractionQuality=0
                    r.SSR.Quality=0
                    r.SceneColorFormat=3
                    r.TranslucencyVolumeBlur=0
                    r.VolumetricFog=0
                    r.EmitterSpawnRateScale=0.5

                    [FoliageQuality@1]
                    foliage.DensityScale=0.4
                    grass.DensityScale=0.4
                    """.trimIndent().replace("\n", "\r\n") + "\r\n",
                )
            }

            Profile.QUALITY -> {
                upsertIniSections(
                    gusFile,
                    mapOf(
                        "ScalabilityGroups" to linkedMapOf(
                            "sg.ResolutionQuality" to "100.000000",
                            "sg.ViewDistanceQuality" to "3",
                            "sg.AntiAliasingQuality" to "3",
                            "sg.ShadowQuality" to "3",
                            "sg.PostProcessQuality" to "3",
                            "sg.TextureQuality" to "3",
                            "sg.EffectsQuality" to "3",
                            "sg.FoliageQuality" to "3",
                            "sg.ShadingQuality" to "3",
                        ),
                        "/Script/Engine.GameUserSettings" to linkedMapOf(
                            "ResolutionSizeX" to resW.toString(),
                            "ResolutionSizeY" to resH.toString(),
                            "LastUserConfirmedResolutionSizeX" to resW.toString(),
                            "LastUserConfirmedResolutionSizeY" to resH.toString(),
                            "DesiredScreenWidth" to resW.toString(),
                            "DesiredScreenHeight" to resH.toString(),
                        ),
                    ),
                )
                scalabilityFile.delete()
            }
        }
    }

    internal fun upsertIniSections(file: File, updates: Map<String, Map<String, String>>) {
        val existingLines = if (file.isFile) file.readLines() else emptyList()
        val result = mutableListOf<String>()
        val handledSections = mutableSetOf<String>()
        var currentSection: String? = null
        var pendingKeys: MutableMap<String, String>? = null

        fun flushPending() {
            pendingKeys?.forEach { (k, v) -> result += "$k=$v" }
            pendingKeys = null
        }

        for (line in existingLines) {
            val trimmed = line.trim()
            if (trimmed.startsWith("[") && trimmed.endsWith("]")) {
                flushPending()
                currentSection = trimmed.substring(1, trimmed.length - 1).trim()
                val matchKey = updates.keys.firstOrNull { it.equals(currentSection, ignoreCase = true) }
                if (matchKey != null) {
                    handledSections += matchKey
                    pendingKeys = updates.getValue(matchKey).toMutableMap()
                }
                result += line
                continue
            }
            val eq = line.indexOf('=')
            val map = pendingKeys
            if (map != null && eq > 0 && !trimmed.startsWith(";") && !trimmed.startsWith("#")) {
                val key = line.substring(0, eq).trim()
                val matchKey = map.keys.firstOrNull { it.equals(key, ignoreCase = true) }
                if (matchKey != null) {
                    result += "$matchKey=${map.remove(matchKey)}"
                    continue
                }
            }
            result += line
        }
        flushPending()

        for ((section, entries) in updates) {
            if (section in handledSections) continue
            if (result.isNotEmpty() && result.last().isNotBlank()) result += ""
            result += "[$section]"
            entries.forEach { (k, v) -> result += "$k=$v" }
        }
        file.writeText(result.joinToString("\r\n") + "\r\n")
    }
}
