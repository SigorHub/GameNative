package app.gamenative.s24.session

import android.app.Activity
import android.view.Window
import android.webkit.WebView
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import app.gamenative.s24.diag.DiagExport
import app.gamenative.ui.util.SnackbarManager
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val START_TIMEOUT_SECONDS = 15
private const val SCENE_CHECK =
    "(function(){try{return !!(window.SceneManager&&window.SceneManager._scene)}catch(e){return false}})()"

private fun Window.requestRefreshRate(hz: Float) {
    attributes = attributes.apply { preferredRefreshRate = hz }
}

/**
 * RPG Maker MV/MZ를 WebView로 돌릴 때 필요한 두 가지.
 * - 120Hz에서 게임이 두 배로 빨라지는 경우가 있어 화면을 60Hz로 요청한다.
 * - 게임이 [START_TIMEOUT_SECONDS]초 안에 시작하지 않으면 다음 행동을 고르게 한다. 자동으로 넘기지 않는다.
 */
@Composable
fun S24WebViewGuard(appId: String, webView: WebView, pageRequested: Boolean, exitSession: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var attempt by remember(webView) { mutableIntStateOf(0) }
    var started by remember(webView) { mutableStateOf(false) }
    var timedOut by remember(webView) { mutableStateOf(false) }

    DisposableEffect(Unit) {
        val window = (context as? Activity)?.window
        val previous = window?.attributes?.preferredRefreshRate ?: 0f
        window?.requestRefreshRate(60f)
        onDispose { window?.requestRefreshRate(previous) }
    }

    LaunchedEffect(webView, pageRequested, attempt) {
        if (!pageRequested) return@LaunchedEffect
        started = false
        var seconds = 0
        // 창을 띄운 뒤에도 계속 확인해, 늦게라도 시작하면 창을 닫는다.
        while (!started) {
            delay(1000)
            val resumed = (context as? ComponentActivity)?.lifecycle?.currentState?.isAtLeast(Lifecycle.State.RESUMED) != false
            if (!resumed) continue
            webView.evaluateJavascript(SCENE_CHECK) { if (it == "true") started = true }
            if (++seconds == START_TIMEOUT_SECONDS) timedOut = true
        }
        timedOut = false
    }

    if (timedOut && !started) {
        AlertDialog(
            onDismissRequest = { timedOut = false },
            title = { Text("게임이 시작되지 않았습니다") },
            text = {
                Text(
                    "기다리면 시작될 수도 있습니다. 이 창 밖을 누르면 계속 기다립니다.\n\n" +
                        "\"Wine으로 실행\"은 PC용 프로그램째로 돌리는 방식이라 느리고 뜨겁습니다. (E-04)",
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        timedOut = false
                        attempt++
                        webView.reload()
                    },
                ) { Text("다시 시도") }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = { scope.launch { DiagExport.exportAndNotify(context, appId) } }) { Text("로그 저장") }
                    TextButton(
                        onClick = {
                            timedOut = false
                            S24State.requestWine(context, appId)
                            SnackbarManager.show("게임을 다시 실행하면 Wine으로 시작합니다.")
                            exitSession()
                        },
                    ) { Text("Wine으로 실행") }
                }
            },
        )
    }
}
