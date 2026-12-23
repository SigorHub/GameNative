package app.gamenative.s24

import app.gamenative.powercontrol.autotuning.AdaptiveFpsCap
import app.gamenative.s24.detect.Engine
import app.gamenative.s24.session.FpsPolicy
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

// UT-09
class FpsPolicyTest {
    @After
    fun reset() = FpsPolicy.startSession(null, 120)

    @Test
    fun unityLadderAt120Hz() {
        assertEquals(listOf(60, 40, 30), FpsPolicy.ladder(60, Engine.UNITY, 120))
        assertEquals(listOf(40, 30), FpsPolicy.ladder(40, Engine.UNITY, 120))
        assertEquals(listOf(30), FpsPolicy.ladder(30, Engine.UNITY, 120))
    }

    @Test
    fun skips40At60Hz() {
        assertEquals(listOf(60, 30), FpsPolicy.ladder(60, Engine.UNITY, 60))
    }

    @Test
    fun otherEnginesNeverDrop() {
        (Engine.entries - Engine.UNITY - Engine.UNREAL).forEach { engine ->
            assertEquals("$engine", listOf(60), FpsPolicy.ladder(60, engine, 120))
        }
    }

    @Test
    fun adaptiveCapUsesTheSessionEngine() {
        FpsPolicy.startSession("UNITY", 120)
        assertEquals(listOf(60, 40, 30), AdaptiveFpsCap.ladderFor(60))
        FpsPolicy.startSession("WOLF", 120)
        assertEquals(listOf(60), AdaptiveFpsCap.ladderFor(60))
        // 자동 설정을 거치지 않은 게임은 값이 비어 있다.
        FpsPolicy.startSession("", 120)
        assertEquals(listOf(60, 40, 30), AdaptiveFpsCap.ladderFor(60))
        assertEquals(emptyList<Int>(), AdaptiveFpsCap.ladderFor(0))
    }
}
