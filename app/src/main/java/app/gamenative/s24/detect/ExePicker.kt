package app.gamenative.s24.detect

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.ContextWrapper
import kotlin.coroutines.resume
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext

/** 실행 파일을 하나로 정하지 못했을 때 띄우는 선택 창. */
object ExePicker {
    suspend fun pick(
        context: Context,
        candidates: List<String>,
        title: String = "게임 실행 파일을 골라 주세요",
    ): String? = withContext(Dispatchers.Main) {
        val activity = context.findActivity()?.takeUnless { it.isFinishing || it.isDestroyed } ?: return@withContext null
        suspendCancellableCoroutine { continuation ->
            val dialog = AlertDialog.Builder(activity)
                .setTitle(title)
                .setItems(candidates.toTypedArray()) { _, index ->
                    if (continuation.isActive) continuation.resume(candidates[index])
                }
                .setNegativeButton("취소", null)
                // 항목을 고른 뒤에도 불리므로 아직 답이 없을 때만 취소로 처리한다.
                .setOnDismissListener { if (continuation.isActive) continuation.resume(null) }
                .show()
            continuation.invokeOnCancellation { activity.runOnUiThread { dialog.dismiss() } }
        }
    }

    private tailrec fun Context.findActivity(): Activity? = when (this) {
        is Activity -> this
        is ContextWrapper -> baseContext.findActivity()
        else -> null
    }
}
