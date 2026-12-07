package com.smsledger.ui.needs

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import com.smsledger.ui.theme.Radius
import com.smsledger.ui.components.Emphasis
import com.smsledger.ui.components.BigChoice
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowBackIosNew
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import com.smsledger.ui.model.Category
import com.smsledger.ui.model.NeedsItem
import com.smsledger.ui.theme.LedgerTheme
import com.smsledger.ui.theme.Space

/**
 * To review (§7): a vertical list of decision cards. Answering a card slides it out and the count
 * updates; swiping a card sideways skips it. Every answer comes with Undo in the snackbar.
 */
@Composable
fun NeedsYouScreen(
    items: List<NeedsItem>,
    isOlder: (NeedsItem) -> Boolean,
    categories: List<Category>,
    onBack: () -> Unit,
    actions: NeedsActions,
    untaggedCount: (String) -> Int,
    /** "Confirm 2 accounts" when opened from one group on Home; "To review" for the whole queue. */
    title: String = "To review",
    /** True when the screen was opened on one group: finishing it shows a completion state. */
    scoped: Boolean = false,
) {
    val c = LedgerTheme.colors
    val fast = MaterialTheme.motionScheme.fastEffectsSpec<Float>()
    Scaffold(
        containerColor = c.bg,
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(title)
                        AnimatedContent(items.size, transitionSpec = {
                            fadeIn(fast) togetherWith fadeOut(fast)
                        }, label = "reviewCount") { n ->
                            if (n > 0) Text(" ($n)", color = c.textSecondary, fontWeight = FontWeight.Normal)
                        }
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.Outlined.ArrowBackIosNew, contentDescription = "Back", tint = LedgerTheme.colors.accent) }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = c.bg, scrolledContainerColor = c.bg),
            )
        },
    ) { padding ->
        // One card at a time, newest message first. Anything over two months old waits in an Older
        // pile that can be cleared in one tap or worked through when there is time.
        var includeOlder by rememberSaveable { mutableStateOf(false) }
        val recent = items.filterNot(isOlder)
        val older = items.filter(isOlder)
        val queue = if (includeOlder) items else recent
        val current = queue.firstOrNull()
        val motion = MaterialTheme.motionScheme
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(
                    start = Space.Gutter, end = Space.Gutter,
                    top = padding.calculateTopPadding() + Space.S,
                    bottom = padding.calculateBottomPadding() + Space.XXL,
                ),
            verticalArrangement = Arrangement.spacedBy(Space.M),
        ) {
            when {
                current != null -> {
                    Text(
                        "${queue.size} left · newest first",
                        style = MaterialTheme.typography.bodySmall,
                        color = c.textSecondary,
                        modifier = Modifier.padding(horizontal = Space.S),
                    )
                    AnimatedContent(
                        current.id,
                        transitionSpec = { fadeIn(motion.defaultEffectsSpec()) togetherWith fadeOut(motion.fastEffectsSpec()) },
                        label = "reviewCard",
                    ) { id ->
                        val item = queue.firstOrNull { it.id == id } ?: current
                        SwipeToSkip(onSkip = { actions.skip(item) }) {
                            NeedsCard(item, categories, actions, untaggedCount)
                        }
                    }
                    Text(
                        "Skip for now",
                        style = MaterialTheme.typography.bodyLarge,
                        color = c.textSecondary,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { actions.skip(current) }
                            .padding(vertical = Space.M),
                        textAlign = TextAlign.Center,
                    )
                }
                older.isNotEmpty() -> {
                    Column(
                        Modifier.fillMaxWidth().background(c.surface, Radius.Card).padding(Space.L),
                        verticalArrangement = Arrangement.spacedBy(Space.S),
                    ) {
                        Text("Older", style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
                        Text("${older.size} older ${if (older.size == 1) "item" else "items"}", style = MaterialTheme.typography.titleLarge)
                        Text(
                            "These come from messages more than two months old. Skipping them keeps your ledger as it is; you can still add anything by hand.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = c.textSecondary,
                        )
                        BigChoice("Skip all older", { actions.skipOlder() }, emphasis = Emphasis.Primary)
                        BigChoice("Review them one by one", { includeOlder = true })
                    }
                }
                else -> Column(
                    Modifier.fillMaxWidth().padding(vertical = Space.L),
                    verticalArrangement = Arrangement.spacedBy(Space.M),
                ) {
                    Text(
                        if (scoped) "All done" else "Nothing to review.",
                        style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.padding(horizontal = Space.S),
                    )
                    Text(
                        if (scoped) "Nothing is left in this group. Skipped items stay available from Home." else "New questions appear here when Yella needs your help.",
                        style = MaterialTheme.typography.bodyLarge,
                        color = c.textSecondary,
                        modifier = Modifier.padding(horizontal = Space.S),
                    )
                    BigChoice("Back to Home", onBack, emphasis = Emphasis.Primary)
                }
            }
        }
    }
}

/**
 * Horizontal swipe = Skip, the one dismissive answer every card has. The card slides off; what
 * shows behind it says what the swipe does. Screen readers get the same thing as a custom action.
 */
@Composable
private fun SwipeToSkip(onSkip: () -> Unit, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val state = rememberSwipeToDismissBoxState()
    SwipeToDismissBox(
        state = state,
        modifier = modifier.semantics {
            customActions = listOf(CustomAccessibilityAction("Skip") { onSkip(); true })
        },
        onDismiss = { value -> if (value != SwipeToDismissBoxValue.Settled) onSkip() },
        backgroundContent = {
            val alignment = if (state.dismissDirection == SwipeToDismissBoxValue.StartToEnd) Alignment.CenterStart else Alignment.CenterEnd
            Box(Modifier.fillMaxSize().padding(horizontal = Space.XL), contentAlignment = alignment) {
                if (state.dismissDirection != SwipeToDismissBoxValue.Settled) {
                    Text("Skip", style = MaterialTheme.typography.labelLarge, color = LedgerTheme.colors.textSecondary)
                }
            }
        },
    ) { content() }
}
