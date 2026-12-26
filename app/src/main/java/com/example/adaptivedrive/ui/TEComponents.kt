package com.example.adaptivedrive.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Teenage Engineering-style building blocks: flat fills, thin outlines, no gradients or shadows,
 * bold tracked uppercase labels, monospace numeric readouts. One consistent corner radius system
 * ([ModuleRadiusDp]) ties every panel/button/chip together.
 */

private val radius = RoundedCornerShape(ModuleRadiusDp.dp)

/** A bordered flat panel - the base unit every screen is built from, like a hardware module face. */
@Composable
fun Module(
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    onClick: (() -> Unit)? = null,
    content: @Composable () -> Unit
) {
    val accent = MaterialTheme.colorScheme.primary
    var m = modifier
        .clip(radius)
        .background(if (selected) ModuleSurfaceRaised else ModuleSurface)
        .border(BorderStroke(if (selected) 1.5.dp else 1.dp, if (selected) accent else OutlineDim), radius)
    if (onClick != null) m = m.clickable(onClick = onClick)
    Box(m) { content() }
}

/** Small uppercase, letter-spaced section label - TE panels are labelled, never unlabelled. */
@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text.uppercase(), modifier = modifier, fontSize = 11.sp, letterSpacing = 1.5.sp,
        fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary
    )
}

/** Solid flat accent button - the primary action control. */
@Composable
fun AccentButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val alpha = if (enabled) 1f else 0.35f
    Surface(
        onClick = onClick, enabled = enabled, shape = radius,
        color = MaterialTheme.colorScheme.primary.copy(alpha = alpha),
        modifier = modifier
    ) {
        Box(Modifier.padding(horizontal = 18.dp, vertical = 14.dp), contentAlignment = Alignment.Center) {
            Text(
                text.uppercase(), color = OnAccent.copy(alpha = alpha), fontWeight = FontWeight.Bold,
                letterSpacing = 0.8.sp, fontSize = 14.sp
            )
        }
    }
}

/** Outlined button in the accent color - the secondary action control. */
@Composable
fun OutlineButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val accent = MaterialTheme.colorScheme.primary
    val alpha = if (enabled) 1f else 0.35f
    Surface(
        onClick = onClick, enabled = enabled, shape = radius, color = Color.Transparent,
        border = BorderStroke(1.5.dp, accent.copy(alpha = alpha)),
        modifier = modifier
    ) {
        Box(Modifier.padding(horizontal = 18.dp, vertical = 14.dp), contentAlignment = Alignment.Center) {
            Text(
                text.uppercase(), color = accent.copy(alpha = alpha), fontWeight = FontWeight.Bold,
                letterSpacing = 0.8.sp, fontSize = 14.sp
            )
        }
    }
}

/** Small flat toggle chip: solid accent fill when selected, outline only otherwise. */
@Composable
fun Chip(text: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val accent = MaterialTheme.colorScheme.primary
    Surface(
        onClick = onClick, shape = radius,
        color = if (selected) accent else Color.Transparent,
        border = if (selected) null else BorderStroke(1.dp, OutlineBright),
        modifier = modifier
    ) {
        Box(Modifier.padding(horizontal = 14.dp, vertical = 9.dp), contentAlignment = Alignment.Center) {
            Text(
                text, color = if (selected) OnAccent else MaterialTheme.colorScheme.onSurface,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                fontFamily = MonoFont, fontSize = 13.sp
            )
        }
    }
}

/** A labelled numeric/status readout, like a hardware panel display: small caption + a big mono value. */
@Composable
fun ReadoutModule(label: String, value: String, modifier: Modifier = Modifier, accented: Boolean = false) {
    Module(modifier) {
        Box(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp)) {
            Column {
                Text(
                    label.uppercase(), fontSize = 10.sp, letterSpacing = 1.2.sp,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f)
                )
                Text(
                    value, fontSize = 22.sp, fontFamily = MonoFont, fontWeight = FontWeight.Bold,
                    color = if (accented) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(top = 2.dp)
                )
            }
        }
    }
}

/** A two-or-more-way flat toggle switch - one row split into equal segments, selected one solid-filled. */
@Composable
fun SegmentedControl(options: List<String>, selectedIndex: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    val accent = MaterialTheme.colorScheme.primary
    Row(
        modifier
            .clip(radius)
            .border(BorderStroke(1.dp, OutlineDim), radius)
            .background(ModuleSurface)
    ) {
        options.forEachIndexed { i, label ->
            val selected = i == selectedIndex
            Box(
                Modifier.weight(1f)
                    .clickable { onSelect(i) }
                    .background(if (selected) accent else Color.Transparent)
                    .padding(vertical = 12.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    label.uppercase(), color = if (selected) OnAccent else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
                    fontWeight = FontWeight.Bold, letterSpacing = 0.6.sp, fontSize = 12.sp
                )
            }
        }
    }
}

/** Flat slider colors: accent thumb/active track, dim inactive track - no glow, no gradient. */
@Composable
fun flatSliderColors(): SliderColors = SliderDefaults.colors(
    thumbColor = MaterialTheme.colorScheme.primary,
    activeTrackColor = MaterialTheme.colorScheme.primary,
    inactiveTrackColor = OutlineDim,
    disabledThumbColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.3f),
    disabledActiveTrackColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.2f),
    disabledInactiveTrackColor = OutlineDim
)
