# Lyrico Custom V41

个人分支 `custom/v1.8.0` 基于 V40 `ca7ea85e`。上游 1.8.0 `20aa4fdb` 已移植。保留三栏、封面莫奈取色、双引擎、嵌入轨管理及批处理工作流。以下路径相对 `lyrico-app/src/main/java/com/lonx/lyrico/`。

## 按症状定位

- 编辑页弹层透底或重影。封面和歌词选项走 EditorSheet，搜索走 ActionBottomSheet。Android 13 起 Miuix 玻璃层会采样页面背景，编辑页在 `ui/screens/edit/AlbumEditorTheme.kt` 指定原生窗口。看 `ui/components/sheet/BottomSheet{Miuix,Salt}.kt`、`ui/components/dialog/DialogMiuix.kt`。窗口负责遮罩、圆角、动画和触摸，面板使用不透明主题色。
- 编辑页入口。看 `ui/screens/edit/EditMetadata{Screen,Presentation}.kt`。数据栏搜索标签或封面，歌词栏和三点菜单共用搜索歌词。加号保留 TTML 编辑、播放和设置。源码需主动切换，预览失败不自动显示 XML。
- 搜索缺失或乱序。看 `ui/screens/edit/FusionSearch.kt`、`domain/ttmlstudio/FusionCandidates.kt` 和 `plugin/source/Storefront.kt`。交互查询与显示排序分离，专辑不硬筛，跨来源按匹配档次和精度排序，同分保留来源顺序。模糊结果不作为自动采用依据。
- 歌词类型。看 `plugin/source/{ScriptSearchSource,PluginJsonParser}.kt`、`domain/ttmlstudio/{FusionSession,LyricTiming}.kt`。Apple 可见版本延迟检查，最多两个并发，复用预览缓存。API 4–5 正常空数组与解析失败分开处理。插件内部若把网络错误自行转为空数组，宿主无法进一步区分。
- 假名。看 `ui/screens/ttmlstudio/{TtmlStudioDialog,EditorSession}.kt`、`ui/components/input/QueryField.kt`。歌名下点「假名搜索」，在线或网址先核对覆盖率和读音，再应用。离线词典和只校对未匹配也在此处。右上确认回歌词草稿，保存才写文件。命中率看 `domain/ttmlstudio/{UtaTenFurigana,SongPageReadings}.kt`，数字、斜线与逐字时间看同目录 ReadingGroups、TtmlDomEditor 和 TtmlStudioValidator。

## 验证边界

JDK 21、SDK 37.2、NDK r29、CMake 4.1.2，递归子模块，ARM64 debug，`com.lonx.lyrico`，`1.8.0-V41` / 684。定向 JVM V41Test 6 项和 FusionSessionTest 4 项通过。仅使用合成数据。无可用真机或加速模拟器，未验证实际遮罩、双主题缩放、键盘、返回与滚动、覆盖安装、真实插件或网页命中。下一轮按用户真机反馈继续，提交带 `[skip ci]`，签名材料不得入库。
