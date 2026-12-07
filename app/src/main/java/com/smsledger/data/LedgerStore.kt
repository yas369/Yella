package com.smsledger.data

import kotlinx.coroutines.sync.withLock

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.smsledger.core.ledger.AccountBalances
import com.smsledger.core.ledger.BalanceMovement
import com.smsledger.core.ledger.CategoryRules
import com.smsledger.core.ledger.Debt
import com.smsledger.core.ledger.EntryKind
import com.smsledger.core.ledger.Insights
import com.smsledger.core.ledger.InsightsSnapshot
import com.smsledger.core.ledger.LedgerEntry
import com.smsledger.core.ledger.LedgerMath
import com.smsledger.core.ledger.LentBook
import com.smsledger.core.ledger.PayeeNames
import com.smsledger.core.ledger.TransferLeg
import com.smsledger.core.ledger.TransferPair
import com.smsledger.core.ledger.TransferPairs
import com.smsledger.core.ledger.LentEventKind
import com.smsledger.core.limit.AlertPolicy
import com.smsledger.core.limit.LimitAlert
import com.smsledger.core.limit.limitStatus
import com.smsledger.core.money.formatRupees
import com.smsledger.core.money.formatRupeesWhole
import com.smsledger.core.sms.Account
import com.smsledger.core.sms.AccountGroups
import com.smsledger.core.sms.AccountPair
import com.smsledger.core.sms.BankNames
import com.smsledger.core.sms.Candidate
import com.smsledger.core.sms.Confidence
import com.smsledger.core.sms.Direction
import com.smsledger.core.sms.DiscoveryResult
import com.smsledger.core.sms.IngestContext
import com.smsledger.core.sms.LearnedTemplate
import com.smsledger.core.sms.Outcome
import com.smsledger.core.sms.ParseResult
import com.smsledger.core.sms.Patterns
import com.smsledger.core.sms.RawSms
import com.smsledger.core.sms.SenderKind
import com.smsledger.core.sms.SenderNormalizer
import com.smsledger.core.sms.SmsDefaults
import com.smsledger.core.sms.SmsDiscovery
import com.smsledger.core.sms.SmsIngest
import com.smsledger.core.sms.Templatizer
import com.smsledger.core.sms.TransactionParser
import java.time.Duration
import com.smsledger.ui.model.AccountRow
import com.smsledger.ui.model.Category
import com.smsledger.ui.model.Debtor
import com.smsledger.ui.model.LentEntry
import com.smsledger.ui.model.NeedsItem
import com.smsledger.ui.model.Tx
import com.smsledger.ui.model.TxKind
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.format.DateTimeFormatter

/** Account shown on rows the user added by hand. */
const val MANUAL = "Manual"

/** New-payee questions are raised for payments this recent; older imports go straight in (§15). */
private const val NEW_PAYEE_DAYS = 30L

/** This many untagged payments to one payee become one "Tag in one go" card (§15.5). */
private const val BULK_MIN = 3

/** To review shows the last this-many days first; anything older waits in an "Older" pile. */
private const val NEEDS_RECENT_DAYS = 60L

/** Messages read per step of a first import, between pauses that let the screen draw. */
private const val IMPORT_CHUNK = 250

/** Starter categories every new install gets. Product defaults, not user data. */
val DefaultCategories = listOf(
    Category("food", "Food"),
    Category("groceries", "Groceries"),
    Category("travel", "Travel"),
    Category("shopping", "Shopping"),
    Category("health", "Health"),
    Category("fun", "Fun"),
    Category("bills", "Bills", countsDaily = false),
    Category("rent", "Rent", countsDaily = false),
    Category("emi", "EMI", countsDaily = false),
)

/**
 * The app's state: the user's own entries, kept in Compose state for the screens and written
 * through to [disk] after every change. All money rules come from `core` (LedgerMath,
 * CategoryRules, LentBook). Starts empty; [load] fills it from disk.
 */
class LedgerStore(
    private val disk: LedgerDisk,
    private val clock: () -> LocalDateTime = { LocalDateTime.now() },
) {
    /** False until [load] has read the disk; the splash screen stays up until then. */
    var loaded by mutableStateOf(false)
        private set
    var onboarded by mutableStateOf(false)
        private set
    var limitPaise by mutableLongStateOf(DEFAULT_LIMIT_PAISE)
        private set
    /** null = follow the system theme. */
    var darkOverride by mutableStateOf<Boolean?>(null)
        private set
    /** Set by the "Add expense" launcher shortcut / widget; the shell opens the Add sheet and clears it. */
    var pendingAdd by mutableStateOf(false)

    /** The starter categories; which ones count toward the daily limit is the user's choice (design.md §7 Settings). */
    var categories by mutableStateOf(DefaultCategories)
        private set
    val transactions = mutableStateListOf<Tx>()
    /** Questions raised by SMS capture (§15.2). Saved, so nothing raised is lost on restart (§7). */
    val needs = mutableStateListOf<NeedsItem>()

    /**
     * The "To review" list as shown: the card behind the newest message first. Cards that carry a
     * message time use it; a new-payee or transfer card uses the time of its transaction, and a bulk
     * card the newest payment to that payee. Ties fall back to the newest card. Display only: the
     * stored order is untouched.
     */
    val needsNewestFirst: List<NeedsItem>
        get() = needs.sortedWith(compareByDescending<NeedsItem> { needTime(it) ?: LocalDateTime.MIN }.thenByDescending { it.id })

    private fun needTime(item: NeedsItem): LocalDateTime? = when (item) {
        is NeedsItem.Unreadable -> item.at
        is NeedsItem.WhichAccount -> item.at
        is NeedsItem.NewAccount -> item.at
        is NeedsItem.NewPayee -> transactions.firstOrNull { it.id == item.txId }?.at
        is NeedsItem.PossibleTransfer -> transactions.filter { it.id == item.outTxId || it.id == item.inTxId }.maxOfOrNull { it.at }
        is NeedsItem.Bulk -> transactions.filter { CategoryRules.payeeKey(it.payee) == CategoryRules.payeeKey(item.payee) }.maxOfOrNull { it.at }
    }

    /** True for a card whose message is more than [NEEDS_RECENT_DAYS] days old. Cards with no known time count as recent. */
    fun isOlderNeed(item: NeedsItem): Boolean = needTime(item)?.toLocalDate()?.isBefore(today.minusDays(NEEDS_RECENT_DAYS)) ?: false

    /** "Skip all older": clears the Older pile in one go. Undo brings it back. */
    fun skipOlderNeeds(): String = write {
        val old = needs.filter { isOlderNeed(it) }
        needs.removeAll(old.toSet())
        "Skipped ${old.size} older ${if (old.size == 1) "item" else "items"}"
    }

    /** Automatic mode (§2): SMS capture on. */
    var automatic by mutableStateOf(false)
        private set
    /** Newest inbox message already scanned (epoch millis), for the catch-up scan. */
    var lastScanMillis = 0L
        private set
    /** Discovered accounts and the user's Mine / Not mine answers (§4). */
    val accounts = mutableStateListOf<AccountState>()
    /** Brand → what that sender is (§3). */
    val senders = mutableStateMapOf<String, SenderKind>()
    /** Full template key → learned answer (§7). */
    val templates = mutableStateMapOf<String, TemplateRecord>()
    private val processed = HashSet<String>()
    /** Account key → messages that named it while it was still unknown; a card is raised at [SmsDefaults.NEW_ACCOUNT_MIN_MESSAGES]. */
    private val sightings = HashMap<String, MutableSet<String>>()
    private var sightingsChanged = false
    /** Accounts just switched to Mine: their already-skipped messages are read again on the next full scan. */
    private val rereadAccounts = HashSet<Account>()
    /** Other spellings of an account the user said are the same one → the account that stands for them (logic.md §8.4). */
    private val aliases = HashMap<Account, Account>()
    /** Pairs the user said are different accounts, so they are never asked again. */
    private val differentPairs = HashSet<String>()
    private var nextNeedId = 1L

    /** Accounts found by discovery, waiting for Mine / Not mine. In memory only. */
    var discovery by mutableStateOf<DiscoveryResult?>(null)
        private set
    private var discoveryInbox: List<RawSms> = emptyList()

    /** §13: daily-limit alerts and the lent reminder. */
    var limitAlerts by mutableStateOf(true)
        private set
    var lentReminder by mutableStateOf(true)
        private set
    private var alertDay = 0L
    private var alertsSent: Set<LimitAlert> = emptySet()
    private var lentReminderMonth: YearMonth? = null

    /** Set when an answer needs part of the inbox read again (a new account confirmed as mine). */
    var rescanFromMillis by mutableStateOf<Long?>(null)
    var lentBook by mutableStateOf(LentBook())
        private set
    /** Payee key → category id: "tag once per payee and it sticks" (§11). */
    val payeeRules = mutableStateMapOf<String, String>()

    private var nextId = 1L

    internal suspend fun reload() { loaded = false; load() }

    var retryFrom = Long.MAX_VALUE
        private set

    fun beginRetryPass() { retryFrom = Long.MAX_VALUE }

    var monthlyBudget by mutableStateOf(0L)
        private set

    fun changeMonthlyBudget(amount: Long) {
        require(amount >= 0)
        monthlyBudget = amount
        disk.savePrefs(prefs())
    }

    private val loadLock = kotlinx.coroutines.sync.Mutex()

    suspend fun load() = loadLock.withLock {
        if (loaded) return@withLock
        val (data, prefs) = disk.load()
        put(data)
        dropNamelessCards()
        nextId = (data.transactions.maxOfOrNull { it.id } ?: 0L) + 1
        nextNeedId = (data.sms.needs.maxOfOrNull { it.id } ?: 0L) + 1
        processed.clear(); processed += disk.processedKeys()
        onboarded = prefs.onboarded
        retryFrom = prefs.retryFrom
        monthlyBudget = prefs.monthlyBudget
        limitPaise = prefs.limitPaise
        darkOverride = prefs.darkOverride
        automatic = prefs.automatic
        lastScanMillis = prefs.lastScanMillis
        limitAlerts = prefs.limitAlerts
        lentReminder = prefs.lentReminder
        alertDay = prefs.alertDay
        alertsSent = prefs.alertsSent.split(',').mapNotNull { name -> LimitAlert.entries.firstOrNull { it.name == name } }.toSet()
        categories = categoriesWith(prefs.notDaily)
        aliases.clear()
        prefs.aliases.forEach { entry ->
            val parts = entry.split('\t')
            val alias = parts.getOrNull(0)?.let(Account::fromKey)
            val lead = parts.getOrNull(1)?.let(Account::fromKey)
            if (alias != null && lead != null) aliases[alias] = lead
        }
        differentPairs.clear(); differentPairs += prefs.differentPairs
        sightings.clear()
        prefs.sightings.forEach { entry ->
            val parts = entry.split('\t')
            if (parts.size == 2) sightings.getOrPut(parts[0]) { HashSet() } += parts[1]
        }
        lentReminderMonth = prefs.lentReminderMonth.takeIf { it.isNotEmpty() }?.let { runCatching { YearMonth.parse(it) }.getOrNull() }
        reconcilePendingBankAlerts()
        loaded = true
    }

    /** Replay only unresolved evidence, keeping processed inbox keys and answered reviews intact. */
    private fun reconcilePendingBankAlerts() {
        val unreadable = needs.filterIsInstance<NeedsItem.Unreadable>().filter {
            it.accountKey != null && TransactionParser.parse(it.body) is ParseResult.Parsed
        }
        val possible = needs.filterIsInstance<NeedsItem.PossibleTransfer>()
        if (unreadable.isEmpty() && possible.isEmpty()) return
        write {
            for (item in unreadable.sortedBy { it.at }) {
                val account = mineAccounts.find { it.key == item.accountKey } ?: continue
                val sms = RawSms("review-${item.id}", account.brand, item.body, item.at)
                val result = SmsIngest.process(sms, context(sms, transactions.indices.toList(), emptyList()))
                if (result is Outcome.Add && result.account.key == account.key) {
                    val batch = mutableListOf<Tx>()
                    add(sms, result, batch)
                    batch.forEach(::insert)
                    needs.remove(item)
                } else if (result is Outcome.Skip && result.reason == com.smsledger.core.sms.SkipReason.Duplicate) {
                    needs.remove(item)
                }
            }
            val own = mineAccounts.map { it.key }.toSet()
            for (item in possible) {
                val out = transactions.find { it.id == item.outTxId } ?: continue
                val into = transactions.find { it.id == item.inTxId } ?: continue
                if (out.kind == TxKind.Transfer || into.kind == TxKind.Transfer) {
                    needs.remove(item)
                    continue
                }
                if (out.kind != TxKind.Spend || into.kind != TxKind.Income || out.excluded || into.excluded ||
                    out.accountKey !in own || into.accountKey !in own) continue
                fun candidate(tx: Tx) = Candidate(tx.id, tx.amountPaise, tx.direction(), tx.at, tx.accountKey!!,
                    tx.upiRef ?: tx.sms?.let(Patterns::upiRef))
                val candidates = transactions.filter { it.kind == TxKind.Spend && !it.excluded && it.accountKey in own && it.sms != null }
                val match = com.smsledger.core.sms.TransferPairer.find(candidate(into), candidates.map(::candidate))
                if (match?.confidence == Confidence.Auto && match.otherId == out.id) {
                    transactions.replaceAll { tx ->
                        if (tx.id == out.id || tx.id == into.id) changeTrackedRow(tx, tx.copy(kind = TxKind.Transfer)) else tx
                    }
                    needs.remove(item)
                    needs.removeAll { it is NeedsItem.NewPayee && it.txId == out.id }
                }
            }
            refreshBulk()
        }
    }

    val today: LocalDate get() = clock().toLocalDate()

    // ---- Settings ------------------------------------------------------------------------------

    private fun prefs() = Prefs(
        onboarded, limitPaise, darkOverride, automatic, lastScanMillis,
        limitAlerts, lentReminder, alertDay, alertsSent.joinToString(",") { it.name }, lentReminderMonth?.toString().orEmpty(),
        notDaily = categories.filterNot { it.countsDaily }.joinToString(",") { it.id },
        sightings = sightings.flatMapTo(HashSet()) { (account, keys) -> keys.map { "$account\t$it" } },
        aliases = aliases.mapTo(HashSet()) { (alias, lead) -> "${alias.key}\t${lead.key}" },
        differentPairs = differentPairs.toSet(),
        monthlyBudget = monthlyBudget,
        retryFrom = retryFrom,
    )

    /** null = never changed: the product defaults (bills, rent and EMI don't count). */
    private fun categoriesWith(notDaily: String?): List<Category> {
        if (notDaily == null) return DefaultCategories
        val ids = notDaily.split(',').toSet()
        return DefaultCategories.map { it.copy(countsDaily = it.id !in ids) }
    }

    /** Settings → Categories: whether spending in a category counts toward the daily limit. */
    fun setCountsDaily(categoryId: String, counts: Boolean) {
        categories = categories.map { if (it.id == categoryId) it.copy(countsDaily = counts) else it }
        disk.savePrefs(prefs())
    }

    fun changeLimitAlerts(on: Boolean) {
        limitAlerts = on
        disk.savePrefs(prefs())
    }

    fun changeLentReminder(on: Boolean) {
        lentReminder = on
        disk.savePrefs(prefs())
    }

    /** §13: limit alerts due now (80% / 100%, each at most once a day). Marks them sent. */
    fun dueLimitAlerts(): List<LimitAlert> {
        if (!limitAlerts) return emptyList()
        val day = today.toEpochDay()
        if (day != alertDay) { alertDay = day; alertsSent = emptySet() }
        val due = AlertPolicy.due(limitStatus(spentTodayPaise, limitPaise), alertsSent)
        if (due.isNotEmpty()) {
            alertsSent = alertsSent + due + (if (LimitAlert.Reached in due) setOf(LimitAlert.Near) else emptySet())
            disk.savePrefs(prefs())
        }
        return due
    }

    /** §13: the lent reminder, on the 1st, once a month, only while someone owes you. Marks it sent. */
    fun lentReminderDue(): Boolean {
        if (!lentReminder || !AlertPolicy.lentReminderDue(today, lentReminderMonth, owedPaise)) return false
        lentReminderMonth = YearMonth.from(today)
        disk.savePrefs(prefs())
        return true
    }

    fun finishOnboarding(limitPaise: Long) {
        this.limitPaise = limitPaise
        onboarded = true
        disk.savePrefs(prefs())
    }

    fun changeLimit(paise: Long) {
        limitPaise = paise
        disk.savePrefs(prefs())
    }

    fun changeTheme(dark: Boolean?) {
        darkOverride = dark
        disk.savePrefs(prefs())
    }

    /** Erases everything and returns to first run. Permanent: there is no Undo. */
    fun deleteAll() {
        disk.clear()
        put(LedgerData())
        retryFrom = Long.MAX_VALUE
        monthlyBudget = 0
        nextId = 1
        nextNeedId = 1
        processed.clear()
        discovery = null
        discoveryInbox = emptyList()
        limitPaise = DEFAULT_LIMIT_PAISE
        darkOverride = null
        automatic = false
        lastScanMillis = 0
        limitAlerts = true
        lentReminder = true
        alertDay = 0
        alertsSent = emptySet()
        lentReminderMonth = null
        categories = DefaultCategories
        sightings.clear()
        aliases.clear()
        differentPairs.clear()
        rereadAccounts.clear()
        rescanFromMillis = null
        onboarded = false
    }

    // ---- Reads -----------------------------------------------------------------------------

    fun category(id: String?): Category? = categories.firstOrNull { it.id == id }

    private val notDaily: Set<String> get() = categories.filterNot { it.countsDaily }.map { it.id }.toSet()

    private fun Tx.toEntry() = LedgerEntry(
        id = id,
        payee = payee,
        amountPaise = amountPaise,
        kind = when (kind) {
            TxKind.Spend -> EntryKind.Debit
            TxKind.Income -> EntryKind.Credit
            TxKind.Transfer -> EntryKind.Transfer
            TxKind.Lent -> EntryKind.Lent
        },
        date = date,
        categoryId = categoryId,
        excluded = excluded,
        account = account,
    )

    private val entries: List<LedgerEntry> get() = transactions.map { it.toEntry() }

    val spentTodayPaise: Long get() = LedgerMath.spentOn(entries, today, notDaily)

    val monthSpentPaise: Long get() = LedgerMath.spentInMonth(entries, YearMonth.from(today))

    val owedPaise: Long get() = lentBook.totalOutstanding

    /** Totals for the Insights tab: the last [days] days, this month by category and account, and the month summary. */
    fun insights(days: Int = 7, month: YearMonth = YearMonth.from(today)): InsightsSnapshot =
        Insights.snapshot(entries, today, days, notDaily, MANUAL, month)

    /** Insights for one calendar week or month, [back] periods before the current one. */
    fun periodSummary(kind: com.smsledger.core.ledger.PeriodKind, back: Int): com.smsledger.core.ledger.PeriodSummary =
        com.smsledger.core.ledger.PeriodInsights.summarize(entries, com.smsledger.core.ledger.PeriodInsights.period(kind, today, back), today, MANUAL)

    /** The last 7 days as the daily limit counts them, for Home's week strip. */
    fun lastWeek(): List<com.smsledger.core.ledger.DaySpend> = Insights.lastDays(entries, today, 7, notDaily)

    /** The biggest payment that counts toward today's limit, for "Over by ₹X, mostly …". */
    fun biggestCountedToday(): Tx? = transactions
        .filter { it.date == today && LedgerMath.countsTowardDailyLimit(it.toEntry(), notDaily) }
        .maxByOrNull { it.amountPaise }

    val debtors: List<Debtor> get() = lentBook.owing.map { it.toDebtor() }

    /**
     * Every confirmed account with its own balance (Home §2). The anchor is the latest bank-reported
     * balance on that account; later confirmed movements are applied once each. Rows marked "not a
     * transaction" move nothing. Reading [transactions] here subscribes the caller, so Home recomputes
     * after a correction or a late import.
     */
    val accountRows: List<AccountRow> get() = accounts.filter { it.mine }.map { state ->
        val key = state.account.key
        val movements = transactions.filter { it.accountKey == key }.map { tx ->
            val credit = tx.movesMoneyIn
            BalanceMovement(
                id = tx.id,
                at = tx.at,
                amountPaise = tx.amountPaise,
                credit = credit,
                reportedBalancePaise = AccountBalances.reportedIn(tx.sms),
                ignored = tx.excluded,
                dedupeKey = tx.upiRef?.let { "$key|$it|${tx.amountPaise}|$credit" },
            )
        }
        AccountRow(key, state.account.label, state.account.shortLabel, AccountBalances.compute(movements))
    }

    /**
     * Accounts found in the inbox that the user has not answered about yet: Home offers "Confirm accounts".
     * An account answered "not mine" is settled and is not counted.
     */
    val unconfirmedAccountCount: Int get() =
        needs.count { it is NeedsItem.NewAccount } + (discovery?.accounts?.size ?: 0)

    /**
     * The row that completes a confirmed self-transfer, or null when [tx] is not half of a pair. Legs are
     * paired by direction, amount, time and account (see [TransferPairs]), so a single hand-marked
     * self-transfer stays a single row.
     */
    fun transferPartner(tx: Tx): Tx? {
        if (tx.kind != TxKind.Transfer || tx.excluded) return null
        return transferPairs().firstOrNull { it.out.id == tx.id || it.into.id == tx.id }
            ?.let { pair -> transactions.firstOrNull { it.id == if (pair.out.id == tx.id) pair.into.id else pair.out.id } }
    }

    /** Confirmed self-transfers, each as one pair of legs. */
    fun transferPairs(): List<TransferPair> = TransferPairs.pair(
        transactions.filter { it.kind == TxKind.Transfer && !it.excluded }
            .map { TransferLeg(it.id, it.at, it.amountPaise, it.movesMoneyIn, it.accountKey) },
    )

    /** A few payments to the same named payee, for the preview before a bulk category change. */
    fun similarSamples(tx: Tx, limit: Int = 3): List<String> =
        if (!hasNamedPayee(tx)) emptyList()
        else transactions
            .filter { it.kind == TxKind.Spend && !it.excluded && CategoryRules.payeeKey(it.payee) == CategoryRules.payeeKey(tx.payee) }
            .take(limit)
            .map { "${formatRupees(it.amountPaise)} · ${com.smsledger.ui.model.dayLabel(it.date, today)}" }

    /** Labels the app falls back to when a message names no payee, so they are never treated as one. */
    private val accountLabels: Set<String> get() =
        (accounts.map { it.account.shortLabel } + accounts.map { it.account.label } + transactions.map { it.account }).toSet()

    /** True when the row names a real payee, so "all payments to X" and bulk tagging make sense. */
    fun hasNamedPayee(tx: Tx): Boolean = PayeeNames.isNamed(tx.payee, accountLabels + tx.account)

    /** "All like this" only counts rows that share a named payee; a nameless row stands alone. */
    fun similarCount(tx: Tx): Int = if (hasNamedPayee(tx)) CategoryRules.similarCount(entries, tx.toEntry()) else 1

    /** Untagged debits from [payee] — what a "Tag in one go" card covers. */
    fun untaggedCount(payee: String): Int =
        transactions.count { it.kind == TxKind.Spend && it.categoryId == null && CategoryRules.payeeKey(it.payee) == CategoryRules.payeeKey(payee) }

    private fun Debt.toDebtor(): Debtor {
        val f = DateTimeFormatter.ofPattern("d MMM")
        return Debtor(
            id = person.lowercase().hashCode().toLong(),
            name = person,
            // Manual entries know people by name; SMS capture will add the VPA or phone (§9).
            handle = person,
            since = since?.let { if (it == today) "since today" else "since ${it.format(f)}" } ?: "",
            entries = events.map {
                when (it.kind) {
                    LentEventKind.Lent -> LentEntry("Lent · ${it.date.format(f)}", it.amountPaise)
                    LentEventKind.Repaid -> LentEntry("Repaid · ${it.date.format(f)}", it.amountPaise, isRepayment = true)
                    LentEventKind.WrittenOff -> LentEntry("Written off · ${it.date.format(f)}", it.amountPaise, isRepayment = true)
                }
            },
            outstandingPaise = outstandingPaise,
        )
    }

    // ---- Undo ------------------------------------------------------------------------------

    /** Everything an action can change, so one Undo restores all of it. */
    data class Snapshot(
        val transactions: List<Tx>,
        val needs: List<NeedsItem>,
        val lentBook: LentBook,
        val rules: Map<String, String>,
        val accounts: List<AccountState> = emptyList(),
        val senders: Map<String, SenderKind> = emptyMap(),
        val templates: Map<String, TemplateRecord> = emptyMap(),
    )

    fun snapshot() = Snapshot(transactions.toList(), needs.toList(), lentBook, payeeRules.toMap(), accounts.toList(), senders.toMap(), templates.toMap())

    fun restore(s: Snapshot) = write {
        transactions.clear(); transactions += s.transactions
        needs.clear(); needs += s.needs
        lentBook = s.lentBook
        payeeRules.clear(); payeeRules += s.rules
        accounts.clear(); accounts += s.accounts
        senders.clear(); senders += s.senders
        templates.clear(); templates += s.templates
    }

    private fun data() = LedgerData(
        transactions.toList(), lentBook, payeeRules.toMap(),
        SmsData(accounts.toList(), senders.toMap(), templates.toMap(), needs.toList()),
    )

    private fun put(data: LedgerData) {
        transactions.clear(); transactions += data.transactions.sortedForList()
        lentBook = data.lentBook
        payeeRules.clear(); payeeRules += data.payeeRules
        accounts.clear(); accounts += data.sms.accounts
        senders.clear(); senders += data.sms.senders
        templates.clear(); templates += data.sms.templates
        needs.clear(); needs += data.sms.needs
    }

    /** Runs [block], then saves whatever it changed. Every mutation goes through here. */
    private fun <T> write(processedKeys: Collection<String> = emptyList(), block: () -> T): T {
        val before = data()
        val result = block()
        disk.saveIngest(before, data(), processedKeys)
        return result
    }

    // ---- Actions (each returns the message for the Undo snackbar) ---------------------------

    /**
     * Manual entry (§2, §6). A spend with no category is pre-tagged by the payee's rule (§11).
     * Money received from someone who owes you closes or reduces that debt instead of counting
     * as income (§9).
     */
    fun addManual(
        amountPaise: Long,
        kind: TxKind,
        categoryId: String?,
        payee: String,
        accountKey: String? = null,
        date: LocalDate? = null,
        userNote: String = "",
    ): String = write {
        val name = payee.trim().ifBlank { if (kind == TxKind.Income) "Received" else "Cash spend" }
        val chosen = accounts.firstOrNull { it.mine && it.account.key == accountKey }?.account
        // The chosen account's own label, so the row reads like one from its SMS; "Manual" when none.
        val accountLabel = chosen?.shortLabel ?: MANUAL
        val at = if (date == null || date == today) clock() else date.atTime(clock().toLocalTime())
        if (kind == TxKind.Income) {
            val owed = lentBook.outstanding(name)
            val (book, income) = lentBook.repay(name, amountPaise, today)
            lentBook = book
            val repaid = amountPaise - income
            val note = when {
                repaid == 0L -> ""
                income == 0L -> "Repaid"
                else -> "Repaid ${formatRupees(repaid)} + income ${formatRupees(income)}"
            }
            val fullNote = listOf(note, userNote.trim()).filter { it.isNotBlank() }.joinToString(" · ")
            insert(Tx(nextId++, name, accountLabel, at, amountPaise, TxKind.Income, note = fullNote, accountKey = chosen?.key, repaymentPaise = repaid, originalCredit = true))
            return@write when {
                repaid == 0L -> "Added ${formatRupees(amountPaise)} received"
                repaid < owed -> "$name repaid ${formatRupees(repaid)} · ${formatRupees(owed - repaid)} still owed"
                income > 0 -> "$name paid back in full · ${formatRupees(income)} counted as income"
                else -> "$name paid back in full"
            }
        }
        val category = categoryId ?: CategoryRules.categoryFor(name, payeeRules)
        if (categoryId != null) payeeRules[CategoryRules.payeeKey(name)] = categoryId
        insert(Tx(nextId++, name, accountLabel, at, amountPaise, TxKind.Spend, category, note = userNote.trim(), accountKey = chosen?.key))
        if (categoryId == null && category != null) "Added ${formatRupees(amountPaise)} · tagged ${category(category)?.name}" else "Added ${formatRupees(amountPaise)}"
    }

    /**
     * Manual transfer between two of the user's confirmed accounts: a debit on the source and a credit on the
     * destination, at the same time. Both rows are self-transfers, so neither counts as spending or income,
     * and each account's balance moves by the amount.
     */
    fun addTransfer(amountPaise: Long, fromKey: String, toKey: String, date: LocalDate, userNote: String = ""): String = write {
        val from = accounts.firstOrNull { it.mine && it.account.key == fromKey }?.account
        val to = accounts.firstOrNull { it.mine && it.account.key == toKey }?.account
        if (from == null || to == null || from == to || amountPaise <= 0) return@write ""
        val at = if (date == today) clock() else date.atTime(clock().toLocalTime())
        val note = userNote.trim()
        insert(Tx(nextId++, "Transfer to ${to.shortLabel}", from.shortLabel, at, amountPaise, TxKind.Transfer, note = note, accountKey = from.key, originalCredit = false))
        insert(Tx(nextId++, "Transfer from ${from.shortLabel}", to.shortLabel, at, amountPaise, TxKind.Transfer, note = note, accountKey = to.key, originalCredit = true))
        "Moved ${formatRupees(amountPaise)} from ${from.shortLabel} to ${to.shortLabel}"
    }

    /** Category from the edit sheet or Needs you. Always becomes the payee's rule (§11). */
    fun setCategory(tx: Tx, categoryId: String, allLikeThis: Boolean, remember: Boolean = true): String = write {
        val target = transactions.firstOrNull { it.id == tx.id } ?: return@write ""
        // A row with no real payee (account label, opaque handle) only ever tags itself.
        val named = hasNamedPayee(target)
        val widen = allLikeThis && named
        val updated = CategoryRules.apply(entries, target.toEntry(), categoryId, widen).associate { it.id to it.categoryId }
        transactions.replaceAll { it.copy(categoryId = updated[it.id]) }
        if (named && remember) payeeRules[CategoryRules.payeeKey(tx.payee)] = categoryId
        val name = category(categoryId)
        val scope = if (widen) "all ${PayeeNames.display(tx.payee)} payments" else PayeeNames.display(tx.payee)
        val note = if (name?.countsDaily == false) " · not counted toward the daily limit" else ""
        "${name?.name} for $scope$note"
    }

    private fun changeTrackedRow(old: Tx, replacement: Tx): Tx {
        if (!old.excluded && old.kind == TxKind.Lent)
            lentBook = lentBook.cancelLend(old.payee,old.amountPaise)
        val oldRepayment = old.repaymentPaise ?: if (old.note == "Repaid") old.amountPaise else 0L
        if (!old.excluded && old.kind == TxKind.Income && oldRepayment > 0)
            lentBook = lentBook.cancelRepayment(old.payee,oldRepayment,old.date)
        if (!replacement.excluded && replacement.kind == TxKind.Lent)
            lentBook = lentBook.lend(replacement.payee,replacement.amountPaise,replacement.date)
        if (!replacement.excluded && replacement.kind == TxKind.Income) {
            val (book,income) = lentBook.repay(replacement.payee,replacement.amountPaise,replacement.date)
            lentBook = book
            val repaid = replacement.amountPaise - income
            val note = when {
                repaid == 0L -> replacement.note.takeUnless { it.startsWith("Repaid") }.orEmpty()
                income == 0L -> "Repaid"
                else -> "Repaid ${formatRupees(repaid)} + income ${formatRupees(income)}"
            }
            return replacement.copy(note = note,repaymentPaise = repaid)
        }
        return replacement.copy(repaymentPaise = 0,note = replacement.note.takeUnless { it.startsWith("Repaid") }.orEmpty())
    }

    /**
     * Money received that could be someone paying you back: incoming credits not already counted as a repayment,
     * newest first. Used by "Link a received payment" on Money owed.
     */
    fun linkableCredits(): List<Tx> = transactions
        .filter { it.kind == TxKind.Income && !it.excluded && it.movesMoneyIn && (it.repaymentPaise ?: 0L) == 0L }
        .sortedByDescending { it.at }

    /**
     * Counts an existing incoming payment as [person] repaying you. The same row is kept, so its account is credited
     * once; it is renamed to the person, and the repayment (up to what is still owed) comes off their debt.
     */
    fun linkRepayment(txId: Long, person: String): String = write {
        val current = transactions.firstOrNull { it.id == txId } ?: return@write ""
        if (current.kind != TxKind.Income || current.excluded || (current.repaymentPaise ?: 0L) > 0L) return@write ""
        val owed = lentBook.outstanding(person)
        if (owed == 0L) return@write ""
        val name = lentBook.debt(person)?.person ?: person
        replace(changeTrackedRow(current, current.copy(payee = name)))
        val left = lentBook.outstanding(person)
        when {
            left > 0 -> "$name repaid ${formatRupees(owed - left)} · ${formatRupees(left)} still owed"
            else -> "$name paid back in full"
        }
    }

    /** Lent / self-transfer toggles (§9). Marking lent opens a debt; un-marking removes it. */
    fun setKind(tx: Tx, kind: TxKind): String = write {
        val current = transactions.firstOrNull { it.id == tx.id } ?: return@write ""
        if (kind != current.kind) replace(changeTrackedRow(current,current.copy(kind = kind)))
        when (kind) {
            TxKind.Lent -> "Lent to ${current.payee} · not counted, added to Owed to you"
            TxKind.Transfer -> "Marked as self-transfer · not counted"
            else -> if (current.kind == TxKind.Lent) "No longer lent" else "No longer a transfer"
        }
    }

    /** Amount, direction and payee edits (§10). A lent row's debt follows its new amount. */
    fun editDetails(tx: Tx, amountPaise: Long, kind: TxKind, payee: String): String = write {
        val current = transactions.firstOrNull { it.id == tx.id } ?: return@write ""
        val name = payee.trim().ifBlank { current.payee }
        if (current.amountPaise != amountPaise || current.kind != kind || current.payee != name)
            replace(changeTrackedRow(current,current.copy(amountPaise = amountPaise, kind = kind, payee = name)))
        "Updated"
    }

    /** "Not a transaction" (§10): kept in history, removed from every total. */
    fun setExcluded(tx: Tx, excluded: Boolean): String = write {
        val current = transactions.firstOrNull { it.id == tx.id } ?: return@write ""
        if (excluded != current.excluded) replace(changeTrackedRow(current,current.copy(excluded = excluded)))
        if (excluded) "Not a transaction · removed from totals" else "Counted again"
    }

    /** "Mark repaid" on Owed to you: settles the rest in cash, nothing added as income. */
    fun markRepaid(debtor: Debtor): String = write {
        lentBook = lentBook.repay(debtor.name, debtor.outstandingPaise, today).first
        "${debtor.name} paid back ${formatRupees(debtor.outstandingPaise)}"
    }

    fun writeOff(debtor: Debtor): String = write {
        lentBook = lentBook.writeOff(debtor.name, today)
        "Wrote off ${formatRupees(debtor.outstandingPaise)} from ${debtor.name}"
    }

    // ---- Needs you (§15.2) -------------------------------------------------------------------

    /**
     * Teach (§7): the message becomes a transaction now. "All like this" also saves the answer
     * against the full template, and every waiting message with the same template is read too.
     */
    fun learn(item: NeedsItem.Unreadable, amountPaise: Long, moneyIn: Boolean, allLikeThis: Boolean = true): String = write {
        needs.remove(item)
        insert(unreadableTx(item, amountPaise, moneyIn))
        if (!allLikeThis) return@write "${formatRupees(amountPaise)} ${if (moneyIn) "received" else "spent"} added"
        val template = Templatizer.template(item.body)
        val index = template.numbers.indexOfFirst { Patterns.toPaise(it.text.filter { c -> c.isDigit() || c == '.' }) == amountPaise }
        templates[template.key] = TemplateRecord(LearnedTemplate(template.key, isTransaction = true, moneyIn = moneyIn, amountIndex = index), item.body)
        val same = needs.filterIsInstance<NeedsItem.Unreadable>().filter { Templatizer.template(it.body).key == template.key }
        var more = 0
        same.forEach { other ->
            val amount = Templatizer.amountAt(Templatizer.template(other.body), index) ?: return@forEach
            needs.remove(other)
            insert(unreadableTx(other, amount, moneyIn))
            more++
        }
        val base = "Learned · ${formatRupees(amountPaise)} ${if (moneyIn) "received" else "spent"} added"
        if (more > 0) "$base · $more more read" else base
    }

    private fun unreadableTx(item: NeedsItem.Unreadable, amountPaise: Long, moneyIn: Boolean): Tx {
        val kind = if (moneyIn) TxKind.Income else TxKind.Spend
        val payee = item.payee.ifBlank { item.account }
        val category = if (moneyIn) null else CategoryRules.categoryFor(payee, payeeRules)
        return Tx(nextId++, payee, item.account, item.at, amountPaise, kind, category, sms = item.body, accountKey = item.accountKey)
    }

    /** "Not a transaction · ignore messages like this": saved as a template so the next one is skipped too. */
    fun ignoreLikeThis(item: NeedsItem.Unreadable): String = write {
        val key = Templatizer.template(item.body).key
        templates[key] = TemplateRecord(LearnedTemplate(key, isTransaction = false, moneyIn = false, amountIndex = -1), item.body)
        val same = needs.filterIsInstance<NeedsItem.Unreadable>().filter { Templatizer.template(it.body).key == key }
        needs.removeAll(same.toSet() + item)
        "Messages like this will be ignored"
    }

    fun notATransaction(item: NeedsItem): String = write {
        needs.remove(item)
        "Marked not a transaction"
    }

    /** Ambiguous 3-digit mask resolved (§4): the debit is added to the chosen account. */
    fun pickAccount(item: NeedsItem.WhichAccount, account: String?): String = write {
        needs.remove(item)
        if (account == null) return@write "Ignored · neither account is yours"
        val key = item.optionKeys.getOrNull(item.options.indexOf(account))
        val kind = if (item.moneyIn) TxKind.Income else TxKind.Spend
        insert(
            Tx(
                nextId++, item.payee, account, item.at, item.amountPaise, kind,
                if (item.moneyIn) null else CategoryRules.categoryFor(item.payee, payeeRules), sms = item.sms,
                accountKey = key, upiRef = item.upiRef,
            ),
        )
        "Added ${formatRupees(item.amountPaise)} to $account"
    }

    /** Self-transfer pair (§9): both rows stay, both stop counting. */
    fun resolveTransfer(item: NeedsItem.PossibleTransfer, isTransfer: Boolean): String = write {
        needs.remove(item)
        if (!isTransfer) return@write "Kept as separate payments"
        transactions.replaceAll { if (it.id == item.outTxId || it.id == item.inTxId) changeTrackedRow(it,it.copy(kind = TxKind.Transfer)) else it }
        "Paired as self-transfer · not counted"
    }

    fun tagPayee(item: NeedsItem, categoryId: String): String = write {
        needs.remove(item)
        val payee = when (item) {
            is NeedsItem.NewPayee -> item.payee
            is NeedsItem.Bulk -> item.payee
            else -> return@write ""
        }
        val sample = transactions.firstOrNull { it.kind == TxKind.Spend && CategoryRules.payeeKey(it.payee) == CategoryRules.payeeKey(payee) }
        if (sample == null) {
            payeeRules[CategoryRules.payeeKey(payee)] = categoryId
            "${category(categoryId)?.name} for future $payee payments"
        } else {
            setCategory(sample, categoryId, allLikeThis = true)
        }
    }

    fun lentFromNeeds(item: NeedsItem.NewPayee): String = write {
        // setKind saves on its own; the card is removed afterwards so this outer save still sees it go.
        val tx = transactions.firstOrNull { it.id == item.txId }
        val message = if (tx == null) "" else setKind(tx, TxKind.Lent)
        needs.remove(item)
        message
    }

    fun skip(item: NeedsItem): String = write {
        needs.remove(item)
        "Skipped"
    }

    // ---- SMS capture (§2–§9) ------------------------------------------------------------------

    val mineAccounts: List<Account> get() = accounts.filter { it.mine }.map { it.account }

    /** First run / "Turn on" (§3): classify every sender and list accounts. Bodies stay in memory. */
    fun startDiscovery(inbox: List<RawSms>, result: DiscoveryResult = SmsDiscovery.discover(inbox)) {
        discoveryInbox = inbox
        discovery = result
    }

    fun cancelDiscovery() {
        discovery = null
        discoveryInbox = emptyList()
    }

    /**
     * "Done" on account confirmation (§4): saves the answers, turns automatic mode on and reads
     * every past message from confirmed senders. Returns how many transactions were added.
     */
    fun confirmAccounts(answers: Map<Account, Boolean>, newestMillis: Long, same: Map<AccountPair, Boolean> = emptyMap()): Int {
        if (!saveAnswers(answers, same)) return 0
        val added = ingest(discoveryInbox)
        finishImport(newestMillis)
        return added
    }

    /**
     * [confirmAccounts] for the screen: the same import in small pieces, pausing between them so the
     * app keeps drawing and Android never sees it as frozen. [onProgress] gets 0..1. If it is
     * cancelled part-way, running it again carries on: every message is read once.
     */
    suspend fun confirmAccountsInSteps(
        answers: Map<Account, Boolean>,
        newestMillis: Long,
        same: Map<AccountPair, Boolean> = emptyMap(),
        onProgress: (Float) -> Unit = {},
    ): Int {
        if (!saveAnswers(answers, same)) return 0
        val inbox = discoveryInbox.sortedBy { it.at }
        var added = 0
        var read = 0
        inbox.chunked(IMPORT_CHUNK).forEach { chunk ->
            added += ingest(chunk)
            read += chunk.size
            onProgress(read.toFloat() / inbox.size)
            kotlinx.coroutines.yield()
        }
        finishImport(newestMillis)
        return added
    }

    /**
     * "Same account?" pairs among the discovered accounts (logic.md §8.4): every two whose last
     * digits match. All are shown; [pairAnswer] gives what the user said before, if anything.
     */
    val discoveryPairs: List<AccountPair>
        get() = discovery?.let { AccountGroups.pairs(it.accounts.map { found -> found.account }) }.orEmpty()

    /** true = same, false = different, null = never asked. */
    fun pairAnswer(pair: AccountPair): Boolean? = when {
        pair.key in differentPairs -> false
        (aliases[pair.a] ?: pair.a) == (aliases[pair.b] ?: pair.b) -> true
        else -> null
    }

    /**
     * Saves the user's answers: which discovered accounts are one account ([same]), and which of the
     * resulting accounts are theirs ([answers], keyed by the account that stands for each group).
     * An account with no answer is left out, so nothing is counted as the user's by default.
     */
    private fun saveAnswers(answers: Map<Account, Boolean>, same: Map<AccountPair, Boolean>): Boolean {
        val found = discovery ?: return false
        val merged = AccountGroups.merge(found.accounts, same.filterValues { it }.keys)
        write {
            senders.putAll(found.senders)
            merged.aliases.forEach { (alias, lead) ->
                aliases[alias] = lead
                accounts.removeAll { it.account == alias }
            }
            // A spelling that used to stand for others now points at the new lead too.
            aliases.entries.toList().forEach { (alias, lead) -> merged.aliases[lead]?.let { aliases[alias] = it } }
            same.filterValues { !it }.keys.forEach { pair ->
                differentPairs += pair.key
                // Taking back an earlier "same": each spelling stands for itself again.
                aliases.entries.removeAll { (alias, lead) -> pair.has(alias) && pair.has(lead) }
            }
            merged.accounts.forEach { f ->
                val mine = answers[f.account] ?: return@forEach
                accounts.removeAll { it.account == f.account }
                accounts += AccountState(f.account, mine)
            }
        }
        disk.savePrefs(prefs())
        return true
    }

    private fun finishImport(newestMillis: Long) {
        automatic = true
        lastScanMillis = maxOf(lastScanMillis, newestMillis)
        disk.savePrefs(prefs())
        cancelDiscovery()
    }

    /** Manual mode keeps everything except capture (§2). Turning on again goes through discovery. */
    fun turnOffAutomatic() {
        automatic = false
        disk.savePrefs(prefs())
    }

    /** Catch-up scan and live capture: ingest whatever is new, then remember how far we read. */
    fun ingestScan(messages: List<RawSms>, newestMillis: Long): Int {
        if (!automatic) return 0
        val added = ingest(messages)
        lastScanMillis = maxOf(lastScanMillis,newestMillis)
        disk.savePrefs(prefs())
        return added
    }

    /**
     * Settings → Accounts: change a Mine / Not mine answer, and make the ledger agree with it.
     * Not mine removes that account's transactions and questions; Mine reads its past messages again.
     */
    fun setAccountMine(account: Account, mine: Boolean): String = write {
        val index = accounts.indexOfFirst { it.account == account }
        if (index >= 0 && accounts[index].mine == mine) return@write ""
        if (index >= 0) accounts[index] = AccountState(account, mine) else accounts += AccountState(account, mine)
        if (mine) {
            rereadAccounts += account
            rereadAccounts += aliases.filterValues { it == account }.keys
            rescanFromMillis = Long.MIN_VALUE
            return@write "${account.label} is yours · its messages are being read"
        }
        rereadAccounts -= account
        val rows = transactions.filter { it.accountKey == account.key }
        rows.filter { it.kind == TxKind.Lent }.forEach { lentBook = lentBook.cancelLend(it.payee, it.amountPaise) }
        val ids = rows.mapTo(HashSet()) { it.id }
        transactions.removeAll(rows.toSet())
        needs.removeAll { item ->
            when (item) {
                is NeedsItem.Unreadable -> item.accountKey == account.key
                is NeedsItem.NewPayee -> item.txId in ids
                is NeedsItem.PossibleTransfer -> item.outTxId in ids || item.inTxId in ids
                else -> false
            }
        }
        val count = if (rows.size == 1) "1 transaction" else "${rows.size} transactions"
        "${account.label} won't be counted · $count removed"
    }

    /**
     * The date of the newest transaction for [account], counting every spelling the user said is
     * the same account. null when it has none. Settings → Accounts uses it to tuck away accounts
     * that have been silent for months; nothing is ever dropped because of it.
     */
    fun lastActivity(account: Account): LocalDate? {
        val keys = HashSet<String>().apply {
            add(account.key)
            aliases.forEach { (alias, lead) -> if (lead == account) add(alias.key) }
        }
        return transactions.asSequence().filter { it.accountKey in keys }.maxOfOrNull { it.date }
    }

    /** The app calls this after the full inbox scan an answer asked for. */
    fun finishRescan() {
        rescanFromMillis = null
        rereadAccounts.clear()
    }

    /** "New account found" (§4): saves the answer; if mine, its messages are read on the next scan. */
    fun answerNewAccount(item: NeedsItem.NewAccount, mine: Boolean): String = write {
        val account = Account.fromKey(item.accountKey) ?: return@write ""
        needs.removeAll { it is NeedsItem.NewAccount && it.accountKey == item.accountKey }
        if (sightings.remove(item.accountKey) != null) sightingsChanged = true
        accounts.removeAll { it.account == account }
        accounts += AccountState(account, mine)
        senders[account.brand] = if (account.isWallet) SenderKind.Wallet else SenderKind.Bank
        if (mine) {
            rescanFromMillis = Long.MIN_VALUE
            "${account.label} added · its messages are being read"
        } else {
            "${account.label} won't be counted"
        }
    }

    /** Settings → Learned messages: forget a template. Rows it read go back to "Couldn't read" (§7). */
    fun forgetTemplate(key: String): String = write {
        val record = templates.remove(key) ?: return@write ""
        if (record.template.isTransaction) {
            val produced = transactions.filter { tx ->
                tx.sms != null && TransactionParser.parse(tx.sms) is ParseResult.Unreadable && Templatizer.template(tx.sms).key == key
            }
            transactions.removeAll(produced.toSet())
            produced.forEach { tx ->
                needs += NeedsItem.Unreadable(nextNeedId++, tx.account, tx.sms!!, tx.account, tx.payee, tx.at, tx.accountKey)
            }
            "Forgot this message format · ${produced.size} back in To review"
        } else {
            "Forgot this message format"
        }
    }

    /**
     * Idempotent ingest (§6–§9): every message key is read once. New rows are batched and the list
     * is sorted once, so a first import of thousands of messages stays fast.
     */
    fun ingest(messages: List<RawSms>): Int {
        // Messages of an account just switched to Mine were skipped before: they are read again,
        // unless the ledger already holds the row that message made.
        val reread = rereadAccounts.toList()
        val have = if (reread.isEmpty()) emptySet() else transactions.mapNotNullTo(HashSet()) { tx -> tx.sms?.let { it to tx.at } }
        fun again(sms: RawSms): Boolean {
            if (reread.isEmpty() || (sms.body to sms.at) in have) return false
            val brand = SenderNormalizer.brand(sms.sender) ?: return false
            val atBrand = reread.filter { it.brand == brand }
            if (atBrand.isEmpty()) return false
            if (atBrand.any { it.isWallet }) return true
            val runs = Patterns.allMaskedDigits(sms.body)
            return atBrand.any { account -> runs.any { Patterns.compatible(account.digits, it) } }
        }
        val fresh = messages.filter { it.key !in processed || again(it) }.sortedBy { it.at }
        if (fresh.isEmpty()) return 0
        val done = ArrayList<String>(fresh.size)
        var added = 0
        write(done) {
            val batch = ArrayList<Tx>()
            // Messages are read oldest first, so batch rows are in time order: rows that fell out of
            // the look-back window stay out, and each message only looks at its own last day.
            var windowStart = 0
            val window = Duration.ofHours(maxOf(SmsDefaults.DUPLICATE_WINDOW_HOURS, SmsDefaults.MANUAL_MERGE_HOURS))
            // Saved rows near these messages in time; the rest of the ledger is never scanned per message.
            val from = fresh.first().at.minus(window)
            val to = fresh.last().at.plus(window)
            val nearby = transactions.indices.filter { transactions[it].at in from..to }
            fresh.forEach { sms ->
                while (windowStart < batch.size && Duration.between(batch[windowStart].at, sms.at) > window) windowStart++
                // One message the readers choke on must not stop the import. It is left unmarked,
                // so a later version of the app reads it again.
                val outcome = try {
                    SmsIngest.process(sms, context(sms, nearby, batch.subList(windowStart, batch.size)))
                } catch (e: Exception) {
                    val at = sms.at.atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
                    retryFrom = minOf(retryFrom,at - 1)
                    return@forEach
                }
                if (outcome !is Outcome.NewAccount) done += sms.key
                if (apply(sms, outcome, batch)) added++
            }
            if (batch.isNotEmpty()) {
                val sorted = (transactions + batch).sortedForList()
                transactions.clear(); transactions += sorted
            }
            refreshBulk()
        }
        processed += done
        if (sightingsChanged) {
            sightingsChanged = false
            disk.savePrefs(prefs())
        }
        return added
    }

    private fun Tx.direction(): Direction = if (originalCredit == true || kind == TxKind.Income ||
        (kind == TxKind.Transfer && originalCredit == null && (sms?.let(com.smsledger.core.sms.TransactionParser::parse) as? com.smsledger.core.sms.ParseResult.Parsed)?.direction == Direction.Credit)) Direction.Credit else Direction.Debit

    private fun context(sms: RawSms, nearby: List<Int>, batch: List<Tx>): IngestContext {
        // [nearby] holds positions in the saved list, which is not reordered during an import. Rows are looked up live, so a row changed earlier in this import (merged, paired) is seen as it is now.
        val rows = nearby.asSequence().map { transactions[it] } + batch.asSequence()
        val near = rows.filter { !it.excluded && it.kind != TxKind.Transfer }
        fun minutes(tx: Tx) = Duration.between(tx.at, sms.at).abs().toMinutes()
        // A day of SMS-backed rows: the matchers apply their own, shorter windows. Rows already linked
        // as a self-transfer stay in, so a repeat alert for one is still recognised (logic.md §11.2).
        val recent = rows
            .filter { !it.excluded && it.accountKey != null && minutes(it) <= SmsDefaults.DUPLICATE_WINDOW_HOURS * 60 }
            .map { Candidate(it.id, it.amountPaise, it.direction(), it.at, it.accountKey!!, it.upiRef, linked = it.kind == TxKind.Transfer) }
            .toList()
        val manual = near
            // Hand-entered rows (no SMS behind them), with or without an account chosen, can merge with the bank message.
            .filter { it.sms == null && minutes(it) <= SmsDefaults.MANUAL_MERGE_HOURS * 60 }
            .map { Candidate(it.id, it.amountPaise, it.direction(), it.at, MANUAL, payee = it.payee) }.toList()
        return IngestContext(
            senders = senders,
            mine = withSpellings(mineAccounts),
            notMine = withSpellings(accounts.filterNot { it.mine }.map { it.account }),
            aliases = aliases,
            templates = templates.mapValues { it.value.template },
            recent = recent,
            manual = manual,
        )
    }

    /** [list] plus every other spelling the user said is the same account as one of them. */
    private fun withSpellings(list: List<Account>): List<Account> {
        if (aliases.isEmpty()) return list
        val set = list.toSet()
        return list + aliases.filterValues { it in set }.keys
    }

    /** Applies one decision. Returns true when a new ledger row was added. */
    private fun apply(sms: RawSms, outcome: Outcome, batch: MutableList<Tx>): Boolean {
        val brand = SenderNormalizer.brand(sms.sender) ?: sms.sender
        when (outcome) {
            Outcome.Ignore, is Outcome.Skip -> return false
            is Outcome.Label -> {
                update(outcome.txId, batch) { tx -> if (tx.payee.looksGeneric(tx)) tx.copy(payee = outcome.payee) else tx }
                return false
            }
            is Outcome.Unreadable -> {
                val account = outcome.account
                needs += NeedsItem.Unreadable(
                    nextNeedId++, account?.shortLabel ?: BankNames.name(brand), sms.body, account?.shortLabel ?: BankNames.name(brand),
                    Patterns.counterparty(sms.body).orEmpty(), sms.at, account?.key,
                )
                return false
            }
            is Outcome.AskAccount -> {
                needs += NeedsItem.WhichAccount(
                    nextNeedId++, "${BankNames.short(outcome.brand)} ••${outcome.digits?.takeLast(4) ?: "?"}", outcome.amountPaise, sms.at,
                    outcome.counterparty ?: BankNames.name(outcome.brand), outcome.candidates.map { it.shortLabel }, sms.body,
                    outcome.candidates.map { it.key }, outcome.direction == Direction.Credit, outcome.upiRef,
                )
                return false
            }
            is Outcome.NewAccount -> {
                // An unknown account is asked about only once enough messages name it. Until then
                // its messages wait unread, so nothing is lost if it turns out to be the user's.
                val key = outcome.account.key
                if (needs.none { it is NeedsItem.NewAccount && it.accountKey == key }) {
                    val seen = sightings.getOrPut(key) { HashSet() }
                    if (seen.add(sms.key)) sightingsChanged = true
                    // Only one card waits at a time; the next account is asked once this one is answered.
                    if (seen.size >= SmsDefaults.NEW_ACCOUNT_MIN_MESSAGES && needs.none { it is NeedsItem.NewAccount }) {
                        sightings.remove(key)
                        needs += NeedsItem.NewAccount(nextNeedId++, key, outcome.account.label, brand, sms.body, sms.at)
                    }
                }
                return false
            }
            is Outcome.Add -> return add(sms, outcome, batch)
        }
    }

    private fun add(sms: RawSms, out: Outcome.Add, batch: MutableList<Tx>): Boolean {
        val account = out.account
        out.mergeWithManual?.let { manualId ->
            // §8: the bank SMS supplies account and time; the manual entry keeps category and note.
            update(manualId, batch) { it.copy(account = account.shortLabel, accountKey = account.key, at = sms.at, sms = sms.body, upiRef = out.upiRef) }
            return false
        }
        val moneyIn = out.direction == Direction.Credit
        val payee = out.counterparty?.let { if (PayeeNames.isOpaque(it)) PayeeNames.UPI_PAYMENT else it }
            ?: if (account.isWallet && moneyIn) "Added to ${account.shortLabel}" else account.shortLabel
        val named = PayeeNames.isNamed(payee, accountLabels + account.shortLabel)
        var note = ""
        var repayment = 0L
        var kind = if (moneyIn) TxKind.Income else TxKind.Spend
        if (out.transfer?.confidence != Confidence.Auto && moneyIn && out.counterparty != null && lentBook.outstanding(payee) > 0) {
            // §9: a repayment from someone who owes you closes the debt instead of counting as income.
            val (book, income) = lentBook.repay(payee, out.amountPaise, sms.at.toLocalDate())
            lentBook = book
            repayment = out.amountPaise - income
            note = if (income == 0L) "Repaid" else "Repaid ${formatRupees(out.amountPaise - income)} + income ${formatRupees(income)}"
        }
        val id = nextId++
        val pairing = out.transfer
        when (pairing?.confidence) {
            Confidence.Auto -> {
                kind = TxKind.Transfer
                needs.removeAll { it is NeedsItem.NewPayee && it.txId == pairing.otherId }
                update(pairing.otherId, batch) { changeTrackedRow(it,it.copy(kind = TxKind.Transfer)) }
            }
            Confidence.Possible -> {
                val other = find(pairing.otherId, batch)
                if (other != null) {
                    val (debit, credit) = if (moneyIn) other to null else null to other
                    val outLine = if (debit != null) "${formatRupees(debit.amountPaise)} out of ${debit.account}" else "${formatRupees(out.amountPaise)} out of ${account.shortLabel}"
                    val inLine = if (credit != null) "${formatRupees(credit.amountPaise)} into ${credit.account}" else "${formatRupees(out.amountPaise)} into ${account.shortLabel}"
                    val gapMin = Duration.between(other.at, sms.at).abs().toMinutes()
                    val fee = kotlin.math.abs(other.amountPaise - out.amountPaise)
                    needs += NeedsItem.PossibleTransfer(
                        nextNeedId++, if (moneyIn) other.id else id, if (moneyIn) id else other.id, outLine, inLine,
                        "$gapMin min apart" + if (fee > 0) " · fee ${formatRupees(fee)}" else "", sms.body,
                    )
                }
            }
            null -> Unit
        }
        val category = if (kind == TxKind.Spend && named) CategoryRules.categoryFor(payee, payeeRules) else null
        batch += Tx(id, payee, account.shortLabel, sms.at, out.amountPaise, kind, category, sms.body, note, accountKey = account.key, upiRef = out.upiRef, originalCredit = moneyIn, repaymentPaise = repayment)
        // §11/§15: a new payee is asked once; older imports don't flood the queue.
        if (kind == TxKind.Spend && category == null && named && Duration.between(sms.at, clock()).toDays() <= NEW_PAYEE_DAYS &&
            needs.none { (it as? NeedsItem.NewPayee)?.payee?.let(CategoryRules::payeeKey) == CategoryRules.payeeKey(payee) }
        ) {
            needs += NeedsItem.NewPayee(nextNeedId++, id, payee, out.amountPaise, com.smsledger.ui.model.dayLabel(sms.at.toLocalDate(), today), sms.body)
        }
        return true
    }

    /** Cards raised earlier for a "payee" that was really an account label or opaque handle: they cover nothing real. */
    private fun dropNamelessCards() {
        val labels = accountLabels
        needs.removeAll { (it is NeedsItem.Bulk && !PayeeNames.isNamed(it.payee, labels)) || (it is NeedsItem.NewPayee && !PayeeNames.isNamed(it.payee, labels)) }
    }

    /** Three or more untagged payments to one payee become one "Tag in one go" card (§15.5). */
    private fun refreshBulk() {
        dropNamelessCards()
        val untagged = transactions.filter { it.kind == TxKind.Spend && it.categoryId == null && !it.excluded && hasNamedPayee(it) }
            .groupBy { CategoryRules.payeeKey(it.payee) }.filter { it.value.size >= BULK_MIN }
        untagged.forEach { (key, rows) ->
            // The one card covers every payment to this payee, including ones that arrive after it was raised.
            needs.removeAll { it is NeedsItem.NewPayee && CategoryRules.payeeKey(it.payee) == key }
            if (needs.any { it is NeedsItem.Bulk && CategoryRules.payeeKey(it.payee) == key }) return@forEach
            needs += NeedsItem.Bulk(nextNeedId++, rows.first().payee, rows.first().sms ?: rows.first().payee)
        }
    }

    private fun find(id: Long, batch: List<Tx>): Tx? = batch.firstOrNull { it.id == id } ?: transactions.firstOrNull { it.id == id }

    private fun update(id: Long, batch: MutableList<Tx>, change: (Tx) -> Tx) {
        val inBatch = batch.indexOfFirst { it.id == id }
        if (inBatch >= 0) { batch[inBatch] = change(batch[inBatch]); return }
        val index = transactions.indexOfFirst { it.id == id }
        if (index >= 0) transactions[index] = change(transactions[index])
    }

    /** A VPA, phone number or account label: a merchant label can replace it (§8). */
    private fun String.looksGeneric(tx: Tx): Boolean = isBlank() || contains('@') || all { it.isDigit() || it == '+' } || this == tx.account

    // ---- Helpers -----------------------------------------------------------------------------

    private fun insert(tx: Tx) {
        transactions += tx
        val sorted = transactions.sortedForList()
        transactions.clear(); transactions += sorted
    }

    private fun replace(tx: Tx) {
        val index = transactions.indexOfFirst { it.id == tx.id }
        if (index >= 0) transactions[index] = tx
    }

    /** Newest first. */
    private fun List<Tx>.sortedForList() = sortedWith(compareByDescending<Tx> { it.at }.thenByDescending { it.id })
}
