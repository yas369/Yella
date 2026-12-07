package com.smsledger.ui.sheets

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.rememberDatePickerState
import com.smsledger.ui.model.AccountRow
import com.smsledger.ui.model.dayLabel
import java.time.LocalDate
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import com.smsledger.ui.components.fieldColors
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.smsledger.core.money.AmountInput
import com.smsledger.core.money.formatRupees
import com.smsledger.ui.components.AmountReadout
import com.smsledger.ui.components.BigChoice
import com.smsledger.ui.components.ConnectedChoice
import com.smsledger.ui.components.Emphasis
import com.smsledger.ui.components.NumberPad
import com.smsledger.ui.model.Category
import com.smsledger.ui.model.TxKind
import com.smsledger.ui.theme.Space
import com.smsledger.ui.theme.LedgerTheme
import com.smsledger.ui.theme.Radius
import com.smsledger.ui.components.CategoryChips
import com.smsledger.ui.components.LedgerButton
import com.smsledger.ui.components.LedgerChip
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.ui.unit.dp

/** What the person is recording: money out, money in, or a move between two of their own accounts. */
enum class PaymentKind(val label: String) { Paid("Paid"), Received("Received"), Transfer("Transfer") }

/** One manual payment, as typed. [accountKey] null means cash or an account Yella doesn't track. */
data class NewPayment(
    val kind: PaymentKind,
    val amountPaise: Long,
    val payee: String,
    val categoryId: String?,
    val accountKey: String?,
    /** Destination account of a [PaymentKind.Transfer]; [accountKey] is its source. */
    val toAccountKey: String?,
    val date: LocalDate,
    val note: String,
)

/**
 * Add payment: Paid, Received or Transfer. Paid asks "Paid to whom?", Received "Received from whom?"; both take
 * an amount and an account. A transfer needs two different accounts. The date starts at today, and the
 * amount is checked before saving. A second tap on Save while the first is being handled does nothing.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddPaymentSheet(
    categories: List<Category>,
    accounts: List<AccountRow>,
    onDismiss: () -> Unit,
    onSave: (NewPayment) -> Unit,
) {
    var text by rememberSaveable { mutableStateOf("") }
    var kind by rememberSaveable { mutableStateOf(PaymentKind.Paid) }
    var categoryId by rememberSaveable { mutableStateOf<String?>(null) }
    var payee by rememberSaveable { mutableStateOf("") }
    var note by rememberSaveable { mutableStateOf("") }
    var fromKey by rememberSaveable { mutableStateOf(accounts.singleOrNull()?.key) }
    var toKey by rememberSaveable { mutableStateOf<String?>(null) }
    var dateEpoch by rememberSaveable { mutableStateOf(LocalDate.now().toEpochDay()) }
    var pickingDate by rememberSaveable { mutableStateOf(false) }
    var askDiscard by rememberSaveable { mutableStateOf(false) }
    var saving by rememberSaveable { mutableStateOf(false) }
    val currentText by rememberUpdatedState(text)
    val paise = AmountInput.toPaise(text)
    val date = LocalDate.ofEpochDay(dateEpoch)
    val transfer = kind == PaymentKind.Transfer
    val sameAccount = transfer && fromKey != null && fromKey == toKey
    val canSave = paise > 0 && !saving && (!transfer || (fromKey != null && toKey != null && !sameAccount))

    // Swiping away with an amount typed asks first instead of silently losing it.
    val sheetState = rememberModalBottomSheetState(
        skipPartiallyExpanded = true,
        confirmValueChange = { value ->
            if (value == SheetValue.Hidden && currentText.isNotEmpty()) {
                askDiscard = true; false
            } else {
                true
            }
        },
    )

    ModalBottomSheet(onDismissRequest = { if (text.isEmpty()) onDismiss() else askDiscard = true }, sheetState = sheetState, containerColor = LedgerTheme.colors.surface, tonalElevation = 0.dp) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = Space.L),
            verticalArrangement = Arrangement.spacedBy(Space.M),
        ) {
            ConnectedChoice(
                options = PaymentKind.entries.map { it.label },
                selectedIndex = kind.ordinal,
                onSelect = { kind = PaymentKind.entries[it] },
                modifier = Modifier.padding(horizontal = Space.Gutter),
            )
            AmountReadout(text, Modifier.padding(vertical = Space.S))
            if (!transfer) {
                OutlinedTextField(
                    value = payee,
                    onValueChange = { payee = it },
                    label = { Text(if (kind == PaymentKind.Received) "Received from whom?" else "Paid to whom?") },
                    placeholder = { Text("Optional") },
                    singleLine = true,
                    shape = Radius.Control,
                    colors = fieldColors(),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = Space.Gutter),
                )
            }
            AccountChoice(if (transfer) "From account" else "Account", accounts, fromKey, allowNone = !transfer, noneLabel = "Cash or other") { fromKey = it }
            if (transfer) {
                AccountChoice("To account", accounts, toKey, allowNone = false, noneLabel = "") { toKey = it }
                if (accounts.size < 2) {
                    Text("A transfer needs two confirmed accounts.", style = MaterialTheme.typography.bodySmall, color = LedgerTheme.colors.textSecondary, modifier = Modifier.padding(horizontal = Space.Gutter))
                } else if (sameAccount) {
                    Text("Choose two different accounts.", style = MaterialTheme.typography.bodySmall, color = LedgerTheme.colors.over, modifier = Modifier.padding(horizontal = Space.Gutter))
                }
            }
            if (kind == PaymentKind.Paid) {
                CategoryChips(
                    categories, categoryId,
                    { category -> categoryId = if (categoryId == category.id) null else category.id },
                    Modifier.padding(horizontal = Space.Gutter),
                )
            }
            LedgerButton(
                "Date: ${dayLabel(date)}",
                { pickingDate = true },
                Modifier.padding(horizontal = Space.Gutter),
                emphasis = Emphasis.Outline,
            )
            OutlinedTextField(
                value = note,
                onValueChange = { note = it },
                label = { Text("Note") },
                placeholder = { Text("Optional") },
                singleLine = true,
                shape = Radius.Control,
                colors = fieldColors(),
                modifier = Modifier.fillMaxWidth().padding(horizontal = Space.Gutter),
            )
            NumberPad(
                onKey = { text = AmountInput.press(text, it) },
                onBackspace = { text = AmountInput.backspace(text) },
                modifier = Modifier.padding(horizontal = Space.L),
            )
            BigChoice(
                if (paise > 0) "Save ${formatRupees(paise)}" else "Enter an amount",
                {
                    // Rapid taps: only the first one is handled, then the sheet closes.
                    if (canSave) {
                        saving = true
                        onSave(NewPayment(kind, paise, payee.trim(), categoryId.takeIf { kind == PaymentKind.Paid }, fromKey, toKey.takeIf { transfer }, date, note.trim()))
                    }
                },
                Modifier.padding(horizontal = Space.Gutter),
                Emphasis.Primary,
                enabled = canSave,
            )
        }
    }

    if (pickingDate) {
        val pickerState = rememberDatePickerState(initialSelectedDateMillis = dateEpoch * 86_400_000L)
        DatePickerDialog(
            onDismissRequest = { pickingDate = false },
            confirmButton = {
                LedgerButton("Done", {
                    pickerState.selectedDateMillis?.let { millis -> dateEpoch = minOf(millis / 86_400_000L, LocalDate.now().toEpochDay()) }
                    pickingDate = false
                }, emphasis = Emphasis.Text)
            },
            dismissButton = { LedgerButton("Cancel", { pickingDate = false }, emphasis = Emphasis.Quiet) },
        ) { DatePicker(pickerState) }
    }
    if (askDiscard) {
        AlertDialog(
            onDismissRequest = { askDiscard = false },
            title = { Text("Discard ${formatRupees(paise)}?") },
            text = { Text("This entry hasn't been saved.") },
            confirmButton = { LedgerButton("Discard", { askDiscard = false; onDismiss() }, emphasis = Emphasis.Text) },
            dismissButton = { LedgerButton("Keep editing", { askDiscard = false }, emphasis = Emphasis.Quiet) },
        )
    }
}

/** Pick one confirmed account by name; optionally "no account" for cash. */
@Composable
private fun AccountChoice(title: String, accounts: List<AccountRow>, selected: String?, allowNone: Boolean, noneLabel: String, onSelect: (String?) -> Unit) {
    Column(Modifier.padding(horizontal = Space.Gutter), verticalArrangement = Arrangement.spacedBy(Space.S)) {
        Text(title, style = MaterialTheme.typography.bodySmall, color = LedgerTheme.colors.textSecondary)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.S), verticalArrangement = Arrangement.spacedBy(Space.S)) {
            if (allowNone) LedgerChip(noneLabel, selected == null) { onSelect(null) }
            accounts.forEach { row -> LedgerChip(row.label, selected == row.key) { onSelect(row.key) } }
        }
    }
}

private val QuickLimits = listOf(30_000L, 50_000L, 100_000L, 200_000L)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LimitSheet(currentPaise: Long, onDismiss: () -> Unit, onSave: (Long) -> Unit) {
    var text by rememberSaveable { mutableStateOf((currentPaise / 100).toString()) }
    val paise = AmountInput.toPaise(text)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = LedgerTheme.colors.surface, tonalElevation = 0.dp) {
        Column(
            Modifier.fillMaxWidth().navigationBarsPadding().padding(bottom = Space.L),
            verticalArrangement = Arrangement.spacedBy(Space.M),
        ) {
            Text("Daily limit", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = Space.Gutter))
            AmountReadout(text)
            FlowRow(Modifier.padding(horizontal = Space.Gutter), horizontalArrangement = Arrangement.spacedBy(Space.S)) {
                QuickLimits.forEach { value -> LedgerChip(formatRupees(value), paise == value) { text = (value / 100).toString() } }
            }
            NumberPad({ text = AmountInput.press(text, it) }, { text = AmountInput.backspace(text) }, Modifier.padding(horizontal = Space.L))
            BigChoice("Save", { onSave(paise) }, Modifier.padding(horizontal = Space.Gutter), Emphasis.Primary, enabled = paise > 0)
        }
    }
}
