package com.example.onebyone.data

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import androidx.documentfile.provider.DocumentFile

/**
 * The folder we play from. Strictly SAF tree URIs — the user picks a folder
 * once via ACTION_OPEN_DOCUMENT_TREE, we hold the access via persisted URI
 * permission, and only this folder is ever shown.
 */
data class PlaybackSource(val treeUri: Uri) {

    fun listVideos(ctx: Context): List<VideoItem> {
        val tree = DocumentFile.fromTreeUri(ctx, treeUri) ?: return emptyList()
        val out = mutableListOf<VideoItem>()
        tree.listFiles().forEach { doc ->
            if (doc.isDirectory) return@forEach
            val name = doc.name ?: return@forEach
            if (!isPlayableVideo(name)) return@forEach
            out += VideoItem(
                uri = doc.uri,
                displayName = name,
                sizeBytes = doc.length()
            )
        }
        return out.sortedBy { it.displayName.lowercase() }
    }

    /**
     * Resolve a human-readable name for the tree (e.g. "Downloads").
     * Falls back to the last path segment of the URI if the SAF provider
     * doesn't return a display name.
     */
    fun displayName(ctx: Context): String {
        runCatching {
            val doc = DocumentsContract.buildDocumentUriUsingTree(
                treeUri,
                DocumentsContract.getTreeDocumentId(treeUri)
            )
            ctx.contentResolver.query(
                doc,
                arrayOf(android.provider.DocumentsContract.Document.COLUMN_DISPLAY_NAME),
                null, null, null
            )?.use { c ->
                if (c.moveToFirst()) {
                    val name = c.getString(0)
                    if (!name.isNullOrBlank()) return name
                }
            }
        }
        // Fallback: parse "primary:Download/foo/bar" -> "bar", or last segment.
        return treeUri.lastPathSegment
            ?.substringAfterLast('/')
            ?.substringAfterLast(':')
            ?.takeIf { it.isNotBlank() }
            ?: "Folder"
    }
}

data class VideoItem(
    val uri: Uri,
    val displayName: String,
    val sizeBytes: Long
)

/**
 * Video-only extension filter. The actual decode decision is ExoPlayer's;
 * this just keeps the visible list tidy. Audio files in the folder are
 * hidden — the user asked for "video files only".
 */
private val VIDEO_EXTENSIONS = setOf(
    "mp4", "m4v", "mkv", "webm", "ogv", "ogg",
    "ts", "m2ts", "mpg", "mpeg", "flv", "avi",
    "mov", "3gp", "wmv"
)

fun isPlayableVideo(name: String): Boolean {
    val dot = name.lastIndexOf('.')
    if (dot < 0) return false
    val ext = name.substring(dot + 1).lowercase()
    return ext in VIDEO_EXTENSIONS
}

fun Long.toHumanSize(): String {
    if (this <= 0) return "0 B"
    val units = arrayOf("B", "KB", "MB", "GB", "TB")
    var v = this.toDouble()
    var i = 0
    while (v >= 1024 && i < units.lastIndex) { v /= 1024; i++ }
    return if (i == 0) "$this B" else String.format("%.1f %s", v, units[i])
}
