package app.gamenative.s24

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.gamenative.inputcontrols.ControlProfileService
import app.gamenative.s24.detect.Engine
import app.gamenative.s24.input.TouchPresets
import app.gamenative.s24.profile.PresetTable
import app.gamenative.utils.ContainerUtils
import com.winlator.container.Container
import com.winlator.container.ContainerData
import com.winlator.core.DefaultVersion
import com.winlator.core.envvars.EnvVars
import com.winlator.inputcontrols.InputControlsManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

// UT-06
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class PresetTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val base = ContainerData(
        screenSize = "1920x1080",
        envVars = Container.DEFAULT_ENV_VARS,
        containerVariant = Container.BIONIC,
        drives = "A:/games/x",
    )

    @Test
    fun keepsExistingEnvVars() {
        val before = EnvVars(Container.DEFAULT_ENV_VARS)
        val after = EnvVars(PresetTable.wine(base, Engine.UNITY, "Hero.exe").envVars)
        before.forEach { assertEquals(it, before.get(it), after.get(it)) }
        assertEquals("dxvk.numCompilerThreads=3", after.get("DXVK_CONFIG"))
    }

    @Test
    fun doesNotReplaceUserDxvkConfig() {
        assertEquals("DXVK_CONFIG=mine", PresetTable.mergeEnvVars("DXVK_CONFIG=mine", mapOf("DXVK_CONFIG" to "other")))
    }

    @Test
    fun everyLanguageMapsToItsLocale() {
        Engine.entries.forEach { engine ->
            val locale = ContainerUtils.mapLanguageToLocale(PresetTable.of(engine).language)
            val expected = if (engine == Engine.UNITY || engine == Engine.UNREAL || engine == Engine.OTHER) "ko_KR.utf8" else "ja_JP.utf8"
            assertEquals("$engine", expected, locale)
        }
    }

    @Test
    fun winePresetChangesOnlyItsOwnFields() {
        val rm2k = PresetTable.wine(base, Engine.RM2K, "RPG_RT.exe")
        assertEquals("640x480", rm2k.screenSize)
        assertEquals("cnc-ddraw", rm2k.dxwrapper)
        assertEquals("RPG_RT.exe", rm2k.executablePath)
        assertEquals("auto", rm2k.suspendPolicy)
        assertTrue(rm2k.touchscreenMode)
        assertEquals(base.drives, rm2k.drives)
        assertEquals(Container.BIONIC, rm2k.containerVariant)
        assertEquals(30, PresetTable.of(Engine.UNITY).fpsCap)
    }

    @Test
    fun switchesBetweenWebViewAndWine() {
        val web = PresetTable.webView(base, Engine.MV, "")
        assertEquals(Container.CONTAINER_VARIANT_HTML5, web.containerVariant)
        val wine = PresetTable.wine(web, Engine.MV, "Game.exe")
        assertEquals(Container.DEFAULT_VARIANT, wine.containerVariant)
        assertEquals("japanese", wine.language)
    }

    @Test
    fun touchPresetIsAppliedAsAGameCopy() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val manager = InputControlsManager(context)
        assertTrue(manager.getProfiles(false).map { it.name }.containsAll(listOf(TouchPresets.RPG_4_3, TouchPresets.RPG_16_9)))

        val container = Container("s24-touch").apply { rootDir = temp.newFolder("container") }
        TouchPresets.apply(context, container, Engine.RGSS3)

        val applied = InputControlsManager(context).getProfile(container.getExtra("profileId").toInt())!!
        assertFalse(applied.isListed)
        val elements = ControlProfileService.readProfileJson(context, applied).getJSONArray("elements")
        assertEquals(5, elements.length())
        assertEquals("KEY_Z", elements.getJSONObject(1).getJSONArray("bindings").getString(0))
    }

    @Test
    fun leavingWebUsesTheVariantFoundOnTheDevice() {
        val before = DefaultVersion.VARIANT
        try {
            DefaultVersion.VARIANT = Container.BIONIC
            val web = ContainerData(containerVariant = Container.CONTAINER_VARIANT_HTML5)
            assertEquals(Container.BIONIC, PresetTable.wine(web, Engine.MV, "Game.exe").containerVariant)
            val broken = ContainerData(containerVariant = Container.GLIBC, wineVersion = "proton-11.0-2-arm64ec-13")
            assertEquals(Container.BIONIC, PresetTable.wine(broken, Engine.MV, "Game.exe").containerVariant)
            assertEquals("--disable-gpu", PresetTable.launchArgs(Engine.MV))
        } finally {
            DefaultVersion.VARIANT = before
        }
    }
}
