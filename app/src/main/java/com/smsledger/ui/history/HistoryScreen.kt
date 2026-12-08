package com.smsledger.ui.history

import com.smsledger.ui.components.TitleScroll
import com.smsledger.ui.components.SwipeActionRow
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.unit.dp
import com.smsledger.core.ledger.PaymentTitles
import com.smsledger.core.ledger.TransferPair
import com.smsledger.core.ledger.TransferPairs
import com.smsledger.ui.components.BigChoice
import com.smsledger.ui.components.ConnectedChoice
import com.smsledger.ui.components.LedgerChip
import com.smsledger.ui.components.rowTitle
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DateRangePicker
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDateRangePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import com.smsledger.core.money.AmountInput
import com.smsledger.core.money.formatRupees
import com.smsledger.ui.components.Emphasis
import com.smsledger.ui.components.LedgerButton
import androidx.compose.ui.graphics.Color
import com.smsledger.ui.components.GroupPosition
import com.smsledger.ui.components.RowDivider
import com.smsledger.ui.components.grouped
import com.smsledger.ui.theme.LargeTitleStyle
import com.smsledger.ui.theme.SectionStyle
import com.smsledger.ui.components.TransactionRow
import com.smsledger.ui.model.Category
import com.smsledger.ui.model.Tx
import com.smsledger.ui.model.TxKind
import com.smsledger.ui.model.dayLabel
import com.smsledger.ui.theme.LedgerTheme
import com.smsledger.ui.theme.MoneyStyles
import com.smsledger.ui.theme.Radius
import com.smsledger.ui.theme.Space
import java.time.LocalDate

private const val DAY_MS = 86_400_000L

/** The four shortcuts above the timeline. */
enum class ActivityShortcut(val label: String) { All("All"), Sent("Sent"), Received("Received"), Transfers("Transfers") }

/**
 * Everything the person has chosen on Activity. It lives above the screen so a tab switch, a tap on
 * a bank and Back all return to the same search, filters and shortcut (§1: selections persist).
 */
@Stable
class ActivityFilters {
    var query by mutableStateOf("")
    var shortcut by mutableStateOf(ActivityShortcut.All)
    /** The label SMS-backed rows carry ("HDFC ••4821"), so one account's rows can be isolated. */
    var account by mutableStateOf<String?>(null)
    var categoryName by mutableStateOf<String?>(null)
    var range by mutableStateOf<Pair<Long, Long>?>(null)

    /** Filters other than search and the shortcut: what the filter sheet controls. */
    val activeCount: Int get() = listOfNotNull(account, categoryName, range).size
    val anyActive: Boolean get() = activeCount > 0 || shortcut != ActivityShortcut.All || query.isNotBlank()

    /** Clears filters and the shortcut; the search text stays, so changing a filter never loses it. */
    fun clearFilters() { account = null; categoryName = null; range = null; shortcut = ActivityShortcut.All }

    /** Opens Activity on one account (a tapped bank on Home) without leaving older choices behind. */
    fun showOnly(accountLabel: String) { clearFilters(); query = ""; account = accountLabel }

    fun showOnly(day: LocalDate) { clearFilters(); query = ""; range = day.toEpochDay() * DAY_MS to day.toEpochDay() * DAY_MS }
}

internal fun ActivityShortcut.accepts(tx: Tx): Boolean = when (this) {
    ActivityShortcut.All -> true
    ActivityShortcut.Sent -> tx.kind == TxKind.Spend || tx.kind == TxKind.Lent
    ActivityShortcut.Received -> tx.kind == TxKind.Income
    ActivityShortcut.Transfers -> tx.kind == TxKind.Transfer
}

/**
 * Payee or amount match (§14): "swiggy" by name; "250", "₹1,250" or "250.5" by amount. A whole-rupee
 * query matches that rupee amount (₹250 and ₹250.50), never a longer number that contains it (₹1,250).
 */
internal fun Tx.matches(query: String): Boolean {
    val q = query.trim()
    if (q.isEmpty()) return true
    if (payee.contains(q, ignoreCase = true)) return true
    val digits = q.removePrefix("₹").replace(",", "").trim()
    if (digits.isEmpty() || !digits.all { it.isDigit() || it == '.' }) return false
    return if ('.' in digits) {
        val wanted = AmountInput.toPaise(digits)
        wanted == amountPaise
    } else {
        digits.toLongOrNull() == amountPaise / 100
    }
}

/**
 * Activity: a searchable timeline grouped under sticky day headings. Rows read "Paid X" / "Received from X"
 * with the time beneath and the signed amount on the right. A confirmed self-transfer is listed once in the
 * combined view; inside one account's timeline each side shows its own direction.
 */
@Composable
fun HistoryScreen(
    transactions: List<Tx>,
    categories: List<Category>,
    onTxClick: (Tx) -> Unit,
    contentPadding: PaddingValues,
    filters: ActivityFilters,
    listState: LazyListState,
    /** Confirmed self-transfers (debit leg + credit leg), so each is shown once. */
    transferPairs: List<TransferPair> = emptyList(),
    /** Accounts offered in the filter sheet. */
    accountLabels: List<String> = transactions.map { it.account }.distinct().sorted(),
    /** Jump here with only this day showing (a tapped Insights bar); [onFocusConsumed] is called once it is applied. */
    focusDay: LocalDate? = null,
    onFocusConsumed: () -> Unit = {},
) {
    val c = LedgerTheme.colors
    var pickingDates by rememberSaveable { mutableStateOf(false) }
    var filtering by rememberSaveable { mutableStateOf(false) }
    val categoryOf = { id: String? -> categories.firstOrNull { it.id == id } }
    LaunchedEffect(focusDay) {
        if (focusDay != null) {
            filters.showOnly(focusDay)
            onFocusConsumed()
        }
    }

    val byId = remember(transactions) { transactions.associateBy { it.id } }
    val partnerOf = remember(transferPairs) {
        buildMap<Long, Long> { transferPairs.forEach { put(it.out.id, it.into.id); put(it.into.id, it.out.id) } }
    }
    val hiddenLegs = remember(transferPairs) { TransferPairs.hiddenLegIds(transferPairs) }
    val oneAccount = filters.account != null

    val filtered = transactions.filter { tx ->
        val day = tx.date.toEpochDay() * DAY_MS
        // Combined view: the credit side of a paired transfer is folded into its debit side.
        (oneAccount || tx.id !in hiddenLegs) &&
            filters.shortcut.accepts(tx) &&
            tx.matches(filters.query) &&
            (filters.account == null || tx.account == filters.account) &&
            (filters.categoryName == null || categoryOf(tx.categoryId)?.name == filters.categoryName) &&
            (filters.range == null || day in filters.range!!.first..filters.range!!.second)
    }

    TitleScroll("Activity", listState)
    LazyColumn(
        Modifier.fillMaxSize(),
        state = listState,
        contentPadding = PaddingValues(bottom = contentPadding.calculateBottomPadding() + Space.L),
    ) {
        item(key = "statusBar") { Spacer(Modifier.windowInsetsTopHeight(WindowInsets.statusBars)) }
        item(key = "title") {
            Text("Activity", style = LargeTitleStyle, modifier = Modifier.padding(start = Space.Gutter, end = Space.Gutter, top = Space.XL))
        }
        item(key = "search") {
            Row(Modifier.fillMaxWidth().padding(horizontal = Space.Gutter, vertical = Space.M), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = filters.query,
                    onValueChange = { filters.query = it },
                    placeholder = { Text("Search person, merchant or amount") },
                    leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                    trailingIcon = if (filters.query.isNotEmpty()) {
                        { IconButton(onClick = { filters.query = "" }) { Icon(Icons.Outlined.Close, contentDescription = "Clear search") } }
                    } else {
                        null
                    },
                    singleLine = true,
                    shape = Radius.Control,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    colors = OutlinedTextFieldDefaults.colors(
                        unfocusedContainerColor = c.fill,
                        focusedContainerColor = c.fill,
                        unfocusedBorderColor = Color.Transparent,
                        focusedBorderColor = Color.Transparent,
                    ),
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(Space.S))
                LedgerChip(
                    label = if (filters.activeCount > 0) "Filters · ${filters.activeCount}" else "Filters",
                    selected = filters.activeCount > 0,
                    onClick = { filtering = true },
                )
            }
        }
        item(key = "shortcuts") {
            ConnectedChoice(
                ActivityShortcut.entries.map { it.label },
                filters.shortcut.ordinal,
                { filters.shortcut = ActivityShortcut.entries[it] },
                Modifier.padding(horizontal = Space.Gutter),
            )
        }
        if (filters.activeCount > 0) {
            item(key = "active") {
                FlowRow(
                    Modifier.padding(horizontal = Space.Gutter).padding(top = Space.M),
                    horizontalArrangement = Arrangement.spacedBy(Space.S),
                ) {
                    filters.account?.let { FilterToggleChip("Account", it, onOpen = {}, onClear = { filters.account = null }) }
                    filters.categoryName?.let { FilterToggleChip("Category", it, onOpen = {}, onClear = { filters.categoryName = null }) }
                    filters.range?.let { FilterToggleChip("Date", rangeLabel(it), onOpen = {}, onClear = { filters.range = null }) }
                    LedgerButton("Clear filters", { filters.clearFilters() }, emphasis = Emphasis.Text)
                }
            }
        }
        if (filtered.isEmpty()) {
            item(key = "empty") {
                Column(Modifier.padding(horizontal = Space.Gutter, vertical = Space.L), verticalArrangement = Arrangement.spacedBy(Space.S)) {
                    Text(
                        if (filters.anyActive) "No payments match." else "No payments yet. They appear here as bank SMS arrive or when you add one.",
                        style = MaterialTheme.typography.bodyLarge,
                        color = c.textSecondary,
                    )
                    if (filters.anyActive) LedgerButton("Clear filters", { filters.clearFilters(); filters.query = "" }, emphasis = Emphasis.Text)
                }
            }
        }
        filtered.groupBy { it.date }.toSortedMap(reverseOrder()).forEach { (date, dayTx) ->
            stickyHeader(key = "day-$date") { DayHeader(date, dayTx) }
            itemsIndexed(dayTx, key = { _, tx -> tx.id }) { index, tx ->
                val partner = partnerOf[tx.id]?.let(byId::get)
                Column(Modifier.grouped(GroupPosition.of(index, dayTx.size))) {
                    if (index > 0) RowDivider()
                    SwipeActionRow(tx, onEdit = { onTxClick(tx) }) {
                        TransactionRow(
                            tx,
                            categoryOf(tx.categoryId),
                            onClick = { onTxClick(tx) },
                            title = transferTitle(tx, partner, oneAccount) ?: rowTitle(tx),
                            caption = transferCaption(tx, partner, oneAccount),
                        )
                    }
                }
            }
        }
    }

    if (filtering) {
        FilterSheet(
            filters = filters,
            accountLabels = accountLabels,
            categoryNames = categories.map { it.name },
            onPickDates = { pickingDates = true },
            onDismiss = { filtering = false },
        )
    }
    if (pickingDates) {
        val pickerState = rememberDateRangePickerState(filters.range?.first, filters.range?.second)
        DatePickerDialog(
            onDismissRequest = { pickingDates = false },
            confirmButton = {
                LedgerButton("Apply", {
                    val start = pickerState.selectedStartDateMillis
                    filters.range = start?.let { it to (pickerState.selectedEndDateMillis ?: it) }
                    pickingDates = false
                }, emphasis = Emphasis.Text)
            },
            dismissButton = { LedgerButton("Cancel", { pickingDates = false }, emphasis = Emphasis.Quiet) },
        ) {
            DateRangePicker(pickerState, Modifier.weight(1f))
        }
    }
}

/** One sheet for date range, account and category; changes apply as they are made. */
@Composable
private fun FilterSheet(
    filters: ActivityFilters,
    accountLabels: List<String>,
    categoryNames: List<String>,
    onPickDates: () -> Unit,
    onDismiss: () -> Unit,
) {
    val c = LedgerTheme.colors
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = c.surface, tonalElevation = 0.dp) {
        Column(
            Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = Space.Gutter).padding(bottom = Space.L),
            verticalArrangement = Arrangement.spacedBy(Space.M),
        ) {
            Text("Filters", style = MaterialTheme.typography.titleLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.S), verticalArrangement = Arrangement.spacedBy(Space.S)) {
                FilterToggleChip("Date", filters.range?.let { rangeLabel(it) }, onOpen = onPickDates, onClear = { filters.range = null })
                DropdownFilterChip("Account", filters.account, accountLabels) { filters.account = it }
                DropdownFilterChip("Category", filters.categoryName, categoryNames) { filters.categoryName = it }
            }
            LedgerButton("Clear filters", { filters.clearFilters() }, emphasis = Emphasis.Quiet, enabled = filters.activeCount > 0 || filters.shortcut != ActivityShortcut.All)
            BigChoice("Done", onDismiss, emphasis = Emphasis.Primary)
        }
    }
}

/**
 * Title for a self-transfer: both accounts in the combined view; the direction for that account when
 * the timeline is one account's. Null for any other row.
 */
internal fun transferTitle(tx: Tx, partner: Tx?, oneAccount: Boolean): String? {
    if (tx.kind != TxKind.Transfer || partner == null) return null
    if (!oneAccount) return PaymentTitles.TRANSFER
    return if (tx.movesMoneyIn) "Transfer from ${partner.account}" else "Transfer to ${partner.account}"
}

internal fun transferCaption(tx: Tx, partner: Tx?, oneAccount: Boolean): String? {
    if (tx.kind != TxKind.Transfer || partner == null) return null
    val (from, into) = if (tx.movesMoneyIn) partner to tx else tx to partner
    return if (oneAccount) "${if (tx.movesMoneyIn) "Money in" else "Money out"} · ${tx.time}" else "${from.account} → ${into.account} · ${tx.time}"
}

private fun rangeLabel(range: Pair<Long, Long>): String {
    val start = LocalDate.ofEpochDay(range.first / DAY_MS)
    val end = LocalDate.ofEpochDay(range.second / DAY_MS)
    return if (start == end) dayLabel(start) else "${dayLabel(start)} – ${dayLabel(end)}"
}

/** Day header: date on the left, what was spent that day on the right (§7). */
@Composable
private fun DayHeader(date: LocalDate, dayTx: List<Tx>) {
    val c = LedgerTheme.colors
    val spent = dayTx.filter { it.kind == TxKind.Spend && !it.excluded }.sumOf { it.amountPaise }
    Surface(color = c.bg) {
        Row(
            Modifier.fillMaxWidth().padding(start = Space.Gutter + Space.L, end = Space.Gutter + Space.L, top = Space.L, bottom = Space.S),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(dayLabel(date).uppercase(), style = SectionStyle, color = c.textSecondary, modifier = Modifier.weight(1f))
            if (spent > 0) Text(formatRupees(spent), style = MoneyStyles.Label, color = c.textSecondary)
        }
    }
}
