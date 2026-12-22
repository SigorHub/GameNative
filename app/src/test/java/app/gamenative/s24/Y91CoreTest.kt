package app.gamenative.s24

import app.gamenative.s24.detect.Engine
import app.gamenative.s24.display.DisplayScaleMode
import app.gamenative.s24.optimize.Goal
import app.gamenative.s24.optimize.OptimizeRules
import app.gamenative.s24.optimize.SessionSummary
import app.gamenative.s24.optimize.Tuning
import app.gamenative.service.store.StoreAdapters
import app.gamenative.ui.enums.LibraryTab
import com.winlator.fexcore.FEXCorePreset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Y91CoreTest {

    @Test
    fun unusedStoresAreRemovedFromTabsAndAdapters() {
        assertTrue(StoreAdapters.all.isEmpty())
        val visible = LibraryTab.visibleEntries
        assertTrue(LibraryTab.STEAM in visible)
        assertTrue(LibraryTab.EPIC in visible)
        assertTrue(LibraryTab.LOCAL in visible)
        assertFalse(LibraryTab.GOG in visible)
        assertFalse(LibraryTab.AMAZON in visible)
        assertFalse(LibraryTab.EA in visible)
        assertFalse(LibraryTab.UBISOFT in visible)
        assertFalse(LibraryTab.RECOMMENDED in visible)
    }

    @Test
    fun optimizePreserves195To9AspectRatioWhenSteppingDown() {
        val tuning = Tuning("1950x900", 60, FEXCorePreset.PERFORMANCE)
        val summary = SessionSummary(
            tuning = tuning,
            seconds = 300,
            avgFps = 40f,
            low1Fps = 30f,
            first5Fps = 42f,
            last5Fps = 39f,
            gpuPct = 95,
            cpuPct = 50,
            maxHeadroom = 0.7f,
            maxBatteryC = 39f,
            at = 0L,
        )
        val step = OptimizeRules.next(Goal.PERFORMANCE, summary, Engine.UNITY, emptySet())
        assertNotNull(step)
        assertEquals("1560x720", step!!.to.screenSize)
    }

    @Test
    fun displayScaleModeCyclesFitFillStretch() {
        assertEquals(DisplayScaleMode.FILL, DisplayScaleMode.FIT.next())
        assertEquals(DisplayScaleMode.STRETCH, DisplayScaleMode.FILL.next())
        assertEquals(DisplayScaleMode.FIT, DisplayScaleMode.STRETCH.next())
    }
}
