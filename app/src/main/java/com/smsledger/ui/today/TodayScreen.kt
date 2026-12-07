package com.smsledger.ui.today

import com.smsledger.ui.components.TitleScroll
import com.smsledger.ui.components.SwipeActionRow
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.runtime.getValue
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.layout.width
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import com.smsledger.core.ledger.AccountBalances
import com.smsledger.core.money.formatRupees
import com.smsledger.ui.components.Emphasis
import com.smsledger.ui.components.LedgerButton
import com.smsledger.ui.model.AccountRow
import com.smsledger.ui.model.dayLabel
import java.time.LocalDateTime
import java.util.Locale
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import com.smsledger.core.ledger.DaySpend
import com.smsledger.core.limit.LimitStatus
import com.smsledger.ui.components.Chevron
import com.smsledger.ui.components.GroupPosition
import com.smsledger.ui.components.GroupedSection
import com.smsledger.ui.components.RowDivider
import com.smsledger.ui.components.SectionHeader
import com.smsledger.ui.components.TransactionRow
import com.smsledger.ui.components.grouped
import com.smsledger.ui.model.Category
import com.smsledger.ui.model.Tx
import com.smsledger.ui.theme.LargeTitleStyle
import com.smsledger.ui.theme.LedgerTheme
import com.smsledger.ui.theme.SectionStyle
import com.smsledger.ui.theme.Size
import com.smsledger.ui.theme.Space
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/** Home shows the three most recent payments, then "See all activity". */
const val RECENT_ROWS = 3

/** Everything Home needs, already computed. */
data class TodayState(
    val status: LimitStatus,
    val spentPaise: Long,
    val limitPaise: Long,
    /** Newest first; Home shows the first [RECENT_ROWS]. */
    val recent: List<Tx>,
    val needsCount: Int,
    val monthSpentPaise: Long,
    /** Manual mode or SMS access revoked: Home shows one "Turn on" row (design.md §9). */
    val captureOff: Boolean = false,
    /** The last 7 days, oldest first, for the small week strip. */
    val week: List<DaySpend> = emptyList(),
    /** "Biggest today: ₹1,970 · UPI payment", shown only when over the limit. */
    val overExplanation: String? = null,
    /** Things still to do after install; the card disappears when the list is empty. */
    val setup: List<SetupStep> = emptyList(),
    /** Every confirmed account with its own balance, in the order the user confirmed them. */
    val accounts: List<AccountRow> = emptyList(),
    /** Accounts found but not confirmed yet; Home offers "Confirm accounts" when this is above zero. */
    val unconfirmedAccounts: Int = 0,
    /** Specific outstanding review actions ("Confirm 2 accounts"), only groups that have work. */
    val reviewGroups: List<ReviewGroup> = emptyList(),
    /** True when nothing has been added or detected yet: Home explains how to start. */
    val fresh: Boolean = false,
    /** False in the offline build, which has no SMS capture to turn on. */
    val smsAvailable: Boolean = true,
)

/** One actionable group in Review: a label that says what to do, and how many items it holds. */
data class ReviewGroup(val kind: ReviewKind, val label: String, val count: Int)

enum class ReviewKind { ConfirmAccounts, PossibleTransfers, Categorise, Unreadable, Other }

enum class SetupTarget { Needs, History }

/** One line of the "Finish setting up" card. */
data class SetupStep(val title: String, val subtitle: String, val target: SetupTarget)

/**
 * Home (design.md §7), top to bottom: the date and large title, the day's answer in its own
 * section, a section with the month and the review entry, then recent rows as one section.
 */
@Composable
fun TodayScreen(
    state: TodayState,
    categoryOf: (String?) -> Category?,
    onOpenNeeds: () -> Unit,
    onOpenHistory: () -> Unit,
    onTxClick: (Tx) -> Unit,
    listState: LazyListState,
    contentPadding: PaddingValues,
    onTurnOnCapture: () -> Unit = {},
    onOpenInsights: () -> Unit = {},
    onAdd: () -> Unit = {},
    onAccountClick: (AccountRow) -> Unit = {},
    onOpenBudgets: () -> Unit = {},
    onOpenReview: (ReviewKind) -> Unit = {},
    onConfirmAccounts: () -> Unit = {},
) {
    val today = LocalDate.now()
    val c = LedgerTheme.colors
    
    TitleScroll("Home", listState)
    LazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = contentPadding) {
        item(key = "statusBar") { Spacer(Modifier.windowInsetsTopHeight(WindowInsets.statusBars)) }
        item(key = "title") {
            Row(
                Modifier.fillMaxWidth().padding(start = Space.Gutter, end = Space.Gutter, top = Space.L, bottom = Space.M),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        today.format(DateTimeFormatter.ofPattern("EEEE, d MMMM")).uppercase(),
                        style = SectionStyle.copy(fontWeight = FontWeight.SemiBold),
                        color = c.textSecondary,
                    )
                    Text("Home", style = LargeTitleStyle, color = c.text)
                }

            }
        }
        item(key = "spending") { SpendingRing(state, onOpenBudgets) }
        // Accounts first: the first thing on screen is where the money is.
        item(key = "accountsHeader") { SectionHeader("Accounts") }
        if (state.accounts.isEmpty()) {
            item(key = "accountsEmpty") {
                GroupedSection {
                    Column(Modifier.padding(Space.L), verticalArrangement = Arrangement.spacedBy(Space.S)) {
                        Text(
                            if (state.fresh) "No accounts yet" else "No confirmed accounts",
                            style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                        )
                        Text(
                            when {
                                state.unconfirmedAccounts > 0 -> "Yella found ${state.unconfirmedAccounts} ${if (state.unconfirmedAccounts == 1) "account" else "accounts"} in your bank messages. Confirm the ones that are yours."
                                !state.smsAvailable -> "Add a payment by hand with the + button. This build does not read bank SMS."
                                state.captureOff -> "Add a payment by hand with the + button, or turn on bank SMS to fill this in automatically."
                                else -> "Accounts appear here once bank SMS arrive, or you can add a payment by hand with the + button."
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = c.textSecondary,
                        )
                        if (state.unconfirmedAccounts > 0) LedgerButton("Confirm accounts", onConfirmAccounts, emphasis = Emphasis.Primary)
                        else if (state.captureOff) LedgerButton("Turn on bank SMS", onTurnOnCapture, emphasis = Emphasis.Outline)
                    }
                }
            }
        } else {
            item(key = "accountCarousel") {
                val pager = rememberPagerState(pageCount = { state.accounts.size })
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    HorizontalPager(
                        state = pager,
                        contentPadding = PaddingValues(horizontal = Space.Gutter),
                        pageSpacing = Space.S,
                        key = { state.accounts[it].key },
                    ) { page ->
                        val row = state.accounts[page]
                        GroupedSection { AccountBalanceRow(row, onClick = { onAccountClick(row) }) }
                    }
                    if (state.accounts.size > 1) Text(
                        "${pager.currentPage + 1} of ${state.accounts.size}",
                        style = MaterialTheme.typography.labelMedium,
                        color = c.textSecondary,
                    )
                }
            }
            if (state.unconfirmedAccounts > 0) {
                item(key = "confirmAccounts") {
                    Text(
                        "Confirm accounts (${state.unconfirmedAccounts} found)",
                        style = MaterialTheme.typography.bodyLarge,
                        color = c.accent,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(onClick = onConfirmAccounts)
                            .defaultMinSize(minHeight = Size.Touch)
                            .padding(horizontal = Space.Gutter + Space.L, vertical = Space.M),
                    )
                }
            }
        }
        // Specific, answerable review actions; only groups that have work, each opening one decision.
        if (state.reviewGroups.isNotEmpty()) {
            item(key = "review") {
                Column {
                    SectionHeader("Needs your answer")
                    GroupedSection {
                        state.reviewGroups.forEachIndexed { index, group ->
                            if (index > 0) RowDivider()
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clickable { onOpenReview(group.kind) }
                                    .defaultMinSize(minHeight = Size.Row)
                                    .padding(horizontal = Space.L, vertical = Space.M),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(group.label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                                Chevron()
                            }
                        }
                    }
                }
            }
        }
        if (state.captureOff && state.accounts.isNotEmpty()) {
            item(key = "captureOff") {
                GroupedSection(Modifier.padding(top = Space.L)) {
                    Text(
                        "Automatic capture is off · Turn on",
                        style = MaterialTheme.typography.bodyLarge,
                        color = c.accent,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(onClick = onTurnOnCapture)
                            .defaultMinSize(minHeight = Size.Row)
                            .padding(horizontal = Space.L, vertical = Space.L),
                    )
                }
            }
        }
        item(key = "recentHeader") { SectionHeader("Recent payments") }
        val recent = state.recent.filterNot { it.excluded }.sortedByDescending { it.at }.take(RECENT_ROWS)
        if (recent.isEmpty()) {
            item(key = "empty") {
                GroupedSection {
                    Text(
                        if (state.captureOff) "No transactions yet. Tap + to add one." else "No transactions yet. They'll appear here as bank SMS arrive.",
                        style = MaterialTheme.typography.bodyLarge,
                        color = c.textSecondary,
                        modifier = Modifier.padding(Space.L),
                    )
                }
            }
        } else {
            // The rows and "See all" read as one section: only its outer corners are rounded.
            itemsIndexed(recent, key = { _, tx -> tx.id }) { index, tx ->
                Column(Modifier.animateItem().grouped(GroupPosition.of(index, recent.size + 1))) {
                    if (index > 0) RowDivider()
                    SwipeActionRow(tx, onEdit = { onTxClick(tx) }) {
                        TransactionRow(tx, categoryOf(tx.categoryId), onClick = { onTxClick(tx) }, showDay = true)
                    }
                }
            }
            item(key = "seeAll") {
                Column(Modifier.grouped(GroupPosition.Last)) {
                    RowDivider()
                    Text(
                        "See all activity",
                        style = MaterialTheme.typography.bodyLarge,
                        color = c.accent,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(onClick = onOpenHistory)
                            .defaultMinSize(minHeight = Size.Touch)
                            .padding(horizontal = Space.L, vertical = Space.M),
                    )
                }
            }
        }
        // Room for the quick-action dock so it never covers the last row.
        item(key = "fabSpace") { Spacer(Modifier.height(Size.Row + Space.XXL)) }
    }
}

/** One account: the bank's name and masked digits on the left, the balance right-aligned, and in words where it came from. */
@Composable
private fun AccountBalanceRow(row: AccountRow, onClick: () -> Unit) {
    val c = LedgerTheme.colors
    val balance = row.balance
    val basis = AccountBalances.basisLabel(balance)
    val updated = balance.asOf?.let { " · ${updatedLabel(it)}" }.orEmpty()
    val amount = balance.paise?.let { formatRupees(it) }
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClickLabel = "Show ${row.label} activity", onClick = onClick)
            .defaultMinSize(minHeight = Size.Row)
            .padding(horizontal = Space.L, vertical = Space.M)
            .semantics(mergeDescendants = true) {
                contentDescription = "${row.label}. ${amount ?: "Balance unavailable"}. $basis$updated"
            },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(row.label, style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                if (amount == null) "Balance unavailable" else "$basis$updated",
                style = MaterialTheme.typography.bodySmall,
                color = c.textSecondary,
            )
        }
        Spacer(Modifier.width(Space.M))
        if (amount != null) {
            Text(
                amount,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum"),
                textAlign = TextAlign.End,
                maxLines = 1,
            )
        }
    }
}

/** A short update stamp: "today 9:12 am", "yesterday", or "3 Dec". */
internal fun updatedLabel(at: LocalDateTime, today: LocalDate = LocalDate.now()): String = when (at.toLocalDate()) {
    today -> "today ${at.format(DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH)).lowercase(Locale.ENGLISH)}"
    today.minusDays(1) -> "yesterday"
    else -> dayLabel(at.toLocalDate(), today)
}

@Composable
private fun SpendingRing(state: TodayState, onClick: () -> Unit) {
    val colors = LedgerTheme.colors
    val hasLimit = state.limitPaise > 0
    val ratio = if (hasLimit) (state.spentPaise.toDouble() / state.limitPaise).toFloat().coerceIn(0f, 1f) else 0f
    val animationsOn = com.smsledger.ui.components.rememberAnimationsOn()
    val animated by animateFloatAsState(ratio, animationSpec = if (animationsOn) androidx.compose.animation.core.spring() else androidx.compose.animation.core.snap(), label = "daily spending")
    val green = Color(0xFF32A66B)
    val amber = Color(0xFFE8AA35)
    val red = Color(0xFFE55050)
    val tint = when {
        ratio <= .7f -> green
        ratio <= .85f -> lerp(green, amber, (ratio - .7f) / .15f)
        else -> lerp(amber, red, (ratio - .85f) / .15f)
    }
    Column(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = Space.L),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Space.S),
    ) {
        Box(Modifier.size(224.dp), contentAlignment = Alignment.Center) {
            Canvas(Modifier.size(210.dp)) {
                val stroke = Stroke(width = 12.dp.toPx(), cap = StrokeCap.Round)
                drawArc(colors.divider, -90f, 360f, false, style = stroke)
                if (hasLimit) drawArc(tint, -90f, maxOf(1f, animated * 360f), false, style = stroke)
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(horizontal = 35.dp)) {
                Text("Spent today", style = MaterialTheme.typography.bodyMedium, color = colors.textSecondary)
                Text(formatRupees(state.spentPaise), style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center)
                if (hasLimit) Text("of ${formatRupees(state.limitPaise)}", color = colors.textSecondary)
            }
        }
        Text(
            if (!hasLimit) "Set daily limit" else if (state.spentPaise > state.limitPaise)
                "${formatRupees(state.spentPaise - state.limitPaise)} over limit"
            else "${formatRupees(state.limitPaise - state.spentPaise)} remaining",
            color = if (hasLimit) tint else colors.accent,
        )
    }
}
