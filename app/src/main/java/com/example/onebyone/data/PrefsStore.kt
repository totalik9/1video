package com.example.onebyone.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.edit

/**
 * Tiny SharedPreferences wrapper that remembers the SAF tree URI the user picked
 * across app restarts. We also remember the folder's display name so the UI can
 * show "Folder: Downloads" instead of an opaque URI path segment.
 */
class PrefsStore(ctx: Context) {

    private val sp = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun savedTreeUri(): Uri? = sp.getString(KEY_TREE_URI, null)?.let(Uri::parse)

    fun savedFolderName(): String? = sp.getString(KEY_FOLDER_NAME, null)

    fun saveFolder(ctx: Context, treeUri: Uri, displayName: String) {
        val oldUri = savedTreeUri()
        // Persist read access across reboots so the user only sees the SAF
        // "Use this folder" dialog ONCE.
        runCatching {
            ctx.contentResolver.takePersistableUriPermission(
                treeUri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        }
        if (oldUri != null && oldUri != treeUri) {
            runCatching {
                ctx.contentResolver.releasePersistableUriPermission(
                    oldUri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
        }
        sp.edit {
            putString(KEY_TREE_URI, treeUri.toString())
            putString(KEY_FOLDER_NAME, displayName)
        }
    }

    fun clearFolder(ctx: Context) {
        savedTreeUri()?.let { oldUri ->
            runCatching {
                ctx.contentResolver.releasePersistableUriPermission(
                    oldUri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
        }
        sp.edit {
            remove(KEY_TREE_URI)
            remove(KEY_FOLDER_NAME)
        }
    }

    /** True if the player should crop-to-fill the panel instead of letterbox. */
    var fillScreen: Boolean
        get() = sp.getBoolean(KEY_FILL_SCREEN, false)
        set(value) { sp.edit { putBoolean(KEY_FILL_SCREEN, value) } }

    private companion object {
        const val PREFS_NAME = "onebyone_prefs"
        const val KEY_TREE_URI = "tree_uri"
        const val KEY_FOLDER_NAME = "folder_name"
        const val KEY_FILL_SCREEN = "fill_screen"
    }
}
