package com.smsledger.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import com.smsledger.core.ledger.PaymentTitles
import com.smsledger.core.ledger.TitleKind
import com.smsledger.core.money.formatRupees
import com.smsledger.ui.model.Category
import com.smsledger.ui.model.Tx
import com.smsledger.ui.model.TxKind
import com.smsledger.ui.model.dayLabel
import com.smsledger.ui.theme.LedgerTheme
import com.smsledger.ui.theme.MoneyStyles
import com.smsledger.ui.theme.Size
import com.smsledger.ui.theme.Space

/** Above this font scale the amount drops below the payee instead of squeezing it (§10). */
private const val STACK_FONT_SCALE = 1.5f

/**
 * One ledger row (§6): payee over "account · time" on the left, amount right-aligned on the right.
 * A round tile on the left shows what the money was for. Tap opens edit. Lent rows are grey *and* say "Lent".
 * [showDay] adds the day to the caption for lists that aren't grouped by day.
 */
@Composable
fun TransactionRow(
    tx: Tx,
    category: Category?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    showDay: Boolean = false,
    /** Replaces the derived title, e.g. for a self-transfer shown once with both accounts. */
    title: String = rowTitle(tx),
    /** Replaces the derived caption (category · account · time). */
    caption: String? = null,
) {
    val c = LedgerTheme.colors
    val greyed = tx.kind == TxKind.Lent || tx.excluded
    val primary = if (greyed) c.lent else c.text
    val amountColor = when {
        greyed -> c.lent
        tx.kind == TxKind.Income -> c.credit
        tx.kind == TxKind.Transfer -> c.textSecondary
        else -> c.text
    }
    val stacked = LocalDensity.current.fontScale >= STACK_FONT_SCALE
    val payee: @Composable (Modifier) -> Unit = { m ->
        Column(m) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = primary)
            Text(
                caption ?: rowCaption(tx, category, showDay),
                style = MaterialTheme.typography.bodySmall,
                color = c.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
    val amount: @Composable (Alignment.Horizontal) -> Unit = { align ->
        Column(horizontalAlignment = align) {
            Text(amountLabel(tx), style = MoneyStyles.Row, color = amountColor)
            tagText(tx, category)?.let { (text, color) ->
                Text(text, style = MaterialTheme.typography.bodySmall, color = if (color == Color.Unspecified) c.textSecondary else color)
            }
        }
    }
    val base = modifier
        .fillMaxWidth()
        .clickable(onClickLabel = "Edit transaction", role = Role.Button, onClick = onClick)
        .defaultMinSize(minHeight = Size.Row)
        .padding(horizontal = Space.Gutter, vertical = Space.M)
    val glyph = txGlyph(tx, category)
    if (stacked) {
        Column(base) {
            payee(Modifier)
            amount(Alignment.Start)
        }
    } else {
        Row(base, verticalAlignment = Alignment.CenterVertically) {
            RoundTile(glyph)
            Spacer(Modifier.width(Space.M))
            payee(Modifier.weight(1f))
            Spacer(Modifier.width(Space.M))
            amount(Alignment.End)
        }
    }
}

/**
 * The name on the row, built from direction and counterparty: "Paid RR PG FOR GENTS", "Received from
 * Rahul S", or "UPI payment" / "Payment received" when the message named nobody. The account label is
 * already in the caption, so it is never repeated as the title.
 */
fun rowTitle(tx: Tx): String {
    val kind = when {
        tx.kind == TxKind.Transfer -> TitleKind.Transfer
        tx.kind == TxKind.Lent -> TitleKind.Lent
        tx.kind == TxKind.Income -> TitleKind.Received
        else -> TitleKind.Paid
    }
    if (kind == TitleKind.Transfer) return PaymentTitles.TRANSFER
    val name = tx.payee.trim().takeIf { com.smsledger.core.ledger.PayeeNames.isNamed(it, setOf(tx.account)) }
        ?: if (kind == TitleKind.Received) "Sender unknown" else "Recipient unknown"
    val rail = tx.sms?.let { Regex("""(?i)\b(UPI|NEFT|IMPS|RTGS|ATM|POS)\b""").find(it)?.value?.uppercase(java.util.Locale.ROOT) }
    return listOfNotNull(name, rail).joinToString(" · ")
}

/** "Rent · SLCBNK ••2721 · 3 Dec, 1:18 pm": category first, then where and when. */
fun rowCaption(tx: Tx, category: Category?, showDay: Boolean): String {
    val day = if (showDay && tx.daysAgo != 0) "${dayLabel(tx.date)}, " else ""
    val spendCategory = category?.takeIf { tx.kind == TxKind.Spend && !tx.excluded }?.name
    return listOfNotNull(spendCategory, tx.account, "$day${tx.time}").joinToString(" · ")
}

/** Debits plain, credits "+₹…". Never a minus sign for debits (§3). */
fun amountLabel(tx: Tx): String =
    if (tx.movesMoneyIn) "+${formatRupees(tx.amountPaise)}" else "−${formatRupees(tx.amountPaise)}"

/** Caption under the amount: what kind of money this is, in words, so colour is never the only signal. */
@Composable
private fun tagText(tx: Tx, category: Category?): Pair<String, Color>? = when {
    tx.excluded -> "Not counted" to LedgerTheme.colors.lent
    tx.kind == TxKind.Lent -> "Lent" to LedgerTheme.colors.lent
    tx.kind == TxKind.Transfer -> "Self-transfer" to Color.Unspecified
    tx.kind == TxKind.Income -> tx.note.ifBlank { null }?.let { it to Color.Unspecified }
    // The category name sits in the caption; this only says when it is kept out of the daily limit.
    category != null && !category.countsDaily && tx.kind == TxKind.Spend -> "Not in daily limit" to Color.Unspecified
    else -> null
}
