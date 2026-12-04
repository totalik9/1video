package com.example.onebyone.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.edit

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

    private companion object {
        const val PREFS_NAME = "onebyone_prefs"
        const val KEY_SOURCE_TYPE = "source_type"
        const val TYPE_SAF = "saf"
        const val TYPE_MEDIA = "media"
        const val KEY_TREE_URI = "tree_uri"
        const val KEY_MEDIA_REL_PATH = "media_relative_path"
        const val KEY_FOLDER_NAME = "folder_name"
        const val KEY_FILL_SCREEN = "fill_screen"
    }
}
