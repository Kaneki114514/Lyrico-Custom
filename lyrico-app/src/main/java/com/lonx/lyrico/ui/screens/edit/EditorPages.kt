package com.lonx.lyrico.ui.screens.edit

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.dp
import com.lonx.lyrico.ui.components.StudioTabs
import kotlinx.coroutines.launch

internal class EditorPages(
    val pager: PagerState,
    val lists: List<LazyListState>,
    val fields: LazyListScope.(Int, @Composable () -> Unit) -> Unit,
) {
    @Composable
    fun Content(padding: PaddingValues, modifier: Modifier, gain: @Composable () -> Unit) {
        val scope = rememberCoroutineScope()
        val focus = LocalFocusManager.current
        Column(modifier.fillMaxSize().imePadding().padding(top = padding.calculateTopPadding())) {
            StudioTabs(listOf("数据", "歌词", "回放增益"), pager.currentPage, Modifier.padding(12.dp, 4.dp)) {
                focus.clearFocus()
                scope.launch {
                    if (it == pager.currentPage) lists[it].animateScrollToItem(0)
                    else pager.animateScrollToPage(it)
                }
            }
            HorizontalPager(pager, Modifier.weight(1f)) { page ->
                LazyColumn(Modifier.fillMaxSize(), state = lists[page],
                    contentPadding = PaddingValues(bottom = padding.calculateBottomPadding())) {
                    fields(page, gain)
                }
            }
        }
    }
}
