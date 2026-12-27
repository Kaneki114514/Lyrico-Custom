# Lyrico Custom V40

个人分支 `custom/v1.8.0` 从 V39 `c940250f` 继续。上游 Replica0110/Lyrico v1.8.0 的 `20aa4fdb` 与本仓库 `2d3e3748` 同树，迁移已完成。旧分支未改。以下路径相对 `lyrico-app/src/main/java/com/lonx/lyrico/`。

## 按真机反馈定位

- 单曲编辑 → 数据 / 歌词 / 回放增益。看 `ui/screens/edit/EditMetadata{Screen,Presentation,Miuix,Salt}.kt`、`EditorPages.kt`、`AlbumEditorTheme.kt`。三栏独立滚动，封面取色和原生页框共用，搜索随当前栏目变化。嵌入轨管理沿用 V39。
- 歌词 → 合并搜索。看同目录 `FusionSearch.kt`。原译选择在开关下方展开，来源条左右保留取消与应用。保留独立版本、源顺序、增量结果和对齐校对。
- 歌词 → 点行或 TTML 编辑。看 `ui/screens/ttmlstudio/{TtmlStudioDialog,EditorSession}.kt`、`ui/screens/edit/StyledDraftLine.kt`。全宽预览，右下菜单打开一键编辑、配色、假名搜索、手工输入、导出。配色确认生效，应用回草稿，保存才写歌曲。
- `domain/ttmlstudio/` 中，`UtaTenFurigana.kt`、`SongPageReadings.kt` 处理歌名异写、歌手和歌词覆盖率、行序。指定网页须确认，零匹配返回重选。自动搜索先在线，未命中才回退。`ReadingGroups.kt`、`TtmlDomEditor.kt`、`TtmlStudioValidator.kt` 保留合读 base 内各时间片，支持连续数字、同音斜线和手工合拆。`StudioDraft.kt` 按 Unicode 码点最长公共子序列定位增删，插入时细分相邻时间段，可查看估时。复杂声部跨层合读需分段校对。

## 性能与验证

对照上游，V39 打开数据页就启动整首预览解析。V40 延迟到首次进入歌词栏，复用列表状态和颜色计算，逐行懒加载。搜索改为后台一次评分和校对筛选，跳过已明确不符页面的 WebView 重试，手工覆盖与网络结果合并为一次转换。封面复用后台采样缓存。未触发整库扫描。

JDK 21、SDK 37.2、NDK r29、CMake 4.1.2，递归子模块，ARM64 assembleDebug，包名 `com.lonx.lyrico`，`1.8.0-V40` / 683。定向 JVM 16 项通过，见 `lyrico-app/src/test/java/com/lonx/lyrico/domain/ttmlstudio/{V40Test,FusionSessionTest,JapaneseRubyPerKanjiResolverTest,StudioRoundTripTest}.kt`。合成 500 行 5000 时间片单次只读预览 66 ms、完整转换含回读 532 ms，用于区分两条路径。未测实际帧率、真实作品或全套回归。

小米 14 Pro 待测覆盖安装、双主题系统栏、键盘和返回、滑动与开关位置、线上命中、撤销与目标播放器的跨时间片 ruby 渲染。仅当前开发分支提交，带 `[skip ci]`，勿提交签名材料。
