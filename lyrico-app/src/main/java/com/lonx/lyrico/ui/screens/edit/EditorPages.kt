package com.lonx.lyrico.ui.screens.edit

import androidx.compose.foundation.background
import androidx.compose.animation.togetherWith
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.foundation.clickable
import androidx.compose.foundation.border
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.material3.*
import com.lonx.lyrico.ui.components.icons.LucideIcons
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
    val tools: @Composable () -> Unit,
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
                LazyColumn(state = lists[section], modifier = Modifier.fillMaxSize().graphicsLayer {
                    val distance = kotlin.math.abs(pager.currentPage - page + pager.currentPageOffsetFraction).coerceIn(0f, 1f)
                    scaleX = 1f - .026f * distance
                    scaleY = scaleX
                    alpha = 1f - .28f * distance
                },
                    contentPadding = PaddingValues(top = 6.dp, bottom = 14.dp)) {
                    fields.invoke(this, section, replayGain)
                }
            }
            Column(Modifier.fillMaxWidth().padding(bottom = padding.calculateBottomPadding())) {
                tools()
            }
        }
    }
}

@Composable
internal fun EditorDock(section: Int, edit: (() -> Unit)?, search: () -> Unit, more: () -> Unit) {
    val ink = Workbench.ink
    val tint = Workbench.accent
    val surface = Workbench.background
    Column(Modifier.fillMaxWidth().background(lerp(surface, tint, .036f))) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(ink.copy(alpha = .065f)))
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically) {
            androidx.compose.animation.AnimatedContent(targetState = section, modifier = Modifier.weight(1f),
                transitionSpec = {
                    (slideInVertically(spring(.87f, 530f)) { it / 5 } + fadeIn()) togetherWith
                        (slideOutVertically { -it / 6 } + fadeOut(androidx.compose.animation.core.tween(105)))
                }, label = "editor tools") { page ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceEvenly,
                    modifier = Modifier.fillMaxWidth()) {
                    if (page == 1 && edit != null) Tool(LucideIcons.NotebookPen, "编辑", edit)
                    if (page != 2) Tool(LucideIcons.Search, if (page == 0) "搜索歌曲数据" else "搜索", search)
                    else Text("回放增益", color = ink, fontSize = 14.sp)
                    Tool(LucideIcons.Plus, "更多", more)
                }
            }
        }
    }
}

@Composable
private fun Tool(icon: ImageVector, label: String, action: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) .93f else 1f, spring(.8f, 640f), label = "press")
    val accent = Workbench.accent
    val fill = lerp(Workbench.background, accent, .095f)
    val ink = Workbench.ink
    Box(Modifier.heightIn(min = 48.dp).widthIn(min = 48.dp).clip(CircleShape)
        .clickable(interactionSource = source, indication = null, onClick = action), contentAlignment = Alignment.Center) {
        Row(Modifier.graphicsLayer { scaleX = scale; scaleY = scale }
            .clip(CircleShape).background(Brush.verticalGradient(listOf(lerp(fill, Color.White, .115f), fill)))
            .border(1.dp, Color.White.copy(alpha = .24f), CircleShape)
            .heightIn(min = 36.dp).padding(horizontal = 11.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, Modifier.size(17.dp), tint = readableInk(accent, fill))
            Text(label, Modifier.padding(start = 6.dp), color = ink, fontSize = 14.sp)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ToolsSheet(title: String, dismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val ink = Workbench.ink
    ModalBottomSheet(onDismissRequest = dismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = Workbench.background.copy(alpha = 1f), contentColor = ink,
        shape = androidx.compose.foundation.shape.RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp),
        dragHandle = { Box(Modifier.padding(vertical = 12.dp).size(34.dp, 4.dp).background(ink.copy(alpha = .22f), CircleShape)) }) {
        Text(title, Modifier.padding(start = 22.dp, end = 16.dp, bottom = 14.dp), color = ink,
            fontSize = 18.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
        Column(Modifier.fillMaxWidth().weight(1f, fill = false).verticalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 6.dp), content = content)
    }
}
