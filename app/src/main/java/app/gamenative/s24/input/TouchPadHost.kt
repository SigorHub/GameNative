package app.gamenative.s24.input

import android.app.Activity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.winlator.inputcontrols.Binding

/** 게임 화면 위에 [TouchPad]를 붙인다. 메뉴가 열려 있을 때처럼 [visible]이 거짓이면 눌린 키를 모두 떼고 치운다. */
@Composable
fun TouchPadHost(
    appId: String,
    visible: Boolean,
    keyboardOnly: Boolean = false,
    mouseGame: Boolean = false,
    confirm: Binding = Binding.KEY_Z,
    mouse: PadMouse? = null,
    onKey: (Binding, Boolean) -> Unit,
    onMenu: () -> Unit,
) {
    val activity = LocalContext.current as? Activity ?: return
    val key by rememberUpdatedState(onKey)
    val menu by rememberUpdatedState(onMenu)
    val pointer by rememberUpdatedState(mouse)
    val pad = remember(activity, appId, keyboardOnly, mouseGame, confirm, mouse == null) {
        TouchPad(
            activity = activity,
            prefs = PadPrefs(activity, appId, mouseGame),
            keyboardOnly = keyboardOnly,
            confirm = confirm,
            mouse = mouse?.let { m -> PadMouse(m.nativeLeft) { action, x, y, right -> pointer?.send?.invoke(action, x, y, right) } },
            send = { b, down -> key(b, down) },
            openMenu = { menu() },
        )
    }
    LaunchedEffect(pad, visible) { pad.setVisible(visible) }
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { pad.setVisible(false) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { pad.setVisible(visible) }
    DisposableEffect(pad) { onDispose { pad.release() } }
}
