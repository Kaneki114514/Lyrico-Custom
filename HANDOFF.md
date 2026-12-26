# Lyrico Custom V38

基线为开发分支 `fix/ttml-utaten-auto-search-per-kanji` 的 V37，提交 `34672a80542e52cd8b191f0d3e3c35da5ff6e1b6`。项目面向约两千首本地歌曲，减少反复搜索、编辑和核对，保护原始时间轴和元数据。

## 本轮入口

- `lyrico-app/build.gradle.kts` 设置 V38，包名 `com.lonx.lyrico`，versionCode 38。
- `ui/screens/edit/FusionSearch.kt` 负责按来源增量展示、独立选择、专辑过滤、恢复输入、元数据最终计数、Apple 类型与封面预览。设置 → 搜索 → 默认搜索来源复用 FusionOrder。原专辑名仅参与排序，改成其他非空名称时按包含过滤。
- `domain/ttmlstudio/FusionCandidates.kt` 给日区补搜留出时间，QQ 无高分候选时也查已有备用源。
- `ui/components/Workbench.kt`、`ui/screens/edit/{EditorPages,EditMetadataScreen,StyledDraftLine}.kt` 和 `ui/screens/album/AlbumDetailScreen.kt` 处理滚动标题、玻璃层、歌词避让和菜单。保留横滑、加号／TTML／搜索顺序及点行编辑。

## 验收与下一轮

本地 assembleDebug 和 git diff --check 通过。两种 ABI 的 APK 已分别核对包名、架构、V25 证书、v3 签名及 16 KB ZIP 对齐。版本名 1.7.0-V38-34672a8 的后缀是构建时基线。未做全量回归或设备启动。小米 14 Pro 请优先验证 V37 覆盖安装、快速改词取消、原译切换及取消选中、跨区日文与 QQ、滚动虚化和弹窗。设备效果和网络命中率待反馈。先查上述对应入口。

## 固定规则

只在开发分支提交，消息含 `[skip ci]`，单独 `[apk-only]` 仍会构建。递归初始化子模块，JDK 21、SDK 37.2、NDK r29、CMake 4.1.2。仅本地使用 V25 私人证书签名并核验，不提交签名材料。保留 Apple 原文逐字轴和 QQ 全文翻译对齐，不混入罗马音。假名优先 UtaTen，保护 TTML 字段、AMLL Oklab 手动状态及内嵌歌词管理。

