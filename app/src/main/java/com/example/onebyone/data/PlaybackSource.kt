package com.example.onebyone.data

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import androidx.media3.common.MimeTypes
import java.util.Locale

sealed interface VideoListResult {
    data class Success(val items: List<VideoItem>) : VideoListResult
    data object AccessLost : VideoListResult
}

data class ScannedFolder(
    val relativePath: String,
    val displayName: String,
    val videoCount: Int,
    val totalDurationMs: Long,
) {
    /** Clean path without trailing slash for subtitle display (e.g. "Download/Courses"). */
    val displayPath: String get() = relativePath.trimEnd('/')

    /** Average video duration in ms for this folder. */
    val averageDurationMs: Long get() = if (videoCount > 0) totalDurationMs / videoCount else 0L
}

/**
 * Flattened node in the Downloads / Movies / Documents organizational flow chart.
 */
data class FolderChartNode(
    val id: String,
    val parentId: String?,
    val name: String,
    val depth: Int,
    val directFolder: ScannedFolder?,
    val videoCount: Int,
    val totalDurationMs: Long,
    val isLastChild: Boolean,
    val hasChildren: Boolean,
    val ancestorHasNextSibling: List<Boolean>,
) {
    val averageDurationMs: Long get() = if (videoCount > 0) totalDurationMs / videoCount else 0L
}

/**
 * A folder we play from — either a user-picked SAF tree URI or a folder
 * discovered in Downloads / Movies / Documents via MediaStore.
 */
sealed interface PlaybackSource {
    /** Stable key URI used to scope ResumeStore entries to this folder. */
    val storageKey: Uri

    /** Document URI for seeding SAF's EXTRA_INITIAL_URI, or null if not SAF-backed. */
    fun rootDocumentUri(): Uri?

    /** Enumerate playable videos in this folder. Call on Dispatchers.IO. */
    fun listVideos(ctx: Context): VideoListResult

    /** Human-readable folder name (e.g. "Downloads" or "08 - Multicamera Editing"). */
    fun displayName(ctx: Context): String

    data class SafTree(val treeUri: Uri) : PlaybackSource {
        override val storageKey: Uri get() = treeUri

        override fun rootDocumentUri(): Uri? = runCatching {
            DocumentsContract.buildDocumentUriUsingTree(
                treeUri,
                DocumentsContract.getTreeDocumentId(treeUri)
            )
        }.getOrNull()

        override fun listVideos(ctx: Context): VideoListResult {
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
                val rawVideos = mutableListOf<VideoItem>()
                val subtitles = hashMapOf<String, Pair<Uri, String>>()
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

                        val subMime = subtitleMimeForName(name)
                        if (subMime != null) {
                            val stem = fileStemKey(name)
                            if (stem.isNotEmpty() && stem !in subtitles) {
                                subtitles[stem] = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId) to subMime
                            }
                            continue
                        }

                        if (mime?.startsWith("audio/") == true) continue
                        if (mime?.startsWith("video/") != true && !isPlayableVideo(name)) continue

                        val size = if (sizeIdx >= 0 && !c.isNull(sizeIdx)) c.getLong(sizeIdx) else 0L
                        rawVideos += VideoItem(
                            uri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId),
                            displayName = name,
                            sizeBytes = size
                        )
                    }
                }
                val out = rawVideos.map { item ->
                    val sub = subtitles[fileStemKey(item.displayName)]
                    if (sub != null) {
                        item.copy(subtitleUri = sub.first, subtitleMimeType = sub.second)
                    } else {
                        item
                    }
                }
                VideoListResult.Success(out.sortedWith(VideoNameComparator))
            } catch (_: SecurityException) {
                VideoListResult.AccessLost
            } catch (_: IllegalArgumentException) {
                VideoListResult.AccessLost
            }
        }

        override fun displayName(ctx: Context): String {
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

    data class MediaFolder(
        val relativePath: String,
        val folderName: String,
    ) : PlaybackSource {
        override val storageKey: Uri
            get() = Uri.parse("mediastore://folder/${Uri.encode(relativePath)}")

        override fun rootDocumentUri(): Uri? = null

        override fun displayName(ctx: Context): String = folderName

        override fun listVideos(ctx: Context): VideoListResult {
            if (!hasVideoReadPermission(ctx)) return VideoListResult.AccessLost

            val projection = arrayOf(
                MediaStore.Video.Media._ID,
                MediaStore.Video.Media.DISPLAY_NAME,
                MediaStore.Video.Media.MIME_TYPE,
                MediaStore.Video.Media.SIZE,
                MediaStore.Video.Media.DURATION,
            )
            val subtitles = findMediaStoreSubtitles(ctx, relativePath)
            return try {
                val out = mutableListOf<VideoItem>()
                ctx.contentResolver.query(
                    MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                    projection,
                    "${MediaStore.Video.Media.RELATIVE_PATH} = ?",
                    arrayOf(relativePath),
                    null
                )?.use { c ->
                    val idIdx = c.getColumnIndex(MediaStore.Video.Media._ID)
                    val nameIdx = c.getColumnIndex(MediaStore.Video.Media.DISPLAY_NAME)
                    val mimeIdx = c.getColumnIndex(MediaStore.Video.Media.MIME_TYPE)
                    val sizeIdx = c.getColumnIndex(MediaStore.Video.Media.SIZE)
                    val durIdx = c.getColumnIndex(MediaStore.Video.Media.DURATION)
                    if (idIdx < 0 || nameIdx < 0) return VideoListResult.AccessLost

                    while (c.moveToNext()) {
                        val id = c.getLong(idIdx)
                        val name = c.getString(nameIdx) ?: continue
                        val mime = if (mimeIdx >= 0) c.getString(mimeIdx) else null
                        if (mime?.startsWith("audio/") == true) continue
                        if (mime?.startsWith("video/") != true && !isPlayableVideo(name)) continue
                        val size = if (sizeIdx >= 0 && !c.isNull(sizeIdx)) c.getLong(sizeIdx) else 0L
                        val duration = if (durIdx >= 0 && !c.isNull(durIdx)) {
                            c.getLong(durIdx).coerceAtLeast(0L)
                        } else {
                            0L
                        }
                        val sub = subtitles[fileStemKey(name)]
                        out += VideoItem(
                            uri = ContentUris.withAppendedId(
                                MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                                id
                            ),
                            displayName = name,
                            sizeBytes = size,
                            durationMs = duration,
                            subtitleUri = sub?.first,
                            subtitleMimeType = sub?.second
                        )
                    }
                } ?: return VideoListResult.AccessLost
                VideoListResult.Success(out.sortedWith(VideoNameComparator))
            } catch (_: SecurityException) {
                VideoListResult.AccessLost
            }
        }
    }
}

data class VideoItem(
    val uri: Uri,
    val displayName: String,
    val sizeBytes: Long,
    val durationMs: Long = 0L,
    val subtitleUri: Uri? = null,
    val subtitleMimeType: String? = null,
)

private fun findMediaStoreSubtitles(ctx: Context, relativePath: String): Map<String, Pair<Uri, String>> {
    val out = hashMapOf<String, Pair<Uri, String>>()
    runCatching {
        val filesUri = MediaStore.Files.getContentUri("external")
        val projection = arrayOf(
            MediaStore.Files.FileColumns._ID,
            MediaStore.Files.FileColumns.DISPLAY_NAME,
        )
        ctx.contentResolver.query(
            filesUri,
            projection,
            "${MediaStore.Files.FileColumns.RELATIVE_PATH} = ?",
            arrayOf(relativePath),
            null
        )?.use { c ->
            val idIdx = c.getColumnIndex(MediaStore.Files.FileColumns._ID)
            val nameIdx = c.getColumnIndex(MediaStore.Files.FileColumns.DISPLAY_NAME)
            if (idIdx < 0 || nameIdx < 0) return@use
            while (c.moveToNext()) {
                val name = c.getString(nameIdx) ?: continue
                val subMime = subtitleMimeForName(name) ?: continue
                val stem = fileStemKey(name)
                if (stem.isNotEmpty() && stem !in out) {
                    val id = c.getLong(idIdx)
                    out[stem] = ContentUris.withAppendedId(filesUri, id) to subMime
                }
            }
        }
    }
    return out
}

private fun subtitleMimeForName(name: String): String? {
    val dot = name.lastIndexOf('.')
    if (dot < 0) return null
    return when (name.substring(dot + 1).lowercase(Locale.ROOT)) {
        "srt" -> MimeTypes.APPLICATION_SUBRIP
        "vtt" -> MimeTypes.TEXT_VTT
        else -> null
    }
}

private fun fileStemKey(name: String): String =
    name.substringBeforeLast('.', name).trim().lowercase(Locale.ROOT)

private val SCANNED_MEDIA_ROOTS = setOf("download", "downloads", "movies", "documents")

fun hasVideoReadPermission(ctx: Context): Boolean {
    val full = ContextCompat.checkSelfPermission(
        ctx, Manifest.permission.READ_MEDIA_VIDEO
    ) == PackageManager.PERMISSION_GRANTED
    if (full) return true
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
        return ContextCompat.checkSelfPermission(
            ctx, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED
        ) == PackageManager.PERMISSION_GRANTED
    }
    return false
}

/**
 * Scan MediaStore for all playable folders under Downloads, Movies, and Documents
 * that contain at least one video file, including total and average durations.
 * Call on Dispatchers.IO.
 */
fun scanMediaFolders(ctx: Context): List<ScannedFolder> {
    if (!hasVideoReadPermission(ctx)) return emptyList()

    val projection = arrayOf(
        MediaStore.Video.Media.RELATIVE_PATH,
        MediaStore.Video.Media.BUCKET_DISPLAY_NAME,
        MediaStore.Video.Media.DISPLAY_NAME,
        MediaStore.Video.Media.MIME_TYPE,
        MediaStore.Video.Media.DURATION,
    )

    val counts = linkedMapOf<String, Int>()
    val durations = hashMapOf<String, Long>()
    val names = hashMapOf<String, String>()

    runCatching {
        ctx.contentResolver.query(
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
            projection,
            null,
            null,
            null
        )?.use { c ->
            val relIdx = c.getColumnIndex(MediaStore.Video.Media.RELATIVE_PATH)
            val bucketIdx = c.getColumnIndex(MediaStore.Video.Media.BUCKET_DISPLAY_NAME)
            val nameIdx = c.getColumnIndex(MediaStore.Video.Media.DISPLAY_NAME)
            val mimeIdx = c.getColumnIndex(MediaStore.Video.Media.MIME_TYPE)
            val durIdx = c.getColumnIndex(MediaStore.Video.Media.DURATION)
            if (relIdx < 0 || nameIdx < 0) return@use

            while (c.moveToNext()) {
                val relPath = c.getString(relIdx) ?: continue
                val trimmed = relPath.trim('/')
                if (trimmed.isEmpty()) continue
                val topRoot = trimmed.substringBefore('/').lowercase(Locale.ROOT)
                if (topRoot !in SCANNED_MEDIA_ROOTS) continue

                val fileName = c.getString(nameIdx) ?: continue
                val mime = if (mimeIdx >= 0) c.getString(mimeIdx) else null
                if (mime?.startsWith("audio/") == true) continue
                if (mime?.startsWith("video/") != true && !isPlayableVideo(fileName)) continue

                val durationMs = if (durIdx >= 0 && !c.isNull(durIdx)) {
                    c.getLong(durIdx).coerceAtLeast(0L)
                } else {
                    0L
                }

                counts[relPath] = (counts[relPath] ?: 0) + 1
                durations[relPath] = (durations[relPath] ?: 0L) + durationMs
                if (relPath !in names) {
                    val bucket = if (bucketIdx >= 0) c.getString(bucketIdx) else null
                    val leaf = trimmed.substringAfterLast('/')
                    names[relPath] = leaf.ifBlank { bucket?.takeIf { it.isNotBlank() } ?: "Folder" }
                }
            }
        }
    }

    return counts.map { (relPath, count) ->
        ScannedFolder(
            relativePath = relPath,
            displayName = names[relPath] ?: "Folder",
            videoCount = count,
            totalDurationMs = durations[relPath] ?: 0L
        )
    }.sortedWith { a, b -> compareNatural(a.relativePath, b.relativePath) }
}

private class MutableChartNode(
    val id: String,
    val name: String,
    var directFolder: ScannedFolder? = null,
    val children: LinkedHashMap<String, MutableChartNode> = linkedMapOf(),
) {
    fun subtreeVideoCount(): Int =
        (directFolder?.videoCount ?: 0) + children.values.sumOf { it.subtreeVideoCount() }

    fun subtreeDurationMs(): Long =
        (directFolder?.totalDurationMs ?: 0L) + children.values.sumOf { it.subtreeDurationMs() }
}

/**
 * Build a flattened organizational flow chart hierarchy rooted at Downloads,
 * Movies, and Documents. Playable folder nodes show their own video count and
 * total/average duration; group-only parent folders roll up their subtree.
 */
fun buildFolderOrgChart(folders: List<ScannedFolder>): List<FolderChartNode> {
    if (folders.isEmpty()) return emptyList()

    val root = MutableChartNode(id = "", name = "Media")
    for (folder in folders) {
        val segments = folder.relativePath.trim('/').split('/').filter { it.isNotBlank() }
        if (segments.isEmpty()) continue
        var current = root
        val pathBuilder = StringBuilder()
        segments.forEachIndexed { idx, rawSeg ->
            val key = if (idx == 0 && rawSeg.lowercase(Locale.ROOT) in setOf("download", "downloads")) {
                "download"
            } else {
                rawSeg.lowercase(Locale.ROOT)
            }
            val label = if (idx == 0) {
                when (key) {
                    "download" -> "Downloads"
                    "movies" -> "Movies"
                    "documents" -> "Documents"
                    else -> rawSeg
                }
            } else {
                rawSeg
            }
            if (pathBuilder.isNotEmpty()) pathBuilder.append('/')
            pathBuilder.append(key)
            val nodeId = pathBuilder.toString()
            current = current.children.getOrPut(key) { MutableChartNode(id = nodeId, name = label) }
        }
        current.directFolder = folder
    }

    val flattened = mutableListOf<FolderChartNode>()
    fun walk(parent: MutableChartNode, depth: Int, ancestors: List<Boolean>) {
        val sorted = parent.children.values.sortedWith { a, b -> compareNatural(a.name, b.name) }
        sorted.forEachIndexed { index, child ->
            val isLast = index == sorted.lastIndex
            val direct = child.directFolder
            val count = direct?.videoCount ?: child.subtreeVideoCount()
            val totalDur = direct?.totalDurationMs ?: child.subtreeDurationMs()
            flattened += FolderChartNode(
                id = child.id,
                parentId = parent.id.takeIf { it.isNotEmpty() },
                name = child.name,
                depth = depth,
                directFolder = direct,
                videoCount = count,
                totalDurationMs = totalDur,
                isLastChild = isLast,
                hasChildren = child.children.isNotEmpty(),
                ancestorHasNextSibling = ancestors
            )
            if (child.children.isNotEmpty()) {
                walk(child, depth + 1, ancestors + !isLast)
            }
        }
    }
    walk(root, depth = 0, ancestors = emptyList())
    return flattened
}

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
