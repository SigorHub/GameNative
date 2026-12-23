package app.gamenative.s24

import app.gamenative.data.GameSource
import app.gamenative.html5.fingerprint.JavaFileDirectoryRef
import app.gamenative.s24.detect.Engine
import app.gamenative.s24.detect.EngineDetector
import app.gamenative.s24.detect.ExeChoice
import app.gamenative.s24.detect.ExeSelector
import app.gamenative.s24.profile.HookDllGuard
import app.gamenative.s24.profile.PresetTable
import app.gamenative.s24.profile.UnrealTuner
import app.gamenative.s24.save.SaveBackup
import app.gamenative.utils.RedistComponents
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class UnrealAndHookGuardTest {
    @get:Rule
    val temp = TemporaryFolder()

    private fun touch(root: File, rel: String, content: String = "x"): File =
        File(root, rel).apply {
            parentFile!!.mkdirs()
            writeText(content)
        }

    @Test
    fun detectsUnrealEngineAndAutoSelectsLauncherExe() {
        val game = temp.newFolder("ue_game")
        touch(game, "SampleUEGame.exe")
        touch(game, "Engine/Extras/Redist/en-us/UE4PrereqSetup_x64.exe")
        touch(game, "SampleUEGame/Binaries/Win64/SampleUEGame-Win64-Shipping.exe")

        val detection = EngineDetector.detect(game)
        assertEquals(Engine.UNREAL, detection.engine)

        val choice = ExeSelector.select(
            Engine.UNREAL,
            listOf(
                "SampleUEGame.exe",
                "Engine/Extras/Redist/en-us/UE4PrereqSetup_x64.exe",
                "SampleUEGame/Binaries/Win64/SampleUEGame-Win64-Shipping.exe",
            ),
            JavaFileDirectoryRef(game),
        )
        assertEquals(ExeChoice.Chosen("SampleUEGame.exe"), choice)
        assertEquals("-dx11", PresetTable.launchArgs(Engine.UNREAL))
    }

    @Test
    fun enablesVcrun2022ForUnrealGamesWithOrWithoutPrereqExe() {
        val withPrereq = temp.newFolder("ue_prereq")
        val prereq = touch(withPrereq, "Engine/Extras/Redist/en-us/UE4PrereqSetup_x64.exe")
        val plan1 = RedistComponents.planFor(GameSource.CUSTOM_GAME, withPrereq)!!
        assertEquals(listOf(prereq), plan1.installers)
        assertTrue("vcrun2022" in plan1.components)
        assertTrue("direct3d" in plan1.components)
        assertTrue("xaudio" in plan1.components)

        val stripped = temp.newFolder("ue_stripped")
        touch(stripped, "MyGame/Binaries/Win64/MyGame-Win64-Shipping.exe")
        val plan2 = RedistComponents.planFor(GameSource.CUSTOM_GAME, stripped)!!
        assertTrue("vcrun2022" in plan2.components)
        assertTrue("direct3d" in plan2.components)
        assertTrue("xaudio" in plan2.components)
    }

    @Test
    fun quarantinesSpecialKDxgiWithoutTouchingLegitDlls() {
        val game = temp.newFolder("ue_sk")
        val skDll = touch(game, "SampleUEGame/Binaries/Win64/dxgi.dll", "binary")
        touch(
            game,
            "SampleUEGame/Binaries/Win64/dxgi.ini",
            """
            [Compatibility.General]
            UsingWINE=false
            [SpecialK.System]
            Version=22.6.18.1
            """.trimIndent(),
        )
        val legitDll = touch(game, "SampleUEGame/Binaries/Win64/tbb12.dll", "normal dll")
        val unrelatedDxgi = touch(game, "Other/dxgi.dll", "small non-sk dll")

        val quarantined = HookDllGuard.quarantineIncompatibleHooks(game)
        assertEquals(1, quarantined.size)
        assertEquals("dxgi.dll", quarantined.first().originalName)
        assertFalse(skDll.exists())
        assertTrue(File(game, "SampleUEGame/Binaries/Win64/dxgi.dll.y91_disabled").isFile)
        assertTrue(legitDll.isFile)
        assertTrue(unrelatedDxgi.isFile)

        // Second pass must be idempotent
        assertTrue(HookDllGuard.quarantineIncompatibleHooks(game).isEmpty())
    }

    @Test
    fun quarantinesSpecialKByBinarySignatureEvenWithoutIni() {
        val game = temp.newFolder("sk_no_ini")
        val skDll = File(game, "Game/Binaries/Win64/dxgi.dll").apply {
            parentFile!!.mkdirs()
            val payload = ByteArray(600 * 1024)
            val marker = "SpecialK.System".toByteArray(Charsets.US_ASCII)
            System.arraycopy(marker, 0, payload, 512 * 1024, marker.size)
            writeBytes(payload)
        }

        val quarantined = HookDllGuard.quarantineIncompatibleHooks(game)
        assertEquals(1, quarantined.size)
        assertFalse(skDll.exists())
        assertTrue(quarantined.first().backupFile.isFile)
    }

    @Test
    fun resolvesUnrealSaveProjectNameAndNormalizesImportedSavePaths() {
        val game = temp.newFolder("ue_save")
        touch(game, "SampleUEGame.exe")
        touch(game, "Engine/Binaries/Win64/x.dll")
        touch(game, "SampleUEGame/Binaries/Win64/SampleUEGame-Win64-Shipping.exe")
        touch(game, "SampleUEGame/Content/Paks/SampleUEGame-WindowsNoEditor.pak")

        assertEquals("SampleUEGame", SaveBackup.detectUnrealProjectName(game))
        assertEquals(
            "Slot1/Player.sav",
            SaveBackup.normalizeImportedRelativePath("SampleUEGame/Saved/SaveGames/Slot1/Player.sav"),
        )
        assertEquals(
            "Persistent.sav",
            SaveBackup.normalizeImportedRelativePath("SaveGames/Persistent.sav"),
        )
        assertEquals(
            "Settings.sav",
            SaveBackup.normalizeImportedRelativePath("Settings.sav"),
        )
        assertEquals("", SaveBackup.normalizeImportedRelativePath("../escape.sav"))
    }

    @Test
    fun writesUnrealScalabilityConfigsWithoutClobberingOtherSettings() {
        val cfgDir = temp.newFolder("ue_cfg")
        File(cfgDir, "GameUserSettings.ini").writeText(
            "[CustomSection]\r\nMyKey=KeepMe\r\n\r\n[ScalabilityGroups]\r\nsg.ShadowQuality=3\r\n",
        )
        UnrealTuner.writeConfigFiles(cfgDir, UnrealTuner.Profile.PERFORMANCE, 975, 450)

        val gus = File(cfgDir, "GameUserSettings.ini").readText()
        val scal = File(cfgDir, "Scalability.ini").readText()
        assertTrue("MyKey=KeepMe" in gus)
        assertTrue("sg.ResolutionQuality=60.000000" in gus)
        assertTrue("ResolutionSizeX=975" in gus)
        assertTrue("sg.ShadowQuality=0" in gus)
        assertTrue("[PostProcessQuality@0]" in scal)
        assertTrue("r.VolumetricFog=0" in scal)
        assertTrue("r.SSR.Quality=0" in scal)
    }
}
