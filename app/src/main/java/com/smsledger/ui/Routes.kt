package com.smsledger.ui

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyListState
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import com.smsledger.CrashLog
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import com.smsledger.widget.LedgerWidgetReceiver
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.smsledger.core.limit.LimitLevel
import com.smsledger.core.limit.limitStatus
import com.smsledger.core.money.formatRupees
import com.smsledger.BuildConfig
import com.smsledger.data.LedgerStore
import com.smsledger.sms.SmsAccess
import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.remember
import com.smsledger.notify.LedgerNotifications
import com.smsledger.ui.history.ActivityFilters
import com.smsledger.ui.history.HistoryScreen
import com.smsledger.ui.insights.InsightsScreen
import com.smsledger.ui.insights.InsightsState
import com.smsledger.ui.model.AccountRow
import com.smsledger.ui.model.Category
import com.smsledger.ui.model.NeedsItem
import com.smsledger.ui.needs.NeedsActions
import com.smsledger.ui.needs.NeedsYouScreen
import com.smsledger.ui.needs.TeachSheet
import com.smsledger.ui.owed.OwedScreen
import com.smsledger.ui.settings.SettingsScreen
import com.smsledger.ui.settings.SettingsState
import com.smsledger.ui.sheets.AddPaymentSheet
import com.smsledger.ui.sheets.PaymentKind
import com.smsledger.ui.sheets.EditSheet
import com.smsledger.ui.sheets.LimitSheet
import com.smsledger.ui.today.SetupStep
import com.smsledger.ui.today.SetupTarget
import com.smsledger.ui.today.ReviewGroup
import com.smsledger.ui.today.ReviewKind
import com.smsledger.ui.today.TodayScreen
import com.smsledger.ui.model.TxKind
import com.smsledger.ui.today.TodayState
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import com.smsledger.ui.components.rowTitle
import com.smsledger.ui.model.dayLabel
import java.util.Locale

/** Which sheet is open. Sheets float over every route, so their state lives above them. */
@Stable
class SheetState {
    var adding by mutableStateOf(false)
    var editingLimit by mutableStateOf(false)
    var editingTxId by mutableStateOf<Long?>(null)
    var teachingId by mutableStateOf<Long?>(null)
}

@Composable
internal fun TodayRoute(
    store: LedgerStore,
    sheets: SheetState,
    listState: LazyListState,
    padding: PaddingValues,
    onOpen: (Overlay) -> Unit,
    onHistory: () -> Unit,
    onInsights: () -> Unit = {},
    onAdd: () -> Unit = {},
    onAccount: (AccountRow) -> Unit = {},
    onBudgets: () -> Unit = {},
    onReview: (ReviewKind) -> Unit = {},
) {
    val spent = store.spentTodayPaise
    val status = limitStatus(spent, store.limitPaise)
    // Over the limit: say what did it, so the red number is never a mystery.
    val explain = if (status.level == LimitLevel.Over) {
        store.biggestCountedToday()?.let { "Biggest today: ${formatRupees(it.amountPaise)} · ${rowTitle(it)}" }
    } else {
        null
    }
    val accounts = store.accountRows
    TodayScreen(
        state = TodayState(
            status = status,
            spentPaise = spent,
            limitPaise = store.limitPaise,
            recent = store.transactions,
            needsCount = store.needs.size,
            monthSpentPaise = store.monthSpentPaise,
            week = store.lastWeek(),
            overExplanation = explain,
            setup = setupSteps(store),
            accounts = accounts,
            unconfirmedAccounts = store.unconfirmedAccountCount,
            reviewGroups = reviewGroups(store.needs, store::untaggedCount),
            fresh = accounts.isEmpty() && store.transactions.isEmpty(),
            smsAvailable = BuildConfig.SMS_CAPTURE,
            // Only the sms build can turn capture on, so only it offers the row.
            captureOff = BuildConfig.SMS_CAPTURE && (!store.automatic || !SmsAccess.granted(LocalContext.current)),
        ),
        categoryOf = store::category,
        onOpenNeeds = { onOpen(Overlay.Needs) },
        onOpenHistory = onHistory,
        onOpenInsights = onInsights,
        onAdd = onAdd,
        onTxClick = { sheets.editingTxId = it.id },
        listState = listState,
        contentPadding = padding,
        onTurnOnCapture = { onOpen(Overlay.Capture) },
        onAccountClick = onAccount,
        onOpenBudgets = onBudgets,
        onOpenReview = onReview,
        onConfirmAccounts = { onOpen(if (store.needs.any { it is NeedsItem.NewAccount || it is NeedsItem.WhichAccount }) Overlay.Needs else Overlay.Accounts) },
    )
}

@Composable
internal fun HistoryRoute(
    store: LedgerStore,
    sheets: SheetState,
    padding: PaddingValues,
    filters: ActivityFilters,
    listState: LazyListState,
    focusDay: LocalDate? = null,
    onFocusConsumed: () -> Unit = {},
) {
    HistoryScreen(
        store.transactions, store.categories,
        onTxClick = { sheets.editingTxId = it.id },
        contentPadding = padding,
        filters = filters,
        listState = listState,
        transferPairs = store.transferPairs(),
        accountLabels = store.accountRows.map { it.activityLabel }.ifEmpty { store.transactions.map { it.account }.distinct().sorted() },
        focusDay = focusDay,
        onFocusConsumed = onFocusConsumed,
    )
}

/**
 * Review's outstanding work as groups that say what to do ("Confirm 2 accounts", "Check 1 possible
 * transfer", "Categorise 3 payments"). A group is listed only when it has items.
 */
internal fun reviewGroups(needs: List<NeedsItem>, untaggedCount: (payee: String) -> Int = { 1 }): List<ReviewGroup> {
    fun plural(n: Int, one: String, many: String) = if (n == 1) one else many
    val accounts = needs.count { it is NeedsItem.NewAccount || it is NeedsItem.WhichAccount }
    val transfers = needs.count { it is NeedsItem.PossibleTransfer }
    // A "tag in one go" card stands for every untagged payment to that payee; a new payee is one payment.
    val categorise = needs.sumOf { item ->
        when (item) {
            is NeedsItem.NewPayee -> 1
            is NeedsItem.Bulk -> maxOf(1, untaggedCount(item.payee))
            else -> 0
        }
    }
    val unreadable = needs.count { it is NeedsItem.Unreadable }
    return buildList {
        if (accounts > 0) add(ReviewGroup(ReviewKind.ConfirmAccounts, "Confirm $accounts ${plural(accounts, "account", "accounts")}", accounts))
        if (transfers > 0) add(ReviewGroup(ReviewKind.PossibleTransfers, "Check $transfers possible ${plural(transfers, "transfer", "transfers")}", transfers))
        if (categorise > 0) add(ReviewGroup(ReviewKind.Categorise, "Categorise $categorise ${plural(categorise, "payment", "payments")}", categorise))
        if (unreadable > 0) add(ReviewGroup(ReviewKind.Unreadable, "Read $unreadable ${plural(unreadable, "message", "messages")}", unreadable))
    }
}

@Composable
internal fun SettingsRoute(store: LedgerStore, notifier: Notifier, sheets: SheetState, padding: PaddingValues, onOpen: (Overlay) -> Unit) {
    val context = LocalContext.current
    var allowed by remember { mutableStateOf(LedgerNotifications.permitted(context)) }
    var crashReport by remember { mutableStateOf(CrashLog.read(context)) }
    val askNotifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted -> allowed = granted }
    // Turning an alert on is the moment to ask for notifications (Android 13+), never before.
    fun enable(turnOn: Boolean, set: (Boolean) -> Unit) {
        set(turnOn)
        if (turnOn && !allowed && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
    SettingsScreen(
        transactions = store.transactions,
        state = SettingsState(
            limitPaise = store.limitPaise,
            darkOverride = store.darkOverride,
            automatic = store.automatic && SmsAccess.granted(context),
            smsBuild = BuildConfig.SMS_CAPTURE,
            accountCount = store.accounts.size,
            templateCount = store.templates.size,
            limitAlerts = store.limitAlerts,
            lentReminder = store.lentReminder,
            notificationsAllowed = allowed,
            hasCrashReport = crashReport != null,
            lastScanMillis = store.lastScanMillis,
            confirmedAccounts = store.accounts.count { it.mine },
            unconfirmedAccounts = store.unconfirmedAccountCount,
            smsPermissionDenied = BuildConfig.SMS_CAPTURE && store.automatic && !SmsAccess.granted(context),
            countedCategories = store.categories.count { it.countsDaily },
            totalCategories = store.categories.size,
        ),
        onEditLimit = { sheets.editingLimit = true },
        onOpenOwed = { onOpen(Overlay.Owed) },
        onDarkOverride = store::changeTheme,
        onAddWidget = { if (!requestPinWidget(context)) notifier.show("Your launcher can't add widgets this way. Long-press the home screen → Widgets.") },
        onDeleteAll = store::deleteAll,
        contentPadding = padding,
        onTurnOnCapture = { onOpen(Overlay.Capture) },
        onTurnOffCapture = store::turnOffAutomatic,
        onOpenAccounts = { onOpen(Overlay.Accounts) },
        onOpenTemplates = { onOpen(Overlay.Templates) },
        onLimitAlerts = { enable(it, store::changeLimitAlerts) },
        onLentReminder = { enable(it, store::changeLentReminder) },
        onOpenCategories = { onOpen(Overlay.Categories) },
        onOpenPrivacy = { onOpen(Overlay.Privacy) },
        onCopyCrash = {
            crashReport?.let { report ->
                context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("SMS Ledger crash report", report))
                CrashLog.clear(context)
                crashReport = null
                notifier.show("Crash report copied")
            }
        },
    )
}

/** Runs a store action and offers Undo, which restores everything the action changed. */
internal fun LedgerStore.act(notifier: Notifier, action: LedgerStore.() -> String) {
    val before = snapshot()
    val message = action()
    if (message.isNotEmpty()) notifier.show(message) { restore(before) }
}

@Composable
internal fun NeedsRoute(store: LedgerStore, notifier: Notifier, sheets: SheetState, group: ReviewKind? = null, onBack: () -> Unit) {
    val groupLabel = group?.let { kind -> reviewGroups(store.needs, store::untaggedCount).firstOrNull { it.kind == kind }?.label }
    NeedsYouScreen(
        title = groupLabel ?: if (group != null) "Review" else "To review",
        scoped = group != null,
        items = store.needsNewestFirst.filter { group == null || group.accepts(it) },
        isOlder = store::isOlderNeed,
        categories = store.categories,
        onBack = onBack,
        actions = object : NeedsActions {
            override fun teach(item: NeedsItem.Unreadable) { sheets.teachingId = item.id }
            override fun notATransaction(item: NeedsItem) = store.act(notifier) { notATransaction(item) }
            override fun pickAccount(item: NeedsItem.WhichAccount, account: String?) = store.act(notifier) { pickAccount(item, account) }
            override fun transfer(item: NeedsItem.PossibleTransfer, isTransfer: Boolean) = store.act(notifier) { resolveTransfer(item, isTransfer) }
            override fun tag(item: NeedsItem, category: Category) = store.act(notifier) { tagPayee(item, category.id) }
            override fun lent(item: NeedsItem.NewPayee) = store.act(notifier) { lentFromNeeds(item) }
            override fun skip(item: NeedsItem) = store.act(notifier) { skip(item) }
            override fun skipOlder() = store.act(notifier) { skipOlderNeeds() }
            override fun newAccount(item: NeedsItem.NewAccount, mine: Boolean) = store.act(notifier) { answerNewAccount(item, mine) }
        },
        untaggedCount = store::untaggedCount,
    )
}

@Composable
internal fun OwedRoute(store: LedgerStore, notifier: Notifier, onBack: () -> Unit) {
    OwedScreen(
        debtors = store.debtors,
        onBack = onBack,
        onRepaid = { debtor -> store.act(notifier) { markRepaid(debtor) } },
        onWriteOff = { debtor -> store.act(notifier) { writeOff(debtor) } },
        linkable = store.linkableCredits().take(30).map { tx -> tx.id to "${formatRupees(tx.amountPaise)} · ${dayLabel(tx.date)} · ${rowTitle(tx)}" },
        onLink = { debtor, txId -> store.act(notifier) { linkRepayment(txId, debtor.name) } },
    )
}

@Composable
internal fun AppSheets(store: LedgerStore, notifier: Notifier, sheets: SheetState) {
    if (sheets.adding) {
        AddPaymentSheet(
            categories = store.categories,
            accounts = store.accountRows,
            onDismiss = { sheets.adding = false },
            onSave = { payment ->
                sheets.adding = false
                store.act(notifier) {
                    when (payment.kind) {
                        PaymentKind.Transfer -> addTransfer(payment.amountPaise, payment.accountKey.orEmpty(), payment.toAccountKey.orEmpty(), payment.date, payment.note)
                        PaymentKind.Received -> addManual(payment.amountPaise, TxKind.Income, null, payment.payee, payment.accountKey, payment.date, payment.note)
                        PaymentKind.Paid -> addManual(payment.amountPaise, TxKind.Spend, payment.categoryId, payment.payee, payment.accountKey, payment.date, payment.note)
                    }
                }
            },
        )
    }
    if (sheets.editingLimit) {
        LimitSheet(store.limitPaise, onDismiss = { sheets.editingLimit = false }) { paise ->
            val previous = store.limitPaise
            store.changeLimit(paise)
            sheets.editingLimit = false
            notifier.show("Daily limit is now ${formatRupees(paise)}") { store.changeLimit(previous) }
        }
    }
    store.transactions.firstOrNull { it.id == sheets.editingTxId }?.let { tx ->
        fun close(action: LedgerStore.() -> String) {
            sheets.editingTxId = null
            store.act(notifier, action)
        }
        EditSheet(
            tx = tx,
            categories = store.categories,
            similarCount = store.similarCount(tx),
            transferPartner = store.transferPartner(tx),
            categoryName = store.category(tx.categoryId)?.name,
            namedPayee = store.hasNamedPayee(tx),
            similarSamples = store.similarSamples(tx),
            onDismiss = { sheets.editingTxId = null },
            onKind = { kind -> close { setKind(tx, kind) } },
            onCategory = { categoryId, all, remember -> close { setCategory(tx, categoryId, all, remember) } },
            onExcluded = { excluded -> close { setExcluded(tx, excluded) } },
            onDetails = { amount, kind, payee -> close { editDetails(tx, amount, kind, payee) } },
        )
    }
    store.needs.filterIsInstance<NeedsItem.Unreadable>().firstOrNull { it.id == sheets.teachingId }?.let { item ->
        TeachSheet(
            item = item,
            onDismiss = { sheets.teachingId = null },
            onLearned = { amount, moneyIn, allLikeThis ->
                sheets.teachingId = null
                store.act(notifier) { learn(item, amount, moneyIn, allLikeThis) }
            },
            onIgnoreLikeThis = {
                sheets.teachingId = null
                store.act(notifier) { ignoreLikeThis(item) }
            },
        )
    }
}

/** Asks the launcher to pin the home-screen widget (Android 8+). Returns false if the launcher can't. */
private fun requestPinWidget(context: Context): Boolean {
    val manager = AppWidgetManager.getInstance(context)
    if (!manager.isRequestPinAppWidgetSupported) return false
    return manager.requestPinAppWidget(ComponentName(context, LedgerWidgetReceiver::class.java), null, null)
}

/** How many periods back the switcher goes. */
private const val INSIGHTS_WEEKS_BACK = 52
private const val INSIGHTS_MONTHS_BACK = 12

/** Insights' Week/Month choice and how far back it is, kept above the tab so a tab switch does not reset it. */
@Stable
class InsightsSelection {
    var kind by mutableStateOf(com.smsledger.core.ledger.PeriodKind.Week)
    var back by mutableIntStateOf(0)

    fun changeKind(next: com.smsledger.core.ledger.PeriodKind) { if (next != kind) { kind = next; back = 0 } }
}

@Composable
internal fun InsightsRoute(store: LedgerStore, padding: PaddingValues, selection: InsightsSelection, onDayClick: (LocalDate) -> Unit, onChooseCategories: () -> Unit) {
    val maxBack = if (selection.kind == com.smsledger.core.ledger.PeriodKind.Week) INSIGHTS_WEEKS_BACK else INSIGHTS_MONTHS_BACK
    // Recomputed whenever the ledger changes: reading store state inside the call subscribes to it.
    val state = InsightsState(
        summary = store.periodSummary(selection.kind, selection.back),
        limitPaise = store.limitPaise,
        canGoBack = selection.back < maxBack,
        canGoForward = selection.back > 0,
    )
    InsightsScreen(
        state,
        kind = selection.kind,
        onKind = selection::changeKind,
        categoryName = { id -> store.category(id)?.name ?: "Uncategorised" },
        contentPadding = padding,
        onPrevious = { if (selection.back < maxBack) selection.back++ },
        onNext = { if (selection.back > 0) selection.back-- },
        onDayClick = onDayClick,
        onChooseCategories = onChooseCategories,
    )
}

/** What is still worth doing after install: confirm accounts, and tag recent payments so Insights can group them. */
private fun setupSteps(store: LedgerStore): List<SetupStep> = buildList {
    val accountCards = store.needs.count { it is NeedsItem.NewAccount || it is NeedsItem.WhichAccount }
    if (accountCards > 0) {
        add(SetupStep("Confirm your accounts", "$accountCards waiting in To review", SetupTarget.Needs))
    }
    val untagged = store.transactions.count { it.kind == TxKind.Spend && it.categoryId == null && !it.excluded && it.daysAgo <= 60 }
    if (untagged >= 5) {
        val target = if (store.needs.any { it is NeedsItem.NewPayee || it is NeedsItem.Bulk }) SetupTarget.Needs else SetupTarget.History
        add(SetupStep("Tag your payments", "$untagged recent ones have no category, so Insights can't group them", target))
    }
}

/** Which review cards belong to a Home group; [ReviewKind.Other] is everything not covered by the named groups. */
internal fun ReviewKind.accepts(item: NeedsItem): Boolean = when (this) {
    ReviewKind.ConfirmAccounts -> item is NeedsItem.NewAccount || item is NeedsItem.WhichAccount
    ReviewKind.PossibleTransfers -> item is NeedsItem.PossibleTransfer
    ReviewKind.Categorise -> item is NeedsItem.NewPayee || item is NeedsItem.Bulk
    ReviewKind.Unreadable -> item is NeedsItem.Unreadable
    ReviewKind.Other -> false
}
