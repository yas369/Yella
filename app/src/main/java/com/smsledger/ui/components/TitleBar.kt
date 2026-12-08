package com.smsledger.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.smsledger.ui.theme.LedgerTheme

/** Which screen's large title is on show and which list scrolls it away (design.md section 6, collapsing titles). */
@Stable
class TitleBarState {
    var title by mutableStateOf("")
    var list by mutableStateOf<LazyListState?>(null)
}

val LocalTitleBar = compositionLocalOf<TitleBarState?> { null }

/** A screen calls this with its title and list state so the app can show the small title once the big one has scrolled off. */
@Composable
fun TitleScroll(title: String, listState: LazyListState) {
    val holder = LocalTitleBar.current ?: return
    DisposableEffect(holder, title, listState) {
        holder.title = title
        holder.list = listState
        onDispose { if (holder.list === listState) holder.list = null }
    }
}

/** The small inline title: fades in over the content once the large title (list item 1) is mostly gone. */
@Composable
fun CompactTitleBar(state: TitleBarState, modifier: Modifier = Modifier) {
    val c = LedgerTheme.colors
    val list = state.list
    val show by remember(list) {
        derivedStateOf { list != null && (list.firstVisibleItemIndex > 1 || (list.firstVisibleItemIndex == 1 && list.firstVisibleItemScrollOffset > 40)) }
    }
    val alpha by animateFloatAsState(if (show) 1f else 0f, tween(150), label = "compactTitle")
    if (alpha < 0.01f) return
    Column(modifier.fillMaxWidth().graphicsLayer { this.alpha = alpha }.background(c.surface.copy(alpha = 0.94f))) {
        Box(Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.statusBars).height(44.dp), contentAlignment = Alignment.Center) {
            Text(state.title, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold), color = c.text)
        }
        HorizontalDivider(thickness = 0.5.dp, color = c.divider)
    }
}
