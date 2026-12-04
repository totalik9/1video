package com.example.onebyone.ui

import android.Manifest
import android.app.Activity
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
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
fun AppRoot() {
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
    var resumePositions by remember { mutableStateOf<Map<Uri, Long>>(emptyMap()) }
    var isLoading by remember { mutableStateOf(false) }
    var permissionLost by remember { mutableStateOf(false) }
    var refreshTick by remember { mutableIntStateOf(0) }

    // MediaStore folder scan state (Downloads, Movies, Documents), cached in filesDir.
    var showingScanView by remember { mutableStateOf(false) }
    var isScanning by remember { mutableStateOf(false) }
    var hasScanned by remember { mutableStateOf(false) }
    var scanPermissionDenied by remember { mutableStateOf(false) }
    var scannedFolders by remember { mutableStateOf(emptyList<ScannedFolder>()) }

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
            resumePositions = emptyMap()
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
                resumePositions = withContext(Dispatchers.IO) {
                    result.items.associate { item ->
                        item.uri to resumeStore.savedPositionMs(currentSource.storageKey, item.uri)
                    }
                }
            }
            VideoListResult.AccessLost -> {
                permissionLost = true
                items = emptyList()
                resumePositions = emptyMap()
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

    fun startPlayback(startIndex: Int) {
        val c = controller ?: return
        val currentSource = source ?: return
        if (items.isEmpty() || startIndex !in items.indices) return

        val mediaItems = items.map { item ->
            MediaItem.Builder()
                .setUri(item.uri)
                .setMediaMetadata(
                    MediaMetadata.Builder()
                        .setTitle(item.displayName.substringBeforeLast('.'))
                        .build()
                )
                .build()
        }
        val savedPos = resumeStore.savedPositionMs(currentSource.storageKey, items[startIndex].uri)
        c.setMediaItems(mediaItems, startIndex, 0L)
        c.prepare()
        // If this video has a saved resume point, hold playback so the user sees
        // the Resume / Start over prompt without the video playing underneath it.
        c.playWhenReady = savedPos <= ResumeStore.RESUME_THRESHOLD_MS
        nav.navigate(Routes.PLAYER)
    }

    NavHost(navController = nav, startDestination = Routes.PICKER) {
        composable(Routes.PICKER) {
            // Pressing Back from the folder scanner returns to the active folder if one is open.
            BackHandler(enabled = showingScanView && source != null) {
                showingScanView = false
            }

            PickerScreen(
                items = items,
                resumePositions = resumePositions,
                currentSource = source,
                savedFolderName = folderName,
                isLoading = isLoading,
                permissionLost = permissionLost,
                showingScanView = showingScanView,
                isScanning = isScanning,
                hasScanned = hasScanned,
                scanPermissionDenied = scanPermissionDenied,
                scannedFolders = scannedFolders,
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
                onPlayIndex = { index -> startPlayback(index) },
                onPlayAll = { startPlayback(0) }
            )
        }

        composable(Routes.PLAYER) {
            // Lock to landscape while the player is visible so the video gets the
            // full panel and isn't letterboxed into a portrait window.
            val activity = context as? Activity
            DisposableEffect(Unit) {
                activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                onDispose {
                    activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                }
            }
            PlayerScreen(
                onBack = { nav.popBackStack() },
                folderTreeUri = source?.storageKey
            )
        }
    }
}
