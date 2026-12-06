package com.smsledger.ui.insights

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.smsledger.core.ledger.DaySpend
import com.smsledger.core.ledger.InsightsSnapshot
import com.smsledger.core.ledger.MonthSummary
import com.smsledger.core.limit.WARNING_FRACTION
import com.smsledger.core.money.formatRupees
import com.smsledger.core.money.formatRupeesWhole
import com.smsledger.ui.components.GroupedSection
import com.smsledger.ui.components.RowDivider
import com.smsledger.ui.components.SectionHeader
import com.smsledger.ui.theme.LargeTitleStyle
import com.smsledger.ui.theme.LedgerTheme
import com.smsledger.ui.theme.MoneyStyles
import com.smsledger.ui.theme.Size as Dims
import com.smsledger.ui.theme.Space
import java.time.format.TextStyle
import java.util.Locale

/** Everything the Insights tab needs, already computed. */
data class InsightsState(
    val snapshot: InsightsSnapshot,
    val limitPaise: Long,
    /** "October": the month the summary, categories and accounts cover. */
    val monthName: String,
)

private const val CHART_HEIGHT_DP = 120

/**
 * Insights: the last 7 days against the daily limit, the month at a glance, and where the money
 * went by category and by account. Read-only; every figure comes from `core` (Insights).
 */
@Composable
fun InsightsScreen(state: InsightsState, categoryName: (String?) -> String, contentPadding: PaddingValues) {
    val snapshot = state.snapshot
    LazyColumn(Modifier.fillMaxSize(), contentPadding = contentPadding) {
        item(key = "statusBar") { Spacer(Modifier.windowInsetsTopHeight(WindowInsets.statusBars)) }
        item(key = "title") {
            Text("Insights", style = LargeTitleStyle, modifier = Modifier.padding(start = Space.Gutter, end = Space.Gutter, top = Space.XL))
        }
        item(key = "weekHeader") { SectionHeader("Last 7 days") }
        item(key = "week") {
            GroupedSection { WeekChart(snapshot.days, state.limitPaise, Modifier.padding(Space.L)) }
        }
        item(key = "monthHeader") { SectionHeader(state.monthName) }
        item(key = "month") { GroupedSection { MonthRows(snapshot.month) } }
        item(key = "categoryHeader") { SectionHeader("By category") }
        item(key = "category") {
            GroupedSection {
                ShareRows(snapshot.categories.map { Share(categoryName(it.categoryId), it.spentPaise) })
            }
        }
        item(key = "accountHeader") { SectionHeader("By account") }
        item(key = "account") {
            GroupedSection {
                ShareRows(snapshot.accounts.map { Share(it.account, it.spentPaise) })
            }
        }
        item(key = "end") { Spacer(Modifier.height(Space.XXL)) }
    }
}

/** Seven bars, one per day, coloured by how close the day came to the limit, with the limit as a dashed line. */
@Composable
private fun WeekChart(days: List<DaySpend>, limitPaise: Long, modifier: Modifier = Modifier) {
    val c = LedgerTheme.colors
    val top = maxOf(limitPaise, days.maxOfOrNull { it.spentPaise } ?: 0L).coerceAtLeast(1L)
    val total = days.sumOf { it.spentPaise }
    val description = "Spent in the last 7 days, " + days.joinToString(", ") {
        "${it.date.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.ENGLISH)} ${formatRupeesWhole(it.spentPaise)}"
    } + ". Daily limit ${formatRupees(limitPaise)}."
    Column(modifier.clearAndSetSemantics { contentDescription = description }) {
        Text(formatRupeesWhole(total), style = MoneyStyles.Title)
        Text("spent in 7 days, counting what uses your daily limit", style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
        Spacer(Modifier.height(Space.M))
        val track = c.fill
        val limitLine = c.textSecondary
        Canvas(Modifier.fillMaxWidth().height(CHART_HEIGHT_DP.dp)) {
            val slot = size.width / days.size
            val barWidth = slot * 0.5f
            val round = CornerRadius(4.dp.toPx())
            days.forEachIndexed { index, day ->
                val x = index * slot + (slot - barWidth) / 2
                val height = size.height * (day.spentPaise.toFloat() / top)
                if (height <= 0f) {
                    val stub = 2.dp.toPx()
                    drawRoundRect(track, Offset(x, size.height - stub), Size(barWidth, stub), round)
                } else {
                    val color = when {
                        day.spentPaise > limitPaise -> c.over
                        day.spentPaise >= limitPaise * WARNING_FRACTION -> c.near
                        else -> c.accent
                    }
                    drawRoundRect(color, Offset(x, size.height - height), Size(barWidth, height), round)
                }
            }
            val limitY = size.height * (1f - limitPaise.toFloat() / top)
            drawLine(
                limitLine,
                Offset(0f, limitY),
                Offset(size.width, limitY),
                strokeWidth = 1.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 8f)),
            )
        }
        Row(Modifier.fillMaxWidth().padding(top = Space.S)) {
            days.forEachIndexed { index, day ->
                val isToday = index == days.lastIndex
                Text(
                    if (isToday) "Today" else day.date.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.ENGLISH),
                    style = MaterialTheme.typography.labelSmall,
                    color = if (isToday) c.text else c.textSecondary,
                    fontWeight = if (isToday) FontWeight.SemiBold else FontWeight.Normal,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f),
                )
            }
        }
        Text(
            "Dashed line: your daily limit, ${formatRupees(limitPaise)}",
            style = MaterialTheme.typography.bodySmall,
            color = c.textSecondary,
            modifier = Modifier.padding(top = Space.S),
        )
    }
}

@Composable
private fun MonthRows(month: MonthSummary) {
    Column {
        ValueRow("Spent", formatRupeesWhole(month.spentPaise), "Last month ${formatRupeesWhole(month.lastMonthSpentPaise)}")
        RowDivider()
        ValueRow("Received", formatRupeesWhole(month.receivedPaise))
        RowDivider()
        ValueRow("Daily average", formatRupeesWhole(month.dailyAveragePaise))
    }
}

@Composable
private fun ValueRow(label: String, value: String, secondary: String? = null) {
    Row(
        Modifier.fillMaxWidth().defaultMinSize(minHeight = Dims.Row).padding(horizontal = Space.L, vertical = Space.M),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyLarge)
            if (secondary != null) {
                Text(secondary, style = MaterialTheme.typography.bodySmall, color = LedgerTheme.colors.textSecondary)
            }
        }
        Text(value, style = MoneyStyles.Row)
    }
}

private data class Share(val name: String, val paise: Long)

/** Rows of name, amount and share of the total, each with a thin bar scaled to the largest row. */
@Composable
private fun ShareRows(rows: List<Share>) {
    if (rows.isEmpty()) {
        Text(
            "Nothing spent yet this month.",
            style = MaterialTheme.typography.bodyLarge,
            color = LedgerTheme.colors.textSecondary,
            modifier = Modifier.padding(Space.L),
        )
        return
    }
    val total = rows.sumOf { it.paise }.coerceAtLeast(1L)
    val largest = rows.maxOf { it.paise }.coerceAtLeast(1L)
    Column {
        rows.forEachIndexed { index, row ->
            if (index > 0) RowDivider()
            Column(Modifier.fillMaxWidth().padding(horizontal = Space.L, vertical = Space.M), verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(Space.S)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(row.name, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                    Text("${formatRupeesWhole(row.paise)} · ${row.paise * 100 / total}%", style = MoneyStyles.Label, color = LedgerTheme.colors.textSecondary)
                }
                ShareBar(row.paise.toFloat() / largest)
            }
        }
    }
}

@Composable
private fun ShareBar(fraction: Float) {
    val track = LedgerTheme.colors.fill
    val fill = LedgerTheme.colors.accent
    Canvas(Modifier.fillMaxWidth().height(Dims.Bar)) {
        val round = CornerRadius(size.height / 2)
        drawRoundRect(track, cornerRadius = round)
        drawRoundRect(fill, Offset.Zero, Size(size.width * fraction.coerceIn(0f, 1f), size.height), round)
    }
}
