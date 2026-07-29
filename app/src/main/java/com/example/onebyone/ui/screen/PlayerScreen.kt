package com.example.onebyone.ui.screen

import android.view.ViewGroup
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.CropLandscape
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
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
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.Player
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.example.onebyone.data.PlaybackSource
import com.example.onebyone.data.PrefsStore
import com.example.onebyone.data.ResumeStore
import com.example.onebyone.ui.LocalMediaController

/**
 * True edge-to-edge fullscreen video player.
 *
 * Resume behavior:
 *   - On entry, look up the saved position for the current media item. If
 *     it's > 5 seconds into the video, show a "Resume from MM:SS / Start over"
 *     prompt instead of auto-playing.
 *   - Save the position whenever the user pauses, the item ends, the user
 *     navigates back, or the screen is disposed.
 *   - We deliberately do NOT save on every tick (that would be wasteful and
 *     would also conflict with Media3's own internal state); we save on the
 *     user-driven discontinuities, which is exactly what 1by1's "Resume play
 *     remembers track and position" feature does.
 */
@Composable
fun PlayerScreen(
    onBack: () -> Unit,
    folderTreeUri: android.net.Uri?,
) {
    val context = LocalContext.current
    val controller = LocalMediaController.current
    val resumeStore = remember { ResumeStore(context) }
    val prefsStore = remember { PrefsStore(context) }

    // State mirrored from the controller for the overlay.
    var isPlaying by remember { mutableStateOf(controller?.isPlaying == true) }
    var positionMs by remember { mutableLongStateOf(0L) }
    var durationMs by remember { mutableLongStateOf(0L) }
    var currentVideoUri by remember { mutableStateOf<android.net.Uri?>(null) }

    // Saved position for the current video, computed on item change.
    var savedPositionMs by remember { mutableLongStateOf(0L) }

    // Whether we've already shown the resume prompt for the current item.
    var resumePromptShown by remember { mutableStateOf(false) }

    // Fill-screen toggle (FIT = letterbox, FILL = crop-to-fit). Persisted across
    // launches via PrefsStore.
    var fillScreen by remember { mutableStateOf(prefsStore.fillScreen) }

    // Reference to the PlayerView so we can update its resizeMode when the
    // fill-screen toggle flips.
    var playerView by remember { mutableStateOf<PlayerView?>(null) }

    // Apply fillScreen -> PlayerView.resizeMode and persist the choice.
    LaunchedEffect(fillScreen, playerView) {
        playerView?.resizeMode = if (fillScreen) {
            AspectRatioFrameLayout.RESIZE_MODE_FILL
        } else {
            AspectRatioFrameLayout.RESIZE_MODE_FIT
        }
        prefsStore.fillScreen = fillScreen
    }

    // Hide system bars and let the content extend behind them.
    DisposableEffect(context) {
        val window = (context as? android.app.Activity)?.window ?: return@DisposableEffect onDispose {}
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.attributes = window.attributes.apply {
            layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        }
        val insetsController = WindowInsetsControllerCompat(window, window.decorView)
        insetsController.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        insetsController.hide(WindowInsetsCompat.Type.systemBars())
        onDispose {
            // Save final position before tearing down.
            controller?.let { c ->
                val item = c.currentMediaItem?.localConfiguration?.uri
                val pos = c.currentPosition
                if (item != null && folderTreeUri != null && c.playbackState != Player.STATE_IDLE) {
                    resumeStore.savePositionMs(folderTreeUri, item, pos)
                }
            }
            controller?.pause()
            insetsController.show(WindowInsetsCompat.Type.systemBars())
            WindowCompat.setDecorFitsSystemWindows(window, true)
        }
    }

    // Save-on-pause / save-on-item-end logic. Wrapped as a lambda because
    // local Kotlin functions aren't visible from anonymous inner classes.
    val saveCurrentPosition: () -> Unit = remember {
        {
            val c = controller ?: return@remember
            val tree = folderTreeUri ?: return@remember
            val item = c.currentMediaItem?.localConfiguration?.uri ?: return@remember
            resumeStore.savePositionMs(tree, item, c.currentPosition)
            positionMs = c.currentPosition
            durationMs = c.duration.coerceAtLeast(0L)
        }
    }

    // Wire a Player.Listener that mirrors state into Compose state and
    // saves the resume position on pause / item-end.
    DisposableEffect(controller) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
                // Save on every transition into paused.
                if (!playing) saveCurrentPosition()
            }
            override fun onMediaItemTransition(mediaItem: androidx.media3.common.MediaItem?, reason: Int) {
                // New item: compute saved position for it and show the resume prompt.
                val uri = mediaItem?.localConfiguration?.uri
                currentVideoUri = uri
                resumePromptShown = false
                savedPositionMs = uri?.let { folderTreeUri?.let { tree -> resumeStore.savedPositionMs(tree, it) } } ?: 0L
                positionMs = 0L
                durationMs = controller?.duration?.coerceAtLeast(0L) ?: 0L
            }
            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_ENDED) {
                    // Reached end — clear resume point so we don't auto-seek back.
                    val item = controller?.currentMediaItem?.localConfiguration?.uri
                    if (item != null && folderTreeUri != null) {
                        resumeStore.clearPosition(folderTreeUri, item)
                    }
                }
            }
        }
        controller?.addListener(listener)
        onDispose {
            saveCurrentPosition()
            controller?.removeListener(listener)
        }
    }

    // Initial population of the current item's resume info.
    LaunchedEffect(controller, folderTreeUri) {
        val item = controller?.currentMediaItem?.localConfiguration?.uri
        currentVideoUri = item
        if (item != null && folderTreeUri != null) {
            savedPositionMs = resumeStore.savedPositionMs(folderTreeUri, item)
        }
    }

    // Drive a periodic UI tick to refresh MM:SS while playing.
    LaunchedEffect(isPlaying, currentVideoUri) {
        while (isPlaying) {
            controller?.let { c ->
                positionMs = c.currentPosition
                if (durationMs <= 0L) durationMs = c.duration.coerceAtLeast(0L)
            }
            kotlinx.coroutines.delay(500)
        }
    }

    // Hardware back goes to the picker instead of exiting the app.
    BackHandler(enabled = true) {
        saveCurrentPosition()
        onBack()
    }

    Box(modifier = Modifier.fillMaxSize()) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                PlayerView(ctx).apply {
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                    useController = true // Media3's transport controls (seek bar, lock, etc.)
                    resizeMode = if (fillScreen) {
                        AspectRatioFrameLayout.RESIZE_MODE_FILL
                    } else {
                        AspectRatioFrameLayout.RESIZE_MODE_FIT
                    }
                    setShowSubtitleButton(false)
                    playerView = this
                }
            },
            update = { view -> view.player = controller }
        )

        // ---- Custom overlays ----

        // MM:SS / MM:SS readout + fill-screen toggle, top-center.
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter)
                .padding(top = 24.dp, start = 24.dp, end = 24.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "${formatMs(positionMs)} / ${formatMs(durationMs)}",
                color = Color.White,
                fontFamily = FontFamily.Monospace,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier
                    .background(Color.Black.copy(alpha = 0.45f), shape = androidx.compose.foundation.shape.RoundedCornerShape(6.dp))
                    .padding(horizontal = 10.dp, vertical = 4.dp)
            )
            Spacer(modifier = Modifier.padding(start = 12.dp))
            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.45f))
                    .clickable { fillScreen = !fillScreen }
                    .padding(8.dp)
            ) {
                Icon(
                    imageVector = if (fillScreen) Icons.Filled.AspectRatio else Icons.Filled.CropLandscape,
                    contentDescription = if (fillScreen) "Switch to fit (letterbox)" else "Switch to fill (crop)",
                    tint = Color.White,
                    modifier = Modifier.size(24.dp)
                )
            }
        }

        // Center play/pause button.
        if (!isPlaying && resumePromptShown.not()) {
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(96.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.45f))
                    .clickable {
                        controller?.let { c ->
                            // If we have a saved resume point, seek there; else play from current.
                            if (savedPositionMs > 5_000L && positionMs < savedPositionMs) {
                                c.seekTo(savedPositionMs)
                            }
                            c.play()
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Filled.PlayArrow,
                    contentDescription = "Play",
                    tint = Color.White,
                    modifier = Modifier.size(56.dp)
                )
            }
        }

        // Resume prompt (shown once per item if a saved position exists).
        if (!resumePromptShown && savedPositionMs > 5_000L && durationMs > 0L && savedPositionMs < durationMs - 2_000L) {
            Column(
                modifier = Modifier
                    .align(Alignment.Center)
                    .background(Color.Black.copy(alpha = 0.75f), shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp))
                    .padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "Resume from ${formatMs(savedPositionMs)}?",
                    color = Color.White,
                    style = MaterialTheme.typography.titleMedium
                )
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Button(
                        onClick = {
                            controller?.seekTo(savedPositionMs)
                            controller?.play()
                            resumePromptShown = true
                        }
                    ) { Text("Resume") }
                    OutlinedButton(
                        onClick = {
                            currentVideoUri?.let { uri ->
                                folderTreeUri?.let { tree ->
                                    resumeStore.clearPosition(tree, uri)
                                }
                            }
                            savedPositionMs = 0L
                            resumePromptShown = true
                            controller?.play()
                        },
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White)
                    ) { Text("Start over") }
                }
            }
        }

        // Bottom-left small pause button (for taking the timestamp while playing).
        if (isPlaying) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = 24.dp, bottom = 32.dp)
                    .size(64.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.45f))
                    .clickable {
                        controller?.let { c ->
                            // Capture timestamp on pause (MM:SS displayed in top bar).
                            val posMs = c.currentPosition
                            positionMs = posMs
                            c.pause()
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Filled.Pause,
                    contentDescription = "Pause at ${formatMs(positionMs)}",
                    tint = Color.White,
                    modifier = Modifier.size(36.dp)
                )
            }
        }
    }
}

/** Format milliseconds as MM:SS (or H:MM:SS if over an hour). */
fun formatMs(ms: Long): String {
    if (ms <= 0L) return "0:00"
    val totalSec = ms / 1000
    val h = totalSec / 3600
    val m = (totalSec % 3600) / 60
    val s = totalSec % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}
