package com.smsledger.ui.settings

import com.smsledger.ui.components.settingGlyph
import com.smsledger.ui.components.SquareTile
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import com.smsledger.ui.components.GroupedSection
import com.smsledger.ui.components.RowDivider
import com.smsledger.ui.components.SectionHeader
import com.smsledger.ui.theme.LedgerTheme
import com.smsledger.ui.theme.Space
import com.smsledger.ui.theme.Size as Dims
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.smsledger.core.money.formatRupees
import com.smsledger.core.sms.Patterns
import com.smsledger.core.sms.TransactionParser
import com.smsledger.core.sms.ParseResult
import com.smsledger.core.sms.Direction
import com.smsledger.ui.model.Tx
import com.smsledger.ui.model.TxKind
import androidx.glance.appwidget.updateAll
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit

private val balance = Regex("""(?i)\b(?:avl\.?\s*bal(?:ance)?|available\s+balance|balance)\s*[:.]?\s*(?:is\s+)?(?:rs\.?|inr|₹)\s*([0-9][0-9,]*(?:\.\d{1,2})?)(?![\d.])""")
private fun reported(tx: Tx) = tx.sms?.let { balance.find(it)?.groupValues?.get(1)?.let(Patterns::toPaise) }

internal fun financeSummary(rows: List<Tx>, today: LocalDate): String = buildString {
    val active = rows.filter { !it.excluded && it.date <= today }
    val spends = active.filter { it.kind == TxKind.Spend }
    val week = today.minusDays((today.dayOfWeek.value - 1).toLong())
    fun spent(start: LocalDate, end: LocalDate) = spends.filter { it.date in start..end }.sumOf { it.amountPaise }
    appendLine("This week  " + formatRupees(spent(week,today)))
    appendLine("Previous week  " + formatRupees(spent(week.minusWeeks(1),week.minusDays(1))))
    val month = YearMonth.from(today)
    appendLine("This month  " + formatRupees(spent(month.atDay(1),today)))
    appendLine("Previous month  " + formatRupees(spent(month.minusMonths(1).atDay(1),month.atDay(1).minusDays(1))))
    val credits = active.filter { it.kind == TxKind.Income && YearMonth.from(it.date) == month }
    appendLine("Income this month  " + formatRupees(credits.mapNotNull { it.incomePaise }.sum()))
    if (credits.any { it.incomePaise == null }) appendLine("Historical mixed repayments with unknown splits are excluded from income.")
    spends.filter { YearMonth.from(it.date) == month }.groupBy { it.categoryId ?: "Uncategorised" }
        .mapValues { (_, v) -> v.sumOf { it.amountPaise } }.entries.sortedByDescending { it.value }
        .forEach { appendLine("${it.key}  ${formatRupees(it.value)}") }
    appendLine("\nAccount balances from alerts")
    val groups = active.filter { it.accountKey != null }.groupBy { it.accountKey }
    if (groups.isEmpty()) appendLine("No account alerts yet")
    for ((_, entries) in groups) {
        val ordered = entries.sortedWith(compareBy<Tx> { it.at }.thenBy { it.id })
        val anchors = ordered.withIndex().filter { reported(it.value) != null }
        val last = anchors.lastOrNull()
        appendLine(ordered.last().account + "  " + (last?.let { "${formatRupees(reported(it.value)!!)} on ${it.value.date}" } ?: "Balance unavailable"))
        val first = anchors.getOrNull(anchors.size - 2) ?: continue
        val end = last ?: continue
        val movements = ordered.subList(first.index + 1, end.index + 1).map { tx ->
            val parsed = tx.sms?.let(TransactionParser::parse) as? ParseResult.Parsed
            if (parsed?.amountPaise != tx.amountPaise) null else if (parsed.direction == Direction.Credit) tx.amountPaise else -tx.amountPaise
        }
        if (movements.all { it != null }) {
            val gap = reported(end.value)!! - reported(first.value)!! - movements.filterNotNull().sum()
            appendLine(if (gap == 0L) "  Last two balances reconcile" else "  Unexplained change  ${formatRupees(gap)}")
        }
    }
    appendLine("\nPossible recurring payments")
    val recurring = spends.groupBy { Triple(it.payee.trim().lowercase(),it.amountPaise,it.accountKey) }.values.filter { group ->
        val dates = group.map { it.date }.distinct().sorted().takeLast(3)
        dates.size == 3 && dates.zipWithNext().map { (a,b) -> ChronoUnit.DAYS.between(a,b) }.let { gaps ->
            gaps.all { it in 6L..8L } || gaps.all { it in 26L..34L }
        }
    }
    if (recurring.isEmpty()) appendLine("No repeated weekly or monthly pattern yet")
    recurring.forEach { appendLine("${it.first().payee}  ${formatRupees(it.first().amountPaise)}") }
}

/** Expandable "Weekly and monthly summary" row for Spending: the totals, repeat payments and balances banks reported. */
@Composable
internal fun SummaryRow(rows: List<Tx>) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    Column {
        ToolRow("Balances and repeat payments", "This week, this month, balances banks reported", onClick = { expanded = !expanded })
        if (expanded) {
            Text(
                remember(rows.toList(), LocalDate.now()) { financeSummary(rows, LocalDate.now()) },
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(horizontal = Space.L, vertical = Space.S),
            )
        }
    }
}

/** Monthly budget: the current limit sits on the right of the row; tapping opens its editor. */
@Composable
internal fun MonthlyBudgetRow() {
    val context = LocalContext.current
    val ledger = (context.applicationContext as com.smsledger.SmsLedgerApplication).store
    var budgetDialog by rememberSaveable { mutableStateOf(false) }
    var budgetText by rememberSaveable { mutableStateOf("") }
    ToolRow(
        "Monthly budget",
        if (ledger.monthlyBudget > 0L) "${formatRupees((ledger.monthlyBudget - ledger.monthSpentPaise).coerceAtLeast(0))} left this month" else "Set a limit for the whole month",
        value = if (ledger.monthlyBudget > 0L) formatRupees(ledger.monthlyBudget) else "Not set",
        chevron = true,
        onClick = {
            budgetText = if (ledger.monthlyBudget == 0L) "" else java.math.BigDecimal.valueOf(ledger.monthlyBudget, 2).toPlainString()
            budgetDialog = true
        },
    )
    if (budgetDialog) AlertDialog(
        onDismissRequest = { budgetDialog = false },
        title = { Text("Monthly budget") },
        text = { OutlinedTextField(budgetText, { if (it.matches(Regex("""[0-9]{0,8}(?:\.[0-9]{0,2})?"""))) budgetText = it }, label = { Text("Rupees (0 disables)") }) },
        confirmButton = {
            TextButton(onClick = {
                ledger.changeMonthlyBudget(budgetText.toBigDecimalOrNull()?.movePointRight(2)?.toLong() ?: 0)
                budgetDialog = false
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = { budgetDialog = false }) { Text("Cancel") } },
    )
}

/**
 * Privacy & data: app lock, encrypted backup (with the date of the last good one), restore (explained
 * before any file is chosen), one Export action that asks CSV or Excel, the privacy policy and erase.
 */
@Composable
internal fun PrivacyAndData(
    rows: List<Tx>,
    onOpenPrivacy: () -> Unit,
    hasCrashReport: Boolean,
    onCopyCrash: () -> Unit,
    onDelete: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var feedback by rememberSaveable { mutableStateOf("") }
    var choosingFormat by rememberSaveable { mutableStateOf(false) }
    fun export(uri: android.net.Uri?, excel: Boolean) {
        if (uri == null) return
        val snapshot = rows.toList()
        feedback = "Exporting…"
        scope.launch {
            // "Export complete" only after the file is fully written.
            feedback = runCatching {
                withContext(Dispatchers.IO) {
                    val out = requireNotNull(context.contentResolver.openOutputStream(uri, "wt"))
                    out.use { if (excel) exportWorkbook(snapshot, it) else exportCsv(snapshot, it) }
                }
            }.fold({ "Export complete" }, { "Could not write the export" })
        }
    }
    val csv = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { export(it, false) }
    val xlsx = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet")) { export(it, true) }
    Column {
        SectionHeader("Privacy & data")
        GroupedSection {
            AppLockRow(scope) { feedback = it }
            RowDivider()
            ArchiveControls { feedback = it }
            RowDivider()
            ToolRow("Export", "CSV or Excel, written on this phone without SMS text", chevron = true, onClick = { choosingFormat = true })
            RowDivider()
            ToolRow("Privacy policy", "What the app reads, keeps and never sends", chevron = true, onClick = onOpenPrivacy)
            if (hasCrashReport) {
                RowDivider()
                ToolRow("Last crash report", "The app closed unexpectedly. Tap to copy the report.", onClick = onCopyCrash)
            }
            RowDivider()
            ToolRow("Delete all data", "Erase every entry and setting and start over", danger = true, onClick = onDelete)
        }
        if (feedback.isNotBlank()) {
            Text(
                feedback,
                style = MaterialTheme.typography.bodySmall,
                color = LedgerTheme.colors.textSecondary,
                modifier = Modifier.padding(horizontal = Space.Gutter + Space.L, vertical = Space.S),
            )
        }
    }
    if (choosingFormat) AlertDialog(
        onDismissRequest = { choosingFormat = false },
        title = { Text("Export format") },
        text = { Text("Every transaction is exported without the original SMS text.") },
        confirmButton = { TextButton(onClick = { choosingFormat = false; xlsx.launch("Yella-ledger.xlsx") }) { Text("Excel") } },
        dismissButton = { TextButton(onClick = { choosingFormat = false; csv.launch("Yella-ledger.csv") }) { Text("CSV") } },
    )
}

/** One row of the Spending and Privacy & data groups: the current value sits on the right, an explanation only where it helps. */
@Composable
internal fun ToolRow(
    title: String,
    subtitle: String? = null,
    enabled: Boolean = true,
    value: String? = null,
    chevron: Boolean = false,
    danger: Boolean = false,
    onClick: () -> Unit,
) {
    val c = LedgerTheme.colors
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onClick)
            .defaultMinSize(minHeight = Dims.Row)
            .padding(horizontal = Space.L, vertical = Space.M),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SquareTile(settingGlyph(title))
        Spacer(Modifier.width(Space.M))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = if (danger) c.over else if (enabled) c.text else c.textSecondary)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
        }
        if (value != null) {
            Spacer(Modifier.width(Space.S))
            Text(value, style = MaterialTheme.typography.bodyLarge, color = c.textSecondary, maxLines = 1)
        }
        if (chevron) {
            Spacer(Modifier.width(Space.S))
            com.smsledger.ui.components.Chevron()
        }
    }
}

@Composable
private fun AppLockRow(scope: kotlinx.coroutines.CoroutineScope, message: (String) -> Unit) {
    val context = LocalContext.current
    run {
        var locked by remember { mutableStateOf(com.smsledger.DeviceLock.enabled(context)) }
        ToolRow(
            "App lock",
            "Fingerprint, face or phone PIN to open the app. Tap to turn ${if (locked) "off" else "on"}.",
            value = if (locked) "On" else "Off",
            onClick = {
                val host = generateSequence(context) { (it as? android.content.ContextWrapper)?.baseContext }
                    .filterIsInstance<androidx.fragment.app.FragmentActivity>().firstOrNull()
                if (host != null) com.smsledger.DeviceLock.authenticate(host) { ok ->
                    if (ok && com.smsledger.DeviceLock.set(context,!locked)) {
                        locked = !locked
                        if (locked) {
                            host.window.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
                            context.getSystemService(android.app.NotificationManager::class.java).cancelAll()
                        } else host.window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
                        scope.launch { com.smsledger.widget.LedgerWidget().updateAll(context) }
                    } else message("Unlock with your enrolled biometric or device credential to change this setting")
                }
            },
        )
    }
}

@Composable
private fun ArchiveControls(message: (String) -> Unit) {
    val context = LocalContext.current
    val app = context.applicationContext as com.smsledger.SmsLedgerApplication
    val scope = rememberCoroutineScope()
    var mode by rememberSaveable { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var selected by rememberSaveable { mutableStateOf("") }
    val backup = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) {
        if (it != null) { selected = it.toString(); mode = "Back up" }
    }
    val restore = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {
        if (it != null) { selected = it.toString(); mode = "Restore" }
    }
    val backupPrefs = remember { context.getSharedPreferences("yella_backup", android.content.Context.MODE_PRIVATE) }
    var lastBackup by remember { mutableStateOf(backupPrefs.getLong("last", 0L)) }
    var explainRestore by rememberSaveable { mutableStateOf(false) }
    ToolRow(
        "Encrypted backup",
        "Save everything to one password-protected file",
        enabled = !busy,
        value = if (lastBackup > 0L) lastBackupText(lastBackup) else "No backup yet",
        onClick = { backup.launch("Yella-backup.yella") },
    )
    RowDivider()
    ToolRow("Restore from backup", "Only into an empty ledger", enabled = !busy, chevron = true, onClick = { explainRestore = true })
    if (explainRestore) AlertDialog(
        onDismissRequest = { explainRestore = false },
        title = { Text("Restore from backup") },
        text = {
            Text(
                if (app.store.transactions.isEmpty()) "Restore fills an empty ledger from a backup file and its password. If the file or password is wrong, nothing changes."
                else "Restore only works on an empty ledger, and this one has entries. Your data is untouched. To restore, first delete all data from Privacy & data, or install on a new phone.",
            )
        },
        confirmButton = {
            if (app.store.transactions.isEmpty()) TextButton(onClick = { explainRestore = false; restore.launch(arrayOf("application/octet-stream", "*/*")) }) { Text("Choose file") }
            else TextButton(onClick = { explainRestore = false }) { Text("OK") }
        },
        dismissButton = { if (app.store.transactions.isEmpty()) TextButton(onClick = { explainRestore = false }) { Text("Cancel") } },
    )
    if (mode.isNotEmpty()) AlertDialog(
        onDismissRequest = { if (!busy) { mode = ""; password = "" } },
        title = { Text(mode) },
        text = { Column {
            Text(if (mode == "Restore") "Enter the backup password. Restore requires an empty ledger." else "Choose a password of at least 12 characters. Keep it for restoration.")
            OutlinedTextField(password,{ password = it },singleLine=true,enabled=!busy,label={ Text("Backup password") },
                visualTransformation=androidx.compose.ui.text.input.PasswordVisualTransformation())
        } },
        confirmButton = { TextButton(enabled = password.length >= 12 && !busy,onClick = {
            val secret = password.toCharArray()
            val write = mode == "Back up"
            val uri = android.net.Uri.parse(selected)
            busy = true
            scope.launch {
                try {
                    if (write) {
                        val data = app.disk.backup()
                        withContext(Dispatchers.IO) { requireNotNull(context.contentResolver.openOutputStream(uri,"wt")).use {
                            com.smsledger.data.LedgerArchive.encrypt(data,secret,it)
                        } }
                    } else {
                        val data = withContext(Dispatchers.IO) { requireNotNull(context.contentResolver.openInputStream(uri)).use {
                            com.smsledger.data.LedgerArchive.decrypt(it,secret)
                        } }
                        app.restoreEmpty(data)
                    }
                    if (write) {
                        val now = System.currentTimeMillis()
                        backupPrefs.edit().putLong("last", now).apply()
                        lastBackup = now
                    }
                    message(if (write) "Backup saved" else "Ledger restored")
                } catch (e: Exception) { message(if (write) "Backup could not be saved" else "Check the password, backup file and empty ledger requirement") }
                finally { secret.fill(' '); password = ""; mode = ""; busy = false }
            }
        }) { Text(if (busy) "Working…" else mode) } },
        dismissButton = { TextButton(enabled=!busy,onClick={ mode = ""; password = "" }) { Text("Cancel") } }
    )
}

/** "Today", "Yesterday" or "3 Dec" for the last successful backup. */
private fun lastBackupText(millis: Long): String {
    val day = java.time.Instant.ofEpochMilli(millis).atZone(java.time.ZoneId.systemDefault()).toLocalDate()
    return com.smsledger.ui.model.dayLabel(day)
}
