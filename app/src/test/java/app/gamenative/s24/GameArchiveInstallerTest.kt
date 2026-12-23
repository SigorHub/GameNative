package app.gamenative.s24

import android.app.Application
import app.gamenative.html5.fingerprint.JavaFileDirectoryRef
import app.gamenative.s24.archive.ArchiveCharsetDetector
import app.gamenative.s24.archive.FileArchiveSource
import app.gamenative.s24.archive.GameArchiveInstaller
import app.gamenative.s24.detect.Engine
import app.gamenative.s24.detect.EngineDetector
import app.gamenative.s24.detect.ExeChoice
import app.gamenative.s24.detect.ExeSelector
import app.gamenative.s24.detect.GameRoot
import app.gamenative.s24.profile.PresetTable
import com.winlator.container.ContainerData
import com.winlator.core.envvars.EnvVars
import java.io.File
import java.io.FileOutputStream
import java.nio.charset.Charset
import kotlinx.coroutines.runBlocking
import org.apache.commons.compress.archivers.zip.ZipArchiveEntry
import org.apache.commons.compress.archivers.zip.ZipArchiveOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class GameArchiveInstallerTest {
    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun installsCp949UnityGameArchiveWithUtf8NormalizationAndFlattening() = runBlocking {
        val archive = temp.newFile("샘플 3D 게임 v1.0.zip")
        writeLegacyZip(
            file = archive,
            charset = Charset.forName("x-windows-949"),
            entries = mapOf(
                "샘플 3D 게임/샘플 3D 게임/SampleUnityGame.exe" to "MZ-UNITY-EXE".toByteArray(),
                "샘플 3D 게임/샘플 3D 게임/UnityPlayer.dll" to "DLL".toByteArray(),
                "샘플 3D 게임/샘플 3D 게임/UnityCrashHandler64.exe" to "CRASH".toByteArray(),
                "샘플 3D 게임/샘플 3D 게임/SampleUnityGame_Data/resources.assets" to "ASSETS".toByteArray(),
                "샘플 3D 게임/샘플 3D 게임/한글패치/번역설정.txt" to "한글".toByteArray(Charsets.UTF_8),
                "__MACOSX/._SampleUnityGame.exe" to "JUNK".toByteArray(),
            ),
        )

        val importRoot = temp.newFolder("CustomGames")
        val outcome = GameArchiveInstaller.installCore(FileArchiveSource(listOf(archive)), importRoot)

        assertEquals("샘플 3D 게임 v1.0", outcome.displayTitle)
        assertEquals(ArchiveCharsetDetector.DetectedEncoding.CP949, outcome.encodingResult.encoding)
        assertEquals(ArchiveCharsetDetector.ScriptHint.KOREAN, outcome.encodingResult.dominantScript)
        assertTrue("Install folder name must be ASCII-safe", outcome.installDir.name.all { it.code < 128 })

        // Two wrapper folders were automatically flattened
        assertTrue(File(outcome.installDir, "SampleUnityGame.exe").isFile)
        assertTrue(File(outcome.installDir, "SampleUnityGame_Data/resources.assets").isFile)
        assertTrue(File(outcome.installDir, "한글패치/번역설정.txt").isFile)
        assertTrue(!File(outcome.installDir, "__MACOSX").exists())

        val root = GameRoot.resolve(outcome.installDir)
        val detection = EngineDetector.detect(root)
        assertEquals(Engine.UNITY, detection.engine)

        val exeChoice = ExeSelector.select(
            engine = detection.engine,
            candidates = listOf("SampleUnityGame.exe", "UnityCrashHandler64.exe"),
            root = JavaFileDirectoryRef(root),
        )
        assertEquals(ExeChoice.Chosen("SampleUnityGame.exe"), exeChoice)

        val containerData = PresetTable.wine(ContainerData(), Engine.UNITY, "SampleUnityGame.exe", "koreana")
        val env = EnvVars(containerData.envVars)
        assertEquals("1", env.get("DXVK_STATE_CACHE"))
        assertEquals("1", env.get("WINE_LARGE_ADDRESS_AWARE"))
        assertEquals("ko_KR.UTF-8", env.get("LANG"))
        assertEquals("ko_KR.UTF-8", env.get("LC_ALL"))
    }

    @Test
    fun installsShiftJisRpgMakerGameAndSplitZipArchive() = runBlocking {
        val ms932 = Charset.forName("MS932")
        val fullZip = temp.newFile("魔法少女RPG.zip")
        writeLegacyZip(
            file = fullZip,
            charset = ms932,
            entries = mapOf(
                "魔法少女RPG/Game.exe" to "MZ".toByteArray(),
                "魔法少女RPG/Game.rgss3a" to "RGSSAD".toByteArray(),
                "魔法少女RPG/Game.ini" to "[Game]\nRTP=RPGVXAce\nLibrary=System\\RGSS301.dll\n".toByteArray(),
                "魔法少女RPG/Audio/BGM/戦闘BGM.ogg" to "OGG".toByteArray(),
                "魔法少女RPG/データ/セーブ説明.txt" to "TXT".toByteArray(),
            ),
        )

        // Split into 2 binary volumes (.zip.001 + .zip.002) to verify SeekableVolumeChannel end-to-end!
        val allBytes = fullZip.readBytes()
        val mid = allBytes.size / 2
        val part1 = File(temp.root, "魔法少女RPG.zip.001").apply { writeBytes(allBytes.copyOfRange(0, mid)) }
        val part2 = File(temp.root, "魔法少女RPG.zip.002").apply { writeBytes(allBytes.copyOfRange(mid, allBytes.size)) }

        val importRoot = temp.newFolder("CustomGamesSplit")
        val outcome = GameArchiveInstaller.installCore(FileArchiveSource(listOf(part1, part2)), importRoot)

        assertEquals("魔法少女RPG", outcome.displayTitle)
        assertEquals(ArchiveCharsetDetector.DetectedEncoding.MS932, outcome.encodingResult.encoding)
        assertEquals(ArchiveCharsetDetector.ScriptHint.JAPANESE, outcome.encodingResult.dominantScript)
        assertTrue(File(outcome.installDir, "Game.exe").isFile)
        assertTrue(File(outcome.installDir, "Audio/BGM/戦闘BGM.ogg").isFile)
        assertTrue(File(outcome.installDir, "データ/セーブ説明.txt").isFile)

        val detection = EngineDetector.detect(GameRoot.resolve(outcome.installDir))
        assertEquals(Engine.RGSS3, detection.engine)
    }

    private fun writeLegacyZip(
        file: File,
        charset: Charset,
        entries: Map<String, ByteArray>,
    ) {
        ZipArchiveOutputStream(FileOutputStream(file)).use { zos ->
            zos.encoding = charset.name()
            zos.setUseLanguageEncodingFlag(false)
            zos.setCreateUnicodeExtraFields(ZipArchiveOutputStream.UnicodeExtraFieldPolicy.NEVER)
            for ((name, bytes) in entries) {
                val entry = ZipArchiveEntry(name)
                entry.size = bytes.size.toLong()
                zos.putArchiveEntry(entry)
                zos.write(bytes)
                zos.closeArchiveEntry()
            }
        }
    }
}
