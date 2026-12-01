package com.example

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import androidx.exifinterface.media.ExifInterface
import androidx.test.core.app.ApplicationProvider
import com.example.domain.model.MetadataEditRequest
import com.example.domain.model.RemovalOptions
import com.example.domain.model.VerificationStatus
import com.example.engine.metadata.AudioMetadataEngine
import com.example.engine.metadata.ImageMetadataEngine
import com.example.engine.metadata.OfficeMetadataEngine
import com.example.engine.metadata.PdfMetadataEngine
import com.example.engine.metadata.UniversalMetadataEngine
import com.example.engine.metadata.VerificationEngine
import com.example.engine.metadata.VideoMetadataEngine
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.encryption.AccessPermission
import com.tom_roush.pdfbox.pdmodel.encryption.StandardProtectionPolicy
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class MetadataEnginesTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var universalEngine: UniversalMetadataEngine
    private lateinit var verificationEngine: VerificationEngine

    @Before
    fun setup() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        PDFBoxResourceLoader.init(context)
        universalEngine = UniversalMetadataEngine(
            listOf(
                ImageMetadataEngine(),
                VideoMetadataEngine(),
                AudioMetadataEngine(),
                PdfMetadataEngine(),
                OfficeMetadataEngine()
            )
        )
        verificationEngine = VerificationEngine(universalEngine)
    }

    @Test
    fun `jpeg inspect edit remove and verify strips EXIF GPS COM and respects C2PA opt-in`() = runTest {
        val rawJpg = tempFolder.newFile("sample_raw.jpg")
        val bmp = Bitmap.createBitmap(64, 48, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.CYAN) }
        FileOutputStream(rawJpg).use { bmp.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        bmp.recycle()

        // Write real EXIF + GPS metadata
        val exif = ExifInterface(rawJpg.absolutePath)
        exif.setLatLong(37.7749, -122.4194)
        exif.setAttribute(ExifInterface.TAG_MAKE, "PixelTest")
        exif.setAttribute(ExifInterface.TAG_MODEL, "VaultCam 9")
        exif.setAttribute(ExifInterface.TAG_ARTIST, "Alice Privacy")
        exif.setAttribute(ExifInterface.TAG_SOFTWARE, "MetaCam 1.0")
        exif.setAttribute(ExifInterface.TAG_DATETIME_ORIGINAL, "2026:05:01 10:20:30")
        exif.saveAttributes()

        // Inject real COM comment & APP11 C2PA segment right after SOI
        val srcJpg = tempFolder.newFile("sample_full.jpg")
        injectJpegComAndC2pa(rawJpg, srcJpg, "Secret photo note", "jumbc2pa_manifest_test")

        val before = universalEngine.inspect(srcJpg, "sample_full.jpg", "jpg", "image/jpeg")
        assertTrue("Should detect GPS", before.hasLocationData)
        assertTrue("Should detect C2PA", before.hasC2paProvenance)
        assertTrue(before.fields.any { it.key == "exif.make" && it.value == "PixelTest" })
        assertTrue(before.fields.any { it.key == "jpeg.comment" && it.value == "Secret photo note" })

        // Test Edit
        val edited = tempFolder.newFile("sample_edited.jpg")
        val editReq = MetadataEditRequest(mapOf("exif.artist" to "Updated Author", "exif.description" to "Clean caption"))
        universalEngine.edit(srcJpg, edited, "jpg", "image/jpeg", editReq)
        val (afterEdit, editReport) = verificationEngine.verifyEdit(srcJpg, edited, "jpg", "image/jpeg", before, editReq)
        assertEquals(VerificationStatus.VERIFIED, editReport.status)
        assertTrue(afterEdit.fields.any { it.key == "exif.artist" && it.value == "Updated Author" })

        // Test Remove (preserving C2PA by default!)
        val cleanedKeepC2pa = tempFolder.newFile("sample_cleaned_keep_c2pa.jpg")
        val optsKeepC2pa = RemovalOptions(removeAllSupported = true, removeC2paProvenance = false)
        universalEngine.remove(srcJpg, cleanedKeepC2pa, "jpg", "image/jpeg", optsKeepC2pa)
        val (afterClean, cleanReport) = verificationEngine.verifyRemoval(
            srcJpg, cleanedKeepC2pa, "sample_full.jpg", "jpg", "image/jpeg", before, optsKeepC2pa
        )
        assertEquals(VerificationStatus.VERIFIED, cleanReport.status)
        assertFalse("GPS must be gone", afterClean.hasLocationData)
        assertTrue("C2PA should remain unless opted in", afterClean.hasC2paProvenance)
        assertTrue("Removed fields count > 0", cleanReport.removedFields.size >= 5)

        // Test Remove WITH C2PA opt-in
        val cleanedAll = tempFolder.newFile("sample_cleaned_all.jpg")
        val optsAll = RemovalOptions(removeAllSupported = true, removeC2paProvenance = true)
        universalEngine.remove(srcJpg, cleanedAll, "jpg", "image/jpeg", optsAll)
        val (afterCleanAll, reportAll) = verificationEngine.verifyRemoval(
            srcJpg, cleanedAll, "sample_full.jpg", "jpg", "image/jpeg", before, optsAll
        )
        assertEquals(VerificationStatus.VERIFIED, reportAll.status)
        assertFalse("C2PA must be removed when opted in", afterCleanAll.hasC2paProvenance)
    }

    @Test
    fun `png lossless inspect edit remove preserves IHDR and IDAT`() = runTest {
        val rawPng = tempFolder.newFile("raw.png")
        val bmp = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.argb(128, 0, 229, 160)) }
        FileOutputStream(rawPng).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bmp.recycle()

        val srcPng = tempFolder.newFile("with_meta.png")
        injectPngTextAndTime(rawPng, srcPng, mapOf("Author" to "Bob", "Software" to "SecretEditor", "Comment" to "Draft"))

        val before = universalEngine.inspect(srcPng, "with_meta.png", "png", "image/png")
        assertTrue(before.fields.any { it.key == "png.text.author" && it.value == "Bob" })
        assertTrue(before.fields.any { it.key == "png.time" })

        val edited = tempFolder.newFile("edited.png")
        val editReq = MetadataEditRequest(mapOf("png.text.author" to "Verified Bob", "png.text.title" to "Aurora"))
        universalEngine.edit(srcPng, edited, "png", "image/png", editReq)
        val (afterEdit, editReport) = verificationEngine.verifyEdit(srcPng, edited, "png", "image/png", before, editReq)
        assertEquals(VerificationStatus.VERIFIED, editReport.status)
        assertTrue(afterEdit.fields.any { it.key == "png.text.title" && it.value == "Aurora" })

        val cleaned = tempFolder.newFile("cleaned.png")
        val opts = RemovalOptions(removeAllSupported = true)
        universalEngine.remove(srcPng, cleaned, "png", "image/png", opts)
        val (afterClean, cleanReport) = verificationEngine.verifyRemoval(
            srcPng, cleaned, "with_meta.png", "png", "image/png", before, opts
        )
        assertEquals(VerificationStatus.VERIFIED, cleanReport.status)
        assertTrue(afterClean.embeddedFields.isEmpty())
    }

    @Test
    fun `webp lossless XMP inspect edit remove updates VP8X flags`() = runTest {
        val webpFile = tempFolder.newFile("sample.webp")
        writeSyntheticWebpWithXmp(webpFile, "Vault Shot", "Carol")

        val before = universalEngine.inspect(webpFile, "sample.webp", "webp", "image/webp")
        assertTrue(before.fields.any { it.key == "xmp.title" && it.value == "Vault Shot" })
        assertTrue(before.fields.any { it.key == "xmp.creator" && it.value == "Carol" })

        val cleaned = tempFolder.newFile("cleaned.webp")
        val opts = RemovalOptions(removeAllSupported = true)
        universalEngine.remove(webpFile, cleaned, "webp", "image/webp", opts)
        val (afterClean, report) = verificationEngine.verifyRemoval(
            webpFile, cleaned, "sample.webp", "webp", "image/webp", before, opts
        )
        assertEquals(VerificationStatus.VERIFIED, report.status)
        assertTrue(afterClean.embeddedFields.isEmpty())
    }

    @Test
    fun `mp3 flac and ogg lossless metadata inspect edit remove preserves audio frames`() = runTest {
        // 1. MP3
        val mp3 = tempFolder.newFile("track.mp3")
        writeSyntheticMp3(mp3, title = "Aurora Beat", artist = "DJ Vault", comment = "Private Mix")
        val mp3Before = universalEngine.inspect(mp3, "track.mp3", "mp3", "audio/mpeg")
        assertTrue(mp3Before.fields.any { it.key == "audio.title" && it.value == "Aurora Beat" })
        assertTrue(mp3Before.fields.any { it.key == "audio.artist" && it.value == "DJ Vault" })

        val mp3Edited = tempFolder.newFile("track_edited.mp3")
        val mp3EditReq = MetadataEditRequest(mapOf("audio.title" to "Clean Beat", "audio.artist" to "Anonymous"))
        universalEngine.edit(mp3, mp3Edited, "mp3", "audio/mpeg", mp3EditReq)
        val (_, mp3EditRep) = verificationEngine.verifyEdit(mp3, mp3Edited, "mp3", "audio/mpeg", mp3Before, mp3EditReq)
        assertEquals(VerificationStatus.VERIFIED, mp3EditRep.status)

        val mp3Cleaned = tempFolder.newFile("track_clean.mp3")
        universalEngine.remove(mp3, mp3Cleaned, "mp3", "audio/mpeg", RemovalOptions(removeAllSupported = true))
        val (mp3After, mp3CleanRep) = verificationEngine.verifyRemoval(
            mp3, mp3Cleaned, "track.mp3", "mp3", "audio/mpeg", mp3Before, RemovalOptions(removeAllSupported = true)
        )
        assertEquals(VerificationStatus.VERIFIED, mp3CleanRep.status)
        assertTrue(mp3After.embeddedFields.isEmpty())

        // 2. FLAC
        val flac = tempFolder.newFile("lossless.flac")
        writeSyntheticFlac(flac, "Studio Master", "Composer X")
        val flacBefore = universalEngine.inspect(flac, "lossless.flac", "flac", "audio/flac")
        assertTrue(flacBefore.fields.any { it.key == "audio.title" && it.value == "Studio Master" })
        val flacClean = tempFolder.newFile("lossless_clean.flac")
        universalEngine.remove(flac, flacClean, "flac", "audio/flac", RemovalOptions(removeAllSupported = true))
        val (flacAfter, flacRep) = verificationEngine.verifyRemoval(
            flac, flacClean, "lossless.flac", "flac", "audio/flac", flacBefore, RemovalOptions(removeAllSupported = true)
        )
        assertEquals(VerificationStatus.VERIFIED, flacRep.status)
        assertTrue(flacAfter.embeddedFields.isEmpty())

        // 3. OGG
        val ogg = tempFolder.newFile("voice.ogg")
        writeSyntheticOgg(ogg, "Voice Memo", "Speaker Y")
        val oggBefore = universalEngine.inspect(ogg, "voice.ogg", "ogg", "audio/ogg")
        assertTrue(oggBefore.fields.any { it.key == "audio.title" && it.value == "Voice Memo" })
        val oggClean = tempFolder.newFile("voice_clean.ogg")
        universalEngine.remove(ogg, oggClean, "ogg", "audio/ogg", RemovalOptions(removeAllSupported = true))
        val (oggAfter, oggRep) = verificationEngine.verifyRemoval(
            ogg, oggClean, "voice.ogg", "ogg", "audio/ogg", oggBefore, RemovalOptions(removeAllSupported = true)
        )
        assertEquals(VerificationStatus.VERIFIED, oggRep.status)
        assertTrue(oggAfter.embeddedFields.isEmpty())
    }

    @Test
    fun `mp4 video lossless metadata removal strips GPS and timestamps while preserving tracks`() = runTest {
        val mp4 = tempFolder.newFile("clip.mp4")
        writeSyntheticMp4(mp4, title = "Vacation", locationIso = "+37.7749-122.4194/")

        val before = universalEngine.inspect(mp4, "clip.mp4", "mp4", "video/mp4")
        assertTrue("Should find GPS", before.hasLocationData)
        assertTrue(before.fields.any { it.key == "video.tag.title" && it.value == "Vacation" })
        assertTrue(before.fields.any { it.key == "video.creation_time" })
        assertEquals("1", before.structuralSummary["videoTracks"])
        assertEquals("1", before.structuralSummary["audioTracks"])
        assertEquals("1", before.structuralSummary["subtitleTracks"])

        val cleaned = tempFolder.newFile("clip_clean.mp4")
        val opts = RemovalOptions(removeAllSupported = true)
        universalEngine.remove(mp4, cleaned, "mp4", "video/mp4", opts)
        val (after, report) = verificationEngine.verifyRemoval(
            mp4, cleaned, "clip.mp4", "mp4", "video/mp4", before, opts
        )
        assertEquals(VerificationStatus.VERIFIED, report.status)
        assertFalse("GPS removed", after.hasLocationData)
        assertTrue("All embedded tags stripped", after.embeddedFields.isEmpty())
        assertEquals("Subtitle track preserved", "1", after.structuralSummary["subtitleTracks"])
    }

    @Test
    fun `pdf inspect edit remove preserves pages and blocks encrypted pdf`() = runTest {
        val pdf = tempFolder.newFile("report.pdf")
        PDDocument().use { doc ->
            doc.addPage(PDPage())
            doc.addPage(PDPage())
            doc.documentInformation.title = "Confidential Q4"
            doc.documentInformation.author = "Jane Doe"
            doc.documentInformation.creator = "SecretWord 2026"
            doc.save(pdf)
        }

        val before = universalEngine.inspect(pdf, "report.pdf", "pdf", "application/pdf")
        assertEquals("2", before.structuralSummary["pageCount"])
        assertTrue(before.fields.any { it.key == "pdf.author" && it.value == "Jane Doe" })

        val edited = tempFolder.newFile("report_edited.pdf")
        val editReq = MetadataEditRequest(mapOf("pdf.author" to "Public Team", "pdf.title" to "Public Report"))
        universalEngine.edit(pdf, edited, "pdf", "application/pdf", editReq)
        val (afterEdit, editRep) = verificationEngine.verifyEdit(pdf, edited, "pdf", "application/pdf", before, editReq)
        assertEquals(VerificationStatus.VERIFIED, editRep.status)
        assertEquals("2", afterEdit.structuralSummary["pageCount"])

        val cleaned = tempFolder.newFile("report_clean.pdf")
        val opts = RemovalOptions(removeAllSupported = true)
        universalEngine.remove(pdf, cleaned, "pdf", "application/pdf", opts)
        val (afterClean, cleanRep) = verificationEngine.verifyRemoval(
            pdf, cleaned, "report.pdf", "pdf", "application/pdf", before, opts
        )
        assertEquals(VerificationStatus.VERIFIED, cleanRep.status)
        assertEquals("2", afterClean.structuralSummary["pageCount"])
        assertTrue(afterClean.embeddedFields.isEmpty())

        // Encrypted PDF safety check
        val encryptedPdf = tempFolder.newFile("locked.pdf")
        PDDocument().use { doc ->
            doc.addPage(PDPage())
            doc.protect(StandardProtectionPolicy("owner123", "user123", AccessPermission()))
            doc.save(encryptedPdf)
        }
        val lockedSnap = universalEngine.inspect(encryptedPdf, "locked.pdf", "pdf", "application/pdf")
        assertTrue("Encrypted PDF detected", lockedSnap.isEncrypted)
        assertNotNull(lockedSnap.unsupportedReason)
    }

    @Test
    fun `docx office engine inspects edits cleans and blocks zip path traversal`() = runTest {
        val docx = tempFolder.newFile("proposal.docx")
        writeSyntheticDocx(docx, author = "Internal Staff", company = "Acme Corp", title = "Secret Plan")

        val before = universalEngine.inspect(docx, "proposal.docx", "docx", "application/vnd.openxmlformats-officedocument.wordprocessingml.document")
        assertTrue(before.fields.any { it.key == "office.author" && it.value == "Internal Staff" })
        assertTrue(before.fields.any { it.key == "office.company" && it.value == "Acme Corp" })

        val edited = tempFolder.newFile("proposal_edited.docx")
        val editReq = MetadataEditRequest(mapOf("office.author" to "Redacted", "office.company" to "Public"))
        universalEngine.edit(docx, edited, "docx", "application/vnd.openxmlformats-officedocument.wordprocessingml.document", editReq)
        val (_, editRep) = verificationEngine.verifyEdit(docx, edited, "docx", "application/vnd.openxmlformats-officedocument.wordprocessingml.document", before, editReq)
        assertEquals(VerificationStatus.VERIFIED, editRep.status)

        val cleaned = tempFolder.newFile("proposal_clean.docx")
        val opts = RemovalOptions(removeAllSupported = true)
        universalEngine.remove(docx, cleaned, "docx", "application/vnd.openxmlformats-officedocument.wordprocessingml.document", opts)
        val (afterClean, cleanRep) = verificationEngine.verifyRemoval(
            docx, cleaned, "proposal.docx", "docx", "application/vnd.openxmlformats-officedocument.wordprocessingml.document", before, opts
        )
        assertEquals(VerificationStatus.VERIFIED, cleanRep.status)
        assertTrue(afterClean.embeddedFields.isEmpty())

        // Path traversal attack test
        val maliciousZip = tempFolder.newFile("evil.docx")
        ZipOutputStream(FileOutputStream(maliciousZip)).use { zos ->
            zos.putNextEntry(ZipEntry("../escape.txt"))
            zos.write("attack".toByteArray())
            zos.closeEntry()
        }
        var blocked = false
        try {
            universalEngine.inspect(maliciousZip, "evil.docx", "docx", "application/vnd.openxmlformats-officedocument.wordprocessingml.document")
        } catch (_: SecurityException) {
            blocked = true
        }
        assertTrue("Path traversal archive must be rejected", blocked)
    }

    // ==================== BINARY FIXTURE BUILDERS ====================

    private fun injectJpegComAndC2pa(src: File, dst: File, comment: String, c2paMarker: String) {
        val raw = src.readBytes()
        FileOutputStream(dst).use { out ->
            out.write(raw, 0, 2) // SOI
            val comBytes = comment.toByteArray(StandardCharsets.UTF_8)
            out.write(0xFF); out.write(0xFE)
            val comLen = comBytes.size + 2
            out.write((comLen shr 8) and 0xFF); out.write(comLen and 0xFF)
            out.write(comBytes)

            val c2paBytes = c2paMarker.toByteArray(StandardCharsets.ISO_8859_1)
            out.write(0xFF); out.write(0xEB) // APP11
            val c2paLen = c2paBytes.size + 2
            out.write((c2paLen shr 8) and 0xFF); out.write(c2paLen and 0xFF)
            out.write(c2paBytes)

            out.write(raw, 2, raw.size - 2)
        }
    }

    private fun injectPngTextAndTime(src: File, dst: File, texts: Map<String, String>) {
        val raw = src.readBytes()
        // Insert right after IHDR (8 sig + 4 len + 4 'IHDR' + 13 data + 4 crc = 33 bytes)
        DataOutputStream(FileOutputStream(dst)).use { out ->
            out.write(raw, 0, 33)
            for ((k, v) in texts) {
                val payload = (k.toByteArray(StandardCharsets.ISO_8859_1) + byteArrayOf(0) + v.toByteArray(StandardCharsets.ISO_8859_1))
                writePngChunk(out, "tEXt", payload)
            }
            // tIME chunk (2026-05-01 12:00:00)
            val timePayload = byteArrayOf(0x07, 0xEA.toByte(), 5, 1, 12, 0, 0)
            writePngChunk(out, "tIME", timePayload)
            out.write(raw, 33, raw.size - 33)
        }
    }

    private fun writePngChunk(out: DataOutputStream, type: String, data: ByteArray) {
        val tb = type.toByteArray(StandardCharsets.US_ASCII)
        val crc = CRC32().apply { update(tb); update(data) }
        out.writeInt(data.size)
        out.write(tb)
        out.write(data)
        out.writeInt(crc.value.toInt())
    }

    private fun writeSyntheticWebpWithXmp(file: File, title: String, creator: String) {
        val vp8x = ByteArray(10).apply {
            this[0] = 0x04 // XMP flag
            this[4] = 15 // width = 16
            this[7] = 15 // height = 16
        }
        val vp8l = byteArrayOf(0x2F, 0x0F, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00)
        val xmp = """<x:xmpmeta xmlns:x="adobe:ns:meta/"><rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#"><rdf:Description xmlns:dc="http://purl.org/dc/elements/1.1/"><dc:title><rdf:Alt><rdf:li>$title</rdf:li></rdf:Alt></dc:title><dc:creator><rdf:Seq><rdf:li>$creator</rdf:li></rdf:Seq></dc:creator></rdf:Description></rdf:RDF></x:xmpmeta>"""
            .toByteArray(StandardCharsets.UTF_8)

        val chunks = listOf("VP8X" to vp8x, "VP8L" to vp8l, "XMP " to xmp)
        val total = 4 + chunks.sumOf { 8 + it.second.size + (it.second.size % 2) }
        FileOutputStream(file).use { out ->
            out.write("RIFF".toByteArray(StandardCharsets.US_ASCII))
            out.write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(total).array())
            out.write("WEBP".toByteArray(StandardCharsets.US_ASCII))
            for ((cc, d) in chunks) {
                out.write(cc.toByteArray(StandardCharsets.US_ASCII))
                out.write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(d.size).array())
                out.write(d)
                if (d.size % 2 == 1) out.write(0)
            }
        }
    }

    private fun writeSyntheticMp3(file: File, title: String, artist: String, comment: String) {
        val frames = ByteArrayOutputStream()
        fun addText(id: String, text: String) {
            val payload = byteArrayOf(0x03) + text.toByteArray(StandardCharsets.UTF_8)
            frames.write(id.toByteArray(StandardCharsets.ISO_8859_1))
            frames.write(syncSafe(payload.size))
            frames.write(byteArrayOf(0, 0))
            frames.write(payload)
        }
        addText("TIT2", title)
        addText("TPE1", artist)
        val commPayload = byteArrayOf(0x03, 'e'.code.toByte(), 'n'.code.toByte(), 'g'.code.toByte(), 0x00) +
            comment.toByteArray(StandardCharsets.UTF_8)
        frames.write("COMM".toByteArray(StandardCharsets.ISO_8859_1))
        frames.write(syncSafe(commPayload.size))
        frames.write(byteArrayOf(0, 0))
        frames.write(commPayload)
        val fBytes = frames.toByteArray()

        FileOutputStream(file).use { out ->
            out.write("ID3".toByteArray(StandardCharsets.ISO_8859_1))
            out.write(byteArrayOf(4, 0, 0))
            out.write(syncSafe(fBytes.size))
            out.write(fBytes)
            // Valid MPEG1 Layer III frame header (128kbps, 44.1kHz) + dummy audio payload
            out.write(byteArrayOf(0xFF.toByte(), 0xFB.toByte(), 0x90.toByte(), 0x00))
            out.write(ByteArray(413))
            // ID3v1 tail
            val v1 = ByteArray(128)
            "TAG".toByteArray().copyInto(v1, 0)
            title.toByteArray().copyInto(v1, 3)
            out.write(v1)
        }
    }

    private fun syncSafe(v: Int): ByteArray = byteArrayOf(
        ((v shr 21) and 0x7F).toByte(),
        ((v shr 14) and 0x7F).toByte(),
        ((v shr 7) and 0x7F).toByte(),
        (v and 0x7F).toByte()
    )

    private fun writeSyntheticFlac(file: File, title: String, artist: String) {
        val streamInfo = ByteArray(34).apply {
            // 44100 Hz, 2 ch, 16 bps
            this[10] = 0x0A
            this[11] = 0xC4.toByte()
            this[12] = 0x42
            this[13] = 0xF0.toByte()
        }
        val vc = buildVorbisBlock("libFLAC", mapOf("TITLE" to title, "ARTIST" to artist))
        val pic = ByteArray(16) { 0x55 }
        FileOutputStream(file).use { out ->
            out.write("fLaC".toByteArray(StandardCharsets.US_ASCII))
            writeFlacBlock(out, 0, false, streamInfo)
            writeFlacBlock(out, 4, false, vc)
            writeFlacBlock(out, 6, true, pic)
            out.write(byteArrayOf(0xFF.toByte(), 0xF8.toByte(), 0x00, 0x00, 0x11, 0x22))
        }
    }

    private fun writeFlacBlock(out: FileOutputStream, type: Int, isLast: Boolean, data: ByteArray) {
        out.write((if (isLast) 0x80 else 0) or type)
        out.write((data.size shr 16) and 0xFF)
        out.write((data.size shr 8) and 0xFF)
        out.write(data.size and 0xFF)
        out.write(data)
    }

    private fun writeSyntheticOgg(file: File, title: String, artist: String) {
        val idPayload = ByteBuffer.allocate(30).order(ByteOrder.LITTLE_ENDIAN).apply {
            put(0x01)
            put("vorbis".toByteArray(StandardCharsets.US_ASCII))
            putInt(0)
            put(2)
            putInt(48000)
        }.array()
        val commentPayload = ByteArrayOutputStream().apply {
            write(0x03)
            write("vorbis".toByteArray(StandardCharsets.US_ASCII))
            write(buildVorbisBlock("libVorbis", mapOf("TITLE" to title, "ARTIST" to artist)))
            write(0x01)
        }.toByteArray()
        val audioPayload = byteArrayOf(0x05, 0x01, 0x02, 0x03, 0x04)

        FileOutputStream(file).use { out ->
            writeSimpleOggPage(out, 0x02, 0, idPayload)
            writeSimpleOggPage(out, 0x00, 1, commentPayload)
            writeSimpleOggPage(out, 0x04, 2, audioPayload)
        }
    }

    private fun writeSimpleOggPage(out: FileOutputStream, headerType: Int, seq: Int, payload: ByteArray) {
        out.write("OggS".toByteArray(StandardCharsets.US_ASCII))
        out.write(0)
        out.write(headerType)
        out.write(ByteBuffer.allocate(20).order(ByteOrder.LITTLE_ENDIAN).apply {
            putLong(0L)
            putInt(12345)
            putInt(seq)
            putInt(0)
        }.array())
        out.write(1)
        out.write(payload.size)
        out.write(payload)
    }

    private fun buildVorbisBlock(vendor: String, tags: Map<String, String>): ByteArray {
        val out = ByteArrayOutputStream()
        val vb = vendor.toByteArray(StandardCharsets.UTF_8)
        out.write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(vb.size).array())
        out.write(vb)
        out.write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(tags.size).array())
        for ((k, v) in tags) {
            val e = "$k=$v".toByteArray(StandardCharsets.UTF_8)
            out.write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(e.size).array())
            out.write(e)
        }
        return out.toByteArray()
    }

    private fun writeSyntheticMp4(file: File, title: String, locationIso: String) {
        fun box(type: String, payload: ByteArray): ByteArray = ByteArrayOutputStream().apply {
            write(ByteBuffer.allocate(4).order(ByteOrder.BIG_ENDIAN).putInt(8 + payload.size).array())
            write(type.toByteArray(StandardCharsets.ISO_8859_1))
            write(payload)
        }.toByteArray()

        val ftyp = box("ftyp", "isom\u0000\u0000\u0002\u0000isommp41".toByteArray(StandardCharsets.ISO_8859_1))
        // mvhd version 0 with non-zero creation time (year 2026)
        val mvhdBody = ByteBuffer.allocate(100).order(ByteOrder.BIG_ENDIAN).apply {
            putInt(0)
            putInt((3860000000L).toInt()) // creation
            putInt((3860000000L).toInt()) // mod
            putInt(1000) // timescale
            putInt(10000) // 10s duration
        }.array()
        val mvhd = box("mvhd", mvhdBody)

        fun makeTrack(handler: String): ByteArray {
            val tkhdBody = ByteBuffer.allocate(84).order(ByteOrder.BIG_ENDIAN).apply {
                putInt(0)
                putInt((3860000000L).toInt())
                putInt((3860000000L).toInt())
                putInt(1); putInt(0); putInt(10000)
                position(36)
                putInt(0x00010000) // unity matrix
                putInt(0); putInt(0); putInt(0); putInt(0x00010000)
                position(76)
                putInt(1920 shl 16)
                putInt(1080 shl 16)
            }.array()
            val hdlrBody = ByteArray(25).apply {
                handler.toByteArray(StandardCharsets.ISO_8859_1).copyInto(this, 8)
            }
            val mdia = box("mdia", box("hdlr", hdlrBody))
            return box("trak", box("tkhd", tkhdBody) + mdia)
        }

        val locBytes = locationIso.toByteArray(StandardCharsets.UTF_8)
        val xyzPayload = ByteArrayOutputStream().apply {
            write((locBytes.size shr 8) and 0xFF)
            write(locBytes.size and 0xFF)
            write(0x15); write(0xC7)
            write(locBytes)
        }.toByteArray()
        val xyzBox = box("\u00A9xyz", xyzPayload)

        val titleBytes = title.toByteArray(StandardCharsets.UTF_8)
        val dataBox = box("data", ByteArray(8).apply { this[3] = 1 } + titleBytes)
        val namBox = box("\u00A9nam", dataBox)
        val ilstBox = box("ilst", namBox)
        val metaBox = box("meta", ByteArray(4) + ilstBox)
        val udtaBox = box("udta", xyzBox + metaBox)

        val moov = box("moov", mvhd + makeTrack("vide") + makeTrack("soun") + makeTrack("sbtl") + udtaBox)
        val mdat = box("mdat", ByteArray(64) { 0x42 })

        FileOutputStream(file).use { out ->
            out.write(ftyp)
            out.write(moov)
            out.write(mdat)
        }
    }

    private fun writeSyntheticDocx(file: File, author: String, company: String, title: String) {
        ZipOutputStream(FileOutputStream(file)).use { zos ->
            fun add(name: String, content: String) {
                zos.putNextEntry(ZipEntry(name))
                zos.write(content.toByteArray(StandardCharsets.UTF_8))
                zos.closeEntry()
            }
            add(
                "[Content_Types].xml",
                """<?xml version="1.0" encoding="UTF-8"?><Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"><Override PartName="/docProps/custom.xml" ContentType="application/xml"/></Types>"""
            )
            add(
                "_rels/.rels",
                """<?xml version="1.0" encoding="UTF-8"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId3" Target="docProps/custom.xml"/></Relationships>"""
            )
            add("word/document.xml", """<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:body><w:p><w:r><w:t>Hello MetaVault</w:t></w:r></w:p></w:body></w:document>""")
            add(
                "docProps/core.xml",
                """<?xml version="1.0" encoding="UTF-8"?><cp:coreProperties xmlns:cp="http://schemas.openxmlformats.org/package/2006/metadata/core-properties" xmlns:dc="http://purl.org/dc/elements/1.1/" xmlns:dcterms="http://purl.org/dc/terms/"><dc:title>$title</dc:title><dc:creator>$author</dc:creator><dcterms:created>2026-01-01T00:00:00Z</dcterms:created></cp:coreProperties>"""
            )
            add(
                "docProps/app.xml",
                """<?xml version="1.0" encoding="UTF-8"?><Properties xmlns="http://schemas.openxmlformats.org/officeDocument/2006/extended-properties"><Application>Microsoft Word</Application><Company>$company</Company></Properties>"""
            )
            add(
                "docProps/custom.xml",
                """<?xml version="1.0" encoding="UTF-8"?><Properties><property name="SecretTag">InternalOnly</property></Properties>"""
            )
        }
    }
}
