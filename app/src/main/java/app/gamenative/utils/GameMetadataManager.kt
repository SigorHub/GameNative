package app.gamenative.utils

import java.io.File
import org.json.JSONObject
import timber.log.Timber

/**
 * Data class representing the metadata stored in a .gamenative file.
 * This metadata is used for all game sources (Custom Games, Steam, etc.).
 *
 * [Y91 v0.4.2] Extended with optional archive-install metadata (displayName in UTF-8 NFC,
 * detectedCharset, dominantScript, archiveFormat, sourceArchiveName, installedSizeBytes,
 * managedByArchive) while remaining 100% backwards-compatible with existing .gamenative files.
 */
data class GameMetadata(
    val appId: Int,
    val steamgriddbFetched: Boolean = false,
    val releaseDate: Long? = null,
    val displayName: String? = null,
    val detectedCharset: String? = null,
    val dominantScript: String? = null,
    val archiveFormat: String? = null,
    val sourceArchiveName: String? = null,
    val installedSizeBytes: Long? = null,
    val managedByArchive: Boolean = false,
)

/**
 * Utility for reading and writing game metadata to/from .gamenative files.
 */
object GameMetadataManager {
    private const val FILE_NAME = ".gamenative"

    fun read(folder: File): GameMetadata? {
        val gamenativeFile = File(folder, FILE_NAME)
        if (!gamenativeFile.exists() || !gamenativeFile.isFile) {
            return null
        }

        return try {
            val content = gamenativeFile.readText(Charsets.UTF_8).trim()
            if (content.isEmpty()) {
                return null
            }

            try {
                val json = JSONObject(content)
                val appId = json.optInt("appId", -1)
                if (appId <= 0) {
                    return null
                }

                GameMetadata(
                    appId = appId,
                    steamgriddbFetched = json.optBoolean("steamgriddbFetched", false),
                    releaseDate = json.optLong("releaseDate", -1).takeIf { it > 0 },
                    displayName = json.optString("displayName", "").takeIf { it.isNotBlank() },
                    detectedCharset = json.optString("detectedCharset", "").takeIf { it.isNotBlank() },
                    dominantScript = json.optString("dominantScript", "").takeIf { it.isNotBlank() },
                    archiveFormat = json.optString("archiveFormat", "").takeIf { it.isNotBlank() },
                    sourceArchiveName = json.optString("sourceArchiveName", "").takeIf { it.isNotBlank() },
                    installedSizeBytes = json.optLong("installedSizeBytes", -1).takeIf { it > 0 },
                    managedByArchive = json.optBoolean("managedByArchive", false),
                )
            } catch (_: Exception) {
                val appId = content.toIntOrNull()?.takeIf { it > 0 }
                if (appId != null) {
                    val metadata = GameMetadata(appId = appId)
                    write(folder, metadata)
                    return metadata
                }
                null
            }
        } catch (e: Exception) {
            Timber.tag("GameMetadataManager").w(e, "Failed to read .gamenative file: ${gamenativeFile.absolutePath}")
            null
        }
    }

    fun write(folder: File, metadata: GameMetadata) {
        val gamenativeFile = File(folder, FILE_NAME)
        try {
            val existing = read(folder)
            val merged = existing?.let { prev ->
                GameMetadata(
                    appId = metadata.appId,
                    steamgriddbFetched = metadata.steamgriddbFetched || prev.steamgriddbFetched,
                    releaseDate = metadata.releaseDate ?: prev.releaseDate,
                    displayName = metadata.displayName ?: prev.displayName,
                    detectedCharset = metadata.detectedCharset ?: prev.detectedCharset,
                    dominantScript = metadata.dominantScript ?: prev.dominantScript,
                    archiveFormat = metadata.archiveFormat ?: prev.archiveFormat,
                    sourceArchiveName = metadata.sourceArchiveName ?: prev.sourceArchiveName,
                    installedSizeBytes = metadata.installedSizeBytes ?: prev.installedSizeBytes,
                    managedByArchive = metadata.managedByArchive || prev.managedByArchive,
                )
            } ?: metadata

            val json = JSONObject().apply {
                put("appId", merged.appId)
                if (merged.steamgriddbFetched) put("steamgriddbFetched", true)
                merged.releaseDate?.let { put("releaseDate", it) }
                merged.displayName?.let { put("displayName", it) }
                merged.detectedCharset?.let { put("detectedCharset", it) }
                merged.dominantScript?.let { put("dominantScript", it) }
                merged.archiveFormat?.let { put("archiveFormat", it) }
                merged.sourceArchiveName?.let { put("sourceArchiveName", it) }
                merged.installedSizeBytes?.let { put("installedSizeBytes", it) }
                if (merged.managedByArchive) put("managedByArchive", true)
            }

            gamenativeFile.writeText(json.toString(), Charsets.UTF_8)
            Timber.tag("GameMetadataManager").d(
                "Wrote metadata to ${gamenativeFile.absolutePath}: appId=${merged.appId}, name=${merged.displayName}, charset=${merged.detectedCharset}",
            )
        } catch (e: Exception) {
            Timber.tag("GameMetadataManager").w(e, "Failed to write .gamenative file: ${gamenativeFile.absolutePath}")
        }
    }

    fun update(
        folder: File,
        appId: Int? = null,
        steamgriddbFetched: Boolean? = null,
        releaseDate: Long? = null,
        displayName: String? = null,
        detectedCharset: String? = null,
        dominantScript: String? = null,
        archiveFormat: String? = null,
        sourceArchiveName: String? = null,
        installedSizeBytes: Long? = null,
        managedByArchive: Boolean? = null,
    ) {
        val existing = read(folder)
        val finalAppId = appId ?: existing?.appId
        if (finalAppId == null) {
            Timber.tag("GameMetadataManager").w("Cannot update metadata: no appId provided and no existing metadata found for ${folder.absolutePath}")
            return
        }

        val updated = GameMetadata(
            appId = finalAppId,
            steamgriddbFetched = steamgriddbFetched ?: existing?.steamgriddbFetched ?: false,
            releaseDate = releaseDate ?: existing?.releaseDate,
            displayName = displayName ?: existing?.displayName,
            detectedCharset = detectedCharset ?: existing?.detectedCharset,
            dominantScript = dominantScript ?: existing?.dominantScript,
            archiveFormat = archiveFormat ?: existing?.archiveFormat,
            sourceArchiveName = sourceArchiveName ?: existing?.sourceArchiveName,
            installedSizeBytes = installedSizeBytes ?: existing?.installedSizeBytes,
            managedByArchive = managedByArchive ?: existing?.managedByArchive ?: false,
        )
        write(folder, updated)
    }

    fun getAppId(folder: File): Int? = read(folder)?.appId

    fun isSteamGridDBFetched(folder: File): Boolean = read(folder)?.steamgriddbFetched ?: false

    fun getReleaseDate(folder: File): Long? = read(folder)?.releaseDate

    fun getDisplayName(folder: File): String? = read(folder)?.displayName
}
