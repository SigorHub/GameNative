package app.gamenative.gamefixes

import androidx.test.core.app.ApplicationProvider
import com.winlator.container.Container
import com.winlator.core.WineRegistryEditor
import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class PrincessMaker2FixTest {
    private val pm2Key = "Software\\Wine\\AppDefaults\\pm2.exe\\Direct3D"
    private val globalKey = "Software\\Wine\\Direct3D"

    @Test
    fun setsGdiForPm2Only_andIsRepeatable() {
        val root = Files.createTempDirectory("pm2fix").toFile()
        try {
            val reg = File(root, ".wine/user.reg").apply { parentFile!!.mkdirs() }
            reg.writeText("WINE REGISTRY Version 2\n\n[Software\\\\Wine\\\\Direct3D] 1\n\"renderer\"=\"gl\"\n")
            val container = Container("STEAM_523000").apply { rootDir = root }
            repeat(2) {
                assertTrue(STEAM_Fix_523000.apply(ApplicationProvider.getApplicationContext(), "523000", "", "A:\\", container))
            }
            WineRegistryEditor(reg).use {
                assertEquals("gdi", it.getStringValue(pm2Key, "renderer", null))
                assertEquals("gl", it.getStringValue(globalKey, "renderer", null))
            }
            assertEquals(1, reg.readText().split("pm2.exe").size - 1)
        } finally {
            root.deleteRecursively()
        }
    }
}
