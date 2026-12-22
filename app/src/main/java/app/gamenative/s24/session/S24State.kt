package app.gamenative.s24.session

import android.content.Context

/**
 * 게임 화면이 떠 있는 동안에는 컨테이너 파일을 다른 코드가 저장할 수 있어, 화면을 닫은 뒤 처리할 값은
 * 컨테이너가 아니라 여기에 둔다.
 */
object S24State {
    private const val FILE = "s24_state"
    private const val KEY_LAST_APP = "lastAppId"
    private const val WINE_PREFIX = "wine:"

    private fun prefs(context: Context) = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun setLastApp(context: Context, appId: String) = prefs(context).edit().putString(KEY_LAST_APP, appId).apply()

    fun lastApp(context: Context): String? = prefs(context).getString(KEY_LAST_APP, null)

    /** 다음 실행부터 WebView 대신 Wine으로 돌린다. */
    fun requestWine(context: Context, appId: String) = prefs(context).edit().putBoolean(WINE_PREFIX + appId, true).apply()

    fun isWineRequested(context: Context, appId: String): Boolean = prefs(context).getBoolean(WINE_PREFIX + appId, false)

    fun clearWineRequest(context: Context, appId: String) = prefs(context).edit().remove(WINE_PREFIX + appId).apply()
}
