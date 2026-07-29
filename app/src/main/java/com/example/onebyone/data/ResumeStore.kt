package com.example.onebyone.data

import android.content.Context
import android.net.Uri

/**
 * Persists the last playback position per (folder tree URI, video URI).
 * Keyed by a stable combination so that re-opening a previously watched
 * video resumes where the user left off.
 *
 * The position is updated only on pause, on item end, or when the user
 * navigates back — i.e. on user-driven discontinuities, not every frame.
 */
class ResumeStore(ctx: Context) {

    private val sp = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    /** Read the saved position in ms for a (folder, video) pair, or 0 if none. */
    fun savedPositionMs(folderTree: Uri, video: Uri): Long =
        sp.getLong(key(folderTree, video), 0L)

    /** Persist the playback position. Call this on pause / back / item-end. */
    fun savePositionMs(folderTree: Uri, video: Uri, positionMs: Long) {
        if (positionMs <= 0L) return
        sp.edit().putLong(key(folderTree, video), positionMs).apply()
    }

    /** Wipe a single video's resume point (e.g. on "Start over"). */
    fun clearPosition(folderTree: Uri, video: Uri) {
        sp.edit().remove(key(folderTree, video)).apply()
    }

    private fun key(folderTree: Uri, video: Uri): String =
        folderTree.toString() + "|" + video.toString()

    private companion object {
        const val PREFS_NAME = "onebyone_resume"
    }
}
