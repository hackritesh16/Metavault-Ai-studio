package com.example.engine.compression

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.os.Build
import androidx.exifinterface.media.ExifInterface
import com.example.domain.model.CompressionConfig
import com.example.domain.model.ImageOutputFormat
import com.example.engine.metadata.formatFileSize
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException
import com.tom_roush.pdfbox.pdmodel.graphics.image.JPEGFactory
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import kotlin.coroutines.coroutineContext
import kotlin.math.max
import kotlin.math.roundToInt

data class CompressionOutput(
    val outputFile: File,
    val outputExtension: String,
    val outputMimeType: String,
    val notes: List<String>
)

typealias ProgressReporter = (stage: String, fraction: Float?, currentOutputBytes: Long?) -> Unit

/**
 * Modular on-device Compression & Conversion Engine supporting:
 * - Images: JPEG, PNG, WebP (quality presets, custom quality, resolution scaling, format conversion, target-size mode)
 * - Video: MP4/MOV -> H.264 MP4 via MediaExtractor + MediaCodec + MediaMuxer with optional audio passthrough
 * - Audio: MP3/FLAC/M4A/OGG -> AAC M4A via MediaExtractor + MediaCodec + MediaMuxer
 * - PDF: Safe PDFBox stream compression & optional embedded raster optimization preserving text & pages
 */
class CompressionEngine {

    suspend fun compress(
        inputFile: File,
        tempOutputFactory: (extension: String) -> File,
        inputExtension: String,
        config: CompressionConfig,
        onProgress: ProgressReporter
    ): CompressionOutput = withContext(Dispatchers.IO) {
        when (config) {
            is CompressionConfig.Image -> compressImage(inputFile, tempOutputFactory, inputExtension, config, onProgress)
            is CompressionConfig.Video -> compressVideo(inputFile, tempOutputFactory, config, onProgress)
            is CompressionConfig.Audio -> compressAudio(inputFile, tempOutputFactory, config, onProgress)
            is CompressionConfig.Pdf -> optimizePdf(inputFile, tempOutputFactory, config, onProgress)
        }
    }

    /**
     * Rough pre-flight size estimate for UI guidance only. Never presented as a guarantee.
     */
    fun estimateOutputBytes(originalSize: Long, config: CompressionConfig): Long? {
        if (originalSize <= 0L) return null
        return when (config) {
            is CompressionConfig.Image -> {
                if (config.targetSizeKb != null && config.targetSizeKb > 0) {
                    return (config.targetSizeKb * 1024L).coerceAtMost(originalSize)
                }
                val qFactor = when {
                    config.outputFormat == ImageOutputFormat.PNG -> 0.95f
                    config.effectiveQuality >= 92 -> 0.88f
                    config.effectiveQuality >= 80 -> 0.62f
                    config.effectiveQuality >= 65 -> 0.42f
                    else -> 0.25f
                }
                val resFactor = when (config.resolutionLimit.maxDimensionPx) {
                    0 -> 1.0f
                    2160 -> 0.85f
                    1920 -> 0.72f
                    1280 -> 0.50f
                    else -> 0.35f
                }
                (originalSize * qFactor * resFactor).toLong().coerceAtLeast(1024L)
            }
            is CompressionConfig.Video -> {
                val factor = (config.bitrateKbps / 5500f).coerceIn(0.20f, 0.90f)
                (originalSize * factor).toLong().coerceAtLeast(32 * 1024L)
            }
            is CompressionConfig.Audio -> {
                val factor = (config.bitratePreset.bitrateBps / 256_000f).coerceIn(0.20f, 0.85f)
                (originalSize * factor).toLong().coerceAtLeast(8 * 1024L)
            }
            is CompressionConfig.Pdf -> {
                val factor = if (config.optimizeEmbeddedImages) 0.70f else 0.92f
                (originalSize * factor).toLong().coerceAtLeast(1024L)
            }
        }
    }

    // ==================== IMAGE COMPRESSION & CONVERSION ====================

    private suspend fun compressImage(
        inputFile: File,
        tempOutputFactory: (String) -> File,
        inputExtension: String,
        config: CompressionConfig.Image,
        onProgress: ProgressReporter
    ): CompressionOutput {
        val notes = mutableListOf<String>()
        onProgress("Inspecting image dimensions…", 0.10f, null)
        coroutineContext.ensureActive()

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(inputFile.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            throw IOException("Unable to decode image. File may be corrupted or unsupported.")
        }

        // Compute bounded inSampleSize to prevent OOM on low-RAM devices
        val targetMax = if (config.resolutionLimit.maxDimensionPx > 0) {
            config.resolutionLimit.maxDimensionPx
        } else {
            4096 // Safe upper memory guard while preserving full detail for standard photos
        }
        var sampleSize = 1
        val maxDim = max(bounds.outWidth, bounds.outHeight)
        if (config.resolutionLimit.maxDimensionPx > 0) {
            while ((maxDim / (sampleSize * 2)) >= targetMax) {
                sampleSize *= 2
            }
        } else if (maxDim > 6000) {
            sampleSize = 2
            notes.add("Applied memory-safe 2× subsampling for ultra-high-resolution image.")
        }

        onProgress("Decoding image into memory…", 0.25f, null)
        coroutineContext.ensureActive()

        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        var bitmap = BitmapFactory.decodeFile(inputFile.absolutePath, decodeOpts)
            ?: throw IOException("Failed to decode image pixels.")

        try {
            // Apply EXIF orientation so re-encoded output is upright without relying on EXIF tag
            val orientation = runCatching {
                ExifInterface(inputFile.absolutePath).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL
                )
            }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
            val rotated = applyExifOrientation(bitmap, orientation)
            if (rotated !== bitmap) {
                bitmap.recycle()
                bitmap = rotated
            }

            // Exact proportional scaling if resolutionLimit was selected
            if (config.resolutionLimit.maxDimensionPx > 0) {
                val curMax = max(bitmap.width, bitmap.height)
                if (curMax > config.resolutionLimit.maxDimensionPx) {
                    val scale = config.resolutionLimit.maxDimensionPx.toFloat() / curMax.toFloat()
                    val newW = (bitmap.width * scale).roundToInt().coerceAtLeast(1)
                    val newH = (bitmap.height * scale).roundToInt().coerceAtLeast(1)
                    val scaled = Bitmap.createScaledBitmap(bitmap, newW, newH, true)
                    if (scaled !== bitmap) {
                        bitmap.recycle()
                        bitmap = scaled
                    }
                    notes.add("Resized to ${bitmap.width} × ${bitmap.height} px.")
                }
            }

            val resolvedFormat = resolveTargetImageFormat(inputExtension, config.outputFormat)
            val (outExt, outMime, compressFormat) = when (resolvedFormat) {
                ImageOutputFormat.PNG -> Triple("png", "image/png", Bitmap.CompressFormat.PNG)
                ImageOutputFormat.WEBP -> Triple(
                    "webp",
                    "image/webp",
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) Bitmap.CompressFormat.WEBP_LOSSY
                    else @Suppress("DEPRECATION") Bitmap.CompressFormat.WEBP
                )
                else -> Triple("jpg", "image/jpeg", Bitmap.CompressFormat.JPEG)
            }

            // If converting transparent image to JPEG, composite over white to avoid black alpha artifacts
            if (outExt == "jpg" && bitmap.hasAlpha()) {
                val opaque = Bitmap.createBitmap(bitmap.width, bitmap.height, Bitmap.Config.ARGB_8888)
                val canvas = Canvas(opaque)
                canvas.drawColor(Color.WHITE)
                canvas.drawBitmap(bitmap, 0f, 0f, null)
                bitmap.recycle()
                bitmap = opaque
                notes.add("Flattened transparency onto a white background for JPEG compatibility.")
            }

            val outFile = tempOutputFactory(outExt)
            val targetBytes = config.targetSizeKb?.takeIf { it > 0 }?.let { it * 1024L }

            if (targetBytes != null && outExt != "png") {
                onProgress("Searching optimal quality for target size…", 0.50f, null)
                val chosenQuality = encodeForTargetSize(bitmap, compressFormat, targetBytes, outFile) { passIdx, sizeNow ->
                    onProgress(
                        "Target-size pass ${passIdx}/6…",
                        0.50f + (passIdx / 6f) * 0.42f,
                        sizeNow
                    )
                }
                notes.add("Target-size mode encoded at quality $chosenQuality% (${formatFileSize(outFile.length())}).")
                if (outFile.length() > targetBytes) {
                    notes.add("Actual size remained above target (${config.targetSizeKb} KB) even at low quality; consider reducing resolution.")
                }
            } else {
                val q = config.effectiveQuality
                onProgress("Encoding ${outExt.uppercase()} (quality $q%)…", 0.65f, null)
                coroutineContext.ensureActive()
                FileOutputStream(outFile).use { fos ->
                    if (!bitmap.compress(compressFormat, q, fos)) {
                        throw IOException("Image encoder failed to write $outExt output.")
                    }
                    fos.flush()
                }
                if (outExt == "png") {
                    notes.add("PNG uses lossless compression; quality slider applies to JPEG/WebP.")
                } else {
                    notes.add("Re-encoded as ${outExt.uppercase()} at $q% quality (re-encoding may affect visual detail).")
                }
            }

            onProgress("Finalizing image…", 1.0f, outFile.length())
            return CompressionOutput(outFile, outExt, outMime, notes)
        } finally {
            if (!bitmap.isRecycled) bitmap.recycle()
        }
    }

    private suspend fun encodeForTargetSize(
        bitmap: Bitmap,
        format: Bitmap.CompressFormat,
        targetBytes: Long,
        outFile: File,
        onPass: (Int, Long) -> Unit
    ): Int {
        var low = 12
        var high = 95
        var bestBytes: ByteArray? = null
        var bestQuality = low

        for (pass in 1..6) {
            coroutineContext.ensureActive()
            val mid = (low + high) / 2
            val baos = ByteArrayOutputStream()
            bitmap.compress(format, mid, baos)
            val candidate = baos.toByteArray()
            onPass(pass, candidate.size.toLong())

            if (candidate.size <= targetBytes) {
                bestBytes = candidate
                bestQuality = mid
                low = mid + 1
            } else {
                if (bestBytes == null) {
                    bestBytes = candidate
                    bestQuality = mid
                }
                high = mid - 1
            }
            if (low > high) break
        }

        FileOutputStream(outFile).use { fos ->
            fos.write(bestBytes ?: throw IOException("Failed to encode image."))
            fos.flush()
        }
        return bestQuality
    }

    private fun resolveTargetImageFormat(inputExt: String, requested: ImageOutputFormat): ImageOutputFormat {
        if (requested != ImageOutputFormat.KEEP_ORIGINAL) return requested
        return when (inputExt.lowercase()) {
            "png" -> ImageOutputFormat.PNG
            "webp" -> ImageOutputFormat.WEBP
            else -> ImageOutputFormat.JPEG
        }
    }

    private fun applyExifOrientation(src: Bitmap, orientation: Int): Bitmap {
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.preScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.preScale(1f, -1f)
            else -> return src
        }
        return Bitmap.createBitmap(src, 0, 0, src.width, src.height, matrix, true)
    }

    // ==================== PDF OPTIMIZATION ====================

    private suspend fun optimizePdf(
        inputFile: File,
        tempOutputFactory: (String) -> File,
        config: CompressionConfig.Pdf,
        onProgress: ProgressReporter
    ): CompressionOutput {
        val notes = mutableListOf<String>()
        onProgress("Opening PDF document…", 0.15f, null)
        coroutineContext.ensureActive()

        val doc = try {
            PDDocument.load(inputFile)
        } catch (_: InvalidPasswordException) {
            throw IOException("Cannot optimize password-protected PDF.")
        }

        val outFile = tempOutputFactory("pdf")
        doc.use { pdf ->
            if (pdf.isEncrypted) throw IOException("Cannot optimize encrypted PDF.")
            val isSigned = runCatching { pdf.signatureDictionaries.isNotEmpty() }.getOrDefault(false)
            if (isSigned && !config.confirmSignedPdfModification) {
                throw IllegalStateException("This PDF is digitally signed. Confirm signature invalidation warning before optimizing.")
            }

            val pageCount = pdf.numberOfPages
            var compressedStreams = 0
            var optimizedImages = 0

            if (config.recompressStreams) {
                onProgress("Applying lossless Flate stream compression…", 0.35f, null)
                for (obj in pdf.document.objects) {
                    coroutineContext.ensureActive()
                    val base = obj.getObject()
                    if (base is com.tom_roush.pdfbox.cos.COSStream) {
                        if (base.getItem(COSName.FILTER) == null && base.length > 128) {
                            runCatching {
                                val raw = base.createInputStream().use { it.readBytes() }
                                base.createOutputStream(COSName.FLATE_DECODE).use { os -> os.write(raw) }
                                compressedStreams++
                            }
                        }
                    }
                }
            }

            if (config.optimizeEmbeddedImages) {
                for (pageIndex in 0 until pageCount) {
                    coroutineContext.ensureActive()
                    onProgress(
                        "Optimizing embedded images (page ${pageIndex + 1}/$pageCount)…",
                        0.40f + (pageIndex.toFloat() / max(1, pageCount)) * 0.45f,
                        null
                    )
                    val page = pdf.getPage(pageIndex)
                    val resources = page.resources ?: continue
                    for (name in resources.xObjectNames) {
                        val xObj = runCatching { resources.getXObject(name) }.getOrNull()
                        if (xObj is PDImageXObject && !xObj.isStencil && xObj.width * xObj.height > 150_000) {
                            runCatching {
                                val bmp = xObj.image ?: return@runCatching
                                try {
                                    val qualityFloat = (config.embeddedImageQuality / 100f).coerceIn(0.35f, 0.92f)
                                    val replacement = JPEGFactory.createFromImage(pdf, bmp, qualityFloat)
                                    if (replacement.cosObject.length < xObj.cosObject.length) {
                                        resources.put(name, replacement)
                                        optimizedImages++
                                    }
                                } finally {
                                    if (!bmp.isRecycled) bmp.recycle()
                                }
                            }
                        }
                    }
                }
            }

            onProgress("Saving optimized PDF…", 0.90f, null)
            coroutineContext.ensureActive()
            pdf.save(outFile)

            // Verify page count preserved
            val verifiedPages = PDDocument.load(outFile).use { it.numberOfPages }
            if (verifiedPages != pageCount) {
                outFile.delete()
                throw IOException("PDF optimization verification failed: page count mismatch.")
            }

            notes.add("Verified $verifiedPages page(s) preserved.")
            if (compressedStreams > 0) notes.add("Losslessly compressed $compressedStreams uncompressed PDF stream(s).")
            if (optimizedImages > 0) notes.add("Re-encoded $optimizedImages large embedded raster image(s) at ${config.embeddedImageQuality}% quality.")
            if (outFile.length() >= inputFile.length()) {
                notes.add("This PDF was already tightly compressed; no further lossless size reduction was possible without quality loss.")
            }
        }

        onProgress("Completed PDF optimization.", 1.0f, outFile.length())
        return CompressionOutput(outFile, "pdf", "application/pdf", notes)
    }

    // ==================== AUDIO COMPRESSION (AAC M4A) ====================

    private suspend fun compressAudio(
        inputFile: File,
        tempOutputFactory: (String) -> File,
        config: CompressionConfig.Audio,
        onProgress: ProgressReporter
    ): CompressionOutput {
        val outFile = tempOutputFactory("m4a")
        val notes = mutableListOf<String>()
        onProgress("Initializing audio decoder…", 0.05f, null)

        val extractor = MediaExtractor()
        var decoder: MediaCodec? = null
        var encoder: MediaCodec? = null
        var muxer: MediaMuxer? = null
        var muxerStarted = false

        try {
            extractor.setDataSource(inputFile.absolutePath)
            var audioTrackIndex = -1
            var inputFormat: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("audio/")) {
                    audioTrackIndex = i
                    inputFormat = fmt
                    break
                }
            }
            if (audioTrackIndex < 0 || inputFormat == null) {
                throw IOException("No decodable audio track found in input file.")
            }
            extractor.selectTrack(audioTrackIndex)

            val inputMime = inputFormat.getString(MediaFormat.KEY_MIME)!!
            val sampleRate = if (inputFormat.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                inputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            } else 44100
            val channelCount = if (inputFormat.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                inputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            } else 2
            val durationUs = if (inputFormat.containsKey(MediaFormat.KEY_DURATION)) {
                inputFormat.getLong(MediaFormat.KEY_DURATION)
            } else 0L

            decoder = MediaCodec.createDecoderByType(inputMime)
            decoder.configure(inputFormat, null, null, 0)
            decoder.start()

            val encFormat = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, sampleRate, channelCount).apply {
                setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                setInteger(MediaFormat.KEY_BIT_RATE, config.bitratePreset.bitrateBps)
                setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16 * 1024)
            }
            encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
            encoder.configure(encFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            encoder.start()

            muxer = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            var muxTrackIdx = -1

            val decInfo = MediaCodec.BufferInfo()
            val encInfo = MediaCodec.BufferInfo()
            var inputDone = false
            var decoderDone = false
            var encoderDone = false
            var lastProgressReport = 0L

            onProgress("Encoding AAC audio (${config.bitratePreset.bitrateBps / 1000} kbps)…", 0.12f, null)

            while (!encoderDone) {
                coroutineContext.ensureActive()

                if (!inputDone) {
                    val inIdx = decoder.dequeueInputBuffer(10_000)
                    if (inIdx >= 0) {
                        val inBuf = decoder.getInputBuffer(inIdx)!!
                        val sampleSize = extractor.readSampleData(inBuf, 0)
                        if (sampleSize < 0) {
                            decoder.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            decoder.queueInputBuffer(inIdx, 0, sampleSize, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }

                if (!decoderDone) {
                    val outIdx = decoder.dequeueOutputBuffer(decInfo, 10_000)
                    if (outIdx >= 0) {
                        val pcmBuf = decoder.getOutputBuffer(outIdx)!!
                        val isEos = (decInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
                        if (decInfo.size > 0) {
                            pcmBuf.position(decInfo.offset)
                            pcmBuf.limit(decInfo.offset + decInfo.size)
                            feedPcmToEncoder(encoder, pcmBuf, decInfo.presentationTimeUs, false)
                        }
                        decoder.releaseOutputBuffer(outIdx, false)
                        if (isEos) {
                            feedPcmToEncoder(encoder, ByteBuffer.allocate(0), decInfo.presentationTimeUs, true)
                            decoderDone = true
                        }
                    }
                }

                while (true) {
                    val encOutIdx = encoder.dequeueOutputBuffer(encInfo, 5_000)
                    if (encOutIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        if (!muxerStarted) {
                            muxTrackIdx = muxer.addTrack(encoder.outputFormat)
                            muxer.start()
                            muxerStarted = true
                        }
                    } else if (encOutIdx >= 0) {
                        val encoded = encoder.getOutputBuffer(encOutIdx)!!
                        if ((encInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 && encInfo.size > 0 && muxerStarted) {
                            encoded.position(encInfo.offset)
                            encoded.limit(encInfo.offset + encInfo.size)
                            muxer.writeSampleData(muxTrackIdx, encoded, encInfo)
                            val now = System.currentTimeMillis()
                            if (durationUs > 0 && now - lastProgressReport > 250) {
                                lastProgressReport = now
                                val frac = (encInfo.presentationTimeUs.toFloat() / durationUs.toFloat()).coerceIn(0.1f, 0.98f)
                                onProgress("Encoding AAC audio…", frac, outFile.length())
                            }
                        }
                        val eos = (encInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
                        encoder.releaseOutputBuffer(encOutIdx, false)
                        if (eos) {
                            encoderDone = true
                            break
                        }
                    } else {
                        break
                    }
                }
            }

            notes.add("Encoded on-device to AAC-LC (M4A) at ${config.bitratePreset.bitrateBps / 1000} kbps.")
            onProgress("Audio compression complete.", 1.0f, outFile.length())
            return CompressionOutput(outFile, "m4a", "audio/mp4", notes)
        } catch (t: Throwable) {
            outFile.delete()
            throw t
        } finally {
            runCatching { decoder?.stop() }
            runCatching { decoder?.release() }
            runCatching { encoder?.stop() }
            runCatching { encoder?.release() }
            if (muxerStarted) runCatching { muxer?.stop() }
            runCatching { muxer?.release() }
            runCatching { extractor.release() }
        }
    }

    private suspend fun feedPcmToEncoder(
        encoder: MediaCodec,
        pcm: ByteBuffer,
        ptsUs: Long,
        eos: Boolean
    ) {
        if (eos && !pcm.hasRemaining()) {
            while (true) {
                coroutineContext.ensureActive()
                val idx = encoder.dequeueInputBuffer(10_000)
                if (idx >= 0) {
                    encoder.queueInputBuffer(idx, 0, 0, ptsUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                    return
                }
            }
        }
        while (pcm.hasRemaining()) {
            coroutineContext.ensureActive()
            val idx = encoder.dequeueInputBuffer(10_000)
            if (idx >= 0) {
                val dst = encoder.getInputBuffer(idx)!!
                dst.clear()
                val chunk = minOf(dst.remaining(), pcm.remaining())
                val oldLimit = pcm.limit()
                pcm.limit(pcm.position() + chunk)
                dst.put(pcm)
                pcm.limit(oldLimit)
                encoder.queueInputBuffer(idx, 0, chunk, ptsUs, 0)
            }
        }
    }

    // ==================== VIDEO COMPRESSION (H.264 / MP4) ====================

    private suspend fun compressVideo(
        inputFile: File,
        tempOutputFactory: (String) -> File,
        config: CompressionConfig.Video,
        onProgress: ProgressReporter
    ): CompressionOutput {
        val outFile = tempOutputFactory("mp4")
        val notes = mutableListOf<String>()
        onProgress("Inspecting video tracks…", 0.05f, null)

        val videoExtractor = MediaExtractor()
        val audioExtractor = MediaExtractor()
        var decoder: MediaCodec? = null
        var encoder: MediaCodec? = null
        var muxer: MediaMuxer? = null
        var muxerStarted = false

        try {
            videoExtractor.setDataSource(inputFile.absolutePath)
            var videoTrack = -1
            var videoFormat: MediaFormat? = null
            var audioTrack = -1
            var audioFormat: MediaFormat? = null

            for (i in 0 until videoExtractor.trackCount) {
                val fmt = videoExtractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME) ?: continue
                if (videoTrack < 0 && mime.startsWith("video/")) {
                    videoTrack = i
                    videoFormat = fmt
                } else if (audioTrack < 0 && mime.startsWith("audio/")) {
                    audioTrack = i
                    audioFormat = fmt
                }
            }
            if (videoTrack < 0 || videoFormat == null) {
                throw IOException("No decodable video track found.")
            }

            val srcWidth = videoFormat.getInteger(MediaFormat.KEY_WIDTH)
            val srcHeight = videoFormat.getInteger(MediaFormat.KEY_HEIGHT)
            val rotation = if (videoFormat.containsKey(MediaFormat.KEY_ROTATION)) {
                videoFormat.getInteger(MediaFormat.KEY_ROTATION)
            } else 0
            val durationUs = if (videoFormat.containsKey(MediaFormat.KEY_DURATION)) {
                videoFormat.getLong(MediaFormat.KEY_DURATION)
            } else 0L
            val frameRate = if (videoFormat.containsKey(MediaFormat.KEY_FRAME_RATE)) {
                videoFormat.getInteger(MediaFormat.KEY_FRAME_RATE).coerceIn(15, 60)
            } else 30

            // Compute even target dimensions respecting resolution cap
            val (targetW, targetH) = computeTargetVideoSize(srcWidth, srcHeight, config.resolutionPreset.maxHeight)

            videoExtractor.selectTrack(videoTrack)
            val srcMime = videoFormat.getString(MediaFormat.KEY_MIME)!!

            // Configure H.264/AVC encoder using flexible YUV420 buffer pipeline (works cleanly headless & on all Android 8+ devices)
            val encFormat = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, targetW, targetH).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
                setInteger(MediaFormat.KEY_BIT_RATE, config.bitrateKbps * 1000)
                setInteger(MediaFormat.KEY_FRAME_RATE, frameRate)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 2)
            }

            encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
            encoder.configure(encFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            encoder.start()

            videoFormat.setInteger(
                MediaFormat.KEY_COLOR_FORMAT,
                MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible
            )
            decoder = MediaCodec.createDecoderByType(srcMime)
            decoder.configure(videoFormat, null, null, 0)
            decoder.start()

            muxer = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            if (rotation != 0) muxer.setOrientationHint(rotation)

            var muxVideoTrack = -1
            var muxAudioTrack = -1
            val includeAudio = config.preserveAudio && audioTrack >= 0 && audioFormat != null

            val decInfo = MediaCodec.BufferInfo()
            val encInfo = MediaCodec.BufferInfo()
            var inputDone = false
            var decoderDone = false
            var encoderDone = false
            var lastReport = 0L

            onProgress("Transcoding video (${targetW}×${targetH} @ ${config.bitrateKbps} kbps)…", 0.10f, null)

            while (!encoderDone) {
                coroutineContext.ensureActive()

                if (!inputDone) {
                    val inIdx = decoder.dequeueInputBuffer(10_000)
                    if (inIdx >= 0) {
                        val buf = decoder.getInputBuffer(inIdx)!!
                        val sz = videoExtractor.readSampleData(buf, 0)
                        if (sz < 0) {
                            decoder.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            decoder.queueInputBuffer(inIdx, 0, sz, videoExtractor.sampleTime, 0)
                            videoExtractor.advance()
                        }
                    }
                }

                if (!decoderDone) {
                    val outIdx = decoder.dequeueOutputBuffer(decInfo, 10_000)
                    if (outIdx >= 0) {
                        val eos = (decInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
                        if (decInfo.size > 0) {
                            val decBuf = decoder.getOutputBuffer(outIdx)
                            if (decBuf != null) {
                                val encInIdx = encoder.dequeueInputBuffer(15_000)
                                if (encInIdx >= 0) {
                                    val encInBuf = encoder.getInputBuffer(encInIdx)!!
                                    encInBuf.clear()
                                    val copyLen = minOf(decInfo.size, encInBuf.remaining())
                                    decBuf.position(decInfo.offset)
                                    decBuf.limit(decInfo.offset + copyLen)
                                    encInBuf.put(decBuf)
                                    encoder.queueInputBuffer(encInIdx, 0, copyLen, decInfo.presentationTimeUs, 0)
                                }
                            }
                        }
                        decoder.releaseOutputBuffer(outIdx, false)
                        if (eos) {
                            val encInIdx = encoder.dequeueInputBuffer(15_000)
                            if (encInIdx >= 0) {
                                encoder.queueInputBuffer(encInIdx, 0, 0, decInfo.presentationTimeUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            }
                            decoderDone = true
                        }
                    }
                }

                while (true) {
                    val encOutIdx = encoder.dequeueOutputBuffer(encInfo, 5_000)
                    if (encOutIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        if (!muxerStarted) {
                            muxVideoTrack = muxer.addTrack(encoder.outputFormat)
                            if (includeAudio && audioFormat != null) {
                                muxAudioTrack = muxer.addTrack(audioFormat)
                            }
                            muxer.start()
                            muxerStarted = true
                        }
                    } else if (encOutIdx >= 0) {
                        val encoded = encoder.getOutputBuffer(encOutIdx)!!
                        if ((encInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 && encInfo.size > 0 && muxerStarted) {
                            encoded.position(encInfo.offset)
                            encoded.limit(encInfo.offset + encInfo.size)
                            muxer.writeSampleData(muxVideoTrack, encoded, encInfo)
                            val now = System.currentTimeMillis()
                            if (durationUs > 0 && now - lastReport > 250) {
                                lastReport = now
                                val frac = (encInfo.presentationTimeUs.toFloat() / durationUs.toFloat()).coerceIn(0.10f, 0.88f)
                                onProgress("Encoding video frames…", frac, outFile.length())
                            }
                        }
                        val eos = (encInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
                        encoder.releaseOutputBuffer(encOutIdx, false)
                        if (eos) {
                            encoderDone = true
                            break
                        }
                    } else {
                        break
                    }
                }
            }

            // Copy original audio track losslessly if enabled
            if (includeAudio && muxAudioTrack >= 0 && muxerStarted) {
                onProgress("Muxing preserved audio track…", 0.92f, outFile.length())
                audioExtractor.setDataSource(inputFile.absolutePath)
                audioExtractor.selectTrack(audioTrack)
                val audioBuf = ByteBuffer.allocate(256 * 1024)
                val audioInfo = MediaCodec.BufferInfo()
                while (true) {
                    coroutineContext.ensureActive()
                    val sampleSize = audioExtractor.readSampleData(audioBuf, 0)
                    if (sampleSize < 0) break
                    audioInfo.offset = 0
                    audioInfo.size = sampleSize
                    audioInfo.presentationTimeUs = audioExtractor.sampleTime
                    audioInfo.flags = audioExtractor.sampleFlags
                    muxer.writeSampleData(muxAudioTrack, audioBuf, audioInfo)
                    audioExtractor.advance()
                }
                notes.add("Original audio track preserved without re-encoding.")
            } else if (!config.preserveAudio && audioTrack >= 0) {
                notes.add("Audio track removed as requested.")
            }

            notes.add("Transcoded to H.264 MP4 (${targetW}×${targetH}, target ${config.bitrateKbps} kbps).")
            onProgress("Video compression complete.", 1.0f, outFile.length())
            return CompressionOutput(outFile, "mp4", "video/mp4", notes)
        } catch (t: Throwable) {
            outFile.delete()
            throw IOException(
                "Video compression failed on this device codec (${t.message ?: "unsupported stream format"}). Try metadata-only lossless cleaning instead.",
                t
            )
        } finally {
            runCatching { decoder?.stop() }
            runCatching { decoder?.release() }
            runCatching { encoder?.stop() }
            runCatching { encoder?.release() }
            if (muxerStarted) runCatching { muxer?.stop() }
            runCatching { muxer?.release() }
            runCatching { videoExtractor.release() }
            runCatching { audioExtractor.release() }
        }
    }

    private fun computeTargetVideoSize(width: Int, height: Int, maxHeight: Int): Pair<Int, Int> {
        if (maxHeight <= 0 || height <= maxHeight) {
            return (width and 0xFFFE).coerceAtLeast(16) to (height and 0xFFFE).coerceAtLeast(16)
        }
        val scale = maxHeight.toFloat() / height.toFloat()
        val w = ((width * scale).roundToInt() and 0xFFFE).coerceAtLeast(16)
        val h = (maxHeight and 0xFFFE).coerceAtLeast(16)
        return w to h
    }
}
