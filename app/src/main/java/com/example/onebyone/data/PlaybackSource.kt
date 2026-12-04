package com.example.onebyone.data

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import java.util.Locale

sealed interface VideoListResult {
    data class Success(val items: List<VideoItem>) : VideoListResult
    data object AccessLost : VideoListResult
}

/**
 * The folder we play from. Strictly SAF tree URIs — the user picks a folder
 * once via ACTION_OPEN_DOCUMENT_TREE, we hold the access via persisted URI
 * permission, and only this folder is ever shown.
 */
data class PlaybackSource(val treeUri: Uri) {

    /** Document URI for this tree's root, suitable for EXTRA_INITIAL_URI. */
    fun rootDocumentUri(): Uri? = runCatching {
        DocumentsContract.buildDocumentUriUsingTree(
            treeUri,
            DocumentsContract.getTreeDocumentId(treeUri)
        )
    }.getOrNull()

    /**
     * Enumerate playable videos in this folder using a single SAF cursor query.
     * Call on a background dispatcher (Dispatchers.IO).
     */
    fun listVideos(ctx: Context): VideoListResult {
        val hasGrant = ctx.contentResolver.persistedUriPermissions.any {
            it.uri == treeUri && it.isReadPermission
        }
        if (!hasGrant) return VideoListResult.AccessLost

        val treeDocId = runCatching { DocumentsContract.getTreeDocumentId(treeUri) }.getOrNull()
            ?: return VideoListResult.AccessLost
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, treeDocId)
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE,
        )

        return try {
            val out = mutableListOf<VideoItem>()
            val cursor = ctx.contentResolver.query(childrenUri, projection, null, null, null)
                ?: return VideoListResult.AccessLost
            cursor.use { c ->
                val idIdx = c.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val nameIdx = c.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                val mimeIdx = c.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                val sizeIdx = c.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
                if (idIdx < 0 || nameIdx < 0) return VideoListResult.AccessLost

                while (c.moveToNext()) {
                    val docId = c.getString(idIdx) ?: continue
                    val name = c.getString(nameIdx) ?: continue
                    val mime = if (mimeIdx >= 0) c.getString(mimeIdx) else null
                    if (mime == DocumentsContract.Document.MIME_TYPE_DIR) continue
                    if (mime?.startsWith("audio/") == true) continue
                    if (mime?.startsWith("video/") != true && !isPlayableVideo(name)) continue

                    val size = if (sizeIdx >= 0 && !c.isNull(sizeIdx)) c.getLong(sizeIdx) else 0L
                    out += VideoItem(
                        uri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId),
                        displayName = name,
                        sizeBytes = size
                    )
                }
            }
            VideoListResult.Success(out.sortedWith(VideoNameComparator))
        } catch (_: SecurityException) {
            VideoListResult.AccessLost
        } catch (_: IllegalArgumentException) {
            VideoListResult.AccessLost
        }
    }

    /**
     * Resolve a human-readable name for the tree (e.g. "Downloads").
     * Falls back to the last path segment of the URI if the SAF provider
     * doesn't return a display name.
     */
    fun displayName(ctx: Context): String {
        runCatching {
            val doc = rootDocumentUri() ?: return@runCatching
            ctx.contentResolver.query(
                doc,
                arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME),
                null, null, null
            )?.use { c ->
                if (c.moveToFirst()) {
                    val name = c.getString(0)
                    if (!name.isNullOrBlank()) return name
                }
            }
        }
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
 * Video-only extension filter (fallback when a provider omits or sends a
 * generic MIME type). Audio files (including .ogg) are excluded.
 */
private val VIDEO_EXTENSIONS = setOf(
    "mp4", "m4v", "mkv", "webm", "ogv",
    "ts", "m2ts", "mpg", "mpeg", "flv", "avi",
    "mov", "3gp", "wmv"
)

fun isPlayableVideo(name: String): Boolean {
    val dot = name.lastIndexOf('.')
    if (dot < 0) return false
    val ext = name.substring(dot + 1).lowercase(Locale.ROOT)
    return ext in VIDEO_EXTENSIONS
}

private val VideoNameComparator = Comparator<VideoItem> { a, b ->
    compareNatural(a.displayName, b.displayName)
}

/** Natural case-insensitive comparison so "ep2.mp4" sorts before "ep10.mp4". */
fun compareNatural(a: String, b: String): Int {
    var ia = 0
    var ib = 0
    while (ia < a.length && ib < b.length) {
        val ca = a[ia]
        val cb = b[ib]
        if (ca.isDigit() && cb.isDigit()) {
            var ea = ia
            while (ea < a.length && a[ea].isDigit()) ea++
            var eb = ib
            while (eb < b.length && b[eb].isDigit()) eb++

            val na = a.substring(ia, ea).trimStart('0')
            val nb = b.substring(ib, eb).trimStart('0')
            if (na.length != nb.length) return na.length.compareTo(nb.length)
            val cmp = na.compareTo(nb)
            if (cmp != 0) return cmp

            // Tie-break on leading-zero count for determinism.
            val lenCmp = (ea - ia).compareTo(eb - ib)
            if (lenCmp != 0) return lenCmp
            ia = ea
            ib = eb
        } else {
            val cmp = ca.lowercaseChar().compareTo(cb.lowercaseChar())
            if (cmp != 0) return cmp
            ia++
            ib++
        }
    }
    return a.length.compareTo(b.length)
}

fun Long.toHumanSize(): String {
    if (this <= 0) return "0 B"
    val units = arrayOf("B", "KB", "MB", "GB", "TB")
    var v = this.toDouble()
    var i = 0
    while (v >= 1024 && i < units.lastIndex) { v /= 1024; i++ }
    return if (i == 0) "$this B" else String.format(Locale.US, "%.1f %s", v, units[i])
}
