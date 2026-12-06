package com.example.onebyone.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.edit
import androidx.media3.common.Player

enum class VideoSortOrder(val label: String) {
    NAME("Name"),
    DURATION("Duration"),
    SIZE("Size"),
    UNWATCHED("Unwatched"),
}

/**
 * Tiny SharedPreferences wrapper that remembers the selected playback folder
 * (either a SAF tree URI or a scanned MediaStore folder) across app restarts.
 */
class PrefsStore(ctx: Context) {

    private val sp = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun savedFolderName(): String? = sp.getString(KEY_FOLDER_NAME, null)

    fun savedSource(): PlaybackSource? {
        val type = sp.getString(KEY_SOURCE_TYPE, null)
        if (type == TYPE_MEDIA) {
            val relPath = sp.getString(KEY_MEDIA_REL_PATH, null) ?: return null
            val name = savedFolderName() ?: relPath.trimEnd('/').substringAfterLast('/').ifBlank { "Folder" }
            return PlaybackSource.MediaFolder(relPath, name)
        }
        val uriStr = sp.getString(KEY_TREE_URI, null) ?: return null
        return PlaybackSource.SafTree(Uri.parse(uriStr))
    }

    fun saveSafFolder(ctx: Context, treeUri: Uri, displayName: String) {
        val oldUri = sp.getString(KEY_TREE_URI, null)?.let(Uri::parse)
        runCatching {
            ctx.contentResolver.takePersistableUriPermission(
                treeUri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        }
        if (oldUri != null && oldUri != treeUri) {
            releaseSafGrant(ctx, oldUri)
        }
        sp.edit {
            putString(KEY_SOURCE_TYPE, TYPE_SAF)
            putString(KEY_TREE_URI, treeUri.toString())
            putString(KEY_FOLDER_NAME, displayName)
            remove(KEY_MEDIA_REL_PATH)
        }
    }

    fun saveMediaFolder(ctx: Context, relativePath: String, displayName: String) {
        sp.getString(KEY_TREE_URI, null)?.let(Uri::parse)?.let { oldUri ->
            releaseSafGrant(ctx, oldUri)
        }
        sp.edit {
            putString(KEY_SOURCE_TYPE, TYPE_MEDIA)
            putString(KEY_MEDIA_REL_PATH, relativePath)
            putString(KEY_FOLDER_NAME, displayName)
            remove(KEY_TREE_URI)
        }
    }

    fun clearFolder(ctx: Context) {
        sp.getString(KEY_TREE_URI, null)?.let(Uri::parse)?.let { oldUri ->
            releaseSafGrant(ctx, oldUri)
        }
        sp.edit {
            remove(KEY_SOURCE_TYPE)
            remove(KEY_TREE_URI)
            remove(KEY_MEDIA_REL_PATH)
            remove(KEY_FOLDER_NAME)
        }
    }

    private fun releaseSafGrant(ctx: Context, uri: Uri) {
        runCatching {
            ctx.contentResolver.releasePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        }
    }

    /** True if the player should crop-to-fill the panel instead of letterbox. */
    var fillScreen: Boolean
        get() = sp.getBoolean(KEY_FILL_SCREEN, false)
        set(value) { sp.edit { putBoolean(KEY_FILL_SCREEN, value) } }

    var playbackSpeed: Float
        get() = sp.getFloat(KEY_PLAYBACK_SPEED, 1.0f).coerceIn(0.5f, 2.0f)
        set(value) { sp.edit { putFloat(KEY_PLAYBACK_SPEED, value.coerceIn(0.5f, 2.0f)) } }

    var repeatMode: Int
        get() = when (sp.getInt(KEY_REPEAT_MODE, Player.REPEAT_MODE_OFF)) {
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ONE -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
        set(value) { sp.edit { putInt(KEY_REPEAT_MODE, value) } }

    var shuffleEnabled: Boolean
        get() = sp.getBoolean(KEY_SHUFFLE_ENABLED, false)
        set(value) { sp.edit { putBoolean(KEY_SHUFFLE_ENABLED, value) } }

    var sortOrder: VideoSortOrder
        get() = sp.getString(KEY_SORT_ORDER, null)?.let { name ->
            VideoSortOrder.entries.firstOrNull { it.name == name }
        } ?: VideoSortOrder.NAME
        set(value) { sp.edit { putString(KEY_SORT_ORDER, value.name) } }

    private companion object {
        const val PREFS_NAME = "onebyone_prefs"
        const val KEY_SOURCE_TYPE = "source_type"
        const val TYPE_SAF = "saf"
        const val TYPE_MEDIA = "media"
        const val KEY_TREE_URI = "tree_uri"
        const val KEY_MEDIA_REL_PATH = "media_relative_path"
        const val KEY_FOLDER_NAME = "folder_name"
        const val KEY_FILL_SCREEN = "fill_screen"
        const val KEY_PLAYBACK_SPEED = "playback_speed"
        const val KEY_REPEAT_MODE = "repeat_mode"
        const val KEY_SHUFFLE_ENABLED = "shuffle_enabled"
        const val KEY_SORT_ORDER = "sort_order"
    }
}
