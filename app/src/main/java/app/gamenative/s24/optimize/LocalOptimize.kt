package app.gamenative.s24.optimize

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import app.gamenative.s24.detect.Engine
import app.gamenative.s24.profile.AutoProfile
import app.gamenative.ui.util.SnackbarManager
import app.gamenative.utils.ContainerUtils
import com.winlator.container.Container
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import timber.log.Timber

/**
 * 폰 안에서만 도는 Optimize. 게임을 끝낼 때마다 측정 기록을 보고 설정을 하나씩 바꾸고, 나아지지 않으면 되돌린다.
 * 바꾼 설정은 다음에 게임을 켤 때 적용한다. 게임을 닫는 중에는 다른 코드가 설정 파일을 저장할 수 있기 때문이다.
 */
object LocalOptimize {
    private const val TAG = "S24Optimize"
    private const val FILE = "s24_optimize"
    private const val MAX_LOG = 6

    private class Pending(val key: String, val reason: String, val before: Tuning, val after: Tuning, val baseline: SessionSummary)

    private class State(
        var goal: Goal? = null,
        var original: Tuning? = null,
        var next: Tuning? = null,
        var pending: Pending? = null,
        var last: SessionSummary? = null,
        val rejected: MutableSet<String> = mutableSetOf(),
        val log: MutableList<String> = mutableListOf(),
    ) {
        fun note(text: String): String {
            log.add(0, text)
            while (log.size > MAX_LOG) log.removeAt(log.lastIndex)
            return text
        }
    }

    /** 게임을 켜기 직전에 부른다. 새로 적용한 것이 있으면 알려 줄 문구를 준다. */
    suspend fun beforeLaunch(context: Context, appId: String): String? {
        val state = load(context, appId)
        val target = state.next ?: return null
        if (!ContainerUtils.hasContainer(context, appId)) return null
        val container = ContainerUtils.getContainer(context, appId)
        val current = Tuning.of(container)
        if (state.original == null) state.original = current
        if (!apply(context, appId, container, current, target)) return null
        state.next = null
        save(context, appId, state)
        return "Optimize: ${OptimizeRules.describe(target)}"
    }

    /** 게임이 끝난 뒤 부른다. [summary]가 null이면 1분도 하지 않은 것이다. */
    fun onSessionEnd(context: Context, appId: String, summary: SessionSummary?): String? {
        summary ?: return null
        val state = load(context, appId)
        state.last = summary
        val message = state.goal?.let { decide(context, appId, state, it, summary) }
        save(context, appId, state)
        return message
    }

    /** 바로 꺼졌거나 게임 도중 앱이 죽었다. 방금 바꾼 설정이 있으면 그것부터 되돌린다. */
    fun onCrash(context: Context, appId: String): String? {
        val state = load(context, appId)
        // next가 남아 있으면 바꾼 설정으로 아직 실행해 보지 않은 것이라 이번 종료와 관계없다.
        val pending = state.pending?.takeIf { state.next == null } ?: return null
        val message = revert(state, pending, "꺼져서")
        save(context, appId, state)
        return message
    }

    private fun decide(context: Context, appId: String, state: State, goal: Goal, s: SessionSummary): String? {
        if (s.seconds < OptimizeRules.MIN_SECONDS) return null
        // 그 사이 사용자가 직접 설정을 바꿨으면 그 설정을 새 기준으로 삼는다.
        val pending = state.pending?.takeIf { it.after == s.tuning }
        state.pending = null
        if (pending != null) {
            if (!OptimizeRules.worked(goal, pending.key, pending.baseline, s)) return revert(state, pending, "나아지지 않아서")
            state.note("효과 있음: ${pending.reason}")
        }
        val step = OptimizeRules.next(goal, s, engine(context, appId), state.rejected) ?: return null
        state.pending = Pending(step.key, step.reason, s.tuning, step.to, s)
        state.next = step.to
        state.note("다음 실행부터: ${step.reason}")
        return "Optimize: 다음 실행부터 ${step.reason}"
    }

    private fun revert(state: State, pending: Pending, why: String): String {
        state.rejected += pending.key
        state.next = pending.before
        state.pending = null
        return "Optimize: " + state.note("$why 되돌림: ${pending.reason}")
    }

    private suspend fun apply(context: Context, appId: String, container: Container, from: Tuning, to: Tuning): Boolean {
        if (from.screenSize != to.screenSize || from.fexPreset != to.fexPreset) {
            val data = ContainerUtils.toContainerData(container).copy(screenSize = to.screenSize, fexcorePreset = to.fexPreset)
            if (!ContainerUtils.applyToContainerGated(context, appId, data, "s24_optimize")) return false
        }
        if (from.fpsCap != to.fpsCap) {
            ContainerUtils.getContainer(context, appId).apply {
                putExtra("fpsLimiterEnabled", to.fpsCap > 0)
                if (to.fpsCap > 0) putExtra("fpsLimiterTarget", to.fpsCap)
                saveData()
            }
        }
        return true
    }

    private fun engine(context: Context, appId: String): Engine? = runCatching {
        Engine.fromName(ContainerUtils.getContainer(context, appId).getExtra(AutoProfile.EXTRA_ENGINE))
    }.getOrNull()

    // ---- Compose UI용 상태 스냅샷 / 제어 API ----

    data class Snapshot(
        val goal: Goal?,
        val last: SessionSummary?,
        val log: List<String>,
        val hasOriginal: Boolean,
    )

    fun snapshot(context: Context, appId: String): Snapshot {
        val s = load(context, appId)
        return Snapshot(
            goal = s.goal,
            last = s.last,
            log = s.log.toList(),
            hasOriginal = s.original != null,
        )
    }

    fun setGoal(context: Context, appId: String, goal: Goal) {
        val state = load(context, appId)
        if (state.goal != goal) state.rejected.clear()
        state.goal = goal
        save(context, appId, state)
    }

    fun disableAndRevert(context: Context, appId: String) {
        val state = load(context, appId)
        state.goal = null
        state.pending = null
        state.next = state.original
        state.original = null
        state.rejected.clear()
        state.log.clear()
        save(context, appId, state)
    }

    // ---- 화면

    fun show(context: Context, appId: String) {
        val activity = context as? Activity ?: return
        CoroutineScope(Dispatchers.Main).launch {
            val state = withContext(Dispatchers.IO) { load(activity, appId) }
            if (activity.isFinishing || activity.isDestroyed) return@launch
            AlertDialog.Builder(activity)
                .setTitle("Optimize · ${state.goal?.label ?: "꺼짐"}")
                .setMessage(report(state))
                .setPositiveButton(if (state.goal == null) "켜기" else "목표 바꾸기") { _, _ -> chooseGoal(activity, appId) }
                .setNegativeButton("닫기", null)
                .apply {
                    if (state.goal != null || state.original != null) {
                        setNeutralButton("끄고 되돌리기") { _, _ -> turnOff(activity, appId) }
                    }
                }
                .show()
        }
    }

    private fun report(state: State): String = buildString {
        val s = state.last
        if (state.goal == null) {
            append("켜 두면 게임이 끝날 때마다 FPS와 발열 기록을 보고 화면 크기, FPS 제한, CPU 번역 방식을 하나씩 맞춥니다. ")
            append("나아지지 않으면 저절로 되돌립니다. 인터넷이나 결제 없이 폰 안에서만 동작합니다.\n\n")
        }
        if (s == null) {
            append("아직 기록이 없습니다. 게임을 4분 이상 하고 끝내면 결과가 나옵니다.")
            return@buildString
        }
        append("지난 판 (${s.seconds / 60}분 ${s.seconds % 60}초)\n")
        append("평균 FPS ${"%.0f".format(s.avgFps)} · 끊길 때 ${"%.0f".format(s.low1Fps)}\n")
        append("처음 5분 ${"%.0f".format(s.first5Fps)} → 마지막 5분 ${"%.0f".format(s.last5Fps)}\n")
        if (s.gpuPct >= 0) append("그래픽 사용률 ${s.gpuPct}%\n")
        if (s.maxBatteryC > 0f) append("최고 배터리 온도 ${"%.1f".format(s.maxBatteryC)}℃\n")
        append("설정: ${OptimizeRules.describe(s.tuning)}\n")
        if (s.seconds < OptimizeRules.MIN_SECONDS) append("기록이 짧아 이번에는 설정을 바꾸지 않았습니다.\n")
        if (state.log.isNotEmpty()) append("\n한 일\n" + state.log.joinToString("\n") { "· $it" })
    }

    private fun chooseGoal(activity: Activity, appId: String) {
        AlertDialog.Builder(activity)
            .setTitle("무엇을 먼저 맞출까요?")
            .setItems(Goal.entries.map { it.label }.toTypedArray()) { _, index ->
                update(activity, appId, "Optimize를 켰습니다. 게임을 4분 이상 하고 끝내면 맞추기 시작합니다.") { state ->
                    if (state.goal != Goal.entries[index]) state.rejected.clear()
                    state.goal = Goal.entries[index]
                }
            }
            .setNegativeButton("닫기", null)
            .show()
    }

    private fun turnOff(activity: Activity, appId: String) =
        update(activity, appId, "Optimize를 껐습니다. 바꾼 설정은 다음 실행부터 원래대로 돌아갑니다.") { state ->
            state.goal = null
            state.pending = null
            state.next = state.original
            state.original = null
            state.rejected.clear()
            state.log.clear()
        }

    private fun update(context: Context, appId: String, done: String, change: (State) -> Unit) {
        CoroutineScope(Dispatchers.Main).launch {
            withContext(Dispatchers.IO) { save(context, appId, load(context, appId).also(change)) }
            SnackbarManager.show(done)
        }
    }

    // ---- 저장

    private fun prefs(context: Context) = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    /** 진단 파일에 넣을 원문. */
    fun raw(context: Context, appId: String): String? = prefs(context).getString(appId, null)

    @Synchronized
    private fun load(context: Context, appId: String): State {
        val text = raw(context, appId) ?: return State()
        return runCatching {
            val json = JSONObject(text)
            State(
                goal = Goal.entries.firstOrNull { it.name == json.optString("goal") },
                original = json.optJSONObject("original")?.let(Tuning::fromJson),
                next = json.optJSONObject("next")?.let(Tuning::fromJson),
                pending = json.optJSONObject("pending")?.let {
                    Pending(
                        it.getString("key"), it.getString("reason"),
                        Tuning.fromJson(it.getJSONObject("before")), Tuning.fromJson(it.getJSONObject("after")),
                        SessionSummary.fromJson(it.getJSONObject("baseline")),
                    )
                },
                last = json.optJSONObject("last")?.let(SessionSummary::fromJson),
                rejected = json.optJSONArray("rejected").strings().toMutableSet(),
                log = json.optJSONArray("log").strings().toMutableList(),
            )
        }.onFailure { Timber.tag(TAG).w(it, "state unreadable, starting over") }.getOrDefault(State())
    }

    @Synchronized
    private fun save(context: Context, appId: String, state: State) {
        val json = JSONObject()
            .put("goal", state.goal?.name)
            .put("original", state.original?.toJson())
            .put("next", state.next?.toJson())
            .put(
                "pending",
                state.pending?.let {
                    JSONObject().put("key", it.key).put("reason", it.reason)
                        .put("before", it.before.toJson()).put("after", it.after.toJson())
                        .put("baseline", it.baseline.toJson())
                },
            )
            .put("last", state.last?.toJson())
            .put("rejected", JSONArray(state.rejected.toList()))
            .put("log", JSONArray(state.log.toList()))
        prefs(context).edit().putString(appId, json.toString()).apply()
    }

    private fun JSONArray?.strings(): List<String> = if (this == null) emptyList() else List(length()) { getString(it) }
}
