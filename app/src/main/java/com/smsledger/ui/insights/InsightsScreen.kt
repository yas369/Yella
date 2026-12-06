package com.smsledger.ui.insights

import com.smsledger.ui.model.Category
import com.smsledger.ui.components.categoryGlyph
import com.smsledger.ui.components.RoundTile
import com.smsledger.ui.components.AccountGlyph
import com.smsledger.ui.components.Glyph
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.smsledger.core.ledger.DaySpend
import com.smsledger.core.ledger.InsightsSnapshot
import com.smsledger.core.ledger.MonthSummary
import com.smsledger.core.money.formatRupees
import com.smsledger.core.money.formatRupeesWhole
import com.smsledger.ui.components.GroupedSection
import com.smsledger.ui.components.RowDivider
import com.smsledger.ui.components.SectionHeader
import com.smsledger.ui.components.dayBarColor
import com.smsledger.ui.theme.LargeTitleStyle
import com.smsledger.ui.theme.LedgerTheme
import com.smsledger.ui.theme.MoneyStyles
import com.smsledger.ui.theme.Size as Dims
import com.smsledger.ui.theme.Space
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale

/** Everything the Insights tab needs, already computed. */
data class InsightsState(
    val snapshot: InsightsSnapshot,
    val limitPaise: Long,
    /** "October 2026": the month the summary, categories and accounts cover. */
    val monthName: String,
    /** "Last 7 days" for this month; "Last week of September" for a past one. */
    val weekTitle: String,
    val canGoBack: Boolean,
    val canGoForward: Boolean,
)

private val BAR_AREA_HEIGHT = 110.dp
private val BAR_LABEL_HEIGHT = 18.dp

/**
 * Insights: the last 7 days against the daily limit (tap a day to see its transactions), the month
 * at a glance, and where the money went by category and by account. A month switcher steps back
 * through earlier months. Read-only; every figure comes from `core` (Insights).
 */
@Composable
fun InsightsScreen(
    state: InsightsState,
    categoryName: (String?) -> String,
    contentPadding: PaddingValues,
    onPreviousMonth: () -> Unit,
    onNextMonth: () -> Unit,
    onDayClick: (LocalDate) -> Unit,
) {
    val snapshot = state.snapshot
    LazyColumn(Modifier.fillMaxSize(), contentPadding = contentPadding) {
        item(key = "statusBar") { Spacer(Modifier.windowInsetsTopHeight(WindowInsets.statusBars)) }
        item(key = "title") {
            Text("Insights", style = LargeTitleStyle, modifier = Modifier.padding(start = Space.Gutter, end = Space.Gutter, top = Space.XL))
        }
        item(key = "switcher") {
            MonthSwitcher(state, onPreviousMonth, onNextMonth)
        }
        item(key = "weekHeader") { SectionHeader(state.weekTitle) }
        item(key = "week") {
            GroupedSection { WeekChart(snapshot.days, state.limitPaise, onDayClick, Modifier.padding(Space.L)) }
        }
        item(key = "monthHeader") { SectionHeader(state.monthName) }
        item(key = "month") { GroupedSection { MonthRows(snapshot.month) } }
        item(key = "categoryHeader") { SectionHeader("By category") }
        item(key = "category") {
            GroupedSection {
                ShareRows(snapshot.categories.map { Share(categoryName(it.categoryId), it.spentPaise, categoryGlyph(it.categoryId?.let { id -> Category(id, categoryName(id)) })) })
            }
        }
        item(key = "accountHeader") { SectionHeader("By account") }
        item(key = "account") {
            GroupedSection {
                ShareRows(snapshot.accounts.map { Share(it.account, it.spentPaise, AccountGlyph) })
            }
        }
        item(key = "end") { Spacer(Modifier.height(Space.XXL)) }
    }
}

@Composable
private fun MonthSwitcher(state: InsightsState, onPrevious: () -> Unit, onNext: () -> Unit) {
    val c = LedgerTheme.colors
    Row(
        Modifier.fillMaxWidth().padding(horizontal = Space.Gutter, vertical = Space.S),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            "‹",
            style = MaterialTheme.typography.headlineMedium,
            color = if (state.canGoBack) c.accent else c.divider,
            modifier = Modifier
                .semantics { contentDescription = "Previous month" }
                .clickable(enabled = state.canGoBack, onClick = onPrevious)
                .defaultMinSize(minWidth = Dims.Touch, minHeight = Dims.Touch)
                .padding(horizontal = Space.M),
            textAlign = TextAlign.Center,
        )
        Text(
            state.monthName,
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center,
            modifier = Modifier.weight(1f),
        )
        Text(
            "›",
            style = MaterialTheme.typography.headlineMedium,
            color = if (state.canGoForward) c.accent else c.divider,
            modifier = Modifier
                .semantics { contentDescription = "Next month" }
                .clickable(enabled = state.canGoForward, onClick = onNext)
                .defaultMinSize(minWidth = Dims.Touch, minHeight = Dims.Touch)
                .padding(horizontal = Space.M),
            textAlign = TextAlign.Center,
        )
    }
}

/** "₹970", "₹1.2k", "₹1.1L": short enough to sit above a bar. */
private fun shortRupees(paise: Long): String {
    val rupees = paise / 100.0
    fun trim(v: Double) = String.format(Locale.ENGLISH, "%.1f", v).removeSuffix(".0")
    return when {
        rupees >= 100_000 -> "₹${trim(rupees / 100_000)}L"
        rupees >= 1_000 -> "₹${trim(rupees / 1_000)}k"
        else -> "₹${rupees.toLong()}"
    }
}

/** Seven bars with their amounts on top and the limit as a dashed line. Tap a bar to open that day in History. */
@Composable
private fun WeekChart(days: List<DaySpend>, limitPaise: Long, onDayClick: (LocalDate) -> Unit, modifier: Modifier = Modifier) {
    val c = LedgerTheme.colors
    val top = maxOf(limitPaise, days.maxOfOrNull { it.spentPaise } ?: 0L).coerceAtLeast(1L)
    val total = days.sumOf { it.spentPaise }
    val limitLine = c.textSecondary
    val chartHeight = BAR_AREA_HEIGHT + BAR_LABEL_HEIGHT
    Column(modifier) {
        Text(formatRupeesWhole(total), style = MoneyStyles.Title)
        Text("spent in 7 days, counting what uses your daily limit", style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
        Spacer(Modifier.height(Space.M))
        Box(Modifier.fillMaxWidth().height(chartHeight)) {
            Row(Modifier.fillMaxSize()) {
                days.forEach { day ->
                    val fraction = day.spentPaise.toFloat() / top
                    val dayName = day.date.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.ENGLISH)
                    Column(
                        Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .semantics { contentDescription = "$dayName ${formatRupees(day.spentPaise)}. Tap to see these transactions." }
                            .clickable { onDayClick(day.date) },
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Bottom,
                    ) {
                        if (day.spentPaise > 0) {
                            Text(
                                shortRupees(day.spentPaise),
                                style = MaterialTheme.typography.labelSmall,
                                color = c.textSecondary,
                                maxLines = 1,
                                modifier = Modifier.height(BAR_LABEL_HEIGHT),
                            )
                        }
                        Box(
                            Modifier
                                .width(22.dp)
                                .height(maxOf(2.dp, BAR_AREA_HEIGHT * fraction))
                                .background(
                                    if (day.spentPaise > 0) dayBarColor(day.spentPaise, limitPaise) else c.fill,
                                    RoundedCornerShape(4.dp),
                                ),
                        )
                    }
                }
            }
            Canvas(Modifier.fillMaxSize()) {
                val areaPx = BAR_AREA_HEIGHT.toPx()
                val y = size.height - areaPx * (limitPaise.toFloat() / top)
                drawLine(
                    limitLine,
                    Offset(0f, y),
                    Offset(size.width, y),
                    strokeWidth = 1.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 8f)),
                )
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = Space.S)) {
            days.forEachIndexed { index, day ->
                val isLast = index == days.lastIndex
                Text(
                    if (isLast && day.date == LocalDate.now()) "Today" else day.date.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.ENGLISH),
                    style = MaterialTheme.typography.labelSmall,
                    color = if (isLast) c.text else c.textSecondary,
                    fontWeight = if (isLast) FontWeight.SemiBold else FontWeight.Normal,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f),
                )
            }
        }
        Text(
            "Dashed line: your daily limit, ${formatRupees(limitPaise)}. Tap a bar for that day's transactions.",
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

private data class Share(val name: String, val paise: Long, val glyph: Glyph)

/** Rows of name, amount and share of the total, each with a thin bar scaled to the largest row. */
@Composable
private fun ShareRows(rows: List<Share>) {
    if (rows.isEmpty()) {
        Text(
            "Nothing spent this month.",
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
            Row(Modifier.fillMaxWidth().padding(horizontal = Space.L, vertical = Space.M), verticalAlignment = Alignment.CenterVertically) {
                RoundTile(row.glyph, size = 36.dp)
                Spacer(Modifier.width(Space.M))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Space.S)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(row.name, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                        Text("${formatRupeesWhole(row.paise)} · ${row.paise * 100 / total}%", style = MoneyStyles.Label, color = LedgerTheme.colors.textSecondary)
                    }
                    ShareBar(row.paise.toFloat() / largest)
                }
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
