package com.smsledger.core.ledger

/** What a row is, for the words in its title. Spending and income keep their own wording from transfers and loans. */
enum class TitleKind { Paid, Received, Transfer, Lent }

/**
 * The primary label on an Activity row (§3): built from direction and counterparty, so "sent … to RR PG
 * FOR GENTS" reads "Paid RR PG FOR GENTS". A bank sender ID, an account number or an opaque UPI handle is
 * never passed off as a person: those rows read "UPI payment" or "Payment received" and keep the
 * identifier for the detail sheet.
 */
object PaymentTitles {
    const val PAYMENT_RECEIVED = "Payment received"
    const val CASH_PAYMENT = "Cash payment"
    const val TRANSFER = "Transfer between your accounts"
    const val MONEY_LENT = "Money lent"

    fun title(kind: TitleKind, payee: String, accountLabels: Set<String> = emptySet()): String {
        val named = PayeeNames.isNamed(payee, accountLabels)
        val name = payee.trim()
        return when (kind) {
            TitleKind.Paid -> when {
                named -> "Paid $name"
                payee.trim().equals("cash spend", ignoreCase = true) -> CASH_PAYMENT
                else -> PayeeNames.UPI_PAYMENT
            }
            TitleKind.Received -> if (named) "Received from $name" else PAYMENT_RECEIVED
            TitleKind.Lent -> if (named) "Lent to $name" else MONEY_LENT
            TitleKind.Transfer -> TRANSFER
        }
    }

    /** The one-letter badge on a row: the counterparty's initial, or null when there is no person to name (the UI then draws an icon). */
    fun initial(payee: String, accountLabels: Set<String> = emptySet()): Char? =
        payee.trim().takeIf { PayeeNames.isNamed(it, accountLabels) }?.firstOrNull { it.isLetterOrDigit() }?.uppercaseChar()
}
