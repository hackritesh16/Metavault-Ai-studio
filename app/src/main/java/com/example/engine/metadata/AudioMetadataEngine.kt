package com.example.engine.metadata

import com.example.domain.model.FileCategory
import com.example.domain.model.MetadataEditRequest
import com.example.domain.model.MetadataField
import com.example.domain.model.MetadataGroup
import com.example.domain.model.MetadataSnapshot
import com.example.domain.model.MetadataSource
import com.example.domain.model.RemovalCategory
import com.example.domain.model.RemovalOptions
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets

/**
 * Lossless Audio Metadata Engine supporting MP3, FLAC, M4A, and OGG (Vorbis / Opus).
 * Preserves encoded audio frames bit-for-bit without re-encoding during metadata operations.
 */
class AudioMetadataEngine : FormatMetadataEngine {

    override fun supports(extension: String, mimeType: String): Boolean {
        val ext = extension.lowercase()
        val mime = mimeType.lowercase()
        return ext in setOf("mp3", "m4a", "flac", "ogg", "oga", "opus") ||
            mime in setOf("audio/mpeg", "audio/mp4", "audio/x-m4a", "audio/flac", "audio/x-flac", "audio/ogg", "audio/opus")
    }

    private fun detectAudioFormat(file: File, extension: String): String {
        val head = ByteArray(12)
        FileInputStream(file).use { it.read(head) }
        val ascii4 = String(head, 0, 4, StandardCharsets.ISO_8859_1)
        return when {
            ascii4 == "fLaC" -> "flac"
            ascii4 == "OggS" -> "ogg"
            String(head, 4, 4, StandardCharsets.ISO_8859_1) == "ftyp" -> "m4a"
            ascii4.startsWith("ID3") -> "mp3"
            (head[0].toInt() and 0xFF) == 0xFF && (head[1].toInt() and 0xE0) == 0xE0 -> "mp3"
            else -> when (extension.lowercase()) {
                "oga", "opus" -> "ogg"
                else -> extension.lowercase()
            }
        }
    }

    override suspend fun inspect(
        file: File,
        originalName: String,
        extension: String,
        mimeType: String
    ): MetadataSnapshot {
        return when (val format = detectAudioFormat(file, extension)) {
            "mp3" -> inspectMp3(file, originalName)
            "flac" -> inspectFlac(file, originalName)
            "m4a" -> inspectM4a(file, originalName)
            "ogg" -> inspectOgg(file, originalName)
            else -> throw IOException("Unsupported or unrecognized audio header for .$format")
        }
    }

    override suspend fun edit(
        inputFile: File,
        outputFile: File,
        extension: String,
        request: MetadataEditRequest
    ) {
        when (val format = detectAudioFormat(inputFile, extension)) {
            "mp3" -> editMp3(inputFile, outputFile, request)
            "flac" -> editFlac(inputFile, outputFile, request)
            "m4a" -> editM4a(inputFile, outputFile, request)
            "ogg" -> editOgg(inputFile, outputFile, request)
            else -> throw UnsupportedOperationException("Editing not supported for .$format audio")
        }
    }

    override suspend fun remove(
        inputFile: File,
        outputFile: File,
        extension: String,
        options: RemovalOptions
    ) {
        when (val format = detectAudioFormat(inputFile, extension)) {
            "mp3" -> removeMp3(inputFile, outputFile, options)
            "flac" -> removeFlac(inputFile, outputFile, options)
            "m4a" -> removeM4a(inputFile, outputFile, options)
            "ogg" -> removeOgg(inputFile, outputFile, options)
            else -> throw UnsupportedOperationException("Metadata removal not supported for .$format audio")
        }
    }

    override suspend fun verifyIntegrity(
        originalFile: File,
        outputFile: File,
        extension: String
    ): Boolean {
        if (!outputFile.exists() || outputFile.length() < 8) return false
        return when (detectAudioFormat(originalFile, extension)) {
            "mp3" -> hasValidMp3AudioData(outputFile)
            "flac" -> hasValidFlacHeader(outputFile)
            "m4a" -> IsoBmffParser.isIsoBmff(outputFile) && runCatching { IsoBmffParser.inspect(outputFile).tracks.isNotEmpty() }.getOrDefault(false)
            "ogg" -> hasValidOggPages(outputFile)
            else -> false
        }
    }

    // ==================== MP3 (ID3v2.3 / ID3v2.4 + ID3v1) ====================

    private data class Mp3Parsed(
        val id3v2EndOffset: Long,
        val hasId3v1Tail: Boolean,
        val tags: MutableMap<String, String>,
        val hasArtwork: Boolean,
        val artworkBytes: Int,
        val sampleRateHz: Int?,
        val bitrateKbps: Int?
    )

    private fun parseMp3(file: File): Mp3Parsed {
        val tags = LinkedHashMap<String, String>()
        var id3v2End = 0L
        var hasArtwork = false
        var artworkBytes = 0
        var hasId3v1 = false
        var sampleRate: Int? = null
        var bitrate: Int? = null

        RandomAccessFile(file, "r").use { raf ->
            val len = raf.length()
            if (len >= 10) {
                val hdr = ByteArray(10)
                raf.readFully(hdr)
                if (hdr[0] == 'I'.code.toByte() && hdr[1] == 'D'.code.toByte() && hdr[2] == '3'.code.toByte()) {
                    val majorVer = hdr[3].toInt() and 0xFF
                    val tagSize = syncSafeToInt(hdr, 6)
                    id3v2End = (10L + tagSize).coerceAtMost(len)
                    if (tagSize in 1..(16 * 1024 * 1024)) {
                        val body = ByteArray((id3v2End - 10L).toInt())
                        raf.readFully(body)
                        parseId3v2Frames(body, majorVer, tags) { artLen ->
                            hasArtwork = true
                            artworkBytes = artLen
                        }
                    }
                }
            }

            // Inspect MPEG frame header after ID3v2 for bitrate & sample rate
            raf.seek(id3v2End)
            val probeLen = minOf(4096L, (len - id3v2End).coerceAtLeast(0L)).toInt()
            if (probeLen >= 4) {
                val probe = ByteArray(probeLen)
                raf.readFully(probe)
                for (i in 0 until probe.size - 3) {
                    val b0 = probe[i].toInt() and 0xFF
                    val b1 = probe[i + 1].toInt() and 0xFF
                    if (b0 == 0xFF && (b1 and 0xE0) == 0xE0) {
                        val versionBits = (b1 shr 3) and 0x03
                        val layerBits = (b1 shr 1) and 0x03
                        if (versionBits == 3 && layerBits == 1) { // MPEG1 Layer III
                            val b2 = probe[i + 2].toInt() and 0xFF
                            val brIdx = (b2 shr 4) and 0x0F
                            val srIdx = (b2 shr 2) and 0x03
                            val brTable = intArrayOf(0, 32, 40, 48, 56, 64, 80, 96, 112, 128, 160, 192, 224, 256, 320, 0)
                            val srTable = intArrayOf(44100, 48000, 32000, 0)
                            if (brTable[brIdx] > 0) bitrate = brTable[brIdx]
                            if (srTable[srIdx] > 0) sampleRate = srTable[srIdx]
                            break
                        }
                    }
                }
            }

            // Check ID3v1 footer (last 128 bytes starting with "TAG")
            if (len >= 128) {
                raf.seek(len - 128)
                val v1 = ByteArray(128)
                raf.readFully(v1)
                if (String(v1, 0, 3, StandardCharsets.ISO_8859_1) == "TAG") {
                    hasId3v1 = true
                    String(v1, 3, 30, StandardCharsets.ISO_8859_1).trim('\u0000', ' ').takeIf { it.isNotBlank() }?.let {
                        tags.putIfAbsent("title", it)
                    }
                    String(v1, 33, 30, StandardCharsets.ISO_8859_1).trim('\u0000', ' ').takeIf { it.isNotBlank() }?.let {
                        tags.putIfAbsent("artist", it)
                    }
                    String(v1, 63, 30, StandardCharsets.ISO_8859_1).trim('\u0000', ' ').takeIf { it.isNotBlank() }?.let {
                        tags.putIfAbsent("album", it)
                    }
                    String(v1, 93, 4, StandardCharsets.ISO_8859_1).trim('\u0000', ' ').takeIf { it.isNotBlank() }?.let {
                        tags.putIfAbsent("year", it)
                    }
                    String(v1, 97, 28, StandardCharsets.ISO_8859_1).trim('\u0000', ' ').takeIf { it.isNotBlank() }?.let {
                        tags.putIfAbsent("comment", it)
                    }
                }
            }
        }

        return Mp3Parsed(id3v2End, hasId3v1, tags, hasArtwork, artworkBytes, sampleRate, bitrate)
    }

    private fun parseId3v2Frames(
        body: ByteArray,
        majorVersion: Int,
        tags: MutableMap<String, String>,
        onArtwork: (Int) -> Unit
    ) {
        var pos = 0
        while (pos + 10 <= body.size) {
            if (body[pos] == 0.toByte()) break // Padding reached
            val frameId = String(body, pos, 4, StandardCharsets.ISO_8859_1)
            val frameSize = if (majorVersion >= 4) {
                syncSafeToInt(body, pos + 4)
            } else {
                ByteBuffer.wrap(body, pos + 4, 4).order(ByteOrder.BIG_ENDIAN).int
            }
            pos += 10
            if (frameSize <= 0 || pos + frameSize > body.size) break

            when (frameId) {
                "APIC" -> onArtwork(frameSize)
                "TIT2" -> decodeId3Text(body, pos, frameSize)?.let { tags["title"] = it }
                "TPE1" -> decodeId3Text(body, pos, frameSize)?.let { tags["artist"] = it }
                "TALB" -> decodeId3Text(body, pos, frameSize)?.let { tags["album"] = it }
                "TCON" -> decodeId3Text(body, pos, frameSize)?.let { tags["genre"] = it }
                "TYER", "TDRC" -> decodeId3Text(body, pos, frameSize)?.let { tags["year"] = it }
                "TSSE", "TENC" -> decodeId3Text(body, pos, frameSize)?.let { tags["encoder"] = it }
                "TCOP" -> decodeId3Text(body, pos, frameSize)?.let { tags["copyright"] = it }
                "COMM" -> decodeId3CommentOrLyrics(body, pos, frameSize)?.let { tags["comment"] = it }
                "USLT" -> decodeId3CommentOrLyrics(body, pos, frameSize)?.let { tags["lyrics"] = it }
            }
            pos += frameSize
        }
    }

    private fun inspectMp3(file: File, originalName: String): MetadataSnapshot {
        val parsed = parseMp3(file)
        val fields = mutableListOf<MetadataField>()
        fields.add(MetadataField("file.name", "File Name", originalName, MetadataGroup.FILE_PROPERTIES, MetadataSource.DERIVED))
        fields.add(MetadataField("file.format", "Format", "MP3 Audio", MetadataGroup.FILE_PROPERTIES, MetadataSource.DERIVED))
        fields.add(MetadataField("file.size", "File Size", formatFileSize(file.length()), MetadataGroup.FILE_PROPERTIES, MetadataSource.DERIVED))
        parsed.bitrateKbps?.let {
            fields.add(MetadataField("tech.bitrate", "Bitrate", "$it kbps", MetadataGroup.TECHNICAL, MetadataSource.DERIVED))
        }
        parsed.sampleRateHz?.let {
            fields.add(MetadataField("tech.samplerate", "Sample Rate", "$it Hz", MetadataGroup.TECHNICAL, MetadataSource.DERIVED))
        }

        addAudioTagFields(parsed.tags, fields)

        if (parsed.hasArtwork) {
            fields.add(
                MetadataField(
                    key = "audio.artwork",
                    label = "Embedded Album Artwork (APIC)",
                    value = "Present (${formatFileSize(parsed.artworkBytes.toLong())})",
                    group = MetadataGroup.EMBEDDED,
                    source = MetadataSource.EMBEDDED,
                    removable = true,
                    removalCategory = RemovalCategory.EMBEDDED_BLOCKS,
                    isExtended = true
                )
            )
        }

        return MetadataSnapshot(
            fileName = originalName,
            formatLabel = "MP3",
            category = FileCategory.AUDIO,
            fileSizeBytes = file.length(),
            fields = fields
        )
    }

    private fun editMp3(inputFile: File, outputFile: File, request: MetadataEditRequest) {
        val parsed = parseMp3(inputFile)
        val merged = LinkedHashMap(parsed.tags)
        for ((k, v) in request.updates) {
            val tagKey = k.removePrefix("audio.")
            val trimmed = v.trim()
            if (trimmed.isEmpty()) merged.remove(tagKey) else merged[tagKey] = trimmed
        }
        writeMp3WithId3v2(inputFile, outputFile, parsed.id3v2EndOffset, parsed.hasId3v1Tail, merged)
    }

    private fun removeMp3(inputFile: File, outputFile: File, options: RemovalOptions) {
        val parsed = parseMp3(inputFile)
        val stripAll = options.removeAllSupported
        val keptTags = if (stripAll) {
            emptyMap()
        } else {
            parsed.tags.filterKeys { tagKey ->
                val cat = audioTagRemovalCategory(tagKey)
                !options.includes(cat)
            }
        }
        writeMp3WithId3v2(inputFile, outputFile, parsed.id3v2EndOffset, parsed.hasId3v1Tail, keptTags)
    }

    private fun writeMp3WithId3v2(
        inputFile: File,
        outputFile: File,
        audioStartOffset: Long,
        stripId3v1Tail: Boolean,
        tags: Map<String, String>
    ) {
        val audioEnd = if (stripId3v1Tail && inputFile.length() >= 128) inputFile.length() - 128 else inputFile.length()
        val audioLen = (audioEnd - audioStartOffset).coerceAtLeast(0L)

        BufferedOutputStream(FileOutputStream(outputFile), 32 * 1024).use { bos ->
            if (tags.isNotEmpty()) {
                val id3Bytes = buildId3v23Tag(tags)
                bos.write(id3Bytes)
            }
            RandomAccessFile(inputFile, "r").use { raf ->
                raf.seek(audioStartOffset)
                val buf = ByteArray(32 * 1024)
                var remaining = audioLen
                while (remaining > 0) {
                    val toRead = minOf(remaining, buf.size.toLong()).toInt()
                    val r = raf.read(buf, 0, toRead)
                    if (r == -1) break
                    bos.write(buf, 0, r)
                    remaining -= r
                }
            }
            bos.flush()
        }
    }

    private fun buildId3v23Tag(tags: Map<String, String>): ByteArray {
        val frames = ByteArrayOutputStream()
        val textMap = mapOf(
            "title" to "TIT2",
            "artist" to "TPE1",
            "album" to "TALB",
            "genre" to "TCON",
            "year" to "TYER",
            "encoder" to "TSSE",
            "copyright" to "TCOP"
        )
        for ((key, value) in tags) {
            if (value.isBlank()) continue
            val frameId = textMap[key]
            if (frameId != null) {
                val payload = ByteArrayOutputStream().apply {
                    write(0x03) // UTF-8
                    write(value.toByteArray(StandardCharsets.UTF_8))
                }.toByteArray()
                writeId3v23Frame(frames, frameId, payload)
            } else if (key == "comment" || key == "lyrics") {
                val fid = if (key == "comment") "COMM" else "USLT"
                val payload = ByteArrayOutputStream().apply {
                    write(0x03) // UTF-8
                    write("eng".toByteArray(StandardCharsets.ISO_8859_1))
                    write(0x00) // empty short description
                    write(value.toByteArray(StandardCharsets.UTF_8))
                }.toByteArray()
                writeId3v23Frame(frames, fid, payload)
            }
        }
        val frameBytes = frames.toByteArray()
        val out = ByteArrayOutputStream()
        out.write("ID3".toByteArray(StandardCharsets.ISO_8859_1))
        out.write(0x04) // ID3v2.4 (native UTF-8 support!)
        out.write(0x00)
        out.write(0x00) // flags
        out.write(intToSyncSafe(frameBytes.size))
        out.write(frameBytes)
        return out.toByteArray()
    }

    private fun writeId3v23Frame(out: ByteArrayOutputStream, id: String, payload: ByteArray) {
        out.write(id.toByteArray(StandardCharsets.ISO_8859_1))
        out.write(intToSyncSafe(payload.size)) // syncsafe size for ID3v2.4
        out.write(0x00)
        out.write(0x00)
        out.write(payload)
    }

    private fun hasValidMp3AudioData(file: File): Boolean {
        val parsed = runCatching { parseMp3(file) }.getOrNull() ?: return false
        return file.length() > parsed.id3v2EndOffset
    }

    // ==================== FLAC (STREAMINFO + VORBIS_COMMENT + PICTURE) ====================

    private data class FlacBlock(
        val type: Int,
        val data: ByteArray
    )

    private fun inspectFlac(file: File, originalName: String): MetadataSnapshot {
        val fields = mutableListOf<MetadataField>()
        fields.add(MetadataField("file.name", "File Name", originalName, MetadataGroup.FILE_PROPERTIES, MetadataSource.DERIVED))
        fields.add(MetadataField("file.format", "Format", "FLAC Lossless Audio", MetadataGroup.FILE_PROPERTIES, MetadataSource.DERIVED))
        fields.add(MetadataField("file.size", "File Size", formatFileSize(file.length()), MetadataGroup.FILE_PROPERTIES, MetadataSource.DERIVED))

        val (blocks, _) = readFlacMetadataBlocks(file)
        val tags = LinkedHashMap<String, String>()
        var artworkBytes = 0

        for (block in blocks) {
            when (block.type) {
                0 -> { // STREAMINFO
                    if (block.data.size >= 18) {
                        val b10 = block.data[10].toInt() and 0xFF
                        val b11 = block.data[11].toInt() and 0xFF
                        val b12 = block.data[12].toInt() and 0xFF
                        val b13 = block.data[13].toInt() and 0xFF
                        val sampleRate = (b10 shl 12) or (b11 shl 4) or (b12 shr 4)
                        val channels = ((b12 shr 1) and 0x07) + 1
                        val bps = (((b12 and 0x01) shl 4) or (b13 shr 4)) + 1
                        fields.add(MetadataField("tech.samplerate", "Sample Rate", "$sampleRate Hz", MetadataGroup.TECHNICAL, MetadataSource.DERIVED))
                        fields.add(MetadataField("tech.channels", "Channels", "$channels ch ($bps-bit)", MetadataGroup.TECHNICAL, MetadataSource.DERIVED))
                    }
                }
                4 -> { // VORBIS_COMMENT
                    parseVorbisCommentPayload(block.data, tags)
                }
                6 -> { // PICTURE
                    artworkBytes += block.data.size
                }
            }
        }

        addAudioTagFields(tags, fields)
        if (artworkBytes > 0) {
            fields.add(
                MetadataField(
                    key = "audio.artwork",
                    label = "Embedded Picture Block",
                    value = "Present (${formatFileSize(artworkBytes.toLong())})",
                    group = MetadataGroup.EMBEDDED,
                    source = MetadataSource.EMBEDDED,
                    removable = true,
                    removalCategory = RemovalCategory.EMBEDDED_BLOCKS,
                    isExtended = true
                )
            )
        }

        return MetadataSnapshot(
            fileName = originalName,
            formatLabel = "FLAC",
            category = FileCategory.AUDIO,
            fileSizeBytes = file.length(),
            fields = fields
        )
    }

    private fun editFlac(inputFile: File, outputFile: File, request: MetadataEditRequest) {
        val (blocks, audioOffset) = readFlacMetadataBlocks(inputFile)
        val existingTags = LinkedHashMap<String, String>()
        blocks.filter { it.type == 4 }.forEach { parseVorbisCommentPayload(it.data, existingTags) }
        for ((k, v) in request.updates) {
            val tagKey = k.removePrefix("audio.")
            val trimmed = v.trim()
            if (trimmed.isEmpty()) existingTags.remove(tagKey) else existingTags[tagKey] = trimmed
        }

        val newBlocks = blocks.filter { it.type != 4 }.toMutableList()
        if (existingTags.isNotEmpty()) {
            newBlocks.add(FlacBlock(4, buildVorbisCommentPayload("", existingTags)))
        }
        writeFlacFile(inputFile, outputFile, newBlocks, audioOffset)
    }

    private fun removeFlac(inputFile: File, outputFile: File, options: RemovalOptions) {
        val (blocks, audioOffset) = readFlacMetadataBlocks(inputFile)
        val existingTags = LinkedHashMap<String, String>()
        blocks.filter { it.type == 4 }.forEach { parseVorbisCommentPayload(it.data, existingTags) }

        val keptTags = if (options.removeAllSupported) {
            emptyMap()
        } else {
            existingTags.filterKeys { !options.includes(audioTagRemovalCategory(it)) }
        }
        val stripPicture = options.removeAllSupported || options.includes(RemovalCategory.EMBEDDED_BLOCKS)

        val newBlocks = blocks.filter { block ->
            when (block.type) {
                4 -> false
                6 -> !stripPicture
                else -> true
            }
        }.toMutableList()

        if (keptTags.isNotEmpty()) {
            newBlocks.add(FlacBlock(4, buildVorbisCommentPayload("", keptTags)))
        }
        writeFlacFile(inputFile, outputFile, newBlocks, audioOffset)
    }

    private fun readFlacMetadataBlocks(file: File): Pair<List<FlacBlock>, Long> {
        RandomAccessFile(file, "r").use { raf ->
            val magic = ByteArray(4)
            raf.readFully(magic)
            if (String(magic, StandardCharsets.US_ASCII) != "fLaC") {
                throw IOException("Invalid FLAC file header.")
            }
            val blocks = mutableListOf<FlacBlock>()
            while (raf.filePointer < raf.length()) {
                val hdr = ByteArray(4)
                raf.readFully(hdr)
                val isLast = (hdr[0].toInt() and 0x80) != 0
                val type = hdr[0].toInt() and 0x7F
                val size = ((hdr[1].toInt() and 0xFF) shl 16) or ((hdr[2].toInt() and 0xFF) shl 8) or (hdr[3].toInt() and 0xFF)
                val data = ByteArray(size)
                if (size > 0) raf.readFully(data)
                blocks.add(FlacBlock(type, data))
                if (isLast) break
            }
            return blocks to raf.filePointer
        }
    }

    private fun writeFlacFile(inputFile: File, outputFile: File, blocks: List<FlacBlock>, audioOffset: Long) {
        BufferedOutputStream(FileOutputStream(outputFile), 32 * 1024).use { bos ->
            bos.write("fLaC".toByteArray(StandardCharsets.US_ASCII))
            blocks.forEachIndexed { idx, block ->
                val isLast = idx == blocks.lastIndex
                val firstByte = (if (isLast) 0x80 else 0x00) or (block.type and 0x7F)
                val sz = block.data.size
                bos.write(firstByte)
                bos.write((sz shr 16) and 0xFF)
                bos.write((sz shr 8) and 0xFF)
                bos.write(sz and 0xFF)
                bos.write(block.data)
            }
            RandomAccessFile(inputFile, "r").use { raf ->
                raf.seek(audioOffset)
                val buf = ByteArray(32 * 1024)
                var r: Int
                while (raf.read(buf).also { r = it } != -1) {
                    bos.write(buf, 0, r)
                }
            }
            bos.flush()
        }
    }

    private fun hasValidFlacHeader(file: File): Boolean = runCatching {
        val (blocks, _) = readFlacMetadataBlocks(file)
        blocks.any { it.type == 0 } // STREAMINFO present
    }.getOrDefault(false)

    // ==================== M4A (ISO-BMFF Audio) ====================

    private fun inspectM4a(file: File, originalName: String): MetadataSnapshot {
        val parsed = IsoBmffParser.inspect(file)
        val fields = mutableListOf<MetadataField>()
        fields.add(MetadataField("file.name", "File Name", originalName, MetadataGroup.FILE_PROPERTIES, MetadataSource.DERIVED))
        fields.add(MetadataField("file.format", "Format", "M4A Audio (MP4)", MetadataGroup.FILE_PROPERTIES, MetadataSource.DERIVED))
        fields.add(MetadataField("file.size", "File Size", formatFileSize(file.length()), MetadataGroup.FILE_PROPERTIES, MetadataSource.DERIVED))

        if (parsed.durationSeconds > 0.0) {
            val total = parsed.durationSeconds.toLong()
            fields.add(MetadataField("tech.duration", "Duration", String.format(java.util.Locale.US, "%d:%02d", total / 60, total % 60), MetadataGroup.TECHNICAL, MetadataSource.DERIVED))
        }
        IsoBmffParser.formatMacTimestamp(parsed.creationSecondsSince1904)?.let { ts ->
            fields.add(MetadataField("audio.creation_time", "Container Creation Time", ts, MetadataGroup.CREATION, MetadataSource.EMBEDDED, removable = true, removalCategory = RemovalCategory.TIMESTAMPS, isSensitive = true))
        }
        addAudioTagFields(parsed.tags, fields)
        if (parsed.hasArtwork) {
            fields.add(MetadataField("audio.artwork", "Embedded Cover Artwork", "Present (${formatFileSize(parsed.artworkSizeBytes.toLong())})", MetadataGroup.EMBEDDED, MetadataSource.EMBEDDED, removable = true, removalCategory = RemovalCategory.EMBEDDED_BLOCKS, isExtended = true))
        }

        return MetadataSnapshot(
            fileName = originalName,
            formatLabel = "M4A",
            category = FileCategory.AUDIO,
            fileSizeBytes = file.length(),
            fields = fields
        )
    }

    private fun editM4a(inputFile: File, outputFile: File, request: MetadataEditRequest) {
        val mapped = request.updates.entries.associate { (k, v) -> k.removePrefix("audio.") to v }
        IsoBmffParser.editTagsLossless(inputFile, outputFile, mapped)
    }

    private fun removeM4a(inputFile: File, outputFile: File, options: RemovalOptions) {
        IsoBmffParser.stripMetadataLossless(
            inputFile = inputFile,
            outputFile = outputFile,
            stripTags = options.removeAllSupported ||
                options.includes(RemovalCategory.AUTHOR_OWNERSHIP) ||
                options.includes(RemovalCategory.COMMENTS_TEXT) ||
                options.includes(RemovalCategory.SOFTWARE_ENCODER),
            stripLocation = options.includes(RemovalCategory.GPS_LOCATION),
            stripTimestamps = options.includes(RemovalCategory.TIMESTAMPS),
            stripArtwork = options.removeAllSupported || options.includes(RemovalCategory.EMBEDDED_BLOCKS)
        )
    }

    // ==================== OGG (Vorbis / Opus) ====================

    private data class OggPage(
        val version: Byte,
        val headerType: Byte,
        val granulePosition: Long,
        val serialNumber: Int,
        val pageSequence: Int,
        val payload: ByteArray
    )

    private fun inspectOgg(file: File, originalName: String): MetadataSnapshot {
        val fields = mutableListOf<MetadataField>()
        fields.add(MetadataField("file.name", "File Name", originalName, MetadataGroup.FILE_PROPERTIES, MetadataSource.DERIVED))
        fields.add(MetadataField("file.format", "Format", "OGG Audio", MetadataGroup.FILE_PROPERTIES, MetadataSource.DERIVED))
        fields.add(MetadataField("file.size", "File Size", formatFileSize(file.length()), MetadataGroup.FILE_PROPERTIES, MetadataSource.DERIVED))

        val pages = readOggPages(file, maxPages = 4)
        val tags = LinkedHashMap<String, String>()
        var codecLabel = "Ogg Audio"

        if (pages.isNotEmpty()) {
            val id = pages[0].payload
            if (id.size >= 16 && id[0] == 0x01.toByte() && String(id, 1, 6, StandardCharsets.US_ASCII) == "vorbis") {
                codecLabel = "Ogg Vorbis"
                val channels = id[11].toInt() and 0xFF
                val sampleRate = ByteBuffer.wrap(id, 12, 4).order(ByteOrder.LITTLE_ENDIAN).int
                fields.add(MetadataField("tech.codec", "Codec", codecLabel, MetadataGroup.TECHNICAL, MetadataSource.DERIVED))
                fields.add(MetadataField("tech.samplerate", "Sample Rate", "$sampleRate Hz ($channels ch)", MetadataGroup.TECHNICAL, MetadataSource.DERIVED))
            } else if (id.size >= 19 && String(id, 0, 8, StandardCharsets.US_ASCII) == "OpusHead") {
                codecLabel = "Ogg Opus"
                val channels = id[9].toInt() and 0xFF
                val sampleRate = ByteBuffer.wrap(id, 12, 4).order(ByteOrder.LITTLE_ENDIAN).int
                fields.add(MetadataField("tech.codec", "Codec", codecLabel, MetadataGroup.TECHNICAL, MetadataSource.DERIVED))
                fields.add(MetadataField("tech.samplerate", "Input Sample Rate", "$sampleRate Hz ($channels ch)", MetadataGroup.TECHNICAL, MetadataSource.DERIVED))
            }
        }

        if (pages.size >= 2) {
            val commentPayload = pages[1].payload
            when {
                commentPayload.size > 7 && commentPayload[0] == 0x03.toByte() &&
                    String(commentPayload, 1, 6, StandardCharsets.US_ASCII) == "vorbis" -> {
                    parseVorbisCommentPayload(commentPayload.copyOfRange(7, commentPayload.size), tags)
                }
                commentPayload.size > 8 &&
                    String(commentPayload, 0, 8, StandardCharsets.US_ASCII) == "OpusTags" -> {
                    parseVorbisCommentPayload(commentPayload.copyOfRange(8, commentPayload.size), tags)
                }
            }
        }

        addAudioTagFields(tags, fields)

        return MetadataSnapshot(
            fileName = originalName,
            formatLabel = "OGG",
            category = FileCategory.AUDIO,
            fileSizeBytes = file.length(),
            fields = fields
        )
    }

    private fun editOgg(inputFile: File, outputFile: File, request: MetadataEditRequest) {
        val current = inspectOgg(inputFile, inputFile.name)
        val merged = LinkedHashMap<String, String>()
        current.embeddedFields.forEach { f ->
            if (f.key.startsWith("audio.")) merged[f.key.removePrefix("audio.")] = f.value
        }
        for ((k, v) in request.updates) {
            val tagKey = k.removePrefix("audio.")
            val trimmed = v.trim()
            if (trimmed.isEmpty()) merged.remove(tagKey) else merged[tagKey] = trimmed
        }
        rewriteOggCommentPage(inputFile, outputFile, merged)
    }

    private fun removeOgg(inputFile: File, outputFile: File, options: RemovalOptions) {
        val current = inspectOgg(inputFile, inputFile.name)
        val kept = LinkedHashMap<String, String>()
        if (!options.removeAllSupported) {
            current.embeddedFields.forEach { f ->
                if (f.key.startsWith("audio.")) {
                    val tagKey = f.key.removePrefix("audio.")
                    if (!options.includes(audioTagRemovalCategory(tagKey))) {
                        kept[tagKey] = f.value
                    }
                }
            }
        }
        rewriteOggCommentPage(inputFile, outputFile, kept)
    }

    private fun rewriteOggCommentPage(inputFile: File, outputFile: File, tags: Map<String, String>) {
        val pages = readOggPages(inputFile, maxPages = Int.MAX_VALUE)
        if (pages.size < 2) throw IOException("Invalid or truncated OGG file.")

        val commentOrig = pages[1].payload
        val newCommentPayload = when {
            commentOrig.size > 7 && commentOrig[0] == 0x03.toByte() &&
                String(commentOrig, 1, 6, StandardCharsets.US_ASCII) == "vorbis" -> {
                ByteArrayOutputStream().apply {
                    write(0x03)
                    write("vorbis".toByteArray(StandardCharsets.US_ASCII))
                    write(buildVorbisCommentPayload("", tags))
                    write(0x01) // Vorbis framing bit
                }.toByteArray()
            }
            commentOrig.size > 8 &&
                String(commentOrig, 0, 8, StandardCharsets.US_ASCII) == "OpusTags" -> {
                ByteArrayOutputStream().apply {
                    write("OpusTags".toByteArray(StandardCharsets.US_ASCII))
                    write(buildVorbisCommentPayload("", tags))
                }.toByteArray()
            }
            else -> commentOrig
        }

        BufferedOutputStream(FileOutputStream(outputFile), 32 * 1024).use { bos ->
            pages.forEachIndexed { idx, page ->
                val p = if (idx == 1) page.copy(payload = newCommentPayload) else page
                writeOggPage(bos, p)
            }
            bos.flush()
        }
    }

    private fun readOggPages(file: File, maxPages: Int): List<OggPage> {
        val result = mutableListOf<OggPage>()
        BufferedInputStream(FileInputStream(file), 32 * 1024).use { bis ->
            while (result.size < maxPages) {
                val hdr = ImageMetadataEngine.readExactBytes(bis, 27) ?: break
                if (String(hdr, 0, 4, StandardCharsets.US_ASCII) != "OggS") break
                val version = hdr[4]
                val headerType = hdr[5]
                val bb = ByteBuffer.wrap(hdr).order(ByteOrder.LITTLE_ENDIAN)
                val granule = bb.getLong(6)
                val serial = bb.getInt(14)
                val seq = bb.getInt(18)
                val segCount = hdr[26].toInt() and 0xFF
                val segTable = ImageMetadataEngine.readExactBytes(bis, segCount) ?: break
                var payloadLen = 0
                for (b in segTable) payloadLen += (b.toInt() and 0xFF)
                val payload = ImageMetadataEngine.readExactBytes(bis, payloadLen) ?: break
                result.add(OggPage(version, headerType, granule, serial, seq, payload))
            }
        }
        return result
    }

    private fun writeOggPage(out: BufferedOutputStream, page: OggPage) {
        val segments = mutableListOf<Byte>()
        var remaining = page.payload.size
        while (remaining >= 255) {
            segments.add(255.toByte())
            remaining -= 255
        }
        segments.add(remaining.toByte())

        val rawPage = ByteArrayOutputStream()
        rawPage.write("OggS".toByteArray(StandardCharsets.US_ASCII))
        rawPage.write(page.version.toInt())
        rawPage.write(page.headerType.toInt())
        val meta = ByteBuffer.allocate(20).order(ByteOrder.LITTLE_ENDIAN).apply {
            putLong(page.granulePosition)
            putInt(page.serialNumber)
            putInt(page.pageSequence)
            putInt(0) // CRC placeholder
        }.array()
        rawPage.write(meta)
        rawPage.write(segments.size)
        rawPage.write(segments.toByteArray())
        rawPage.write(page.payload)

        val bytes = rawPage.toByteArray()
        val crc = computeOggCrc32(bytes)
        bytes[22] = (crc and 0xFF).toByte()
        bytes[23] = ((crc shr 8) and 0xFF).toByte()
        bytes[24] = ((crc shr 16) and 0xFF).toByte()
        bytes[25] = ((crc shr 24) and 0xFF).toByte()
        out.write(bytes)
    }

    private fun computeOggCrc32(data: ByteArray): Int {
        var crc = 0
        for (b in data) {
            crc = (crc shl 8) xor OGG_CRC_TABLE[((crc ushr 24) xor (b.toInt() and 0xFF)) and 0xFF]
        }
        return crc
    }

    private fun hasValidOggPages(file: File): Boolean = runCatching {
        readOggPages(file, maxPages = 2).size >= 2
    }.getOrDefault(false)

    // ==================== SHARED VORBIS / AUDIO TAG HELPERS ====================

    private fun parseVorbisCommentPayload(data: ByteArray, outTags: MutableMap<String, String>) {
        if (data.size < 8) return
        val bb = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
        val vendorLen = bb.int
        if (vendorLen < 0 || vendorLen > bb.remaining()) return
        val vendorBytes = ByteArray(vendorLen)
        bb.get(vendorBytes)
        val vendor = String(vendorBytes, StandardCharsets.UTF_8).trim()
        if (vendor.isNotBlank()) outTags["encoder"] = vendor

        if (bb.remaining() < 4) return
        val count = bb.int
        for (i in 0 until count.coerceAtMost(512)) {
            if (bb.remaining() < 4) break
            val entryLen = bb.int
            if (entryLen < 0 || entryLen > bb.remaining()) break
            val entryBytes = ByteArray(entryLen)
            bb.get(entryBytes)
            val entry = String(entryBytes, StandardCharsets.UTF_8)
            val eq = entry.indexOf('=')
            if (eq > 0 && eq < entry.length - 1) {
                val rawKey = entry.substring(0, eq).trim().uppercase()
                val value = entry.substring(eq + 1).trim()
                if (value.isNotBlank()) {
                    val normKey = when (rawKey) {
                        "TITLE" -> "title"
                        "ARTIST" -> "artist"
                        "ALBUM" -> "album"
                        "GENRE" -> "genre"
                        "DATE", "YEAR" -> "year"
                        "COMMENT", "DESCRIPTION" -> "comment"
                        "LYRICS", "UNSYNCEDLYRICS" -> "lyrics"
                        "ENCODER" -> "encoder"
                        "COPYRIGHT" -> "copyright"
                        else -> rawKey.lowercase()
                    }
                    outTags[normKey] = value
                }
            }
        }
    }

    private fun buildVorbisCommentPayload(vendor: String, tags: Map<String, String>): ByteArray {
        val out = ByteArrayOutputStream()
        val vendorBytes = vendor.toByteArray(StandardCharsets.UTF_8)
        out.write(ImageMetadataEngine.intToLeBytes(vendorBytes.size))
        out.write(vendorBytes)

        val entries = mutableListOf<ByteArray>()
        for ((key, value) in tags) {
            if (value.isBlank()) continue
            val vorbisKey = when (key) {
                "title" -> "TITLE"
                "artist" -> "ARTIST"
                "album" -> "ALBUM"
                "genre" -> "GENRE"
                "year" -> "DATE"
                "comment" -> "COMMENT"
                "lyrics" -> "LYRICS"
                "encoder" -> "ENCODER"
                "copyright" -> "COPYRIGHT"
                else -> key.uppercase()
            }
            entries.add("$vorbisKey=$value".toByteArray(StandardCharsets.UTF_8))
        }
        out.write(ImageMetadataEngine.intToLeBytes(entries.size))
        for (entry in entries) {
            out.write(ImageMetadataEngine.intToLeBytes(entry.size))
            out.write(entry)
        }
        return out.toByteArray()
    }

    private fun addAudioTagFields(tags: Map<String, String>, fields: MutableList<MetadataField>) {
        val order = listOf("title", "artist", "album", "genre", "year", "comment", "lyrics", "copyright", "encoder")
        val allKeys = (order + tags.keys).distinct()
        for (k in allKeys) {
            val v = tags[k]?.takeIf { it.isNotBlank() } ?: continue
            val (label, group, cat, editable, sensitive) = when (k) {
                "title" -> Tuple5("Title", MetadataGroup.BASIC, RemovalCategory.COMMENTS_TEXT, true, false)
                "artist" -> Tuple5("Artist", MetadataGroup.AUTHOR, RemovalCategory.AUTHOR_OWNERSHIP, true, true)
                "album" -> Tuple5("Album", MetadataGroup.BASIC, RemovalCategory.COMMENTS_TEXT, true, false)
                "genre" -> Tuple5("Genre", MetadataGroup.BASIC, RemovalCategory.COMMENTS_TEXT, true, false)
                "year" -> Tuple5("Year / Date", MetadataGroup.CREATION, RemovalCategory.TIMESTAMPS, true, false)
                "comment" -> Tuple5("Comment", MetadataGroup.EMBEDDED, RemovalCategory.COMMENTS_TEXT, true, false)
                "lyrics" -> Tuple5("Lyrics", MetadataGroup.EMBEDDED, RemovalCategory.COMMENTS_TEXT, true, false)
                "copyright" -> Tuple5("Copyright", MetadataGroup.AUTHOR, RemovalCategory.AUTHOR_OWNERSHIP, true, false)
                "encoder" -> Tuple5("Encoder", MetadataGroup.SOFTWARE, RemovalCategory.SOFTWARE_ENCODER, false, true)
                else -> Tuple5(k.replaceFirstChar { it.uppercase() }, MetadataGroup.EMBEDDED, RemovalCategory.EMBEDDED_BLOCKS, false, false)
            }
            fields.add(
                MetadataField(
                    key = "audio.$k",
                    label = label,
                    value = v,
                    group = group,
                    source = MetadataSource.EMBEDDED,
                    editable = editable,
                    removable = true,
                    removalCategory = cat,
                    isSensitive = sensitive,
                    isExtended = k == "lyrics" || k !in order
                )
            )
        }
    }

    private fun audioTagRemovalCategory(tagKey: String): RemovalCategory = when (tagKey) {
        "artist", "album_artist", "copyright" -> RemovalCategory.AUTHOR_OWNERSHIP
        "encoder" -> RemovalCategory.SOFTWARE_ENCODER
        "year" -> RemovalCategory.TIMESTAMPS
        else -> RemovalCategory.COMMENTS_TEXT
    }

    private fun syncSafeToInt(buf: ByteArray, offset: Int): Int =
        ((buf[offset].toInt() and 0x7F) shl 21) or
            ((buf[offset + 1].toInt() and 0x7F) shl 14) or
            ((buf[offset + 2].toInt() and 0x7F) shl 7) or
            (buf[offset + 3].toInt() and 0x7F)

    private fun intToSyncSafe(value: Int): ByteArray = byteArrayOf(
        ((value shr 21) and 0x7F).toByte(),
        ((value shr 14) and 0x7F).toByte(),
        ((value shr 7) and 0x7F).toByte(),
        (value and 0x7F).toByte()
    )

    private fun decodeId3Text(body: ByteArray, offset: Int, length: Int): String? {
        if (length <= 1) return null
        val enc = body[offset].toInt() and 0xFF
        val charset = when (enc) {
            0 -> StandardCharsets.ISO_8859_1
            1 -> StandardCharsets.UTF_16
            2 -> StandardCharsets.UTF_16BE
            3 -> StandardCharsets.UTF_8
            else -> StandardCharsets.UTF_8
        }
        return String(body, offset + 1, length - 1, charset)
            .replace("\u0000", "")
            .trim()
            .takeIf { it.isNotBlank() }
    }

    private fun decodeId3CommentOrLyrics(body: ByteArray, offset: Int, length: Int): String? {
        if (length <= 5) return null
        val enc = body[offset].toInt() and 0xFF
        val charset = when (enc) {
            0 -> StandardCharsets.ISO_8859_1
            1 -> StandardCharsets.UTF_16
            2 -> StandardCharsets.UTF_16BE
            3 -> StandardCharsets.UTF_8
            else -> StandardCharsets.UTF_8
        }
        // Skip encoding(1) + language(3) + short description up to null terminator
        var idx = offset + 4
        val end = offset + length
        if (enc == 1 || enc == 2) {
            while (idx + 1 < end && !(body[idx] == 0.toByte() && body[idx + 1] == 0.toByte())) idx += 2
            idx += 2
        } else {
            while (idx < end && body[idx] != 0.toByte()) idx++
            idx++
        }
        if (idx >= end) return null
        return String(body, idx, end - idx, charset)
            .replace("\u0000", "")
            .trim()
            .takeIf { it.isNotBlank() }
    }

    private data class Tuple5<A, B, C, D, E>(val a: A, val b: B, val c: C, val d: D, val e: E)

    companion object {
        private val OGG_CRC_TABLE: IntArray = IntArray(256) { i ->
            var r = i shl 24
            repeat(8) {
                r = if ((r and 0x80000000.toInt()) != 0) (r shl 1) xor 0x04C11DB7 else (r shl 1)
            }
            r
        }
    }
}
