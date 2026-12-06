package com.example.onebyone.ui

import androidx.compose.runtime.compositionLocalOf
import androidx.media3.session.MediaController

/**
 * Holds the MediaController for the lifetime of the Compose tree.
 * Null while the controller is still binding in MainActivity.
 */
val LocalMediaController = compositionLocalOf<MediaController?> { null }

/** True while MainActivity is currently displayed in Picture-in-Picture mode. */
val LocalIsInPipMode = compositionLocalOf { false }
