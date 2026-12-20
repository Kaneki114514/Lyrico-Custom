package com.lonx.lyrico.ui.screens.ttmlstudio

import android.app.Application
import com.lonx.lyrico.domain.ttmlstudio.JapaneseReadingEntry
import com.lonx.lyrico.domain.ttmlstudio.UtaTenLookup
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Robolectric-backed Compose smoke test. It does not replace a device launch, but it executes
 * the real dialog, asynchronous engine load, rendered state and Apply callback.
 */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [35], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TtmlStudioDialogSmokeTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun dialogLoadsResultDisplaysReviewReportAndAppliesOnlyThroughCallback() {
        var applied: String? = null
        var dismissed = false
        compose.setContent {
            TtmlStudioDialog(
                rawLyrics = "[00:01.00]貴方はどうして",
                title = null,
                artist = null,
                coverBytes = null,
                onDismiss = { dismissed = true },
                onApply = { applied = it },
            )
        }
        compose.waitUntil(timeoutMillis = 30_000) {
            compose.onAllNodes(androidx.compose.ui.test.hasText("应用到歌词草稿"))
                .fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("应用到歌词草稿").assertExists()
        compose.onNodeWithText("配色").performClick()
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("无封面：白色占位（待确认）"))
        compose.onNodeWithText("无封面：白色占位（待确认）").assertExists()
        compose.onNodeWithText("时间精度").assertDoesNotExist()
        compose.waitUntil(timeoutMillis = 30_000) {
            compose.onAllNodes(hasText("应用到歌词草稿") and isEnabled()).fetchSemanticsNodes().size == 1
        }
        compose.onNodeWithText("应用到歌词草稿").assertIsEnabled().performClick()
        compose.waitUntil(timeoutMillis = 30_000) { applied != null }
        compose.runOnIdle {
            assertTrue(dismissed)
            val output = requireNotNull(applied)
            assertFalse(output.contains("tts:color="))
            assertFalse(output.contains("tts:ruby=\"container\""))
            assertFalse(output.contains("<span begin=\""))
        }
    }

    @Test
    fun manualColourInputRejectsInvalidHexThenRegeneratesAndAppliesSpecifiedPalette() {
        var applied: String? = null
        compose.setContent {
            TtmlStudioDialog(
                rawLyrics = "[00:01.00]貴方はどうして",
                title = null,
                artist = null,
                coverBytes = null,
                onDismiss = {},
                onApply = { applied = it },
            )
        }
        compose.waitUntil(timeoutMillis = 30_000) {
            compose.onAllNodes(hasText("应用到歌词草稿")).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("配色").performClick()
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("前景色 #RRGGBB"))
        compose.onAllNodes(hasSetTextAction() and hasText("#FFFFFF"))[0].performTextReplacement("bad")
        compose.onNodeWithText("重新生成并检查").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("颜色必须填写为 #RRGGBB", substring = true).assertExists()
        // Invalid input kept the previous automatic result and did not emit an Apply document.
        assertTrue(applied == null)

        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("前景色 #RRGGBB"))
        compose.onAllNodes(hasSetTextAction() and hasText("bad"))[0].performTextReplacement("#AABBCC")
        compose.onAllNodes(hasSetTextAction() and hasText("#FFFFFF"))[0].performTextReplacement("#DDEEFF")
        compose.onNodeWithText("重新生成并检查").performClick()
        compose.waitUntil(timeoutMillis = 30_000) {
            compose.onAllNodes(hasText("人工指定颜色")).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("重新生成并检查").assertIsEnabled()
        compose.waitUntil(timeoutMillis = 30_000) {
            compose.onAllNodes(hasText("应用到歌词草稿") and isEnabled()).fetchSemanticsNodes().size == 1
        }
        compose.onNodeWithText("应用到歌词草稿").assertIsEnabled().performClick()
        compose.waitUntil(timeoutMillis = 30_000) { applied != null }
        compose.runOnIdle {
            val output = requireNotNull(applied)
            assertTrue(output.contains("tts:color=\"#AABBCC\""))
            assertTrue(output.contains("tts:color=\"#DDEEFF\""))
        }
    }

    @Test
    fun unresolvedReadingCanBeEnteredInUiRegeneratedAndAppliedAsFlatRuby() {
        val ttml = """
            <?xml version="1.0" encoding="utf-8"?>
            <tt xmlns="http://www.w3.org/ns/ttml" xmlns:itunes="http://music.apple.com/lyric-ttml-internal">
              <head><metadata><iTunesMetadata xmlns="http://music.apple.com/lyric-ttml-internal" /></metadata></head>
              <body><div><p begin="00:00:01.000" end="00:00:02.000" itunes:key="L1">
                <span begin="00:00:01.000" end="00:00:01.500">眩</span><span begin="00:00:01.500" end="00:00:02.000">しい</span>
              </p></div></body>
            </tt>
        """.trimIndent()
        var applied: String? = null
        compose.setContent {
            TtmlStudioDialog(
                rawLyrics = ttml,
                title = null,
                artist = null,
                coverBytes = null,
                onDismiss = {},
                onApply = { applied = it },
            )
        }
        compose.waitUntil(timeoutMillis = 30_000) {
            compose.onAllNodes(hasText("应用到歌词草稿")).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("假名").performClick()
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("展开全部"))
        compose.onNodeWithText("展开全部").performClick()
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("L1  眩"))
        compose.onNodeWithText("L1  眩").assertExists()
        compose.onNodeWithText("未能定位可靠读音，请核对来源或手动填写").assertExists()

        // After scrolling, the reading editor is the last editable field visible in the lazy list.
        val editableFields = compose.onAllNodes(hasSetTextAction()).fetchSemanticsNodes()
        assertTrue(editableFields.isNotEmpty())
        compose.onAllNodes(hasSetTextAction())[editableFields.lastIndex].performTextReplacement("まぶ")
        compose.onNodeWithText("重新生成并检查").performClick()
        compose.waitUntil(timeoutMillis = 30_000) {
            compose.onAllNodes(hasText("人工指定"))
                .fetchSemanticsNodes().isNotEmpty()
        }
        compose.waitUntil(timeoutMillis = 30_000) {
            compose.onAllNodes(hasText("应用到歌词草稿") and isEnabled()).fetchSemanticsNodes().size == 1
        }
        compose.onNodeWithText("应用到歌词草稿").assertIsEnabled().performClick()
        compose.waitUntil(timeoutMillis = 30_000) { applied != null }
        compose.runOnIdle {
            val output = requireNotNull(applied)
            assertTrue(output.contains("tts:ruby=\"container\""))
            assertTrue(output.contains(">眩</span>"))
            assertTrue(output.contains(">まぶ</span>"))
            assertTrue(output.contains("style=\"amllFurigana\""))
        }
    }

    @Test
    fun editedReadingTakesEffectWhenApplyingDirectlyWithoutPressingRegenerate() {
        val ttml = """
            <?xml version="1.0" encoding="utf-8"?>
            <tt xmlns="http://www.w3.org/ns/ttml" xmlns:itunes="http://music.apple.com/lyric-ttml-internal">
              <head><metadata><iTunesMetadata xmlns="http://music.apple.com/lyric-ttml-internal" /></metadata></head>
              <body><div><p begin="00:00:01.000" end="00:00:02.000" itunes:key="L1">
                <span begin="00:00:01.000" end="00:00:01.500">眩</span><span begin="00:00:01.500" end="00:00:02.000">しい</span>
              </p></div></body>
            </tt>
        """.trimIndent()
        var applied: String? = null
        var dismissed = false
        compose.setContent {
            TtmlStudioDialog(
                rawLyrics = ttml,
                title = null,
                artist = null,
                coverBytes = null,
                onDismiss = { dismissed = true },
                onApply = { applied = it },
            )
        }
        compose.waitUntil(timeoutMillis = 30_000) {
            compose.onAllNodes(hasText("应用到歌词草稿")).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("假名").performClick()
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("展开全部"))
        compose.onNodeWithText("展开全部").performClick()
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("L1  眩"))
        compose.onNodeWithText("未能定位可靠读音，请核对来源或手动填写").assertExists()
        val editableFields = compose.onAllNodes(hasSetTextAction()).fetchSemanticsNodes()
        assertTrue(editableFields.isNotEmpty())
        compose.onAllNodes(hasSetTextAction())[editableFields.lastIndex].performTextReplacement("まぶ")

        // Deliberately do NOT press "重新生成并检查": pressing Apply must include the new draft itself.
        compose.waitUntil(timeoutMillis = 30_000) {
            compose.onAllNodes(hasText("应用到歌词草稿") and isEnabled()).fetchSemanticsNodes().size == 1
        }
        compose.onNodeWithText("应用到歌词草稿").assertIsEnabled().performClick()
        compose.waitUntil(timeoutMillis = 30_000) { applied != null }
        compose.runOnIdle {
            assertTrue(dismissed)
            val output = requireNotNull(applied)
            assertTrue(output.contains(">眩</span>"))
            assertTrue(output.contains(">まぶ</span>"))
            assertTrue(output.contains("style=\"amllFurigana\""))
        }
    }

    @Test fun oneTapEnglishDoesNotRequireOpeningOtherTabs() {
        var applied: String? = null
        compose.setContent {
            TtmlStudioDialog(rawLyrics = "[00:01.00]Walk with me 2", title = "Walk", artist = "Test",
                coverBytes = null, onDismiss = {}, onApply = { applied = it })
        }
        compose.waitUntil(30000) { compose.onAllNodes(hasText("一键编辑 TTML")).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("一键编辑 TTML").performClick()
        compose.waitUntil(30000) { compose.onAllNodes(hasText("没有可用封面，保留原配色")).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("假名").assertDoesNotExist()
        assertTrue(applied == null)
        compose.waitUntil(timeoutMillis = 30_000) {
            compose.onAllNodes(hasText("应用到歌词草稿") and isEnabled()).fetchSemanticsNodes().size == 1
        }
        compose.onNodeWithText("应用到歌词草稿").assertIsEnabled().performClick()
        compose.waitUntil(30000) { applied != null }
        assertFalse(requireNotNull(applied).contains("tts:ruby="))
    }

    @Test fun oneTapCombinesCoverAndReadingWithoutSavingOrAnnotatingHeader() {
        val raw = """<tt xmlns="http://www.w3.org/ns/ttml" xmlns:tts="http://www.w3.org/ns/ttml#styling">
            <body><div><p begin="0s" end="1s"><span tts:ruby="container"><span tts:ruby="base" begin="0s" end="1s">翼</span><span tts:ruby="text">つばさ</span></span> (羽翼) - 多田葵 (ただ あおい)</p>
            <p begin="1s" end="3s"><span begin="1s" end="2s">何処</span><span begin="2s" end="3s">へ</span></p></div></body></tt>"""
        val image = android.graphics.Bitmap.createBitmap(48, 48, android.graphics.Bitmap.Config.ARGB_8888)
        image.eraseColor(0xffbb3355.toInt())
        val bytes = java.io.ByteArrayOutputStream().also {
            image.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)
        }.toByteArray()
        var applied: String? = null
        var searched = emptyList<String>()
        compose.setContent {
            TtmlStudioDialog(rawLyrics = raw, title = "翼", artist = null, coverBytes = bytes,
                onDismiss = {}, lookupOverride = { lines ->
                    searched = lines
                    UtaTenLookup(listOf(JapaneseReadingEntry("何処", "どこ")), matchedPercent = 100)
                }, onApply = { applied = it })
        }
        compose.waitUntil(30000) { compose.onAllNodes(hasText("一键编辑 TTML")).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("一键编辑 TTML").performClick()
        compose.waitUntil(30000) { compose.onAllNodes(hasText("来源 100% ›")).fetchSemanticsNodes().isNotEmpty() }
        assertTrue(searched == listOf("何処へ"))
        assertTrue(applied == null)
        compose.waitUntil(timeoutMillis = 30_000) {
            compose.onAllNodes(hasText("应用到歌词草稿") and isEnabled()).fetchSemanticsNodes().size == 1
        }
        compose.onNodeWithText("应用到歌词草稿").assertIsEnabled().performClick()
        compose.waitUntil(30000) { applied != null }
        val xml = requireNotNull(applied)
        assertTrue(xml.contains("tts:color="))
        assertTrue(xml.contains(">どこ</span>"))
        assertTrue(xml.contains(">翼</span>"))
        assertFalse(xml.contains("つばさ"))
    }
}
