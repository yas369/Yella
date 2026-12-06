package com.smsledger.core.sms

import java.time.LocalDate

/**
 * "Inactive accounts": a display-only grouping for Settings → Accounts. An inactive account is
 * still read and counted, and goes back to the main list as soon as a new transaction arrives.
 * An account with no transaction at all is never called inactive, because there is nothing to
 * measure the silence against.
 */
object AccountActivity {
    fun isInactive(lastActivity: LocalDate?, today: LocalDate, months: Long = SmsDefaults.INACTIVE_AFTER_MONTHS): Boolean =
        lastActivity != null && lastActivity.plusMonths(months).isBefore(today)
}
