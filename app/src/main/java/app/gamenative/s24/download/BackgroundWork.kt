package app.gamenative.s24.download

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.net.wifi.WifiManager
import android.os.PowerManager
import android.provider.Settings
import app.gamenative.NetworkMonitor
import app.gamenative.service.SteamService
import app.gamenative.service.amazon.AmazonService
import app.gamenative.service.epic.EpicService
import app.gamenative.service.gog.GOGService
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import timber.log.Timber

/** 화면을 끄거나 앱 밖으로 나가도 다운로드와 실행 준비가 이어지게 한다. */
object BackgroundWork {
    private const val TAG = "S24Background"
    private const val ACTIVE_INTERVAL_MS = 5_000L
    private const val IDLE_INTERVAL_MS = 30_000L

    // 앱이 갑자기 멈춰도 잠금이 남지 않도록 시간을 정해 두고 계속 갱신한다.
    private const val LOCK_TIMEOUT_MS = 60_000L

    private val holds = AtomicInteger(0)

    /** 실행 준비 창이 떠 있는 동안 true. */
    @Volatile
    var preparing = false

    val active: Boolean get() = preparing || holds.get() > 0

    suspend fun <T> hold(block: suspend () -> T): T {
        holds.incrementAndGet()
        try {
            return block()
        } finally {
            holds.decrementAndGet()
        }
    }

    fun start(context: Context, scope: CoroutineScope) {
        val app = context.applicationContext
        scope.launch {
            NetworkMonitor.hasWifiOrEthernet.collect { if (it) MobileDataConsent.onWifiConnected() }
        }
        scope.launch {
            val cpu = (app.getSystemService(Context.POWER_SERVICE) as PowerManager)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "s24:download")
                .apply { setReferenceCounted(false) }

            @Suppress("DEPRECATION")
            val wifi = (app.getSystemService(Context.WIFI_SERVICE) as WifiManager)
                .createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "s24:download")
                .apply { setReferenceCounted(false) }
            while (true) {
                val busy = runCatching { update(cpu, wifi) }
                    .onFailure { Timber.tag(TAG).w(it, "lock update failed") }
                    .getOrDefault(false)
                delay(if (busy) ACTIVE_INTERVAL_MS else IDLE_INTERVAL_MS)
            }
        }
    }

    private fun update(cpu: PowerManager.WakeLock, wifi: WifiManager.WifiLock): Boolean {
        val busy = active || downloading()
        if (busy) {
            cpu.acquire(LOCK_TIMEOUT_MS)
            if (!wifi.isHeld) wifi.acquire()
        } else {
            if (cpu.isHeld) cpu.release()
            if (wifi.isHeld) wifi.release()
        }
        return busy
    }

    // [Y91] Steam and Epic downloads only.
    private fun downloading(): Boolean = SteamService.hasRunningDownloads() ||
        EpicService.hasActiveDownload()

    /** 배터리 절약 때문에 다운로드가 끊기지 않도록 예외를 한 번만 요청한다. */
    @SuppressLint("BatteryLife")
    fun askBatteryExemptionOnce(context: Context) {
        val prefs = context.getSharedPreferences("s24_state", Context.MODE_PRIVATE)
        if (prefs.getBoolean("batteryAsked", false)) return
        prefs.edit().putBoolean("batteryAsked", true).apply()
        val power = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        if (power.isIgnoringBatteryOptimizations(context.packageName)) return
        runCatching {
            context.startActivity(
                Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${context.packageName}")),
            )
        }.onFailure { Timber.tag(TAG).w(it, "battery exemption screen not available") }
    }
}
