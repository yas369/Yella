package com.smsledger.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.smsledger.core.ledger.DaySpend
import com.smsledger.core.limit.WARNING_FRACTION
import com.smsledger.core.money.formatRupeesWhole
import com.smsledger.ui.theme.LedgerTheme
import com.smsledger.ui.theme.Space
import java.time.format.TextStyle
import java.util.Locale

/** A day's bar colour by how close it came to the limit, the same rule as the hero: accent, near, over. */
@Composable
fun dayBarColor(spentPaise: Long, limitPaise: Long): Color {
    val c = LedgerTheme.colors
    return when {
        spentPaise > limitPaise -> c.over
        spentPaise >= limitPaise * WARNING_FRACTION -> c.near
        else -> c.accent
    }
}

/** Seven small bars with weekday initials: Home's glance at the week. Bars share one scale, the larger of the limit and the biggest day. */
@Composable
fun WeekStrip(days: List<DaySpend>, limitPaise: Long, modifier: Modifier = Modifier) {
    val c = LedgerTheme.colors
    val top = maxOf(limitPaise, days.maxOfOrNull { it.spentPaise } ?: 0L).coerceAtLeast(1L)
    val track = c.fill
    val colors = days.map { dayBarColor(it.spentPaise, limitPaise) }
    val description = "Last 7 days: " + days.joinToString(", ") {
        "${it.date.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.ENGLISH)} ${formatRupeesWhole(it.spentPaise)}"
    }
    Column(modifier.clearAndSetSemantics { contentDescription = description }) {
        Canvas(Modifier.fillMaxWidth().height(44.dp)) {
            val slot = size.width / days.size
            val barWidth = slot * 0.45f
            val round = CornerRadius(3.dp.toPx())
            days.forEachIndexed { index, day ->
                val x = index * slot + (slot - barWidth) / 2
                val height = size.height * (day.spentPaise.toFloat() / top)
                if (height <= 0f) {
                    val stub = 2.dp.toPx()
                    drawRoundRect(track, Offset(x, size.height - stub), Size(barWidth, stub), round)
                } else {
                    drawRoundRect(colors[index], Offset(x, size.height - height), Size(barWidth, height), round)
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = Space.XS)) {
            days.forEachIndexed { index, day ->
                val today = index == days.lastIndex
                Text(
                    day.date.dayOfWeek.getDisplayName(TextStyle.NARROW, Locale.ENGLISH),
                    style = MaterialTheme.typography.labelSmall,
                    color = if (today) c.text else c.textSecondary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}
