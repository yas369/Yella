package com.smsledger.ui.settings

import androidx.compose.foundation.lazy.rememberLazyListState
import com.smsledger.ui.components.TitleScroll
import com.smsledger.ui.components.settingGlyph
import com.smsledger.ui.components.SquareTile
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import com.smsledger.core.money.formatRupees
import com.smsledger.ui.components.Chevron
import com.smsledger.ui.components.ConnectedChoice
import com.smsledger.ui.components.Emphasis
import com.smsledger.ui.components.GroupedSection
import com.smsledger.ui.components.LedgerButton
import com.smsledger.ui.components.RowDivider
import com.smsledger.ui.components.SectionHeader
import com.smsledger.ui.theme.LargeTitleStyle
import com.smsledger.ui.theme.LedgerTheme
import com.smsledger.ui.theme.Size
import com.smsledger.ui.theme.Space

data class SettingsState(
    val limitPaise: Long,
    val darkOverride: Boolean?,
    val automatic: Boolean = false,
    /** False in the offline build, which declares no SMS permissions. */
    val smsBuild: Boolean = true,
    val accountCount: Int = 0,
    val templateCount: Int = 0,
    val limitAlerts: Boolean = true,
    val lentReminder: Boolean = true,
    /** False when Android notifications are off for the app (design.md §9: a row here, never on Home). */
    val notificationsAllowed: Boolean = true,
    /** A report from the last unexpected close is waiting to be copied. */
    val hasCrashReport: Boolean = false,
    /** When the last inbox scan finished, in epoch millis; 0 when none has run. */
    val lastScanMillis: Long = 0L,
    /** Accounts the user confirmed as theirs, and ones found but not answered yet. */
    val confirmedAccounts: Int = 0,
    val unconfirmedAccounts: Int = 0,
    /** Capture was on but Android's SMS permission is off: Settings says so and links to the system screen. */
    val smsPermissionDenied: Boolean = false,
    /** How many categories count toward the daily limit, out of how many. */
    val countedCategories: Int = 0,
    val totalCategories: Int = 0,
)

/** Settings (§7): grouped sections of rows under small headers. Rows that open a screen end in a chevron. */
@Composable
fun SettingsScreen(
    state: SettingsState,
    onEditLimit: () -> Unit,
    transactions: List<com.smsledger.ui.model.Tx> = emptyList(),
    onOpenOwed: () -> Unit,
    onDarkOverride: (Boolean?) -> Unit,
    onAddWidget: () -> Unit,
    onDeleteAll: () -> Unit,
    contentPadding: PaddingValues,
    onTurnOnCapture: () -> Unit = {},
    onTurnOffCapture: () -> Unit = {},
    onOpenAccounts: () -> Unit = {},
    onOpenTemplates: () -> Unit = {},
    onLimitAlerts: (Boolean) -> Unit = {},
    onLentReminder: (Boolean) -> Unit = {},
    onOpenCategories: () -> Unit = {},
    onOpenPrivacy: () -> Unit = {},
    onCopyCrash: () -> Unit = {},
) {
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    var confirmManual by rememberSaveable { mutableStateOf(false) }
    val context = androidx.compose.ui.platform.LocalContext.current
    val listState = rememberLazyListState()
    TitleScroll("Settings", listState)
    LazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = PaddingValues(bottom = contentPadding.calculateBottomPadding() + Space.XL)) {
        item { Spacer(Modifier.windowInsetsTopHeight(WindowInsets.statusBars)) }
        item {
            Text("Settings", style = LargeTitleStyle, modifier = Modifier.padding(start = Space.Gutter, end = Space.Gutter, top = Space.XL))
        }
        item {
            Group("Appearance") {
                row {
                    val options = listOf(null, false, true)
                    Column(Modifier.padding(horizontal = Space.L, vertical = Space.M)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Theme", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                            Text(
                                when (state.darkOverride) { null -> "System"; false -> "Light"; true -> "Dark" },
                                style = MaterialTheme.typography.bodyLarge,
                                color = LedgerTheme.colors.textSecondary,
                            )
                        }
                        ConnectedChoice(
                            options = listOf("System", "Light", "Dark"),
                            selectedIndex = options.indexOf(state.darkOverride),
                            onSelect = { onDarkOverride(options[it]) },
                            modifier = Modifier.padding(top = Space.S),
                        )
                    }
                }
                row { Setting("Home screen widget", "What's left today, without opening the app", chevron = true, onClick = onAddWidget) }
            }
        }
        item {
            Group("Spending") {
                row { Setting("Daily limit", "", value = formatRupees(state.limitPaise), chevron = true, onClick = onEditLimit) }
                row { MonthlyBudgetRow() }
                row {
                    Setting(
                        "Included categories",
                        "Which categories count toward the daily limit",
                        value = if (state.totalCategories > 0) "${state.countedCategories} of ${state.totalCategories}" else null,
                        chevron = true,
                        onClick = onOpenCategories,
                    )
                }
                row { Setting("Owed to you", "Money you've lent", chevron = true, onClick = onOpenOwed) }
                row { SummaryRow(transactions) }
            }
        }
        item {
            Group("Accounts & SMS") {
                if (!state.smsBuild) {
                    row { Setting("Mode", "Manual only. This build doesn't read SMS; nothing is collected. Add payments with the + button.", onClick = null) }
                    return@Group
                }
                row {
                    SwitchSetting(
                        "Read bank SMS",
                        if (state.automatic) "Capture is on: transactions are added from bank SMS on this phone" + lastReadText(state.lastScanMillis) else "Capture is off: you add payments yourself",
                        checked = state.automatic,
                    ) { on -> if (on) onTurnOnCapture() else confirmManual = true }
                }
                if (state.smsPermissionDenied) {
                    row {
                        Setting(
                            "SMS permission is off",
                            "Android is blocking Yella from reading bank messages. You can still add payments by hand.",
                            value = "Open settings",
                            onClick = { context.startActivity(android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.fromParts("package", context.packageName, null))) },
                        )
                    }
                }
                row {
                    Setting(
                        "Accounts",
                        if (state.unconfirmedAccounts > 0) "${state.unconfirmedAccounts} detected, waiting for you to confirm" else "Confirm which accounts are yours",
                        value = "${state.confirmedAccounts} confirmed",
                        chevron = true,
                        onClick = onOpenAccounts,
                    )
                }
                row {
                    Setting(
                        "Learned messages",
                        "Message formats you taught Yella. Each rule reads one bank format and decides amount and direction; removing it asks again next time.",
                        value = if (state.templateCount == 0) "None" else "${state.templateCount}",
                        chevron = true,
                        onClick = onOpenTemplates,
                    )
                }
            }
        }
        item {
            Group("Notifications") {
                row {
                    SwitchSetting(
                        "Limit alerts",
                        if (state.limitAlerts && !state.notificationsAllowed) "Off in the phone's settings · tap to allow" else "At 80% and 100% of the daily limit, once a day",
                        checked = state.limitAlerts && state.notificationsAllowed,
                        onChange = onLimitAlerts,
                    )
                }
                row {
                    SwitchSetting(
                        "Lent reminder",
                        if (state.lentReminder && !state.notificationsAllowed) "Off in the phone's settings · tap to allow" else "On the 1st of each month, when someone owes you",
                        checked = state.lentReminder && state.notificationsAllowed,
                        onChange = onLentReminder,
                    )
                }
            }
        }
        item {
            PrivacyAndData(
                rows = transactions,
                onOpenPrivacy = onOpenPrivacy,
                hasCrashReport = state.hasCrashReport,
                onCopyCrash = onCopyCrash,
                onDelete = { confirmDelete = true },
            )
        }
    }
    if (confirmManual) {
        AlertDialog(
            onDismissRequest = { confirmManual = false },
            title = { Text("Stop reading SMS?") },
            text = { Text("Transactions already captured stay. New bank SMS won't be read until you turn this on again. To remove SMS access entirely, turn it off for SMS Ledger in the phone's Settings, Apps.") },
            confirmButton = { LedgerButton("Stop", { confirmManual = false; onTurnOffCapture() }, emphasis = Emphasis.Text) },
            dismissButton = { LedgerButton("Cancel", { confirmManual = false }, emphasis = Emphasis.Quiet) },
        )
    }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete all data?") },
            text = { Text("Every transaction, lent entry and setting is erased from this phone. This can't be undone.") },
            confirmButton = { LedgerButton("Delete", { confirmDelete = false; onDeleteAll() }, emphasis = Emphasis.Text) },
            dismissButton = { LedgerButton("Cancel", { confirmDelete = false }, emphasis = Emphasis.Quiet) },
        )
    }
}

/** " · newest message read 9:50 pm" today, or with the date; empty before the first read. */
private fun lastReadText(millis: Long): String {
    if (millis <= 0L) return ""
    val at = java.time.LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(millis), java.time.ZoneId.systemDefault())
    val time = at.format(java.time.format.DateTimeFormatter.ofPattern("h:mm a", java.util.Locale.ENGLISH)).lowercase(java.util.Locale.ENGLISH)
    val day = if (at.toLocalDate() == java.time.LocalDate.now()) "" else at.format(java.time.format.DateTimeFormatter.ofPattern("d MMM, ", java.util.Locale.ENGLISH))
    return " · newest message read $day$time"
}

/** Collects a section's rows so [Group] can put separators between them. */
private class GroupScope {
    val rows = mutableListOf<@Composable () -> Unit>()
    fun row(content: @Composable () -> Unit) {
        rows += content
    }
}

@Composable
private fun Group(title: String, build: GroupScope.() -> Unit) {
    val rows = GroupScope().apply(build).rows
    Column {
        SectionHeader(title)
        GroupedSection {
            rows.forEachIndexed { index, content ->
                if (index > 0) RowDivider()
                content()
            }
        }
    }
}

@Composable
private fun Setting(title: String, detail: String, danger: Boolean = false, chevron: Boolean = false, value: String? = null, onClick: (() -> Unit)?) {
    val c = LedgerTheme.colors
    Row(
        Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .defaultMinSize(minHeight = Size.Row)
            .padding(horizontal = Space.L, vertical = Space.M),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SquareTile(settingGlyph(title))
        Spacer(Modifier.width(Space.M))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = if (danger) c.over else c.text)
            if (detail.isNotBlank()) Text(detail, style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
        }
        // The current value stays on the right, so the list reads as label → value at a glance.
        if (value != null) {
            Spacer(Modifier.width(Space.S))
            Text(value, style = MaterialTheme.typography.bodyLarge, color = c.textSecondary, maxLines = 1)
        }
        if (chevron) {
            Spacer(Modifier.width(Space.S))
            Chevron()
        }
    }
}

/** A row that is an on/off choice: the whole row toggles, and the switch shows the state. */
@Composable
private fun SwitchSetting(title: String, value: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    val c = LedgerTheme.colors
    Row(
        Modifier
            .fillMaxWidth()
            .toggleable(value = checked, role = Role.Switch, onValueChange = onChange)
            .defaultMinSize(minHeight = Size.Row)
            .padding(horizontal = Space.L, vertical = Space.M),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SquareTile(settingGlyph(title))
        Spacer(Modifier.width(Space.M))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = c.text)
            Text(value, style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
        }
        Spacer(Modifier.width(Space.M))
        Switch(
            checked = checked,
            onCheckedChange = null,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = c.on,
                uncheckedThumbColor = Color.White,
                uncheckedTrackColor = c.fill,
                uncheckedBorderColor = Color.Transparent,
            ),
        )
    }
}
