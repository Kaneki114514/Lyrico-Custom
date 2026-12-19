package com.lonx.lyrico.ui.screens.ttmlstudio

import android.app.Application
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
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
            compose.onAllNodes(androidx.compose.ui.test.hasText("转换概览"))
                .fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("转换概览").assertExists()
        compose.onNodeWithText("无封面：白色占位（待确认）").assertExists()
        compose.onNodeWithText("时间精度").assertDoesNotExist()
        compose.onNodeWithText("应用到歌词草稿").assertIsEnabled().performClick()
        compose.runOnIdle {
            assertTrue(dismissed)
            val output = requireNotNull(applied)
            assertTrue(output.contains("tts:color=\"#FFFFFF\""))
            assertFalse(output.contains("tts:ruby=\"container\""))
            assertFalse(output.contains("<span begin=\""))
        }
    }
}
