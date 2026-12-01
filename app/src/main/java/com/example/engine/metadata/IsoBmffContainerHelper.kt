package com.example.engine.metadata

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
 * Safe ISO Base Media File Format (MP4, MOV, M4A) box parser and lossless metadata rewriter.
 *
 * Design guarantees:
 * - Never transcodes or modifies `mdat` media samples.
 * - Preserves all tracks (video, audio, subtitles, chapters) and rotation matrices.
 * - Uses exact-size `free` padding when removing metadata so `mdat` offsets do not shift,
 *   and updates `stco`/`co64` chunk offset tables accurately whenever `moov` grows before `mdat`.
 */
object IsoBmffContainerHelper {

    data class BoxSpan(
        val type: String,
        val offset: Long,
        val size: Long,
        val headerSize: Int
    ) {
        val dataOffset: Long get() = offset + headerSize
        val dataSize: Long get() = (size - headerSize).coerceAtLeast(0L)
        val endOffset: Long get() = offset + size
    }

    data class TrackSummary(
        val trackId: Int,
        val handlerType: String, // vide, soun, text/sbtl/subt, chap, etc.
        val handlerName: String,
        val rotationDegrees: Int,
        val width: Int,
        val height: Int,
        val language: String,
        val creationTimeSeconds: Long
    )

    data class ParsedContainer(
        val majorBrand: String,
        val creationTimeSeconds: Long,
        val modificationTimeSeconds: Long,
        val durationSeconds: Double,
        val tracks: List<TrackSummary>,
        val hasChapters: Boolean,
        val hasSubtitles: Boolean,
        val locationIso6709: String?,
        val tags: Map<String, String>, // atom key e.g. "©nam", "©ART", "©alb", "©day", "©cmt", "©too", "©gen", "©lyr", "desc", "cprt", "covr"
        val hasArtwork: Boolean
    )

    private const val MAC_EPOCH_OFFSET_SECONDS = 2_082_844_800L // 1904-01-01 to 1970-01-01

    fun isValidIsoBmff(file: File): Boolean {
        if (!file.exists() || file.length() < 16) return false
        return runCatching {
            RandomAccessFile(file, "r").use { raf ->
                val boxes = readTopLevelBoxes(raf)
                boxes.any { it.type == "ftyp" } && boxes.any { it.type == "moov" }
            }
        }.getOrDefault(false)
    }

    fun parse(file: File): ParsedContainer {
        RandomAccessFile(file, "r").use { raf ->
            val topBoxes = readTopLevelBoxes(raf)
            var majorBrand = ""
            var mvhdCreate = 0L
            var mvhdMod = 0L
            var durationSec = 0.0
            val tracks = mutableListOf<TrackSummary>()
            val tags = LinkedHashMap<String, String>()
            var location: String? = null
            var hasChapters = false
            var hasArtwork = false

            val ftyp = topBoxes.firstOrNull { it.type == "ftyp" }
            if (ftyp != null && ftyp.dataSize >= 4) {
                raf.seek(ftyp.dataOffset)
                val b = ByteArray(4)
                raf.readFully(b)
                majorBrand = String(b, StandardCharsets.US_ASCII).trim()
            }

            val moov = topBoxes.firstOrNull { it.type == "moov" }
                ?: throw IOException("Missing 'moov' atom: file is not a valid MP4/MOV/M4A container.")

            val moovChildren = readChildBoxes(raf, moov.dataOffset, moov.endOffset)
            for (child in moovChildren) {
                when (child.type) {
                    "mvhd" -> {
                        val mvhd = parseMvhd(raf, child)
                        mvhdCreate = mvhd.first
                        mvhdMod = mvhd.second
                        durationSec = mvhd.third
                    }
                    "trak" -> {
                        parseTrack(raf, child)?.let { tracks.add(it) }
                    }
                    "udta" -> {
                        parseUdta(raf, child, tags, onLocation = { location = it }, onChapters = { hasChapters = true }, onArtwork = { hasArtwork = true })
                    }
                    "meta" -> {
                        parseMetaBox(raf, child, tags, onLocation = { location = it }, onArtwork = { hasArtwork = true })
                    }
                }
            }

            val hasSubtitles = tracks.any {
                it.handlerType in setOf("sbtl", "subt", "text", "tx3g", "clcp")
            }
            if (tracks.any { it.handlerName.contains("chapter", ignoreCase = true) }) {
                hasChapters = true
            }

            return ParsedContainer(
                majorBrand = majorBrand,
                creationTimeSeconds = mvhdCreate,
                modificationTimeSeconds = mvhdMod,
                durationSeconds = durationSec,
                tracks = tracks,
                hasChapters = hasChapters,
                hasSubtitles = hasSubtitles,
                locationIso6709 = location,
                tags = tags,
                hasArtwork = hasArtwork
            )
        }
    }

    /**
     * Losslessly removes selected metadata from an MP4/MOV/M4A file without re-encoding media streams.
     * Replaces removed metadata atoms with exact-size `free` boxes so `mdat` offsets never move!
     */
    fun stripMetadataLossless(
        inputFile: File,
        outputFile: File,
        stripTags: Boolean,
        stripLocation: Boolean,
        stripTimestamps: Boolean,
        stripArtwork: Boolean,
        keepKeys: Set<String> = emptySet()
    ) {
        if (inputFile.canonicalPath != outputFile.canonicalPath) {
            inputFile.copyTo(outputFile, overwrite = true)
        }

        RandomAccessFile(outputFile, "rw").use { raf ->
            val topBoxes = readTopLevelBoxes(raf)
            val moov = topBoxes.firstOrNull { it.type == "moov" }
                ?: throw IOException("Invalid container: missing 'moov' box.")

            val moovChildren = readChildBoxes(raf, moov.dataOffset, moov.endOffset)
            for (child in moovChildren) {
                when (child.type) {
                    "mvhd" -> if (stripTimestamps) zeroMvhdTimestamps(raf, child)
                    "trak" -> if (stripTimestamps) zeroTrackTimestamps(raf, child)
                    "udta" -> {
                        if (stripTags && stripLocation && stripArtwork && keepKeys.isEmpty()) {
                            // Preserve chpl (chapter list) if present inside udta, otherwise convert udta to free box
                            val udtaChildren = readChildBoxes(raf, child.dataOffset, child.endOffset)
                            val hasChpl = udtaChildren.any { it.type == "chpl" }
                            if (!hasChpl) {
                                overwriteBoxWithFree(raf, child)
                            } else {
                                for (uChild in udtaChildren) {
                                    if (uChild.type != "chpl") {
                                        overwriteBoxWithFree(raf, uChild)
                                    }
                                }
                            }
                        } else {
                            // Selective strip inside udta
                            val udtaChildren = readChildBoxes(raf, child.dataOffset, child.endOffset)
                            for (uChild in udtaChildren) {
                                when {
                                    uChild.type == "\u00A9xyz" && stripLocation -> overwriteBoxWithFree(raf, uChild)
                                    uChild.type == "meta" -> stripInsideMetaBox(raf, uChild, stripTags, stripLocation, stripArtwork, keepKeys)
                                    uChild.type.startsWith("\u00A9") && stripTags && uChild.type !in keepKeys -> overwriteBoxWithFree(raf, uChild)
                                }
                            }
                        }
                    }
                    "meta" -> {
                        if (stripTags && stripLocation && stripArtwork && keepKeys.isEmpty()) {
                            overwriteBoxWithFree(raf, child)
                        } else {
                            stripInsideMetaBox(raf, child, stripTags, stripLocation, stripArtwork, keepKeys)
                        }
                    }
                }
            }
        }
    }

    /**
     * Losslessly edits/writes iTunes-style metadata tags in `moov/udta/meta/ilst`,
     * adjusting `stco`/`co64` chunk offsets accurately if `moov` appears before `mdat` and changes size!
     */
    fun editTagsLossless(
        inputFile: File,
        outputFile: File,
        updatedTags: Map<String, String>
    ) {
        val parsed = parse(inputFile)
        val merged = LinkedHashMap(parsed.tags)
        for ((atomKey, value) in updatedTags) {
            val trimmed = value.trim()
            if (trimmed.isEmpty()) merged.remove(atomKey) else merged[atomKey] = trimmed
        }

        val fileBytes = RandomAccessFile(inputFile, "r").use { raf ->
            val topBoxes = readTopLevelBoxes(raf)
            val moov = topBoxes.firstOrNull { it.type == "moov" }
                ?: throw IOException("Invalid container: missing 'moov' box.")
            val mdat = topBoxes.firstOrNull { it.type == "mdat" }
            val moovBeforeMdat = mdat != null && moov.offset < mdat.offset

            // Read original moov children except udta (keeping chpl if present)
            val moovChildren = readChildBoxes(raf, moov.dataOffset, moov.endOffset)
            val preservedMoovChildren = ByteArrayOutputStream()
            var preservedChpl: ByteArray? = null

            for (child in moovChildren) {
                if (child.type == "udta") {
                    val udtaChildren = readChildBoxes(raf, child.dataOffset, child.endOffset)
                    val chpl = udtaChildren.firstOrNull { it.type == "chpl" }
                    if (chpl != null && chpl.size <= 2 * 1024 * 1024) {
                        preservedChpl = readRawBytes(raf, chpl.offset, chpl.size.toInt())
                    }
                } else {
                    if (child.size > 32 * 1024 * 1024) {
                        throw IOException("Container 'moov' atom exceeds safe in-memory editing bound.")
                    }
                    preservedMoovChildren.write(readRawBytes(raf, child.offset, child.size.toInt()))
                }
            }

            // Build fresh udta -> meta -> hdlr + ilst (+ preserved chpl if any)
            val newUdtaBytes = if (merged.isNotEmpty() || preservedChpl != null) {
                val udtaContent = ByteArrayOutputStream()
                if (preservedChpl != null) udtaContent.write(preservedChpl)
                if (merged.isNotEmpty()) udtaContent.write(buildMetaAtom(merged))
                wrapBox("udta", udtaContent.toByteArray())
            } else {
                ByteArray(0)
            }

            val newMoovPayload = ByteArrayOutputStream().apply {
                write(preservedMoovChildren.toByteArray())
                write(newUdtaBytes)
            }.toByteArray()

            val newMoovBox = wrapBox("moov", newMoovPayload)
            val delta = newMoovBox.size.toLong() - moov.size
            val adjustedMoovBox = if (moovBeforeMdat && delta != 0L) {
                adjustChunkOffsetsInMoov(newMoovBox, delta)
            } else {
                newMoovBox
            }

            // Stream top-level boxes cleanly to outputFile without loading mdat into RAM!
            FileOutputStream(outputFile).use { fos ->
                for (box in topBoxes) {
                    if (box.type == "moov") {
                        fos.write(adjustedMoovBox)
                    } else {
                        copyRange(raf, box.offset, box.size, fos)
                    }
                }
                fos.flush()
            }
            Unit
        }
        return fileBytes
    }

    private fun buildMetaAtom(tags: Map<String, String>): ByteArray {
        // hdlr box for 'mdir'/'appl'
        val hdlrBody = ByteArrayOutputStream().apply {
            write(ByteArray(4)) // version/flags
            write(ByteArray(4)) // pre_defined
            write("mdir".toByteArray(StandardCharsets.US_ASCII))
            write("appl".toByteArray(StandardCharsets.US_ASCII))
            write(ByteArray(8)) // reserved
            write(0) // empty name
        }.toByteArray()
        val hdlrBox = wrapBox("hdlr", hdlrBody)

        // ilst items
        val ilstContent = ByteArrayOutputStream()
        for ((atomKey, value) in tags) {
            if (atomKey == "covr" || atomKey.length != 4) continue
            val textBytes = value.toByteArray(StandardCharsets.UTF_8)
            val dataBody = ByteArrayOutputStream().apply {
                write(byteArrayOf(0, 0, 0, 1)) // UTF-8 indicator
                write(ByteArray(4)) // locale
                write(textBytes)
            }.toByteArray()
            val dataBox = wrapBox("data", dataBody)
            ilstContent.write(wrapBoxLatin1(atomKey, dataBox))
        }
        val ilstBox = wrapBox("ilst", ilstContent.toByteArray())

        // meta is a FullBox (4 bytes version/flags = 0)
        val metaBody = ByteArrayOutputStream().apply {
            write(ByteArray(4))
            write(hdlrBox)
            write(ilstBox)
        }.toByteArray()
        return wrapBox("meta", metaBody)
    }

    /**
     * Adjusts all `stco` (32-bit) and `co64` (64-bit) chunk offset entries inside a `moov` byte buffer.
     */
    private fun adjustChunkOffsetsInMoov(moovBytes: ByteArray, delta: Long): ByteArray {
        val result = moovBytes.copyOf()
        val bb = ByteBuffer.wrap(result).order(ByteOrder.BIG_ENDIAN)
        adjustBoxesRecursive(bb, 8, result.size, delta)
        return result
    }

    private fun adjustBoxesRecursive(bb: ByteBuffer, start: Int, end: Int, delta: Long) {
        var pos = start
        while (pos + 8 <= end) {
            val size = bb.getInt(pos).toLong() and 0xFFFFFFFFL
            if (size < 8 || pos + size > end) break
            val type = String(bb.array(), pos + 4, 4, StandardCharsets.ISO_8859_1)
            val boxEnd = (pos + size).toInt()
            when (type) {
                "trak", "mdia", "minf", "stbl", "edts" -> {
                    adjustBoxesRecursive(bb, pos + 8, boxEnd, delta)
                }
                "stco" -> {
                    if (pos + 16 <= boxEnd) {
                        val count = bb.getInt(pos + 12)
                        var entryPos = pos + 16
                        for (i in 0 until count) {
                            if (entryPos + 4 > boxEnd) break
                            val oldOffset = bb.getInt(entryPos).toLong() and 0xFFFFFFFFL
                            bb.putInt(entryPos, (oldOffset + delta).toInt())
                            entryPos += 4
                        }
                    }
                }
                "co64" -> {
                    if (pos + 16 <= boxEnd) {
                        val count = bb.getInt(pos + 12)
                        var entryPos = pos + 16
                        for (i in 0 until count) {
                            if (entryPos + 8 > boxEnd) break
                            val oldOffset = bb.getLong(entryPos)
                            bb.putLong(entryPos, oldOffset + delta)
                            entryPos += 8
                        }
                    }
                }
            }
            pos = boxEnd
        }
    }

    private fun readTopLevelBoxes(raf: RandomAccessFile): List<BoxSpan> =
        readChildBoxes(raf, 0L, raf.length())

    private fun readChildBoxes(raf: RandomAccessFile, startOffset: Long, endOffset: Long): List<BoxSpan> {
        val boxes = mutableListOf<BoxSpan>()
        var pos = startOffset
        val header = ByteArray(8)
        while (pos + 8 <= endOffset) {
            raf.seek(pos)
            if (raf.read(header) != 8) break
            val bb = ByteBuffer.wrap(header).order(ByteOrder.BIG_ENDIAN)
            var size = bb.int.toLong() and 0xFFFFFFFFL
            val type = String(header, 4, 4, StandardCharsets.ISO_8859_1)
            var headerSize = 8
            if (size == 1L) {
                if (pos + 16 > endOffset) break
                val ext = ByteArray(8)
                raf.readFully(ext)
                size = ByteBuffer.wrap(ext).order(ByteOrder.BIG_ENDIAN).long
                headerSize = 16
            } else if (size == 0L) {
                size = endOffset - pos
            }
            if (size < headerSize || pos + size > endOffset) break
            boxes.add(BoxSpan(type, pos, size, headerSize))
            pos += size
        }
        return boxes
    }

    private fun parseMvhd(raf: RandomAccessFile, box: BoxSpan): Triple<Long, Long, Double> {
        if (box.dataSize < 24) return Triple(0L, 0L, 0.0)
        raf.seek(box.dataOffset)
        val version = raf.read()
        raf.skipBytes(3) // flags
        return if (version == 1 && box.dataSize >= 36) {
            val create = raf.readLong()
            val mod = raf.readLong()
            val timescale = raf.readInt().toLong() and 0xFFFFFFFFL
            val duration = raf.readLong()
            val sec = if (timescale > 0) duration.toDouble() / timescale.toDouble() else 0.0
            Triple(create, mod, sec)
        } else {
            val create = raf.readInt().toLong() and 0xFFFFFFFFL
            val mod = raf.readInt().toLong() and 0xFFFFFFFFL
            val timescale = raf.readInt().toLong() and 0xFFFFFFFFL
            val duration = raf.readInt().toLong() and 0xFFFFFFFFL
            val sec = if (timescale > 0) duration.toDouble() / timescale.toDouble() else 0.0
            Triple(create, mod, sec)
        }
    }

    private fun parseTrack(raf: RandomAccessFile, trakBox: BoxSpan): TrackSummary? {
        val children = readChildBoxes(raf, trakBox.dataOffset, trakBox.endOffset)
        var trackId = 0
        var rotation = 0
        var width = 0
        var height = 0
        var createSec = 0L
        var handlerType = ""
        var handlerName = ""
        var language = ""

        children.firstOrNull { it.type == "tkhd" }?.let { tkhd ->
            if (tkhd.dataSize >= 80) {
                raf.seek(tkhd.dataOffset)
                val version = raf.read()
                raf.skipBytes(3)
                if (version == 1) {
                    createSec = raf.readLong()
                    raf.skipBytes(8) // mod
                    trackId = raf.readInt()
                    raf.skipBytes(4 + 8) // reserved + duration
                } else {
                    createSec = raf.readInt().toLong() and 0xFFFFFFFFL
                    raf.skipBytes(4) // mod
                    trackId = raf.readInt()
                    raf.skipBytes(4 + 4) // reserved + duration
                }
                raf.skipBytes(8 + 2 + 2 + 2 + 2) // reserved + layer + altGroup + volume + reserved
                // 3x3 transformation matrix (9 x 32-bit fixed point)
                val a = raf.readInt()
                val b = raf.readInt()
                raf.skipBytes(4)
                val c = raf.readInt()
                val d = raf.readInt()
                raf.skipBytes(16)
                rotation = matrixToRotation(a, b, c, d)
                width = (raf.readInt() ushr 16) and 0xFFFF
                height = (raf.readInt() ushr 16) and 0xFFFF
            }
        }

        children.firstOrNull { it.type == "mdia" }?.let { mdia ->
            val mdiaChildren = readChildBoxes(raf, mdia.dataOffset, mdia.endOffset)
            mdiaChildren.firstOrNull { it.type == "mdhd" }?.let { mdhd ->
                if (mdhd.dataSize >= 22) {
                    raf.seek(mdhd.dataOffset)
                    val ver = raf.read()
                    raf.skipBytes(3)
                    if (ver == 1) raf.skipBytes(8 + 8 + 4 + 8) else raf.skipBytes(4 + 4 + 4 + 4)
                    val langBits = raf.readUnsignedShort()
                    language = decodeIso639Language(langBits)
                }
            }
            mdiaChildren.firstOrNull { it.type == "hdlr" }?.let { hdlr ->
                if (hdlr.dataSize >= 12) {
                    raf.seek(hdlr.dataOffset + 8)
                    val hBytes = ByteArray(4)
                    raf.readFully(hBytes)
                    handlerType = String(hBytes, StandardCharsets.US_ASCII)
                    val nameOffset = hdlr.dataOffset + 24
                    if (nameOffset < hdlr.endOffset) {
                        val nameLen = minOf((hdlr.endOffset - nameOffset).toInt(), 128)
                        val nameBytes = ByteArray(nameLen)
                        raf.seek(nameOffset)
                        raf.readFully(nameBytes)
                        handlerName = String(nameBytes, StandardCharsets.UTF_8).trim('\u0000', ' ')
                    }
                }
            }
        }

        if (handlerType.isBlank()) return null
        return TrackSummary(
            trackId = trackId,
            handlerType = handlerType,
            handlerName = handlerName,
            rotationDegrees = rotation,
            width = width,
            height = height,
            language = language,
            creationTimeSeconds = createSec
        )
    }

    private fun parseUdta(
        raf: RandomAccessFile,
        udta: BoxSpan,
        tags: MutableMap<String, String>,
        onLocation: (String) -> Unit,
        onChapters: () -> Unit,
        onArtwork: () -> Unit
    ) {
        val children = readChildBoxes(raf, udta.dataOffset, udta.endOffset)
        for (child in children) {
            when {
                child.type == "meta" -> parseMetaBox(raf, child, tags, onLocation, onArtwork)
                child.type == "chpl" -> onChapters()
                child.type == "\u00A9xyz" -> {
                    val str = readQuickTimeTextPayload(raf, child)
                    if (!str.isNullOrBlank()) onLocation(str)
                }
                child.type.startsWith("\u00A9") -> {
                    val str = readQuickTimeTextPayload(raf, child)
                    if (!str.isNullOrBlank()) tags[child.type] = str
                }
            }
        }
    }

    private fun parseMetaBox(
        raf: RandomAccessFile,
        meta: BoxSpan,
        tags: MutableMap<String, String>,
        onLocation: (String) -> Unit,
        onArtwork: () -> Unit
    ) {
        // ISO-BMFF `meta` is a FullBox (+4 version/flags), whereas older QuickTime `meta` starts immediately with child boxes
        val childrenOffset = if (meta.dataSize >= 12) {
            raf.seek(meta.dataOffset + 4)
            val probe = ByteArray(4)
            raf.readFully(probe)
            val probeType = String(probe, StandardCharsets.US_ASCII)
            if (probeType in setOf("hdlr", "keys", "ilst")) meta.dataOffset else meta.dataOffset + 4
        } else meta.dataOffset

        val children = readChildBoxes(raf, childrenOffset, meta.endOffset)
        val qtKeys = mutableListOf<String>()

        children.firstOrNull { it.type == "keys" }?.let { keysBox ->
            if (keysBox.dataSize >= 8) {
                raf.seek(keysBox.dataOffset + 4) // skip version/flags
                val count = raf.readInt().coerceIn(0, 256)
                for (i in 0 until count) {
                    if (raf.filePointer + 8 > keysBox.endOffset) break
                    val kSize = raf.readInt()
                    val ns = ByteArray(4)
                    raf.readFully(ns)
                    val strLen = (kSize - 8).coerceIn(0, 256)
                    val kBytes = ByteArray(strLen)
                    if (strLen > 0) raf.readFully(kBytes)
                    qtKeys.add(String(kBytes, StandardCharsets.UTF_8))
                }
            }
        }

        children.firstOrNull { it.type == "ilst" }?.let { ilst ->
            val items = readChildBoxes(raf, ilst.dataOffset, ilst.endOffset)
            for (item in items) {
                if (item.type == "covr") {
                    onArtwork()
                    continue
                }
                val itemChildren = readChildBoxes(raf, item.dataOffset, item.endOffset)
                val dataBox = itemChildren.firstOrNull { it.type == "data" } ?: continue
                if (dataBox.dataSize <= 8) continue
                raf.seek(dataBox.dataOffset)
                val dataType = raf.readInt()
                raf.skipBytes(4) // locale
                val valLen = (dataBox.dataSize - 8).toInt().coerceIn(0, 64 * 1024)
                val valBytes = ByteArray(valLen)
                raf.readFully(valBytes)

                // dataType 1 = UTF-8 text, 2 = UTF-16
                val text = when (dataType) {
                    1 -> String(valBytes, StandardCharsets.UTF_8).trim('\u0000', ' ')
                    2 -> String(valBytes, StandardCharsets.UTF_16BE).trim('\u0000', ' ')
                    else -> null
                } ?: continue

                if (text.isBlank()) continue

                // Check QuickTime indexed key (item.type is 1-based big-endian int)
                val qtIndex = ByteBuffer.wrap(item.type.toByteArray(StandardCharsets.ISO_8859_1))
                    .order(ByteOrder.BIG_ENDIAN).int
                if (qtKeys.isNotEmpty() && qtIndex in 1..qtKeys.size) {
                    val qtKey = qtKeys[qtIndex - 1]
                    if (qtKey.contains("location", ignoreCase = true)) {
                        onLocation(text)
                    } else {
                        tags[qtKey] = text
                    }
                } else if (item.type == "\u00A9xyz") {
                    onLocation(text)
                } else {
                    tags[item.type] = text
                }
            }
        }
    }

    private fun stripInsideMetaBox(
        raf: RandomAccessFile,
        meta: BoxSpan,
        stripTags: Boolean,
        stripLocation: Boolean,
        stripArtwork: Boolean,
        keepKeys: Set<String>
    ) {
        val childrenOffset = if (meta.dataSize >= 12) {
            raf.seek(meta.dataOffset + 4)
            val probe = ByteArray(4)
            raf.readFully(probe)
            val probeType = String(probe, StandardCharsets.US_ASCII)
            if (probeType in setOf("hdlr", "keys", "ilst")) meta.dataOffset else meta.dataOffset + 4
        } else meta.dataOffset

        val children = readChildBoxes(raf, childrenOffset, meta.endOffset)
        val ilst = children.firstOrNull { it.type == "ilst" } ?: return
        val items = readChildBoxes(raf, ilst.dataOffset, ilst.endOffset)
        for (item in items) {
            val shouldStrip = when {
                item.type == "covr" -> stripArtwork
                item.type == "\u00A9xyz" -> stripLocation
                item.type in keepKeys -> false
                else -> stripTags
            }
            if (shouldStrip) {
                overwriteBoxWithFree(raf, item)
            }
        }
    }

    private fun overwriteBoxWithFree(raf: RandomAccessFile, box: BoxSpan) {
        if (box.size < 8) return
        raf.seek(box.offset + 4)
        raf.write("free".toByteArray(StandardCharsets.US_ASCII))
        // Zero payload bytes in bounded chunks so no sensitive strings linger in slack space!
        var remaining = box.size - box.headerSize
        val zeros = ByteArray(16 * 1024)
        raf.seek(box.dataOffset)
        while (remaining > 0) {
            val toWrite = minOf(remaining, zeros.size.toLong()).toInt()
            raf.write(zeros, 0, toWrite)
            remaining -= toWrite
        }
    }

    private fun zeroMvhdTimestamps(raf: RandomAccessFile, mvhd: BoxSpan) {
        if (mvhd.dataSize < 12) return
        raf.seek(mvhd.dataOffset)
        val version = raf.read()
        raf.seek(mvhd.dataOffset + 4)
        if (version == 1) {
            raf.writeLong(0L)
            raf.writeLong(0L)
        } else {
            raf.writeInt(0)
            raf.writeInt(0)
        }
    }

    private fun zeroTrackTimestamps(raf: RandomAccessFile, trak: BoxSpan) {
        val children = readChildBoxes(raf, trak.dataOffset, trak.endOffset)
        children.firstOrNull { it.type == "tkhd" }?.let { tkhd ->
            if (tkhd.dataSize >= 12) {
                raf.seek(tkhd.dataOffset)
                val ver = raf.read()
                raf.seek(tkhd.dataOffset + 4)
                if (ver == 1) {
                    raf.writeLong(0L); raf.writeLong(0L)
                } else {
                    raf.writeInt(0); raf.writeInt(0)
                }
            }
        }
        children.firstOrNull { it.type == "mdia" }?.let { mdia ->
            val mChildren = readChildBoxes(raf, mdia.dataOffset, mdia.endOffset)
            mChildren.firstOrNull { it.type == "mdhd" }?.let { mdhd ->
                if (mdhd.dataSize >= 12) {
                    raf.seek(mdhd.dataOffset)
                    val ver = raf.read()
                    raf.seek(mdhd.dataOffset + 4)
                    if (ver == 1) {
                        raf.writeLong(0L); raf.writeLong(0L)
                    } else {
                        raf.writeInt(0); raf.writeInt(0)
                    }
                }
            }
        }
    }

    private fun readQuickTimeTextPayload(raf: RandomAccessFile, box: BoxSpan): String? {
        if (box.dataSize < 4 || box.dataSize > 4096) return null
        raf.seek(box.dataOffset)
        val strLen = raf.readUnsignedShort()
        raf.skipBytes(2) // language
        if (strLen <= 0 || strLen > box.dataSize - 4) return null
        val bytes = ByteArray(strLen)
        raf.readFully(bytes)
        return String(bytes, StandardCharsets.UTF_8).trim('\u0000', ' ')
    }

    private fun readRawBytes(raf: RandomAccessFile, offset: Long, length: Int): ByteArray {
        val out = ByteArray(length)
        raf.seek(offset)
        raf.readFully(out)
        return out
    }

    private fun copyRange(raf: RandomAccessFile, offset: Long, length: Long, fos: FileOutputStream) {
        raf.seek(offset)
        val buf = ByteArray(32 * 1024)
        var remaining = length
        while (remaining > 0) {
            val toRead = minOf(remaining, buf.size.toLong()).toInt()
            val r = raf.read(buf, 0, toRead)
            if (r <= 0) break
            fos.write(buf, 0, r)
            remaining -= r
        }
    }

    private fun wrapBox(type: String, payload: ByteArray): ByteArray =
        wrapBoxLatin1(type, payload)

    private fun wrapBoxLatin1(type: String, payload: ByteArray): ByteArray {
        val totalSize = 8 + payload.size
        val out = ByteArray(totalSize)
        ByteBuffer.wrap(out, 0, 4).order(ByteOrder.BIG_ENDIAN).putInt(totalSize)
        val typeBytes = type.toByteArray(StandardCharsets.ISO_8859_1)
        System.arraycopy(typeBytes, 0, out, 4, 4)
        System.arraycopy(payload, 0, out, 8, payload.size)
        return out
    }

    fun formatMacEpochSeconds(macSeconds: Long): String? {
        if (macSeconds <= 0L) return null
        val unixSeconds = macSeconds - MAC_EPOCH_OFFSET_SECONDS
        if (unixSeconds <= 0L) return null
        val sdf = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss 'UTC'", java.util.Locale.US).apply {
            timeZone = java.util.TimeZone.getTimeZone("UTC")
        }
        return sdf.format(java.util.Date(unixSeconds * 1000L))
    }

    private fun matrixToRotation(a: Int, b: Int, c: Int, d: Int): Int {
        val fa = a / 65536.0
        val fb = b / 65536.0
        return when {
            fa == 0.0 && fb > 0.5 -> 90
            fa < -0.5 && fb == 0.0 -> 180
            fa == 0.0 && fb < -0.5 -> 270
            else -> 0
        }
    }

    private fun decodeIso639Language(bits: Int): String {
        val c1 = ((bits shr 10) and 0x1F) + 0x60
        val c2 = ((bits shr 5) and 0x1F) + 0x60
        val c3 = (bits and 0x1F) + 0x60
        if (c1 in 'a'.code..'z'.code && c2 in 'a'.code..'z'.code && c3 in 'a'.code..'z'.code) {
            return "${c1.toChar()}${c2.toChar()}${c3.toChar()}"
        }
        return ""
    }
}
