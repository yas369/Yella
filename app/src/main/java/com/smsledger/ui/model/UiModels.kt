package com.smsledger.ui.model

import com.smsledger.core.ledger.AccountBalance
import com.smsledger.core.sms.Direction
import com.smsledger.core.sms.ParseResult
import com.smsledger.core.sms.TransactionParser
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

/** UI-facing models. Stored data maps into these; screens never see Room entities. */

enum class TxKind { Spend, Income, Transfer, Lent }

data class Category(val id: String, val name: String, val countsDaily: Boolean = true)

data class Tx(
    val id: Long,
    val payee: String,
    val account: String,
    val at: LocalDateTime,
    val amountPaise: Long,
    val kind: TxKind,
    val categoryId: String? = null,
    val sms: String? = null,
    val note: String = "",
    /** Marked "not a transaction" (§10): stays in history, never counted. */
    val excluded: Boolean = false,
    /** Account key (`HDFCBK|4821`) for SMS-backed rows; null for manual entries. */
    val accountKey: String? = null,
    /** UPI reference from the SMS, used to match merchant labels (§8). */
    val upiRef: String? = null,
    val repaymentPaise: Long? = null,
    val originalCredit: Boolean? = null,
) {
    val incomePaise: Long? get() = when {
        excluded || kind != TxKind.Income -> 0L
        repaymentPaise != null -> (amountPaise - repaymentPaise).coerceAtLeast(0)
        note == "Repaid" -> 0L
        note.startsWith("Repaid") -> null // Older mixed payments have no recorded split.
        else -> amountPaise
    }

    val date: LocalDate get() = at.toLocalDate()

    /**
     * True when the bank counted this row as money arriving. Self-transfer rows keep the direction of
     * the message they came from; older ones without it are read from the SMS again.
     */
    val movesMoneyIn: Boolean get() = originalCredit == true || kind == TxKind.Income ||
        (kind == TxKind.Transfer && originalCredit == null && (sms?.let(TransactionParser::parse) as? ParseResult.Parsed)?.direction == Direction.Credit)

    /** "9:12 am" */
    val time: String get() = at.format(TimeFormat).lowercase(Locale.ENGLISH)

    /** 0 = today, 1 = yesterday, … */
    val daysAgo: Int get() = ChronoUnit.DAYS.between(date, LocalDate.now()).toInt()
}

private val TimeFormat = DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH)

/** design.md §8 dates: "Today", "Yesterday", then "12 Sep"; the year only when it isn't this year. */
fun dayLabel(date: LocalDate, today: LocalDate = LocalDate.now()): String = when (date) {
    today -> "Today"
    today.minusDays(1) -> "Yesterday"
    else -> date.format(DateTimeFormatter.ofPattern(if (date.year == today.year) "d MMM" else "d MMM yyyy", Locale.ENGLISH))
}

/** Everything uncertain (§15.2). Each item carries what the ledger needs once the user answers. */
sealed interface NeedsItem {
    val id: Long

    /** The SMS that raised the question. Every decision card shows it (design.md §6). */
    val sms: String

    /** A confirmed sender's message the parser couldn't read (§7). Teaching it adds the transaction. */
    data class Unreadable(
        override val id: Long,
        val sender: String,
        val body: String,
        /** Account label, or the sender when the digits don't resolve. */
        val account: String,
        val payee: String,
        val at: LocalDateTime,
        val accountKey: String? = null,
    ) : NeedsItem {
        override val sms: String get() = body
        val daysAgo: Int get() = ChronoUnit.DAYS.between(at.toLocalDate(), LocalDate.now()).toInt()
    }

    /** 3-digit mask that fits more than one known account (§4). Picking one adds the transaction. */
    data class WhichAccount(
        override val id: Long,
        val prompt: String,
        val amountPaise: Long,
        val at: LocalDateTime,
        val payee: String,
        /** Labels shown on the buttons ("HDFC ••4821"), in the same order as [optionKeys]. */
        val options: List<String>,
        override val sms: String,
        val optionKeys: List<String> = emptyList(),
        val moneyIn: Boolean = false,
        val upiRef: String? = null,
    ) : NeedsItem {
        val daysAgo: Int get() = ChronoUnit.DAYS.between(at.toLocalDate(), LocalDate.now()).toInt()
    }

    /** Unknown digits at a known bank, or an unconfirmed wallet (§4): Mine / Not mine, then the SMS is read. */
    data class NewAccount(
        override val id: Long,
        val accountKey: String,
        val label: String,
        val sender: String,
        val body: String,
        val at: LocalDateTime,
    ) : NeedsItem {
        override val sms: String get() = body
    }

    /** Debit + credit between own accounts, amounts within fee tolerance (§9). Both rows exist already. */
    data class PossibleTransfer(
        override val id: Long,
        val outTxId: Long,
        val inTxId: Long,
        val outLine: String,
        val inLine: String,
        val gap: String,
        override val sms: String,
    ) : NeedsItem

    /** First debit from a payee with no category rule yet (§11). */
    data class NewPayee(
        override val id: Long,
        val txId: Long,
        val payee: String,
        val amountPaise: Long,
        val whenLabel: String,
        override val sms: String,
    ) : NeedsItem

    /** Several untagged debits from one payee: one answer tags them all (§15.5). */
    data class Bulk(override val id: Long, val payee: String, override val sms: String) : NeedsItem
}

data class LentEntry(val label: String, val amountPaise: Long, val isRepayment: Boolean = false)

/** One person in "Owed to you", built from the core LentBook. */
data class Debtor(
    val id: Long,
    val name: String,
    val handle: String,
    val since: String,
    val entries: List<LentEntry>,
    val outstandingPaise: Long,
)

/** One confirmed account on Home: the bank's name and masked digits, and where its balance comes from. */
data class AccountRow(
    /** Stable account key (`HDFCBK|4821`): the same last four digits at two banks are two accounts. */
    val key: String,
    /** "HDFC Bank ••4821", derived from the bank sender and masked digits; never a nickname. */
    val label: String,
    /** The label SMS-backed rows carry in [Tx.account], used to filter Activity to this account. */
    val activityLabel: String,
    val balance: AccountBalance,
)
