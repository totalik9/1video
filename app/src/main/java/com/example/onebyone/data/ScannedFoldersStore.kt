package com.example.onebyone.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class CachedScan(
    val folders: List<ScannedFolder>,
    val scannedAtMs: Long,
)

/**
 * Persists the scanned media-folder org chart data as JSON inside the app's
 * internal files directory (`context.filesDir/scanned_folders.json`) so the
 * app doesn't have to rescan MediaStore on every launch.
 */
class ScannedFoldersStore(ctx: Context) {

    private val file = File(ctx.filesDir, FILE_NAME)

    /** Read cached scan results from disk, or null if no cache exists yet. Call on Dispatchers.IO. */
    fun load(): CachedScan? {
        if (!file.exists()) return null
        return runCatching {
            val root = JSONObject(file.readText(Charsets.UTF_8))
            val scannedAtMs = root.optLong(KEY_SCANNED_AT, 0L)
            val arr = root.optJSONArray(KEY_FOLDERS) ?: JSONArray()
            val folders = buildList(arr.length()) {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val relPath = obj.optString(KEY_REL_PATH, "")
                    if (relPath.isBlank()) continue
                    val name = obj.optString(KEY_DISPLAY_NAME, "").ifBlank {
                        relPath.trimEnd('/').substringAfterLast('/').ifBlank { "Folder" }
                    }
                    val count = obj.optInt(KEY_VIDEO_COUNT, 0)
                    val durationMs = obj.optLong(KEY_TOTAL_DURATION_MS, 0L).coerceAtLeast(0L)
                    if (count > 0) {
                        add(
                            ScannedFolder(
                                relativePath = relPath,
                                displayName = name,
                                videoCount = count,
                                totalDurationMs = durationMs
                            )
                        )
                    }
                }
            }
            CachedScan(folders = folders, scannedAtMs = scannedAtMs)
        }.getOrNull()
    }

    /** Atomically save scan results to the app folder. Call on Dispatchers.IO. */
    fun save(folders: List<ScannedFolder>, scannedAtMs: Long = System.currentTimeMillis()) {
        runCatching {
            val arr = JSONArray()
            for (folder in folders) {
                arr.put(
                    JSONObject().apply {
                        put(KEY_REL_PATH, folder.relativePath)
                        put(KEY_DISPLAY_NAME, folder.displayName)
                        put(KEY_VIDEO_COUNT, folder.videoCount)
                        put(KEY_TOTAL_DURATION_MS, folder.totalDurationMs)
                    }
                )
            }
            val root = JSONObject().apply {
                put(KEY_SCANNED_AT, scannedAtMs)
                put(KEY_FOLDERS, arr)
            }
            file.parentFile?.mkdirs()
            val tmp = File(file.parentFile, "$FILE_NAME.tmp")
            tmp.writeText(root.toString(), Charsets.UTF_8)
            if (!tmp.renameTo(file)) {
                file.writeText(root.toString(), Charsets.UTF_8)
                tmp.delete()
            }
        }
    }

    private companion object {
        const val FILE_NAME = "scanned_folders.json"
        const val KEY_SCANNED_AT = "scannedAtMs"
        const val KEY_FOLDERS = "folders"
        const val KEY_REL_PATH = "relativePath"
        const val KEY_DISPLAY_NAME = "displayName"
        const val KEY_VIDEO_COUNT = "videoCount"
        const val KEY_TOTAL_DURATION_MS = "totalDurationMs"
    }
}
