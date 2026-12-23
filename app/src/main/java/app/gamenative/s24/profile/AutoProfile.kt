package app.gamenative.s24.profile

import android.content.Context
import app.gamenative.data.GameSource
import app.gamenative.html5.fingerprint.DirectoryRef
import app.gamenative.html5.fingerprint.JavaFileDirectoryRef
import app.gamenative.s24.archive.ArchiveCharsetDetector
import app.gamenative.s24.detect.Detection
import app.gamenative.s24.detect.Engine
import app.gamenative.s24.detect.EngineDetector
import app.gamenative.s24.detect.ExeChoice
import app.gamenative.s24.detect.ExeSelector
import app.gamenative.s24.detect.GameRoot
import app.gamenative.s24.detect.SelfExtractor
import app.gamenative.s24.input.PadLogic
import app.gamenative.s24.input.TouchPresets
import app.gamenative.s24.runner.RunnerKind
import app.gamenative.s24.runner.SmartRunnerRouter
import app.gamenative.s24.session.S24State
import app.gamenative.utils.ContainerUtils
import app.gamenative.utils.CustomGameScanner
import app.gamenative.utils.GameMetadata
import app.gamenative.utils.GameMetadataManager
import com.winlator.container.Container
import java.io.File
import kotlinx.coroutines.CancellationException
import timber.log.Timber

/** 직접 추가한 게임을 처음 실행할 때 엔진을 판별해 설정을 한 번 적용한다. */
object AutoProfile {
    const val EXTRA_PROFILE_VERSION = "s24.profileVersion"
    const val EXTRA_ENGINE = "s24.engine"
    const val EXTRA_EVIDENCE = "s24.evidence"
    const val EXTRA_ROUTE = "s24.route"
    const val EXTRA_RUNNER_REASON = "s24.runnerReason"
    const val ROUTE_WEBVIEW = "WEBVIEW"
    const val ROUTE_EASYRPG = "EASYRPG"
    const val ROUTE_MKXPZ = "MKXPZ"
    const val ROUTE_WINE = "WINE"

    private const val PROFILE_VERSION = "2"
    private const val TAG = "S24AutoProfile"

    sealed interface Result {
        data object NotTarget : Result
        data object AlreadyApplied : Result

        /** [message]는 사용자에게 보여 줄 문구. */
        data class Applied(val message: String) : Result
        data class Failed(val message: String) : Result

        /** 실행 파일 선택을 취소했다. 다음 실행 때 다시 묻는다. */
        data object Cancelled : Result
    }

    /** IO 스레드에서 부른다. [pickExe]는 후보 중 하나를 고르게 하고, 취소하면 null을 돌려준다. */
    suspend fun ensureApplied(
        context: Context,
        appId: String,
        pickExe: suspend (List<String>) -> String?,
    ): Result {
        if (!GameSource.CUSTOM_GAME.matches(appId)) return Result.NotTarget
        val existing = if (ContainerUtils.hasContainer(context, appId)) {
            ContainerUtils.getContainer(context, appId)
        } else {
            null
        }
        val wineRequested = S24State.isWineRequested(context, appId)
        // 이미 적용한 게임은 사용자가 바꾼 설정을 덮어쓰지 않도록 건너뛴다.
        val applied = existing?.getExtra(EXTRA_PROFILE_VERSION).orEmpty().isNotEmpty()
        val gameFolder = CustomGameScanner.getFolderPathFromAppId(appId)?.let(::File)
        // [Y91] Reversibly quarantine Wine-incompatible Windows hook DLLs (e.g. Special K dxgi.dll) before launch.
        val quarantined = gameFolder?.takeIf { it.isDirectory }
            ?.let(HookDllGuard::quarantineIncompatibleHooks)
            .orEmpty()
        val unpacked = applied && gameFolder != null && S24State.pickedExe(context, appId) == null &&
            isUnpackedArchive(existing, gameFolder)
        if (applied && !wineRequested && !unpacked) {
            migrate(context, appId, existing!!, gameFolder)
            runCatching { UnrealTuner.ensureDefaultApplied(context, appId) }
            if (quarantined.isNotEmpty()) {
                val names = quarantined.joinToString(", ") { it.originalName }
                return Result.Applied("Wine 비호환 후크($names)를 자동 비활성화했습니다.")
            }
            return Result.AlreadyApplied
        }

        val folder = gameFolder?.takeIf { it.listFiles() != null }
            ?: return Result.Failed("게임 폴더를 읽을 수 없습니다. 폴더 위치와 저장소 권한을 확인해 주세요. (E-01)")

        // 직접 고른 파일이 있으면 그 파일이 있는 폴더를 게임 폴더로 본다.
        val picked = S24State.pickedExe(context, appId)?.takeIf { File(folder, it).isFile }
        val root = picked?.let { File(folder, it).parentFile } ?: GameRoot.resolve(folder)
        val detection = Engine.fromName(S24State.manualEngine(context, appId))?.let { Detection(it, "직접 지정") }
            ?: EngineDetector.detect(root)
        Timber.tag(TAG).i("engine=%s evidence=%s", detection.engine, detection.evidence)

        return try {
            configure(context, appId, folder, root, detection, existing, picked, wineRequested, pickExe)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.tag(TAG).e(e, "auto profile failed")
            val freeMb = context.filesDir.usableSpace / (1024 * 1024)
            Result.Failed("게임 설정을 만들지 못했습니다. 남은 저장 공간: ${freeMb}MB (E-03)")
        }
    }

    /** 버전 1로 맞춘 RPG 게임에 새 기본값(터치 우선, RGSS는 Box64)만 한 번 옮긴다. 다른 설정은 그대로 둔다. */
    private suspend fun migrate(context: Context, appId: String, container: Container, gameFolder: File?) {
        if (container.getExtra(EXTRA_PROFILE_VERSION) == "1") {
            val engine = Engine.fromName(container.getExtra(EXTRA_ENGINE))
            if (engine != null && !engine.isWeb && PadLogic.usesPad(engine)) {
                val preset = PresetTable.of(engine)
                val data = ContainerUtils.toContainerData(container)
                    .let { if (it.screenSize == "640x480") it.copy(screenSize = preset.screenSize) else it }
                    .copy(emulator = preset.emulator, touchscreenMode = preset.touchscreenMode)
                if (!ContainerUtils.applyToContainerGated(context, appId, data, "s24_auto")) return
            }
            ContainerUtils.getContainer(context, appId).apply {
                putExtra(EXTRA_PROFILE_VERSION, PROFILE_VERSION)
                saveData()
            }
        }
        // [Y91] Upgrade previously OTHER-classified Unreal Engine games to UNREAL preset without clobbering user settings.
        if (container.getExtra(EXTRA_ENGINE) == Engine.OTHER.name && gameFolder != null && gameFolder.isDirectory) {
            val root = GameRoot.resolve(gameFolder)
            val det = EngineDetector.detect(root)
            if (det.engine == Engine.UNREAL) {
                val preset = PresetTable.of(Engine.UNREAL)
                val data = ContainerUtils.toContainerData(container).let { cur ->
                    cur.copy(envVars = PresetTable.mergeEnvVars(cur.envVars, preset.envVars))
                }
                ContainerUtils.applyToContainerGated(context, appId, data, "s24_auto")
                ContainerUtils.getContainer(context, appId).apply {
                    putExtra(EXTRA_ENGINE, Engine.UNREAL.name)
                    putExtra(EXTRA_EVIDENCE, det.evidence)
                    saveData()
                }
                Timber.tag(TAG).i("Upgraded existing container %s to UNREAL (%s)", appId, det.evidence)
            }
        }
    }

    /** 직접 추가한 게임의 실행 파일이 있는 폴더. */
    fun gameDir(container: Container): File? {
        val folder = CustomGameScanner.getFolderPathFromAppId(container.id)?.let(::File) ?: return null
        val exe = container.executablePath.replace('\\', '/')
        return File(folder, exe).parentFile?.takeIf { exe.isNotEmpty() && it.isDirectory } ?: folder
    }

    private suspend fun configure(
        context: Context,
        appId: String,
        folder: File,
        root: File,
        detection: Detection,
        existing: Container?,
        picked: String?,
        wineRequested: Boolean,
        pickExe: suspend (List<String>) -> String?,
    ): Result {
        val engine = detection.engine
        val metadata = GameMetadataManager.read(folder)
        val archiveLanguage = resolveArchiveLanguage(metadata)
        val easyRpgCodepage = resolveArchiveEasyRpgCodepage(metadata)
        val prefix = if (root == folder) "" else "${root.name}/"
        val choice = (picked ?: keepExisting(existing, folder))?.let(ExeChoice::Chosen)
            ?: ExeSelector.select(engine, gameExes(root), JavaFileDirectoryRef(root)).withPrefix(prefix)

        val container by lazy { ContainerUtils.getOrCreateContainer(context, appId) }
        val decision = SmartRunnerRouter.decideFor(context, appId, root, detection)

        if (decision.kind == RunnerKind.WEBVIEW && engine.isWeb && !wineRequested) {
            // WebView는 exe를 쓰지 않으므로 정하지 못해도 묻지 않는다.
            val exe = (choice as? ExeChoice.Chosen)?.path.orEmpty()
            val data = PresetTable.webView(ContainerUtils.toContainerData(container), engine, exe, archiveLanguage)
            if (ContainerUtils.applyToContainerGated(context, appId, data, "s24_auto")) {
                finish(context, appId, detection, ROUTE_WEBVIEW, decision.reason, easyRpgCodepage)
                return Result.Applied(decision.reason)
            }
            Timber.tag(TAG).w("webview route rejected, falling back to wine")
        }

        if (decision.kind.isNativeRpgMaker) {
            // [Y91] EasyRPG / mkxp-z 전용 실행기 경로: Wine 프리셋도 폴백용으로 함께 준비해 둔다.
            val exe = (choice as? ExeChoice.Chosen)?.path.orEmpty()
            val data = PresetTable.wine(ContainerUtils.toContainerData(container), engine, exe, archiveLanguage)
            ContainerUtils.applyToContainerGated(context, appId, data, "s24_auto")
            val route = if (decision.kind == RunnerKind.EASYRPG) ROUTE_EASYRPG else ROUTE_MKXPZ
            finish(context, appId, detection, route, decision.reason, easyRpgCodepage)
            return Result.Applied(decision.reason)
        }

        val exe = when (choice) {
            is ExeChoice.Chosen -> choice.path
            is ExeChoice.NeedsPick -> pickExe(choice.candidates) ?: return Result.Cancelled
            ExeChoice.None -> return Result.Failed(
                "이 폴더에서 실행 파일(.exe)을 찾지 못했습니다. 다른 폴더를 골라 주세요. (E-02)",
            )
        }
        val data = PresetTable.wine(ContainerUtils.toContainerData(container), engine, exe, archiveLanguage)
        if (!ContainerUtils.applyToContainerGated(context, appId, data, "s24_auto")) {
            return Result.Failed("설정을 저장하지 못했습니다. 다시 실행해 주세요. (E-03)")
        }
        finish(context, appId, detection, ROUTE_WINE, decision.reason, easyRpgCodepage)
        if (engine == Engine.UNREAL) {
            runCatching { UnrealTuner.ensureDefaultApplied(context, appId) }
        }
        S24State.clearWineRequest(context, appId)
        if (SelfExtractor.isArchive(File(folder, exe.replace('\\', '/')))) {
            return Result.Applied("압축 풀기 파일입니다. 다 풀리고 창이 닫히면 한 번 더 실행해 주세요. 그때부터 게임이 켜집니다.")
        }
        return Result.Applied(message(engine, detection.needsRtp, root))
    }

    // 중간에 실패하면 다음 실행 때 처음부터 다시 하도록 버전은 맨 끝에 한 번에 저장한다.
    private fun finish(
        context: Context,
        appId: String,
        detection: Detection,
        route: String,
        reason: String = "",
        easyRpgCodepage: String? = null,
    ) {
        val container = ContainerUtils.getContainer(context, appId)
        if (route == ROUTE_WINE) {
            runCatching { TouchPresets.apply(context, container, detection.engine) }
                .onFailure { Timber.tag(TAG).w(it, "touch preset not applied") }
        }
        container.putExtra("fpsLimiterEnabled", true)
        container.putExtra("fpsLimiterTarget", PresetTable.of(detection.engine).fpsCap)
        container.putExtra(EXTRA_ENGINE, detection.engine.name)
        container.putExtra(EXTRA_EVIDENCE, detection.evidence)
        container.putExtra(EXTRA_ROUTE, route)
        if (!easyRpgCodepage.isNullOrEmpty() && container.getExtra("y91.easyrpgEncoding", "").isEmpty()) {
            container.putExtra("y91.easyrpgEncoding", easyRpgCodepage)
        }
        if (reason.isNotEmpty()) container.putExtra(EXTRA_RUNNER_REASON, reason)
        container.putExtra(EXTRA_PROFILE_VERSION, PROFILE_VERSION)
        container.saveData()
    }

    private fun resolveArchiveLanguage(metadata: GameMetadata?): String? {
        if (metadata == null) return null
        metadata.dominantScript?.let { scriptName ->
            runCatching { ArchiveCharsetDetector.ScriptHint.valueOf(scriptName) }.getOrNull()?.wineLanguage?.let { return it }
        }
        metadata.detectedCharset?.let { encName ->
            runCatching { ArchiveCharsetDetector.DetectedEncoding.valueOf(encName) }.getOrNull()?.wineLanguage?.let { return it }
        }
        return null
    }

    private fun resolveArchiveEasyRpgCodepage(metadata: GameMetadata?): String? {
        if (metadata == null) return null
        metadata.dominantScript?.let { scriptName ->
            runCatching { ArchiveCharsetDetector.ScriptHint.valueOf(scriptName) }.getOrNull()?.easyRpgCodepage?.let { return it }
        }
        metadata.detectedCharset?.let { encName ->
            runCatching { ArchiveCharsetDetector.DetectedEncoding.valueOf(encName) }.getOrNull()?.easyRpgCodepage?.let { return it }
        }
        return null
    }

    private fun keepExisting(existing: Container?, folder: File): String? {
        val path = existing?.executablePath?.takeIf { it.isNotEmpty() } ?: return null
        if (ContainerUtils.isAbsoluteWindowsPath(path)) return path
        // 앱이 자동으로 채운 값일 수 있으므로 게임 실행 파일이 아닌 것은 다시 고른다.
        val selectable = ExeSelector.select(Engine.OTHER, listOf(path.replace('\\', '/')), NO_FILES) is ExeChoice.Chosen
        val file = File(folder, path.replace('\\', '/'))
        if (!selectable || !file.isFile) return null
        // 압축 풀기 파일은 게임이 풀려 있으면 버린다.
        return path.takeUnless { SelfExtractor.isArchive(file) && gameExes(GameRoot.resolve(folder)).any { it != path } }
    }

    /** 압축 풀기 파일은 다른 실행 파일이 하나도 없을 때만 후보로 남긴다. */
    internal fun gameExes(root: File): List<String> {
        val all = CustomGameScanner.findAllValidExeFiles(root)
        return all.filterNot { SelfExtractor.isArchive(File(root, it)) }.ifEmpty { all }
    }

    /** 지난번에는 압축 풀기 파일을 실행했고, 이제 진짜 게임이 풀려 있다. */
    private fun isUnpackedArchive(existing: Container?, folder: File): Boolean {
        val path = existing?.executablePath?.replace('\\', '/')?.takeIf { it.isNotEmpty() } ?: return false
        if (!SelfExtractor.isArchive(File(folder, path))) return false
        return gameExes(GameRoot.resolve(folder)).any { it != path && !ExeSelector.isHelper(it) }
    }

    private fun ExeChoice.withPrefix(prefix: String): ExeChoice = when (this) {
        is ExeChoice.Chosen -> ExeChoice.Chosen(prefix + path)
        is ExeChoice.NeedsPick -> ExeChoice.NeedsPick(candidates.map { prefix + it })
        ExeChoice.None -> this
    }

    private fun message(engine: Engine, needsRtp: Boolean, root: File): String = buildString {
        append("${engine.label} 게임으로 인식했습니다.")
        if (needsRtp) append(" 실행이 안 되면 RTP 설치가 필요할 수 있습니다.")
        if (root.list().orEmpty().any { '\uFFFD' in it }) {
            append(" 파일 이름이 깨져 있습니다. 일본어(Shift-JIS)로 압축을 다시 풀어 주세요.")
        }
    }

    private val NO_FILES = object : DirectoryRef {
        override fun exists(relPath: String) = false
        override fun listFiles(relPath: String) = emptyList<String>()
    }
}
