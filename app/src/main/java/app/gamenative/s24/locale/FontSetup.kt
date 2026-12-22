package app.gamenative.s24.locale

import android.graphics.fonts.SystemFonts
import android.os.Build
import app.gamenative.s24.save.RegFile
import com.winlator.container.Container
import com.winlator.core.FileUtils
import java.io.File
import kotlin.math.abs
import timber.log.Timber

/**
 * 게임이 찾는 윈도우 폰트를 폰에 있는 시스템 폰트로 연결한다. 폰트 파일을 앱에 넣거나 복사하지 않고
 * Wine 폰트 폴더에 바로가기만 만든다.
 *
 * Wine은 같은 이름의 폰트가 실제로 있으면 그것을 먼저 쓰므로, 게임이 넣은 폰트를 가리지 않는다.
 */
object FontSetup {
    const val EXTRA_FONT_VERSION = "s24.fontVersion"
    private const val LINK_PREFIX = "s24-"
    private const val REPLACEMENTS_KEY = "Software\\Wine\\Fonts\\Replacements"

    internal class SystemFont(val file: File, val ttcIndex: Int, val weight: Int, val languages: Set<String>)

    /** [links]: 바로가기 이름 → 시스템 폰트, [replacements]: 윈도우 폰트 이름 → 시스템 폰트 이름. */
    internal data class Plan(val links: Map<String, File>, val replacements: Map<String, String>)

    private class Wanted(val language: String, val mono: List<String>, val sans: List<String>, val serif: List<String>)

    private val WANTED = listOf(
        Wanted(
            language = "ja",
            mono = listOf("MS Gothic", "ＭＳ ゴシック"),
            sans = listOf("MS PGothic", "ＭＳ Ｐゴシック", "MS UI Gothic", "Meiryo", "メイリオ"),
            serif = listOf("MS Mincho", "ＭＳ 明朝", "MS PMincho", "ＭＳ Ｐ明朝"),
        ),
        Wanted(
            language = "ko",
            mono = listOf("GulimChe", "굴림체", "DotumChe", "돋움체"),
            sans = listOf("Gulim", "굴림", "Dotum", "돋움", "Malgun Gothic", "맑은 고딕"),
            serif = listOf("Batang", "바탕"),
        ),
    )

    /** 연결이 바뀌었으면 true. 실패해도 게임 실행은 막지 않는다. */
    fun ensure(container: Container): Boolean = runCatching {
        val plan = plan(systemFonts())
        if (plan.links.isEmpty()) {
            Timber.tag("S24FontSetup").w("no Japanese or Korean system font found")
            return@runCatching false
        }

        val prefix = File(container.rootDir, ".wine")
        val fontsDir = File(prefix, "drive_c/windows/Fonts").existingIgnoringCase()
        // 폰 업데이트로 폰트 파일이 바뀌면 다시 연결되도록 내용을 그대로 적는다.
        val version = plan.toString().hashCode().toString()
        val linked = plan.links.keys.all { File(fontsDir, it).isFile }
        if (linked && container.getExtra(EXTRA_FONT_VERSION) == version) return@runCatching false

        fontsDir.mkdirs()
        fontsDir.listFiles().orEmpty().filter { it.name.startsWith(LINK_PREFIX) }.forEach { it.delete() }
        plan.links.forEach { (name, target) -> FileUtils.symlink(target, File(fontsDir, name)) }
        register(File(prefix, "user.reg"), plan)
        container.putExtra(EXTRA_FONT_VERSION, version)
        true
    }.onFailure { Timber.tag("S24FontSetup").w(it, "font setup failed") }.getOrDefault(false)

    internal fun plan(fonts: List<SystemFont>): Plan {
        val links = linkedMapOf<String, File>()
        val replacements = linkedMapOf<String, String>()
        WANTED.forEach { wanted ->
            val (serifs, sanses) = fonts
                .filter { wanted.language in it.languages }
                .sortedBy { abs(it.weight - 400) }
                .partition { it.file.name.contains("Serif", ignoreCase = true) }
            val sans = sanses.firstOrNull() ?: serifs.firstOrNull() ?: return@forEach
            val serif = serifs.firstOrNull() ?: sans

            val faces = SfntNames.families(sans.file)
            val sansFamily = faces.getOrNull(sans.ttcIndex) ?: return@forEach
            val serifFamily = SfntNames.families(serif.file).getOrNull(serif.ttcIndex) ?: sansFamily
            // 폭이 달라지면 대사 줄바꿈이 어긋나므로, 같은 파일에 고정폭이 있으면 그것을 쓴다.
            val region = sansFamily.substringAfterLast(' ')
            val monoFamily = faces.firstOrNull { it != null && "Mono" in it && it.endsWith(" $region") } ?: sansFamily

            listOf(sans, serif).forEach { links[LINK_PREFIX + it.file.name] = it.file }
            wanted.mono.forEach { replacements[it] = monoFamily }
            wanted.sans.forEach { replacements[it] = sansFamily }
            wanted.serif.forEach { replacements[it] = serifFamily }
        }
        return Plan(links, replacements)
    }

    internal fun register(userReg: File, plan: Plan) {
        val user = RegFile.read(userReg)
        plan.replacements.forEach { (wanted, family) -> user.setString(REPLACEMENTS_KEY, wanted, family) }
        user.writeTo(userReg)
    }

    private fun systemFonts(): List<SystemFont> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return emptyList()
        return SystemFonts.getAvailableFonts().mapNotNull { font ->
            val file = font.file?.takeIf { it.canRead() } ?: return@mapNotNull null
            val languages = (0 until font.localeList.size()).map { font.localeList[it].language }.toSet()
            SystemFont(file, font.ttcIndex, font.style.weight, languages)
        }.sortedWith(compareBy({ it.file.path }, { it.ttcIndex }))
    }

    private fun File.existingIgnoringCase(): File =
        parentFile?.listFiles()?.firstOrNull { it.name.equals(name, ignoreCase = true) } ?: this
}
