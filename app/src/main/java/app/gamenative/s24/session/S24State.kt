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
    private const val KEY_SESSION = "activeSession"

    private fun prefs(context: Context) = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun setLastApp(context: Context, appId: String) = prefs(context).edit().putString(KEY_LAST_APP, appId).apply()

    fun lastApp(context: Context): String? = prefs(context).getString(KEY_LAST_APP, null)

    /** 지금 켜져 있는 게임. 앱이 켜질 때 값이 남아 있으면 지난번에 게임 도중 꺼진 것이다. */
    fun activeSession(context: Context): String? = prefs(context).getString(KEY_SESSION, null)

    // 바로 뒤에 앱이 죽을 수 있으므로 apply가 아니라 commit으로 남긴다.
    @android.annotation.SuppressLint("ApplySharedPref")
    fun setActiveSession(context: Context, appId: String?) {
        prefs(context).edit().putString(KEY_SESSION, appId).commit()
    }

    /** 지난번 실행 결과. 메뉴에 보여 준다. */
    fun lastResult(context: Context, appId: String): String? = prefs(context).getString("result:$appId", null)

    fun setLastResult(context: Context, appId: String, result: String) =
        prefs(context).edit().putString("result:$appId", result).apply()

    /** 사용자가 직접 정한 엔진 이름. null이면 자동으로 판별한다. */
    fun manualEngine(context: Context, appId: String): String? = prefs(context).getString("engine:$appId", null)

    fun setManualEngine(context: Context, appId: String, name: String?) =
        prefs(context).edit().putString("engine:$appId", name).apply()

    /** 사용자가 직접 고른 실행 파일(게임 폴더 기준 경로). null이면 자동으로 정한다. */
    fun pickedExe(context: Context, appId: String): String? = prefs(context).getString("exe:$appId", null)

    fun setPickedExe(context: Context, appId: String, exe: String?) =
        prefs(context).edit().putString("exe:$appId", exe).apply()

    /** 처음 한 번만 참을 돌려준다. */
    fun firstTime(context: Context, key: String): Boolean {
        if (prefs(context).getBoolean("once:$key", false)) return false
        prefs(context).edit().putBoolean("once:$key", true).apply()
        return true
    }

    /** 다음 실행부터 WebView/전용 실행기 대신 Wine으로 돌린다. */
    fun requestWine(context: Context, appId: String) = prefs(context).edit().putBoolean(WINE_PREFIX + appId, true).apply()

    fun isWineRequested(context: Context, appId: String): Boolean = prefs(context).getBoolean(WINE_PREFIX + appId, false)

    fun clearWineRequest(context: Context, appId: String) = prefs(context).edit().remove(WINE_PREFIX + appId).apply()

    /** [Y91] 게임별 수동 실행기 지정 ("EASYRPG", "MKXPZ", "WEBVIEW", "WINE", null=자동). */
    fun runnerOverride(context: Context, appId: String): String? = prefs(context).getString("runner:$appId", null)

    fun setRunnerOverride(context: Context, appId: String, runnerId: String?) {
        val editor = prefs(context).edit()
        if (runnerId.isNullOrEmpty() || runnerId.equals("AUTO", ignoreCase = true)) {
            editor.remove("runner:$appId")
            editor.remove(WINE_PREFIX + appId)
        } else {
            editor.putString("runner:$appId", runnerId)
            if (runnerId.equals("WINE", ignoreCase = true)) {
                editor.putBoolean(WINE_PREFIX + appId, true)
            } else {
                editor.remove(WINE_PREFIX + appId)
            }
        }
        editor.apply()
    }
}
