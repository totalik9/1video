package com.example.onebyone.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.example.onebyone.data.PlaybackSource
import com.example.onebyone.data.PrefsStore
import com.example.onebyone.data.VideoItem
import com.example.onebyone.ui.screen.PlayerScreen
import com.example.onebyone.ui.screen.PickerScreen
import kotlinx.coroutines.launch

object Routes {
    const val PICKER = "picker"
    const val PLAYER = "player"
}

@Composable
fun AppRoot() {
    val nav = rememberNavController()
    val context = LocalContext.current
    val controller = LocalMediaController.current
    val scope = rememberCoroutineScope()
    val prefs = remember { PrefsStore(context) }

    // Source is null until the user picks a folder for the first time.
    var source by remember { mutableStateOf<PlaybackSource?>(null) }
    var items by remember { mutableStateOf(emptyList<VideoItem>()) }

    // On first composition, restore the persisted tree URI (if any) so the user
    // doesn't have to re-pick every launch.
    LaunchedEffect(Unit) {
        prefs.savedTreeUri()?.let { uri ->
            source = PlaybackSource(uri)
        }
    }

    // Re-list whenever the source or the picker route changes.
    LaunchedEffect(source, nav.currentBackStackEntry?.destination?.route) {
        items = source?.listVideos(context).orEmpty()
    }

    // One-time runtime permission for POST_NOTIFICATIONS on Android 13+ so the
    // media playback notification actually appears. The system dialog is
    // shown once; the user can also be sent to settings if they deny.
    val notifPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { /* result ignored — playback still works without it, just no notification */ }
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context, Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    NavHost(navController = nav, startDestination = Routes.PICKER) {
        composable(Routes.PICKER) {
            PickerScreen(
                items = items,
                currentSource = source,
                savedFolderName = prefs.savedFolderName(),
                onPickFolder = { treeUri ->
                    val newSource = PlaybackSource(treeUri)
                    val name = newSource.displayName(context)
                    prefs.saveFolder(context, treeUri, name)
                    source = newSource
                },
                onChangeFolder = {
                    prefs.clearFolder(context)
                    source = null
                },
                onPlayIndex = { index ->
                    scope.launch {
                        controller?.let { c ->
                            c.setMediaItems(items.map { androidx.media3.common.MediaItem.fromUri(it.uri) })
                            c.seekTo(index, 0L)
                            c.prepare()
                            c.play()
                        }
                        nav.navigate(Routes.PLAYER)
                    }
                },
                onPlayAll = {
                    scope.launch {
                        controller?.let { c ->
                            c.setMediaItems(items.map { androidx.media3.common.MediaItem.fromUri(it.uri) })
                            c.prepare()
                            c.play()
                            nav.navigate(Routes.PLAYER)
                        }
                    }
                }
            )
        }

        composable(Routes.PLAYER) {
            // Lock to landscape while the player is visible so the video gets the
            // full panel and isn't letterboxed into a portrait window.
            val activity = (context as? android.app.Activity)
            DisposableEffect(Unit) {
                val prev = activity?.requestedOrientation
                activity?.requestedOrientation =
                    android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                onDispose {
                    // Restore portrait explicitly. UNSPECIFIED alone leaves the
                    // device in the last physical rotation, which (if the user
                    // has auto-rotate disabled) keeps the picker in landscape.
                    activity?.requestedOrientation =
                        android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                    // Drop the cached "previous" so a subsequent back-navigation
                    // doesn't accidentally flip back to a stale value.
                    @Suppress("UNUSED_VARIABLE") val _ignore = prev
                }
            }
            PlayerScreen(
                onBack = { nav.popBackStack() },
                folderTreeUri = source?.treeUri
            )
        }
    }
}
