package app.gamenative.s24.optimize

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import app.gamenative.powercontrol.AdaptiveFpsCapController
import app.gamenative.powercontrol.PowerManager
import app.gamenative.powercontrol.metrics.MetricsSnapshot
import com.winlator.container.Container
import java.io.File
import java.io.Writer
import java.util.Locale
import org.json.JSONObject
import timber.log.Timber

/** 게임 한 판의 측정 요약. 처음 1분(로딩)은 빼고 계산한다. */
data class SessionSummary(
    val tuning: Tuning,
    val seconds: Int,
    val avgFps: Float,
    val low1Fps: Float,
    val first5Fps: Float,
    val last5Fps: Float,
    val gpuPct: Int,
    val cpuPct: Int,
    val maxHeadroom: Float,
    val maxBatteryC: Float,
    val at: Long,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("tuning", tuning.toJson())
        .put("seconds", seconds)
        .put("avgFps", avgFps.toDouble())
        .put("low1Fps", low1Fps.toDouble())
        .put("first5Fps", first5Fps.toDouble())
        .put("last5Fps", last5Fps.toDouble())
        .put("gpuPct", gpuPct)
        .put("cpuPct", cpuPct)
        .put("maxHeadroom", maxHeadroom.toDouble())
        .put("maxBatteryC", maxBatteryC.toDouble())
        .put("at", at)

    companion object {
        fun fromJson(json: JSONObject) = SessionSummary(
            tuning = Tuning.fromJson(json.getJSONObject("tuning")),
            seconds = json.getInt("seconds"),
            avgFps = json.getDouble("avgFps").toFloat(),
            low1Fps = json.getDouble("low1Fps").toFloat(),
            first5Fps = json.getDouble("first5Fps").toFloat(),
            last5Fps = json.getDouble("last5Fps").toFloat(),
            gpuPct = json.getInt("gpuPct"),
            cpuPct = json.getInt("cpuPct"),
            maxHeadroom = json.getDouble("maxHeadroom").toFloat(),
            maxBatteryC = json.getDouble("maxBatteryC").toFloat(),
            at = json.getLong("at"),
        )
    }
}

/**
 * 게임 중 1초마다 측정값을 `files/s24_metrics/last.csv`에 남기고, 끝나면 요약한다.
 * 측정 자체는 앱이 원래 하던 것을 받아 쓰므로 부담이 늘지 않는다.
 */
object SessionRecorder {
    private const val WARMUP_SEC = 60
    private const val FIVE_MIN_SEC = 300
    private const val MAX_FRAME_MS = 1000
    private const val BATTERY_EVERY_SEC = 10
    private const val MAX_ROWS = 4 * 3600
    private const val HEADER =
        "time_s,fps,frame_p50_ms,frame_p95_ms,frame_max_ms,cpu_pct,gpu_pct,cpu_temp_c,gpu_temp_c," +
            "headroom,battery_temp_c,battery_ma,fps_cap\n"

    private class Run(val tuning: Tuning, val writer: Writer) {
        val fps = ArrayList<Float>()
        val frameMs = LongArray(MAX_FRAME_MS + 1)
        var lastFrameNs = 0L
        var seconds = 0
        var gpuSum = 0L
        var gpuCount = 0
        var cpuSum = 0L
        var cpuCount = 0
        var maxHeadroom = 0f
        var maxBatteryC = 0f
        var batteryC = 0f
        var batteryMa = 0
    }

    private val lock = Any()
    private var run: Run? = null

    fun metricsFile(context: Context) = File(context.filesDir, "s24_metrics/last.csv")

    fun begin(context: Context, container: Container) {
        synchronized(lock) {
            closeLocked()
            runCatching {
                val file = metricsFile(context)
                file.parentFile?.mkdirs()
                run = Run(Tuning.of(container), file.bufferedWriter().apply { write(HEADER) })
            }.onFailure { Timber.tag("S24Optimize").w(it, "recorder not started") }
        }
    }

    /** 측정 스레드에서 1초마다 부른다. [frames]는 최근 프레임이 표시된 시각(ns)이다. */
    fun sample(context: Context?, snapshot: MetricsSnapshot, frames: LongArray, count: Int, stride: Int) {
        synchronized(lock) {
            val r = run ?: return
            // 멈춰 있거나 로딩 화면이 정지한 동안은 세지 않는다.
            if (snapshot.fps <= 0f || r.seconds >= MAX_ROWS) return
            if (context != null && r.seconds % BATTERY_EVERY_SEC == 0) readBattery(context, r)
            r.seconds++

            val measured = r.seconds > WARMUP_SEC
            var previous = r.lastFrameNs
            var index = 0
            while (index < count) {
                val at = frames[index]
                index += stride.coerceAtLeast(1)
                if (at <= previous) continue
                if (previous > 0L && measured) {
                    r.frameMs[((at - previous) / 1_000_000L).coerceIn(0L, MAX_FRAME_MS.toLong()).toInt()]++
                }
                previous = at
            }
            r.lastFrameNs = previous

            if (measured) {
                r.fps += snapshot.fps
                snapshot.gpuUsagePercent?.let { r.gpuSum += it.toLong(); r.gpuCount++ }
                snapshot.cpuUsagePercent?.let { r.cpuSum += it.toLong(); r.cpuCount++ }
                snapshot.thermalHeadroom?.let { r.maxHeadroom = maxOf(r.maxHeadroom, it) }
                r.maxBatteryC = maxOf(r.maxBatteryC, r.batteryC)
            }
            val cap = AdaptiveFpsCapController.snapshot()?.effectiveCapFps ?: PowerManager.targetFps
            runCatching {
                r.writer.write(
                    String.format(
                        Locale.US, "%d,%.1f,%.1f,%.1f,%.1f,%s,%s,%s,%s,%s,%.1f,%d,%d\n",
                        r.seconds, snapshot.fps, snapshot.frameTimeP50Ms, snapshot.frameTimeP95Ms, snapshot.frameTimeMaxMs,
                        snapshot.cpuUsagePercent?.toInt() ?: "", snapshot.gpuUsagePercent?.toInt() ?: "",
                        snapshot.cpuTempC ?: "", snapshot.gpuTempC ?: "", snapshot.thermalHeadroom ?: "",
                        r.batteryC, r.batteryMa, cap,
                    ),
                )
            }
        }
    }

    /** 요약을 돌려주고 기록을 닫는다. 1분도 하지 않았으면 null. */
    fun finish(): SessionSummary? = synchronized(lock) {
        val r = run ?: return null
        closeLocked()
        if (r.fps.isEmpty()) return null
        SessionSummary(
            tuning = r.tuning,
            seconds = r.fps.size,
            avgFps = r.fps.average().toFloat(),
            low1Fps = low1(r.frameMs),
            first5Fps = r.fps.take(FIVE_MIN_SEC).average().toFloat(),
            last5Fps = r.fps.takeLast(FIVE_MIN_SEC).average().toFloat(),
            gpuPct = if (r.gpuCount > 0) (r.gpuSum / r.gpuCount).toInt() else -1,
            cpuPct = if (r.cpuCount > 0) (r.cpuSum / r.cpuCount).toInt() else -1,
            maxHeadroom = r.maxHeadroom,
            maxBatteryC = r.maxBatteryC,
            at = System.currentTimeMillis(),
        )
    }

    private fun closeLocked() {
        runCatching { run?.writer?.close() }
        run = null
    }

    /** 가장 느린 1% 프레임이 시작되는 지점의 FPS. */
    private fun low1(histogram: LongArray): Float {
        val total = histogram.sum()
        if (total == 0L) return 0f
        var left = maxOf(1L, total / 100)
        for (ms in histogram.indices.reversed()) {
            left -= histogram[ms]
            if (left <= 0) return 1000f / ms.coerceAtLeast(1)
        }
        return 0f
    }

    private fun readBattery(context: Context, r: Run) {
        runCatching {
            val status = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            r.batteryC = (status?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0) / 10f
            val manager = context.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
            r.batteryMa = manager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)
                .takeIf { it != Int.MIN_VALUE }?.let { if (it > 20_000 || it < -20_000) it / 1000 else it } ?: 0
        }
    }
}
