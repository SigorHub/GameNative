package app.gamenative.s24.detect

import java.io.File
import java.io.RandomAccessFile

/**
 * 게임이 아니라 압축만 푸는 exe인지 가려낸다. 이런 파일은 끝까지 풀고 나면 스스로 닫히므로
 * 게임으로 실행하면 "로딩되다 꺼지는" 것처럼 보인다.
 */
object SelfExtractor {
    private const val PE_HEADER = 24
    private const val SECTION_SIZE = 40

    // zip(PK)은 넣지 않는다. NW.js 게임은 exe 뒤에 게임 본체를 zip으로 붙여 둔다.
    private val SIGNATURES = listOf(
        "MSCF".toByteArray(),
        "Rar!".toByteArray(),
        ";!@Install@".toByteArray(),
        byteArrayOf(0x37, 0x7A, 0xBC.toByte(), 0xAF.toByte(), 0x27, 0x1C),
    )

    fun isArchive(exe: File): Boolean = runCatching {
        RandomAccessFile(exe, "r").use { file ->
            val overlay = overlayOffset(file) ?: return false
            if (overlay >= file.length()) return false
            val head = ByteArray(16)
            file.seek(overlay)
            val read = file.read(head)
            // 7-Zip 설정 글에는 앞에 UTF-8 BOM이 붙는 경우가 있다.
            val start = if (read > 3 && head[0] == 0xEF.toByte() && head[1] == 0xBB.toByte()) 3 else 0
            SIGNATURES.any { sig -> read - start >= sig.size && sig.indices.all { head[start + it] == sig[it] } }
        }
    }.getOrDefault(false)

    /** 실행 코드가 끝나고 덧붙인 데이터가 시작되는 위치. PE 파일이 아니면 null. */
    private fun overlayOffset(file: RandomAccessFile): Long? {
        if (file.length() < 64) return null
        if (file.readUnsignedByte() != 'M'.code || file.readUnsignedByte() != 'Z'.code) return null
        val pe = file.u32(60)
        if (file.u32(pe) != 0x4550L) return null
        val sections = file.u16(pe + 6)
        val table = pe + PE_HEADER + file.u16(pe + 20)
        return (0 until sections).maxOfOrNull { i ->
            val at = table + i * SECTION_SIZE
            file.u32(at + 16) + file.u32(at + 20)
        }
    }

    private fun RandomAccessFile.u16(at: Long): Int {
        seek(at)
        return readUnsignedByte() or (readUnsignedByte() shl 8)
    }

    private fun RandomAccessFile.u32(at: Long): Long = u16(at).toLong() or (u16(at + 2).toLong() shl 16)
}
