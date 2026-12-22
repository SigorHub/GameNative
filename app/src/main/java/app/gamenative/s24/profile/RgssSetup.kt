package app.gamenative.s24.profile

import android.os.Environment
import app.gamenative.s24.detect.Engine
import app.gamenative.s24.detect.EngineDetector
import app.gamenative.s24.save.RegFile
import com.winlator.container.Container
import com.winlator.container.ContainerFiles
import com.winlator.core.FileUtils
import java.io.File
import timber.log.Timber

/**
 * RPG Maker XP/VX/VX Ace가 켜지는 데 필요한 Wine 레지스트리 값을 채운다.
 *
 * RTP(공용 소재): 등록이 없으면 게임이 켜지기도 전에 "RTP is required"로 끝난다. `문서/Y91/RTP/<이름>`에 RTP가 있으면 그 폴더를,
 * 없으면 빈 폴더를 알려 준다. 필요한 소재를 게임 안에 모두 넣어 둔 게임은 빈 폴더로도 끝까지 돌아간다.
 *
 * 화면: 게임은 GDI로 그리고 DirectDraw는 화면 동기화에만 쓴다. 기본 설정이면 DirectDraw의 OpenGL 화면이 게임 창을
 * 덮어 검게만 보이므로, 이 실행 파일만 GDI로 돌린다.
 *
 * 효과음: 새 효과음을 낼 때마다 등록된 ACM 코덱을 모두 세 번씩 열어 봐서 0.5초쯤 멈춘다. 게임의 wav가 실제로 쓰는
 * 코덱만 남긴다. ogg와 mp3는 ACM을 거치지 않는다.
 */
object RgssSetup {
    private const val TAG = "S24Rgss"
    private const val FOLDER = "Y91RTP"
    private const val HEADER_BYTES = 8192

    fun ensure(container: Container, gameDir: File?) {
        val engine = Engine.fromName(container.getExtra(AutoProfile.EXTRA_ENGINE)) ?: return
        val product = product(engine) ?: return
        runCatching {
            val ini = gameDir?.listFiles()?.firstOrNull { it.name.equals("Game.ini", ignoreCase = true) }
                ?.readText(Charsets.ISO_8859_1).orEmpty()
            val prefix = File(container.rootDir, ".wine")
            val systemReg = File(prefix, "system.reg")
            val reg = RegFile.read(systemReg)
            var changed = false
            names(engine, ini).forEach { name ->
                link(File(prefix, "drive_c/$FOLDER/$name"), name)
                changed = register(reg, product, name) || changed
            }
            if (changed) reg.writeTo(systemReg)
        }.onFailure { Timber.tag(TAG).w(it, "RTP not registered") }
        runCatching {
            val userReg = File(container.rootDir, ".wine/user.reg")
            val reg = RegFile.read(userReg)
            if (useGdi(reg, container.executablePath)) reg.writeTo(userReg)
        }.onFailure { Timber.tag(TAG).w(it, "renderer not set") }
        runCatching { trimCodecs(container, gameDir) }.onFailure { Timber.tag(TAG).w(it, "codecs not trimmed") }
    }

    private fun product(engine: Engine): String? = when (engine) {
        Engine.RGSS1 -> "RGSS"
        Engine.RGSS2 -> "RGSS2"
        Engine.RGSS3 -> "RGSS3"
        else -> null
    }

    /** 게임이 요구하는 RTP 이름. 폴더 이름으로도 쓰므로 경로가 될 수 있는 글자는 받지 않는다. */
    internal fun names(engine: Engine, gameIni: String): List<String> {
        val keys = if (engine == Engine.RGSS1) listOf("RTP1", "RTP2", "RTP3") else listOf("RTP")
        return keys.mapNotNull { EngineDetector.iniValue(gameIni, it) }
            .filter { it.isNotEmpty() && it != "." && it != ".." && it.none { c -> c in "\\/:*?\"<>|" } }
            .distinct()
    }

    /** 새로 적은 값이 있으면 true. 32비트 게임은 Wow6432Node 쪽을 읽는다. */
    internal fun register(reg: RegFile, product: String, name: String): Boolean {
        val path = "C:\\$FOLDER\\$name"
        return listOf("Software\\Enterbrain\\$product\\RTP", "Software\\Wow6432Node\\Enterbrain\\$product\\RTP").count { key ->
            // 게임과 함께 온 설치 프로그램이 이미 등록했으면 그대로 둔다.
            (reg.getString(key, name) == null).also { if (it) reg.setString(key, name, path) }
        } > 0
    }

    internal fun useGdi(reg: RegFile, exePath: String): Boolean {
        val exe = exePath.substringAfterLast('\\').substringAfterLast('/').ifEmpty { return false }
        val key = "Software\\Wine\\AppDefaults\\$exe\\Direct3D"
        if (reg.getString(key, "renderer") != null) return false
        reg.setString(key, "renderer", "gdi")
        return true
    }

    // wav 형식 번호 → system.ini의 ACM 드라이버
    private val CODECS = listOf(
        setOf(0x11) to "msacm.imaadpcm=imaadp32.acm",
        setOf(0x02) to "msacm.msadpcm=msadp32.acm",
        setOf(0x06, 0x07) to "msacm.msg711=msg711.acm",
        setOf(0x50, 0x55) to "msacm.l3acm=l3codeca.acm",
        setOf(0x31) to "msacm.msgsm610=msgsm32.acm",
    )

    private fun trimCodecs(container: Container, gameDir: File?) {
        val audio = gameDir?.listFiles()?.firstOrNull { it.isDirectory && it.name.equals("Audio", ignoreCase = true) } ?: return
        val formats = audio.walkTopDown().maxDepth(3)
            .filter { it.extension.equals("wav", ignoreCase = true) }
            .mapNotNull { file -> wavFormat(head(file)) }
            .toSet()
        // 게임 폴더의 파일이 공용 파일보다 먼저 쓰인다.
        val own = File(container.rootDir, ".wine/drive_c/windows/system.ini")
        val source = ContainerFiles.resolve(container, "drive_c/windows/system.ini") ?: return
        val before = source.readText(Charsets.ISO_8859_1)
        val after = systemIni(before, formats)
        if (after != before) own.writeText(after, Charsets.ISO_8859_1)
    }

    private fun head(file: File): ByteArray = file.inputStream().use { input ->
        val buffer = ByteArray(HEADER_BYTES)
        buffer.copyOf(input.read(buffer).coerceAtLeast(0))
    }

    internal fun systemIni(text: String, formats: Set<Int>): String {
        val eol = if ("\r\n" in text) "\r\n" else "\n"
        val wanted = CODECS.filter { (tags, _) -> tags.any(formats::contains) }.map { it.second }
        return text.split(eol).filterNot { it.startsWith("msacm.", ignoreCase = true) }
            .flatMap { if (it.trim().equals("[drivers32]", ignoreCase = true)) listOf(it) + wanted else listOf(it) }
            .joinToString(eol)
    }

    /** wav 앞부분에서 소리 형식 번호를 읽는다. wav가 아니거나 앞부분에 없으면 null. */
    internal fun wavFormat(head: ByteArray): Int? {
        fun byte(at: Int) = head[at].toInt() and 0xff
        fun tag(at: Int) = String(head, at, 4, Charsets.ISO_8859_1)
        if (head.size < 12 || tag(0) != "RIFF" || tag(8) != "WAVE") return null
        var at = 12L
        while (at + 10 <= head.size) {
            val i = at.toInt()
            if (tag(i) == "fmt ") return byte(i + 8) or (byte(i + 9) shl 8)
            val size = byte(i + 4).toLong() or (byte(i + 5).toLong() shl 8) or (byte(i + 6).toLong() shl 16) or (byte(i + 7).toLong() shl 24)
            at += 8 + size + (size and 1)
        }
        return null
    }

    private fun link(target: File, name: String) {
        @Suppress("DEPRECATION")
        val docs = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS)
        val shared = File(docs, "Y91/RTP/$name").takeIf { it.isDirectory }
        target.parentFile?.mkdirs()
        if (shared == null) {
            if (!target.isDirectory) {
                target.delete() // 가리키던 폴더가 사라진 링크
                target.mkdirs()
            }
        } else if (target.canonicalPath != shared.canonicalPath) {
            // 빈 폴더이거나 예전 링크일 때만 지워진다. 안에 파일이 있으면 그대로 쓴다.
            if (!target.exists() || target.delete()) FileUtils.symlink(shared, target)
        }
    }
}
