package app.gamenative.s24.ui

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import app.gamenative.data.GameSource
import app.gamenative.s24.detect.Engine
import app.gamenative.s24.detect.ExePicker
import app.gamenative.s24.diag.DiagExport
import app.gamenative.s24.profile.AutoProfile
import app.gamenative.s24.profile.RenderFallback
import app.gamenative.s24.save.SaveBackup
import app.gamenative.s24.session.S24State
import app.gamenative.ui.util.SnackbarManager
import app.gamenative.utils.ContainerUtils
import app.gamenative.utils.CustomGameScanner
import com.winlator.container.Container
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber

/** 게임 메뉴의 "빠른 설정". 세이브와 실행 파일 항목은 직접 추가한 게임에만 나온다. */
class GameMenu private constructor(private val activity: Activity, private val appId: String) {
    private val scope = CoroutineScope(Dispatchers.Main)

    private fun open() = ui {
        val container = withContext(Dispatchers.IO) {
            if (ContainerUtils.hasContainer(activity, appId)) ContainerUtils.getContainer(activity, appId) else null
        }
        val custom = GameSource.CUSTOM_GAME.matches(appId)
        if (container == null || (custom && container.getExtra(AutoProfile.EXTRA_PROFILE_VERSION).isEmpty())) {
            SnackbarManager.show("게임을 한 번 실행한 뒤에 쓸 수 있습니다.")
            return@ui
        }
        val engine = Engine.fromName(container.getExtra(AutoProfile.EXTRA_ENGINE)) ?: Engine.OTHER
        val onWeb = container.containerVariant.equals(Container.CONTAINER_VARIANT_HTML5, ignoreCase = true)
        val items = buildList<Pair<String, () -> Unit>> {
            if (!onWeb) add("실행이 안 될 때 (그래픽 방식 바꾸기)" to ::chooseRenderer)
            if (custom) {
                add("세이브 백업하기" to ::backup)
                add("세이브 되돌리기" to ::chooseBackup)
            }
            if (custom && engine.isWeb) {
                add((if (onWeb) "실행 방식: 윈도우 방식으로 바꾸기" else "실행 방식: 빠른 방식으로 바꾸기") to { switchRoute(toWine = onWeb) })
            }
            if (!onWeb) {
                add("글자가 깨질 때 (언어 바꾸기)" to ::chooseLanguage)
                add("화면 크기 바꾸기" to ::chooseScreenSize)
                add("FPS 제한 바꾸기" to ::chooseFps)
                add("CPU 번역기 바꾸기" to ::chooseTranslator)
                if (custom) add("실행 파일 바꾸기" to ::chooseExe)
            }
            if (custom) add("게임 종류 직접 정하기 · 자동 설정 다시" to ::chooseEngine)
            add("진단 파일 저장" to { ui { DiagExport.exportAndNotify(activity.applicationContext, appId) } })
        }
        choose(withContext(Dispatchers.IO) { title(engine, custom, onWeb) }, items.map { it.first }) { items[it].second() }
    }

    /** 엔진 · 실행 방식 · 지난 결과 · 마지막 백업 */
    private fun title(engine: Engine, custom: Boolean, onWeb: Boolean): String = buildList {
        if (custom) add(engine.label)
        add(if (onWeb) "빠른 방식" else "윈도우 방식")
        S24State.lastResult(activity, appId)?.let { add("지난번 $it") }
        if (custom) {
            SaveBackup.list(activity, appId).firstOrNull()
                ?.let { add("백업 " + SimpleDateFormat("M/d HH:mm", Locale.KOREA).format(Date(it.lastModified()))) }
        }
    }.joinToString(" · ")

    private fun chooseRenderer() = ui {
        val container = withContext(Dispatchers.IO) { ContainerUtils.getContainer(activity, appId) }
        val engine = Engine.fromName(container.getExtra(AutoProfile.EXTRA_ENGINE))
        val data = ContainerUtils.toContainerData(container)
        val steps = RenderFallback.steps(engine)
        val current = RenderFallback.current(data, engine)
        val names = steps.mapIndexed { index, step -> "${index + 1}. ${step.label}" + if (index == current) " ← 지금" else "" }
        choose("위에서부터 하나씩 바꿔 보세요", names) { index ->
            ui {
                val ok = withContext(Dispatchers.IO) { RenderFallback.use(activity, appId, data, steps[index]) }
                SnackbarManager.show(if (ok) "${steps[index].label}(으)로 바꿨습니다. 게임을 다시 실행해 보세요." else "설정을 저장하지 못했습니다. (E-03)")
            }
        }
    }

    private fun chooseTranslator() {
        val items = listOf("FEXCore (기본)" to "FEXCore", "Box64 (32비트 게임이 안 될 때)" to "Box64")
        choose("CPU 번역기", items.map { it.first }) { index -> apply("${items[index].second}로 바꿨습니다.") { it.copy(emulator = items[index].second) } }
    }

    private fun chooseEngine() {
        val engines: List<Engine?> = listOf<Engine?>(null) + Engine.entries
        choose("게임 종류", engines.map { it?.label ?: "자동으로 알아내기" }) { index ->
            S24State.setManualEngine(activity, appId, engines[index]?.name)
            edit("다음에 실행할 때 설정을 새로 맞춥니다.") { it.putExtra(AutoProfile.EXTRA_PROFILE_VERSION, "") }
        }
    }

    private fun backup() = ui {
        SnackbarManager.show(
            when (val result = SaveBackup.backup(activity, appId)) {
                is SaveBackup.Result.Saved -> "세이브를 백업했습니다: 문서/Y91/Backups"
                SaveBackup.Result.Unchanged -> "지난 백업 이후 바뀐 세이브가 없습니다."
                SaveBackup.Result.NoSaves -> "아직 세이브 파일이 없습니다."
                is SaveBackup.Result.Failed -> result.message
            },
        )
    }

    private fun chooseBackup() = ui {
        val backups = withContext(Dispatchers.IO) { SaveBackup.list(activity, appId) }
        if (backups.isEmpty()) {
            SnackbarManager.show("백업이 없습니다.")
            return@ui
        }
        val format = SimpleDateFormat("M월 d일 HH:mm", Locale.KOREA)
        val names = backups.map {
            format.format(Date(it.lastModified())) + if (it.name.startsWith("before-restore")) " (되돌리기 직전)" else ""
        }
        choose("어느 때로 되돌릴까요?", names) { confirmRestore(backups[it], names[it]) }
    }

    private fun confirmRestore(file: File, name: String) {
        AlertDialog.Builder(activity)
            .setTitle("$name 세이브로 되돌릴까요?")
            .setMessage("지금 세이브는 '되돌리기 직전' 백업으로 남겨 둡니다.")
            .setPositiveButton("되돌리기") { _, _ ->
                ui {
                    val result = SaveBackup.restore(activity, appId, file)
                    SnackbarManager.show(if (result is SaveBackup.Result.Failed) result.message else "세이브를 되돌렸습니다.")
                }
            }
            .setNegativeButton("취소", null)
            .show()
    }

    private fun switchRoute(toWine: Boolean) = ui {
        withContext(Dispatchers.IO) {
            if (toWine) {
                S24State.requestWine(activity, appId)
            } else {
                S24State.clearWineRequest(activity, appId)
                ContainerUtils.getContainer(activity, appId).apply {
                    putExtra(AutoProfile.EXTRA_PROFILE_VERSION, "")
                    saveData()
                }
            }
        }
        SnackbarManager.show("다음 실행부터 바뀝니다.")
    }

    // "korean"이 아니라 "koreana"라야 로케일이 적용된다.
    private fun chooseLanguage() {
        val languages = listOf("일본어" to "japanese", "한국어" to "koreana", "영어" to "english")
        choose("게임 언어", languages.map { it.first }) { index ->
            apply("${languages[index].first}로 바꿨습니다.") { it.copy(language = languages[index].second) }
        }
    }

    private fun chooseScreenSize() {
        val sizes = listOf("640x480", "800x600", "1280x720", "1600x900", "1920x1080")
        choose("화면 크기 (작을수록 빠름)", sizes) { index -> apply("${sizes[index]}로 바꿨습니다.") { it.copy(screenSize = sizes[index]) } }
    }

    private fun chooseExe() = ui {
        val folder = CustomGameScanner.getFolderPathFromAppId(appId) ?: return@ui
        val files = withContext(Dispatchers.IO) { CustomGameScanner.findAllValidExeFiles(File(folder)) }
        if (files.isEmpty()) {
            SnackbarManager.show("실행 파일(.exe)이 없습니다. (E-02)")
            return@ui
        }
        val exe = ExePicker.pick(activity, files) ?: return@ui
        apply("실행 파일을 바꿨습니다.") { it.copy(executablePath = exe) }
    }

    private fun chooseFps() {
        val values = listOf(30, 45, 60, 90, 120)
        choose("FPS 제한 (낮을수록 발열·배터리가 줄어듭니다)", values.map { "$it" }) { index ->
            edit("FPS를 ${values[index]}로 제한합니다.") {
                it.putExtra("fpsLimiterEnabled", true)
                it.putExtra("fpsLimiterTarget", values[index])
            }
        }
    }

    private fun apply(done: String, change: (com.winlator.container.ContainerData) -> com.winlator.container.ContainerData) = ui {
        val ok = withContext(Dispatchers.IO) {
            val data = change(ContainerUtils.toContainerData(ContainerUtils.getContainer(activity, appId)))
            ContainerUtils.applyToContainerGated(activity, appId, data, "s24_menu")
        }
        SnackbarManager.show(if (ok) done else "설정을 저장하지 못했습니다. (E-03)")
    }

    private fun edit(done: String, change: (Container) -> Unit) = ui {
        withContext(Dispatchers.IO) {
            ContainerUtils.getContainer(activity, appId).apply {
                change(this)
                saveData()
            }
        }
        SnackbarManager.show(done)
    }

    private fun choose(title: String, items: List<String>, onPick: (Int) -> Unit) {
        AlertDialog.Builder(activity)
            .setTitle(title)
            .setItems(items.toTypedArray()) { _, index -> onPick(index) }
            .setNegativeButton("닫기", null)
            .show()
    }

    private fun ui(block: suspend CoroutineScope.() -> Unit) {
        scope.launch {
            try {
                if (!activity.isFinishing && !activity.isDestroyed) block()
            } catch (e: java.io.IOException) {
                Timber.tag("S24Menu").e(e, "menu action failed")
                SnackbarManager.show("처리하지 못했습니다. 저장 공간을 확인해 주세요.")
            }
        }
    }

    companion object {
        fun show(context: Context, appId: String) {
            (context as? Activity)?.let { GameMenu(it, appId).open() }
        }
    }
}
