package com.example.adaptivedrive.ui
package com.example.adaptivedrive.ui

import androidx.compose.runtime.State
import androidx.compose.ui.graphics.Color
import kotlin.reflect.KProperty
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

val DefaultAccentPrimary = Color(0xFF4FD1C5)
val DefaultAccentSecondary = Color(0xFFF6AD55)

val BackgroundDark = Color(0xFF0B0E13)
val SurfaceDark = Color(0xFF151A22)
val SurfaceVariantDark = Color(0xFF1C232E)
val TextOnDark = Color(0xFFE9EEF5)

/**
 * The app's theme, re-colored to the active genre's accent pair (animated, so switching genres in
 * Settings fades the whole UI across instead of jumping).
 */
@Composable
private operator fun State<Color>.getValue(thisRef: Any?, property: KProperty<*>): Color = value
fun AdaptiveDriveTheme(
    accentPrimary: Color = DefaultAccentPrimary,
    accentSecondary: Color = DefaultAccentSecondary,
    content: @Composable () -> Unit
) {
    val primary by animateColorAsState(accentPrimary, tween(500), label = "accentPrimary")
    val secondary by animateColorAsState(accentSecondary, tween(500), label = "accentSecondary")
    val scheme = darkColorScheme(
        primary = primary,
        onPrimary = Color(0xFF05130F),
        secondary = secondary,
        onSecondary = Color(0xFF1A1200),
        background = BackgroundDark,
        surface = SurfaceDark,
        surfaceVariant = SurfaceVariantDark,
        onBackground = TextOnDark,
        onSurface = TextOnDark
    )
    MaterialTheme(colorScheme = scheme, content = content)
}

/** A soft diagonal wash of the two accent colors over the dark surface - the "glass" backdrop brush. */
@Composable
fun glassBrush(primary: Color, secondary: Color, alpha: Float = 0.16f): Brush = Brush.linearGradient(
    listOf(primary.copy(alpha = alpha), secondary.copy(alpha = alpha * 0.6f))
)
