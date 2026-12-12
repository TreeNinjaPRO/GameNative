package app.gamenative.utils

import java.io.File
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import timber.log.Timber
import org.json.JSONObject

/**
 * Data class representing the metadata stored in a .gamenative file.
 * This metadata is used for all game sources (Custom Games, Steam, etc.).
 */
data class GameMetadata(
    val appId: Int,
    val steamgriddbFetched: Boolean = false,
    val releaseDate: Long? = null,
    val customName: String? = null,
)

/**
 * Utility for reading and writing game metadata to/from .gamenative files.
 * Consolidates all game metadata (appId, SteamGridDB fetch status, release date) into a single JSON file.
 * Works for all game sources (Custom Games, Steam, and future sources).
 */
object GameMetadataManager {
    private const val FILE_NAME = ".gamenative"
    private const val CUSTOM_NAME = "custom.container.name"
    private const val CUSTOM_NAME_ENABLED = "custom.container.name.enabled"

    /**
     * Reads metadata from the .gamenative file in the given folder.
     * Returns null if the file doesn't exist or is invalid.
     */
    fun read(folder: File): GameMetadata? {
        val gamenativeFile = File(folder, FILE_NAME)
        if (!gamenativeFile.exists() || !gamenativeFile.isFile) {
            return null
        }

        return try {
            val content = gamenativeFile.readText().trim()
            if (content.isEmpty()) {
                return null
            }
            
            // Try to parse as JSON
            try {
                val json = JSONObject(content)
                
                // Handle legacy format: if it's just a number, treat it as appId only
                if (json.length() == 1 && json.has("appId")) {
                    val appId = json.optInt("appId", -1)
                    if (appId > 0) {
                        return GameMetadata(appId = appId)
                    }
                }
                
                // Parse full metadata
                val appId = json.optInt("appId", -1)
                if (appId <= 0) {
                    return null
                }
                
                val steamgriddbFetched = json.optBoolean("steamgriddbFetched", false)
                val releaseDate = json.optLong("releaseDate", -1).takeIf { it > 0 }
                
                GameMetadata(
                    appId = appId,
                    steamgriddbFetched = steamgriddbFetched,
                    releaseDate = releaseDate,
                    customName = json.optString(CUSTOM_NAME).trim()
                        .takeIf { json.optBoolean(CUSTOM_NAME_ENABLED) && it.isNotEmpty() },
                )
            } catch (e: Exception) {
                // If not JSON, try parsing as plain integer (legacy format)
                val appId = content.toIntOrNull()?.takeIf { it > 0 }
                if (appId != null) {
                    // The next write migrates the legacy ID; reading must not call write().
                    return GameMetadata(appId = appId)
                }
                null
            }
        } catch (e: Exception) {
            Timber.tag("GameMetadataManager").w(e, "Failed to read .gamenative file: ${gamenativeFile.absolutePath}")
            null
        }
    }

    /**
     * Writes metadata to the .gamenative file in the given folder.
     * Merges with existing metadata if the file already exists.
     */
    @Synchronized
    fun write(folder: File, metadata: GameMetadata) {
        val gamenativeFile = File(folder, FILE_NAME)
        try {
            // Read existing metadata to merge
            val existing = read(folder)
            val merged = existing?.let { existingMetadata ->
                GameMetadata(
                    appId = metadata.appId, // appId always takes precedence
                    steamgriddbFetched = metadata.steamgriddbFetched || existingMetadata.steamgriddbFetched,
                    releaseDate = metadata.releaseDate ?: existingMetadata.releaseDate,
                    customName = metadata.customName ?: existingMetadata.customName,
                )
            } ?: metadata
            
            val json = JSONObject().apply {
                put("appId", merged.appId)
                if (merged.steamgriddbFetched) {
                    put("steamgriddbFetched", true)
                }
                if (merged.releaseDate != null) {
                    put("releaseDate", merged.releaseDate)
                }
                merged.customName?.let { put(CUSTOM_NAME, it); put(CUSTOM_NAME_ENABLED, true) }
            }
            
            gamenativeFile.writeText(json.toString())
            Timber.tag("GameMetadataManager").d("Wrote metadata to ${gamenativeFile.absolutePath}: appId=${merged.appId}, fetched=${merged.steamgriddbFetched}, releaseDate=${merged.releaseDate}")
        } catch (e: Exception) {
            Timber.tag("GameMetadataManager").w(e, "Failed to write .gamenative file: ${gamenativeFile.absolutePath}")
        }
    }

    /** Changes only the display name. An empty value restores the folder name. */
    @Synchronized
    fun setCustomName(folder: File, name: String): Boolean {
        return try {
            val file = File(folder, FILE_NAME)
            if (!file.isFile || file.canonicalFile != File(folder.canonicalFile, FILE_NAME)) return false
            val content = file.readText().trim()
            val json = content.toIntOrNull()?.let { JSONObject().put("appId", it) } ?: JSONObject(content)
            if (json.optInt("appId", -1) <= 0) return false

            val trimmed = name.trim()
            if (trimmed.isEmpty()) json.remove(CUSTOM_NAME) else json.put(CUSTOM_NAME, trimmed)
            json.put(CUSTOM_NAME_ENABLED, trimmed.isNotEmpty())
            val pending = Files.createTempFile(folder.toPath(), ".gamenative-", ".tmp")
            try {
                pending.toFile().writeText(json.toString())
                try {
                    Files.move(pending, file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
                } catch (_: AtomicMoveNotSupportedException) {
                    Files.move(pending, file.toPath(), StandardCopyOption.REPLACE_EXISTING)
                }
            } finally {
                Files.deleteIfExists(pending)
            }
            true
        } catch (error: Exception) {
            Timber.tag("GameMetadataManager").w(error, "Failed to save custom game name")
            false
        }
    }

    /**
     * Updates specific fields in the metadata without overwriting others.
     * If appId is not provided and no existing metadata exists, the update will fail.
     * For new metadata, use write() instead.
     */
    fun update(folder: File, appId: Int? = null, steamgriddbFetched: Boolean? = null, releaseDate: Long? = null) {
        val existing = read(folder)
        val finalAppId = appId ?: existing?.appId
        if (finalAppId == null) {
            Timber.tag("GameMetadataManager").w("Cannot update metadata: no appId provided and no existing metadata found for ${folder.absolutePath}")
            return
        }
        
        val updated = GameMetadata(
            appId = finalAppId
        ).let { base ->
            base.copy(
                steamgriddbFetched = steamgriddbFetched ?: existing?.steamgriddbFetched ?: false,
                releaseDate = releaseDate ?: existing?.releaseDate
            )
        }
        write(folder, updated)
    }

    /**
     * Gets the appId from metadata.
     * Returns null if the metadata doesn't exist or doesn't contain a valid appId.
     */
    fun getAppId(folder: File): Int? {
        return read(folder)?.appId
    }

    /**
     * Checks if SteamGridDB images have been fetched for this game.
     */
    fun isSteamGridDBFetched(folder: File): Boolean {
        return read(folder)?.steamgriddbFetched ?: false
    }

    /**
     * Gets the release date from metadata.
     */
    fun getReleaseDate(folder: File): Long? {
        return read(folder)?.releaseDate
    }
}

