package com.example.onebyone.data

import android.content.Context
import android.net.Uri
import androidx.core.content.edit

data class VideoProgress(
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val watched: Boolean = false,
)

/**
 * Persists playback progress, watched state, cached duration, and last-played
 * video per (folder key, video URI).
 */
class ResumeStore(ctx: Context) {

    private val sp = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    /** Read the saved position in ms for a (folder, video) pair, or 0 if none. */
    fun savedPositionMs(folderTree: Uri, video: Uri): Long =
        sp.getLong(key(folderTree, video), 0L)

    /** Persist the playback position. Call this on pause / stop / back. */
    fun savePositionMs(folderTree: Uri, video: Uri, positionMs: Long) {
        if (positionMs <= 0L) return
        sp.edit {
            putLong(key(folderTree, video), positionMs)
            remove(watchedKey(folderTree, video))
        }
    }

    /** Wipe a single video's resume point (e.g. on "Start over" or completion). */
    fun clearPosition(folderTree: Uri, video: Uri) {
        sp.edit { remove(key(folderTree, video)) }
    }

    fun isWatched(folderTree: Uri, video: Uri): Boolean =
        sp.getBoolean(watchedKey(folderTree, video), false)

    /** Mark a video as watched and clear any stale mid-video resume point. */
    fun markWatched(folderTree: Uri, video: Uri) {
        sp.edit {
            remove(key(folderTree, video))
            putBoolean(watchedKey(folderTree, video), true)
        }
    }

    fun clearWatched(folderTree: Uri, video: Uri) {
        sp.edit { remove(watchedKey(folderTree, video)) }
    }

    fun savedDurationMs(folderTree: Uri, video: Uri): Long =
        sp.getLong(durationKey(folderTree, video), 0L)

    fun saveDurationMs(folderTree: Uri, video: Uri, durationMs: Long) {
        if (durationMs <= 0L) return
        sp.edit { putLong(durationKey(folderTree, video), durationMs) }
    }

    fun lastPlayedUri(folderTree: Uri): Uri? =
        sp.getString(lastPlayedKey(folderTree), null)?.let(Uri::parse)

    fun saveLastPlayedUri(folderTree: Uri, video: Uri) {
        sp.edit { putString(lastPlayedKey(folderTree), video.toString()) }
    }

    fun progressFor(folderTree: Uri, video: Uri, fallbackDurationMs: Long = 0L): VideoProgress {
        val pos = savedPositionMs(folderTree, video)
        val dur = fallbackDurationMs.takeIf { it > 0L } ?: savedDurationMs(folderTree, video)
        val watched = isWatched(folderTree, video)
        return VideoProgress(positionMs = pos, durationMs = dur, watched = watched)
    }

    private fun key(folderTree: Uri, video: Uri): String =
        folderTree.toString() + "|" + video.toString()

    private fun watchedKey(folderTree: Uri, video: Uri): String =
        "watched|" + key(folderTree, video)

    private fun durationKey(folderTree: Uri, video: Uri): String =
        "dur|" + key(folderTree, video)

    private fun lastPlayedKey(folderTree: Uri): String =
        "last|" + folderTree.toString()

    companion object {
        const val RESUME_THRESHOLD_MS = 5_000L
        const val END_MARGIN_MS = 2_000L
        private const val PREFS_NAME = "onebyone_resume"
    }
}
