package app.gamenative.s24.detect

import app.gamenative.html5.fingerprint.DirectoryRef
import app.gamenative.html5.fingerprint.FingerprintResult
import app.gamenative.html5.fingerprint.JavaFileDirectoryRef
import app.gamenative.html5.fingerprint.fingerprint
import app.gamenative.html5.profile.EnginePackId
import java.io.File
import java.util.Locale

enum class Engine(val label: String) {
    MZ("RPG Maker MZ"),
    MV("RPG Maker MV"),
    RM2K("RPG Maker 2000/2003"),
    RGSS1("RPG Maker XP"),
    RGSS2("RPG Maker VX"),
    RGSS3("RPG Maker VX Ace"),
    WOLF("울프툴"),
    UNITY("유니티"),
    UNREAL("언리얼 엔진"),
    OTHER("일반 게임"),
    ;

    /** WebView로 바로 실행하는 엔진. */
    val isWeb: Boolean get() = this == MZ || this == MV

    companion object {
        fun fromName(name: String?): Engine? = entries.firstOrNull { it.name == name }
    }
}

data class Detection(
    val engine: Engine,
    val evidence: String,
    val needsRtp: Boolean = false,
)

/**
 * 게임 폴더의 파일 이름으로 엔진을 판별한다. 위에서부터 검사하고 처음 맞은 것을 쓴다.
 * [DirectoryRef.exists]는 저장 위치에 따라 대소문자를 구분할 수 있어, 목록을 받아 소문자로 비교한다.
 */
object EngineDetector {
    fun detect(dir: DirectoryRef): Detection =
        detectUnpackedWeb(dir) ?: detectNative(dir)

    /** zip이나 exe에 묶인 MV까지 찾는다. */
    fun detect(dir: File): Detection {
        val ref = JavaFileDirectoryRef(dir)
        detectUnpackedWeb(ref)?.let { return it }

        val packed = runCatching { fingerprint(dir) }.getOrNull() as? FingerprintResult.Matched
        if (packed?.engine == EnginePackId.RMMV) {
            return Detection(Engine.MV, packed.webRoot.ifEmpty { "package.json" })
        }
        return detectNative(ref)
    }

    private fun detectUnpackedWeb(dir: DirectoryRef): Detection? = when {
        dir.exists("js/rmmz_core.js") && dir.exists("data/System.json") ->
            Detection(Engine.MZ, "js/rmmz_core.js")
        dir.exists("www/js/rpg_core.js") ->
            Detection(Engine.MV, "www/js/rpg_core.js")
        else -> null
    }

    private fun detectNative(dir: DirectoryRef): Detection {
        // 소문자 이름 -> 실제 이름
        val names = dir.listFiles("").associateBy { it.lowercase(Locale.ROOT) }

        (names["rpg_rt.ldb"] ?: names["rpg_rt.exe"])?.let { found ->
            val ini = names["rpg_rt.ini"]?.let(dir::readText).orEmpty()
            return Detection(Engine.RM2K, found, needsRtp = iniValue(ini, "FullPackageFlag") != "1")
        }

        val gameIni = names["game.ini"]?.let(dir::readText).orEmpty()
        val library = iniValue(gameIni, "Library").orEmpty().uppercase(Locale.ROOT)
        RGSS.forEach { (engine, archive, libraryTag) ->
            val found = names[archive] ?: names["game.ini"]?.takeIf { libraryTag in library }
            if (found != null) return Detection(engine, found, needsRtp = needsRtp(engine, gameIni))
        }

        detectWolf(dir, names)?.let { return Detection(Engine.WOLF, it) }
        detectUnity(names)?.let { return Detection(Engine.UNITY, it) }
        detectUnreal(dir, names)?.let { return Detection(Engine.UNREAL, it) }
        return Detection(Engine.OTHER, "")
    }

    private fun detectWolf(dir: DirectoryRef, names: Map<String, String>): String? {
        names["data.wolf"]?.let { return it }
        val data = names["data"] ?: return null
        val found = dir.listFiles(data).firstOrNull {
            it.endsWith(".wolf", ignoreCase = true) || it.equals("BasicData", ignoreCase = true)
        } ?: return null
        return "$data/$found"
    }

    // "_Data"로 끝나는 폴더만 보면 Save_Data 같은 폴더도 걸린다. exe와 짝이 맞는 것만 인정한다.
    private fun detectUnity(names: Map<String, String>): String? {
        names["unityplayer.dll"]?.let { return it }
        names["gameassembly.dll"]?.let { return it }
        names["monobleedingedge"]?.let { return it }
        names["unitycrashhandler64.exe"]?.let { return it }
        names["unitycrashhandler32.exe"]?.let { return it }
        return names.keys
            .filter { it.endsWith(".exe") }
            .firstNotNullOfOrNull { names[it.removeSuffix(".exe") + "_data"] }
    }

    private fun detectUnreal(dir: DirectoryRef, names: Map<String, String>): String? {
        names["engine"]?.let { engineDir ->
            val engineEntries = dir.listFiles(engineDir).map { it.lowercase(Locale.ROOT) }.toSet()
            if ("binaries" in engineEntries) return "$engineDir/Binaries"
            if ("extras" in engineEntries) return "$engineDir/Extras"
        }
        for (entry in names.values) {
            if (entry.endsWith(".exe", ignoreCase = true) || entry.endsWith(".dll", ignoreCase = true)) continue
            val subEntries = dir.listFiles(entry)
            val binaries = subEntries.firstOrNull { it.equals("Binaries", ignoreCase = true) } ?: continue
            val win64 = dir.listFiles("$entry/$binaries").firstOrNull { it.equals("Win64", ignoreCase = true) } ?: continue
            val shipping = dir.listFiles("$entry/$binaries/$win64").firstOrNull {
                it.endsWith("-Win64-Shipping.exe", ignoreCase = true)
            }
            if (shipping != null) return "$entry/$binaries/$win64/$shipping"
        }
        return null
    }

    private fun needsRtp(engine: Engine, gameIni: String): Boolean {
        val keys = if (engine == Engine.RGSS1) listOf("RTP1", "RTP2", "RTP3") else listOf("RTP")
        return keys.any { !iniValue(gameIni, it).isNullOrEmpty() }
    }

    internal fun iniValue(text: String, key: String): String? = text.lineSequence()
        .map { it.split('=', limit = 2) }
        .firstOrNull { it.size == 2 && it[0].trim().equals(key, ignoreCase = true) }
        ?.get(1)
        ?.trim()

    private val RGSS = listOf(
        Triple(Engine.RGSS3, "game.rgss3a", "RGSS3"),
        Triple(Engine.RGSS2, "game.rgss2a", "RGSS2"),
        Triple(Engine.RGSS1, "game.rgssad", "RGSS1"),
    )
}

/** 압축을 풀면 `게임명/게임명/Game.exe`처럼 한두 겹 더 들어간 경우가 많다. */
object GameRoot {
    fun resolve(folder: File): File {
        var current = folder
        repeat(2) {
            val children = current.listFiles().orEmpty().filterNot { it.name.startsWith(".") }
            if (children.any { it.isFile && it.name.endsWith(".exe", ignoreCase = true) }) return current
            if (EngineDetector.detect(JavaFileDirectoryRef(current)).engine != Engine.OTHER) return current
            val singleDir = children.singleOrNull { it.isDirectory } ?: return current
            current = singleDir
        }
        return current
    }
}
