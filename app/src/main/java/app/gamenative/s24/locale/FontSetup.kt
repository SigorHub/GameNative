package app.gamenative.s24.locale

import android.content.Context
import app.gamenative.s24.save.RegFile
import com.winlator.container.Container
import java.io.File
import timber.log.Timber

/**
 * 게임이 찾는 윈도우 폰트를 공개 라이선스(OFL) 폰트로 연결한다. 고정폭은 고정폭끼리 연결한다.
 * 폭이 달라지면 대사 줄바꿈이 어긋난다.
 *
 * Wine은 같은 이름의 폰트가 실제로 있으면 그것을 먼저 쓰므로, 게임이 넣은 폰트를 가리지 않는다.
 */
object FontSetup {
    const val EXTRA_FONT_VERSION = "s24.fontVersion"
    private const val FONT_VERSION = "1"
    private const val ASSET_DIR = "s24fonts"
    private const val FONTS_KEY = "Software\\Microsoft\\Windows NT\\CurrentVersion\\Fonts"
    private const val REPLACEMENTS_KEY = "Software\\Wine\\Fonts\\Replacements"

    internal class Font(val file: String, val family: String, val replaces: List<String>)

    internal val FONTS = listOf(
        Font("BIZUDGothic-Regular.ttf", "BIZ UDGothic", listOf("MS Gothic", "ＭＳ ゴシック")),
        Font("BIZUDPGothic-Regular.ttf", "BIZ UDPGothic", listOf("MS PGothic", "ＭＳ Ｐゴシック", "MS UI Gothic", "Meiryo", "メイリオ")),
        Font("BIZUDMincho-Regular.ttf", "BIZ UDMincho", listOf("MS Mincho", "ＭＳ 明朝", "MS PMincho", "ＭＳ Ｐ明朝")),
        Font("NanumGothicCoding-Regular.ttf", "NanumGothicCoding", listOf("GulimChe", "굴림체", "DotumChe", "돋움체")),
        Font("NanumGothic-Regular.ttf", "NanumGothic", listOf("Gulim", "굴림", "Dotum", "돋움", "Malgun Gothic", "맑은 고딕")),
        Font("NanumMyeongjo-Regular.ttf", "NanumMyeongjo", listOf("Batang", "바탕")),
    )

    /** 설치한 폰트가 바뀌었으면 true. 실패해도 게임 실행은 막지 않는다. */
    fun ensure(context: Context, container: Container): Boolean = runCatching {
        val bundled = context.assets.list(ASSET_DIR).orEmpty().toSet()
        val fonts = FONTS.filter { it.file in bundled }
        if (fonts.isEmpty()) return false

        val prefix = File(container.rootDir, ".wine")
        val fontsDir = File(prefix, "drive_c/windows/Fonts").existingIgnoringCase()
        // 앱을 업데이트하며 폰트가 늘어나도 다시 설치되도록 개수를 함께 적는다.
        val version = "$FONT_VERSION:${fonts.size}"
        val installed = fonts.all { File(fontsDir, it.file).isFile }
        if (installed && container.getExtra(EXTRA_FONT_VERSION) == version) return false

        fontsDir.mkdirs()
        fonts.forEach { font ->
            context.assets.open("$ASSET_DIR/${font.file}").use { input ->
                File(fontsDir, font.file).outputStream().use { input.copyTo(it) }
            }
        }
        register(File(prefix, "system.reg"), File(prefix, "user.reg"), fonts)
        container.putExtra(EXTRA_FONT_VERSION, version)
        true
    }.onFailure { Timber.tag("S24FontSetup").w(it, "font setup failed") }.getOrDefault(false)

    internal fun register(systemReg: File, userReg: File, fonts: List<Font>) {
        val system = RegFile.read(systemReg)
        fonts.forEach { system.setString(FONTS_KEY, "${it.family} (TrueType)", it.file) }
        system.writeTo(systemReg)

        val user = RegFile.read(userReg)
        fonts.forEach { font ->
            font.replaces.forEach { wanted -> user.setString(REPLACEMENTS_KEY, wanted, font.family) }
        }
        user.writeTo(userReg)
    }

    private fun File.existingIgnoringCase(): File =
        parentFile?.listFiles()?.firstOrNull { it.name.equals(name, ignoreCase = true) } ?: this
}
