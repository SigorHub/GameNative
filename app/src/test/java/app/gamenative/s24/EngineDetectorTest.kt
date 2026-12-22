package app.gamenative.s24

import app.gamenative.html5.fingerprint.InMemoryDirectoryRef
import app.gamenative.s24.detect.Engine
import app.gamenative.s24.detect.EngineDetector
import app.gamenative.s24.detect.GameRoot
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class EngineDetectorTest {
    @get:Rule
    val temp = TemporaryFolder()

    private fun detect(vararg files: String) = EngineDetector.detect(InMemoryDirectoryRef(files.toSet())).engine

    private fun detectIni(name: String, text: String) =
        EngineDetector.detect(InMemoryDirectoryRef.fromContents(mapOf(name to text)))

    // UT-01
    @Test
    fun detectsEveryEngine() {
        assertEquals(Engine.MZ, detect("Game.exe", "js/rmmz_core.js", "data/System.json"))
        assertEquals(Engine.MV, detect("Game.exe", "www/js/rpg_core.js", "www/data/System.json"))
        assertEquals(Engine.RM2K, detect("RPG_RT.exe", "RPG_RT.ldb", "Map0001.lmu"))
        assertEquals(Engine.RGSS1, detect("Game.exe", "Game.rgssad"))
        assertEquals(Engine.RGSS2, detect("Game.exe", "Game.rgss2a"))
        assertEquals(Engine.RGSS3, detect("Game.exe", "Game.rgss3a"))
        assertEquals(Engine.WOLF, detect("Game.exe", "Data.wolf"))
        assertEquals(Engine.WOLF, detect("Game.exe", "Data/BasicData.wolf"))
        assertEquals(Engine.WOLF, detect("Game.exe", "Data/BasicData/Game.dat"))
        assertEquals(Engine.UNITY, detect("Hero.exe", "UnityPlayer.dll", "Hero_Data/globalgamemanagers"))
        assertEquals(Engine.UNITY, detect("Hero.exe", "Hero_Data/mainData"))
        assertEquals(Engine.OTHER, detect("Game.exe", "data.pak"))
    }

    @Test
    fun ignoresCase() {
        assertEquals(Engine.RM2K, detect("rpg_rt.EXE"))
        assertEquals(Engine.RGSS3, detect("GAME.RGSS3A"))
        assertEquals(Engine.WOLF, detect("game.exe", "DATA/MapData.WOLF"))
        assertEquals(Engine.UNITY, detect("HERO.EXE", "Hero_data/level0"))
    }

    // UT-02
    @Test
    fun unpairedDataFolderIsNotUnity() {
        assertEquals(Engine.OTHER, detect("Game.exe", "Save_Data/slot1.sav"))
    }

    // UT-02
    @Test
    fun mzWinsOverMv() {
        assertEquals(Engine.MZ, detect("js/rmmz_core.js", "data/System.json", "www/js/rpg_core.js"))
    }

    // UT-03
    @Test
    fun detectsRgssFromIniAlone() {
        assertEquals(Engine.RGSS1, detectIni("Game.ini", "[Game]\r\nLibrary=RGSS104E.dll\r\n").engine)
        assertEquals(Engine.RGSS2, detectIni("Game.ini", "[Game]\r\nLibrary=RGSS202E.dll\r\n").engine)
        assertEquals(Engine.RGSS3, detectIni("Game.ini", "[Game]\r\nlibrary = System\\RGSS301.dll\r\n").engine)
        assertEquals(Engine.OTHER, detectIni("Game.ini", "[Game]\r\nTitle=RGSS301\r\n").engine)
    }

    @Test
    fun reportsRtpNeed() {
        assertTrue(detectIni("Game.ini", "Library=RGSS104E.dll\nRTP1=Standard\nRTP2=\n").needsRtp)
        assertFalse(detectIni("Game.ini", "Library=RGSS104E.dll\nRTP1=\nRTP2=\n").needsRtp)
        assertTrue(detectIni("Game.ini", "Library=System\\RGSS301.dll\nRTP=RPGVXAce\n").needsRtp)
        assertFalse(detectIni("Game.ini", "Library=System\\RGSS301.dll\nRTP=\n").needsRtp)

        val full = InMemoryDirectoryRef(
            setOf("RPG_RT.exe", "RPG_RT.ini"),
            mapOf("RPG_RT.ini" to "[RPG_RT]\nFullPackageFlag=1\n"),
        )
        assertFalse(EngineDetector.detect(full).needsRtp)
        assertTrue(EngineDetector.detect(InMemoryDirectoryRef(setOf("RPG_RT.exe"))).needsRtp)
    }

    @Test
    fun fileOverloadMatchesDirectoryRefOverload() {
        val root = temp.newFolder("mv")
        touch(root, "Game.exe")
        touch(root, "www/js/rpg_core.js")
        assertEquals(Engine.MV, EngineDetector.detect(root).engine)

        val wolf = temp.newFolder("wolf")
        touch(wolf, "Game.exe")
        touch(wolf, "Data/BasicData.wolf")
        assertEquals(Engine.WOLF, EngineDetector.detect(wolf).engine)
    }

    @Test
    fun stepsIntoSingleNestedFolderOnlyWhenNeeded() {
        val nested = temp.newFolder("nested")
        touch(nested, "Hero/Hero.exe")
        assertEquals(File(nested, "Hero"), GameRoot.resolve(nested))

        val direct = temp.newFolder("direct")
        touch(direct, "Game.exe")
        touch(direct, "Data/BasicData.wolf")
        assertEquals(direct, GameRoot.resolve(direct))

        val webOnly = temp.newFolder("webOnly")
        touch(webOnly, "www/js/rpg_core.js")
        assertEquals(webOnly, GameRoot.resolve(webOnly))

        val several = temp.newFolder("several")
        touch(several, "A/a.exe")
        touch(several, "B/b.exe")
        assertEquals(several, GameRoot.resolve(several))
    }

    private fun touch(root: File, path: String) = File(root, path).run {
        parentFile!!.mkdirs()
        writeText("")
    }
}
