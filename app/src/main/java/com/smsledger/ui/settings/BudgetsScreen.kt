package com.smsledger.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowBackIosNew
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.smsledger.core.money.formatRupees
import com.smsledger.ui.components.Emphasis
import com.smsledger.ui.components.LedgerButton
import com.smsledger.ui.theme.LedgerTheme
import com.smsledger.ui.theme.Size
import com.smsledger.ui.theme.Space

/** Everything the Budgets screen shows; amounts are paise. A monthly budget of 0 means "not set". */
data class BudgetsState(
    val dailyLimitPaise: Long,
    val spentTodayPaise: Long,
    val countedCategories: Int,
    val totalCategories: Int,
    val monthlyBudgetPaise: Long,
    val spentThisMonthPaise: Long,
    val monthName: String,
)

/**
 * Budgets: a daily limit (counts only the chosen categories) and an optional monthly budget (counts all spending).
 * Each section shows the limit, what has been spent against it and what is left or over. Tapping a spent total
 * shows the payments behind it; tapping a limit edits it.
 */
@Composable
fun BudgetsScreen(
    state: BudgetsState,
    onBack: () -> Unit,
    onEditDaily: () -> Unit,
    onSaveMonthly: (Long) -> Unit,
    onChooseCategories: () -> Unit,
    onShowToday: () -> Unit,
    onShowMonth: () -> Unit,
) {
    var editMonthly by rememberSaveable { mutableStateOf(false) }
    var monthlyText by rememberSaveable { mutableStateOf("") }
    val c = LedgerTheme.colors
    Surface(Modifier.fillMaxSize(), color = c.bg) {
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.statusBars)) {
            Row(Modifier.padding(horizontal = Space.XS, vertical = Space.S), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) { Icon(Icons.Outlined.ArrowBackIosNew, contentDescription = "Back", tint = c.accent) }
                Text("Budgets", style = MaterialTheme.typography.titleLarge)
            }
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = Space.XXL),
                verticalArrangement = Arrangement.spacedBy(Space.L),
            ) {
                Section("Daily") {
                    BudgetRow("Daily limit", null, formatRupees(state.dailyLimitPaise), "Edit daily limit", onEditDaily)
                    BudgetRow(
                        "Spent today", "Counts ${state.countedCategories} of ${state.totalCategories} categories",
                        formatRupees(state.spentTodayPaise), "Show today's payments", onShowToday,
                    )
                    BudgetRow(
                        if (state.spentTodayPaise > state.dailyLimitPaise) "Over today" else "Left today",
                        null,
                        formatRupees(kotlin.math.abs(state.dailyLimitPaise - state.spentTodayPaise)),
                        null, null,
                    )
                    BudgetRow("Categories counted", "Choose what the daily limit includes", "${state.countedCategories} of ${state.totalCategories}", "Choose counted categories", onChooseCategories)
                }
                Section("Monthly · ${state.monthName}") {
                    BudgetRow(
                        "Monthly budget",
                        if (state.monthlyBudgetPaise > 0) null else "Optional. Counts all spending this month.",
                        if (state.monthlyBudgetPaise > 0) formatRupees(state.monthlyBudgetPaise) else "Not set",
                        "Edit monthly budget",
                    ) {
                        monthlyText = if (state.monthlyBudgetPaise == 0L) "" else java.math.BigDecimal.valueOf(state.monthlyBudgetPaise, 2).toPlainString()
                        editMonthly = true
                    }
                    BudgetRow("Spent this month", "All spending", formatRupees(state.spentThisMonthPaise), "Show this month in Insights", onShowMonth)
                    if (state.monthlyBudgetPaise > 0) {
                        BudgetRow(
                            if (state.spentThisMonthPaise > state.monthlyBudgetPaise) "Over this month" else "Left this month",
                            null,
                            formatRupees(kotlin.math.abs(state.monthlyBudgetPaise - state.spentThisMonthPaise)),
                            null, null,
                        )
                    }
                }
            }
        }
    }
    if (editMonthly) {
        AlertDialog(
            onDismissRequest = { editMonthly = false },
            title = { Text("Monthly budget") },
            text = {
                OutlinedTextField(
                    monthlyText,
                    { if (it.matches(Regex("""[0-9]{0,8}(?:\.[0-9]{0,2})?"""))) monthlyText = it },
                    label = { Text("Rupees (empty turns it off)") },
                    singleLine = true,
                )
            },
            confirmButton = {
                LedgerButton("Save", {
                    onSaveMonthly(monthlyText.toBigDecimalOrNull()?.movePointRight(2)?.toLong() ?: 0L)
                    editMonthly = false
                }, emphasis = Emphasis.Text)
            },
            dismissButton = { LedgerButton("Cancel", { editMonthly = false }, emphasis = Emphasis.Quiet) },
        )
    }
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Column(Modifier.padding(horizontal = Space.Gutter), verticalArrangement = Arrangement.spacedBy(Space.S)) {
        Text(title, style = MaterialTheme.typography.titleMedium, color = LedgerTheme.colors.textSecondary)
        Column { content() }
    }
}

@Composable
private fun BudgetRow(label: String, detail: String?, value: String, action: String?, onClick: (() -> Unit)? = null) {
    val clickable = if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier
    Row(
        Modifier.fillMaxWidth().then(clickable)
            .semantics { contentDescription = listOfNotNull(label, value, detail, action).joinToString(", ") }
            .defaultMinSize(minHeight = Size.Row)
            .padding(vertical = Space.M),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyLarge)
            if (detail != null) Text(detail, style = MaterialTheme.typography.bodySmall, color = LedgerTheme.colors.textSecondary)
        }
        Text(value, style = MaterialTheme.typography.titleMedium)
    }
}
