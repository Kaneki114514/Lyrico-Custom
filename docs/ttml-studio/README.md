# Lyrico Custom · TTML Studio

TTML Studio 是 Lyrico 歌词编辑页里的本地离线工作区。入口位于：**编辑歌曲 → 歌词 → 一键转换为我的 TTML 样式（TTML Studio）**。

## 已实现并有自动化测试的功能

1. **格式识别与入口**
   - 复用 `LyricsParser.detectFormat` 识别普通 LRC、增强/逐字 LRC 与 TTML。
   - 原生 TTML 直接在安全 DOM 上做最小改动，不经过 `TtmlParser → Writer` 重建。
   - 其他已支持格式先调用现有 `LyricsFormatConverter` 生成基准 TTML，再进入同一 DOM 阶段。
2. **内容与时间轴保护**
   - 独立 `TtmlStudioValidator.sourceProtection` 对照编辑前后的行、可见文字、逐字 `begin/end`、逐字单元顺序、译文 `for/begin/end/文本` 与 metadata。
   - 行数与原文不改，原始计时段不删除、不合并、不重排；校验失败会阻止导出。
   - 普通 LRC 只有逐行时间，显示为 `LINE_LEVEL` 警告，不创建逐字 span、不伪造时间。
3. **扁平 Ruby**
   - `tts:ruby="container"` 只直接包含 `base` 与 `text` 两个 span，没有 `textContainer` 或额外 wrapper。
   - `base` 保留原字符与原始 `begin/end`；`text` 没有时间、引用 `amllFurigana`，并且只有文本。
   - 旧式 `textContainer`/带时间注音会在 DOM 中扁平化，同时把时间归回 `base`。
4. **所有显示文本显式着色**
   - 每个 `p`、每个正文 `span`（含 Ruby base/text、背景/内联翻译等）直接写 `tts:color`。
   - 每条 translation/transliteration 的 `<text>` 节点直接写 `tts:color`；不依赖只给父级或未引用样式。
   - 普通/标题/署名/Ruby base/译文使用前景色；Ruby text 使用辉光色。校验器逐节点核对，漏一个都会 `FAIL/阻止导出`。
5. **AMLL Oklab 封面取色**
   - `AmllCoverColor` 按固定提交的 24 色相族加权、隔离低饱和/过暗/过亮像素、带彩度权重聚合，再生成可读前景与更鲜明的辉光。
   - 有封面就重新计算；可手动填写 `#RRGGBB`；可点“按封面重算”恢复。无封面使用白色占位并显示待确认，不冒充主题色。
   - 只实现封面模式，不读取播放器背景、不声称完整 `ImmersiveInk`。对比度仅针对静态示意底色，真实背景需后续采样/实测。
6. **日语注音**
   - 识别含假名的日语演唱行；跳过曲名、歌手与作词作曲编曲等署名。
   - 离线种子词典按完整词/活用形匹配，支持词内读音分配到多个原始 timed span（如 `木陰 → こ/かげ`、`名前 → な/まえ`、`出会う → で/あ/う`）。
   - 多音字不会靠单个汉字的默认音读猜测；词典未覆盖或用户输入不是假名时标记人工校对，不生成 Ruby。
   - UI 可展开全部读音逐项修改，重新生成后再次校验。
7. **报告、预览与导出**
   - 报告分三类：`PASS 通过`、`REVIEW 人工校对/警告`、`FAIL 阻止导出`。
   - 预览用计算出的前景/辉光/与静态深底展示歌词、Ruby 对照、翻译与真实颜色；这不是播放器截图。
   - “导出 .ttml”通过系统文档选择器另存 UTF-8 文件；“应用到歌词草稿”只改编辑内存草稿，仍须用户使用 Lyrico 原有保存/导出流程才会写入原始音频，不静默覆盖。

## 已知限制（必须如实告知）

- **离线词典是保守种子，不是完整日语形态分析器。** 当前覆盖本项目的回归样本与常见词/活用形；任何未覆盖词会显示“待人工确认”，绝不猜测。要获得通用歌词接近完整的自动注音，仍需接入经许可的日语词典/形态分析器并做实际演唱校对；当前未接在线读音服务。
- **未实测目标播放器/设备。** APK 构建成功、JVM 单测或 XML 可解析均不等于 Salt Player 导入或 Android 设备上已兼容；报告恒定保留 `PLAYER_IMPORT_NOT_TESTED`，需真机安装启动并实际导入。
- **普通 LRC 只有行时间时不自动生成 Ruby。** 原因是没有足够细的原始 timed span，不能跨段或伪造时间分配；可用带逐字时间的来源再转换。
- **静态对比度不是实机背景采样。** `#242128` 是预览的估算深色底；播放器实际背景变化时需重新测量。
- 颜色模块与许可证说明见 [LICENSE_NOTES.md](./LICENSE_NOTES.md)。

## 代码地图

| 文件 | 职责 |
| --- | --- |
| `domain/ttmlstudio/TtmlStudioModels.kt` | 领域数据、颜色/报告/预览模型 |
| `domain/ttmlstudio/AmllCoverColor.kt` | AMLL 封面颜色行为（AGPL-3.0-only，见许可说明） |
| `domain/ttmlstudio/JapaneseRuby.kt` | 文字脚本判定、离线词条、长词匹配与读音对齐 |
| `domain/ttmlstudio/TtmlDomEditor.kt` | DOM 最小编辑、扁平 Ruby、显式着色 |
| `domain/ttmlstudio/TtmlStudioValidator.kt` | 独立原始内容保护、Ruby/颜色覆盖检查 |
| `domain/ttmlstudio/TtmlStudioEngine.kt` | 格式识别→转换→DOM→校验编排 |
| `ui/screens/ttmlstudio/TtmlStudioDialog.kt` | 可滚动预览、颜色/读音校对、报告、SAF 导出 |
| `ui/screens/ttmlstudio/TtmlStudioCoverDecoder.kt` | Android Bitmap → 纯 JVM `CoverImage` 边界 |
| `ui/screens/edit/LyricsActionSheet.kt` / `EditMetadataScreen.kt` | 仅增加一个入口与草稿回填接线，保留原版歌词功能 |
| `test/.../ttmlstudio/*Test.kt` | 取色、Ruby、保护、显式颜色、手动校对、LRC 精度等单测 |

## 本地构建环境

项目原 Gradle/AGP/NDK 版本未升级。本次验证使用的工作机工具链放在 Harness workspace 的 `toolchains/`（不属于 Git 仓库）：

- Temurin JDK 21.0.13.1+2
- Android SDK Platform 37.2、Build-Tools 37.0.0、Platform-Tools 37.0.3
- NDK 29.0.14206865、CMake 4.1.2
- GNU Make 4.4.1（FFmpeg 原生构建）

构建命令与原 README 一致：`.\gradlew.bat :lyrico-app:assembleDebug`。本机环境变量与未跟踪的 `local.properties` 已配置，原始源码未升级依赖版本。
