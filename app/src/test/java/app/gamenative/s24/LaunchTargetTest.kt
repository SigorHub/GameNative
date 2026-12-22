package app.gamenative.s24

import app.gamenative.s24.detect.Engine
import app.gamenative.s24.detect.LaunchTargets
import app.gamenative.s24.detect.SelfExtractor
import app.gamenative.s24.input.PadLogic
import app.gamenative.s24.profile.AutoProfile
import app.gamenative.s24.profile.RgssSetup
import app.gamenative.s24.save.RegFile
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LaunchTargetTest {
    @get:Rule
    val tmp = TemporaryFolder()

    /** 섹션 하나짜리 최소 PE 뒤에 [overlay]를 붙인다. */
    private fun exe(name: String, overlay: ByteArray): File {
        val pe = ByteBuffer.allocate(512).order(ByteOrder.LITTLE_ENDIAN)
        pe.put(0, 'M'.code.toByte()).put(1, 'Z'.code.toByte()).putInt(60, 64)
        pe.putInt(64, 0x4550).putShort(70, 1).putShort(84, 0)
        pe.putInt(64 + 24 + 16, 312).putInt(64 + 24 + 20, 200)
        return File(tmp.root, name).apply { writeBytes(pe.array() + overlay) }
    }

    @Test
    fun recognisesSelfExtractingArchivesOnly() {
        assertTrue(SelfExtractor.isArchive(exe("cab.exe", "MSCF....data".toByteArray())))
        assertTrue(SelfExtractor.isArchive(exe("rar.exe", "Rar!....data".toByteArray())))
        assertFalse(SelfExtractor.isArchive(exe("plain.exe", ByteArray(0))))
        // NW.js 게임은 exe 뒤에 zip이 붙는다.
        assertFalse(SelfExtractor.isArchive(exe("nw.exe", "PK\u0003\u0004....".toByteArray())))
        assertFalse(SelfExtractor.isArchive(File(tmp.root, "text.exe").apply { writeText("not a program") }))
    }

    @Test
    fun prefersTheGameThatTheArchiveUnpacked() {
        exe("PALETTA.exe", "MSCF....data".toByteArray())
        assertEquals(listOf("PALETTA.exe"), AutoProfile.gameExes(tmp.root))
        exe("Game.exe", ByteArray(0))
        assertEquals(listOf("Game.exe"), AutoProfile.gameExes(tmp.root))
    }

    @Test
    fun offersHtmlFirstAndArchivesLast() {
        val files = listOf("Unpack.exe" to true, "setup.exe" to false, "bin/Game.exe" to false, "Game.exe" to false)
        assertEquals(
            listOf(null, "Game.exe", "bin/Game.exe", "setup.exe", "Unpack.exe"),
            LaunchTargets.build(Engine.MV, files).map { it.exe },
        )
        assertEquals("Game.exe", LaunchTargets.build(Engine.OTHER, files).first().exe)
    }

    @Test
    fun registersTheRtpThatTheGameAsksFor() {
        assertEquals(listOf("RPGVXAce"), RgssSetup.names(Engine.RGSS3, "[Game]\r\nRTP=RPGVXAce\r\n"))
        assertEquals(listOf("Standard"), RgssSetup.names(Engine.RGSS1, "RTP1=Standard\nRTP2=\nRTP3="))
        assertEquals(emptyList<String>(), RgssSetup.names(Engine.RGSS3, "RTP=..\\..\\x"))
        val reg = RegFile.parse("WINE REGISTRY Version 2\n")
        assertTrue(RgssSetup.register(reg, "RGSS3", "RPGVXAce"))
        assertEquals("C:\\Y91RTP\\RPGVXAce", reg.getString("Software\\Wow6432Node\\Enterbrain\\RGSS3\\RTP", "RPGVXAce"))
        assertFalse(RgssSetup.register(reg, "RGSS3", "RPGVXAce"))
        assertTrue(RgssSetup.useGdi(reg, "sub\\Game.exe"))
        assertEquals("gdi", reg.getString("Software\\Wine\\AppDefaults\\Game.exe\\Direct3D", "renderer"))
        assertFalse(RgssSetup.useGdi(reg, "Game.exe"))
    }

    @Test
    fun keepsOnlyTheCodecsThatTheSoundsUse() {
        val junk = "RIFF\u0000\u0000\u0000\u0000WAVEJUNK\u0003\u0000\u0000\u0000abc\u0000fmt \u0010\u0000\u0000\u0000\u0002\u0000"
        assertEquals(2, RgssSetup.wavFormat(junk.toByteArray(Charsets.ISO_8859_1)))
        assertEquals(null, RgssSetup.wavFormat("OggS".toByteArray()))
        val ini = "[drivers32]\nmsacm.imaadpcm=imaadp32.acm\nmsacm.msadpcm=msadp32.acm\nvidc.mrle=msrle32.dll\n"
        assertEquals("[drivers32]\nvidc.mrle=msrle32.dll\n", RgssSetup.systemIni(ini, setOf(1)))
        assertEquals("[drivers32]\nmsacm.msadpcm=msadp32.acm\nvidc.mrle=msrle32.dll\n", RgssSetup.systemIni(ini, setOf(1, 2)))
    }

    @Test
    fun crossPressesOneDirectionAndKeepsTheAxis() {
        assertEquals(0, PadLogic.cross(3f, 3f, 100f, 0))
        assertEquals(PadLogic.LEFT, PadLogic.cross(-60f, 55f, 100f, 0))
        assertEquals(PadLogic.LEFT, PadLogic.cross(-55f, 60f, 100f, PadLogic.LEFT))
        assertEquals(PadLogic.DOWN, PadLogic.cross(-40f, 60f, 100f, PadLogic.LEFT))
        assertEquals(PadLogic.RIGHT, PadLogic.cross(50f, 10f, 100f, PadLogic.LEFT))
    }

    @Test
    fun padReadsEightDirections() {
        assertEquals(0, PadLogic.directions(3f, 3f, 100f))
        assertEquals(PadLogic.UP, PadLogic.directions(10f, -80f, 100f))
        assertEquals(PadLogic.RIGHT, PadLogic.directions(80f, 20f, 100f))
        assertEquals(PadLogic.DOWN or PadLogic.LEFT, PadLogic.directions(-60f, 60f, 100f))
    }
}
