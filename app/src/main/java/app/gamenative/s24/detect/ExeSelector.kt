package app.gamenative.s24.detect

import app.gamenative.html5.fingerprint.DirectoryRef
import java.util.Locale

sealed interface ExeChoice {
    data class Chosen(val path: String) : ExeChoice

    /** 하나로 정할 수 없다. 사용자가 고른다. */
    data class NeedsPick(val candidates: List<String>) : ExeChoice

    data object None : ExeChoice
}

object ExeSelector {
    private val EXCLUDED_NAMES = setOf("notification_helper.exe", "crashpad_handler.exe", "config.exe")
    private val EXCLUDED_PARTS = listOf(
        "unitycrashhandler",
        "crashreport",
        "crashhandler",
        "ueprereq",
        "ue4prereq",
        "setup",
        "install",
        "vcredist",
        "vc_redist",
        "dxwebsetup",
        "dxsetup",
        "dotnetfx",
    )

    /** [candidates]는 [root] 기준 상대 경로이고 구분자는 `/`다. */
    fun select(engine: Engine, candidates: List<String>, root: DirectoryRef): ExeChoice {
        if (candidates.isEmpty()) return ExeChoice.None
        // 전부 제외 대상이면 이름만 비슷한 게임일 수 있으므로 사용자에게 맡긴다.
        val usable = candidates.filterNot(::isExcluded).ifEmpty { return ExeChoice.NeedsPick(candidates) }

        preferred(engine, usable, root)?.let { return ExeChoice.Chosen(it) }
        return usable.singleOrNull()?.let(ExeChoice::Chosen) ?: ExeChoice.NeedsPick(usable)
    }

    /** 설치·설정·오류 보고처럼 게임 본체가 아닌 것. */
    fun isHelper(path: String): Boolean = isExcluded(path)

    private fun isExcluded(path: String): Boolean {
        val name = path.substringAfterLast('/').lowercase(Locale.ROOT)
        return name in EXCLUDED_NAMES || EXCLUDED_PARTS.any { it in name }
    }

    private fun preferred(engine: Engine, usable: List<String>, root: DirectoryRef): String? = when (engine) {
        Engine.UNITY -> usable.filter { hasUnityData(it, root) }.singleOrNull()
        Engine.UNREAL -> selectUnrealExe(usable)
        Engine.RM2K -> named(usable, "RPG_RT.exe")
        Engine.RGSS1, Engine.RGSS2, Engine.RGSS3 -> named(usable, "Game.exe")
        Engine.WOLF -> named(usable, "Game.exe") ?: named(usable, "GamePro.exe")
        Engine.MV, Engine.MZ -> named(usable, "Game.exe") ?: named(usable, "nw.exe")
        Engine.OTHER -> null
    }

    private fun selectUnrealExe(usable: List<String>): String? {
        val shipping = usable.firstOrNull {
            it.substringAfterLast('/').endsWith("-Win64-Shipping.exe", ignoreCase = true)
        }
        // Prefer the matching top-level UE4/UE5 launcher stub (keeps CWD at game root and forwards args).
        val topLevel = usable.filter { '/' !in it }
        if (topLevel.size == 1 && shipping != null) {
            return topLevel.first()
        }
        return shipping ?: topLevel.singleOrNull()
    }

    private fun named(usable: List<String>, name: String): String? =
        usable.firstOrNull { it.equals(name, ignoreCase = true) }

    private fun hasUnityData(path: String, root: DirectoryRef): Boolean {
        val parent = path.substringBeforeLast('/', "")
        val dataDir = path.substringAfterLast('/').dropLast(".exe".length) + "_Data"
        return root.listFiles(parent).any { it.equals(dataDir, ignoreCase = true) }
    }
}
