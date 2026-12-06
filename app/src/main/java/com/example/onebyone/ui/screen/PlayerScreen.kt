package com.example.onebyone.ui.screen

import android.app.Activity
import android.net.Uri
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.example.onebyone.data.PrefsStore
import com.example.onebyone.data.ResumeStore
import com.example.onebyone.ui.AppIcons
import com.example.onebyone.ui.LocalMediaController
import kotlinx.coroutines.delay
import java.util.Locale

/**
 * Edge-to-edge fullscreen video player.
 *
 * Resume behavior:
 *   - On entry or item transition, look up the saved position for the video.
 *     If > 5 seconds in, hold playback and show a "Resume from MM:SS / Start over"
 *     prompt.
 *   - Persist position on pause, app stop (ON_STOP), back navigation, or dispose,
 *     and clear it on natural completion (end of video or auto-advance).
 */
@OptIn(UnstableApi::class)
@Composable
fun PlayerScreen(
    onBack: () -> Unit,
    folderTreeUri: Uri?,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val controller = LocalMediaController.current
    val resumeStore = remember(context) { ResumeStore(context) }
    val prefsStore = remember(context) { PrefsStore(context) }

    var isPlaying by remember { mutableStateOf(controller?.isPlaying == true) }
    var keepScreenOn by remember { mutableStateOf(controller.shouldKeepScreenOn()) }
    var positionMs by remember { mutableLongStateOf(controller?.currentPosition?.coerceAtLeast(0L) ?: 0L) }
    var durationMs by remember { mutableLongStateOf(controller?.duration?.coerceAtLeast(0L) ?: 0L) }
    var currentVideoUri by remember { mutableStateOf(controller?.currentMediaItem?.localConfiguration?.uri) }

    // Non-zero while waiting for the user to answer the Resume / Start over prompt.
    var pendingResumeMs by remember {
        val initialUri = controller?.currentMediaItem?.localConfiguration?.uri
        val saved = if (initialUri != null && folderTreeUri != null) {
            resumeStore.savedPositionMs(folderTreeUri, initialUri)
        } else {
            0L
        }
        mutableLongStateOf(if (saved > ResumeStore.RESUME_THRESHOLD_MS) saved else 0L)
    }
    val showResumePrompt = pendingResumeMs > ResumeStore.RESUME_THRESHOLD_MS

    // Sync custom overlays with Media3's built-in controller visibility.
    var controllerVisible by remember { mutableStateOf(false) }

    // Show the top MM:SS / MM:SS readout and bottom-left quick-pause button on
    // playback start, then hide them 7 seconds after the video starts playing
    // (the time readout reappears on pause).
    var showAutoHideOverlays by remember { mutableStateOf(true) }
    LaunchedEffect(isPlaying, currentVideoUri) {
        if (isPlaying) {
            showAutoHideOverlays = true
            delay(OVERLAY_AUTO_HIDE_MS)
            showAutoHideOverlays = false
        } else {
            showAutoHideOverlays = true
        }
    }

    // Show the bottom-right fill-screen toggle on start/pause (and after tapping it),
    // then hide it 7 seconds after playback starts.
    var showFillToggle by remember { mutableStateOf(true) }
    var fillToggleInteractionTick by remember { mutableIntStateOf(0) }
    LaunchedEffect(isPlaying, currentVideoUri, fillToggleInteractionTick) {
        if (isPlaying) {
            showFillToggle = true
            delay(OVERLAY_AUTO_HIDE_MS)
            showFillToggle = false
        } else {
            showFillToggle = true
        }
    }

    // Fill-screen toggle (FIT = letterbox, ZOOM = crop-to-fill). Persisted via PrefsStore.
    var fillScreen by remember { mutableStateOf(prefsStore.fillScreen) }
    var playerView by remember { mutableStateOf<PlayerView?>(null) }

    LaunchedEffect(fillScreen, playerView) {
        playerView?.resizeMode = if (fillScreen) {
            AspectRatioFrameLayout.RESIZE_MODE_ZOOM
        } else {
            AspectRatioFrameLayout.RESIZE_MODE_FIT
        }
        prefsStore.fillScreen = fillScreen
    }

    // If a saved position turns out to be at the very end once duration loads,
    // clear it and start playing cleanly from 0:00.
    LaunchedEffect(durationMs, pendingResumeMs) {
        if (pendingResumeMs > 0L && durationMs > 0L && pendingResumeMs >= durationMs - ResumeStore.END_MARGIN_MS) {
            val uri = currentVideoUri
            if (uri != null && folderTreeUri != null) {
                resumeStore.clearPosition(folderTreeUri, uri)
            }
            pendingResumeMs = 0L
            controller?.seekTo(0L)
            controller?.play()
        }
    }

    // Persist or clear the current item's resume position cleanly.
    val saveCurrentPosition: () -> Unit = remember(controller, folderTreeUri, resumeStore) {
        {
            val c = controller
            val tree = folderTreeUri
            val item = c?.currentMediaItem?.localConfiguration?.uri
            if (c != null && tree != null && item != null && c.playbackState != Player.STATE_IDLE) {
                // Don't overwrite the saved point while the resume prompt is still unanswered.
                if (pendingResumeMs <= 0L) {
                    val pos = c.currentPosition.coerceAtLeast(0L)
                    val dur = c.duration.coerceAtLeast(0L)
                    val finished = c.playbackState == Player.STATE_ENDED ||
                        (dur > 0L && pos >= dur - ResumeStore.END_MARGIN_MS)
                    if (finished || pos <= ResumeStore.RESUME_THRESHOLD_MS) {
                        resumeStore.clearPosition(tree, item)
                    } else {
                        resumeStore.savePositionMs(tree, item, pos)
                    }
                    positionMs = pos
                    if (dur > 0L) durationMs = dur
                }
            }
        }
    }

    // Hide system bars and extend into display cutout; restore bars on dispose
    // without breaking MainActivity's enableEdgeToEdge().
    DisposableEffect(context) {
        val window = (context as? Activity)?.window ?: return@DisposableEffect onDispose {}
        val prevCutoutMode = window.attributes.layoutInDisplayCutoutMode
        window.attributes = window.attributes.apply {
            layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        }
        val insetsController = WindowInsetsControllerCompat(window, window.decorView)
        insetsController.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        insetsController.hide(WindowInsetsCompat.Type.systemBars())
        onDispose {
            saveCurrentPosition()
            controller?.pause()
            insetsController.show(WindowInsetsCompat.Type.systemBars())
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode = prevCutoutMode
            }
        }
    }

    // Keep the screen awake while playback is active; restore normal device screen
    // timeout when paused, ended, or leaving the player.
    DisposableEffect(context, keepScreenOn) {
        val window = (context as? Activity)?.window
        if (keepScreenOn) {
            window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        onDispose {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    // Save progress if the user backgrounds the app (Home / recents).
    DisposableEffect(lifecycleOwner, saveCurrentPosition) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                saveCurrentPosition()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Mirror player state into Compose and handle resume transitions.
    DisposableEffect(controller, folderTreeUri, saveCurrentPosition) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
                keepScreenOn = controller.shouldKeepScreenOn()
                if (!playing) saveCurrentPosition()
            }

            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                keepScreenOn = controller.shouldKeepScreenOn()
            }

            override fun onPositionDiscontinuity(
                oldPosition: Player.PositionInfo,
                newPosition: Player.PositionInfo,
                reason: Int
            ) {
                positionMs = newPosition.positionMs.coerceAtLeast(0L)
                controller?.duration?.takeIf { it > 0L }?.let { durationMs = it }
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                val previousUri = currentVideoUri
                // Auto-advance means the previous video finished naturally — clear its resume point.
                if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO &&
                    previousUri != null &&
                    folderTreeUri != null
                ) {
                    resumeStore.clearPosition(folderTreeUri, previousUri)
                }

                val newUri = mediaItem?.localConfiguration?.uri
                currentVideoUri = newUri
                positionMs = controller?.currentPosition?.coerceAtLeast(0L) ?: 0L
                durationMs = controller?.duration?.coerceAtLeast(0L) ?: 0L

                val saved = if (newUri != null && folderTreeUri != null) {
                    resumeStore.savedPositionMs(folderTreeUri, newUri)
                } else {
                    0L
                }
                if (saved > ResumeStore.RESUME_THRESHOLD_MS) {
                    pendingResumeMs = saved
                    controller?.pause()
                } else {
                    pendingResumeMs = 0L
                }
            }

            override fun onPlaybackStateChanged(state: Int) {
                keepScreenOn = controller.shouldKeepScreenOn()
                when (state) {
                    Player.STATE_READY -> {
                        controller?.let { c ->
                            positionMs = c.currentPosition.coerceAtLeast(0L)
                            durationMs = c.duration.coerceAtLeast(0L)
                        }
                    }
                    Player.STATE_ENDED -> {
                        val item = controller?.currentMediaItem?.localConfiguration?.uri
                        if (item != null && folderTreeUri != null) {
                            resumeStore.clearPosition(folderTreeUri, item)
                        }
                    }
                    Player.STATE_IDLE, Player.STATE_BUFFERING -> Unit
                }
            }
        }
        controller?.addListener(listener)
        isPlaying = controller?.isPlaying == true
        keepScreenOn = controller.shouldKeepScreenOn()
        onDispose {
            saveCurrentPosition()
            controller?.removeListener(listener)
        }
    }

    // Periodic UI tick for MM:SS while playing.
    LaunchedEffect(isPlaying, currentVideoUri) {
        while (isPlaying) {
            controller?.let { c ->
                positionMs = c.currentPosition.coerceAtLeast(0L)
                if (durationMs <= 0L) durationMs = c.duration.coerceAtLeast(0L)
            }
            delay(500)
        }
    }

    BackHandler(enabled = true) {
        saveCurrentPosition()
        onBack()
    }

    Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                PlayerView(ctx).apply {
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                    resizeMode = if (fillScreen) {
                        AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                    } else {
                        AspectRatioFrameLayout.RESIZE_MODE_FIT
                    }
                    setShowSubtitleButton(false)
                    setControllerVisibilityListener(
                        PlayerView.ControllerVisibilityListener { visibility ->
                            controllerVisible = (visibility == View.VISIBLE)
                        }
                    )
                    controllerVisible = isControllerFullyVisible
                    playerView = this
                }
            },
            update = { view ->
                view.player = controller
                view.useController = !showResumePrompt
            }
        )

        // Top MM:SS / MM:SS readout — hides 7 seconds after playback starts.
        if (showAutoHideOverlays || showResumePrompt) {
            Text(
                text = "${formatMs(positionMs)} / ${formatMs(durationMs)}",
                color = Color.White,
                fontFamily = FontFamily.Monospace,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 20.dp)
                    .background(Color.Black.copy(alpha = 0.65f))
                    .padding(horizontal = 10.dp, vertical = 6.dp)
            )
        }

        // Resume prompt — holds playback until the user chooses Resume or Start over.
        if (showResumePrompt) {
            Column(
                modifier = Modifier
                    .align(Alignment.Center)
                    .background(Color.Black.copy(alpha = 0.85f))
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text(
                    text = "Resume from ${formatMs(pendingResumeMs)}?",
                    color = Color.White,
                    style = MaterialTheme.typography.titleMedium
                )
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Button(
                        onClick = {
                            val target = pendingResumeMs
                            pendingResumeMs = 0L
                            controller?.seekTo(target)
                            controller?.play()
                        }
                    ) { Text("Resume") }
                    OutlinedButton(
                        onClick = {
                            val uri = currentVideoUri
                            if (uri != null && folderTreeUri != null) {
                                resumeStore.clearPosition(folderTreeUri, uri)
                            }
                            pendingResumeMs = 0L
                            controller?.seekTo(0L)
                            controller?.play()
                        },
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White)
                    ) { Text("Start over") }
                }
            }
        }

        // Bottom-left quick pause button — hides 7 seconds after playback starts
        // (and stays hidden while Media3 controls are visible so it never overlaps the seek bar).
        if (isPlaying && showAutoHideOverlays && !controllerVisible && !showResumePrompt) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = 24.dp, bottom = 32.dp)
                    .size(56.dp)
                    .background(Color.Black.copy(alpha = 0.55f))
                    .clickable {
                        controller?.let { c ->
                            positionMs = c.currentPosition.coerceAtLeast(0L)
                            c.pause()
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = AppIcons.Pause,
                    contentDescription = "Pause at ${formatMs(positionMs)}",
                    tint = Color.White,
                    modifier = Modifier.size(32.dp)
                )
            }
        }

        // Bottom-right enlarge / fit toggle button — hides 7 seconds after playback starts;
        // reappears on pause or while Media3 controls are visible (lifted above the seek bar).
        if (!showResumePrompt && (showFillToggle || controllerVisible)) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(
                        end = 24.dp,
                        bottom = if (controllerVisible) 104.dp else 32.dp
                    )
                    .size(56.dp)
                    .background(Color.Black.copy(alpha = 0.55f))
                    .clickable {
                        fillScreen = !fillScreen
                        fillToggleInteractionTick++
                    },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (fillScreen) AppIcons.FitScreen else AppIcons.CropFill,
                    contentDescription = if (fillScreen) "Switch to fit (letterbox)" else "Switch to fill (crop)",
                    tint = Color.White,
                    modifier = Modifier.size(30.dp)
                )
            }
        }
    }
}

private const val OVERLAY_AUTO_HIDE_MS = 7_000L

private fun Player?.shouldKeepScreenOn(): Boolean {
    if (this == null) return false
    return isPlaying || (playWhenReady && playbackState == Player.STATE_BUFFERING)
}

/** Format milliseconds as M:SS (or H:MM:SS if over an hour). */
fun formatMs(ms: Long): String {
    if (ms <= 0L) return "0:00"
    val totalSec = ms / 1000
    val h = totalSec / 3600
    val m = (totalSec % 3600) / 60
    val s = totalSec % 60
    return if (h > 0) {
        String.format(Locale.US, "%d:%02d:%02d", h, m, s)
    } else {
        String.format(Locale.US, "%d:%02d", m, s)
    }
}
