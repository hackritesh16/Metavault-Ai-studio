package com.example

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.example.data.files.FileBrowserRepository
import com.example.data.files.PermissionCoordinator
import com.example.domain.model.CompressionConfig
import com.example.domain.model.CompressionPreset
import com.example.domain.model.ImageOutputFormat
import com.example.domain.model.ResolutionLimit
import com.example.engine.compression.CompressionEngine
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.FileOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class CompressionAndBatchTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var context: Context
    private lateinit var compressionEngine: CompressionEngine
    private lateinit var browserRepo: FileBrowserRepository

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        PDFBoxResourceLoader.init(context)
        compressionEngine = CompressionEngine()
        browserRepo = FileBrowserRepository(context)
    }

    @Test
    fun `image compression resizes converts format and reduces size`() = runTest {
        val srcPng = tempFolder.newFile("large_art.png")
        val bmp = Bitmap.createBitmap(1200, 900, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val paint = Paint()
        for (i in 0 until 40) {
            paint.color = Color.rgb((i * 19) % 255, (i * 37) % 255, (i * 73) % 255)
            canvas.drawCircle((i * 29f) % 1200f, (i * 23f) % 900f, 60f, paint)
        }
        FileOutputStream(srcPng).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bmp.recycle()

        var progressCalls = 0
        val out = compressionEngine.compress(
            inputFile = srcPng,
            tempOutputFactory = { ext -> tempFolder.newFile("out_resized.$ext") },
            inputExtension = "png",
            config = CompressionConfig.Image(
                preset = CompressionPreset.BALANCED,
                outputFormat = ImageOutputFormat.JPEG,
                resolutionLimit = ResolutionLimit.COMPACT_800
            )
        ) { _, _, _ -> progressCalls++ }

        assertEquals("jpg", out.outputExtension)
        assertTrue("Output file must exist and be non-empty", out.outputFile.exists() && out.outputFile.length() > 0L)
        assertTrue("Progress callbacks should fire", progressCalls > 0)
        assertTrue("Resized JPEG should be smaller than raw PNG", out.outputFile.length() < srcPng.length())
    }

    @Test
    fun `pdf optimization preserves all pages safely`() = runTest {
        val srcPdf = tempFolder.newFile("uncompressed.pdf")
        PDDocument().use { doc ->
            repeat(3) {
                val page = PDPage()
                doc.addPage(page)
                PDPageContentStream(doc, page).use { cs ->
                    cs.addRect(10f, 10f, 200f, 100f)
                    cs.stroke()
                }
            }
            doc.save(srcPdf)
        }

        val out = compressionEngine.compress(
            inputFile = srcPdf,
            tempOutputFactory = { ext -> tempFolder.newFile("opt.$ext") },
            inputExtension = "pdf",
            config = CompressionConfig.Pdf(recompressStreams = true, optimizeEmbeddedImages = false)
        ) { _, _, _ -> }

        assertEquals("pdf", out.outputExtension)
        assertTrue(out.outputFile.exists() && out.outputFile.length() > 0L)
        val pagesAfter = PDDocument.load(out.outputFile).use { it.numberOfPages }
        assertEquals(3, pagesAfter)
    }

    @Test
    fun `temp file staging and cleanup deletes temporary files cleanly`() = runTest {
        val sample = tempFolder.newFile("source.txt").apply { writeText("MetaVault temporary test payload") }
        val staged = browserRepo.stageToTempFile(Uri.fromFile(sample), "txt")
        assertTrue(staged.exists())
        assertTrue(staged.length() > 0L)

        val freed = browserRepo.clearTempFiles()
        assertTrue("Clearing temp files must free bytes", freed >= sample.length())
        assertTrue("Staged temp file should be deleted", !staged.exists())
    }

    @Test
    fun `permission coordinator reports zero-permission SAF and Photo Picker availability`() {
        val coordinator = PermissionCoordinator(context)
        val summary = coordinator.getSummary()
        assertTrue(summary.photoPickerAvailable)
        assertTrue(summary.safAvailable)
    }
}
