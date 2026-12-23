package app.gamenative.s24.profile

import java.io.File
import java.util.Locale
import timber.log.Timber

/**
 * Detects and reversibly quarantines Windows-only graphics hook injector DLLs (such as Special K)
 * bundled inside PC game folders that shadow Wine/DXVK's `system32` DLLs and cause crashes or
 * permanent black screens on Android.
 *
 * Files are NEVER deleted — they are renamed to `<name>.y91_disabled` so users can inspect or
 * restore them at any time.
 */
object HookDllGuard {
    private const val TAG = "Y91HookGuard"
    private const val DISABLED_SUFFIX = ".y91_disabled"
    private const val MAX_SCAN_DEPTH = 4
    private const val MIN_SPECIALK_DLL_BYTES = 512L * 1024L
    private const val MAX_INI_SCAN_BYTES = 64 * 1024

    private val CANDIDATE_DLLS = setOf(
        "dxgi.dll",
        "d3d11.dll",
        "d3d12.dll",
        "d3d9.dll",
        "opengl32.dll",
    )

    private val SKIPPED_DIRS = setOf(
        "content",
        "paks",
        "movies",
        "audio",
        "sound",
        "music",
        "graphics",
        "img",
        "images",
        "textures",
        "www",
        "logs",
        "saved",
        "saves",
        "save",
        "redist",
        "_commonredist",
        "extras",
        ".git",
    )

    private val SPECIAL_K_MARKERS = listOf(
        "SpecialK.System".toByteArray(Charsets.US_ASCII),
        "SpecialK.HDR".toByteArray(Charsets.US_ASCII),
        "SK_PlugIn".toByteArray(Charsets.US_ASCII),
        "Special K ".toByteArray(Charsets.US_ASCII),
    )

    data class QuarantinedDll(
        val originalName: String,
        val backupFile: File,
        val reason: String,
    )

    /**
     * Scans [gameDir] for known Wine/DXVK-incompatible Windows hook DLLs and renames them to
     * `*.y91_disabled`. Safe to call repeatedly (idempotent).
     */
    fun quarantineIncompatibleHooks(gameDir: File): List<QuarantinedDll> {
        if (!gameDir.isDirectory) return emptyList()
        val quarantined = mutableListOf<QuarantinedDll>()
        gameDir.walkTopDown()
            .maxDepth(MAX_SCAN_DEPTH)
            .onEnter { dir ->
                dir == gameDir || (dir.name.lowercase(Locale.ROOT) !in SKIPPED_DIRS && !dir.name.startsWith("."))
            }
            .filter { it.isFile && it.name.lowercase(Locale.ROOT) in CANDIDATE_DLLS }
            .forEach { dll ->
                val reason = detectIncompatibleHook(dll) ?: return@forEach
                val backup = uniqueDisabledFile(dll)
                if (dll.renameTo(backup)) {
                    Timber.tag(TAG).i(
                        "Quarantined %s (%s) -> %s",
                        dll.relativeTo(gameDir).invariantSeparatorsPath,
                        reason,
                        backup.name,
                    )
                    quarantined += QuarantinedDll(dll.name, backup, reason)
                } else {
                    Timber.tag(TAG).w("Failed to quarantine %s", dll.absolutePath)
                }
            }
        return quarantined
    }

    internal fun detectIncompatibleHook(dll: File): String? {
        val parent = dll.parentFile ?: return null
        val stem = dll.nameWithoutExtension
        // Fast check 1: sibling Special K configuration ini (e.g. dxgi.ini, SpecialK.ini)
        val iniCandidates = listOf("$stem.ini", "SpecialK.ini", "dxgi.ini")
        for (iniName in iniCandidates) {
            val ini = parent.listFiles()
                ?.firstOrNull { it.isFile && it.name.equals(iniName, ignoreCase = true) }
                ?: continue
            if (fileContainsSpecialKIniHeader(ini)) {
                return "Special K (${ini.name})"
            }
        }
        // Fast check 2: Special K binary signature inside large proxy DLL (>= 512 KB)
        if (dll.length() >= MIN_SPECIALK_DLL_BYTES && binaryContainsAny(dll, SPECIAL_K_MARKERS)) {
            return "Special K"
        }
        return null
    }

    private fun fileContainsSpecialKIniHeader(ini: File): Boolean = runCatching {
        val bytes = ini.inputStream().use { input ->
            val buf = ByteArray(MAX_INI_SCAN_BYTES)
            val n = input.read(buf)
            if (n <= 0) return@use ""
            String(buf, 0, n, Charsets.ISO_8859_1)
        }
        bytes.contains("[SpecialK.", ignoreCase = true) ||
            bytes.contains("[SpecialK]", ignoreCase = true)
    }.getOrDefault(false)

    private fun binaryContainsAny(file: File, needles: List<ByteArray>): Boolean = runCatching {
        val maxNeedle = needles.maxOf { it.size }
        val chunkSize = 128 * 1024
        val buffer = ByteArray(chunkSize + maxNeedle)
        var carry = 0
        file.inputStream().use { input ->
            while (true) {
                val read = input.read(buffer, carry, chunkSize)
                if (read <= 0) break
                val total = carry + read
                for (needle in needles) {
                    if (indexOf(buffer, total, needle) >= 0) return@use true
                }
                carry = minOf(maxNeedle - 1, total)
                if (carry > 0) {
                    System.arraycopy(buffer, total - carry, buffer, 0, carry)
                }
            }
            false
        }
    }.getOrDefault(false)

    private fun indexOf(haystack: ByteArray, length: Int, needle: ByteArray): Int {
        if (needle.isEmpty() || length < needle.size) return -1
        val limit = length - needle.size
        val first = needle[0]
        var i = 0
        while (i <= limit) {
            if (haystack[i] == first) {
                var matched = true
                for (j in 1 until needle.size) {
                    if (haystack[i + j] != needle[j]) {
                        matched = false
                        break
                    }
                }
                if (matched) return i
            }
            i++
        }
        return -1
    }

    private fun uniqueDisabledFile(dll: File): File {
        var candidate = File(dll.parentFile, dll.name + DISABLED_SUFFIX)
        var n = 2
        while (candidate.exists()) {
            candidate = File(dll.parentFile, "${dll.name}${DISABLED_SUFFIX}_$n")
            n++
        }
        return candidate
    }
}
