package app.gamenative.s24.save

import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.OpenableColumns
import androidx.documentfile.provider.DocumentFile
import app.gamenative.BuildConfig
import app.gamenative.PluviaApp
import app.gamenative.data.GameSource
import app.gamenative.optimize.EngineHint
import app.gamenative.s24.detect.Engine
import app.gamenative.s24.detect.EngineDetector
import app.gamenative.s24.detect.GameRoot
import app.gamenative.s24.profile.AutoProfile
import app.gamenative.utils.ContainerUtils
import app.gamenative.utils.CustomGameScanner
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import timber.log.Timber

/**
 * 직접 추가한 게임의 세이브를 `문서/Y91/Backups/<게임>`에 zip으로 보관하고 되돌린다.
 * 스팀 같은 스토어 게임은 각 스토어의 클라우드 저장을 쓰므로 다루지 않는다.
 */
object SaveBackup {
    private const val TAG = "S24Save"
    private const val FORMAT = 1
    private const val KEEP = 3
    private const val MAX_FILE_BYTES = 64L * 1024 * 1024
    private const val MANIFEST = "manifest.json"
    private const val REGISTRY = "registry.reg"
    private const val GAME = "game/"
    private const val PREFIX = "prefix/"
    private const val BEFORE_RESTORE = "before-restore-"

    private val AUTO_NAME = Regex("""\d{8}-\d{6}\.zip""")
    private val SKIPPED_FILES = setOf("player.log", "player-prev.log", "output_log.txt")
    private val SKIPPED_DIRS = setOf("crashes", "temp", "microsoft", "cache", "gpucache", "shadercache", "d3dscache")
    private val SAVE_DIRS = setOf("save", "saves", "savedata", "savegame", "savegames", "savefiles")
    private val mutex = Mutex()

    sealed interface Result {
        data class Saved(val file: File) : Result
        data object Unchanged : Result
        data object NoSaves : Result
        data class Failed(val message: String) : Result
    }

    sealed interface ImportResult {
        data class Imported(val fileCount: Int, val targetDescription: String) : ImportResult
        data class Failed(val message: String) : ImportResult
    }

    data class SaveTargetInfo(
        val primaryDir: File,
        val mirrorDirs: List<File>,
        val displayPath: String,
    )

    private class Target(
        val name: String,
        val engine: Engine,
        val root: File,
        val userDir: File,
        val userReg: File,
        val registryKey: String?,
        val backupDir: File,
    )

    /** 게임이 끝난 뒤 자동으로 부른다. 실패해도 게임 이용에는 영향이 없도록 기록만 남긴다. */
    suspend fun auto(context: Context, appId: String) {
        if (!GameSource.CUSTOM_GAME.matches(appId)) return
        val result = backup(context, appId)
        Timber.tag(TAG).i("auto backup: %s", result)
    }

    suspend fun backup(context: Context, appId: String): Result = guarded("백업하지 못했습니다") {
        val target = resolve(context, appId) ?: return@guarded Result.Failed("게임 폴더나 설정을 찾지 못했습니다.")
        write(target, "${timestamp()}.zip", skipIfSame = true)
    }

    fun list(context: Context, appId: String): List<File> {
        val dir = runCatching { resolve(context, appId) }.getOrNull()?.backupDir ?: return emptyList()
        return dir.listFiles().orEmpty().filter { it.isFile && it.name.endsWith(".zip") }.sortedByDescending { it.lastModified() }
    }

    suspend fun restore(context: Context, appId: String, backup: File): Result = guarded("되돌리지 못했습니다") {
        if (PluviaApp.xEnvironment != null || PluviaApp.activeWebView != null) {
            return@guarded Result.Failed("게임을 먼저 끝내 주세요.")
        }
        val target = resolve(context, appId) ?: return@guarded Result.Failed("게임 폴더나 설정을 찾지 못했습니다.")
        val staging = File(context.cacheDir, "s24_restore").apply { deleteRecursively() }
        try {
            val files = unpack(backup, target, staging)
            // 되돌린 결과가 마음에 들지 않을 때를 위해 지금 세이브를 하나 남겨 둔다.
            target.backupDir.listFiles().orEmpty().filter { it.name.startsWith(BEFORE_RESTORE) }.let { old ->
                val saved = write(target, "$BEFORE_RESTORE${timestamp()}.zip", skipIfSame = false)
                if (saved is Result.Failed) return@guarded saved
                if (saved is Result.Saved) old.forEach { it.delete() }
            }
            files.forEach { (staged, destination) ->
                destination.parentFile?.mkdirs()
                staged.copyTo(destination, overwrite = true)
                destination.setLastModified(staged.lastModified())
            }
            val registry = File(staging, REGISTRY)
            if (registry.isFile && target.registryKey != null && target.userReg.isFile) {
                RegFile.read(target.userReg).apply {
                    replaceTree(target.registryKey, registry.readText(Charsets.ISO_8859_1))
                    writeTo(target.userReg)
                }
            }
            Result.Saved(backup)
        } finally {
            staging.deleteRecursively()
        }
    }

    /** Returns a human-readable destination path for importing external save files for [appId]. */
    fun describeSaveTarget(context: Context, appId: String): String? =
        resolveSaveTarget(context, appId)?.displayPath

    /**
     * Imports external game save files (e.g. Unreal Engine `.sav`, RPG Maker `.rpgsave`/`.rvdata2`/`.lsd`,
     * Unity save files, or a `.zip` save pack) into the game's actual save directory.
     * Existing saves are automatically backed up first (`before-import-*.zip`).
     */
    suspend fun importFromUris(
        context: Context,
        appId: String,
        uris: List<Uri>,
    ): ImportResult = withContext(Dispatchers.IO) {
        if (uris.isEmpty()) return@withContext ImportResult.Failed("가져올 세이브 파일을 선택해 주세요.")
        if (PluviaApp.xEnvironment != null || PluviaApp.activeWebView != null) {
            return@withContext ImportResult.Failed("게임을 먼저 종료한 뒤 세이브를 가져와 주세요.")
        }
        mutex.withLock {
            try {
                val targetInfo = resolveSaveTarget(context, appId, createContainerIfMissing = true)
                    ?: return@withContext ImportResult.Failed("게임의 세이브 폴더 위치를 찾지 못했습니다.")
                autoBackupBeforeImport(context, appId)

                val allDirs = listOf(targetInfo.primaryDir) + targetInfo.mirrorDirs
                allDirs.forEach { it.mkdirs() }

                var importedCount = 0
                for (uri in uris) {
                    val name = queryDisplayName(context, uri)
                    if (name.endsWith(".zip", ignoreCase = true)) {
                        importedCount += extractSaveZip(context, uri, allDirs)
                    } else {
                        val safeName = sanitizeSingleFileName(name)
                        if (safeName.isEmpty()) continue
                        val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                            ?: throw IOException("파일을 읽을 수 없습니다: $name")
                        if (bytes.size.toLong() > MAX_FILE_BYTES) {
                            throw IOException("세이브 파일이 너무 큽니다 (최대 64MB): $name")
                        }
                        allDirs.forEach { dir ->
                            val out = File(dir, safeName)
                            out.parentFile?.mkdirs()
                            out.writeBytes(bytes)
                        }
                        importedCount++
                    }
                }
                if (importedCount == 0) {
                    ImportResult.Failed("가져올 수 있는 세이브 파일이 없습니다.")
                } else {
                    Timber.tag(TAG).i("Imported %d save file(s) for %s -> %s", importedCount, appId, targetInfo.displayPath)
                    ImportResult.Imported(importedCount, targetInfo.displayPath)
                }
            } catch (e: Exception) {
                Timber.tag(TAG).e(e, "Failed to import save files for %s", appId)
                ImportResult.Failed("세이브 가져오기 실패: ${e.message ?: "알 수 없는 오류"}")
            }
        }
    }

    /**
     * Imports an entire external save folder (including subfolders such as UE4 EasyMultiSave slot folders)
     * via SAF `OpenDocumentTree` into the game's actual save directory.
     */
    suspend fun importFromTreeUri(
        context: Context,
        appId: String,
        treeUri: Uri,
    ): ImportResult = withContext(Dispatchers.IO) {
        if (PluviaApp.xEnvironment != null || PluviaApp.activeWebView != null) {
            return@withContext ImportResult.Failed("게임을 먼저 종료한 뒤 세이브를 가져와 주세요.")
        }
        mutex.withLock {
            try {
                val rootDoc = DocumentFile.fromTreeUri(context, treeUri)
                    ?: return@withContext ImportResult.Failed("선택한 폴더를 열 수 없습니다.")
                val targetInfo = resolveSaveTarget(context, appId, createContainerIfMissing = true)
                    ?: return@withContext ImportResult.Failed("게임의 세이브 폴더 위치를 찾지 못했습니다.")
                autoBackupBeforeImport(context, appId)

                val allDirs = listOf(targetInfo.primaryDir) + targetInfo.mirrorDirs
                allDirs.forEach { it.mkdirs() }

                val filesToCopy = mutableListOf<Pair<String, DocumentFile>>()
                collectDocumentFiles(rootDoc, "", filesToCopy)
                if (filesToCopy.isEmpty()) {
                    return@withContext ImportResult.Failed("선택한 폴더에 세이브 파일이 없습니다.")
                }

                // If user picked a parent folder containing `Saved/SaveGames/...`, strip the wrapper prefix
                val normalized = filesToCopy.mapNotNull { (rel, doc) ->
                    val clean = normalizeImportedRelativePath(rel)
                    if (clean.isEmpty()) null else clean to doc
                }
                var importedCount = 0
                for ((relPath, doc) in normalized) {
                    val bytes = context.contentResolver.openInputStream(doc.uri)?.use { it.readBytes() } ?: continue
                    if (bytes.size.toLong() > MAX_FILE_BYTES) continue
                    allDirs.forEach { dir ->
                        val out = inside(dir, relPath)
                        out.parentFile?.mkdirs()
                        out.writeBytes(bytes)
                    }
                    importedCount++
                }
                if (importedCount == 0) {
                    ImportResult.Failed("가져올 수 있는 세이브 파일이 없습니다.")
                } else {
                    Timber.tag(TAG).i("Imported %d save file(s) from folder for %s -> %s", importedCount, appId, targetInfo.displayPath)
                    ImportResult.Imported(importedCount, targetInfo.displayPath)
                }
            } catch (e: Exception) {
                Timber.tag(TAG).e(e, "Failed to import save folder for %s", appId)
                ImportResult.Failed("세이브 폴더 가져오기 실패: ${e.message ?: "알 수 없는 오류"}")
            }
        }
    }

    private fun autoBackupBeforeImport(context: Context, appId: String) {
        val target = resolve(context, appId) ?: return
        runCatching { write(target, "before-import-${timestamp()}.zip", skipIfSame = false) }
            .onFailure { Timber.tag(TAG).w(it, "Pre-import auto backup skipped") }
    }

    private fun resolveSaveTarget(
        context: Context,
        appId: String,
        createContainerIfMissing: Boolean = false,
    ): SaveTargetInfo? {
        val folder = CustomGameScanner.getFolderPathFromAppId(appId)?.let(::File)?.takeIf { it.isDirectory }
            ?: return null
        val root = GameRoot.resolve(folder)
        val container = when {
            ContainerUtils.hasContainer(context, appId) -> ContainerUtils.getContainer(context, appId)
            createContainerIfMissing -> ContainerUtils.getOrCreateContainer(context, appId)
            else -> null
        }
        val engine = Engine.fromName(container?.getExtra(AutoProfile.EXTRA_ENGINE))
            ?: EngineDetector.detect(root).engine
        val userDir = container?.rootDir?.let { File(it, ".wine/drive_c/users/xuser") }

        return when (engine) {
            Engine.UNREAL -> {
                val projectName = detectUnrealProjectName(root)
                val appDataSave = userDir?.let { File(it, "AppData/Local/$projectName/Saved/SaveGames") }
                val portableSave = File(root, "$projectName/Saved/SaveGames")
                if (appDataSave != null) {
                    val mirrors = if (File(root, projectName).isDirectory) listOf(portableSave) else emptyList()
                    SaveTargetInfo(
                        primaryDir = appDataSave,
                        mirrorDirs = mirrors,
                        displayPath = "AppData/Local/$projectName/Saved/SaveGames",
                    )
                } else {
                    SaveTargetInfo(
                        primaryDir = portableSave,
                        mirrorDirs = emptyList(),
                        displayPath = "$projectName/Saved/SaveGames",
                    )
                }
            }
            Engine.MZ -> SaveTargetInfo(File(root, "save"), emptyList(), "게임폴더/save")
            Engine.MV -> SaveTargetInfo(File(root, "www/save"), emptyList(), "게임폴더/www/save")
            Engine.RM2K, Engine.RGSS1, Engine.RGSS2, Engine.RGSS3 ->
                SaveTargetInfo(root, emptyList(), "게임폴더 루트")
            Engine.WOLF -> {
                val existing = root.listFiles().orEmpty().firstOrNull { it.isDirectory && it.name.equals("Save", ignoreCase = true) }
                SaveTargetInfo(existing ?: File(root, "Save"), emptyList(), "게임폴더/Save")
            }
            Engine.UNITY -> {
                val meta = EngineHint.unityMeta(root)
                val company = meta?.company
                val product = meta?.product
                if (userDir != null && company != null && product != null) {
                    SaveTargetInfo(
                        File(userDir, "AppData/LocalLow/$company/$product"),
                        emptyList(),
                        "AppData/LocalLow/$company/$product",
                    )
                } else if (userDir != null) {
                    SaveTargetInfo(File(userDir, "AppData/LocalLow"), emptyList(), "AppData/LocalLow")
                } else {
                    SaveTargetInfo(File(root, "Save"), emptyList(), "게임폴더/Save")
                }
            }
            Engine.OTHER -> {
                val existingSaveDir = root.listFiles().orEmpty()
                    .firstOrNull { it.isDirectory && it.name.lowercase(Locale.ROOT) in SAVE_DIRS }
                if (existingSaveDir != null) {
                    SaveTargetInfo(existingSaveDir, emptyList(), "게임폴더/${existingSaveDir.name}")
                } else if (userDir != null) {
                    SaveTargetInfo(File(userDir, "AppData/Local/${root.name}"), emptyList(), "AppData/Local/${root.name}")
                } else {
                    SaveTargetInfo(File(root, "Save"), emptyList(), "게임폴더/Save")
                }
            }
        }
    }

    internal fun detectUnrealProjectName(root: File): String {
        val candidates = root.listFiles().orEmpty()
            .filter { it.isDirectory && !it.name.equals("Engine", ignoreCase = true) && !it.name.startsWith(".") }
        // Priority 1: folder containing Binaries/Win64/*-Win64-Shipping.exe or Content/Paks
        candidates.firstOrNull { sub ->
            File(sub, "Binaries/Win64").isDirectory || File(sub, "Content/Paks").isDirectory
        }?.let { return it.name }
        // Priority 2: top-level .exe stem
        root.listFiles().orEmpty()
            .firstOrNull { it.isFile && it.name.endsWith(".exe", ignoreCase = true) && !it.name.contains("prereq", true) }
            ?.let { return it.nameWithoutExtension }
        return root.name
    }

    private fun extractSaveZip(context: Context, uri: Uri, targetDirs: List<File>): Int {
        var count = 0
        val input = context.contentResolver.openInputStream(uri)
            ?: throw IOException("ZIP 파일을 열 수 없습니다.")
        ZipInputStream(input.buffered()).use { zis ->
            while (true) {
                val entry = zis.nextEntry ?: break
                if (entry.isDirectory) {
                    zis.closeEntry()
                    continue
                }
                val rel = normalizeImportedRelativePath(entry.name)
                if (rel.isEmpty() || rel.endsWith(".DS_Store") || rel.startsWith("__MACOSX/")) {
                    zis.closeEntry()
                    continue
                }
                val data = zis.readBytes()
                if (data.size.toLong() <= MAX_FILE_BYTES) {
                    targetDirs.forEach { dir ->
                        val out = inside(dir, rel)
                        out.parentFile?.mkdirs()
                        out.writeBytes(data)
                    }
                    count++
                }
                zis.closeEntry()
            }
        }
        return count
    }

    /**
     * Strips leading wrapper directories like `SampleUEGame/Saved/SaveGames/` or `SaveGames/`
     * so imported ZIPs or folders land directly in the target save directory while preserving
     * inner slot subdirectories (e.g. `Slot1/Player.sav`).
     */
    internal fun normalizeImportedRelativePath(raw: String): String {
        val cleaned = raw.replace('\\', '/').trimStart('/')
        val segments = cleaned.split('/').filter { it.isNotEmpty() && it != "." }
        if (segments.isEmpty() || ".." in segments) return ""
        val lower = segments.map { it.lowercase(Locale.ROOT) }
        val saveGamesIdx = lower.indexOf("savegames")
        val trimmed = when {
            saveGamesIdx >= 0 && saveGamesIdx + 1 < segments.size -> segments.drop(saveGamesIdx + 1)
            lower.firstOrNull() in setOf("save", "saves", "savedata") && segments.size > 1 -> segments.drop(1)
            else -> segments
        }
        return trimmed.joinToString("/")
    }

    private fun collectDocumentFiles(dir: DocumentFile, prefix: String, out: MutableList<Pair<String, DocumentFile>>) {
        for (child in dir.listFiles()) {
            val name = child.name ?: continue
            if (name.startsWith(".")) continue
            val rel = if (prefix.isEmpty()) name else "$prefix/$name"
            if (child.isDirectory) {
                collectDocumentFiles(child, rel, out)
            } else if (child.isFile) {
                out += rel to child
            }
        }
    }

    private fun queryDisplayName(context: Context, uri: Uri): String {
        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) {
                        val value = c.getString(idx)
                        if (!value.isNullOrBlank()) return value
                    }
                }
            }
        }
        return DocumentFile.fromSingleUri(context, uri)?.name
            ?: uri.lastPathSegment?.substringAfterLast('/')
            ?: "save.dat"
    }

    private fun sanitizeSingleFileName(name: String): String =
        name.replace('\\', '/').substringAfterLast('/').trim().takeUnless { it == "." || it == ".." }.orEmpty()

    private suspend fun guarded(failure: String, block: suspend () -> Result): Result = withContext(Dispatchers.IO) {
        mutex.withLock {
            try {
                block()
            } catch (e: IOException) {
                Timber.tag(TAG).e(e, failure)
                Result.Failed("$failure: ${e.message} (E-08)")
            } catch (e: org.json.JSONException) {
                Timber.tag(TAG).e(e, failure)
                Result.Failed("$failure: 백업 파일이 손상되었습니다. (E-08)")
            }
        }
    }

    private fun resolve(context: Context, appId: String): Target? {
        if (!ContainerUtils.hasContainer(context, appId)) return null
        val folder = CustomGameScanner.getFolderPathFromAppId(appId)?.let(::File)?.takeIf { it.isDirectory } ?: return null
        val container = ContainerUtils.getContainer(context, appId)
        val engine = Engine.fromName(container.getExtra(AutoProfile.EXTRA_ENGINE)) ?: Engine.OTHER
        val root = GameRoot.resolve(folder)
        val prefix = File(container.rootDir, ".wine")
        val meta = if (engine == Engine.UNITY) EngineHint.unityMeta(root) else null
        val key = meta?.let { m -> if (m.company != null && m.product != null) "Software\\${m.company}\\${m.product}" else null }
        val name = folder.name.replace(Regex("""[\\/:*?"<>|]"""), "_")
        return Target(
            name = folder.name,
            engine = engine,
            root = root,
            userDir = File(prefix, "drive_c/users/xuser"),
            userReg = File(prefix, "user.reg"),
            registryKey = key,
            backupDir = File(baseDir(context), "${name}_${ContainerUtils.extractGameIdFromContainerId(appId)}"),
        )
    }

    private fun baseDir(context: Context): File {
        val documents = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS)
        val shared = File(documents, "Y91/Backups")
        return if (shared.isDirectory || shared.mkdirs()) shared else File(context.getExternalFilesDir(null), "Backups")
    }

    /** zip 안의 경로 -> 실제 파일 */
    private fun collect(target: Target): Map<String, File> {
        val found = sortedMapOf<String, File>()
        fun add(base: File, start: File, zipRoot: String, accept: (File) -> Boolean = { true }) {
            if (!start.exists()) return
            start.walkTopDown()
                .onEnter { it == start || (it.name.lowercase(Locale.ROOT) !in SKIPPED_DIRS && !isLink(it)) }
                .filter { it.isFile && !isLink(it) && it.length() <= MAX_FILE_BYTES }
                .filter { it.name.lowercase(Locale.ROOT) !in SKIPPED_FILES && accept(it) }
                .forEach { found[zipRoot + it.relativeTo(base).invariantSeparatorsPath] = it }
        }

        val root = target.root
        fun addTopFiles(pattern: Regex) = root.listFiles().orEmpty()
            .filter { it.isFile && pattern.matches(it.name) }
            .forEach { found[GAME + it.name] = it }

        fun addUserDirs() = listOf("AppData", "Documents", "Saved Games")
            .forEach { add(target.userDir, File(target.userDir, it), PREFIX) }

        when (target.engine) {
            Engine.MV -> add(root, File(root, "www/save"), GAME)
            Engine.MZ -> add(root, File(root, "save"), GAME)
            Engine.RM2K -> addTopFiles(Regex("""Save.*\.lsd""", RegexOption.IGNORE_CASE))
            Engine.RGSS1, Engine.RGSS2, Engine.RGSS3 ->
                addTopFiles(Regex("""Save.*\.(rxdata|rvdata|rvdata2)""", RegexOption.IGNORE_CASE))
            Engine.WOLF -> root.listFiles().orEmpty().filter { it.name.equals("Save", ignoreCase = true) }.forEach { add(root, it, GAME) }
            Engine.UNITY -> {
                val meta = EngineHint.unityMeta(root)
                val company = meta?.company
                val product = meta?.product
                if (company != null && product != null) {
                    add(target.userDir, File(target.userDir, "AppData/LocalLow/$company/$product"), PREFIX)
                } else {
                    add(target.userDir, File(target.userDir, "AppData/LocalLow"), PREFIX)
                }
            }
            Engine.UNREAL -> {
                add(target.userDir, File(target.userDir, "AppData/Local"), PREFIX)
                root.listFiles().orEmpty()
                    .filter { it.isDirectory && !it.name.equals("Engine", ignoreCase = true) }
                    .forEach { sub ->
                        val saveGames = File(sub, "Saved/SaveGames")
                        if (saveGames.isDirectory) add(root, saveGames, GAME)
                    }
            }
            Engine.OTHER -> {
                addUserDirs()
                root.listFiles().orEmpty()
                    .filter { it.isDirectory && it.name.lowercase(Locale.ROOT) in SAVE_DIRS }
                    .forEach { add(root, it, GAME) }
            }
        }
        return found
    }

    private fun write(target: Target, name: String, skipIfSame: Boolean): Result {
        val files = collect(target)
        val registry = target.registryKey
            ?.takeIf { target.userReg.isFile }
            ?.let { RegFile.read(target.userReg).exportTree(it) }
            ?.toByteArray(Charsets.ISO_8859_1)
        if (files.isEmpty() && registry == null) return Result.NoSaves

        val entries = JSONObject()
        files.forEach { (path, file) -> entries.put(path, describe(file.length(), file.inputStream().use(::sha256))) }
        registry?.let { entries.put(REGISTRY, describe(it.size.toLong(), it.inputStream().use(::sha256))) }

        val dir = target.backupDir
        if (!dir.isDirectory && !dir.mkdirs()) throw IOException("백업 폴더를 만들 수 없습니다")
        val previous = dir.listFiles().orEmpty().filter { AUTO_NAME.matches(it.name) }.sortedByDescending { it.name }
        if (skipIfSame && previous.firstOrNull()?.let(::readEntries)?.toString() == entries.toString()) return Result.Unchanged

        val manifest = JSONObject()
            .put("format", FORMAT)
            .put("game", target.name)
            .put("engine", target.engine.name)
            .put("app", BuildConfig.VERSION_NAME)
            .put("files", entries)
        val destination = File(dir, name)
        val temp = File(dir, "$name.tmp")
        try {
            ZipOutputStream(temp.outputStream().buffered()).use { zip ->
                zip.add(MANIFEST, System.currentTimeMillis()) { it.write(manifest.toString(1).toByteArray()) }
                files.forEach { (path, file) ->
                    zip.add(path, file.lastModified()) { out -> file.inputStream().use { it.copyTo(out) } }
                }
                registry?.let { bytes -> zip.add(REGISTRY, System.currentTimeMillis()) { it.write(bytes) } }
            }
            verify(temp, entries)
            if (!temp.renameTo(destination)) throw IOException("백업 파일을 저장할 수 없습니다")
        } finally {
            temp.delete()
        }
        // 새 백업을 확인한 뒤에만 오래된 것을 지운다.
        if (AUTO_NAME.matches(name)) previous.drop(KEEP - 1).forEach { it.delete() }
        return Result.Saved(destination)
    }

    private fun readEntries(file: File): JSONObject? = runCatching {
        ZipFile(file).use { zip ->
            JSONObject(zip.getInputStream(zip.getEntry(MANIFEST)).reader().use { it.readText() }).getJSONObject("files")
        }
    }.getOrNull()

    private fun verify(file: File, entries: JSONObject) = ZipFile(file).use { zip ->
        entries.keys().forEach { path ->
            val entry = zip.getEntry(path) ?: throw IOException("$path 없음")
            val expected = entries.getJSONObject(path).getString("sha256")
            if (zip.getInputStream(entry).use(::sha256) != expected) throw IOException("$path 내용이 다릅니다")
        }
    }

    /** 검사를 모두 통과한 파일만 [staging]에 푼다. (푼 파일, 되돌릴 위치) 목록을 준다. */
    private fun unpack(backup: File, target: Target, staging: File): List<Pair<File, File>> {
        val entries = readEntries(backup) ?: throw IOException("백업 파일을 읽을 수 없습니다")
        verify(backup, entries)
        val result = mutableListOf<Pair<File, File>>()
        ZipFile(backup).use { zip ->
            entries.keys().forEach { path ->
                val staged = inside(staging, path)
                staged.parentFile?.mkdirs()
                val entry = zip.getEntry(path)
                zip.getInputStream(entry).use { input -> staged.outputStream().use { input.copyTo(it) } }
                if (entry.time > 0) staged.setLastModified(entry.time)
                when {
                    path.startsWith(GAME) -> result += staged to inside(target.root, path.removePrefix(GAME))
                    path.startsWith(PREFIX) -> result += staged to inside(target.userDir, path.removePrefix(PREFIX))
                    path != REGISTRY -> throw IOException("알 수 없는 항목: $path")
                }
            }
        }
        return result
    }

    private fun inside(base: File, path: String): File {
        if (path.startsWith("/") || '\\' in path || path.split('/').any { it == ".." }) throw IOException("잘못된 경로: $path")
        return File(base, path)
    }

    private fun isLink(file: File): Boolean = java.nio.file.Files.isSymbolicLink(file.toPath())

    private fun describe(size: Long, hash: String) = JSONObject().put("size", size).put("sha256", hash)

    private fun ZipOutputStream.add(name: String, time: Long, write: (ZipOutputStream) -> Unit) {
        putNextEntry(ZipEntry(name).apply { this.time = time })
        write(this)
        closeEntry()
    }

    private fun sha256(input: InputStream): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            digest.update(buffer, 0, read)
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun timestamp() = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
}
