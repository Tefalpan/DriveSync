package com.example.adaptivedrive.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SliderColors
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * A translucent "glass" panel: soft gradient wash of the current accent colors over a dark surface,
 * a faint light border, and a gentle shadow - used in place of a plain Card everywhere in the app so
 * every screen picks up the active genre's accent automatically.
 */
@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    onClick: (() -> Unit)? = null,
    content: @Composable () -> Unit
) {
    val primary = MaterialTheme.colorScheme.primary
    val secondary = MaterialTheme.colorScheme.secondary
    val washAlpha = if (selected) 0.30f else 0.14f
    val borderColor = if (selected) primary.copy(alpha = 0.65f) else Color.White.copy(alpha = 0.10f)
    var m = modifier
        .shadow(if (selected) 10.dp else 4.dp, RoundedCornerShape(20.dp), clip = false)
        .clip(RoundedCornerShape(20.dp))
        .background(SurfaceDark)
        .background(glassBrush(primary, secondary, washAlpha))
        .border(BorderStroke(1.dp, borderColor), RoundedCornerShape(20.dp))
    if (onClick != null) m = m.clickable(onClick = onClick)
    Box(m) { content() }
}

/** A pill-shaped, gradient-filled "glass" button with a glossy top highlight. */
@Composable
fun GlassButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    filled: Boolean = true
) {
    val primary = MaterialTheme.colorScheme.primary
    val secondary = MaterialTheme.colorScheme.secondary
    val alpha = if (!enabled) 0.35f else 1f
    val fill = if (filled) {
        Brush.verticalGradient(listOf(primary.copy(alpha = 0.95f * alpha), secondary.copy(alpha = 0.85f * alpha)))
    } else {
        Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.06f), Color.White.copy(alpha = 0.02f)))
    }
    val textColor = if (filled) Color(0xFF07140F) else MaterialTheme.colorScheme.onSurface.copy(alpha = alpha)
    val border = if (filled) null else BorderStroke(1.dp, primary.copy(alpha = 0.55f * alpha))
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(16.dp),
        color = Color.Transparent,
        border = border,
        modifier = modifier.shadow(if (filled) 6.dp else 0.dp, RoundedCornerShape(16.dp), clip = false)
    ) {
        Box(
            Modifier.background(fill).padding(PaddingValues(horizontal = 18.dp, vertical = 13.dp)),
            contentAlignment = Alignment.Center
        ) {
            Text(text, color = textColor, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
        }
    }
}

/** A small glass-styled tappable chip (used for the speed-anchor picker etc). */
@Composable
fun GlassChip(text: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val primary = MaterialTheme.colorScheme.primary
    val secondary = MaterialTheme.colorScheme.secondary
    val fill = if (selected) Brush.linearGradient(listOf(primary, secondary)) else glassBrush(primary, secondary, 0.10f)
    val textColor = if (selected) Color(0xFF07140F) else MaterialTheme.colorScheme.onSurface
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(50),
        color = Color.Transparent,
        border = BorderStroke(1.dp, if (selected) Color.Transparent else Color.White.copy(alpha = 0.12f)),
        modifier = modifier
    ) {
        Box(Modifier.background(fill).padding(horizontal = 16.dp, vertical = 9.dp), contentAlignment = Alignment.Center) {
            Text(text, color = textColor, fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal, fontSize = 13.sp)
        }
    }
}

/** Slider colors tuned to the active genre's accent, for a brighter "glassy" look than the Material default. */
@Composable
fun glassSliderColors(): SliderColors = SliderDefaults.colors(
    thumbColor = MaterialTheme.colorScheme.primary,
    activeTrackColor = MaterialTheme.colorScheme.primary,
    inactiveTrackColor = Color.White.copy(alpha = 0.14f),
    disabledThumbColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.3f),
    disabledActiveTrackColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.2f),
    disabledInactiveTrackColor = Color.White.copy(alpha = 0.08f)
)
