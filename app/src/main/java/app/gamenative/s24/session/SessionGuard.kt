package app.gamenative.s24.session

import android.app.Activity
import android.app.ActivityManager
import android.app.AlertDialog
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import app.gamenative.html5.host.Html5Routing
import app.gamenative.s24.diag.DiagExport
import app.gamenative.s24.save.SaveBackup
import app.gamenative.ui.util.SnackbarManager
import com.winlator.core.PathRebase
import com.winlator.core.ProcessHelper
import java.io.File
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber

/** 게임 시작 전 정리, 정상 종료, 비정상 종료 안내를 맡는다. */
object SessionGuard {
    private const val TAG = "S24Session"
    private const val STOP_TIMEOUT_MS = 3_000L
    private const val BACKUP_WAIT_MS = 10_000L
    private const val QUICK_EXIT_MS = 20_000L
    private const val SIGINT = 2

    private val ready = CompletableDeferred<Unit>()

    @Volatile
    private var interruptedApp: String? = null

    /** 앱이 켜질 때 한 번. 지난번에 남은 Wine을 끝내고, 이미 설치된 부품의 경로를 고친다. */
    fun start(context: Context, scope: CoroutineScope) {
        val app = context.applicationContext
        scope.launch(Dispatchers.IO) {
            try {
                runCatching { ProcessHelper.hardKillStaleWineProcesses() }
                    .onFailure { Timber.tag(TAG).e(it, "stale wine processes left (E-07)") }
                runCatching { PathRebase.fixInstalledFiles(app) }
                    .onFailure { Timber.tag(TAG).e(it, "path fix failed") }
                S24State.activeSession(app)?.let { appId ->
                    interruptedApp = appId
                    S24State.setActiveSession(app, null)
                    SaveBackup.auto(app, appId)
                }
            } finally {
                ready.complete(Unit)
            }
        }
    }

    /** 위 정리가 끝날 때까지 게임 실행을 미룬다. */
    suspend fun awaitReady() = ready.await()

    /**
     * 게임이 저장을 마치도록 wineserver에 종료 신호(`wineserver -k`와 같은 SIGINT)를 보내고 기다린다.
     * 시간 안에 끝나지 않으면 그대로 돌아가고, 뒤이은 원래 종료 절차가 강제로 끝낸다.
     */
    suspend fun gracefulStop() = withContext(Dispatchers.IO) {
        val servers = wineServerPids()
        servers.forEach { android.os.Process.sendSignal(it, SIGINT) }
        val deadline = System.currentTimeMillis() + STOP_TIMEOUT_MS
        while (servers.isNotEmpty() && ProcessHelper.isWineServerRunning() && System.currentTimeMillis() < deadline) {
            delay(100)
        }
    }

    private fun wineServerPids(): List<Int> = File("/proc").list().orEmpty()
        .mapNotNull { it.toIntOrNull() }
        .filter { pid ->
            val args = runCatching { File("/proc/$pid/cmdline").readText().split('\u0000') }.getOrDefault(emptyList())
            args.any { it == "wineserver" || it.endsWith("/wineserver") } && "-k" !in args && "-w" !in args
        }

    /** 게임 화면을 닫은 직후. 세이브 백업은 Wine이 파일을 다 쓴 뒤에 한다. */
    fun onExit(context: Context, appId: String) {
        val app = context.applicationContext
        CoroutineScope(Dispatchers.IO).launch {
            val deadline = System.currentTimeMillis() + BACKUP_WAIT_MS
            while (ProcessHelper.isWineServerRunning() && System.currentTimeMillis() < deadline) delay(200)
            SaveBackup.auto(app, appId)
            S24State.setActiveSession(app, null)
        }
    }

    /** 화면이 뜨지 않았거나 바로 꺼졌을 때 알려 준다. */
    suspend fun reportQuickExit(context: Context, appId: String, windowSeen: Boolean, sessionMs: Long) {
        if (windowSeen && sessionMs !in 1 until QUICK_EXIT_MS) return
        if (withContext(Dispatchers.IO) { Html5Routing.isHtml5App(context, appId) }) return
        val what = if (windowSeen) "게임이 켜지자마자 꺼졌습니다." else "게임 화면이 뜨기 전에 끝났습니다."
        showDiagDialog(context, appId, "$what (E-05)", "진단 파일을 저장해 두면 원인을 찾을 수 있습니다.")
    }

    /** 게임 도중 앱 전체가 꺼졌다면 다음에 켰을 때 이유를 알려 준다. */
    suspend fun reportInterrupted(context: Context) {
        awaitReady()
        val appId = interruptedApp ?: return
        interruptedApp = null
        val exit = lastExit(context) ?: return
        val message = when (exit.reason) {
            ApplicationExitInfo.REASON_EXIT_SELF,
            ApplicationExitInfo.REASON_USER_REQUESTED,
            ApplicationExitInfo.REASON_USER_STOPPED,
            -> return
            ApplicationExitInfo.REASON_LOW_MEMORY ->
                "메모리가 부족해 안드로이드가 앱을 껐습니다. 다른 앱을 닫고 화면 크기를 낮춰 보세요. (E-06)"
            ApplicationExitInfo.REASON_SIGNALED ->
                "안드로이드가 앱을 강제로 껐습니다. 개발자 옵션에서 '하위 프로세스 제한 사용 중지'를 켜 보세요. (E-06)"
            else -> "앱에 오류가 나서 꺼졌습니다. (E-05)"
        }
        showDiagDialog(context, appId, "지난번 게임 도중 앱이 꺼졌습니다", message)
    }

    private fun lastExit(context: Context): ApplicationExitInfo? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        val manager = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        return manager.getHistoricalProcessExitReasons(null, 0, 1).firstOrNull()
    }

    private suspend fun showDiagDialog(context: Context, appId: String, title: String, message: String) =
        withContext(Dispatchers.Main) {
            val activity = (context as? Activity)?.takeUnless { it.isFinishing || it.isDestroyed }
            if (activity == null) {
                SnackbarManager.show(title)
                return@withContext
            }
            AlertDialog.Builder(activity)
                .setTitle(title)
                .setMessage(message)
                .setPositiveButton("진단 파일 저장") { _, _ ->
                    CoroutineScope(Dispatchers.Main).launch { DiagExport.exportAndNotify(activity.applicationContext, appId) }
                }
                .setNegativeButton("닫기", null)
                .show()
            Unit
        }
}
