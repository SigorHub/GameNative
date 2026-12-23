package app.gamenative.s24.profile

import android.content.Context
import app.gamenative.s24.detect.Engine
import app.gamenative.utils.ContainerUtils
import com.winlator.container.ContainerData

/**
 * 화면이 검거나 바로 꺼질 때 바꿔 볼 그래픽 방식의 순서.
 * 검은 화면이 오류인지 긴 로딩인지 앱이 구분할 수 없어, 자동으로 넘기지 않고 사용자가 누를 때만 바꾼다.
 */
object RenderFallback {
    data class Step(val label: String, val dxwrapper: String, val args: String = "")

    private const val D3D11 = "-force-d3d11"
    private const val GLCORE = "-force-glcore"
    private const val UE_DX11 = "-dx11"

    private val DXVK = Step("기본 (DXVK)", "dxvk")
    private val WINED3D = Step("호환 (WineD3D)", "wined3d")
    private val DDRAW = Step("옛날 게임 (cnc-ddraw)", "cnc-ddraw")
    private val VKD3D = Step("DirectX 12 (VKD3D)", "vkd3d")

    fun steps(engine: Engine?): List<Step> = when (engine) {
        Engine.RM2K -> listOf(DDRAW, WINED3D, DXVK)
        Engine.RGSS1, Engine.RGSS2, Engine.RGSS3, Engine.WOLF -> listOf(DXVK, WINED3D, DDRAW)
        Engine.UNITY -> listOf(
            DXVK,
            Step("DXVK + DirectX 11 고정", "dxvk", D3D11),
            WINED3D,
            Step("WineD3D + OpenGL", "wined3d", GLCORE),
        )
        Engine.UNREAL -> listOf(
            Step("DXVK + DirectX 11 (-dx11)", "dxvk", UE_DX11),
            DXVK,
            VKD3D,
            WINED3D,
        )
        else -> listOf(DXVK, WINED3D, DDRAW, VKD3D)
    }

    /** 지금 쓰는 방식의 순번. 목록에 없는 설정이면 -1. */
    fun current(data: ContainerData, engine: Engine?): Int {
        val used = data.execArgs.split(' ').filter { it == D3D11 || it == GLCORE || it == UE_DX11 }.joinToString(" ")
        return steps(engine).indexOfFirst { it.dxwrapper == data.dxwrapper && it.args == used }
    }

    /** 다음 방식으로 바꾸고 보여 줄 문구를 준다. 끝까지 갔으면 처음으로 돌아간다. */
    suspend fun advance(context: Context, appId: String): String {
        val container = ContainerUtils.getContainer(context, appId)
        val engine = Engine.fromName(container.getExtra(AutoProfile.EXTRA_ENGINE))
        val data = ContainerUtils.toContainerData(container)
        val steps = steps(engine)
        val index = (current(data, engine) + 1) % steps.size
        return if (use(context, appId, data, steps[index])) {
            "그래픽 방식을 바꿨습니다 (${index + 1}/${steps.size}): ${steps[index].label}. 게임을 다시 실행해 보세요."
        } else {
            "설정을 저장하지 못했습니다. (E-03)"
        }
    }

    suspend fun use(context: Context, appId: String, data: ContainerData, step: Step): Boolean {
        val kept = data.execArgs.split(' ').filter { it.isNotEmpty() && it != D3D11 && it != GLCORE && it != UE_DX11 }
        val args = (kept + listOf(step.args).filter { it.isNotEmpty() }).joinToString(" ")
        return ContainerUtils.applyToContainerGated(
            context, appId, data.copy(dxwrapper = step.dxwrapper, execArgs = args), "s24_fallback",
        )
    }
}
