package com.smsledger.core.ledger

/**
 * Tells a real payee ("Swiggy", "RR PG FOR GENTS") from a placeholder that must never be grouped:
 * an account label, a bare phone number, or an opaque UPI handle made of a long hex string.
 */
object PayeeNames {
    /** What an opaque handle is shown as. */
    const val UPI_PAYMENT = "UPI payment"

    private val OPAQUE_VPA = Regex("""(?i)^[0-9a-f]{16,}@[a-z0-9]+$""")

    /** A bank sender header ("AD-HDFCBK", "VM-SLCBNK-S") is the bank talking, never a person. */
    private val SENDER_ID = Regex("""^[A-Z]{2}-[A-Z0-9]{3,10}(-[A-Z])?$""")

    /** An account reference ("XX4821", "A/c 4821", "••4821", a long account number) is the user's or a bank's, not a payee. */
    private val ACCOUNT_REF = Regex("""(?i)^(?:(?:a/?c|acct|account)\.?\s*(?:no\.?\s*)?)?(?:[x*•]{1,}\s*)?\d{4,}$""")

    /** Placeholders the app writes itself when a message or the user named nobody. */
    private val PLACEHOLDERS = setOf("cash spend", "received", "payment", "unknown")

    fun isOpaque(payee: String): Boolean = OPAQUE_VPA.matches(payee.trim())

    fun isPlaceholder(payee: String): Boolean = payee.trim().lowercase() in PLACEHOLDERS

    /** The text to show for [payee]: opaque handles read as "UPI payment". */
    fun display(payee: String): String = if (isOpaque(payee)) UPI_PAYMENT else payee

    /**
     * True when [payee] names a person or business, so "all payments to X" means something.
     * [accountLabels] are the labels the app itself uses as a fallback ("SLCBNK ••2721").
     */
    fun isNamed(payee: String, accountLabels: Set<String>): Boolean {
        val p = payee.trim()
        return p.isNotEmpty() &&
            p != UPI_PAYMENT &&
            p !in accountLabels &&
            !isOpaque(p) &&
            !isPlaceholder(p) &&
            !SENDER_ID.matches(p) &&
            !ACCOUNT_REF.matches(p) &&
            !p.all { it.isDigit() || it == '+' || it == ' ' }
    }
}
