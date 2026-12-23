package app.gamenative.s24.archive

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import androidx.documentfile.provider.DocumentFile
import app.gamenative.PrefManager
import app.gamenative.data.GameSource
import app.gamenative.s24.detect.Detection
import app.gamenative.s24.detect.Engine
import app.gamenative.s24.detect.EngineDetector
import app.gamenative.s24.detect.GameRoot
import app.gamenative.s24.detect.LaunchTarget
import app.gamenative.s24.detect.LaunchTargets
import app.gamenative.s24.profile.HookDllGuard
import app.gamenative.s24.runner.RunnerKind
import app.gamenative.s24.runner.SmartRunnerRouter
import app.gamenative.utils.ContainerUtils
import app.gamenative.utils.CustomGameScanner
import app.gamenative.utils.GameMetadataManager
import java.io.File
import java.io.IOException
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import timber.log.Timber
import kotlin.coroutines.coroutineContext

data class ArchiveInstallProgress(
    val fraction: Float, // 0f..1f
    val stage: String,
    val detail: String = "",
    val extractedBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val detectedEncodingLabel: String? = null,
)

data class ArchiveInstallResult(
    val appId: String,
    val installDir: File,
    val displayTitle: String,
    val format: ArchiveFormat,
    val encodingResult: ArchiveCharsetDetector.DetectionResult,
    val detection: Detection,
    val runnerKind: RunnerKind,
    val runnerReason: String,
    val installedBytes: Long,
    val launchTargets: List<LaunchTarget>,
    val originalsDeleted: Boolean,
)

/**
 * End-to-end Y91 Archive-First Game Installer:
 * 1. Streams selected archive (or split archive parts) directly into fast internal storage
 *    (`CustomGameScanner.importRootPath`, bypassing MediaProvider FUSE issues under Wine/Unity).
 * 2. Auto-detects filename charset (CP949 / MS932 / GB18030 / UTF-8) and writes strictly UTF-8 NFC.
 * 3. Uses an ASCII-safe install directory name (`y91_<slug>_<hash>`) while preserving the real
 *    UTF-8 Korean/Japanese game title in `.gamenative` metadata so Wine/Box64/mkxp-z/EasyRPG
 *    never fail on non-ASCII mount paths.
 * 4. Flattens redundant nested wrapper folders (up to 3 levels) while protecting engine folders.
 * 5. Detects engine & optimal runner, records locale hints, optionally removes source archive,
 *    and supports 1-tap clean uninstall while keeping saved backups in `Documents/Y91/Backups`.
 */
object GameArchiveInstaller {
    private const val TAG = "Y91ArchiveInstall"
    private const val MAX_FLATTEN_DEPTH = 3

    private val PROTECTED_ENGINE_DIRS = setOf(
        "www",
        "data",
        "js",
        "audio",
        "graphics",
        "fonts",
        "movies",
        "img",
        "engine",
        "binaries",
        "renpy",
        "game",
        "save",
        "saves",
        "plugins",
        "mono",
        "monobleedingedge",
        "il2cpp_data",
    )

    suspend fun installFromUris(
        context: Context,
        uris: List<Uri>,
        password: String? = null,
        deleteOriginals: Boolean = false,
        forcedEncoding: ArchiveCharsetDetector.DetectedEncoding? = null,
        onProgress: (ArchiveInstallProgress) -> Unit = {},
    ): ArchiveInstallResult = withContext(Dispatchers.IO) {
        require(uris.isNotEmpty()) { "설치할 압축파일을 선택해 주세요." }

        val resolved = uris.map { uri ->
            val (name, size) = queryUriNameAndSize(context, uri)
            Triple(uri, name, size)
        }
        val sortedNames = ArchiveFormat.sortSplitVolumes(resolved.map { it.second })
        val sorted = sortedNames.map { targetName -> resolved.first { it.second == targetName } }

        val source = UriArchiveSource(
            context = context,
            volumes = sorted.map { it.first to it.second },
            sizes = sorted.map { it.third },
        )

        val importRoot = File(CustomGameScanner.importRootPath).apply { mkdirs() }
        val installed = installCore(
            source = source,
            importRoot = importRoot,
            password = password,
            forcedEncoding = forcedEncoding,
            onProgress = onProgress,
        )

        // Register cleanly in CustomGameScanner & write Y91 metadata
        onProgress(
            ArchiveInstallProgress(
                fraction = 0.94f,
                stage = "라이브러리 등록 및 실행기 최적화 중...",
                detail = installed.displayTitle,
                extractedBytes = installed.installedBytes,
                totalBytes = installed.installedBytes,
                detectedEncodingLabel = installed.encodingResult.encoding.labelKo,
            ),
        )

        CustomGameScanner.invalidateCache()
        val libraryItem = CustomGameScanner.createLibraryItemFromFolder(installed.installDir.absolutePath)
            ?: throw IOException("설치된 게임을 라이브러리에 등록하지 못했습니다.")

        GameMetadataManager.update(
            folder = installed.installDir,
            displayName = installed.displayTitle,
            detectedCharset = installed.encodingResult.encoding.name,
            dominantScript = installed.encodingResult.dominantScript.name,
            archiveFormat = installed.format.id,
            sourceArchiveName = source.primaryFileName,
            installedSizeBytes = installed.installedBytes,
            managedByArchive = true,
        )

        CustomGameScanner.invalidateCache()
        CustomGameScanner.invalidateScanCache()

        val root = GameRoot.resolve(installed.installDir)
        val detection = EngineDetector.detect(root)
        val decision = SmartRunnerRouter.decideFor(context, libraryItem.appId, root, detection)
        val targets = LaunchTargets.list(installed.installDir)

        var deletedAllOriginals = false
        if (deleteOriginals) {
            onProgress(
                ArchiveInstallProgress(
                    fraction = 0.98f,
                    stage = "원본 압축파일 정리 중...",
                    detail = source.primaryFileName,
                    extractedBytes = installed.installedBytes,
                    totalBytes = installed.installedBytes,
                    detectedEncodingLabel = installed.encodingResult.encoding.labelKo,
                ),
            )
            deletedAllOriginals = sorted.all { (uri, _, _) -> tryDeleteSourceUri(context, uri) }
        }

        onProgress(
            ArchiveInstallProgress(
                fraction = 1f,
                stage = "설치 완료!",
                detail = "${installed.displayTitle} (${detection.engine.label})",
                extractedBytes = installed.installedBytes,
                totalBytes = installed.installedBytes,
                detectedEncodingLabel = installed.encodingResult.encoding.labelKo,
            ),
        )

        ArchiveInstallResult(
            appId = libraryItem.appId,
            installDir = installed.installDir,
            displayTitle = installed.displayTitle,
            format = installed.format,
            encodingResult = installed.encodingResult,
            detection = detection,
            runnerKind = decision.kind,
            runnerReason = decision.reason,
            installedBytes = installed.installedBytes,
            launchTargets = targets,
            originalsDeleted = deletedAllOriginals,
        )
    }

    /**
     * Pure-file install helper used for direct local file installs AND desktop JVM unit testing.
     */
    internal data class CoreInstallOutcome(
        val installDir: File,
        val displayTitle: String,
        val format: ArchiveFormat,
        val encodingResult: ArchiveCharsetDetector.DetectionResult,
        val installedBytes: Long,
    )

    internal suspend fun installCore(
        source: ArchiveSource,
        importRoot: File,
        password: String? = null,
        forcedEncoding: ArchiveCharsetDetector.DetectedEncoding? = null,
        onProgress: (ArchiveInstallProgress) -> Unit = {},
    ): CoreInstallOutcome {
        coroutineContext.ensureActive()
        if (!importRoot.exists() && !importRoot.mkdirs()) {
            throw IOException("게임 설치 루트 폴더를 만들 수 없습니다: ${importRoot.absolutePath}")
        }

        val initialTitle = ArchivePathNormalizer.deriveDisplayTitle(source.primaryFileName)
        val safeDirName = ArchivePathNormalizer.buildSafeInstallDirName(initialTitle)
        val stagingDir = File(importRoot, ".staging_$safeDirName")
        val finalDir = uniqueTargetDir(importRoot, safeDirName)

        if (stagingDir.exists()) stagingDir.deleteRecursively()
        if (!stagingDir.mkdirs()) {
            throw IOException("임시 설치 폴더를 만들 수 없습니다.")
        }

        try {
            val summary = GameArchiveExtractor.extract(
                source = source,
                destination = stagingDir,
                password = password,
                forcedEncoding = forcedEncoding,
            ) { ep ->
                onProgress(
                    ArchiveInstallProgress(
                        fraction = (0.04f + ep.fraction * 0.82f).coerceIn(0.04f, 0.86f),
                        stage = ep.stage,
                        detail = ep.currentFile,
                        extractedBytes = ep.extractedBytes,
                        totalBytes = ep.totalBytes,
                        detectedEncodingLabel = ep.detectedEncoding?.labelKo,
                    ),
                )
            }

            coroutineContext.ensureActive()
            onProgress(
                ArchiveInstallProgress(
                    fraction = 0.89f,
                    stage = "폴더 구조 정리 및 UTF-8 확인 중...",
                    detail = initialTitle,
                    extractedBytes = summary.extractedBytes,
                    totalBytes = summary.extractedBytes,
                    detectedEncodingLabel = summary.encodingResult.encoding.labelKo,
                ),
            )

            // Flatten redundant single-folder wrappers (e.g. Game.zip -> Game/Game/Game.exe)
            val unwrappedName = flattenRedundantWrappers(stagingDir)
            val finalTitle = chooseDisplayTitle(initialTitle, unwrappedName)

            if (!stagingDir.renameTo(finalDir)) {
                stagingDir.copyRecursively(finalDir, overwrite = true)
                stagingDir.deleteRecursively()
            }

            HookDllGuard.quarantineIncompatibleHooks(finalDir)

            Timber.tag(TAG).i(
                "Installed archive '%s' -> %s (format=%s, charset=%s, bytes=%d)",
                finalTitle, finalDir.name, summary.format.id, summary.encodingResult.encoding.name, summary.extractedBytes,
            )

            return CoreInstallOutcome(
                installDir = finalDir,
                displayTitle = finalTitle,
                format = summary.format,
                encodingResult = summary.encodingResult,
                installedBytes = summary.extractedBytes,
            )
        } catch (e: CancellationException) {
            stagingDir.deleteRecursively()
            throw e
        } catch (e: Exception) {
            stagingDir.deleteRecursively()
            throw e
        }
    }

    /**
     * Unwraps redundant outer single-directory wrappers (up to 3 levels) while strictly preserving
     * engine-owned folders (`www`, `Data`, `*_Data`, `Engine`, `Audio`, `Graphics`, etc.).
     * Returns the outermost unwrapped folder's UTF-8 name (useful when the archive had a generic filename).
     */
    internal fun flattenRedundantWrappers(dir: File): String? {
        var firstWrapperName: String? = null
        repeat(MAX_FLATTEN_DEPTH) {
            val entries = dir.listFiles()?.filterNot { it.name.startsWith(".") }.orEmpty()
            if (entries.size != 1) return firstWrapperName
            val only = entries.first()
            if (!only.isDirectory) return firstWrapperName
            if (isProtectedEngineDir(only.name)) return firstWrapperName

            // Don't flatten if the directory itself already looks like an engine marker parent we must keep
            val innerChildren = only.listFiles().orEmpty()
            if (innerChildren.isEmpty()) return firstWrapperName

            if (firstWrapperName == null) firstWrapperName = only.name

            // Promote all children up one level using a temp rename if a child has the same name as `only`
            val holdingDir = File(dir, ".unwrap_tmp_${System.nanoTime()}")
            if (!only.renameTo(holdingDir)) return firstWrapperName
            val moved = holdingDir.listFiles().orEmpty()
            for (child in moved) {
                val target = File(dir, child.name)
                if (!child.renameTo(target)) {
                    child.copyRecursively(target, overwrite = true)
                    child.deleteRecursively()
                }
            }
            holdingDir.deleteRecursively()
        }
        return firstWrapperName
    }

    /**
     * Cleanly uninstalls a custom game (container + managed install folder), leaving
     * `Documents/Y91/Backups` saves completely untouched.
     */
    suspend fun uninstallCustomGame(context: Context, appId: String): Boolean {
        return try {
            withContext(Dispatchers.Main) {
                if (ContainerUtils.hasContainer(context, appId)) {
                    ContainerUtils.deleteContainer(context, appId)
                }
            }
            withContext(Dispatchers.IO) {
                val folderPath = CustomGameScanner.getFolderPathFromAppId(appId)
                if (folderPath != null) {
                    val folder = File(folderPath)
                    val managed = CustomGameScanner.isManagedFolder(folderPath) ||
                        GameMetadataManager.read(folder)?.managedByArchive == true
                    if (managed && folder.exists()) {
                        folder.deleteRecursively()
                    }
                    val manual = PrefManager.customGameManualFolders.toMutableSet()
                    if (manual.remove(folderPath)) {
                        PrefManager.customGameManualFolders = manual
                    }
                }
                CustomGameScanner.invalidateCache()
                CustomGameScanner.invalidateScanCache()
            }
            true
        } catch (e: Exception) {
            Timber.tag(TAG).e(e, "Failed to uninstall custom game %s", appId)
            false
        }
    }

    private fun isProtectedEngineDir(name: String): Boolean {
        val lower = name.lowercase(Locale.ROOT)
        return lower in PROTECTED_ENGINE_DIRS || lower.endsWith("_data")
    }

    private fun chooseDisplayTitle(archiveTitle: String, wrapperName: String?): String {
        val cleanWrapper = wrapperName?.trim()?.takeIf { it.isNotEmpty() } ?: return archiveTitle
        val genericArchiveNames = setOf("game", "download", "archive", "file", "new", "data", "설치된 게임")
        return if (archiveTitle.lowercase(Locale.ROOT) in genericArchiveNames) {
            cleanWrapper
        } else {
            archiveTitle
        }
    }

    private fun uniqueTargetDir(root: File, baseName: String): File {
        var candidate = File(root, baseName)
        var n = 2
        while (candidate.exists()) {
            candidate = File(root, "${baseName}_$n")
            n++
        }
        return candidate
    }

    private fun queryUriNameAndSize(context: Context, uri: Uri): Pair<String, Long> {
        var name: String? = null
        var size = 0L
        runCatching {
            context.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                null,
                null,
                null,
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (nameIdx >= 0) name = cursor.getString(nameIdx)
                    if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) size = cursor.getLong(sizeIdx)
                }
            }
        }
        if (name.isNullOrBlank()) {
            name = DocumentFile.fromSingleUri(context, uri)?.name
                ?: uri.lastPathSegment?.substringAfterLast('/')
                ?: "game.zip"
        }
        if (size <= 0L) {
            size = runCatching {
                context.contentResolver.openFileDescriptor(uri, "r")?.use { it.statSize } ?: 0L
            }.getOrDefault(0L)
        }
        return name!! to size.coerceAtLeast(0L)
    }

    private fun tryDeleteSourceUri(context: Context, uri: Uri): Boolean = runCatching {
        DocumentsContract.deleteDocument(context.contentResolver, uri) ||
            (DocumentFile.fromSingleUri(context, uri)?.delete() == true)
    }.getOrDefault(false)
}
