package com.smsledger.core.ledger

import com.smsledger.core.sms.SmsDefaults
import java.time.Duration
import java.time.LocalDateTime

/** One side of a self-transfer, as the timeline sees it. */
data class TransferLeg(
    val id: Long,
    val at: LocalDateTime,
    val amountPaise: Long,
    val credit: Boolean,
    /** Stable account key; legs of one transfer are on different accounts. */
    val accountKey: String?,
)

/** A confirmed own-account transfer: the debit leg and the credit leg, shown as one entry. */
data class TransferPair(val out: TransferLeg, val into: TransferLeg) {
    /** The amount that left the source account. */
    val movedPaise: Long get() = out.amountPaise
    val feePaise: Long get() = (out.amountPaise - into.amountPaise).coerceAtLeast(0)
}

/**
 * Pairs the two rows of each confirmed self-transfer so the combined Activity timeline lists them once.
 * A pairing is a debit and a credit on different accounts, inside the transfer window, with amounts equal
 * up to the allowed fee. Each leg is used once; the closest in time wins. A transfer marked by hand on a
 * single row has no partner and stays a single entry.
 */
object TransferPairs {
    fun pair(legs: List<TransferLeg>): List<TransferPair> {
        val debits = legs.filterNot { it.credit }.sortedWith(compareBy<TransferLeg> { it.at }.thenBy { it.id })
        val credits = legs.filter { it.credit }.toMutableList()
        val window = Duration.ofMinutes(SmsDefaults.TRANSFER_WINDOW_MINUTES)
        val pairs = ArrayList<TransferPair>()
        for (debit in debits) {
            val tolerance = SmsDefaults.feeTolerance(debit.amountPaise)
            val match = credits
                .filter {
                    it.accountKey != debit.accountKey &&
                        Duration.between(debit.at, it.at).abs() <= window &&
                        it.amountPaise <= debit.amountPaise &&
                        debit.amountPaise - it.amountPaise <= tolerance
                }
                .minWithOrNull(compareBy<TransferLeg> { Duration.between(debit.at, it.at).abs() }.thenBy { it.id })
                ?: continue
            credits.remove(match)
            pairs += TransferPair(debit, match)
        }
        return pairs
    }

    /** Ids of the credit legs that are folded into a pair: the combined timeline hides them. */
    fun hiddenLegIds(pairs: List<TransferPair>): Set<Long> = pairs.mapTo(HashSet()) { it.into.id }
}
