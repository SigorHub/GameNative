package app.gamenative.s24

import app.gamenative.s24.locale.FontSetup
import app.gamenative.s24.locale.FontSetup.SystemFont
import app.gamenative.s24.locale.SfntNames
import app.gamenative.s24.save.RegFile
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class FontSetupTest {
    @get:Rule
    val temp = TemporaryFolder()

    /** 이름 표만 있는 최소한의 폰트. [names]는 (언어, 이름) 목록. */
    private fun face(fileOffset: Int, names: List<Pair<Int, String>>): ByteArray {
        val bytes = ByteArrayOutputStream()
        val out = DataOutputStream(bytes)
        out.writeInt(0x00010000)
        out.writeShort(1)
        repeat(3) { out.writeShort(0) }
        out.writeInt(0x6E616D65)
        out.writeInt(0)
        out.writeInt(fileOffset + 28)
        out.writeInt(0)
        out.writeShort(0)
        out.writeShort(names.size)
        out.writeShort(6 + 12 * names.size)
        var offset = 0
        names.forEach { (language, name) ->
            listOf(3, 1, language, 1, name.length * 2, offset).forEach { out.writeShort(it) }
            offset += name.length * 2
        }
        names.forEach { (_, name) -> out.write(name.toByteArray(Charsets.UTF_16BE)) }
        return bytes.toByteArray()
    }

    private fun font(name: String, vararg names: Pair<Int, String>): File =
        File(temp.root, name).apply { writeBytes(face(0, names.toList())) }

    private fun collection(name: String, vararg families: String): File {
        val header = 12 + 4 * families.size
        val offsets = mutableListOf<Int>()
        val body = ByteArrayOutputStream()
        families.forEach {
            offsets += header + body.size()
            body.write(face(header + body.size(), listOf(0x409 to it)))
        }
        val bytes = ByteArrayOutputStream()
        val out = DataOutputStream(bytes)
        out.writeInt(0x74746366)
        out.writeInt(0x00010000)
        out.writeInt(families.size)
        offsets.forEach { out.writeInt(it) }
        out.write(body.toByteArray())
        return File(temp.root, name).apply { writeBytes(bytes.toByteArray()) }
    }

    @Test
    fun readsEnglishNameFirst() {
        val file = font("a.ttf", 0x411 to "メイリオ", 0x409 to "Meiryo", 0x412 to "메이리오")
        assertEquals(listOf("Meiryo"), SfntNames.families(file))
    }

    @Test
    fun readsEveryFaceOfACollection() {
        val file = collection("a.ttc", "Noto Sans CJK JP", "Noto Sans CJK KR")
        assertEquals(listOf("Noto Sans CJK JP", "Noto Sans CJK KR"), SfntNames.families(file))
    }

    @Test
    fun mapsWindowsFontsToSystemFonts() {
        val sans = collection("NotoSansCJK-Regular.ttc", "Noto Sans CJK JP", "Noto Sans CJK KR", "Noto Sans Mono CJK JP", "Noto Sans Mono CJK KR")
        val serif = collection("NotoSerifCJK-Regular.ttc", "Noto Serif CJK JP", "Noto Serif CJK KR")
        val bold = font("Bold.otf", 0x409 to "Wrong")
        val plan = FontSetup.plan(
            listOf(
                SystemFont(bold, 0, 700, setOf("ja", "ko")),
                SystemFont(serif, 0, 400, setOf("ja")),
                SystemFont(serif, 1, 400, setOf("ko")),
                SystemFont(sans, 0, 400, setOf("ja")),
                SystemFont(sans, 1, 400, setOf("ko")),
            ),
        )
        assertEquals(setOf(sans, serif), plan.links.values.toSet())
        assertEquals("Noto Sans Mono CJK JP", plan.replacements["ＭＳ ゴシック"])
        assertEquals("Noto Sans CJK JP", plan.replacements["MS PGothic"])
        assertEquals("Noto Serif CJK JP", plan.replacements["ＭＳ 明朝"])
        assertEquals("Noto Sans Mono CJK KR", plan.replacements["굴림체"])
        assertEquals("Noto Sans CJK KR", plan.replacements["맑은 고딕"])
        assertEquals("Noto Serif CJK KR", plan.replacements["바탕"])
    }

    @Test
    fun usesTheSansFontWhenNothingElseExists() {
        val sans = font("Korean.ttf", 0x409 to "SamsungKorean")
        val plan = FontSetup.plan(listOf(SystemFont(sans, 0, 400, setOf("ko"))))
        assertEquals(setOf("SamsungKorean"), plan.replacements.values.toSet())
        assertTrue("MS Gothic" !in plan.replacements)
    }

    @Test
    fun nothingToDoWithoutFonts() {
        assertTrue(FontSetup.plan(emptyList()).links.isEmpty())
    }

    @Test
    fun registerKeepsOtherSettings() {
        val user = File(temp.root, "user.reg").apply {
            writeText("WINE REGISTRY Version 2\n\n[Software\\\\Wine\\\\X11 Driver] 1700000002\n\"Decorated\"=\"N\"\n")
        }
        FontSetup.register(user, FontSetup.Plan(emptyMap(), mapOf("ＭＳ 明朝" to "Noto Serif CJK JP")))
        val reread = RegFile.read(user)
        assertEquals("Noto Serif CJK JP", reread.getString("Software\\Wine\\Fonts\\Replacements", "ＭＳ 明朝"))
        assertEquals("N", reread.getString("Software\\Wine\\X11 Driver", "Decorated"))
    }
}
