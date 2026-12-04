package com.example.onebyone.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/**
 * Windows Phone / Metro tile aesthetic:
 *   - Pure black surfaces, no gradients, no soft elevation blurs.
 *   - Single accent color (#0078D4 — Microsoft "Tiles Blue") used
 *     boldly as a primary block, never decoratively.
 *   - Square corners across buttons, cards, and dialogs.
 *
 * The app is always dark — there's no light variant; Metro was
 * always a dark-mode-first design language.
 */
private val MetroColors = darkColorScheme(
    primary = Color(0xFF0078D4),        // Tiles Blue
    onPrimary = Color.White,
    primaryContainer = Color(0xFF0078D4),
    onPrimaryContainer = Color.White,
    secondary = Color(0xFF00B4FF),      // Cyan-leaning highlight (use sparingly)
    onSecondary = Color.Black,
    background = Color(0xFF000000),
    onBackground = Color.White,
    surface = Color(0xFF1A1A1A),        // one notch up from black
    onSurface = Color.White,
    surfaceVariant = Color(0xFF262626), // sub-tile / row hover
    onSurfaceVariant = Color(0xFFB3B3B3),
    outline = Color(0xFF333333),
    error = Color(0xFFE81123),          // Win10 red
)

private val MetroShapes = Shapes(
    extraSmall = RoundedCornerShape(0.dp),
    small = RoundedCornerShape(0.dp),
    medium = RoundedCornerShape(0.dp),
    large = RoundedCornerShape(0.dp),
    extraLarge = RoundedCornerShape(0.dp),
)

@Composable
fun OneByOneTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = MetroColors,
        shapes = MetroShapes,
        content = content
    )
}
