package app.gamenative.s24.optimize

import app.gamenative.s24.detect.Engine
import com.winlator.container.Container
import com.winlator.fexcore.FEXCorePreset
import org.json.JSONObject

enum class Goal(val label: String) {
    BALANCED("균형 (추천)"),
    PERFORMANCE("부드러움 먼저"),
    COOL("발열·배터리 먼저"),
}

/** Optimize가 바꾸는 설정 세 가지. [fpsCap] 0은 제한 없음. */
data class Tuning(val screenSize: String, val fpsCap: Int, val fexPreset: String) {
    fun toJson(): JSONObject = JSONObject().put("screenSize", screenSize).put("fpsCap", fpsCap).put("fexPreset", fexPreset)

    companion object {
        private const val DEFAULT_CAP = 60

        fun fromJson(json: JSONObject) =
            Tuning(json.getString("screenSize"), json.getInt("fpsCap"), json.getString("fexPreset"))

        fun of(container: Container): Tuning {
            val limited = container.getExtra("fpsLimiterEnabled").lowercase() !in setOf("false", "0")
            val cap = container.getExtra("fpsLimiterTarget").toFloatOrNull()?.toInt()?.takeIf { it > 0 } ?: DEFAULT_CAP
            return Tuning(container.screenSize, if (limited) cap else 0, container.fexCorePreset)
        }
    }
}

data class Step(val key: String, val to: Tuning, val reason: String)

/**
 * 측정 요약을 보고 다음에 바꿀 것 하나를 고른다. 한 번에 하나만 바꿔야 무엇이 효과가 있었는지 알 수 있다.
 * 안드로이드 기능을 쓰지 않는 순수 계산이다.
 */
object OptimizeRules {
    const val MIN_SECONDS = 180
    private const val GOOD_SHARE = 0.92f
    private const val FULL_SHARE = 0.97f
    private const val MIN_GAIN = 1.03f
    private const val GPU_BUSY = 85
    private const val LONG_SESSION_SEC = 900
    private const val FEX = "FEX"
    private const val SCREEN = "SCREEN"
    private const val FPS = "FPS"
    private const val FPS_UP = "FPS_UP"

    private val CAPS = listOf(60, 40, 30)
    private val SCREENS_16_9 = listOf(1920 to 1080, 1600 to 900, 1280 to 720, 960 to 544)
    // [Y91] Keep S24U 19.5:9 aspect ratio when Optimize steps resolution down.
    private val SCREENS_19_5_9 = listOf(2340 to 1080, 1950 to 900, 1560 to 720, 1170 to 540)

    /** 구형 2D 엔진은 FPS를 낮추면 게임 자체가 느려질 수 있어 건드리지 않는다. null은 스팀 같은 스토어 게임이다. */
    private fun canChangeFps(engine: Engine?) = engine == null || engine == Engine.UNITY

    fun isHot(goal: Goal, s: SessionSummary): Boolean {
        val margin = if (goal == Goal.COOL) 3f else 0f
        val dropped = s.seconds >= LONG_SESSION_SEC && s.last5Fps < s.first5Fps * 0.85f
        return s.maxBatteryC >= 43f - margin || s.maxHeadroom >= 0.95f - margin / 30f || dropped
    }

    fun share(s: SessionSummary): Float = s.avgFps / targetOf(s.tuning)

    private fun targetOf(t: Tuning): Int = if (t.fpsCap in 1..60) t.fpsCap else 60

    fun next(goal: Goal, s: SessionSummary, engine: Engine?, rejected: Set<String>): Step? {
        val t = s.tuning
        val short = share(s) < GOOD_SHARE
        val candidates = when {
            isHot(goal, s) && goal == Goal.PERFORMANCE -> listOf(screenDown(t, HEAT), fpsDown(t, engine, HEAT))
            isHot(goal, s) -> listOf(fpsDown(t, engine, HEAT), screenDown(t, HEAT))
            short && s.gpuPct >= GPU_BUSY ->
                listOf(screenDown(t, "그래픽 처리가 밀려서"), fpsDown(t, engine, UNEVEN).takeIf { goal != Goal.PERFORMANCE })
            short -> listOf(fexFaster(t), fpsDown(t, engine, UNEVEN).takeIf { goal != Goal.PERFORMANCE })
            share(s) >= FULL_SHARE && hasRoom(goal, s) -> listOf(fpsUp(t, engine))
            else -> emptyList()
        }
        return candidates.filterNotNull().firstOrNull { it.key !in rejected }
    }

    /** 바꾼 뒤의 기록이 나아졌으면 true. false면 되돌린다. */
    fun worked(goal: Goal, key: String, before: SessionSummary, after: SessionSummary): Boolean {
        val faster = after.avgFps >= before.avgFps * MIN_GAIN
        return when (key.substringBefore(':')) {
            FEX -> faster
            SCREEN -> if (isHot(goal, before)) after.maxHeadroom <= before.maxHeadroom + 0.02f else faster
            FPS -> share(after) >= share(before) - 0.05f
            FPS_UP -> share(after) >= GOOD_SHARE && !isHot(goal, after)
            else -> true
        }
    }

    fun describe(t: Tuning): String {
        val cap = if (t.fpsCap > 0) "FPS ${t.fpsCap}" else "FPS 제한 없음"
        val fex = if (t.fexPreset == FEXCorePreset.PERFORMANCE) " · CPU 번역 빠르게" else ""
        return "화면 ${t.screenSize} · $cap$fex"
    }

    private const val HEAT = "폰이 뜨거워져서"
    private const val UNEVEN = "FPS가 들쭉날쭉해서"

    private fun hasRoom(goal: Goal, s: SessionSummary): Boolean {
        val gpuLimit = when (goal) {
            Goal.PERFORMANCE -> 70
            Goal.BALANCED -> 50
            Goal.COOL -> return false
        }
        return s.gpuPct in 0 until gpuLimit && s.maxHeadroom < 0.85f && s.maxBatteryC < 40f
    }

    private fun fpsDown(t: Tuning, engine: Engine?, why: String): Step? {
        if (!canChangeFps(engine)) return null
        val current = if (t.fpsCap <= 0) Int.MAX_VALUE else t.fpsCap
        val cap = CAPS.firstOrNull { it < current } ?: return null
        return Step("$FPS:$cap", t.copy(fpsCap = cap), "$why FPS를 ${cap}으로 제한")
    }

    private fun fpsUp(t: Tuning, engine: Engine?): Step? {
        if (!canChangeFps(engine) || t.fpsCap <= 0) return null
        val cap = CAPS.lastOrNull { it > t.fpsCap } ?: return null
        return Step("$FPS_UP:$cap", t.copy(fpsCap = cap), "성능이 남아서 FPS를 ${cap}으로 올림")
    }

    private fun screenDown(t: Tuning, why: String): Step? {
        val width = t.screenSize.substringBefore('x').toIntOrNull() ?: return null
        val height = t.screenSize.substringAfter('x').toIntOrNull() ?: return null
        // 4:3 화면을 쓰는 옛날 게임은 이미 작고, 비율을 바꾸면 찌그러진다.
        if (width * 10 < height * 15) return null
        val ladder = if (width * 10 >= height * 20) SCREENS_19_5_9 else SCREENS_16_9
        val (w, h) = ladder.firstOrNull { it.first < width } ?: return null
        return Step("$SCREEN:$w", t.copy(screenSize = "${w}x$h"), "$why 화면 크기를 ${w}x${h}로 낮춤")
    }

    private fun fexFaster(t: Tuning): Step? {
        val slower = setOf(FEXCorePreset.STABILITY, FEXCorePreset.COMPATIBILITY, FEXCorePreset.INTERMEDIATE)
        if (t.fexPreset !in slower) return null
        return Step("$FEX:${FEXCorePreset.PERFORMANCE}", t.copy(fexPreset = FEXCorePreset.PERFORMANCE), "CPU가 밀려서 번역 방식을 빠르게")
    }
}
