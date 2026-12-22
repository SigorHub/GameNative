package app.gamenative.s24.locale

import java.io.File
import java.io.RandomAccessFile

/** 폰트 파일(ttf, otf, ttc)에서 폰트 이름을 읽는다. Wine 레지스트리에는 이 이름을 적어야 한다. */
internal object SfntNames {
    private const val TTCF = 0x74746366
    private const val NAME_TABLE = 0x6E616D65
    private const val FAMILY = 1
    private const val WINDOWS = 3
    private const val ENGLISH = 0x409

    /** 파일에 든 폰트마다 하나씩, 순서대로. 이름을 못 읽은 폰트는 null. */
    fun families(file: File): List<String?> = RandomAccessFile(file, "r").use { input ->
        val offsets = if (input.readInt() == TTCF) {
            input.readInt() // 버전
            List(input.readInt()) { input.readInt().toLong() and 0xFFFFFFFFL }
        } else {
            listOf(0L)
        }
        offsets.map { input.familyAt(it) }
    }

    private fun RandomAccessFile.familyAt(fontOffset: Long): String? {
        seek(fontOffset + 4)
        val tables = readUnsignedShort()
        seek(fontOffset + 12)
        var nameTable = -1L
        repeat(tables) {
            val tag = readInt()
            readInt() // 체크섬
            val offset = readInt().toLong() and 0xFFFFFFFFL
            readInt() // 길이
            if (tag == NAME_TABLE) nameTable = offset
        }
        if (nameTable < 0) return null

        seek(nameTable + 2)
        val count = readUnsignedShort()
        val strings = nameTable + readUnsignedShort()
        var best: Pair<Long, Int>? = null
        repeat(count) {
            val platform = readUnsignedShort()
            readUnsignedShort() // 인코딩
            val language = readUnsignedShort()
            val nameId = readUnsignedShort()
            val length = readUnsignedShort()
            val offset = readUnsignedShort()
            if (platform == WINDOWS && nameId == FAMILY && (best == null || language == ENGLISH)) {
                best = strings + offset to length
            }
        }
        return best?.let { (position, length) ->
            val bytes = ByteArray(length)
            seek(position)
            readFully(bytes)
            String(bytes, Charsets.UTF_16BE)
        }
    }
}
