package com.smsledger.ui.sheets

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import com.smsledger.ui.components.fieldColors
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.smsledger.core.ledger.PayeeNames
import com.smsledger.core.money.AmountInput
import com.smsledger.core.money.formatRupees
import com.smsledger.ui.model.dayLabel
import com.smsledger.ui.components.AmountReadout
import com.smsledger.ui.components.BigChoice
import com.smsledger.ui.components.CategoryChips
import com.smsledger.ui.components.ConnectedChoice
import com.smsledger.ui.components.Emphasis
import com.smsledger.ui.components.LedgerButton
import com.smsledger.ui.components.NumberPad
import com.smsledger.ui.components.SpecialChip
import com.smsledger.ui.components.amountLabel
import com.smsledger.ui.components.rowTitle
import com.smsledger.ui.model.Category
import com.smsledger.ui.model.Tx
import com.smsledger.ui.model.TxKind
import com.smsledger.ui.needs.SmsExcerpt
import com.smsledger.ui.theme.LedgerTheme
import com.smsledger.ui.theme.MoneyStyles
import com.smsledger.ui.theme.Radius
import com.smsledger.ui.theme.Space

/**
 * Tap a row → this sheet. The transaction and its SMS first, then category chips with Lent and
 * Self-transfer set apart, then the rarer corrections. Scope is asked only when it matters.
 */
@Composable
fun EditSheet(
    tx: Tx,
    categories: List<Category>,
    similarCount: Int,
    onDismiss: () -> Unit,
    onKind: (TxKind) -> Unit,
    onCategory: (categoryId: String, allLikeThis: Boolean, remember: Boolean) -> Unit,
    onExcluded: (Boolean) -> Unit,
    onDetails: (amountPaise: Long, kind: TxKind, payee: String) -> Unit,
    /** The other side of a confirmed self-transfer, so the sheet can name both accounts. */
    transferPartner: Tx? = null,
    /** Words for the account the user picked in a list ("HDFC Bank ••4821"), for the detail rows. */
    categoryName: String? = null,
    /** True when the payee is a real person or business, so a category rule for it means something. */
    namedPayee: Boolean = false,
    /** A few of the payments a bulk change would touch ("₹250 · 3 Dec"), shown before it is applied. */
    similarSamples: List<String> = emptyList(),
) {
    val c = LedgerTheme.colors
    var showSms by rememberSaveable(tx.id) { mutableStateOf(false) }
    var pendingCategory by rememberSaveable { mutableStateOf<String?>(null) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = c.surface,
        tonalElevation = 0.dp,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = Space.Gutter)
                .navigationBarsPadding()
                .padding(bottom = Space.L),
            verticalArrangement = Arrangement.spacedBy(Space.L),
        ) {
            Row(verticalAlignment = Alignment.Top) {
                Column(Modifier.weight(1f)) {
                    Text(rowTitle(tx), style = MaterialTheme.typography.titleLarge, color = c.text)
                    Text("${dayLabel(tx.date)} · ${tx.time}", style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
                }
                Spacer(Modifier.width(Space.M))
                Text(amountLabel(tx), style = MoneyStyles.Title, color = if (tx.kind == TxKind.Income) c.credit else c.text)
            }
            if (tx.excluded) {
                Text("Not a transaction. Not counted anywhere.", style = MaterialTheme.typography.bodyMedium, color = c.textSecondary)
            }
            DetailRows(tx, categoryName, transferPartner)
            if (tx.sms != null) {
                LedgerButton(
                    if (showSms) "Hide original SMS" else "View original SMS",
                    { showSms = !showSms },
                    emphasis = Emphasis.Text,
                )
                if (showSms) SmsExcerpt(tx.sms, maxLines = Int.MAX_VALUE)
            } else {
                Text(sourceText(tx), style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
            }

            if (!tx.excluded && tx.kind != TxKind.Income) {
                CategoryChips(
                    categories,
                    if (tx.kind == TxKind.Spend) pendingCategory ?: tx.categoryId else null,
                    { pendingCategory = it.id },
                    special = listOf(
                        SpecialChip("Lent", tx.kind == TxKind.Lent) { onKind(if (tx.kind == TxKind.Lent) TxKind.Spend else TxKind.Lent) },
                        SpecialChip("Self-transfer", tx.kind == TxKind.Transfer) {
                            onKind(if (tx.kind == TxKind.Transfer) TxKind.Spend else TxKind.Transfer)
                        },
                    ),
                )
                val pending = categories.firstOrNull { it.id == pendingCategory && (it.id != tx.categoryId || tx.kind != TxKind.Spend) }
                if (pending != null) {
                    ScopePrompt(PayeeNames.display(tx.payee), pending, similarCount, namedPayee, similarSamples, onApply = { all, remember -> onCategory(pending.id, all, remember) })
                }
            }
            DetailsEditor(tx, onDetails)
            LedgerButton(
                if (tx.excluded) "Count this transaction again" else "Not a transaction",
                { onExcluded(!tx.excluded) },
                emphasis = Emphasis.Quiet,
            )
        }
    }
}

private fun sourceText(tx: Tx): String = tx.sms ?: if (tx.account == "Manual") "Added by you" else "No message stored for this transaction"

/** Amount, direction and payee can always be corrected. Collapsed until asked for. */
@Composable
private fun DetailsEditor(tx: Tx, onDetails: (amountPaise: Long, kind: TxKind, payee: String) -> Unit) {
    var open by rememberSaveable(tx.id) { mutableStateOf(false) }
    if (!open) {
        LedgerButton("Edit amount, direction or payee", { open = true }, emphasis = Emphasis.Text)
        return
    }
    var amountText by rememberSaveable(tx.id) { mutableStateOf(rupeesText(tx.amountPaise)) }
    var received by rememberSaveable(tx.id) { mutableStateOf(tx.kind == TxKind.Income) }
    var payee by rememberSaveable(tx.id) { mutableStateOf(tx.payee) }
    val paise = AmountInput.toPaise(amountText)
    val directional = tx.kind == TxKind.Spend || tx.kind == TxKind.Income
    Column(verticalArrangement = Arrangement.spacedBy(Space.M)) {
        if (directional) {
            ConnectedChoice(listOf("Spent", "Received"), if (received) 1 else 0, { received = it == 1 })
        }
        OutlinedTextField(
            value = payee,
            onValueChange = { payee = it },
            label = { Text("Payee") },
            singleLine = true,
            shape = Radius.Control,
            colors = fieldColors(),
            modifier = Modifier.fillMaxWidth(),
        )
        AmountReadout(amountText)
        NumberPad({ amountText = AmountInput.press(amountText, it) }, { amountText = AmountInput.backspace(amountText) })
        BigChoice(
            "Save changes",
            {
                val kind = if (directional) (if (received) TxKind.Income else TxKind.Spend) else tx.kind
                onDetails(paise, kind, payee)
            },
            emphasis = Emphasis.Primary,
            enabled = paise > 0,
        )
    }
}

private fun rupeesText(paise: Long): String =
    if (paise % 100 == 0L) "${paise / 100}" else "${paise / 100}.${(paise % 100).toString().padStart(2, '0')}"

/** The facts of the payment as label/value rows: who, how much, which way, when, where, what for, and the bank's reference. */
@Composable
private fun DetailRows(tx: Tx, categoryName: String?, partner: Tx?) {
    val c = LedgerTheme.colors
    val direction = when {
        tx.kind == TxKind.Transfer && partner != null -> "Moved between your accounts"
        tx.kind == TxKind.Transfer -> if (tx.movesMoneyIn) "Money in · self-transfer" else "Money out · self-transfer"
        tx.kind == TxKind.Lent -> "Money out · lent"
        tx.kind == TxKind.Income -> "Money in"
        else -> "Money out"
    }
    val rows = buildList {
        if (tx.kind == TxKind.Transfer && partner != null) {
            val (from, into) = if (tx.movesMoneyIn) partner to tx else tx to partner
            add("From" to from.account)
            add("To" to into.account)
            add("Amount moved" to formatRupees(from.amountPaise))
        } else {
            add((if (tx.kind == TxKind.Income) "Sender" else "Payee") to PayeeNames.display(tx.payee).ifBlank { "Not named in the message" })
            add("Amount" to formatRupees(tx.amountPaise))
            add("Account" to tx.account)
        }
        add("Direction" to direction)
        add("Date and time" to "${dayLabel(tx.date)}, ${tx.time}")
        if (tx.kind == TxKind.Spend) add("Category" to (categoryName ?: "Not set"))
        if (PayeeNames.isOpaque(tx.payee) || tx.payee.contains('@')) add("UPI handle" to tx.payee)
        tx.upiRef?.let { add("Reference" to it) }
    }
    Surface(color = c.bg, shape = Radius.Card) {
        Column(Modifier.padding(horizontal = Space.L, vertical = Space.S)) {
            rows.forEach { (label, value) ->
                Row(Modifier.fillMaxWidth().padding(vertical = Space.XS), verticalAlignment = Alignment.Top) {
                    Text(label, style = MaterialTheme.typography.bodyMedium, color = c.textSecondary, modifier = Modifier.width(112.dp))
                    Text(value, style = MaterialTheme.typography.bodyMedium, color = c.text, modifier = Modifier.weight(1f))
                }
            }
        }
    }
}

/**
 * Category scope, asked only when it matters. "Just this payment" is the default; applying to every
 * payment from the same counterparty is offered only when that counterparty is reliably matched
 * ([similarCount] > 1 means a real named payee). Remembering the rule for future payments is its own
 * switch, off until the user turns it on.
 */
@Composable
private fun ScopePrompt(payee: String, category: Category, similarCount: Int, namedPayee: Boolean, samples: List<String>, onApply: (all: Boolean, remember: Boolean) -> Unit) {
    val c = LedgerTheme.colors
    var keepRule by rememberSaveable { mutableStateOf(false) }
    Surface(color = c.bg, shape = Radius.Card) {
        Column(Modifier.padding(Space.L), verticalArrangement = Arrangement.spacedBy(Space.S)) {
            Text("Tag as ${category.name}", style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
            if (namedPayee) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Remember for future payments to $payee", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    Switch(checked = keepRule, onCheckedChange = { keepRule = it })
                }
            }
            BigChoice("Just this payment", { onApply(false, keepRule) }, emphasis = Emphasis.Primary)
            if (similarCount > 1) {
                if (samples.isNotEmpty()) {
                    Text("Includes ${samples.joinToString(", ")}${if (similarCount > samples.size) " and ${similarCount - samples.size} more" else ""}", style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
                }
                BigChoice("All $similarCount payments to $payee", { onApply(true, keepRule) })
                Text(
                    "Applies to $similarCount payments with the same payee name. Other payments from the same bank account keep their categories.",
                    style = MaterialTheme.typography.bodySmall,
                    color = c.textSecondary,
                )
            }
        }
    }
}
