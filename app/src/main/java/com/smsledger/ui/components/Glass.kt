package com.smsledger.ui.components

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.Inbox
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.role
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeEffect
import com.smsledger.ui.theme.LedgerTheme
import com.smsledger.ui.theme.Radius
import com.smsledger.ui.theme.Space

/** The blur source for this screen: whatever draws under a glass surface is registered on it. */
val LocalHazeState = compositionLocalOf<HazeState?> { null }

/**
 * A frosted-glass surface (design.md section 6): the content behind it, blurred, under a thin tint
 * of `surface` and a hairline edge. Falls back to a nearly opaque `surface` when no blur source
 * is provided (previews, overlays).
 */
@Composable
fun Modifier.glass(shape: Shape): Modifier {
    val c = LedgerTheme.colors
    val haze = LocalHazeState.current
    val dark = c.surface.luminance() < 0.5f
    val edge = if (dark) c.text.copy(alpha = 0.14f) else c.text.copy(alpha = 0.08f)
    val base = if (haze != null) {
        this.clip(shape).hazeEffect(haze) {
            blurRadius = 24.dp
            backgroundColor = c.surface
            tints = listOf(HazeTint(c.surface.copy(alpha = if (dark) 0.55f else 0.62f)))
            noiseFactor = 0.03f
        }
    } else {
        this.clip(shape).background(c.surface.copy(alpha = 0.94f))
    }
    return base.border(0.5.dp, edge, shape)
}

/**
 * Quick actions (section 6): the three things people do most, one tap each, floating over the
 * list on Today. Each shows what it does; Review carries the number waiting.
 */
@Composable
fun QuickActionDock(reviewCount: Int, onAdd: () -> Unit, onReview: () -> Unit, onInsights: () -> Unit, onSettings: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier.fillMaxWidth().padding(horizontal = Space.M).glass(Radius.Pill).padding(horizontal = Space.S, vertical = Space.S),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        DockButton(Icons.Outlined.Add, "Add", filled = true, onClick = onAdd)
        DockButton(Icons.Outlined.Inbox, if (reviewCount > 0) "Review $reviewCount" else "Review", filled = false, onClick = onReview)
        DockButton(Icons.Outlined.BarChart, "Insights", filled = false, onClick = onInsights)
        DockButton(Icons.Outlined.Settings, "Settings", filled = false, onClick = onSettings)
    }
}

@Composable
private fun DockButton(icon: ImageVector, label: String, filled: Boolean, onClick: () -> Unit) {
    val c = LedgerTheme.colors
    val haptic = LocalHapticFeedback.current
    val contentColor = if (filled) c.onAccent else c.text
    Column(
        Modifier
            .clip(Radius.Pill)
            .then(if (filled) Modifier.background(c.accent, Radius.Pill) else Modifier)
            .clickable {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onClick()
            }
            .semantics { role = Role.Button }
            .defaultMinSize(minHeight = 44.dp)
            .padding(horizontal = Space.S, vertical = Space.XS),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, contentDescription = null, tint = contentColor, modifier = Modifier.size(20.dp))
        Text(label, style = MaterialTheme.typography.labelSmall, color = contentColor, maxLines = 1)
    }
}
