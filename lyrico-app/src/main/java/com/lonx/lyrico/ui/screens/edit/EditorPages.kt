package com.lonx.lyrico.ui.screens.edit

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.lonx.lyrico.ui.components.Workbench
import com.lonx.lyrico.ui.components.WorkbenchTabs
import com.lonx.lyrico.ui.components.button.PillButton
import com.lonx.lyrico.ui.components.button.PillButtonDefaults
import kotlinx.coroutines.launch

/** Keep one scroll position per logical section even if a field group is hidden. */
internal class EditorPages(
    val pager: PagerState,
    val sections: List<Int>,
    val lists: List<LazyListState>,
    val fields: LazyListScope.(Int, @Composable () -> Unit) -> Unit,
) {
    val active get() = sections[pager.currentPage.coerceIn(sections.indices)]

    @Composable
    fun Content(modifier: Modifier, padding: PaddingValues, replayGain: @Composable () -> Unit) {
        val scope = rememberCoroutineScope()
        val direction = LocalLayoutDirection.current
        Column(modifier.fillMaxSize().padding(top = padding.calculateTopPadding(),
            start = padding.calculateStartPadding(direction), end = padding.calculateEndPadding(direction))) {
            if (sections.size > 1) {
                WorkbenchTabs(sections.map { listOf("数据", "歌词", "回放增益")[it] },
                    pager.currentPage, Modifier.padding(horizontal = Workbench.inset, vertical = 6.dp),
                    fraction = pager.currentPageOffsetFraction) { target ->
                    if (target == pager.currentPage) scope.launch { lists[active].animateScrollToItem(0) }
                    else scope.launch { pager.animateScrollToPage(target) }
                }
            }
            HorizontalPager(state = pager, key = { sections[it] }, modifier = Modifier.weight(1f).fillMaxWidth()) { page ->
                val section = sections[page]
                LazyColumn(state = lists[section], modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(top = 6.dp, bottom = padding.calculateBottomPadding())) {
                    fields.invoke(this, section, replayGain)
                }
            }
        }
    }
}

@Composable
internal fun BoxScope.EditorDock(lyrics: Boolean, size: Dp, edit: (() -> Unit)?, search: () -> Unit) {
    val accent = Workbench.accent
    val surface = lerp(Workbench.background, accent, .09f)
    val contrast = if (accent.luminance() > .179f) Color.Black else Color.White
    Row(Modifier.align(Alignment.BottomStart).navigationBarsPadding()
        .padding(start = Workbench.inset, end = size + 28.dp, bottom = 24.dp)
        .fillMaxWidth().heightIn(min = size).shadow(6.dp, CircleShape)
        .background(surface, CircleShape).padding(4.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        if (edit != null) PillButton("编辑歌词", edit, Modifier.weight(1f).heightIn(min = 48.dp),
            colors = PillButtonDefaults.colors(containerColor = Color.Transparent, contentColor = Workbench.ink))
        PillButton(if (lyrics) "搜索歌词" else "搜索歌曲数据", search,
            Modifier.weight(1f).heightIn(min = 48.dp), selected = true,
            colors = PillButtonDefaults.colors(selectedContainerColor = accent, selectedContentColor = contrast))
    }
}
