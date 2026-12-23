package app.gamenative.s24.archive

import java.io.InputStream
import java.util.Locale

/**
 * Archive formats supported by Y91's archive-first game installer.
 * Detection combines file extension + magic-byte header inspection so renamed or
 * extension-less downloads still resolve cleanly.
 */
enum class ArchiveFormat(
    val id: String,
    val label: String,
    val useZipDirect: Boolean = false,
) {
    ZIP("zip", "ZIP", useZipDirect = true),
    SEVEN_Z("7z", "7Z"),
    RAR("rar", "RAR"),
    TAR_GZ("tar.gz", "TAR.GZ"),
    TAR_XZ("tar.xz", "TAR.XZ"),
    TAR_ZST("tar.zst", "TAR.ZST"),
    TAR_BZ2("tar.bz2", "TAR.BZ2"),
    TAR_LZ4("tar.lz4", "TAR.LZ4"),
    TAR("tar", "TAR"),
    CAB("cab", "CAB"),
    LHA("lha", "LZH/LHA"),
    ISO("iso", "ISO"),
    UNKNOWN("unknown", "압축파일"),
    ;

    companion object {
        val SUPPORTED_EXTENSIONS_LABEL = "ZIP · 7Z · RAR · TAR · LZH · CAB · 분할압축"

        private val SPLIT_FIRST_REGEX = Regex("\\.(001|z01)$", RegexOption.IGNORE_CASE)
        private val SPLIT_PART_REGEX = Regex("\\.part0*(\\d+)\\.rar$", RegexOption.IGNORE_CASE)
        private val SPLIT_NUM_EXT_REGEX = Regex("^(.+)\\.(\\d{3})$")

        fun fromFileName(fileName: String): ArchiveFormat {
            val lower = fileName.substringAfterLast('/').substringAfterLast('\\').lowercase(Locale.ROOT)
            val stripped = stripSplitVolumeSuffix(lower)
            return when {
                stripped.endsWith(".zip") || stripped.endsWith(".cbz") -> ZIP
                stripped.endsWith(".7z") -> SEVEN_Z
                stripped.endsWith(".rar") || stripped.endsWith(".cbr") -> RAR
                stripped.endsWith(".tar.gz") || stripped.endsWith(".tgz") -> TAR_GZ
                stripped.endsWith(".tar.xz") || stripped.endsWith(".txz") || stripped.endsWith(".tar.lzma") -> TAR_XZ
                stripped.endsWith(".tar.zst") || stripped.endsWith(".tzst") -> TAR_ZST
                stripped.endsWith(".tar.bz2") || stripped.endsWith(".tbz2") || stripped.endsWith(".tbz") -> TAR_BZ2
                stripped.endsWith(".tar.lz4") -> TAR_LZ4
                stripped.endsWith(".tar") -> TAR
                stripped.endsWith(".cab") -> CAB
                stripped.endsWith(".lzh") || stripped.endsWith(".lha") -> LHA
                stripped.endsWith(".iso") -> ISO
                else -> UNKNOWN
            }
        }

        fun fromHeaderBytes(header: ByteArray, length: Int = header.size): ArchiveFormat {
            if (length < 4) return UNKNOWN
            fun u8(i: Int) = header[i].toInt() and 0xFF
            return when {
                // ZIP (PK\x03\x04, PK\x05\x06, PK\x07\x08)
                u8(0) == 0x50 && u8(1) == 0x4B && (u8(2) == 0x03 || u8(2) == 0x05 || u8(2) == 0x07) -> ZIP
                // 7z (37 7A BC AF 27 1C)
                length >= 6 &&
                    u8(0) == 0x37 && u8(1) == 0x7A && u8(2) == 0xBC &&
                    u8(3) == 0xAF && u8(4) == 0x27 && u8(5) == 0x1C -> SEVEN_Z
                // RAR4 / RAR5 (52 61 72 21 1A 07)
                length >= 6 &&
                    u8(0) == 0x52 && u8(1) == 0x61 && u8(2) == 0x72 &&
                    u8(3) == 0x21 && u8(4) == 0x1A && u8(5) == 0x07 -> RAR
                // GZIP (1F 8B)
                u8(0) == 0x1F && u8(1) == 0x8B -> TAR_GZ
                // BZIP2 (42 5A 68 = "BZh")
                u8(0) == 0x42 && u8(1) == 0x5A && u8(2) == 0x68 -> TAR_BZ2
                // XZ (FD 37 7A 58 5A 00)
                length >= 6 &&
                    u8(0) == 0xFD && u8(1) == 0x37 && u8(2) == 0x7A &&
                    u8(3) == 0x58 && u8(4) == 0x5A && u8(5) == 0x00 -> TAR_XZ
                // ZSTD (28 B5 2F FD)
                u8(0) == 0x28 && u8(1) == 0xB5 && u8(2) == 0x2F && u8(3) == 0xFD -> TAR_ZST
                // LZ4 frame (04 22 4D 18)
                u8(0) == 0x04 && u8(1) == 0x22 && u8(2) == 0x4D && u8(3) == 0x18 -> TAR_LZ4
                // CAB (MSCF)
                u8(0) == 0x4D && u8(1) == 0x53 && u8(2) == 0x43 && u8(3) == 0x46 -> CAB
                // LHA/LZH (-lhX- / -lzX- at offset 2..6)
                length >= 7 &&
                    u8(2) == 0x2D && u8(3) == 0x6C && (u8(4) == 0x68 || u8(4) == 0x7A) && u8(6) == 0x2D -> LHA
                // USTAR TAR ("ustar" at offset 257)
                length >= 263 &&
                    u8(257) == 0x75 && u8(258) == 0x73 && u8(259) == 0x74 && u8(260) == 0x61 && u8(261) == 0x72 -> TAR
                else -> UNKNOWN
            }
        }

        fun detect(fileName: String, streamProvider: () -> InputStream?): ArchiveFormat {
            val header = ByteArray(264)
            val read = runCatching {
                streamProvider()?.use { it.read(header) } ?: 0
            }.getOrDefault(0)
            val byMagic = fromHeaderBytes(header, read)
            val byExt = fromFileName(fileName)
            // Trust magic bytes first (handles renamed files & .001 split archives), fall back to extension.
            return when {
                byMagic != UNKNOWN -> byMagic
                else -> byExt
            }
        }

        fun isSplitVolumeName(fileName: String): Boolean {
            val lower = fileName.lowercase(Locale.ROOT)
            return SPLIT_FIRST_REGEX.containsMatchIn(lower) ||
                SPLIT_PART_REGEX.containsMatchIn(lower) ||
                SPLIT_NUM_EXT_REGEX.matches(lower)
        }

        /**
         * Sorts multi-selected split archive parts in proper volume order:
         * - `game.7z.001`, `game.7z.002`, ...
         * - `game.part1.rar`, `game.part2.rar`, ...
         * - `game.z01`, `game.z02`, ..., `game.zip`
         */
        fun sortSplitVolumes(names: List<String>): List<String> = names.sortedWith(
            compareBy<String> { name ->
                val lower = name.lowercase(Locale.ROOT)
                when {
                    SPLIT_PART_REGEX.containsMatchIn(lower) ->
                        SPLIT_PART_REGEX.find(lower)?.groupValues?.get(1)?.toIntOrNull() ?: Int.MAX_VALUE
                    SPLIT_NUM_EXT_REGEX.matches(lower) ->
                        SPLIT_NUM_EXT_REGEX.matchEntire(lower)?.groupValues?.get(2)?.toIntOrNull() ?: Int.MAX_VALUE
                    Regex("\\.z(\\d{2,})$").containsMatchIn(lower) ->
                        Regex("\\.z(\\d{2,})$").find(lower)?.groupValues?.get(1)?.toIntOrNull() ?: Int.MAX_VALUE
                    lower.endsWith(".zip") -> Int.MAX_VALUE - 1 // final central directory part of split zip
                    else -> Int.MAX_VALUE
                }
            }.thenBy { it.lowercase(Locale.ROOT) },
        )

        private fun stripSplitVolumeSuffix(lowerName: String): String {
            SPLIT_PART_REGEX.find(lowerName)?.let { return lowerName.substring(0, it.range.first) + ".rar" }
            SPLIT_NUM_EXT_REGEX.matchEntire(lowerName)?.let { return it.groupValues[1] }
            return lowerName
        }
    }
}
