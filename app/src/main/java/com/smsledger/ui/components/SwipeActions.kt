package com.smsledger.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.RemoveCircleOutline
import androidx.compose.material.icons.outlined.Replay
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import com.smsledger.ui.model.Tx
import com.smsledger.ui.theme.LedgerTheme
import com.smsledger.ui.theme.Space

/** Supplied by the app: turns "not counted" on or off for a row, with the usual Undo. */
val LocalTxSwipe = compositionLocalOf<((Tx) -> Unit)?> { null }

/**
 * iOS-style swipe actions on a ledger row. Swipe right to edit or tag; swipe left to take the row
 * out of the totals (or put it back). The row always springs back, and the change shows an Undo.
 */
@Composable
fun SwipeActionRow(tx: Tx, onEdit: () -> Unit, content: @Composable () -> Unit) {
    val c = LedgerTheme.colors
    val haptic = LocalHapticFeedback.current
    val toggle = LocalTxSwipe.current
    val state = rememberSwipeToDismissBoxState(
        confirmValueChange = { value ->
            when (value) {
                SwipeToDismissBoxValue.StartToEnd -> { haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove); onEdit() }
                SwipeToDismissBoxValue.EndToStart -> { haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove); toggle?.invoke(tx) }
                SwipeToDismissBoxValue.Settled -> Unit
            }
            false // never leave the row dismissed: the ledger keeps every row
        },
        positionalThreshold = { total -> total * 0.35f },
    )
    SwipeToDismissBox(
        state = state,
        enableDismissFromEndToStart = toggle != null,
        backgroundContent = {
            val end = state.dismissDirection == SwipeToDismissBoxValue.EndToStart
            val (color, icon, label) = when {
                end && tx.excluded -> Triple(c.accent, Icons.Outlined.Replay, "Count again")
                end -> Triple(c.near, Icons.Outlined.RemoveCircleOutline, "Not counted")
                else -> Triple(c.accent, Icons.Outlined.Edit, "Edit")
            }
            Box(Modifier.fillMaxSize().background(color).padding(horizontal = Space.L), contentAlignment = if (end) Alignment.CenterEnd else Alignment.CenterStart) {
                Row(horizontalArrangement = Arrangement.spacedBy(Space.S), verticalAlignment = Alignment.CenterVertically) {
                    Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(22.dp))
                    Text(label, style = MaterialTheme.typography.titleSmall, color = Color.White)
                }
            }
        },
    ) {
        Box(Modifier.background(c.surface)) { content() }
    }
}
