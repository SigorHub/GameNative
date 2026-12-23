package app.gamenative.s24.archive

import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.text.Normalizer

/**
 * Automatic filename encoding detector & UTF-8 decoder for PC game archives.
 *
 * Handles the real-world headaches of Korean/Japanese/Chinese PC games:
 * - Windows ZIP/RAR/TAR/LZH archives missing the UTF-8 flag (raw CP949 / MS932 / GB18030 / Big5 bytes)
 * - Mixed-encoding archives (e.g., UTF-8 Korean translation patch layered onto a Shift_JIS Japanese game)
 * - macOS NFD decomposed Hangul/Kana normalized strictly to UTF-8 NFC
 * - Locale signal propagation so Wine / EasyRPG automatically pick the right codepage
 */
object ArchiveCharsetDetector {

    enum class DetectedEncoding(
        val charsetName: String,
        val labelKo: String,
        val wineLanguage: String?,
        val easyRpgCodepage: String?,
    ) {
        UTF8("UTF-8", "UTF-8", null, "65001"),
        CP949("x-windows-949", "한국어 (CP949 → UTF-8)", "koreana", "949"),
        MS932("MS932", "일본어 (Shift-JIS → UTF-8)", "japanese", "932"),
        GB18030("GB18030", "중국어 간체 (GB18030 → UTF-8)", "schinese", "936"),
        BIG5("Big5", "중국어 번체 (Big5 → UTF-8)", "tchinese", "950"),
        LATIN1("ISO-8859-1", "서유럽 (Latin-1 → UTF-8)", null, "1252"),
        ;

        val charset: Charset
            get() = runCatching { Charset.forName(charsetName) }.getOrElse { Charsets.UTF_8 }
    }

    data class EntryNameSample(
        val rawBytes: ByteArray,
        val utf8Flag: Boolean = false,
    )

    data class DetectionResult(
        val encoding: DetectedEncoding,
        val hasNonAscii: Boolean,
        val dominantScript: ScriptHint,
    )

    enum class ScriptHint(val wineLanguage: String?, val easyRpgCodepage: String?) {
        KOREAN("koreana", "949"),
        JAPANESE("japanese", "932"),
        CHINESE("schinese", "936"),
        NEUTRAL(null, null),
    }

    private val LEGACY_CANDIDATES = listOf(
        DetectedEncoding.MS932,
        DetectedEncoding.CP949,
        DetectedEncoding.GB18030,
        DetectedEncoding.BIG5,
    )

    private val KO_KEYWORDS = listOf(
        "게임", "한글", "패치", "데이터", "세이브", "실행", "번역", "공략", "본체", "파일", "설치", "폴더",
    )

    private val JA_KEYWORDS = listOf(
        "ゲーム", "データ", "セーブ", "本体", "実行", "音楽", "画像", "音声", "攻略", "パッチ", "日本語", "立ち絵", "効果音",
    )

    private val EUC_KR_CHARSET: Charset? = runCatching { Charset.forName("EUC-KR") }.getOrNull()

    /**
     * Analyzes all raw filename byte arrays in an archive together to pick the best encoding
     * by consensus, while also detecting the dominant CJK script for downstream locale tuning.
     */
    fun detectArchiveEncoding(samples: List<EntryNameSample>): DetectionResult {
        val nonAsciiSamples = samples.filter { hasNonAsciiByte(it.rawBytes) }
        if (nonAsciiSamples.isEmpty()) {
            return DetectionResult(DetectedEncoding.UTF8, hasNonAscii = false, dominantScript = ScriptHint.NEUTRAL)
        }

        // If every non-ASCII entry explicitly declared UTF-8 (e.g. ZIP bit 11, 7z/RAR5 UTF-8), trust UTF-8.
        if (nonAsciiSamples.all { it.utf8Flag }) {
            val script = detectScriptFromStrings(nonAsciiSamples.map { decodeStrict(it.rawBytes, Charsets.UTF_8).orEmpty() })
            return DetectionResult(DetectedEncoding.UTF8, hasNonAscii = true, dominantScript = script)
        }

        // Unflagged non-ASCII entries drive legacy vs UTF-8 consensus.
        val unflagged = nonAsciiSamples.filterNot { it.utf8Flag }.ifEmpty { nonAsciiSamples }

        // Check if ALL unflagged entries are strict valid multi-byte UTF-8.
        val allStrictUtf8 = unflagged.all { isStrictValidUtf8(it.rawBytes) }
        if (allStrictUtf8) {
            val decoded = unflagged.mapNotNull { decodeStrict(it.rawBytes, Charsets.UTF_8) }
            val utf8Score = decoded.sumOf { scoreDecodedString(it, DetectedEncoding.UTF8, null) }
            // Genuine multi-byte UTF-8 almost never collides with valid legacy encodings; accept unless score is terrible.
            if (utf8Score >= 0) {
                val script = detectScriptFromStrings(
                    nonAsciiSamples.mapNotNull { decodeStrict(it.rawBytes, Charsets.UTF_8) },
                )
                return DetectionResult(DetectedEncoding.UTF8, hasNonAscii = true, dominantScript = script)
            }
        }

        // Score every legacy candidate + UTF-8 across the unflagged entries collectively.
        val candidates = listOf(DetectedEncoding.UTF8) + LEGACY_CANDIDATES
        var bestEncoding = DetectedEncoding.UTF8
        var bestScore = Long.MIN_VALUE

        for (candidate in candidates) {
            val cs = runCatching { Charset.forName(candidate.charsetName) }.getOrNull() ?: continue
            var totalScore = 0L
            var decodeFailures = 0
            var validCount = 0

            for (sample in unflagged) {
                val decoded = decodeStrict(sample.rawBytes, cs)
                if (decoded == null) {
                    decodeFailures++
                    totalScore -= 120L
                } else {
                    validCount++
                    totalScore += scoreDecodedString(decoded, candidate, sample.rawBytes)
                }
            }

            if (validCount == 0) continue
            // Strongly prefer charsets that decode 100% of entries cleanly without malformed byte errors.
            if (decodeFailures == 0) totalScore += 60L
            // UTF-8 gets a natural structural bonus when every non-ASCII entry passes strict UTF-8 framing.
            if (candidate == DetectedEncoding.UTF8 && decodeFailures == 0) totalScore += 100L * validCount

            if (totalScore > bestScore) {
                bestScore = totalScore
                bestEncoding = candidate
            }
        }

        if (bestScore == Long.MIN_VALUE) {
            bestEncoding = DetectedEncoding.LATIN1
        }

        val resolvedStrings = nonAsciiSamples.map { decodeEntryName(it.rawBytes, it.utf8Flag, bestEncoding) }
        val script = detectScriptFromStrings(resolvedStrings)
        return DetectionResult(bestEncoding, hasNonAscii = true, dominantScript = script)
    }

    /**
     * Decodes a single entry's raw bytes into clean NFC-normalized UTF-8.
     * Supports mixed archives (e.g., UTF-8 Korean patch entries mixed inside a Shift_JIS game archive).
     */
    fun decodeEntryName(
        rawBytes: ByteArray,
        utf8Flag: Boolean,
        archiveEncoding: DetectedEncoding,
    ): String {
        if (!hasNonAsciiByte(rawBytes)) {
            return normalizeNfc(String(rawBytes, Charsets.US_ASCII))
        }

        if (utf8Flag) {
            decodeStrict(rawBytes, Charsets.UTF_8)?.let { return normalizeNfc(it) }
        }

        if (archiveEncoding == DetectedEncoding.UTF8) {
            decodeStrict(rawBytes, Charsets.UTF_8)?.let { return normalizeNfc(it) }
            // Fallback for a stray legacy entry inside an otherwise UTF-8 archive
            return normalizeNfc(decodeBestFallback(rawBytes))
        }

        // Mixed-encoding guard: if a specific entry inside a legacy archive is strict multi-byte UTF-8
        // and clearly scores better as UTF-8 than as the archive's legacy charset, decode as UTF-8.
        val legacyDecoded = decodeStrict(rawBytes, archiveEncoding.charset)
        if (isStrictValidUtf8(rawBytes)) {
            val utf8Decoded = decodeStrict(rawBytes, Charsets.UTF_8)
            if (utf8Decoded != null) {
                if (legacyDecoded == null) return normalizeNfc(utf8Decoded)
                val utf8Score = scoreDecodedString(utf8Decoded, DetectedEncoding.UTF8, rawBytes) + 35L
                val legacyScore = scoreDecodedString(legacyDecoded, archiveEncoding, rawBytes)
                if (utf8Score > legacyScore) {
                    return normalizeNfc(utf8Decoded)
                }
            }
        }

        if (legacyDecoded != null) {
            return normalizeNfc(legacyDecoded)
        }

        return normalizeNfc(decodeBestFallback(rawBytes))
    }

    /** Normalizes any string (including already-decoded UTF-8 from 7z/RAR5) to UTF-8 NFC. */
    fun normalizeNfc(text: String): String =
        if (Normalizer.isNormalized(text, Normalizer.Form.NFC)) text else Normalizer.normalize(text, Normalizer.Form.NFC)

    /**
     * Checks if [bytes] is strictly valid UTF-8 and contains at least one valid multi-byte sequence.
     */
    fun isStrictValidUtf8(bytes: ByteArray): Boolean {
        var i = 0
        var hasMultiByte = false
        while (i < bytes.size) {
            val b0 = bytes[i].toInt() and 0xFF
            when {
                b0 <= 0x7F -> i += 1
                b0 in 0xC2..0xDF -> {
                    if (i + 1 >= bytes.size) return false
                    val b1 = bytes[i + 1].toInt() and 0xFF
                    if ((b1 and 0xC0) != 0x80) return false
                    hasMultiByte = true
                    i += 2
                }
                b0 in 0xE0..0xEF -> {
                    if (i + 2 >= bytes.size) return false
                    val b1 = bytes[i + 1].toInt() and 0xFF
                    val b2 = bytes[i + 2].toInt() and 0xFF
                    if ((b1 and 0xC0) != 0x80 || (b2 and 0xC0) != 0x80) return false
                    if (b0 == 0xE0 && b1 < 0xA0) return false // overlong
                    if (b0 == 0xED && b1 >= 0xA0) return false // UTF-16 surrogate
                    hasMultiByte = true
                    i += 3
                }
                b0 in 0xF0..0xF4 -> {
                    if (i + 3 >= bytes.size) return false
                    val b1 = bytes[i + 1].toInt() and 0xFF
                    val b2 = bytes[i + 2].toInt() and 0xFF
                    val b3 = bytes[i + 3].toInt() and 0xFF
                    if ((b1 and 0xC0) != 0x80 || (b2 and 0xC0) != 0x80 || (b3 and 0xC0) != 0x80) return false
                    if (b0 == 0xF0 && b1 < 0x90) return false // overlong
                    if (b0 == 0xF4 && b1 > 0x8F) return false // > U+10FFFF
                    hasMultiByte = true
                    i += 4
                }
                else -> return false
            }
        }
        return hasMultiByte
    }

    fun hasNonAsciiByte(bytes: ByteArray): Boolean = bytes.any { (it.toInt() and 0x80) != 0 }

    private fun decodeBestFallback(rawBytes: ByteArray): String {
        var bestText: String? = null
        var bestScore = Long.MIN_VALUE
        for (candidate in LEGACY_CANDIDATES + DetectedEncoding.UTF8) {
            val decoded = decodeStrict(rawBytes, candidate.charset) ?: continue
            val s = scoreDecodedString(decoded, candidate, rawBytes)
            if (s > bestScore) {
                bestScore = s
                bestText = decoded
            }
        }
        return bestText ?: String(rawBytes, Charsets.UTF_8)
    }

    private fun decodeStrict(bytes: ByteArray, charset: Charset): String? = try {
        charset.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(bytes))
            .toString()
    } catch (_: Exception) {
        null
    }

    private fun scoreDecodedString(
        text: String,
        candidate: DetectedEncoding,
        rawBytes: ByteArray?,
    ): Long {
        var score = 0L
        val nfc = normalizeNfc(text)

        // Check if CP949 bytes fall inside standard KS X 1001 EUC-KR vs Extended Wansung (0x81..0xAF)
        val cp949ExtendedCount = if (candidate == DetectedEncoding.CP949 && rawBytes != null) {
            countCp949ExtendedLeadBytes(rawBytes)
        } else {
            0
        }

        for (ch in nfc) {
            val code = ch.code
            when {
                code == 0xFFFD || (code < 0x20 && code != 0x09) || code in 0x7F..0x9F -> score -= 120
                code in 0xE000..0xF8FF -> score -= 60 // Private Use Area
                code in 0x2500..0x25FF -> score -= 18 // Box-drawing / geometric noise (classic mojibake)
                code in 0xFF61..0xFF9F -> {
                    // Halfwidth katakana: almost always CP949/UTF-8 bytes misread as Shift_JIS!
                    score -= if (candidate == DetectedEncoding.MS932) 16 else 6
                }
                // Hiragana & Fullwidth Katakana & prolonged sound mark
                code in 0x3041..0x3096 || code in 0x30A1..0x30FA || code == 0x30FC -> score += 16
                // Modern Hangul Syllables
                code in 0xAC00..0xD7A3 -> {
                    score += if (candidate == DetectedEncoding.CP949) {
                        // Standard KS X 1001 syllables get strong credit; extended ones are penalized below
                        14
                    } else {
                        15
                    }
                }
                // Compatibility Hangul Jamo (standalone ㄱㄴㄷ) — rarer in filenames than full syllables
                code in 0x3131..0x318E -> score += 2
                // CJK Unified Ideographs
                code in 0x4E00..0x9FFF -> {
                    score += when (candidate) {
                        DetectedEncoding.CP949 -> 3 // Korean filenames rarely consist of pure Hanja
                        DetectedEncoding.MS932 -> 7
                        DetectedEncoding.GB18030, DetectedEncoding.BIG5 -> 8
                        else -> 8
                    }
                }
                // Fullwidth CJK punctuation & brackets (【】「」『』、。！)
                code in 0x3000..0x303F || code in 0xFF01..0xFF5E -> score += 5
                // Normal printable ASCII
                code in 0x20..0x7E -> score += 1
                // Cyrillic / Greek / Box / Symbol noise when testing CJK encodings
                code in 0x0370..0x04FF && candidate in LEGACY_CANDIDATES -> score -= 10
                else -> score -= 4
            }
        }

        // Penalize CP949 Extended Wansung bytes (0x81..0xAF lead bytes), which are the exact range of Shift_JIS Kana/Kanji!
        if (candidate == DetectedEncoding.CP949 && cp949ExtendedCount > 0) {
            score -= cp949ExtendedCount * 22L
        }

        // Bonus for standard EUC-KR clean decodability in CP949
        if (candidate == DetectedEncoding.CP949 && rawBytes != null && EUC_KR_CHARSET != null) {
            if (decodeStrict(rawBytes, EUC_KR_CHARSET) != null) {
                score += 18L
            }
        }

        // Domain-specific game filename keyword boosts
        for (kw in KO_KEYWORDS) {
            if (kw in nfc) score += 28L
        }
        for (kw in JA_KEYWORDS) {
            if (kw in nfc) score += 28L
        }

        return score
    }

    /**
     * Counts CP949 double-byte characters whose lead byte is in 0x81..0xAF (Extended Wansung).
     * Real Korean filenames almost exclusively use KS X 1001 (lead bytes 0xB0..0xC8), whereas
     * Japanese Shift_JIS text has almost all Hiragana/Katakana/Kanji in lead bytes 0x81..0x9F.
     */
    private fun countCp949ExtendedLeadBytes(bytes: ByteArray): Int {
        var count = 0
        var i = 0
        while (i < bytes.size) {
            val b = bytes[i].toInt() and 0xFF
            if (b < 0x80) {
                i += 1
            } else {
                if (b in 0x81..0xAF) count++
                i += 2
            }
        }
        return count
    }

    fun detectScriptFromStrings(strings: List<String>): ScriptHint {
        var ko = 0
        var ja = 0
        var cjk = 0
        for (s in strings) {
            for (ch in s) {
                val c = ch.code
                when {
                    c in 0xAC00..0xD7A3 -> ko++
                    c in 0x3041..0x3096 || c in 0x30A1..0x30FA -> ja++
                    c in 0x4E00..0x9FFF -> cjk++
                }
            }
        }
        return when {
            ko > 0 && ko >= ja -> ScriptHint.KOREAN
            ja > 0 -> ScriptHint.JAPANESE
            cjk > 0 -> ScriptHint.CHINESE
            else -> ScriptHint.NEUTRAL
        }
    }
}
