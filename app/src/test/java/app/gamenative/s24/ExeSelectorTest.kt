package app.gamenative.s24

import app.gamenative.html5.fingerprint.InMemoryDirectoryRef
import app.gamenative.s24.detect.Engine
import app.gamenative.s24.detect.ExeChoice
import app.gamenative.s24.detect.ExeSelector
import org.junit.Assert.assertEquals
import org.junit.Test

class ExeSelectorTest {
    private fun select(engine: Engine, exes: List<String>, vararg others: String) =
        ExeSelector.select(engine, exes, InMemoryDirectoryRef((exes + others).toSet()))

    // UT-04
    @Test
    fun picksUnityGameOverCrashHandler() {
        assertEquals(
            ExeChoice.Chosen("Hero.exe"),
            select(Engine.UNITY, listOf("UnityCrashHandler64.exe", "Hero.exe"), "Hero_Data/level0"),
        )
        assertEquals(
            ExeChoice.Chosen("Hero.exe"),
            select(Engine.UNITY, listOf("Launcher.exe", "Hero.exe"), "Hero_Data/level0"),
        )
    }

    // UT-05
    @Test
    fun asksWhenSeveralRemain() {
        assertEquals(
            ExeChoice.NeedsPick(listOf("A.exe", "B.exe")),
            select(Engine.OTHER, listOf("A.exe", "B.exe", "vcredist_x86.exe", "Setup.exe")),
        )
    }

    @Test
    fun usesTheOnlyCandidate() {
        assertEquals(ExeChoice.Chosen("bin/Play.exe"), select(Engine.OTHER, listOf("bin/Play.exe", "Config.exe")))
    }

    @Test
    fun followsEnginePriority() {
        assertEquals(ExeChoice.Chosen("Game.exe"), select(Engine.WOLF, listOf("GamePro.exe", "Game.exe")))
        assertEquals(ExeChoice.Chosen("GamePro.exe"), select(Engine.WOLF, listOf("GamePro.exe", "Editor.exe")))
        assertEquals(ExeChoice.Chosen("rpg_rt.exe"), select(Engine.RM2K, listOf("Launcher.exe", "rpg_rt.exe")))
        assertEquals(ExeChoice.Chosen("Game.exe"), select(Engine.RGSS3, listOf("Game.exe", "Tool.exe")))
        assertEquals(ExeChoice.Chosen("nw.exe"), select(Engine.MV, listOf("nw.exe", "Other.exe")))
    }

    @Test
    fun handlesEmptyAndAllExcluded() {
        assertEquals(ExeChoice.None, select(Engine.OTHER, emptyList()))
        assertEquals(ExeChoice.NeedsPick(listOf("Setup.exe")), select(Engine.OTHER, listOf("Setup.exe")))
    }
}
