package app.gamenative.s24

import app.gamenative.s24.locale.FontSetup
import app.gamenative.s24.save.RegFile
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

// UT-07
class RegFileTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val sample = """
        WINE REGISTRY Version 2
        ;; All keys relative to \\User\\S-1-5-21-0-0-0-1000

        #arch=win64

        [Software\\Wine\\Fonts] 1700000000
        #time=1da0000000000
        "Codepages"="932,932"
        "LogPixels"=dword:00000060

        [Software\\Wine\\Fonts\\Replacements] 1700000001
        #time=1da0000000001
        "Tahoma"="Old \"Font\""
        "Binary"=hex:01,02,\
          03,04

        [Software\\Wine\\X11 Driver] 1700000002
        "Decorated"="N"
    """.trimIndent() + "\n"

    private val replacements = "Software\\Wine\\Fonts\\Replacements"

    @Test
    fun untouchedFileRoundTrips() {
        assertEquals(sample, RegFile.parse(sample).toText())
    }

    @Test
    fun readsExistingValues() {
        val reg = RegFile.parse(sample)
        assertEquals("932,932", reg.getString("Software\\Wine\\Fonts", "Codepages"))
        assertEquals("Old \"Font\"", reg.getString(replacements, "tahoma"))
        assertNull(reg.getString("Software\\Wine\\Fonts", "LogPixels"))
        assertNull(reg.getString("Software\\Missing", "x"))
    }

    @Test
    fun writesJapaneseNamesInWineFormat() {
        val reg = RegFile.parse(sample)
        reg.setString(replacements, "ＭＳ ゴシック", "BIZ UDGothic")
        reg.setString(replacements, "굴림", "NanumGothic")

        val text = reg.toText()
        assertTrue(text, text.contains("\"\\xff2d\\xff33 \\x30b4\\x30b7\\x30c3\\x30af\"=\"BIZ UDGothic\""))
        assertTrue(text.all { it.code < 128 })

        val reread = RegFile.parse(text)
        assertEquals("BIZ UDGothic", reread.getString(replacements, "ＭＳ ゴシック"))
        assertEquals("NanumGothic", reread.getString(replacements, "굴림"))
    }

    @Test
    fun changingOneSectionLeavesTheRestAlone() {
        val reg = RegFile.parse(sample)
        reg.setString(replacements, "Tahoma", "New")
        assertEquals(sample.replace("\"Old \\\"Font\\\"\"", "\"New\""), reg.toText())
    }

    @Test
    fun insertsBelowTheTimeLine() {
        val reg = RegFile.parse(sample)
        reg.setString(replacements, "MS Gothic", "BIZ UDGothic")
        val lines = reg.toText().lines()
        val time = lines.indexOf("#time=1da0000000001")
        assertEquals("\"MS Gothic\"=\"BIZ UDGothic\"", lines[time + 1])
    }

    @Test
    fun createsMissingSection() {
        val reg = RegFile.parse("WINE REGISTRY Version 2\n")
        reg.setString("Software\\New", "a\\b", "c")
        assertEquals("c", RegFile.parse(reg.toText()).getString("software\\new", "a\\b"))
        assertTrue(reg.toText().contains("[Software\\\\New] "))
    }

    @Test
    fun registersFontsInBothFiles() {
        val system = File(temp.root, "system.reg").apply { writeText("WINE REGISTRY Version 2\n") }
        val user = File(temp.root, "user.reg").apply { writeText(sample) }
        FontSetup.register(system, user, FontSetup.FONTS)

        assertEquals(
            "BIZUDGothic-Regular.ttf",
            RegFile.read(system).getString("Software\\Microsoft\\Windows NT\\CurrentVersion\\Fonts", "BIZ UDGothic (TrueType)"),
        )
        val reread = RegFile.read(user)
        assertEquals("BIZ UDMincho", reread.getString(replacements, "ＭＳ 明朝"))
        assertEquals("NanumGothic", reread.getString(replacements, "맑은 고딕"))
        assertEquals("N", reread.getString("Software\\Wine\\X11 Driver", "Decorated"))
    }
}
