package com.lonx.lyrico.ui.screens.edit

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import com.lonx.lyrico.ui.components.GlassAction
import com.lonx.lyrico.ui.components.GlassHeader
import com.lonx.lyrico.ui.components.Workbench
import com.lonx.lyrico.ui.components.WorkbenchNavigation
import com.lonx.lyrico.ui.components.icons.LucideIcons
import com.lonx.lyrico.ui.components.scaffold.scaffoldPageWindowInsets
import kotlinx.coroutines.launch

internal class EditorPages(
    val pager: PagerState,
    val sections: List<Int>,
    val lists: List<LazyListState>,
    val tools: @Composable () -> Unit,
    val fields: LazyListScope.(Int, @Composable () -> Unit) -> Unit,
) {
    private val active get() = sections[pager.currentPage.coerceIn(sections.indices)]

    @Composable
    fun Content(
        title: String, onBack: () -> Unit, onSave: () -> Unit, saving: Boolean,
        snackbarHost: @Composable () -> Unit, fab: @Composable BoxScope.() -> Unit,
        replayGain: @Composable () -> Unit,
    ) {
        val scope = rememberCoroutineScope()
        val labels = sections.map { listOf("数据", "歌词", "回放增益")[it] }
        Box(Modifier.fillMaxSize().background(Workbench.background)
            .windowInsetsPadding(scaffoldPageWindowInsets()).imePadding()) {
            val threshold = with(androidx.compose.ui.platform.LocalDensity.current) { 48.dp.toPx() }
            fun progress(section: Int) = lists[section].let {
                if (it.firstVisibleItemIndex > 0) 1f else (it.firstVisibleItemScrollOffset / threshold).coerceIn(0f, 1f)
            }
            val offset = pager.currentPageOffsetFraction
            val neighbor = (pager.currentPage + if (offset > 0) 1 else -1).coerceIn(sections.indices)
            val fraction = progress(active) + (progress(sections[neighbor]) - progress(active)) * kotlin.math.abs(offset)
            GlassHeader(Modifier.fillMaxSize(), scrollFraction = fraction, header = {
                WorkbenchNavigation("", labels, pager.currentPage, onBack, onSave, !saving,
                    "保存歌曲", pager.currentPageOffsetFraction) { target ->
                    scope.launch {
                        if (target == pager.currentPage) lists[active].animateScrollToItem(0)
                        else pager.animateScrollToPage(target)
                    }
                }
                if (saving) androidx.compose.material3.LinearProgressIndicator(Modifier.fillMaxWidth())
            }, floating = {
                Box(Modifier.align(Alignment.BottomEnd).padding(end = 16.dp, bottom = 24.dp)) { tools() }
                Box(Modifier.align(Alignment.BottomCenter)) { snackbarHost() }
                fab()
            }) { top ->
                HorizontalPager(state = pager, key = { sections[it] }, modifier = Modifier.fillMaxSize()) { page ->
                    val section = sections[page]
                    val viewport = Modifier.fillMaxSize()
                        .padding(start = if (section == 1) 12.dp else 0.dp,
                            end = if (section == 1) 80.dp else 0.dp)
                        .lyricViewport(lists[section])
                    LazyColumn(state = lists[section], modifier = viewport,
                        contentPadding = PaddingValues(top = top + 6.dp,
                            bottom = when (section) { 1 -> 222.dp; 2 -> 94.dp; else -> 160.dp })) {
                        item("editor-title") { com.lonx.lyrico.ui.components.WorkbenchTitle(title) }
                        fields.invoke(this, section, replayGain)
                    }
                }
            }
        }
    }
}

// Keep these nodes alive between data and lyrics. Only ReplayGain has no search.
@Composable
internal fun EditorDock(pager: PagerState, section: Int, search: () -> Unit, edit: (() -> Unit)?, more: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        GlassAction(LucideIcons.Plus, "更多", Modifier.graphicsLayer {
            rotationZ = kotlin.math.sin(pager.currentPageOffsetFraction * 2f * kotlin.math.PI.toFloat()) * -7f
        }, large = true, onClick = more)
        AnimatedVisibility(visible = section == 1 && edit != null,
            enter = fadeIn() + scaleIn(initialScale = .7f) + expandVertically(
                spring(.86f, 480f), expandFrom = Alignment.Bottom),
            exit = fadeOut() + scaleOut(targetScale = .76f) + shrinkVertically(
                spring(.9f, 560f), shrinkTowards = Alignment.Bottom)) {
            GlassAction(LucideIcons.NotebookPen, "编辑 TTML", Modifier.padding(top = 12.dp),
                large = true, enabled = section == 1 && edit != null) { edit?.invoke() }
        }
        AnimatedVisibility(visible = section != 2,
            enter = fadeIn() + scaleIn(initialScale = .85f) + expandVertically(
                spring(.86f, 480f), expandFrom = Alignment.Bottom),
            exit = fadeOut() + scaleOut(targetScale = .85f) + shrinkVertically(
                spring(.9f, 560f), shrinkTowards = Alignment.Bottom)) {
            GlassAction(LucideIcons.Search, if (section == 1) "搜索歌词" else "搜索歌曲数据",
                Modifier.padding(top = 12.dp).graphicsLayer {
                    val squeeze = 1f - kotlin.math.abs(pager.currentPageOffsetFraction) * .12f
                    scaleX = squeeze
                    scaleY = squeeze
                }, enabled = section != 2, large = true, onClick = search)
        }
    }
}
