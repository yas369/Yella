package com.smsledger.core.sms

/**
 * Every matching window and tolerance in one place (spec §8, §9; plan defaults D3–D6).
 * Working defaults: change them here, never inline.
 */
object SmsDefaults {
    /** A merchant/payment-app SMS labels a bank payment within this window (§8). */
    const val LABEL_WINDOW_MINUTES = 30L
    /** A bank SMS merges with a manual entry within this window (§8 default "a few hours"). */
    const val MANUAL_MERGE_HOURS = 6L
    /** Debit and credit between own accounts this close can be a self-transfer (logic.md §12). */
    const val TRANSFER_WINDOW_MINUTES = 30L
    /** A second alert with the same UPI reference this close is the same payment (logic.md §11.2). */
    const val DUPLICATE_WINDOW_HOURS = 24L
    /** A catch-up scan re-reads this far before the last scan, for late deliveries (logic.md §20). */
    const val CATCH_UP_OVERLAP_DAYS = 3L
    /** A message matches a learned template when this share of its words is the same (logic.md §9). */
    const val TEMPLATE_OVERLAP = 0.8
    /**
     * An account or wallet is put to the user ("is this yours?") only once this many transaction
     * messages name it as the user's own (logic.md §8.3.1). The other party's account in a message
     * is never counted at all (§8.6), so the bar only has to keep out one-off misreads.
     */
    const val ACCOUNT_MIN_MESSAGES = 3

    /**
     * After first setup, an account the user has not answered about is put to them ("New account
     * found") only once this many messages name it, and only one such card waits at a time. Higher
     * than [ACCOUNT_MIN_MESSAGES] on purpose: the first run is quick, later surprises must earn a card.
     */
    const val NEW_ACCOUNT_MIN_MESSAGES = 10

    /** An account with no transaction for this many months is listed under "Inactive accounts". Display only: it is still read and counted. */
    const val INACTIVE_AFTER_MONTHS = 6L
    const val FEE_CAP_PAISE = 5_000L
    const val FEE_PERCENT = 2L

    /** Allowed self-transfer fee: at most ₹50 or 2% of the debit, whichever is smaller. */
    fun feeTolerance(debitPaise: Long): Long = minOf(FEE_CAP_PAISE, debitPaise * FEE_PERCENT / 100)
}
