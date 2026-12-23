package app.gamenative.s24.input

import android.content.Context
import androidx.core.content.edit
import com.winlator.inputcontrols.Binding

/** 화면 패드 설정. 켜고 끄기만 게임마다 따로 두고, 모양은 모든 게임이 함께 쓴다. */
class PadPrefs(context: Context, private val appId: String, private val mouseGame: Boolean = false) {
    private val prefs = context.getSharedPreferences("y91_pad", Context.MODE_PRIVATE)

    var enabled: Boolean
        get() = prefs.getBoolean("on:$appId", true)
        set(value) = prefs.edit { putBoolean("on:$appId", value) }

    /** 백분율. */
    var size: Int
        get() = prefs.getInt("size", 100)
        set(value) = prefs.edit { putInt("size", value.coerceIn(70, 150)) }

    var opacity: Int
        get() = prefs.getInt("opacity", 60)
        set(value) = prefs.edit { putInt("opacity", value.coerceIn(20, 100)) }

    var stick: Boolean
        get() = prefs.getBoolean("stick", false)
        set(value) = prefs.edit { putBoolean("stick", value) }

    var swapped: Boolean
        get() = prefs.getBoolean("swapped", false)
        set(value) = prefs.edit { putBoolean("swapped", value) }

    var haptic: Boolean
        get() = prefs.getBoolean("haptic", true)
        set(value) = prefs.edit { putBoolean("haptic", value) }

    var turbo: Boolean
        get() = prefs.getBoolean("turbo", false)
        set(value) = prefs.edit { putBoolean("turbo", value) }

    /** 버튼을 잠시 접어 두고 터치로만 하는 상태. */
    var collapsed: Boolean
        get() = prefs.getBoolean(collapsedKey, mouseGame)
        set(value) = prefs.edit { putBoolean(collapsedKey, value) }

    // 마우스로 하는 게임은 방향키가 필요 없으니 접은 채로 시작한다.
    private val collapsedKey = if (mouseGame) "collapsed:$appId" else "collapsed"

    var extraKeys: Boolean
        get() = prefs.getBoolean("extraKeys", false)
        set(value) = prefs.edit { putBoolean("extraKeys", value) }

    /** 터치를 키로 바꿔 보낼지. 정하지 않았으면 null이고 엔진에 맞춘다. */
    var gestures: Boolean?
        get() = if (prefs.contains("gestures:$appId")) prefs.getBoolean("gestures:$appId", false) else null
        set(value) = prefs.edit { if (value == null) remove("gestures:$appId") else putBoolean("gestures:$appId", value) }

    /** 우측 상단 4번째 빠른 단축키 (기본: Space). */
    var quickKeyName: String
        get() = prefs.getString("quickKey:$appId", null)
            ?: prefs.getString("quickKey", Binding.KEY_SPACE.name)
            ?: Binding.KEY_SPACE.name
        set(value) = prefs.edit {
            putString("quickKey:$appId", value)
            putString("quickKey", value)
        }

    val quickKeyBinding: Binding
        get() = runCatching { Binding.valueOf(quickKeyName) }.getOrDefault(Binding.KEY_SPACE)

    val quickKeyLabel: String
        get() = labelForQuickKey(quickKeyBinding)

    /** 드래그로 이동한 툴바 위치 (px, 음수면 기본 위치). */
    var toolbarX: Float
        get() = prefs.getFloat("toolbarX", -1f)
        set(value) = prefs.edit { putFloat("toolbarX", value) }

    var toolbarY: Float
        get() = prefs.getFloat("toolbarY", -1f)
        set(value) = prefs.edit { putFloat("toolbarY", value) }

    val hasToolbarPos: Boolean
        get() = toolbarX >= 0f && toolbarY >= 0f

    fun resetToolbarPos() = prefs.edit {
        remove("toolbarX")
        remove("toolbarY")
    }

    fun resetLook() = prefs.edit {
        listOf("size", "opacity", "stick", "swapped", "haptic", "turbo", "toolbarX", "toolbarY").forEach(::remove)
        remove("gestures:$appId")
    }

    companion object {
        val QUICK_KEY_OPTIONS: List<Pair<Binding, String>> = listOf(
            Binding.KEY_SPACE to "Space",
            Binding.KEY_ENTER to "Enter",
            Binding.KEY_ESC to "Esc",
            Binding.KEY_C to "C",
            Binding.KEY_Z to "Z",
            Binding.KEY_X to "X",
            Binding.KEY_E to "E",
            Binding.KEY_F to "F",
            Binding.KEY_Q to "Q",
            Binding.KEY_SHIFT_L to "Shift",
            Binding.KEY_CTRL_L to "Ctrl",
            Binding.KEY_TAB to "Tab",
        )

        fun labelForQuickKey(binding: Binding): String =
            QUICK_KEY_OPTIONS.firstOrNull { it.first == binding }?.second
                ?: binding.name.removePrefix("KEY_").removeSuffix("_L")
    }
}
