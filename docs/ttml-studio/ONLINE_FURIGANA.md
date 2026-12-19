# TTML Studio 读音策略（用户反馈更新）

2026-12-19 的用户反馈明确调整了读音策略：希望一键给歌词中所有汉字填上假名，允许结果不准确、之后在 Studio 逐项修改；并优先联网获取 UtaTen 的注音。

## 顺序

1. **已有 Ruby**：保留/规范化为扁平 `base + text`，人工覆盖优先。
2. **UtaTen 联网注音**：Studio 打开时按当前歌曲的歌手、歌名请求
   `https://utaten.com/lyric/{artist}/{title}/`（跟随站点重定向），解析 `lyricBody` 内
   `span.ruby > span.rb + span.rt` 的 surface/reading，作为本次转换的最长匹配词条。
   - 请求只使用公开 HTML 页面，无登录、无验证码绕过、无隐藏接口。
   - 页面结构/访问策略可能变化；未成功时显示具体错误并允许“重新联网获取假名”。
   - 结果来自 UtaTen，不是本项目自行验证的演唱读音；本地歌词与网页版本可能不一致。
3. **本地词条**：未命中联网词条时使用已有的保守离线词/活用形表。
4. **自动兜底（默认开启）**：仍未命中的每个含汉字 timed span 会得到可编辑的假名。
   单个汉字使用 KANJIDIC2 的常用音读（无音读时取训读），保留片段中的原有假名；
   意外未收录的码位用 `か` 占位。**这不是整词读音，可能明显错误**，报告会标记
   `RUBY_BEST_EFFORT_GUESSES` 提醒校对。

曲名、歌手、作词作曲编曲等不演唱的 metadata/署名继续由原有过滤规则跳过，不加 Ruby。

## 质量报告语义

- 所有已被词条、联网或兜底填充的含汉字片段都会生成 Ruby，所以默认模式 `unresolvedCount` 通常为 0；
  这表示“有可编辑假名”，**不表示读音正确或经过验证**。
- `guessedCount > 0` 时报告是 `REVIEW`（可导出，允许人工修改），不会阻止导出。
- 保留内部严格模式 `TtmlStudioRequest(bestEffortReadings=false)`，未命中仍为待确认，供测试/未来偏好设置使用。
- 手动输入必须是平假名/片假名/长音 `ー`；非法输入仍标记并保留原字符，不写损坏的 Ruby。

## 已核对数据来源/许可

- UtaTen 页面：<https://utaten.com/>（歌词内容归原权利人/站点；应用只请求用户歌曲对应页面用于读音参考，不内置歌词库、不绕过访问限制）。
- KANJIDIC2：EDRDG，<https://www.edrdg.org/kanjidic/kanjidic2.xml.gz>；许可为 Creative Commons Attribution-ShareAlike 4.0，原文见 `LICENSES/KANJIDIC2-EDRDG-licence.html`。本项目只保留约 3000 个常用字的单字读音派生表，文件头保留 SPDX 与来源；派生表同样按 CC-BY-SA-4.0 提供。
- 联网失败/空页面不会编造“联网成功”；兜底来源始终在 UI/报告中单独说明。
