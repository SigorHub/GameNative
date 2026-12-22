package app.gamenative.utils

import app.gamenative.service.store.StoreGames
import android.content.Context
import app.gamenative.service.SteamService
import app.gamenative.service.amazon.AmazonService
import app.gamenative.service.epic.EpicService
import app.gamenative.service.gog.GOGService

object PlatformAuthUtils {
    // [Y91] Steam and Epic only.
    fun isSignedInToAnyPlatform(context: Context): Boolean =
        SteamService.isLoggedIn ||
        EpicService.hasStoredCredentials(context)
}
