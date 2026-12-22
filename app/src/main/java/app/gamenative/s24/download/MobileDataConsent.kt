package app.gamenative.s24.download

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import app.gamenative.NetworkMonitor
import app.gamenative.PrefManager

/**
 * "Wi-Fi에서만 다운로드"가 켜져 있어도 막지 않고, 데이터 요금 경고에 동의하면 받게 한다.
 * 동의는 Wi-Fi에 다시 연결되거나 앱이 꺼지면 사라진다.
 */
object MobileDataConsent {
    @Volatile
    var granted = false
        private set

    private val pending = mutableStateOf<(() -> Unit)?>(null)

    val needed: Boolean
        get() = PrefManager.downloadOnWifiOnlySetting && !granted && !NetworkMonitor.hasWifiOrEthernet.value

    /** 동의가 필요 없으면 바로, 필요하면 동의한 뒤에 [action]을 실행한다. */
    fun guard(action: () -> Unit) {
        if (needed) pending.value = action else action()
    }

    fun onWifiConnected() {
        granted = false
    }

    @Composable
    fun Dialog() {
        val action = pending.value ?: return
        AlertDialog(
            onDismissRequest = { pending.value = null },
            title = { Text("Wi-Fi가 아닙니다") },
            text = {
                Text(
                    "지금 받으면 모바일 데이터를 사용합니다. 게임은 용량이 커서 요금이 많이 나올 수 있습니다.\n\n" +
                        "계속 받을까요? 동의하면 Wi-Fi에 다시 연결될 때까지 묻지 않습니다.",
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        granted = true
                        pending.value = null
                        action()
                    },
                ) { Text("동의하고 받기") }
            },
            dismissButton = {
                TextButton(onClick = { pending.value = null }) { Text("취소") }
            },
        )
    }
}
