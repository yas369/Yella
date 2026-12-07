package com.smsledger.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import com.smsledger.ui.theme.LedgerMotion
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.RectangleShape
import com.smsledger.ui.components.LocalHazeState
import com.smsledger.ui.components.QuickActionDock
import com.smsledger.ui.components.glass
import com.smsledger.ui.theme.Space
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.automirrored.outlined.ReceiptLong
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Today
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Today
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.smsledger.ui.theme.LedgerTheme
import com.smsledger.ui.theme.Radius
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import com.smsledger.core.limit.limitStatus
import com.smsledger.data.LedgerStore
import com.smsledger.ui.onboarding.CaptureSetupFlow
import com.smsledger.ui.onboarding.OnboardingFlow
import com.smsledger.ui.history.ActivityFilters
import com.smsledger.ui.today.ReviewKind
import com.smsledger.ui.settings.AccountsScreen
import com.smsledger.ui.settings.BudgetsScreen
import com.smsledger.ui.settings.BudgetsState
import com.smsledger.ui.settings.CategoriesScreen
import com.smsledger.ui.settings.PrivacyScreen
import com.smsledger.ui.settings.TemplatesScreen
import com.smsledger.widget.WidgetSnapshot
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** The four destinations, in order: Home, Activity, Insights, Settings. */
enum class Tab(val label: String, val icon: ImageVector, val selectedIcon: ImageVector) {
    Home("Home", Icons.Outlined.Today, Icons.Filled.Today),
    Activity("Activity", Icons.AutoMirrored.Outlined.ReceiptLong, Icons.AutoMirrored.Filled.ReceiptLong),
    Insights("Insights", Icons.Outlined.BarChart, Icons.Filled.BarChart),
    Settings("Settings", Icons.Outlined.Settings, Icons.Filled.Settings),
}

enum class Overlay { None, Needs, Owed, Capture, Accounts, Templates, Categories, Privacy, Budgets }

/** How long Undo stays on screen after a decision or edit (design.md §6). */
private const val UNDO_MS = 5_000L

/** Screen push, tab switch (design.md section 6) and the space a list keeps clear of the quick-action dock. */
private const val PUSH_MS = 320
private const val TAB_MS = 220
private val DOCK_ROOM = 72.dp

/** Shows a message with an optional Undo for 5 seconds; one snackbar at a time. */
class Notifier(private val host: SnackbarHostState, private val scope: CoroutineScope) {
    private var timer: Job? = null

    fun show(message: String, undo: (() -> Unit)? = null) {
        host.currentSnackbarData?.dismiss()
        timer?.cancel()
        scope.launch {
            val result = host.showSnackbar(message, actionLabel = if (undo != null) "Undo" else null, duration = SnackbarDuration.Indefinite)
            if (result == SnackbarResult.ActionPerformed) undo?.invoke()
        }
        timer = scope.launch {
            delay(UNDO_MS)
            host.currentSnackbarData?.dismiss()
        }
    }
}

/** App map (flows.md §2): onboarding once, then a 3-item navigation bar; Needs you / Owed as full screens. */
@Composable
fun SmsLedgerApp(store: LedgerStore) {
    if (!store.onboarded) {
        OnboardingFlow(store, onFinish = store::finishOnboarding)
        return
    }

    var tab by rememberSaveable { mutableStateOf(Tab.Home) }
    // A day tapped on the Insights chart: History opens showing just that day.
    var historyDay by remember { mutableStateOf<java.time.LocalDate?>(null) }
    // Activity's search, filters and scroll position live here so they survive tab switches and Back from a bank tap.
    val activityFilters = remember { ActivityFilters() }
    val activityList = rememberLazyListState()
    val insightsSelection = remember { InsightsSelection() }
    var overlay by rememberSaveable { mutableStateOf(Overlay.None) }
    // Which Review group Home opened, so Review starts on one decision; null shows the whole queue.
    var reviewGroup by remember { mutableStateOf<ReviewKind?>(null) }
    val haze = remember { HazeState() }
    val animationsOn = com.smsledger.ui.components.rememberAnimationsOn()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val notifier = remember { Notifier(snackbar, scope) }
    val sheets = remember { SheetState() }
    val todayList = rememberLazyListState()
    val context = LocalContext.current

    // Launcher shortcut "Add expense" (and the widget's +) open the Add sheet directly.
    LaunchedEffect(store.pendingAdd) {
        if (store.pendingAdd) {
            overlay = Overlay.None
            tab = Tab.Home
            sheets.adding = true
            store.pendingAdd = false
        }
    }
    // Keep the home-screen widget in step with what Today shows.
    val spent = store.spentTodayPaise
    LaunchedEffect(spent, store.limitPaise) {
        WidgetSnapshot.publish(context, limitStatus(spent, store.limitPaise), spent, store.limitPaise)
        com.smsledger.notify.LedgerNotifications.postDue(context, store)
    }

    // A new account confirmed as mine: read its past messages now (§4).
    LaunchedEffect(store.rescanFromMillis) {
        if (store.rescanFromMillis != null) (context.applicationContext as com.smsledger.SmsLedgerApplication).catchUp()
    }

    BackHandler(enabled = overlay != Overlay.None) { overlay = Overlay.None }
    BackHandler(enabled = overlay == Overlay.None && tab != Tab.Home) { tab = Tab.Home }

    // Full screens slide in over the tabs (200ms, standard easing) and back out on Back.
    AnimatedContent(
        targetState = overlay,
        transitionSpec = {
            if (!animationsOn) return@AnimatedContent EnterTransition.None togetherWith ExitTransition.None
            // iOS push: the new screen slides in over the old one, which drifts back a third as far.
            val forward = targetState != Overlay.None
            val spec = tween<androidx.compose.ui.unit.IntOffset>(PUSH_MS, easing = FastOutSlowInEasing)
            (slideInHorizontally(spec) { if (forward) it else -it / 3 } togetherWith
                slideOutHorizontally(spec) { if (forward) -it / 3 else it }).apply {
                targetContentZIndex = if (forward) 1f else 0f
            }
        },
        label = "overlay",
    ) { shown -> when (shown) {
        Overlay.Capture -> androidx.compose.material3.Surface(Modifier.fillMaxSize(), color = LedgerTheme.colors.bg) {
            CaptureSetupFlow(store, onFinished = { overlay = Overlay.None })
        }
        Overlay.Accounts -> Box(Modifier.fillMaxSize()) {
            AccountsScreen(store.accounts, store.today, store::lastActivity, onBack = { overlay = Overlay.None }) { account, mine -> store.act(notifier) { setAccountMine(account, mine) } }
            SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).navigationBarsPadding())
        }
        Overlay.Templates -> Box(Modifier.fillMaxSize()) {
            TemplatesScreen(store.templates.values.toList(), onBack = { overlay = Overlay.None }) { key -> store.act(notifier) { forgetTemplate(key) } }
            SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).navigationBarsPadding())
        }
        Overlay.Budgets -> Box(Modifier.fillMaxSize()) {
            BudgetsScreen(
                state = BudgetsState(
                    dailyLimitPaise = store.limitPaise,
                    spentTodayPaise = store.spentTodayPaise,
                    countedCategories = store.categories.count { it.countsDaily },
                    totalCategories = store.categories.size,
                    monthlyBudgetPaise = store.monthlyBudget,
                    spentThisMonthPaise = store.monthSpentPaise,
                    monthName = store.today.month.getDisplayName(java.time.format.TextStyle.FULL, androidx.compose.ui.platform.LocalLocale.current.platformLocale),
                ),
                onBack = { overlay = Overlay.None },
                onEditDaily = { sheets.editingLimit = true },
                onSaveMonthly = store::changeMonthlyBudget,
                onChooseCategories = { overlay = Overlay.Categories },
                onShowToday = { activityFilters.clearFilters(); activityFilters.query = ""; historyDay = store.today; overlay = Overlay.None; tab = Tab.Activity },
                onShowMonth = { insightsSelection.changeKind(com.smsledger.core.ledger.PeriodKind.Month); overlay = Overlay.None; tab = Tab.Insights },
            )
        }
        Overlay.Categories -> CategoriesScreen(store.categories, onBack = { overlay = Overlay.None }, onSet = store::setCountsDaily)
        Overlay.Privacy -> PrivacyScreen(com.smsledger.BuildConfig.SMS_CAPTURE, onBack = { overlay = Overlay.None })
        Overlay.Needs, Overlay.Owed -> Box(Modifier.fillMaxSize()) {
            if (shown == Overlay.Needs) {
                NeedsRoute(store, notifier, sheets, reviewGroup, onBack = { overlay = Overlay.None; reviewGroup = null })
            } else {
                OwedRoute(store, notifier, onBack = { overlay = Overlay.None })
            }
            SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).navigationBarsPadding())
        }
        Overlay.None -> CompositionLocalProvider(LocalHazeState provides haze) {
            Scaffold(
                containerColor = LedgerTheme.colors.bg,
                // Screens own their top insets.
                contentWindowInsets = WindowInsets(0, 0, 0, 0),
                snackbarHost = { SnackbarHost(snackbar) },
                bottomBar = { LedgerNavBar(tab) { tab = it } },
            ) { padding ->
                // Today leaves room under its list for the floating quick actions.
                val todayPadding = PaddingValues(top = padding.calculateTopPadding(), bottom = padding.calculateBottomPadding() + DOCK_ROOM)
                Box(Modifier.fillMaxSize()) {
                    // Everything on screen is the blur source for the glass tab bar and dock.
                    Box(Modifier.fillMaxSize().hazeSource(haze)) {
                        AnimatedContent(
                            targetState = tab,
                            transitionSpec = {
                                if (!animationsOn) return@AnimatedContent EnterTransition.None togetherWith ExitTransition.None
                                (fadeIn(tween(TAB_MS, delayMillis = 40)) + slideInVertically(tween(TAB_MS, easing = FastOutSlowInEasing)) { it / 40 }) togetherWith
                                    fadeOut(tween(TAB_MS / 2))
                            },
                            label = "tab",
                        ) { shown ->
                            when (shown) {
                                Tab.Home -> TodayRoute(
                                    store, sheets, todayList, todayPadding,
                                    onOpen = { overlay = it },
                                    onReview = { kind -> reviewGroup = kind; overlay = Overlay.Needs },
                                    onHistory = { activityFilters.clearFilters(); activityFilters.query = ""; tab = Tab.Activity },
                                    onInsights = { tab = Tab.Insights },
                                    onAdd = { sheets.adding = true },
                                    // A tapped bank opens Activity on that account; Back returns to the same spot on Home.
                                    onAccount = { row -> activityFilters.showOnly(row.activityLabel); tab = Tab.Activity },
                                    onBudgets = { overlay = Overlay.Budgets },
                                )
                                Tab.Insights -> InsightsRoute(
                                    store, padding, insightsSelection,
                                    onDayClick = { day -> historyDay = day; tab = Tab.Activity },
                                    onChooseCategories = { reviewGroup = ReviewKind.Categorise; overlay = Overlay.Needs },
                                )
                                Tab.Activity -> HistoryRoute(store, sheets, padding, activityFilters, activityList, focusDay = historyDay, onFocusConsumed = { historyDay = null })
                                Tab.Settings -> SettingsRoute(store, notifier, sheets, padding, onOpen = { overlay = it })
                            }
                        }
                    }
                    if (tab == Tab.Home) {
                        QuickActionDock(
                            reviewCount = store.needs.size,
                            onAdd = { sheets.adding = true },
                            onReview = { reviewGroup = null; overlay = Overlay.Needs },
                            onInsights = { tab = Tab.Insights },
                            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = padding.calculateBottomPadding() + Space.M),
                        )
                    }
                }
            }
        }
    } }

    AppSheets(store, notifier, sheets)
}

/** Bottom navigation: frosted glass with a divider on top, selected tab in accent, no pill indicator. */
@Composable
private fun LedgerNavBar(selected: Tab, onSelect: (Tab) -> Unit) {
    val c = LedgerTheme.colors
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    Column(Modifier.glass(RectangleShape)) {
        HorizontalDivider(thickness = 0.5.dp, color = c.divider)
        NavigationBar(containerColor = Color.Transparent, tonalElevation = 0.dp) {
            Tab.entries.forEach { item ->
                NavigationBarItem(
                    selected = selected == item,
                    onClick = {
                        if (selected != item) haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove)
                        onSelect(item)
                    },
                    label = { Text(item.label, style = MaterialTheme.typography.labelSmall) },
                    icon = { Icon(if (selected == item) item.selectedIcon else item.icon, contentDescription = null) },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = c.accent,
                        selectedTextColor = c.accent,
                        indicatorColor = Color.Transparent,
                        unselectedIconColor = c.textSecondary,
                        unselectedTextColor = c.textSecondary,
                    ),
                )
            }
        }
    }
}
