package com.smsledger.ui.insights

import androidx.compose.foundation.lazy.rememberLazyListState
import com.smsledger.ui.components.TitleScroll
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import com.smsledger.ui.components.Chevron
import com.smsledger.ui.components.ConnectedChoice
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
import com.smsledger.core.ledger.PeriodKind
import com.smsledger.core.ledger.PeriodSummary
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
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

/** Everything the Insights tab needs, already computed. */
data class InsightsState(
    val summary: PeriodSummary,
    val limitPaise: Long,
    val canGoBack: Boolean,
    val canGoForward: Boolean,
)

/** "30 Nov – 6 Dec 2026" or "1 – 31 Dec 2026": the dates a period covers, written out. */
internal fun periodDates(start: LocalDate, end: LocalDate): String {
    val day = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)
    val full = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)
    return when {
        start.year != end.year -> "${start.format(full)} – ${end.format(full)}"
        start.month == end.month -> "${start.dayOfMonth} – ${end.format(full)}"
        else -> "${start.format(day)} – ${end.format(full)}"
    }
}

private fun periodNoun(kind: PeriodKind) = if (kind == PeriodKind.Week) "week" else "month"

private val BAR_AREA_HEIGHT = 110.dp
private val BAR_LABEL_HEIGHT = 18.dp

/**
 * Insights: Week or Month (calendar periods with their dates written out), a daily spending chart with
 * the daily limit marked, spent / received / daily average, and where the money went by category and
 * account. Totals, bars and rows are all computed from the same debits in `core` (PeriodInsights), so
 * they reconcile. Tap a day to see the payments behind it.
 */
@Composable
fun InsightsScreen(
    state: InsightsState,
    kind: PeriodKind,
    onKind: (PeriodKind) -> Unit,
    categoryName: (String?) -> String,
    contentPadding: PaddingValues,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onDayClick: (LocalDate) -> Unit,
    onChooseCategories: () -> Unit = {},
) {
    val s = state.summary
    val c = LedgerTheme.colors
    var showValues by rememberSaveable { mutableStateOf(false) }
    val listState = rememberLazyListState()
    TitleScroll("Insights", listState)
    LazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = contentPadding) {
        item(key = "statusBar") { Spacer(Modifier.windowInsetsTopHeight(WindowInsets.statusBars)) }
        item(key = "title") {
            Text("Insights", style = LargeTitleStyle, modifier = Modifier.padding(start = Space.Gutter, end = Space.Gutter, top = Space.XL))
        }
        item(key = "kind") {
            ConnectedChoice(
                listOf("Week", "Month"),
                kind.ordinal,
                { onKind(PeriodKind.entries[it]) },
                Modifier.padding(horizontal = Space.Gutter, vertical = Space.S),
            )
        }
        item(key = "switcher") { PeriodSwitcher(state, kind, onPrevious, onNext) }
        item(key = "chartHeader") { SectionHeader("Spent each day") }
        item(key = "chart") {
            GroupedSection {
                DayChart(s, state.limitPaise, kind, onDayClick, Modifier.padding(Space.L))
                RowDivider()
                Text(
                    if (showValues) "Hide daily amounts" else "Show daily amounts",
                    style = MaterialTheme.typography.bodyLarge,
                    color = c.accent,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { showValues = !showValues }
                        .defaultMinSize(minHeight = Dims.Touch)
                        .padding(horizontal = Space.L, vertical = Space.M),
                )
                if (showValues) {
                    // The same numbers as the bars, as text: small amounts and screen readers are covered.
                    val values = s.days.filter { it.spentPaise > 0 }
                    Column(Modifier.padding(horizontal = Space.L).padding(bottom = Space.M)) {
                        if (values.isEmpty()) {
                            Text("Nothing spent in this ${periodNoun(kind)}.", style = MaterialTheme.typography.bodyMedium, color = c.textSecondary)
                        }
                        values.forEach { day ->
                            Row(
                                Modifier.fillMaxWidth().clickable { onDayClick(day.date) }.defaultMinSize(minHeight = Dims.Touch),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(day.date.format(DateTimeFormatter.ofPattern("EEE, d MMM", Locale.ENGLISH)), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                                Text(formatRupees(day.spentPaise), style = MoneyStyles.Row)
                            }
                        }
                    }
                }
            }
        }
        item(key = "summaryHeader") { SectionHeader("This ${periodNoun(kind)}") }
        item(key = "summary") {
            GroupedSection {
                ValueRow(
                    "Spent",
                    formatRupeesWhole(s.spentPaise),
                    "Previous ${periodNoun(kind)} (${periodDates(s.previous.start, s.previous.end)}): ${formatRupeesWhole(s.previous.spentPaise)}",
                )
                RowDivider()
                ValueRow("Received", formatRupeesWhole(s.receivedPaise))
                RowDivider()
                ValueRow(
                    "Daily average",
                    formatRupeesWhole(s.dailyAveragePaise),
                    "Spent ÷ ${s.daysCounted} ${if (s.daysCounted == 1) "day" else "days"}" + if (s.daysCounted < s.days.size) " so far" else "",
                )
            }
        }
        if (s.allUncategorised) {
            item(key = "choose") {
                GroupedSection(Modifier.padding(top = Space.L)) {
                    Row(
                        Modifier.fillMaxWidth().clickable(onClick = onChooseCategories).defaultMinSize(minHeight = Dims.Row).padding(horizontal = Space.L, vertical = Space.M),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("Choose categories for recent payments", style = MaterialTheme.typography.bodyLarge, color = c.accent, modifier = Modifier.weight(1f))
                        Chevron()
                    }
                }
            }
        }
        item(key = "categoryHeader") { SectionHeader("By category") }
        item(key = "category") {
            GroupedSection {
                ShareRows(
                    s.categories.map { Share(categoryName(it.categoryId), it.spentPaise, categoryGlyph(it.categoryId?.let { id -> Category(id, categoryName(id)) })) },
                    emptyText = "Nothing spent in this ${periodNoun(kind)}.",
                )
            }
        }
        item(key = "accountHeader") { SectionHeader("By account") }
        item(key = "account") {
            GroupedSection {
                ShareRows(s.accounts.map { Share(it.account, it.spentPaise, AccountGlyph) }, emptyText = "Nothing spent in this ${periodNoun(kind)}.")
            }
        }
        item(key = "end") { Spacer(Modifier.height(Space.XXL)) }
    }
}

/** "‹  30 Nov – 6 Dec 2026  ›" with "Calendar week" beneath, so a week is never mistaken for a rolling seven days. */
@Composable
private fun PeriodSwitcher(state: InsightsState, kind: PeriodKind, onPrevious: () -> Unit, onNext: () -> Unit) {
    val c = LedgerTheme.colors
    val period = state.summary.period
    Row(Modifier.fillMaxWidth().padding(horizontal = Space.Gutter, vertical = Space.S), verticalAlignment = Alignment.CenterVertically) {
        Text(
            "‹",
            style = MaterialTheme.typography.headlineMedium,
            color = if (state.canGoBack) c.accent else c.divider,
            modifier = Modifier
                .semantics { contentDescription = "Previous ${periodNoun(kind)}" }
                .clickable(enabled = state.canGoBack, onClick = onPrevious)
                .defaultMinSize(minWidth = Dims.Touch, minHeight = Dims.Touch)
                .padding(horizontal = Space.M),
            textAlign = TextAlign.Center,
        )
        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(periodDates(period.start, period.end), style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
            Text(if (kind == PeriodKind.Week) "Calendar week, Monday to Sunday" else "Calendar month", style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
        }
        Text(
            "›",
            style = MaterialTheme.typography.headlineMedium,
            color = if (state.canGoForward) c.accent else c.divider,
            modifier = Modifier
                .semantics { contentDescription = "Next ${periodNoun(kind)}" }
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

/**
 * One bar per day with the daily limit as a dashed, labelled line. Weeks print each amount above its bar;
 * months are too dense for that, so amounts are read from "Show daily amounts" or by tapping a bar. Every
 * non-empty day keeps a visible minimum height, so a single large payment never hides the small ones.
 */
@Composable
private fun DayChart(summary: PeriodSummary, limitPaise: Long, kind: PeriodKind, onDayClick: (LocalDate) -> Unit, modifier: Modifier = Modifier) {
    val c = LedgerTheme.colors
    val days = summary.days
    val top = maxOf(limitPaise, days.maxOfOrNull { it.spentPaise } ?: 0L).coerceAtLeast(1L)
    val limitLine = c.textSecondary
    val chartHeight = BAR_AREA_HEIGHT + BAR_LABEL_HEIGHT
    val today = LocalDate.now()
    val description = days.joinToString("; ") { "${it.date.format(DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.ENGLISH))} ${formatRupees(it.spentPaise)}" }
    Column(modifier) {
        Text(formatRupeesWhole(summary.spentPaise), style = MoneyStyles.Title)
        Text(
            "spent ${periodDates(summary.period.start, summary.period.end)}",
            style = MaterialTheme.typography.bodySmall,
            color = c.textSecondary,
        )
        Spacer(Modifier.height(Space.M))
        Box(Modifier.fillMaxWidth().height(chartHeight).semantics { contentDescription = "Daily spending. $description" }) {
            Row(Modifier.fillMaxSize()) {
                days.forEach { day ->
                    val fraction = day.spentPaise.toFloat() / top
                    val future = day.date.isAfter(today)
                    Column(
                        Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clickable(enabled = !future) { onDayClick(day.date) },
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Bottom,
                    ) {
                        if (kind == PeriodKind.Week && day.spentPaise > 0) {
                            Text(shortRupees(day.spentPaise), style = MaterialTheme.typography.labelSmall, color = c.textSecondary, maxLines = 1, modifier = Modifier.height(BAR_LABEL_HEIGHT))
                        }
                        Box(
                            Modifier
                                .fillMaxWidth(if (kind == PeriodKind.Week) 0.6f else 0.7f)
                                .widthIn(max = 22.dp)
                                .height(if (day.spentPaise > 0) maxOf(3.dp, BAR_AREA_HEIGHT * fraction) else 2.dp)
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
                drawLine(limitLine, Offset(0f, y), Offset(size.width, y), strokeWidth = 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 8f)))
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = Space.S)) {
            days.forEachIndexed { index, day ->
                val isToday = day.date == today
                // Weeks label every day; months label the 1st, 8th, 15th, 22nd and 29th so labels never collide.
                val label = when {
                    kind == PeriodKind.Week -> if (isToday) "Today" else day.date.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.ENGLISH)
                    index % 7 == 0 -> day.date.dayOfMonth.toString()
                    else -> ""
                }
                Text(
                    label,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (isToday) c.text else c.textSecondary,
                    fontWeight = if (isToday) FontWeight.SemiBold else FontWeight.Normal,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.weight(1f),
                )
            }
        }
        Text(
            "Dashed line: your daily limit, ${formatRupees(limitPaise)}. Tap a day for its payments.",
            style = MaterialTheme.typography.bodySmall,
            color = c.textSecondary,
            modifier = Modifier.padding(top = Space.S),
        )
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
private fun ShareRows(rows: List<Share>, emptyText: String = "Nothing spent.") {
    if (rows.isEmpty()) {
        Text(
            emptyText,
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
