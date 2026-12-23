package app.gamenative.s24

import app.gamenative.s24.archive.ArchiveCharsetDetector
import app.gamenative.s24.archive.ArchiveCharsetDetector.DetectedEncoding
import app.gamenative.s24.archive.ArchiveCharsetDetector.EntryNameSample
import app.gamenative.s24.archive.ArchiveCharsetDetector.ScriptHint
import app.gamenative.s24.archive.ArchiveFormat
import app.gamenative.s24.archive.ArchivePathNormalizer
import java.io.IOException
import java.nio.charset.Charset
import java.text.Normalizer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class ArchiveCharsetDetectorTest {

    @Test
    fun detectsKoreanCp949ArchiveWithoutUtf8Flag() {
        val cp949 = Charset.forName("x-windows-949")
        val names = listOf(
            "샘플 RPG 게임/데이터/한글패치.txt",
            "샘플 RPG 게임/세이브/저장파일1.sav",
            "샘플 RPG 게임/게임실행/설정파일.ini",
        )
        val samples = names.map { EntryNameSample(it.toByteArray(cp949), utf8Flag = false) }
        val result = ArchiveCharsetDetector.detectArchiveEncoding(samples)

        assertEquals(DetectedEncoding.CP949, result.encoding)
        assertEquals(ScriptHint.KOREAN, result.dominantScript)
        names.forEachIndexed { idx, expected ->
            val decoded = ArchiveCharsetDetector.decodeEntryName(samples[idx].rawBytes, false, result.encoding)
            assertEquals(expected, decoded)
        }
    }

    @Test
    fun detectsJapaneseShiftJisArchiveWithoutUtf8Flag() {
        val ms932 = Charset.forName("MS932")
        val names = listOf(
            "魔法少女の冒険/データ/セーブ.rxdata",
            "魔法少女の冒険/音楽/戦闘BGM.ogg",
            "魔法少女の冒険/本体/立ち絵/主人公.png",
        )
        val samples = names.map { EntryNameSample(it.toByteArray(ms932), utf8Flag = false) }
        val result = ArchiveCharsetDetector.detectArchiveEncoding(samples)

        assertEquals(DetectedEncoding.MS932, result.encoding)
        assertEquals(ScriptHint.JAPANESE, result.dominantScript)
        names.forEachIndexed { idx, expected ->
            val decoded = ArchiveCharsetDetector.decodeEntryName(samples[idx].rawBytes, false, result.encoding)
            assertEquals(expected, decoded)
        }
    }

    @Test
    fun detectsUnflaggedUtf8ArchiveAndMixedKoreanPatchInsideShiftJis() {
        val ms932 = Charset.forName("MS932")
        val utf8Samples = listOf(
            "샘플 RPG 게임/한글패치/번역.json",
            "魔法少女/データ/シナリオ.txt",
        ).map { EntryNameSample(it.toByteArray(Charsets.UTF_8), utf8Flag = false) }
        assertEquals(DetectedEncoding.UTF8, ArchiveCharsetDetector.detectArchiveEncoding(utf8Samples).encoding)

        // Mixed archive: Japanese Shift_JIS game + unflagged UTF-8 Korean patch added on top
        val mixed = listOf(
            EntryNameSample("冒険ゲーム/データ/セーブ.dat".toByteArray(ms932), utf8Flag = false),
            EntryNameSample("冒険ゲーム/音楽/タイトル.ogg".toByteArray(ms932), utf8Flag = false),
            EntryNameSample("冒険ゲーム/画像/立ち絵.png".toByteArray(ms932), utf8Flag = false),
            EntryNameSample("冒険ゲーム/한글패치/설치설명서.txt".toByteArray(Charsets.UTF_8), utf8Flag = false),
        )
        val detection = ArchiveCharsetDetector.detectArchiveEncoding(mixed)
        assertEquals(DetectedEncoding.MS932, detection.encoding)
        assertEquals(
            "冒険ゲーム/音楽/タイトル.ogg",
            ArchiveCharsetDetector.decodeEntryName(mixed[1].rawBytes, false, detection.encoding),
        )
        assertEquals(
            "冒険ゲーム/한글패치/설치설명서.txt",
            ArchiveCharsetDetector.decodeEntryName(mixed[3].rawBytes, false, detection.encoding),
        )
    }

    @Test
    fun normalizesMacOsNfdKoreanToNfcAndBlocksZipSlip() {
        val nfd = Normalizer.normalize("한글게임/데이터/파일.txt", Normalizer.Form.NFD)
        val normalized = ArchivePathNormalizer.normalizeRelativePath(nfd)
        assertEquals("한글게임/데이터/파일.txt", normalized)
        assertTrue(Normalizer.isNormalized(normalized, Normalizer.Form.NFC))

        // Junk filtering
        assertNull(ArchivePathNormalizer.normalizeRelativePath("__MACOSX/Game/._Game.exe"))
        assertNull(ArchivePathNormalizer.normalizeRelativePath("Game/.DS_Store"))
        assertNull(ArchivePathNormalizer.normalizeRelativePath("Game/Thumbs.db"))

        // Zip-Slip rejection
        for (bad in listOf("../outside.txt", "game/../../etc/passwd")) {
            try {
                ArchivePathNormalizer.normalizeRelativePath(bad)
                fail("Expected IOException for unsafe path: $bad")
            } catch (_: IOException) {
                // expected
            }
        }
    }

    @Test
    fun derivesCleanUtf8TitleAndAsciiSafeInstallDir() {
        assertEquals(
            "샘플 게임 v1.0 [한글패치]",
            ArchivePathNormalizer.deriveDisplayTitle("샘플 게임 v1.0 [한글패치].7z.001"),
        )
        assertEquals("Sample3DGame", ArchivePathNormalizer.deriveDisplayTitle("Sample3DGame.part1.rar"))
        assertEquals("MyRpg", ArchivePathNormalizer.deriveDisplayTitle("MyRpg.tar.zst"))

        val safeDir = ArchivePathNormalizer.buildSafeInstallDirName("샘플 게임 v1.0 [한글패치]", 42L)
        assertTrue("Install dir must be pure ASCII: $safeDir", safeDir.all { it.code < 128 && !it.isWhitespace() })
        assertTrue(safeDir.startsWith("y91_"))
    }

    @Test
    fun detectsArchiveFormatsByMagicBytesAndSortsSplitVolumes() {
        assertEquals(ArchiveFormat.SEVEN_Z, ArchiveFormat.fromHeaderBytes(byteArrayOf(0x37, 0x7A, 0xBC.toByte(), 0xAF.toByte(), 0x27, 0x1C)))
        assertEquals(ArchiveFormat.RAR, ArchiveFormat.fromHeaderBytes(byteArrayOf(0x52, 0x61, 0x72, 0x21, 0x1A, 0x07, 0x01)))
        assertEquals(ArchiveFormat.ZIP, ArchiveFormat.fromHeaderBytes(byteArrayOf(0x50, 0x4B, 0x03, 0x04)))
        assertEquals(ArchiveFormat.TAR_ZST, ArchiveFormat.fromHeaderBytes(byteArrayOf(0x28, 0xB5.toByte(), 0x2F, 0xFD.toByte())))

        assertEquals(
            listOf("game.7z.001", "game.7z.002", "game.7z.010"),
            ArchiveFormat.sortSplitVolumes(listOf("game.7z.010", "game.7z.002", "game.7z.001")),
        )
        assertEquals(
            listOf("game.part1.rar", "game.part2.rar", "game.part12.rar"),
            ArchiveFormat.sortSplitVolumes(listOf("game.part12.rar", "game.part1.rar", "game.part2.rar")),
        )
    }
}
