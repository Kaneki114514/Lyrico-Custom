package com.lonx.lyrico.ui.screens.settings

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import com.lonx.lyrico.R
import com.lonx.lyrico.ui.components.icons.LucideIcons
import com.lonx.lyrico.ui.components.icons.PreferenceIconTone
import com.lonx.lyrico.ui.theme.LocalUiEngine
import com.ramcosta.composedestinations.annotation.Destination
import com.ramcosta.composedestinations.annotation.RootGraph
import com.ramcosta.composedestinations.generated.destinations.AboutDestination
import com.ramcosta.composedestinations.generated.destinations.BatchTaskListDestination
import com.ramcosta.composedestinations.generated.destinations.SettingsAppearanceDestination
import com.ramcosta.composedestinations.generated.destinations.SettingsDataDestination
import com.ramcosta.composedestinations.generated.destinations.SettingsDiagnosticsDestination
import com.ramcosta.composedestinations.generated.destinations.SettingsEditingDestination
import com.ramcosta.composedestinations.generated.destinations.SettingsLibraryDestination
import com.ramcosta.composedestinations.generated.destinations.SettingsNetworkDestination
import com.ramcosta.composedestinations.generated.destinations.SettingsSearchDestination
import com.ramcosta.composedestinations.navigation.DestinationsNavigator


@Composable
@Destination<RootGraph>(route = "settings")
fun SettingsScreen(navigator: DestinationsNavigator) {
    val uriHandler = LocalUriHandler.current
    SettingsPage(
        engine = LocalUiEngine.current,
        initialized = true,
        onBack = { navigator.popBackStack() },
    ) {
        item(key = "library") {
            SectionTitle(text = "音乐库与外观")
            Group {
                Action(
                    title = stringResource(R.string.settings_category_library),
                    icon = LucideIcons.LibraryBig, tone = PreferenceIconTone.Library,
                    summary = "音乐文件夹、扫描和列表显示",
                    onClick = { navigator.navigate(SettingsLibraryDestination()) },
                )
                Action(
                    title = stringResource(R.string.settings_category_appearance),
                    icon = LucideIcons.SwatchBook, tone = PreferenceIconTone.Appearance,
                    summary = "主题色、界面风格与玻璃效果",
                    onClick = { navigator.navigate(SettingsAppearanceDestination()) },
                )
            }
        }
        item(key = "edit") {
            SectionTitle(text = "搜索与编辑")
            Group {
                Action(
                    title = stringResource(R.string.settings_category_search),
                    icon = LucideIcons.Search, tone = PreferenceIconTone.Tools,
                    summary = "来源优先级、插件与搜索结果",
                    onClick = { navigator.navigate(SettingsSearchDestination()) },
                )
                Action(
                    title = stringResource(R.string.settings_category_editing),
                    icon = LucideIcons.Tags, tone = PreferenceIconTone.Lyrics,
                    summary = "标签字段、歌词内容与回放增益",
                    onClick = { navigator.navigate(SettingsEditingDestination()) },
                )
                Action(
                    title = stringResource(R.string.settings_category_network),
                    icon = LucideIcons.Globe, tone = PreferenceIconTone.Tools,
                    summary = "网络连接与请求设置",
                    onClick = { navigator.navigate(SettingsNetworkDestination()) },
                )
            }
        }
        item(key = "storage") {
            SectionTitle(text = "任务与存储")
            Group {
                Action(
                    icon = LucideIcons.ClipboardList, tone = PreferenceIconTone.Library,
                    title = stringResource(R.string.batch_task_list_title),
                    summary = "进度、记录和处理结果",
                    onClick = { navigator.navigate(BatchTaskListDestination()) }
                )
                Action(
                    title = stringResource(R.string.settings_category_data),
                    icon = LucideIcons.Database, tone = PreferenceIconTone.Pink,
                    onClick = { navigator.navigate(SettingsDataDestination()) },
                )
            }
        }
        item(key = "help") {
            SectionTitle(text = "帮助与诊断")
            Group {
                Action(
                    title = stringResource(R.string.settings_category_diagnostics),
                    icon = LucideIcons.LifeBuoy, tone = PreferenceIconTone.Appearance,
                    onClick = { navigator.navigate(SettingsDiagnosticsDestination()) },
                )
                Action(
                    title = stringResource(R.string.user_guide),
                    icon = LucideIcons.NotebookPen, tone = PreferenceIconTone.Library,
                    onClick = { uriHandler.openUri("https://replica0110.github.io/Lyrico/guide/") },
                )
                Action(
                    title = stringResource(R.string.about_title),
                    icon = LucideIcons.Info, tone = PreferenceIconTone.Tools,
                    onClick = { navigator.navigate(AboutDestination()) },
                )
            }
        }
    }
}
