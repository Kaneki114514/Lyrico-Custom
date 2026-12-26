# Lyrico Custom V39

为约两千首本地歌曲保留逐字时间、双语与假名校对，并消除 V38 歌词右栏和搜索双层面板。分支 `custom/v1.8.0`，上游 Replica0110/Lyrico `v1.8.0` = `20aa4fdb9017b1f67105c09d0bcfacaec22d4c92`。个人仓库没有该提交对象，故以共祖重建同树快照 `2d3e37484a049443a08771581ad05221ec77cbad`，树 `a41062a599a13cf111a7685ba0f3f7bb863fdd26`。旧分支 `fix/ttml-utaten-auto-search-per-kanji` 的 V38 为 `4ea250dffd5474d1d38408608bed8ae7ef977ec0`，保持不动。

## 下一轮按反馈定位

- 单曲编辑 → 歌词。查看 `ui/screens/edit/EditMetadata{Screen,Presentation,ViewModel}.kt`、`StudioPreview.kt` 和 `StyledDraftLine.kt`。原生列表全宽预览，点行校对，字段按钮切换源码、内嵌轨和 TTML。内嵌轨单独保存，批量备份可载回草稿。保留上游撤销、回放增益、长按封面、双主题和滚动栏。
- 搜索菜单 → 合并搜索（标签或歌词）。`FusionSearch.kt` 复用 ActionBottomSheet、SourcePillTabRow，`domain/ttmlstudio/Fusion*` 负责原译独立选择、Apple 原轴、QQ 译文和署名、校对与输出。CatalogDetails 按缺项补查。设置 → 在线搜索可调顺序，插件管理新增订阅预填官方地址，仍须确认安装。插件沿用 Host API 5，日区配置仅作用于请求。
- `ui/screens/ttmlstudio/{TtmlStudioDialog,EditorSession}.kt` 和 `domain/ttmlstudio/{TtmlDomEditor,UtaTenFurigana,JapaneseRubyPerKanjiResolver,AmllCoverColor}.kt` 管理读音、合拆、离线补全、封面色、手动色与导出。应用修改草稿，保存才写歌曲。
- 多选 → 歌词转换，见 `ui/screens/batch/BatchLyricsFormat*`、`worker/processor/{LyricsFormatProcessor,BatchStudio,StudioCheckpoint}.kt`。逐首搜索合并、标注、配色、备份和回读，任务详情暂停、续作和按原因重试。普通批量与索引沿用上游。

## 构建与验证

`com.lonx.lyrico`，`1.8.0-V39`，code 682（上游首父计数 681）。JDK 21、SDK 37.2、NDK r29、CMake 4.1.2，递归子模块。assembleDebug 成功，ARM64、ARM32 以原 V25 证书本地重签，已核对 v3、包名、版本、ABI 和 16 KB ZIP 对齐。15 个 JVM 定向测试及合成 SYLT/USLT、文本对齐检查通过。未跑全回归、实际歌曲或真机。小米 14 Pro 待确认覆盖安装、亮暗主题与双引擎键盘/返回/滑动、在线命中、播放器和大库续作。

只在开发分支提交，消息含 `[skip ci]`。保持上游署名、第三方许可及对应源码。禁止提交证书、密码、附件和日志。优先沿用原生组件与插件，保护原始时间轴和用户改动。下一轮按真机反馈定位，避免重复全量构建。
