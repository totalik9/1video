package com.example.onebyone.ui.screen

import android.annotation.SuppressLint
import android.app.Activity
import android.app.PictureInPictureParams
import android.content.Context
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.media.AudioManager
import android.net.Uri
import android.provider.Settings
import android.util.Rational
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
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
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.example.onebyone.data.PrefsStore
import com.example.onebyone.data.ResumeStore
import com.example.onebyone.ui.AppIcons
import com.example.onebyone.ui.LocalIsInPipMode
import com.example.onebyone.ui.LocalMediaController
import kotlinx.coroutines.delay
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Edge-to-edge fullscreen video player with:
 *   - Resume prompt (> 5s saved) + watched/last-played tracking
 *   - 7-second auto-hide top title/timestamp, quick-pause, and fill-screen toggle
 *   - Playback speed control, subtitle toggle, smart portrait/landscape orientation
 *   - Double-tap ±10s seek & vertical brightness/volume edge gestures
 *   - Picture-in-Picture mode and playback error recovery
 */
@OptIn(UnstableApi::class)
@kotlin.OptIn(ExperimentalFoundationApi::class)
@SuppressLint("ClickableViewAccessibility")
@Composable
fun PlayerScreen(
    onBack: () -> Unit,
    folderTreeUri: Uri?,
) {
    val context = LocalContext.current
    val activity = context as? Activity
    val lifecycleOwner = LocalLifecycleOwner.current
    val controller = LocalMediaController.current
    val isInPipMode = LocalIsInPipMode.current
    val resumeStore = remember(context) { ResumeStore(context) }
    val prefsStore = remember(context) { PrefsStore(context) }
    val supportsPip = remember(context) {
        context.packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)
    }

    var isPlaying by remember { mutableStateOf(controller?.isPlaying == true) }
    var keepScreenOn by remember { mutableStateOf(controller.shouldKeepScreenOn()) }
    var positionMs by remember { mutableLongStateOf(controller?.currentPosition?.coerceAtLeast(0L) ?: 0L) }
    var durationMs by remember { mutableLongStateOf(controller?.duration?.coerceAtLeast(0L) ?: 0L) }
    var currentVideoUri by remember { mutableStateOf(controller?.currentMediaItem?.localConfiguration?.uri) }
    var currentTitle by remember {
        mutableStateOf(controller?.currentMediaItem?.mediaMetadata?.title?.toString().orEmpty())
    }
    var playbackError by remember { mutableStateOf<String?>(null) }

    // Video dimensions for auto-orientation (vertical vs landscape) and PiP aspect ratio.
    var videoWidth by remember { mutableIntStateOf(controller?.videoSize?.width ?: 0) }
    var videoHeight by remember { mutableIntStateOf(controller?.videoSize?.height ?: 0) }
    val videoIsPortrait = videoHeight > videoWidth && videoWidth > 0
    var orientationOverride by remember { mutableStateOf<Boolean?>(null) }
    val effectivePortrait = orientationOverride ?: videoIsPortrait

    // Playback speed (persisted via PrefsStore).
    var playbackSpeed by remember { mutableFloatStateOf(prefsStore.playbackSpeed) }
    LaunchedEffect(controller, playbackSpeed) {
        controller?.setPlaybackSpeed(playbackSpeed)
        prefsStore.playbackSpeed = playbackSpeed
    }

    // Non-zero while waiting for the user to answer the Resume / Start over prompt.
    var pendingResumeMs by remember {
        val initialUri = controller?.currentMediaItem?.localConfiguration?.uri
        val saved = if (initialUri != null && folderTreeUri != null && controller?.isPlaying != true) {
            resumeStore.savedPositionMs(folderTreeUri, initialUri)
        } else {
            0L
        }
        mutableLongStateOf(if (saved > ResumeStore.RESUME_THRESHOLD_MS) saved else 0L)
    }
    val showResumePrompt = pendingResumeMs > ResumeStore.RESUME_THRESHOLD_MS

    // Sync custom overlays with Media3's built-in controller visibility.
    var controllerVisible by remember { mutableStateOf(false) }

    // Show top title + MM:SS / MM:SS readout and bottom-left quick-pause button
    // on playback start, then hide them 7 seconds after the video starts playing.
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

    // Transient gesture HUD (double-tap ±10s, brightness %, volume %).
    var gestureHudText by remember { mutableStateOf<String?>(null) }
    var gestureHudTick by remember { mutableIntStateOf(0) }
    var accumulatedSeekSec by remember { mutableIntStateOf(0) }
    var lastSeekTapMs by remember { mutableLongStateOf(0L) }
    LaunchedEffect(gestureHudTick) {
        if (gestureHudTick > 0) {
            delay(GESTURE_HUD_MS)
            gestureHudText = null
            accumulatedSeekSec = 0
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

    // Persist last-played URI for this folder whenever the active item changes.
    LaunchedEffect(folderTreeUri, currentVideoUri) {
        val tree = folderTreeUri ?: return@LaunchedEffect
        val item = currentVideoUri ?: return@LaunchedEffect
        resumeStore.saveLastPlayedUri(tree, item)
    }

    // If a saved position turns out to be at the very end once duration loads,
    // mark it watched and start playing cleanly from 0:00.
    LaunchedEffect(durationMs, pendingResumeMs) {
        if (pendingResumeMs > 0L && durationMs > 0L && pendingResumeMs >= durationMs - ResumeStore.END_MARGIN_MS) {
            val uri = currentVideoUri
            if (uri != null && folderTreeUri != null) {
                resumeStore.markWatched(folderTreeUri, uri)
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
                if (pendingResumeMs <= 0L) {
                    val pos = c.currentPosition.coerceAtLeast(0L)
                    val dur = c.duration.coerceAtLeast(0L)
                    if (dur > 0L) {
                        resumeStore.saveDurationMs(tree, item, dur)
                        durationMs = dur
                    }
                    val finished = c.playbackState == Player.STATE_ENDED ||
                        (dur > 0L && pos >= dur - ResumeStore.END_MARGIN_MS)
                    when {
                        finished -> resumeStore.markWatched(tree, item)
                        pos <= ResumeStore.RESUME_THRESHOLD_MS -> resumeStore.clearPosition(tree, item)
                        else -> resumeStore.savePositionMs(tree, item, pos)
                    }
                    positionMs = pos
                }
            }
        }
    }

    // Smart orientation: auto-portrait for vertical videos, landscape for horizontal,
    // with manual override. Always restore portrait when leaving the player.
    DisposableEffect(activity, effectivePortrait, isInPipMode) {
        if (!isInPipMode) {
            activity?.requestedOrientation = if (effectivePortrait) {
                ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
            } else {
                ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            }
        }
        onDispose {}
    }

    // Update PiP auto-enter params while playing; disable auto-enter on exit.
    val buildPipParams: (Boolean) -> PictureInPictureParams = remember(videoWidth, videoHeight) {
        { autoEnter ->
            PictureInPictureParams.Builder()
                .setAspectRatio(clampedPipAspectRatio(videoWidth, videoHeight))
                .setAutoEnterEnabled(autoEnter)
                .build()
        }
    }
    LaunchedEffect(activity, supportsPip, isPlaying, showResumePrompt, playbackError, videoWidth, videoHeight) {
        if (activity != null && supportsPip) {
            runCatching {
                val allowAuto = isPlaying && !showResumePrompt && playbackError == null
                activity.setPictureInPictureParams(buildPipParams(allowAuto))
            }
        }
    }

    // Hide system bars and extend into display cutout; restore bars, orientation,
    // and PiP auto-enter on dispose.
    DisposableEffect(context) {
        val window = activity?.window ?: return@DisposableEffect onDispose {}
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
            if (supportsPip) {
                runCatching {
                    activity.setPictureInPictureParams(
                        PictureInPictureParams.Builder().setAutoEnterEnabled(false).build()
                    )
                }
            }
            insetsController.show(WindowInsetsCompat.Type.systemBars())
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode = prevCutoutMode
            }
            activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        }
    }

    // Keep the screen awake while playback is active; restore normal device screen
    // timeout when paused, ended, or leaving the player.
    DisposableEffect(context, keepScreenOn) {
        val window = activity?.window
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

    // Mirror player state into Compose and handle resume transitions & errors.
    DisposableEffect(controller, folderTreeUri, saveCurrentPosition) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
                keepScreenOn = controller.shouldKeepScreenOn()
                if (playing) playbackError = null
                if (!playing) saveCurrentPosition()
            }

            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                keepScreenOn = controller.shouldKeepScreenOn()
            }

            override fun onVideoSizeChanged(videoSize: VideoSize) {
                if (videoSize.width > 0 && videoSize.height > 0) {
                    videoWidth = videoSize.width
                    videoHeight = videoSize.height
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                playbackError = error.localizedMessage?.takeIf { it.isNotBlank() }
                    ?: "Cannot play this video (${error.errorCodeName})."
                keepScreenOn = false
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
                // Auto-advance means the previous video finished naturally — mark watched.
                if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO &&
                    previousUri != null &&
                    folderTreeUri != null
                ) {
                    resumeStore.markWatched(folderTreeUri, previousUri)
                }

                val newUri = mediaItem?.localConfiguration?.uri
                currentVideoUri = newUri
                currentTitle = mediaItem?.mediaMetadata?.title?.toString().orEmpty()
                playbackError = null
                orientationOverride = null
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
                        playbackError = null
                        controller?.let { c ->
                            positionMs = c.currentPosition.coerceAtLeast(0L)
                            val dur = c.duration.coerceAtLeast(0L)
                            durationMs = dur
                            val uri = c.currentMediaItem?.localConfiguration?.uri
                            if (dur > 0L && uri != null && folderTreeUri != null) {
                                resumeStore.saveDurationMs(folderTreeUri, uri, dur)
                            }
                        }
                    }
                    Player.STATE_ENDED -> {
                        val item = controller?.currentMediaItem?.localConfiguration?.uri
                        if (item != null && folderTreeUri != null) {
                            resumeStore.markWatched(folderTreeUri, item)
                        }
                    }
                    Player.STATE_IDLE, Player.STATE_BUFFERING -> Unit
                }
            }
        }
        controller?.addListener(listener)
        isPlaying = controller?.isPlaying == true
        keepScreenOn = controller.shouldKeepScreenOn()
        controller?.videoSize?.let { vs ->
            if (vs.width > 0 && vs.height > 0) {
                videoWidth = vs.width
                videoHeight = vs.height
            }
        }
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

    // Latest state refs for PlayerView's native touch/gesture listener.
    val latestController by rememberUpdatedState(controller)
    val latestControllerVisible by rememberUpdatedState(controllerVisible)
    val latestGesturesBlocked by rememberUpdatedState(
        showResumePrompt || isInPipMode || playbackError != null
    )
    val onDoubleTapSeek by rememberUpdatedState<(Int) -> Unit> { deltaSec ->
        val c = latestController ?: return@rememberUpdatedState
        val dur = c.duration.takeIf { it > 0L } ?: Long.MAX_VALUE
        val target = (c.currentPosition + deltaSec * 1_000L).coerceIn(0L, dur)
        c.seekTo(target)
        positionMs = target
        val now = System.currentTimeMillis()
        val sameDirection = (accumulatedSeekSec > 0 && deltaSec > 0) ||
            (accumulatedSeekSec < 0 && deltaSec < 0)
        accumulatedSeekSec = if (now - lastSeekTapMs < GESTURE_HUD_MS && sameDirection) {
            accumulatedSeekSec + deltaSec
        } else {
            deltaSec
        }
        lastSeekTapMs = now
        gestureHudText = if (accumulatedSeekSec > 0) "+${accumulatedSeekSec}s" else "${accumulatedSeekSec}s"
        gestureHudTick++
    }
    val onGestureHud by rememberUpdatedState<(String) -> Unit> { label ->
        gestureHudText = label
        gestureHudTick++
    }

    Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                val audioManager = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
                val touchSlop = ViewConfiguration.get(ctx).scaledTouchSlop.toFloat()
                val density = ctx.resources.displayMetrics.density
                val edgeGuardPx = 48f * density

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
                    setShowSubtitleButton(true)
                    setControllerVisibilityListener(
                        PlayerView.ControllerVisibilityListener { visibility ->
                            controllerVisible = (visibility == View.VISIBLE)
                        }
                    )
                    controllerVisible = isControllerFullyVisible

                    val viewRef = this
                    val gestureDetector = GestureDetector(
                        ctx,
                        object : GestureDetector.SimpleOnGestureListener() {
                            override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                                if (viewRef.isControllerFullyVisible) {
                                    viewRef.hideController()
                                } else {
                                    viewRef.showController()
                                }
                                return true
                            }

                            override fun onDoubleTap(e: MotionEvent): Boolean {
                                val deltaSec = if (e.x < viewRef.width / 2f) -10 else 10
                                onDoubleTapSeek(deltaSec)
                                return true
                            }
                        }
                    )

                    var downX = 0f
                    var downY = 0f
                    var dragMode = 0 // 0 = none, 1 = brightness (left), 2 = volume (right)
                    var startBrightness = 0.5f
                    var startVolume = 0
                    var maxVolume = 15
                    var handlingStream = false

                    setOnTouchListener { v, event ->
                        if (latestGesturesBlocked) {
                            handlingStream = false
                            dragMode = 0
                            return@setOnTouchListener false
                        }
                        when (event.actionMasked) {
                            MotionEvent.ACTION_DOWN -> {
                                // When Media3 controls are visible, let Media3 handle every button/seekbar tap.
                                if (latestControllerVisible) {
                                    handlingStream = false
                                    dragMode = 0
                                    return@setOnTouchListener false
                                }
                                handlingStream = true
                                downX = event.x
                                downY = event.y
                                dragMode = 0
                                gestureDetector.onTouchEvent(event)
                                true
                            }
                            MotionEvent.ACTION_MOVE -> {
                                if (!handlingStream) return@setOnTouchListener false
                                val dx = event.x - downX
                                val dy = downY - event.y // upward drag = positive
                                if (dragMode == 0) {
                                    val inEdgeGuard = downY < edgeGuardPx || downY > v.height - edgeGuardPx
                                    if (!inEdgeGuard && abs(dy) > touchSlop && abs(dy) > abs(dx) * 1.2f) {
                                        if (downX < v.width / 2f) {
                                            dragMode = 1
                                            val curAttr = (ctx as? Activity)?.window?.attributes?.screenBrightness ?: -1f
                                            startBrightness = if (curAttr in 0f..1f) {
                                                curAttr
                                            } else {
                                                val sys = runCatching {
                                                    Settings.System.getInt(
                                                        ctx.contentResolver,
                                                        Settings.System.SCREEN_BRIGHTNESS
                                                    )
                                                }.getOrDefault(128)
                                                (sys / 255f).coerceIn(0.05f, 1f)
                                            }
                                        } else {
                                            dragMode = 2
                                            maxVolume = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                                            startVolume = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
                                        }
                                        downY = event.y
                                    } else {
                                        gestureDetector.onTouchEvent(event)
                                    }
                                } else {
                                    val rangePx = (v.height * 0.6f).coerceAtLeast(150f)
                                    val deltaFrac = (downY - event.y) / rangePx
                                    if (dragMode == 1) {
                                        val nextB = (startBrightness + deltaFrac).coerceIn(0.01f, 1f)
                                        (ctx as? Activity)?.window?.let { win ->
                                            win.attributes = win.attributes.apply { screenBrightness = nextB }
                                        }
                                        onGestureHud("Brightness ${(nextB * 100f).roundToInt()}%")
                                    } else if (dragMode == 2) {
                                        val nextVol = (startVolume + deltaFrac * maxVolume).roundToInt().coerceIn(0, maxVolume)
                                        audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, nextVol, 0)
                                        val pct = (nextVol * 100f / maxVolume).roundToInt()
                                        onGestureHud("Volume $pct%")
                                    }
                                }
                                true
                            }
                            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                                if (!handlingStream) return@setOnTouchListener false
                                if (dragMode == 0) {
                                    gestureDetector.onTouchEvent(event)
                                }
                                dragMode = 0
                                handlingStream = false
                                true
                            }
                            else -> handlingStream
                        }
                    }

                    playerView = this
                }
            },
            update = { view ->
                view.player = controller
                view.useController = !showResumePrompt && !isInPipMode && playbackError == null
                if (isInPipMode) view.hideController()
            }
        )

        // Top title + MM:SS / MM:SS readout — hides 7 seconds after playback starts;
        // reappears on pause or when controls are shown. Hidden in PiP mode.
        if (!isInPipMode && (showAutoHideOverlays || showResumePrompt || controllerVisible)) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 16.dp, start = 80.dp, end = 80.dp)
                    .background(Color.Black.copy(alpha = 0.65f))
                    .padding(horizontal = 12.dp, vertical = 6.dp)
            ) {
                if (currentTitle.isNotBlank()) {
                    Text(
                        text = currentTitle,
                        color = Color.White,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Text(
                    text = "${formatMs(positionMs)} / ${formatMs(durationMs)}",
                    color = Color.White.copy(alpha = 0.9f),
                    fontFamily = FontFamily.Monospace,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium
                )
            }
        }

        // Top-right quick controls (speed, rotate, PiP) when Media3 controls are visible.
        if (!isInPipMode && !showResumePrompt && playbackError == null && controllerVisible) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 16.dp, end = 16.dp)
            ) {
                // Playback speed chip — tap cycles speeds, long-press resets to 1x.
                Box(
                    modifier = Modifier
                        .size(width = 56.dp, height = 44.dp)
                        .background(
                            if (playbackSpeed != 1.0f) MaterialTheme.colorScheme.primary
                            else Color.Black.copy(alpha = 0.65f)
                        )
                        .combinedClickable(
                            onClick = {
                                val idx = SPEED_STEPS.indexOfFirst { abs(it - playbackSpeed) < 0.01f }
                                playbackSpeed = SPEED_STEPS[(idx + 1) % SPEED_STEPS.size]
                            },
                            onLongClick = { playbackSpeed = 1.0f }
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = formatSpeed(playbackSpeed),
                        color = Color.White,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }

                // Manual rotate override (toggles landscape <-> portrait).
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .background(Color.Black.copy(alpha = 0.65f))
                        .clickable { orientationOverride = !effectivePortrait },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = AppIcons.ScreenRotation,
                        contentDescription = "Rotate screen",
                        tint = Color.White,
                        modifier = Modifier.size(22.dp)
                    )
                }

                // Picture-in-Picture trigger.
                if (supportsPip && activity != null) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .background(Color.Black.copy(alpha = 0.65f))
                            .clickable {
                                runCatching {
                                    activity.enterPictureInPictureMode(buildPipParams(true))
                                }
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = AppIcons.Pip,
                            contentDescription = "Picture in picture",
                            tint = Color.White,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
            }
        }

        // Transient gesture feedback HUD (±10s, Brightness, Volume).
        val hud = gestureHudText
        if (!isInPipMode && hud != null) {
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .background(Color.Black.copy(alpha = 0.78f))
                    .border(1.dp, MaterialTheme.colorScheme.primary)
                    .padding(horizontal = 20.dp, vertical = 12.dp)
            ) {
                Text(
                    text = hud,
                    color = Color.White,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }

        // Playback error recovery overlay.
        val err = playbackError
        if (!isInPipMode && err != null) {
            Column(
                modifier = Modifier
                    .align(Alignment.Center)
                    .widthIn(max = 420.dp)
                    .background(Color.Black.copy(alpha = 0.9f))
                    .border(1.dp, MaterialTheme.colorScheme.error)
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text(
                    text = "Playback failed",
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = err,
                    color = Color.White,
                    style = MaterialTheme.typography.bodySmall,
                    textAlign = TextAlign.Center
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = {
                            playbackError = null
                            controller?.prepare()
                            controller?.play()
                        }
                    ) { Text("Retry") }
                    if (controller?.hasNextMediaItem() == true) {
                        Button(
                            onClick = {
                                playbackError = null
                                controller.seekToNextMediaItem()
                                controller.prepare()
                                controller.play()
                            }
                        ) {
                            Icon(AppIcons.SkipNext, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Next")
                        }
                    }
                    OutlinedButton(
                        onClick = {
                            saveCurrentPosition()
                            onBack()
                        },
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White)
                    ) { Text("Back") }
                }
            }
        }

        // Resume prompt — holds playback until the user chooses Resume or Start over.
        if (!isInPipMode && showResumePrompt && playbackError == null) {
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
                                resumeStore.clearWatched(folderTreeUri, uri)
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
        if (!isInPipMode && isPlaying && showAutoHideOverlays && !controllerVisible && !showResumePrompt && playbackError == null) {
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
        if (!isInPipMode && !showResumePrompt && playbackError == null && (showFillToggle || controllerVisible)) {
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
private const val GESTURE_HUD_MS = 900L
private val SPEED_STEPS = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f)

private fun formatSpeed(speed: Float): String {
    val clean = if (speed % 1f == 0f) {
        String.format(Locale.US, "%.0f", speed)
    } else if ((speed * 10f) % 1f == 0f) {
        String.format(Locale.US, "%.1f", speed)
    } else {
        String.format(Locale.US, "%.2f", speed)
    }
    return "${clean}x"
}

private fun clampedPipAspectRatio(width: Int, height: Int): Rational {
    if (width <= 0 || height <= 0) return Rational(16, 9)
    val ratio = (width.toFloat() / height.toFloat()).coerceIn(0.45f, 2.35f)
    return Rational((ratio * 1000f).roundToInt(), 1000)
}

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
