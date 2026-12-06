package com.example.onebyone.ui

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.onebyone.data.PlaybackSource
import com.example.onebyone.data.PrefsStore
import com.example.onebyone.data.ResumeStore
import com.example.onebyone.data.ScannedFolder
import com.example.onebyone.data.ScannedFoldersStore
import com.example.onebyone.data.VideoItem
import com.example.onebyone.data.VideoListResult
import com.example.onebyone.data.VideoProgress
import com.example.onebyone.data.hasVideoReadPermission
import com.example.onebyone.data.scanMediaFolders
import com.example.onebyone.ui.screen.PickerScreen
import com.example.onebyone.ui.screen.PlayerScreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

object Routes {
    const val PICKER = "picker"
    const val PLAYER = "player"
}

@Composable
fun AppRoot(
    incomingVideoUri: Uri? = null,
    onConsumeIncomingVideo: () -> Unit = {},
    openPlayerTick: Int = 0,
) {
    val nav = rememberNavController()
    val context = LocalContext.current
    val controller = LocalMediaController.current
    val scope = rememberCoroutineScope()
    val prefs = remember(context) { PrefsStore(context) }
    val resumeStore = remember(context) { ResumeStore(context) }
    val scannedStore = remember(context) { ScannedFoldersStore(context) }

    var source by remember { mutableStateOf(prefs.savedSource()) }
    var folderName by remember { mutableStateOf(prefs.savedFolderName()) }
    var items by remember { mutableStateOf(emptyList<VideoItem>()) }
    var progressMap by remember { mutableStateOf<Map<Uri, VideoProgress>>(emptyMap()) }
    var lastPlayedUri by remember { mutableStateOf<Uri?>(null) }
    var isLoading by remember { mutableStateOf(false) }
    var permissionLost by remember { mutableStateOf(false) }
    var refreshTick by remember { mutableIntStateOf(0) }

    // Playback & list preferences persisted via PrefsStore.
    var sortOrder by remember { mutableStateOf(prefs.sortOrder) }
    var repeatMode by remember { mutableIntStateOf(prefs.repeatMode) }
    var shuffleEnabled by remember { mutableStateOf(prefs.shuffleEnabled) }

    // Folder key passed to PlayerScreen (null when playing a one-off ACTION_VIEW URI).
    var activePlayerFolderKey by remember { mutableStateOf<Uri?>(source?.storageKey) }

    // MediaStore folder scan state (Downloads, Movies, Documents), cached in filesDir.
    var showingScanView by remember { mutableStateOf(false) }
    var isScanning by remember { mutableStateOf(false) }
    var hasScanned by remember { mutableStateOf(false) }
    var scanPermissionDenied by remember { mutableStateOf(false) }
    var scannedFolders by remember { mutableStateOf(emptyList<ScannedFolder>()) }

    // Sync repeat & shuffle modes to the bound MediaController.
    LaunchedEffect(controller, repeatMode, shuffleEnabled) {
        controller?.repeatMode = repeatMode
        controller?.shuffleModeEnabled = shuffleEnabled
    }

    // Load previously cached org-chart scan data from the app folder on startup.
    LaunchedEffect(Unit) {
        val cached = withContext(Dispatchers.IO) { scannedStore.load() }
        if (cached != null && cached.folders.isNotEmpty()) {
            scannedFolders = cached.folders
            hasScanned = true
        }
    }

    val backStackEntry by nav.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route

    // Handle external "Open with 1video" (ACTION_VIEW video/*) intents.
    LaunchedEffect(controller, incomingVideoUri) {
        val c = controller ?: return@LaunchedEffect
        val uri = incomingVideoUri ?: return@LaunchedEffect
        val title = withContext(Dispatchers.IO) { resolveDisplayName(context, uri) }
        val mediaItem = MediaItem.Builder()
            .setUri(uri)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(title.substringBeforeLast('.'))
                    .build()
            )
            .build()
        activePlayerFolderKey = null
        c.repeatMode = repeatMode
        c.shuffleModeEnabled = false
        c.setPlaybackSpeed(prefs.playbackSpeed)
        c.setMediaItems(listOf(mediaItem), 0, 0L)
        c.prepare()
        c.playWhenReady = true
        onConsumeIncomingVideo()
        nav.navigate(Routes.PLAYER) { launchSingleTop = true }
    }

    // Return directly to the player when tapping the media notification or reopening
    // MainActivity while playback is already running in PlaybackService.
    LaunchedEffect(controller, openPlayerTick) {
        val c = controller ?: return@LaunchedEffect
        val shouldResumePlayer = (openPlayerTick > 0 && c.mediaItemCount > 0) ||
            (c.isPlaying && c.mediaItemCount > 0)
        if (shouldResumePlayer && incomingVideoUri == null && nav.currentDestination?.route != Routes.PLAYER) {
            nav.navigate(Routes.PLAYER) { launchSingleTop = true }
        }
    }

    fun runFolderScan() {
        scanPermissionDenied = false
        isScanning = true
        scope.launch {
            val found = withContext(Dispatchers.IO) {
                val scanned = scanMediaFolders(context)
                scannedStore.save(scanned)
                scanned
            }
            scannedFolders = found
            hasScanned = true
            isScanning = false
        }
    }

    val videoPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        if (hasVideoReadPermission(context)) {
            runFolderScan()
        } else {
            scanPermissionDenied = true
            isScanning = false
        }
    }

    fun triggerScanFolders() {
        if (source != null) showingScanView = true
        if (hasVideoReadPermission(context)) {
            runFolderScan()
        } else {
            scanPermissionDenied = false
            val perms = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                arrayOf(
                    Manifest.permission.READ_MEDIA_VIDEO,
                    Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED
                )
            } else {
                arrayOf(Manifest.permission.READ_MEDIA_VIDEO)
            }
            videoPermLauncher.launch(perms)
        }
    }

    // Re-list off the main thread whenever the folder changes, refresh is tapped,
    // or the user returns to the picker.
    LaunchedEffect(source, currentRoute, refreshTick) {
        if (currentRoute != null && currentRoute != Routes.PICKER) return@LaunchedEffect
        val currentSource = source
        if (currentSource == null) {
            items = emptyList()
            progressMap = emptyMap()
            lastPlayedUri = null
            permissionLost = false
            isLoading = false
            return@LaunchedEffect
        }
        isLoading = true
        val result = withContext(Dispatchers.IO) {
            currentSource.listVideos(context)
        }
        when (result) {
            is VideoListResult.Success -> {
                permissionLost = false
                items = result.items
                val (loadedProgress, loadedLast) = withContext(Dispatchers.IO) {
                    val map = result.items.associate { item ->
                        item.uri to resumeStore.progressFor(
                            currentSource.storageKey,
                            item.uri,
                            fallbackDurationMs = item.durationMs
                        )
                    }
                    map to resumeStore.lastPlayedUri(currentSource.storageKey)
                }
                progressMap = loadedProgress
                lastPlayedUri = loadedLast
            }
            VideoListResult.AccessLost -> {
                permissionLost = true
                items = emptyList()
                progressMap = emptyMap()
                lastPlayedUri = null
            }
        }
        isLoading = false
    }

    // One-time runtime permission for POST_NOTIFICATIONS on Android 13+ so the
    // media playback notification appears.
    val notifPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { /* playback still works without notifications */ }
    LaunchedEffect(Unit) {
        val granted = ContextCompat.checkSelfPermission(
            context, Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
        if (!granted) {
            notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    // SAF folder picker — only updates prefs/source when the user actually selects
    // a folder, so canceling preserves the existing folder.
    val pickFolderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val newSource = PlaybackSource.SafTree(uri)
                val name = withContext(Dispatchers.IO) {
                    val resolved = newSource.displayName(context)
                    prefs.saveSafFolder(context, uri, resolved)
                    resolved
                }
                folderName = name
                permissionLost = false
                showingScanView = false
                source = newSource
            }
        }
    }

    fun startPlayback(targetItem: VideoItem?, playlist: List<VideoItem>) {
        val c = controller ?: return
        val currentSource = source ?: return
        if (playlist.isEmpty()) return
        val startIndex = if (targetItem == null) {
            0
        } else {
            playlist.indexOfFirst { it.uri == targetItem.uri }.coerceAtLeast(0)
        }

        val mediaItems = playlist.map { item ->
            val builder = MediaItem.Builder()
                .setUri(item.uri)
                .setMediaMetadata(
                    MediaMetadata.Builder()
                        .setTitle(item.displayName.substringBeforeLast('.'))
                        .build()
                )
            if (item.subtitleUri != null && item.subtitleMimeType != null) {
                val subConfig = MediaItem.SubtitleConfiguration.Builder(item.subtitleUri)
                    .setMimeType(item.subtitleMimeType)
                    .setSelectionFlags(C.SELECTION_FLAG_DEFAULT)
                    .build()
                builder.setSubtitleConfigurations(listOf(subConfig))
            }
            builder.build()
        }
        val savedPos = resumeStore.savedPositionMs(currentSource.storageKey, playlist[startIndex].uri)
        activePlayerFolderKey = currentSource.storageKey
        c.repeatMode = repeatMode
        c.shuffleModeEnabled = shuffleEnabled
        c.setPlaybackSpeed(prefs.playbackSpeed)
        c.setMediaItems(mediaItems, startIndex, 0L)
        c.prepare()
        // If this video has a saved resume point, hold playback so the user sees
        // the Resume / Start over prompt without the video playing underneath it.
        c.playWhenReady = savedPos <= ResumeStore.RESUME_THRESHOLD_MS
        nav.navigate(Routes.PLAYER) { launchSingleTop = true }
    }

    NavHost(navController = nav, startDestination = Routes.PICKER) {
        composable(Routes.PICKER) {
            // Pressing Back from the folder scanner returns to the active folder if one is open.
            BackHandler(enabled = showingScanView && source != null) {
                showingScanView = false
            }

            PickerScreen(
                items = items,
                progressMap = progressMap,
                lastPlayedUri = lastPlayedUri,
                currentSource = source,
                savedFolderName = folderName,
                isLoading = isLoading,
                permissionLost = permissionLost,
                showingScanView = showingScanView,
                isScanning = isScanning,
                hasScanned = hasScanned,
                scanPermissionDenied = scanPermissionDenied,
                scannedFolders = scannedFolders,
                sortOrder = sortOrder,
                repeatMode = repeatMode,
                shuffleEnabled = shuffleEnabled,
                onSortOrderChange = { next ->
                    sortOrder = next
                    prefs.sortOrder = next
                },
                onToggleRepeat = {
                    val next = when (repeatMode) {
                        Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
                        Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
                        else -> Player.REPEAT_MODE_OFF
                    }
                    repeatMode = next
                    prefs.repeatMode = next
                },
                onToggleShuffle = {
                    val next = !shuffleEnabled
                    shuffleEnabled = next
                    prefs.shuffleEnabled = next
                },
                onOpenScanView = {
                    showingScanView = true
                    if (!hasScanned) triggerScanFolders()
                },
                onScanFolders = { triggerScanFolders() },
                onSelectScannedFolder = { folder ->
                    prefs.saveMediaFolder(context, folder.relativePath, folder.displayName)
                    folderName = folder.displayName
                    permissionLost = false
                    showingScanView = false
                    source = PlaybackSource.MediaFolder(folder.relativePath, folder.displayName)
                },
                onPickFolder = {
                    pickFolderLauncher.launch(source?.rootDocumentUri())
                },
                onChangeFolder = {
                    pickFolderLauncher.launch(source?.rootDocumentUri())
                },
                onRefresh = {
                    if (showingScanView || source == null) {
                        triggerScanFolders()
                    } else {
                        refreshTick++
                    }
                },
                onPlayVideo = { item, playlist -> startPlayback(item, playlist) },
                onPlayAll = { playlist -> startPlayback(null, playlist) }
            )
        }

        composable(Routes.PLAYER) {
            PlayerScreen(
                onBack = { nav.popBackStack() },
                folderTreeUri = activePlayerFolderKey
            )
        }
    }
}

private fun resolveDisplayName(ctx: Context, uri: Uri): String {
    runCatching {
        ctx.contentResolver.query(
            uri,
            arrayOf(OpenableColumns.DISPLAY_NAME),
            null, null, null
        )?.use { c ->
            if (c.moveToFirst()) {
                val name = c.getString(0)
                if (!name.isNullOrBlank()) return name
            }
        }
    }
    return uri.lastPathSegment?.substringAfterLast('/')?.ifBlank { "Video" } ?: "Video"
}
