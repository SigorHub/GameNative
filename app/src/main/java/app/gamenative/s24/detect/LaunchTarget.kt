package app.gamenative.s24.detect

import android.content.Context
import app.gamenative.s24.profile.AutoProfile
import app.gamenative.s24.runner.RunnerKind
import app.gamenative.s24.session.S24State
import app.gamenative.utils.ContainerUtils
import java.io.File
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 사용자가 고를 수 있는 실행 대상. [exe]가 null이면 exe 없이 내장 WebView로 연다. */
data class LaunchTarget(val label: String, val exe: String?)

/** 게임 폴더와 별개로 "무엇을 실행할지"를 사용자가 직접 정하게 한다. */
object LaunchTargets {
    private const val MAX_DEPTH = 4

    fun list(folder: File): List<LaunchTarget> {
        val engine = EngineDetector.detect(GameRoot.resolve(folder)).engine
        val files = folder.walkTopDown().maxDepth(MAX_DEPTH)
            .filter { it.isFile && it.name.endsWith(".exe", ignoreCase = true) }
            .filterNot { it.name.startsWith("unins", ignoreCase = true) }
            .map { it.relativeTo(folder).path.replace('\\', '/') to SelfExtractor.isArchive(it) }
            .toList()
        return build(engine, files)
    }

    /** [files]는 (폴더 기준 경로, 압축 풀기 파일인지). 추천할 것이 위로 오게 정렬한다. */
    internal fun build(engine: Engine, files: List<Pair<String, Boolean>>): List<LaunchTarget> = buildList {
        if (engine.isWeb) add(LaunchTarget("${engine.label} 바로 실행 (HTML · 추천)", null))
        files.sortedWith(
            compareBy({ it.second }, { ExeSelector.isHelper(it.first) }, { it.first.count { c -> c == '/' } }, { it.first.lowercase(Locale.ROOT) }),
        ).forEach { (path, archive) ->
            add(
                LaunchTarget(
                    when {
                        archive -> "$path  (압축 풀기 파일)"
                        engine.isWeb -> "$path  (Wine으로 실행)"
                        else -> path
                    },
                    path,
                ),
            )
        }
    }

    /** 고른 것을 저장했으면 그 대상을, 취소했으면 null을 돌려준다. 다음 실행 때 설정을 새로 맞춘다. */
    suspend fun ask(context: Context, appId: String, folder: File, targets: List<LaunchTarget>): LaunchTarget? {
        val displayTitle = app.gamenative.utils.GameMetadataManager.getDisplayName(folder) ?: folder.name
        val label = ExePicker.pick(context, targets.map { it.label }, "무엇을 실행할까요?\n$displayTitle") ?: return null
        val target = targets.first { it.label == label }
        withContext(Dispatchers.IO) {
            S24State.setPickedExe(context, appId, target.exe)
            if (targets.any { it.exe == null }) {
                S24State.setRunnerOverride(context, appId, (if (target.exe == null) RunnerKind.WEBVIEW else RunnerKind.WINE).id)
            }
            if (ContainerUtils.hasContainer(context, appId)) {
                ContainerUtils.getContainer(context, appId).apply {
                    putExtra(AutoProfile.EXTRA_PROFILE_VERSION, "")
                    saveData()
                }
            }
        }
        return target
    }
}
