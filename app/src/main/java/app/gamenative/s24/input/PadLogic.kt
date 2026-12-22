package app.gamenative.s24.input

import app.gamenative.s24.detect.Engine
import com.winlator.inputcontrols.Binding
import kotlin.math.abs
import kotlin.math.hypot

/** 화면 패드의 계산 부분. 화면 없이 시험할 수 있게 떼어 놓았다. */
object PadLogic {
    const val UP = 1
    const val RIGHT = 2
    const val DOWN = 4
    const val LEFT = 8

    private const val DEAD_ZONE = 0.2f
    private const val KEEP_AXIS = 1.2f

    // 대각선 구간을 30도로 좁힌다. 4방향으로만 걷는 RPG에서 옆으로 새는 일을 줄인다.
    private const val DIAGONAL = 0.5f

    /** 중심에서 ([dx], [dy])만큼 떨어진 손가락이 누르는 방향. [radius]는 방향키 반지름. */
    fun directions(dx: Float, dy: Float, radius: Float): Int {
        val distance = hypot(dx, dy)
        if (radius <= 0f || distance < radius * DEAD_ZONE) return 0
        val x = dx / distance
        val y = dy / distance
        var mask = 0
        if (y < -DIAGONAL) mask = mask or UP
        if (y > DIAGONAL) mask = mask or DOWN
        if (x > DIAGONAL) mask = mask or RIGHT
        if (x < -DIAGONAL) mask = mask or LEFT
        return mask
    }

    /** 십자키. 한 번에 한 방향만 누른다. 경계에서 두 방향을 오가지 않게 누르던 축([previous])을 조금 우대한다. */
    fun cross(dx: Float, dy: Float, radius: Float, previous: Int): Int {
        if (radius <= 0f || hypot(dx, dy) < radius * DEAD_ZONE) return 0
        val horizontal = when {
            previous and (LEFT or RIGHT) != 0 -> abs(dx) * KEEP_AXIS >= abs(dy)
            previous and (UP or DOWN) != 0 -> abs(dx) > abs(dy) * KEEP_AXIS
            else -> abs(dx) >= abs(dy)
        }
        return if (horizontal) { if (dx < 0) LEFT else RIGHT } else { if (dy < 0) UP else DOWN }
    }

    /** RPG Maker XP에서는 Z가 확인이 아니라 C가 확인이다. */
    fun confirmKey(engine: Engine?): Binding = if (engine == Engine.RGSS1) Binding.KEY_C else Binding.KEY_Z

    /** 마우스를 기본으로 지원하지 않는 엔진. 화면을 터치해도 게임이 모르므로 키로 바꿔 줘야 한다. */
    fun keyboardOnly(engine: Engine?): Boolean = when (engine) {
        Engine.RM2K, Engine.RGSS1, Engine.RGSS2, Engine.RGSS3 -> true
        else -> false
    }

    /** 키보드로 하는 RPG 엔진. 이 게임들만 처음부터 패드를 보여 준다. */
    fun usesPad(engine: Engine?): Boolean = when (engine) {
        Engine.RM2K, Engine.RGSS1, Engine.RGSS2, Engine.RGSS3, Engine.WOLF, Engine.MV, Engine.MZ -> true
        else -> false
    }
}
