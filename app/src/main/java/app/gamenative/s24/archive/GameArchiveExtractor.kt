package app.gamenative.s24.archive

import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import java.io.Closeable
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.channels.SeekableByteChannel
import java.nio.file.StandardOpenOption
import java.util.zip.GZIPInputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import me.zhanghai.android.libarchive.Archive
import me.zhanghai.android.libarchive.ArchiveEntry
import me.zhanghai.android.libarchive.ArchiveException
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.archivers.zip.UnsupportedZipFeatureException
import org.apache.commons.compress.archivers.zip.ZipArchiveEntry
import org.apache.commons.compress.archivers.zip.ZipFile as CommonsZipFile
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import org.apache.commons.compress.compressors.xz.XZCompressorInputStream
import timber.log.Timber
import kotlin.coroutines.coroutineContext

class ArchivePasswordRequiredException(message: String = "암호가 걸린 압축파일입니다.") : IOException(message)

class InsufficientStorageException(
    val requiredBytes: Long,
    val availableBytes: Long,
    message: String = "저장 공간이 부족합니다.",
) : IOException(message)

data class ArchiveExtractionProgress(
    val fraction: Float, // 0f..1f
    val stage: String,
    val currentFile: String = "",
    val extractedBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val entriesProcessed: Int = 0,
    val totalEntries: Int = 0,
    val detectedEncoding: ArchiveCharsetDetector.DetectedEncoding? = null,
)

data class ArchiveExtractionSummary(
    val format: ArchiveFormat,
    val encodingResult: ArchiveCharsetDetector.DetectionResult,
    val entriesExtracted: Int,
    val extractedBytes: Long,
)

/**
 * Abstraction over 1 or more archive volume files/URIs so extraction streams straight
 * from Android SAF descriptors (zero multi-GB temp copy) AND supports pure-JVM file tests.
 */
interface ArchiveSource {
    val primaryFileName: String
    val totalArchiveBytes: Long
    val volumeCount: Int
    fun openHeaderStream(): InputStream?
    fun openSeekableChannel(): SeekableVolumeChannel
}

/**
 * Virtual concatenated SeekableByteChannel across 1..N split volume channels
 * (e.g., `.7z.001` + `.7z.002` or `.zip.001` + `.zip.002`) with live read-position tracking.
 */
class SeekableVolumeChannel(
    private val channels: List<FileChannel>,
    private val closeables: List<Closeable>,
) : SeekableByteChannel {
    private val sizes: LongArray = LongArray(channels.size) { channels[it].size() }
    private val starts: LongArray = LongArray(channels.size)
    private val totalSize: Long
    private var pos: Long = 0L
    @Volatile var maxPositionRead: Long = 0L
        private set
    private var closed = false

    init {
        var acc = 0L
        for (i in channels.indices) {
            starts[i] = acc
            acc += sizes[i]
        }
        totalSize = acc
    }

    override fun isOpen(): Boolean = !closed

    override fun position(): Long = pos

    override fun position(newPosition: Long): SeekableByteChannel {
        require(newPosition >= 0L) { "Negative position: $newPosition" }
        pos = newPosition
        return this
    }

    override fun size(): Long = totalSize

    override fun read(dst: ByteBuffer): Int {
        if (closed) throw IOException("Channel closed")
        if (pos >= totalSize) return -1
        var totalRead = 0
        while (dst.hasRemaining() && pos < totalSize) {
            val idx = volumeIndexFor(pos)
            val localOffset = pos - starts[idx]
            val remainingInVol = sizes[idx] - localOffset
            val ch = channels[idx]
            ch.position(localOffset)
            val savedLimit = dst.limit()
            if (dst.remaining() > remainingInVol) {
                dst.limit(dst.position() + remainingInVol.toInt())
            }
            val n = ch.read(dst)
            dst.limit(savedLimit)
            if (n <= 0) break
            pos += n
            totalRead += n
            if (pos > maxPositionRead) maxPositionRead = pos
        }
        return if (totalRead == 0 && pos >= totalSize) -1 else totalRead
    }

    override fun write(src: ByteBuffer): Int = throw UnsupportedOperationException("Read-only archive channel")

    override fun truncate(size: Long): SeekableByteChannel = throw UnsupportedOperationException("Read-only archive channel")

    override fun close() {
        if (closed) return
        closed = true
        for (ch in channels) runCatching { ch.close() }
        for (c in closeables) runCatching { c.close() }
    }

    private fun volumeIndexFor(globalPos: Long): Int {
        var lo = 0
        var hi = channels.lastIndex
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            val start = starts[mid]
            val end = start + sizes[mid]
            when {
                globalPos < start -> hi = mid - 1
                globalPos >= end -> lo = mid + 1
                else -> return mid
            }
        }
        return channels.lastIndex
    }
}

class FileArchiveSource(
    private val files: List<File>,
) : ArchiveSource {
    init {
        require(files.isNotEmpty()) { "At least one archive file is required" }
    }

    override val primaryFileName: String get() = files.first().name
    override val totalArchiveBytes: Long get() = files.sumOf { it.length() }
    override val volumeCount: Int get() = files.size

    override fun openHeaderStream(): InputStream = FileInputStream(files.first())

    override fun openSeekableChannel(): SeekableVolumeChannel {
        val channels = ArrayList<FileChannel>(files.size)
        try {
            for (f in files) {
                channels.add(FileChannel.open(f.toPath(), StandardOpenOption.READ))
            }
            return SeekableVolumeChannel(channels, emptyList())
        } catch (e: Exception) {
            channels.forEach { runCatching { it.close() } }
            throw e
        }
    }
}

class UriArchiveSource(
    private val context: Context,
    private val volumes: List<Pair<Uri, String>>,
    private val sizes: List<Long>,
) : ArchiveSource {
    init {
        require(volumes.isNotEmpty()) { "At least one archive URI is required" }
    }

    override val primaryFileName: String get() = volumes.first().second
    override val totalArchiveBytes: Long get() = sizes.sum()
    override val volumeCount: Int get() = volumes.size

    override fun openHeaderStream(): InputStream? =
        context.contentResolver.openInputStream(volumes.first().first)

    override fun openSeekableChannel(): SeekableVolumeChannel {
        val pfds = ArrayList<ParcelFileDescriptor>(volumes.size)
        val streams = ArrayList<FileInputStream>(volumes.size)
        val channels = ArrayList<FileChannel>(volumes.size)
        try {
            for ((uri, name) in volumes) {
                val pfd = context.contentResolver.openFileDescriptor(uri, "r")
                    ?: throw IOException("파일을 열 수 없습니다: $name")
                pfds.add(pfd)
                val fis = FileInputStream(pfd.fileDescriptor)
                streams.add(fis)
                channels.add(fis.channel)
            }
            return SeekableVolumeChannel(channels, streams + pfds)
        } catch (e: Exception) {
            channels.forEach { runCatching { it.close() } }
            streams.forEach { runCatching { it.close() } }
            pfds.forEach { runCatching { it.close() } }
            throw e
        }
    }
}

/**
 * High-performance streaming archive extractor tuned for Y91:
 * - Zero-copy SAF streaming (handles multi-GB Unreal Engine / Unity 3D games without doubling storage)
 * - Automatic charset detection + UTF-8 NFC enforcement on every extracted file/directory
 * - Multi-format support: ZIP, 7z, RAR/RAR5, TAR(.gz/.xz/.zst/.bz2/.lz4), CAB, LZH/LHA, ISO, split volumes
 * - Encrypted archive password handling & instant cancellation safety
 */
object GameArchiveExtractor {
    private const val TAG = "Y91ArchiveExtract"
    private const val IO_BUFFER_SIZE = 1024 * 1024 // 1 MB streaming buffer
    private const val LIBARCHIVE_READ_CHUNK = 256 * 1024
    private const val MAX_ENTRIES = 250_000
    private const val MAX_EXPANDED_BYTES = 64L * 1024L * 1024L * 1024L // 64 GB ceiling for modern 3D PC games
    private const val FREE_SPACE_HEADROOM_BYTES = 512L * 1024L * 1024L // 512 MB safety buffer
    private const val PROGRESS_INTERVAL_MS = 120L

    private const val SEEK_SET = 0
    private const val SEEK_CUR = 1
    private const val SEEK_END = 2

    suspend fun extract(
        source: ArchiveSource,
        destination: File,
        password: String? = null,
        forcedEncoding: ArchiveCharsetDetector.DetectedEncoding? = null,
        onProgress: (ArchiveExtractionProgress) -> Unit = {},
    ): ArchiveExtractionSummary = withContext(Dispatchers.IO) {
        coroutineContext.ensureActive()
        if (!destination.exists() && !destination.mkdirs()) {
            throw IOException("설치 폴더를 만들 수 없습니다: ${destination.absolutePath}")
        }

        onProgress(ArchiveExtractionProgress(0.02f, "압축 형식 분석 중..."))
        val format = ArchiveFormat.detect(source.primaryFileName) { source.openHeaderStream() }
        Timber.tag(TAG).i("Detected format=%s volumes=%d bytes=%d", format, source.volumeCount, source.totalArchiveBytes)

        // Pre-flight rough space check before touching disk heavily
        val minNeeded = source.totalArchiveBytes + FREE_SPACE_HEADROOM_BYTES
        val usable = destination.usableSpace
        if (usable > 0L && source.totalArchiveBytes > 0L && usable < minNeeded) {
            throw InsufficientStorageException(
                requiredBytes = minNeeded,
                availableBytes = usable,
                message = "저장 공간이 부족합니다 (최소 ${formatMb(minNeeded)} 필요, 남은 공간 ${formatMb(usable)})",
            )
        }

        if (format.useZipDirect) {
            try {
                return@withContext extractZipDirect(source, destination, password, forcedEncoding, onProgress)
            } catch (e: ArchivePasswordRequiredException) {
                throw e
            } catch (e: InsufficientStorageException) {
                throw e
            } catch (e: CancellationException) {
                throw e
            } catch (e: UnsupportedZipFeatureException) {
                Timber.tag(TAG).i("Commons ZipFile unsupported feature (%s); falling back to libarchive", e.message)
                // Clear partial staging before libarchive retry
                destination.listFiles()?.forEach { it.deleteRecursively() }
            } catch (e: IOException) {
                if (!password.isNullOrEmpty() || e.message?.contains("encrypt", ignoreCase = true) == true) {
                    Timber.tag(TAG).i("Falling back to libarchive for encrypted/special ZIP: %s", e.message)
                    destination.listFiles()?.forEach { it.deleteRecursively() }
                } else {
                    throw e
                }
            }
        }

        // Native libarchive handles 7z, RAR/RAR5, TAR.*, CAB, LHA/LZH, ISO, and encrypted/LZMA ZIPs.
        try {
            return@withContext extractWithLibarchive(source, format, destination, password, forcedEncoding, onProgress)
        } catch (e: LinkageError) {
            // Pure-JVM unit tests (host JVM without Android libarchive.so): fall back to Apache Commons TAR
            if (isTarFormat(format)) {
                return@withContext extractTarFallback(source, format, destination, forcedEncoding, onProgress)
            }
            throw IOException("${format.label} 해제 네이티브 라이브러리를 불러올 수 없습니다.", e)
        }
    }

    /**
     * Direct ZIP path using Apache Commons Compress ZipFile over a SeekableByteChannel:
     * - Pass 1 (~5ms): reads Central Directory rawName bytes + exact uncompressed size + encryption flag
     * - Runs ArchiveCharsetDetector across ALL entries for exact CP949/MS932/GB18030/UTF-8 consensus
     * - Pass 2: streams 1 MB chunks into NFC UTF-8 normalized paths with exact 0%->100% progress
     */
    private suspend fun extractZipDirect(
        source: ArchiveSource,
        destination: File,
        password: String?,
        forcedEncoding: ArchiveCharsetDetector.DetectedEncoding?,
        onProgress: (ArchiveExtractionProgress) -> Unit,
    ): ArchiveExtractionSummary {
        source.openSeekableChannel().use { channel ->
            val zip = CommonsZipFile.builder()
                .setSeekableByteChannel(channel)
                .setUseUnicodeExtraFields(true)
                .get()

            zip.use { zf ->
                onProgress(ArchiveExtractionProgress(0.04f, "파일명 인코딩 자동 분석 중..."))
                val allEntries = ArrayList<ZipArchiveEntry>()
                val samples = ArrayList<ArchiveCharsetDetector.EntryNameSample>()
                var totalUncompressed = 0L
                var hasEncrypted = false

                val en = zf.entries
                while (en.hasMoreElements()) {
                    coroutineContext.ensureActive()
                    val entry = en.nextElement()
                    allEntries.add(entry)
                    if (allEntries.size > MAX_ENTRIES) {
                        throw IOException("압축파일 내 항목 수가 너무 많습니다 ($MAX_ENTRIES 초과)")
                    }
                    val utf8Flag = entry.generalPurposeBit?.usesUTF8ForNames() == true
                    val rawBytes = entry.rawName ?: entry.name.toByteArray(Charsets.UTF_8)
                    samples.add(ArchiveCharsetDetector.EntryNameSample(rawBytes, utf8Flag))
                    if (!entry.isDirectory && entry.size > 0L) {
                        totalUncompressed += entry.size
                        if (totalUncompressed > MAX_EXPANDED_BYTES) {
                            throw IOException("압축 해제 용량이 안전 한도(64 GB)를 초과합니다.")
                        }
                    }
                    if (!entry.isDirectory && entry.generalPurposeBit?.usesEncryption() == true) {
                        hasEncrypted = true
                    }
                }

                if (hasEncrypted) {
                    if (password.isNullOrEmpty()) {
                        throw ArchivePasswordRequiredException("암호가 설정된 ZIP 파일입니다. 비밀번호를 입력해 주세요.")
                    }
                    // Hand off encrypted ZIP to libarchive (which supports ZIP AES + ZipCrypto passphrases)
                    val detected = forcedEncoding ?: ArchiveCharsetDetector.detectArchiveEncoding(samples).encoding
                    throw UnsupportedZipFeatureException(
                        UnsupportedZipFeatureException.Feature.ENCRYPTION,
                        allEntries.first { it.generalPurposeBit?.usesEncryption() == true },
                    ).also {
                        Timber.tag(TAG).d("Encrypted ZIP detected with charset=%s, delegating to libarchive", detected)
                    }
                }

                // Exact free space check using Central Directory uncompressed total
                val usable = destination.usableSpace
                if (usable > 0L && totalUncompressed > 0L && usable < totalUncompressed + FREE_SPACE_HEADROOM_BYTES) {
                    throw InsufficientStorageException(
                        requiredBytes = totalUncompressed + FREE_SPACE_HEADROOM_BYTES,
                        availableBytes = usable,
                        message = "저장 공간이 부족합니다 (필요 ${formatMb(totalUncompressed + FREE_SPACE_HEADROOM_BYTES)}, 남은 공간 ${formatMb(usable)})",
                    )
                }

                val detection = if (forcedEncoding != null) {
                    val decoded = samples.map { ArchiveCharsetDetector.decodeEntryName(it.rawBytes, it.utf8Flag, forcedEncoding) }
                    ArchiveCharsetDetector.DetectionResult(
                        encoding = forcedEncoding,
                        hasNonAscii = samples.any { ArchiveCharsetDetector.hasNonAsciiByte(it.rawBytes) },
                        dominantScript = ArchiveCharsetDetector.detectScriptFromStrings(decoded),
                    )
                } else {
                    ArchiveCharsetDetector.detectArchiveEncoding(samples)
                }

                Timber.tag(TAG).i(
                    "ZIP charset=%s script=%s entries=%d totalBytes=%d",
                    detection.encoding, detection.dominantScript, allEntries.size, totalUncompressed,
                )

                val buffer = ByteArray(IO_BUFFER_SIZE)
                var extractedBytes = 0L
                var entriesProcessed = 0
                var lastEmitAt = 0L

                for (i in allEntries.indices) {
                    coroutineContext.ensureActive()
                    val entry = allEntries[i]
                    val sample = samples[i]
                    val decodedName = ArchiveCharsetDetector.decodeEntryName(
                        rawBytes = sample.rawBytes,
                        utf8Flag = sample.utf8Flag,
                        archiveEncoding = detection.encoding,
                    )
                    val relPath = ArchivePathNormalizer.normalizeRelativePath(decodedName)
                    if (relPath == null) {
                        entriesProcessed++
                        continue
                    }

                    val outFile = ArchivePathNormalizer.resolveSafeFile(destination, relPath)
                    if (entry.isDirectory) {
                        outFile.mkdirs()
                    } else {
                        outFile.parentFile?.mkdirs()
                        zf.getInputStream(entry).use { input ->
                            FileOutputStream(outFile).use { output ->
                                while (true) {
                                    coroutineContext.ensureActive()
                                    val n = input.read(buffer)
                                    if (n <= 0) break
                                    extractedBytes += n
                                    if (extractedBytes > MAX_EXPANDED_BYTES) {
                                        throw IOException("압축 해제 용량이 안전 한도를 초과했습니다.")
                                    }
                                    output.write(buffer, 0, n)

                                    val now = System.currentTimeMillis()
                                    if (now - lastEmitAt >= PROGRESS_INTERVAL_MS) {
                                        lastEmitAt = now
                                        val frac = computeFraction(extractedBytes, totalUncompressed, entriesProcessed, allEntries.size)
                                        onProgress(
                                            ArchiveExtractionProgress(
                                                fraction = frac,
                                                stage = "압축 해제 중 (${detection.encoding.labelKo})",
                                                currentFile = relPath,
                                                extractedBytes = extractedBytes,
                                                totalBytes = totalUncompressed,
                                                entriesProcessed = entriesProcessed,
                                                totalEntries = allEntries.size,
                                                detectedEncoding = detection.encoding,
                                            ),
                                        )
                                    }
                                }
                            }
                        }
                    }
                    entriesProcessed++
                }

                onProgress(
                    ArchiveExtractionProgress(
                        fraction = 1f,
                        stage = "압축 해제 완료",
                        extractedBytes = extractedBytes,
                        totalBytes = totalUncompressed.coerceAtLeast(extractedBytes),
                        entriesProcessed = entriesProcessed,
                        totalEntries = allEntries.size,
                        detectedEncoding = detection.encoding,
                    ),
                )

                return ArchiveExtractionSummary(
                    format = ArchiveFormat.ZIP,
                    encodingResult = detection,
                    entriesExtracted = entriesProcessed,
                    extractedBytes = extractedBytes,
                )
            }
        }
    }

    /**
     * Native C `libarchive` streaming extractor over `SeekableVolumeChannel` callbacks.
     * Supports 7z, RAR/RAR5, TAR(.gz/.xz/.zst/.bz2/.lz4), CAB, LHA/LZH, ISO, split volumes,
     * encrypted archives with passphrase, and automatic legacy raw-byte encoding correction.
     */
    private suspend fun extractWithLibarchive(
        source: ArchiveSource,
        format: ArchiveFormat,
        destination: File,
        password: String?,
        forcedEncoding: ArchiveCharsetDetector.DetectedEncoding?,
        onProgress: (ArchiveExtractionProgress) -> Unit,
    ): ArchiveExtractionSummary {
        // Fast header-only charset pre-scan for seekable legacy formats (RAR/LHA/CAB/ZIP) where headers may lack UTF-8.
        // 7z natively stores UTF-16LE Unicode; compressed TAR streams avoid double decompression by decoding inline.
        val preDetected: ArchiveCharsetDetector.DetectedEncoding? = forcedEncoding
            ?: if (format == ArchiveFormat.RAR || format == ArchiveFormat.LHA || format == ArchiveFormat.ZIP) {
                prescanLibarchiveCharset(source, format, password)
            } else {
                null
            }

        source.openSeekableChannel().use { channel ->
            val archive = Archive.readNew()
            val readBuffer = ByteBuffer.allocateDirect(LIBARCHIVE_READ_CHUNK)
            val dataBuffer = ByteBuffer.allocateDirect(IO_BUFFER_SIZE)
            var entriesProcessed = 0
            var extractedBytes = 0L
            val collectedNames = ArrayList<String>(256)
            var activeEncoding = preDetected ?: ArchiveCharsetDetector.DetectedEncoding.UTF8
            var lastEmitAt = 0L

            try {
                Archive.setCharset(archive, Charsets.UTF_8.name().toByteArray(Charsets.UTF_8))
                Archive.readSupportFilterAll(archive)
                enableLibarchiveFormats(archive, format)
                if (!password.isNullOrEmpty()) {
                    Archive.readAddPassphrase(archive, password.toByteArray(Charsets.UTF_8))
                }
                openLibarchiveOnChannel(archive, channel, readBuffer)

                while (true) {
                    coroutineContext.ensureActive()
                    val entry = try {
                        Archive.readNextHeader(archive)
                    } catch (e: ArchiveException) {
                        if (e.code == Archive.ERRNO_EOF) break else throw mapLibarchiveError(format, e, !password.isNullOrEmpty())
                    }
                    if (entry == 0L) break

                    if (entriesProcessed >= MAX_ENTRIES) {
                        throw IOException("압축파일 내 항목 수가 너무 많습니다 ($MAX_ENTRIES 초과)")
                    }
                    if (ArchiveEntry.isEncrypted(entry) && password.isNullOrEmpty()) {
                        throw ArchivePasswordRequiredException("암호가 설정된 ${format.label} 파일입니다. 비밀번호를 입력해 주세요.")
                    }

                    val decodedName = resolveLibarchiveEntryName(entry, activeEncoding)
                    if (collectedNames.size < 2000) collectedNames.add(decodedName)

                    val relPath = ArchivePathNormalizer.normalizeRelativePath(decodedName)
                    if (relPath == null) {
                        runCatching { Archive.readDataSkip(archive) }
                        entriesProcessed++
                        continue
                    }

                    val outFile = ArchivePathNormalizer.resolveSafeFile(destination, relPath)
                    when (ArchiveEntry.filetype(entry)) {
                        ArchiveEntry.AE_IFDIR -> {
                            outFile.mkdirs()
                        }
                        ArchiveEntry.AE_IFREG, 0 -> {
                            outFile.parentFile?.mkdirs()
                            FileOutputStream(outFile).use { fos ->
                                val outChannel = fos.channel
                                while (true) {
                                    coroutineContext.ensureActive()
                                    dataBuffer.clear()
                                    try {
                                        Archive.readData(archive, dataBuffer)
                                    } catch (e: ArchiveException) {
                                        if (e.code == Archive.ERRNO_EOF) break
                                        throw mapLibarchiveError(format, e, !password.isNullOrEmpty())
                                    }
                                    val n = dataBuffer.position()
                                    if (n <= 0) break
                                    extractedBytes += n.toLong()
                                    if (extractedBytes > MAX_EXPANDED_BYTES) {
                                        throw IOException("압축 해제 용량이 안전 한도(64 GB)를 초과했습니다.")
                                    }
                                    dataBuffer.flip()
                                    while (dataBuffer.hasRemaining()) {
                                        outChannel.write(dataBuffer)
                                    }

                                    val now = System.currentTimeMillis()
                                    if (now - lastEmitAt >= PROGRESS_INTERVAL_MS) {
                                        lastEmitAt = now
                                        val frac = if (channel.size() > 0L) {
                                            (channel.maxPositionRead.toDouble() / channel.size().toDouble())
                                                .toFloat().coerceIn(0.03f, 0.99f)
                                        } else {
                                            0.5f
                                        }
                                        onProgress(
                                            ArchiveExtractionProgress(
                                                fraction = frac,
                                                stage = "${format.label} 해제 중 (${activeEncoding.labelKo})",
                                                currentFile = relPath,
                                                extractedBytes = extractedBytes,
                                                totalBytes = source.totalArchiveBytes,
                                                entriesProcessed = entriesProcessed,
                                                detectedEncoding = activeEncoding,
                                            ),
                                        )
                                    }
                                }
                            }
                        }
                        ArchiveEntry.AE_IFLNK -> {
                            // Skip symlinks safely (Windows PC games don't require POSIX symlinks inside archives)
                            Timber.tag(TAG).d("Skipping symlink entry inside %s: %s", format.label, relPath)
                            runCatching { Archive.readDataSkip(archive) }
                        }
                        else -> {
                            runCatching { Archive.readDataSkip(archive) }
                        }
                    }
                    entriesProcessed++
                }
            } catch (e: ArchiveException) {
                throw mapLibarchiveError(format, e, !password.isNullOrEmpty())
            } finally {
                runCatching { Archive.readClose(archive) }
                runCatching { Archive.readFree(archive) }
            }

            val script = ArchiveCharsetDetector.detectScriptFromStrings(collectedNames)
            val detection = ArchiveCharsetDetector.DetectionResult(
                encoding = activeEncoding,
                hasNonAscii = collectedNames.any { str -> str.any { it.code > 0x7F } },
                dominantScript = script,
            )

            onProgress(
                ArchiveExtractionProgress(
                    fraction = 1f,
                    stage = "압축 해제 완료",
                    extractedBytes = extractedBytes,
                    totalBytes = extractedBytes,
                    entriesProcessed = entriesProcessed,
                    totalEntries = entriesProcessed,
                    detectedEncoding = activeEncoding,
                ),
            )

            return ArchiveExtractionSummary(
                format = format,
                encodingResult = detection,
                entriesExtracted = entriesProcessed,
                extractedBytes = extractedBytes,
            )
        }
    }

    /**
     * Quick header-only pass over seekable legacy archives (RAR/LHA/ZIP) to gather raw filename
     * bytes before extracting, guaranteeing accurate CP949 vs MS932 vs UTF-8 detection.
     */
    private fun prescanLibarchiveCharset(
        source: ArchiveSource,
        format: ArchiveFormat,
        password: String?,
    ): ArchiveCharsetDetector.DetectedEncoding? = runCatching {
        source.openSeekableChannel().use { channel ->
            val archive = Archive.readNew()
            val readBuf = ByteBuffer.allocateDirect(64 * 1024)
            val samples = ArrayList<ArchiveCharsetDetector.EntryNameSample>(256)
            try {
                Archive.setCharset(archive, Charsets.UTF_8.name().toByteArray(Charsets.UTF_8))
                Archive.readSupportFilterAll(archive)
                enableLibarchiveFormats(archive, format)
                if (!password.isNullOrEmpty()) {
                    Archive.readAddPassphrase(archive, password.toByteArray(Charsets.UTF_8))
                }
                openLibarchiveOnChannel(archive, channel, readBuf)

                var count = 0
                while (count < 2000) {
                    val entry = try {
                        Archive.readNextHeader(archive)
                    } catch (e: ArchiveException) {
                        if (e.code == Archive.ERRNO_EOF) break else break
                    }
                    if (entry == 0L) break
                    val utf8 = ArchiveEntry.pathnameUtf8(entry)
                    val raw = ArchiveEntry.pathname(entry)
                    if (!utf8.isNullOrBlank() && '\uFFFD' !in utf8) {
                        samples.add(ArchiveCharsetDetector.EntryNameSample(utf8.toByteArray(Charsets.UTF_8), utf8Flag = true))
                    } else if (raw != null && raw.isNotEmpty()) {
                        samples.add(ArchiveCharsetDetector.EntryNameSample(raw, utf8Flag = false))
                    }
                    runCatching { Archive.readDataSkip(archive) }
                    count++
                }
            } finally {
                runCatching { Archive.readClose(archive) }
                runCatching { Archive.readFree(archive) }
            }
            if (samples.isEmpty()) null else ArchiveCharsetDetector.detectArchiveEncoding(samples).encoding
        }
    }.getOrNull()

    private fun resolveLibarchiveEntryName(
        entry: Long,
        activeEncoding: ArchiveCharsetDetector.DetectedEncoding,
    ): String {
        val utf8Name = ArchiveEntry.pathnameUtf8(entry)
        val rawBytes = ArchiveEntry.pathname(entry)

        // If libarchive delivered valid UTF-8 without replacement characters and archive isn't legacy-override:
        if (!utf8Name.isNullOrBlank() && '\uFFFD' !in utf8Name) {
            // Double-check if rawBytes is actually legacy non-UTF-8 that libarchive blindly passed through
            if (activeEncoding != ArchiveCharsetDetector.DetectedEncoding.UTF8 &&
                rawBytes != null && rawBytes.isNotEmpty() &&
                ArchiveCharsetDetector.hasNonAsciiByte(rawBytes) &&
                !ArchiveCharsetDetector.isStrictValidUtf8(rawBytes)
            ) {
                return ArchiveCharsetDetector.decodeEntryName(rawBytes, utf8Flag = false, archiveEncoding = activeEncoding)
            }
            return ArchiveCharsetDetector.normalizeNfc(utf8Name)
        }

        if (rawBytes != null && rawBytes.isNotEmpty()) {
            return ArchiveCharsetDetector.decodeEntryName(rawBytes, utf8Flag = false, archiveEncoding = activeEncoding)
        }

        throw IOException("압축파일 항목에 파일명이 없습니다.")
    }

    private fun enableLibarchiveFormats(archive: Long, format: ArchiveFormat) {
        when (format) {
            ArchiveFormat.SEVEN_Z -> Archive.readSupportFormat7zip(archive)
            ArchiveFormat.RAR -> {
                Archive.readSupportFormatRar(archive)
                Archive.readSupportFormatRar5(archive)
            }
            ArchiveFormat.ZIP -> Archive.readSupportFormatZip(archive)
            ArchiveFormat.CAB -> Archive.readSupportFormatCab(archive)
            ArchiveFormat.LHA -> Archive.readSupportFormatLha(archive)
            ArchiveFormat.ISO -> Archive.readSupportFormatIso9660(archive)
            ArchiveFormat.TAR, ArchiveFormat.TAR_GZ, ArchiveFormat.TAR_XZ,
            ArchiveFormat.TAR_ZST, ArchiveFormat.TAR_BZ2, ArchiveFormat.TAR_LZ4,
            -> Archive.readSupportFormatTar(archive)
            ArchiveFormat.UNKNOWN -> Archive.readSupportFormatAll(archive)
        }
    }

    private fun openLibarchiveOnChannel(
        archive: Long,
        channel: SeekableVolumeChannel,
        readBuffer: ByteBuffer,
    ) {
        Archive.readSetCallbackData(archive, channel)
        Archive.readSetReadCallback(archive, Archive.ReadCallback<SeekableVolumeChannel> { _, ch ->
            readBuffer.clear()
            val n = try {
                ch.read(readBuffer)
            } catch (e: IOException) {
                throw ArchiveException(Archive.ERRNO_FATAL, e.message ?: "Read failed", e)
            }
            if (n <= 0) {
                null
            } else {
                readBuffer.flip()
                readBuffer
            }
        })
        Archive.readSetSeekCallback(archive, Archive.SeekCallback<SeekableVolumeChannel> { _, ch, offset, whence ->
            try {
                val nextPos = when (whence) {
                    SEEK_SET -> offset
                    SEEK_CUR -> ch.position() + offset
                    SEEK_END -> ch.size() + offset
                    else -> throw ArchiveException(Archive.ERRNO_FATAL, "Unsupported seek whence=$whence")
                }.coerceAtLeast(0L)
                ch.position(nextPos)
                nextPos
            } catch (e: IOException) {
                throw ArchiveException(Archive.ERRNO_FATAL, e.message ?: "Seek failed", e)
            }
        })
        Archive.readSetSkipCallback(archive, Archive.SkipCallback<SeekableVolumeChannel> { _, ch, request ->
            try {
                val cur = ch.position()
                val target = (cur + request).coerceIn(0L, ch.size())
                ch.position(target)
                target - cur
            } catch (e: IOException) {
                throw ArchiveException(Archive.ERRNO_FATAL, e.message ?: "Skip failed", e)
            }
        })
        Archive.readOpen1(archive)
    }

    /** Pure-JVM fallback for TAR / TAR.GZ / TAR.BZ2 / TAR.XZ (also runs cleanly in desktop unit tests). */
    private suspend fun extractTarFallback(
        source: ArchiveSource,
        format: ArchiveFormat,
        destination: File,
        forcedEncoding: ArchiveCharsetDetector.DetectedEncoding?,
        onProgress: (ArchiveExtractionProgress) -> Unit,
    ): ArchiveExtractionSummary {
        val rawIn = source.openHeaderStream() ?: throw IOException("압축파일을 열 수 없습니다.")
        val decompressed: InputStream = when (format) {
            ArchiveFormat.TAR_GZ -> GZIPInputStream(rawIn.buffered(IO_BUFFER_SIZE))
            ArchiveFormat.TAR_BZ2 -> BZip2CompressorInputStream(rawIn.buffered(IO_BUFFER_SIZE))
            ArchiveFormat.TAR_XZ -> XZCompressorInputStream(rawIn.buffered(IO_BUFFER_SIZE))
            else -> rawIn.buffered(IO_BUFFER_SIZE)
        }
        val encoding = forcedEncoding ?: ArchiveCharsetDetector.DetectedEncoding.UTF8
        var entriesProcessed = 0
        var extractedBytes = 0L
        val names = ArrayList<String>()
        val buffer = ByteArray(IO_BUFFER_SIZE)

        TarArchiveInputStream(decompressed, encoding.charsetName).use { tar ->
            while (true) {
                coroutineContext.ensureActive()
                val entry = tar.nextEntry ?: break
                val decoded = ArchiveCharsetDetector.normalizeNfc(entry.name)
                names.add(decoded)
                val relPath = ArchivePathNormalizer.normalizeRelativePath(decoded) ?: continue
                val outFile = ArchivePathNormalizer.resolveSafeFile(destination, relPath)
                if (entry.isDirectory) {
                    outFile.mkdirs()
                } else {
                    outFile.parentFile?.mkdirs()
                    FileOutputStream(outFile).use { out ->
                        while (true) {
                            coroutineContext.ensureActive()
                            val n = tar.read(buffer)
                            if (n <= 0) break
                            out.write(buffer, 0, n)
                            extractedBytes += n
                        }
                    }
                }
                entriesProcessed++
                onProgress(
                    ArchiveExtractionProgress(
                        fraction = 0.5f,
                        stage = "${format.label} 해제 중",
                        currentFile = relPath,
                        extractedBytes = extractedBytes,
                        entriesProcessed = entriesProcessed,
                        detectedEncoding = encoding,
                    ),
                )
            }
        }

        val detection = ArchiveCharsetDetector.DetectionResult(
            encoding = encoding,
            hasNonAscii = names.any { s -> s.any { it.code > 0x7F } },
            dominantScript = ArchiveCharsetDetector.detectScriptFromStrings(names),
        )
        return ArchiveExtractionSummary(format, detection, entriesProcessed, extractedBytes)
    }

    private fun isTarFormat(format: ArchiveFormat): Boolean = format in setOf(
        ArchiveFormat.TAR,
        ArchiveFormat.TAR_GZ,
        ArchiveFormat.TAR_BZ2,
        ArchiveFormat.TAR_XZ,
    )

    private fun mapLibarchiveError(format: ArchiveFormat, e: ArchiveException, hadPassword: Boolean): IOException {
        val msg = e.message.orEmpty()
        return when {
            msg.contains("passphrase", ignoreCase = true) ||
                msg.contains("encrypted", ignoreCase = true) ||
                msg.contains("incorrect password", ignoreCase = true) -> {
                val hint = if (hadPassword) {
                    "비밀번호가 올바르지 않습니다. 다시 입력해 주세요."
                } else {
                    "암호가 설정된 ${format.label} 파일입니다. 비밀번호를 입력해 주세요."
                }
                ArchivePasswordRequiredException(hint)
            }
            msg.contains("checksum", ignoreCase = true) || msg.contains("truncated", ignoreCase = true) ->
                IOException("${format.label} 파일이 손상되었거나 불완전합니다. 다운로드 상태를 확인해 주세요.", e)
            msg.contains("multi", ignoreCase = true) && msg.contains("volume", ignoreCase = true) ->
                IOException("분할 압축파일입니다. 모든 분할 파일(.001, .002... / .part1.rar...)을 함께 선택해 주세요.", e)
            else -> IOException("${format.label} 압축 해제 실패: ${msg.ifBlank { "파일을 읽을 수 없습니다." }}", e)
        }
    }

    private fun computeFraction(doneBytes: Long, totalBytes: Long, doneEntries: Int, totalEntries: Int): Float {
        if (totalBytes > 0L) {
            return (doneBytes.toDouble() / totalBytes.toDouble()).toFloat().coerceIn(0.05f, 0.99f)
        }
        if (totalEntries > 0) {
            return (doneEntries.toDouble() / totalEntries.toDouble()).toFloat().coerceIn(0.05f, 0.99f)
        }
        return 0.5f
    }

    fun formatMb(bytes: Long): String {
        val mb = bytes / (1024.0 * 1024.0)
        return if (mb >= 1024.0) "%.2f GB".format(mb / 1024.0) else "%.0f MB".format(mb)
    }
}
