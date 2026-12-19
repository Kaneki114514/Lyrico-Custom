package com.lonx.lyrico.domain.ttmlstudio

import android.app.Application
import android.net.Uri
import com.lonx.lyrico.ui.screens.ttmlstudio.writeTtmlToUri
import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [35], application = Application::class)
class TtmlStudioFileExportTest {
    @Test
    fun writesExactUtf8BytesToChosenDocumentAndNeverTouchesExistingSource() {
        val directory = Files.createTempDirectory("lyrico-ttml-export-test").toFile()
        try {
            val source = File(directory, "original.ttml").apply {
                writeText("<tt>用户原始 TTML 绝不能改动</tt>", Charsets.UTF_8)
            }
            val sourceBytes = source.readBytes()
            val target = File(directory, "studio-export.ttml")
            val output = "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n" +
                "<tt xmlns=\"http://www.w3.org/ns/ttml\"><p>アルジャーノン — まぶ</p></tt>\n"

            val written = writeTtmlToUri(RuntimeEnvironment.getApplication(), Uri.fromFile(target), output)

            assertEquals(output.toByteArray(Charsets.UTF_8).size, written)
            assertTrue(target.isFile)
            assertArrayEquals(output.toByteArray(Charsets.UTF_8), target.readBytes())
            // No BOM was inserted; the exported file starts directly with the XML declaration.
            assertEquals('<'.code.toByte(), target.readBytes().first())
            assertArrayEquals(sourceBytes, source.readBytes())
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test(expected = java.io.IOException::class)
    fun missingDestinationParentFailsLoudlyRatherThanReportingSuccess() {
        val directory = Files.createTempDirectory("lyrico-ttml-export-missing").toFile()
        try {
            val target = File(File(directory, "does-not-exist"), "export.ttml")
            writeTtmlToUri(RuntimeEnvironment.getApplication(), Uri.fromFile(target), "<tt/>")
        } finally {
            directory.deleteRecursively()
        }
    }
}
