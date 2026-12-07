package com.smsledger.core.ledger

import com.smsledger.core.sms.Patterns
import java.time.LocalDateTime

/** Where an account's balance on Home comes from, in words the user can read. */
enum class BalanceBasis { BankReported, Estimated, Unavailable }

/**
 * One money movement on one account, as the balance rules see it. UI and storage models map to this.
 *
 * [reportedBalancePaise] is the closing balance printed in the same SMS. A balance printed next to a
 * transaction already includes that transaction, so it is never applied on top of itself.
 */
data class BalanceMovement(
    val id: Long,
    val at: LocalDateTime,
    val amountPaise: Long,
    val credit: Boolean,
    val reportedBalancePaise: Long? = null,
    /** Marked "not a transaction", or otherwise unresolved: moves nothing and anchors nothing. */
    val ignored: Boolean = false,
    /** Two movements with the same non-null key are one bank event seen twice (a repeated alert). */
    val dedupeKey: String? = null,
)

/** [paise] is null exactly when [basis] is [BalanceBasis.Unavailable]. */
data class AccountBalance(
    val basis: BalanceBasis,
    val paise: Long?,
    /** When the figure was last touched: the newest movement applied, or the bank's own timestamp. */
    val asOf: LocalDateTime?,
    /** Time of the bank-reported balance the figure starts from. */
    val anchorAt: LocalDateTime? = null,
    /** Movements applied on top of the anchor. Zero means the figure is exactly what the bank reported. */
    val appliedAfterAnchor: Int = 0,
) {
    companion object {
        val Unavailable = AccountBalance(BalanceBasis.Unavailable, null, null)
    }
}

/**
 * Per-account balance (Home, §2): the latest reliable dated bank balance is the anchor; confirmed
 * later debits and credits are applied once each to reach an estimate. A newer bank balance replaces
 * the estimate. With no anchor the balance is unavailable rather than guessed.
 */
object AccountBalances {

    private val BALANCE = Regex(
        """(?i)\b(?:avl\.?\s*bal(?:ance)?|available\s+(?:bal(?:ance)?)|(?:closing\s+|clr\.?\s*)?bal(?:ance)?)\s*[:.\-]?\s*(?:is\s+)?(?:rs\.?|inr|₹)\s*(-?[0-9][0-9,]*(?:\.\d{1,2})?)(?![\d.])""",
    )

    /** The balance an SMS reports after its transaction, in paise, or null when it names none. */
    fun reportedIn(body: String?): Long? {
        if (body == null) return null
        val number = BALANCE.find(body)?.groupValues?.get(1) ?: return null
        val paise = Patterns.toPaise(number.removePrefix("-")) * if (number.startsWith("-")) -1 else 1
        // toPaise answers 0 for "not a usable amount"; a genuine zero balance is all zeros.
        return if (paise != 0L || number.removePrefix("-").all { it == '0' || it == ',' || it == '.' }) paise else null
    }

    fun compute(movements: List<BalanceMovement>): AccountBalance {
        val ordered = movements
            .filterNot { it.ignored }
            .sortedWith(compareBy<BalanceMovement> { it.at }.thenBy { it.id })
        val seen = HashSet<String>()
        val unique = ordered.filter { it.dedupeKey == null || seen.add(it.dedupeKey) }

        val anchorIndex = unique.indexOfLast { it.reportedBalancePaise != null }
        if (anchorIndex < 0) return AccountBalance.Unavailable
        val anchor = unique[anchorIndex]
        val later = unique.subList(anchorIndex + 1, unique.size)
        val estimate = later.fold(anchor.reportedBalancePaise!!) { total, m -> if (m.credit) total + m.amountPaise else total - m.amountPaise }
        return AccountBalance(
            basis = if (later.isEmpty()) BalanceBasis.BankReported else BalanceBasis.Estimated,
            paise = estimate,
            asOf = (later.lastOrNull() ?: anchor).at,
            anchorAt = anchor.at,
            appliedAfterAnchor = later.size,
        )
    }

    /** "Bank balance", "Estimated" or "Balance unavailable": what the figure is, in words. */
    fun basisLabel(balance: AccountBalance): String = when (balance.basis) {
        BalanceBasis.BankReported -> "Bank balance"
        BalanceBasis.Estimated -> "Estimated"
        BalanceBasis.Unavailable -> "Balance unavailable"
    }
}
