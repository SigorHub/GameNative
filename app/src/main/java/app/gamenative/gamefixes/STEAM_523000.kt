package app.gamenative.gamefixes

import android.content.Context
import app.gamenative.data.GameSource
import com.winlator.container.Container
import com.winlator.core.WineRegistryEditor
import java.io.File
import timber.log.Timber

private const val PM2_DIRECT3D_KEY = "Software\\Wine\\AppDefaults\\pm2.exe\\Direct3D"

/**
 * Princess Maker 2 Refine (Steam)
 *
 * The game sets up DirectDraw but then draws every screen with GDI straight into its window.
 * wined3d's GL/Vulkan renderers put an opaque child window over the client area, which hides all
 * of it: a black screen with the game running fine underneath. renderer=gdi presents through GDI
 * and creates no such child. Scoped to pm2.exe so the container's own renderer setting is kept.
 */
val STEAM_Fix_523000: KeyedGameFix = object : KeyedGameFix {
    override val gameSource = GameSource.STEAM
    override val gameId = "523000"

    override fun apply(
        context: Context,
        gameId: String,
        installPath: String,
        installPathWindows: String,
        container: Container,
    ): Boolean = try {
        val userRegFile = File(container.rootDir, ".wine/user.reg")
        if (!userRegFile.isFile) {
            userRegFile.parentFile?.mkdirs()
            userRegFile.writeText("WINE REGISTRY Version 2\n\n")
        }
        WineRegistryEditor(userRegFile).use { editor ->
            editor.setCreateKeyIfNotExist(true)
            if (editor.getStringValue(PM2_DIRECT3D_KEY, "renderer", null) != "gdi") {
                editor.setStringValue(PM2_DIRECT3D_KEY, "renderer", "gdi")
            }
        }
        true
    } catch (e: Exception) {
        Timber.tag("GameFixes").e(e, "Failed to apply Princess Maker 2 renderer fix")
        false
    }
}
