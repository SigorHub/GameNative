package app.gamenative.s24.session

import android.os.Build
import app.gamenative.s24.detect.Engine

/**
 * 프레임 상한을 자동으로 낮출 때 거치는 단계.
 *
 * 120Hz로 나누어떨어지지 않는 45와 23은 쓰지 않는다. 구형 2D 엔진은 프레임을 낮추면 게임 속도가
 * 느려질 수 있어 낮추지 않는다.
 */
object FpsPolicy {
    private const val S24_ULTRA_MODEL = "SM-S928"
    private val STEPS = listOf(60, 40, 30)

    // 실행 중인 게임은 하나뿐이다. AdaptiveFpsCap은 화면이나 엔진을 모르므로 여기서 넘겨받는다.
    @Volatile
    private var engine: Engine? = null

    @Volatile
    private var panelHz: Int = 120

    fun isS24Ultra(): Boolean = Build.MODEL.orEmpty().startsWith(S24_ULTRA_MODEL)

    fun startSession(engineName: String?, panelHz: Int) {
        engine = Engine.fromName(engineName)
        this.panelHz = panelHz
    }

    fun ladder(userCap: Int): List<Int> = ladder(userCap, engine, panelHz)

    /** [engine]이 null이면 자동 설정을 거치지 않은 게임(스팀 등)이다. */
    fun ladder(userCap: Int, engine: Engine?, panelHz: Int): List<Int> {
        if (engine != null && engine != Engine.UNITY && engine != Engine.UNREAL) return listOf(userCap)
        val lower = STEPS.filter { it < userCap && (it != 40 || panelHz >= 120) }
        return listOf(userCap) + lower
    }
}
