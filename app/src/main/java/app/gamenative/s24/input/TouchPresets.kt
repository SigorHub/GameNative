package app.gamenative.s24.input

import android.content.Context
import app.gamenative.inputcontrols.ControlProfileService
import app.gamenative.s24.detect.Engine
import com.winlator.container.Container
import com.winlator.inputcontrols.InputControlsManager

/**
 * 엔진별 화면 버튼 배치. 배치 파일은 `assets/inputcontrols/profiles/`에 있다.
 *
 * 유니티와 일반 게임은 새 배치를 쓰지 않는다. 터치를 마우스로 처리하고, 메뉴에서 화면 버튼을 켜면
 * 베이스의 가상 게임패드가 나온다.
 */
object TouchPresets {
    const val RPG_4_3 = "S24 RPG 4:3"
    const val RPG_16_9 = "S24 RPG 16:9"

    fun profileName(engine: Engine): String? = when (engine) {
        Engine.RM2K, Engine.RGSS1, Engine.RGSS2, Engine.RGSS3 -> RPG_4_3
        Engine.WOLF -> RPG_16_9
        Engine.MV, Engine.MZ, Engine.UNITY, Engine.UNREAL, Engine.OTHER -> null
    }

    /** 게임별 사본이 만들어지므로 위치를 바꿔도 다른 게임에는 영향이 없다. */
    fun apply(context: Context, container: Container, engine: Engine) {
        val name = profileName(engine) ?: return
        val manager = InputControlsManager(context)
        val source = manager.getProfiles(false).firstOrNull { it.name == name } ?: error("control profile '$name' is missing")
        ControlProfileService.applyProfile(context, container, manager, source)
    }
}
