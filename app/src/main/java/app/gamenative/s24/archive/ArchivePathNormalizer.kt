package app.gamenative.s24.archive

import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.text.Normalizer
import java.util.Locale

/**
 * Normalizes archive entry paths to safe Unicode NFC UTF-8, prevents Zip-Slip attacks,
 * filters OS junk files, generates ASCII-safe Wine/Android install directory names,
 * and derives clean UTF-8 display titles from archive filenames.
 */
object ArchivePathNormalizer {

    private const val MAX_PATH_LENGTH = 512
    private const val MAX_PATH_SEGMENTS = 32

    private val JUNK_FILES = setOf(
        ".ds_store",
        "thumbs.db",
        "desktop.ini",
        "__macosx",
    )

    private val MULTI_EXT_SUFFIXES = listOf(
        ".tar.gz",
        ".tar.bz2",
        ".tar.xz",
        ".tar.zst",
        ".tar.lz4",
        ".tar.lzma",
        ".7z.001",
        ".zip.001",
        ".rar.001",
    )

    private val SPLIT_RAR_PATTERN = Regex("\\.part0*1\\.rar$", RegexOption.IGNORE_CASE)
    private val SPLIT_NUM_PATTERN = Regex("\\.\\d{3}$")

    /**
     * Normalizes an archive entry path to NFC UTF-8 relative POSIX form.
     * Returns null if the entry should be skipped (empty, `.`, or OS junk like `__MACOSX/`).
     * Throws [IOException] if the path attempts directory traversal (`..`) or exceeds safety limits.
     */
    fun normalizeRelativePath(rawDecodedPath: String): String? {
        if (rawDecodedPath.isEmpty()) return null
        val nfc = if (Normalizer.isNormalized(rawDecodedPath, Normalizer.Form.NFC)) {
            rawDecodedPath
        } else {
            Normalizer.normalize(rawDecodedPath, Normalizer.Form.NFC)
        }

        // Convert Windows separators and strip Windows drive prefix (e.g., "C:/...")
        var cleaned = nfc.replace('\\', '/').replace("\u0000", "")
        if (cleaned.length >= 2 && cleaned[0].isLetter() && cleaned[1] == ':') {
            cleaned = cleaned.substring(2)
        }
        cleaned = cleaned.trimStart('/')
        if (cleaned.isEmpty()) return null

        val rawSegments = cleaned.split('/')
        val safeSegments = ArrayList<String>(rawSegments.size)

        for (seg in rawSegments) {
            val trimmed = sanitizeSegment(seg)
            if (trimmed.isEmpty() || trimmed == ".") continue
            if (trimmed == "..") {
                throw IOException("보안상 허용되지 않는 압축 경로입니다: $rawDecodedPath")
            }
            if (isJunkSegment(trimmed)) return null
            safeSegments.add(trimmed)
        }

        if (safeSegments.isEmpty()) return null
        if (safeSegments.size > MAX_PATH_SEGMENTS) {
            throw IOException("압축 경로 깊이가 너무 깊습니다: $rawDecodedPath")
        }

        val joined = safeSegments.joinToString("/")
        if (joined.length > MAX_PATH_LENGTH) {
            throw IOException("압축 경로 길이가 너무 깁니다: ${joined.take(80)}...")
        }
        return joined
    }

    /**
     * Resolves a normalized relative path under [destRoot] and verifies canonical containment (Zip-Slip guard).
     */
    fun resolveSafeFile(destRoot: File, normalizedRelPath: String): File {
        val canonicalRoot = destRoot.canonicalFile
        val target = File(canonicalRoot, normalizedRelPath).canonicalFile
        val rootPrefix = canonicalRoot.path.let { if (it.endsWith(File.separator)) it else it + File.separator }
        if (target != canonicalRoot && !target.path.startsWith(rootPrefix)) {
            throw IOException("압축 해제 경로가 설치 폴더를 벗어납니다: $normalizedRelPath")
        }
        return target
    }

    /**
     * Extracts a clean, human-readable NFC UTF-8 display title from an archive filename.
     * Examples:
     * - "샘플 게임 v1.0 [한글패치].7z.001" -> "샘플 게임 v1.0 [한글패치]"
     * - "GameName.part1.rar" -> "GameName"
     * - "MyGame.tar.zst" -> "MyGame"
     */
    fun deriveDisplayTitle(archiveFileName: String): String {
        val base = Normalizer.normalize(
            archiveFileName.replace('\\', '/').substringAfterLast('/').trim(),
            Normalizer.Form.NFC,
        )
        if (base.isEmpty()) return "설치된 게임"

        val lower = base.lowercase(Locale.ROOT)
        for (suffix in MULTI_EXT_SUFFIXES) {
            if (lower.endsWith(suffix)) {
                return base.dropLast(suffix.length).trim().ifEmpty { "설치된 게임" }
            }
        }
        if (SPLIT_RAR_PATTERN.containsMatchIn(base)) {
            return SPLIT_RAR_PATTERN.replace(base, "").trim().ifEmpty { "설치된 게임" }
        }
        var stripped = base
        if (SPLIT_NUM_PATTERN.containsMatchIn(stripped)) {
            stripped = SPLIT_NUM_PATTERN.replace(stripped, "")
        }
        val dot = stripped.lastIndexOf('.')
        if (dot > 0 && stripped.length - dot <= 6) {
            stripped = stripped.substring(0, dot)
        }
        return stripped.trim().ifEmpty { "설치된 게임" }
    }

    /**
     * Builds a pure ASCII, space-free, Wine/Box64/mkxp-z/EasyRPG-safe directory name inside
     * [app.gamenative.utils.CustomGameScanner.importRootPath].
     * The full UTF-8 title is preserved in `.gamenative` metadata (`displayName`).
     */
    fun buildSafeInstallDirName(displayTitle: String, uniqueSeed: Long = System.currentTimeMillis()): String {
        val asciiSlug = displayTitle
            .map { ch ->
                when {
                    ch in 'a'..'z' || ch in 'A'..'Z' || ch in '0'..'9' -> ch.lowercaseChar()
                    ch == '-' || ch == '_' -> ch
                    ch == ' ' -> '_'
                    else -> '\u0000'
                }
            }
            .filter { it != '\u0000' }
            .joinToString("")
            .replace(Regex("_+"), "_")
            .trim('_', '-')
            .take(28)

        val digest = MessageDigest.getInstance("SHA-256")
            .digest("$displayTitle#$uniqueSeed".toByteArray(Charsets.UTF_8))
            .take(4)
            .joinToString("") { "%02x".format(it) }

        return if (asciiSlug.length >= 3) {
            "y91_${asciiSlug}_$digest"
        } else {
            "y91_game_$digest"
        }
    }

    private fun sanitizeSegment(segment: String): String {
        // Remove ASCII control characters (0x00..0x1F, 0x7F) while preserving all valid UTF-8 characters.
        val sb = StringBuilder(segment.length)
        for (ch in segment) {
            val code = ch.code
            if (code < 0x20 || code == 0x7F) continue
            sb.append(ch)
        }
        // Preserve leading/internal spaces, only trim illegal trailing slashes/nulls.
        return sb.toString().trimEnd(' ', '.').ifEmpty { sb.toString().trim() }
    }

    private fun isJunkSegment(segment: String): Boolean {
        val lower = segment.lowercase(Locale.ROOT)
        return lower in JUNK_FILES || lower.startsWith("._")
    }
}
