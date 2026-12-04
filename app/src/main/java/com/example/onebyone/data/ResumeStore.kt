package com.example.onebyone.data

import android.content.Context
import android.net.Uri
import androidx.core.content.edit

/**
 * Persists the last playback position per (folder tree URI, video URI).
 * Keyed by a stable combination so that re-opening a previously watched
 * video resumes where the user left off.
 */
class ResumeStore(ctx: Context) {

    private val sp = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    /** Read the saved position in ms for a (folder, video) pair, or 0 if none. */
    fun savedPositionMs(folderTree: Uri, video: Uri): Long =
        sp.getLong(key(folderTree, video), 0L)

    /** Persist the playback position. Call this on pause / stop / back. */
    fun savePositionMs(folderTree: Uri, video: Uri, positionMs: Long) {
        if (positionMs <= 0L) return
        sp.edit { putLong(key(folderTree, video), positionMs) }
    }

    /** Wipe a single video's resume point (e.g. on "Start over" or completion). */
    fun clearPosition(folderTree: Uri, video: Uri) {
        sp.edit { remove(key(folderTree, video)) }
    }

    private fun key(folderTree: Uri, video: Uri): String =
        folderTree.toString() + "|" + video.toString()

    companion object {
        const val RESUME_THRESHOLD_MS = 5_000L
        const val END_MARGIN_MS = 2_000L
        private const val PREFS_NAME = "onebyone_resume"
    }
}
