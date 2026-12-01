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
 * Lossless ISO-BMFF / QuickTime container utility for MP4, MOV, and M4A.
 * Preserves all media tracks (video, audio, subtitles, chapters), rotation matrices,
 * and A/V sync without re-encoding a single sample.
 */
object IsoBmffParser {

    data class BoxHeader(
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
        val handlerType: String, // vide, soun, sbtl, text, tx3g, tmcd, etc.
        val handlerName: String,
        val widthPx: Int,
        val heightPx: Int,
        val rotationDegrees: Int,
        val language: String,
        val creationSecondsSince1904: Long
    )

    data class ContainerInspection(
        val majorBrand: String,
        val creationSecondsSince1904: Long,
        val modificationSecondsSince1904: Long,
        val durationSeconds: Double,
        val tracks: List<TrackSummary>,
        val hasChapters: Boolean,
        val hasArtwork: Boolean,
        val artworkSizeBytes: Int,
        val locationIso6709: String?,
        val tags: Map<String, String> // normalized tag key -> value
    )

    private const val MAX_MOOV_BYTES = 24 * 1024 * 1024 // Guard against malformed huge moov

    fun isIsoBmff(file: File): Boolean {
        if (!file.exists() || file.length() < 12) return false
        val head = ByteArray(12)
        FileInputStream(file).use { if (it.read(head) < 12) return false }
        val boxType = String(head, 4, 4, StandardCharsets.ISO_8859_1)
        return boxType in setOf("ftyp", "moov", "mdat", "free", "wide", "skip")
    }

    fun inspect(file: File): ContainerInspection {
        RandomAccessFile(file, "r").use { raf ->
            val fileLen = raf.length()
            val topBoxes = readChildBoxes(raf, 0L, fileLen)
            var majorBrand = ""
            var moovBytes: ByteArray? = null

            for (box in topBoxes) {
                if (box.type == "ftyp" && box.dataSize >= 4) {
                    val b = ByteArray(4)
                    raf.seek(box.dataOffset)
                    raf.readFully(b)
                    majorBrand = String(b, StandardCharsets.ISO_8859_1).trim()
                } else if (box.type == "moov") {
                    if (box.dataSize > MAX_MOOV_BYTES) {
                        throw IOException("MP4/MOV metadata header (moov) exceeds safe memory limit.")
                    }
                    moovBytes = ByteArray(box.dataSize.toInt())
                    raf.seek(box.dataOffset)
                    raf.readFully(moovBytes)
                }
            }

            if (moovBytes == null) {
                throw IOException("Invalid or truncated MP4/MOV/M4A file: missing 'moov' container.")
            }

            var creationTime = 0L
            var modTime = 0L
            var durationSec = 0.0
            val tracks = mutableListOf<TrackSummary>()
            val tags = LinkedHashMap<String, String>()
            var location: String? = null
            var hasChapters = false
            var hasArtwork = false
            var artworkSize = 0

            val moovChildren = parseMemBoxes(moovBytes, 0, moovBytes.size)
            for (child in moovChildren) {
                when (child.type) {
                    "mvhd" -> {
                        val parsed = parseMvhd(moovBytes, child.dataOffset.toInt(), child.dataSize.toInt())
                        creationTime = parsed.first
                        modTime = parsed.second
                        durationSec = parsed.third
                    }
                    "trak" -> {
                        val track = parseTrak(moovBytes, child.dataOffset.toInt(), child.endOffset.toInt())
                        if (track != null) {
                            tracks.add(track)
                            if (track.handlerType == "text" || track.handlerName.contains("chapter", ignoreCase = true)) {
                                hasChapters = true
                            }
                        }
                    }
                    "udta" -> {
                        val udtaRes = parseUdta(moovBytes, child.dataOffset.toInt(), child.endOffset.toInt(), tags)
                        if (udtaRes.location != null) location = udtaRes.location
                        if (udtaRes.hasChapters) hasChapters = true
                        if (udtaRes.hasArtwork) {
                            hasArtwork = true
                            artworkSize = udtaRes.artworkSize
                        }
                    }
                    "meta" -> {
                        val metaRes = parseMetaBox(moovBytes, child.dataOffset.toInt(), child.endOffset.toInt(), tags)
                        if (metaRes.location != null) location = metaRes.location
                        if (metaRes.hasArtwork) {
                            hasArtwork = true
                            artworkSize = metaRes.artworkSize
                        }
                    }
                }
            }

            return ContainerInspection(
                majorBrand = majorBrand,
                creationSecondsSince1904 = creationTime,
                modificationSecondsSince1904 = modTime,
                durationSeconds = durationSec,
                tracks = tracks,
                hasChapters = hasChapters,
                hasArtwork = hasArtwork,
                artworkSizeBytes = artworkSize,
                locationIso6709 = location,
                tags = tags
            )
        }
    }

    /**
     * Lossless in-place metadata stripping on a copied file:
     * Replaces stripped udta/meta/location boxes inside moov with valid 'free' padding boxes
     * of the exact same size so mdat byte offsets (stco/co64) NEVER shift!
     */
    fun stripMetadataLossless(
        inputFile: File,
        outputFile: File,
        stripTags: Boolean,
        stripLocation: Boolean,
        stripTimestamps: Boolean,
        stripArtwork: Boolean,
        keepTagKeys: Set<String> = emptySet()
    ) {
        // First copy raw file streams safely (bounded 32KB buffer)
        FileInputStream(inputFile).use { input ->
            FileOutputStream(outputFile).use { output ->
                val buf = ByteArray(32 * 1024)
                var r: Int
                while (input.read(buf).also { r = it } != -1) {
                    output.write(buf, 0, r)
                }
                output.flush()
            }
        }

        RandomAccessFile(outputFile, "rw").use { raf ->
            val topBoxes = readChildBoxes(raf, 0L, raf.length())
            val moov = topBoxes.firstOrNull { it.type == "moov" }
                ?: throw IOException("Missing 'moov' atom in MP4/MOV/M4A file.")

            val moovChildren = readChildBoxes(raf, moov.dataOffset, moov.endOffset)
            for (child in moovChildren) {
                when (child.type) {
                    "mvhd" -> {
                        if (stripTimestamps) zeroMvhdOrMdhdTimestamps(raf, child)
                    }
                    "trak" -> {
                        if (stripTimestamps) {
                            val trakChildren = readChildBoxes(raf, child.dataOffset, child.endOffset)
                            for (tc in trakChildren) {
                                if (tc.type == "tkhd") zeroTkhdTimestamps(raf, tc)
                                if (tc.type == "mdia") {
                                    val mdiaChildren = readChildBoxes(raf, tc.dataOffset, tc.endOffset)
                                    mdiaChildren.firstOrNull { it.type == "mdhd" }?.let {
                                        zeroMvhdOrMdhdTimestamps(raf, it)
                                    }
                                }
                            }
                        }
                    }
                    "udta" -> {
                        if (stripTags && stripLocation && stripArtwork && keepTagKeys.isEmpty()) {
                            overwriteBoxWithFree(raf, child)
                        } else {
                            // Selective strip inside udta children
                            val udtaChildren = readChildBoxes(raf, child.dataOffset, child.endOffset)
                            for (uc in udtaChildren) {
                                val isLocAtom = uc.type == "\u00A9xyz" || uc.type == "loci"
                                if (isLocAtom && stripLocation) {
                                    overwriteBoxWithFree(raf, uc)
                                } else if (uc.type == "meta" && (stripTags || stripArtwork)) {
                                    overwriteBoxWithFree(raf, uc)
                                } else if (!isLocAtom && uc.type != "chpl" && stripTags) {
                                    overwriteBoxWithFree(raf, uc)
                                }
                            }
                        }
                    }
                    "meta" -> {
                        if (stripTags || stripLocation || stripArtwork) {
                            overwriteBoxWithFree(raf, child)
                        }
                    }
                }
            }
        }
    }

    /**
     * Lossless tag editing for MP4/MOV/M4A:
     * Rebuilds moov/udta/meta/ilst with updated tags and accurately shifts stco/co64 chunk offsets
     * whenever moov precedes mdat and changes byte size!
     */
    fun editTagsLossless(
        inputFile: File,
        outputFile: File,
        updatedTags: Map<String, String>
    ) {
        val existing = inspect(inputFile)
        val merged = LinkedHashMap(existing.tags)
        for ((k, v) in updatedTags) {
            val trimmed = v.trim()
            if (trimmed.isEmpty()) merged.remove(k) else merged[k] = trimmed
        }

        RandomAccessFile(inputFile, "r").use { raf ->
            val fileLen = raf.length()
            val topBoxes = readChildBoxes(raf, 0L, fileLen)
            val moovBox = topBoxes.firstOrNull { it.type == "moov" }
                ?: throw IOException("Missing 'moov' box.")
            val mdatBox = topBoxes.firstOrNull { it.type == "mdat" }

            val moovOrig = ByteArray(moovBox.dataSize.toInt())
            raf.seek(moovBox.dataOffset)
            raf.readFully(moovOrig)

            // Rebuild moov payload: keep all non-udta/non-meta children intact, append new udta
            val moovChildren = parseMemBoxes(moovOrig, 0, moovOrig.size)
            val newMoovBody = ByteArrayOutputStream()
            for (child in moovChildren) {
                if (child.type != "udta" && child.type != "meta") {
                    newMoovBody.write(moovOrig, child.offset.toInt(), child.size.toInt())
                }
            }
            if (merged.isNotEmpty() || existing.locationIso6709 != null) {
                val udtaBytes = buildUdtaBox(merged, existing.locationIso6709)
                newMoovBody.write(udtaBytes)
            }

            var newMoovPayload = newMoovBody.toByteArray()
            val newMoovTotalSize = 8L + newMoovPayload.size
            val delta = newMoovTotalSize - moovBox.size

            // If moov comes before mdat and size changed, adjust every stco / co64 chunk offset inside moov!
            if (mdatBox != null && moovBox.offset < mdatBox.offset && delta != 0L) {
                newMoovPayload = shiftChunkOffsetsInMoov(newMoovPayload, delta)
            }

            // Stream all top-level boxes to outputFile cleanly
            FileOutputStream(outputFile).use { fos ->
                for (box in topBoxes) {
                    if (box.type == "moov") {
                        fos.write(intToBeBytes(8 + newMoovPayload.size))
                        fos.write("moov".toByteArray(StandardCharsets.ISO_8859_1))
                        fos.write(newMoovPayload)
                    } else {
                        copyRange(raf, box.offset, box.size, fos)
                    }
                }
                fos.flush()
            }
        }
    }

    private fun buildUdtaBox(tags: Map<String, String>, locationIso6709: String?): ByteArray {
        val ilstBody = ByteArrayOutputStream()
        for ((key, value) in tags) {
            val atomName = tagKeyToAtom(key) ?: continue
            val valBytes = value.toByteArray(StandardCharsets.UTF_8)
            // 'data' box: 4 size + 4 'data' + 4 type(1=UTF-8) + 4 locale(0) + value
            val dataSize = 16 + valBytes.size
            val itemSize = 8 + dataSize
            ilstBody.write(intToBeBytes(itemSize))
            ilstBody.write(atomName.toByteArray(StandardCharsets.ISO_8859_1))
            ilstBody.write(intToBeBytes(dataSize))
            ilstBody.write("data".toByteArray(StandardCharsets.ISO_8859_1))
            ilstBody.write(intToBeBytes(1)) // UTF-8
            ilstBody.write(intToBeBytes(0)) // locale
            ilstBody.write(valBytes)
        }

        val ilstPayload = ilstBody.toByteArray()
        val udtaBody = ByteArrayOutputStream()

        if (ilstPayload.isNotEmpty()) {
            // hdlr box inside meta (33 bytes)
            val hdlr = ByteArrayOutputStream().apply {
                write(intToBeBytes(33))
                write("hdlr".toByteArray(StandardCharsets.ISO_8859_1))
                write(intToBeBytes(0)) // version/flags
                write(intToBeBytes(0)) // pre_defined
                write("mdir".toByteArray(StandardCharsets.ISO_8859_1))
                write("appl".toByteArray(StandardCharsets.ISO_8859_1))
                write(intToBeBytes(0))
                write(intToBeBytes(0))
                write(0) // null terminator
            }.toByteArray()

            val ilstBox = ByteArrayOutputStream().apply {
                write(intToBeBytes(8 + ilstPayload.size))
                write("ilst".toByteArray(StandardCharsets.ISO_8859_1))
                write(ilstPayload)
            }.toByteArray()

            val metaSize = 12 + hdlr.size + ilstBox.size // 8 header + 4 fullbox version/flags
            udtaBody.write(intToBeBytes(metaSize))
            udtaBody.write("meta".toByteArray(StandardCharsets.ISO_8859_1))
            udtaBody.write(intToBeBytes(0))
            udtaBody.write(hdlr)
            udtaBody.write(ilstBox)
        }

        if (!locationIso6709.isNullOrBlank()) {
            val locBytes = locationIso6709.toByteArray(StandardCharsets.UTF_8)
            val boxSize = 8 + 4 + locBytes.size
            udtaBody.write(intToBeBytes(boxSize))
            udtaBody.write("\u00A9xyz".toByteArray(StandardCharsets.ISO_8859_1))
            udtaBody.write((locBytes.size shr 8) and 0xFF)
            udtaBody.write(locBytes.size and 0xFF)
            udtaBody.write(0x15)
            udtaBody.write(0xC7)
            udtaBody.write(locBytes)
        }

        val udtaPayload = udtaBody.toByteArray()
        return ByteArrayOutputStream().apply {
            write(intToBeBytes(8 + udtaPayload.size))
            write("udta".toByteArray(StandardCharsets.ISO_8859_1))
            write(udtaPayload)
        }.toByteArray()
    }

    private fun shiftChunkOffsetsInMoov(moovPayload: ByteArray, delta: Long): ByteArray {
        val copy = moovPayload.copyOf()
        shiftOffsetsRecursive(copy, 0, copy.size, delta)
        return copy
    }

    private fun shiftOffsetsRecursive(buf: ByteArray, start: Int, end: Int, delta: Long) {
        val containers = setOf("trak", "mdia", "minf", "stbl", "edts")
        val boxes = parseMemBoxes(buf, start, end)
        for (box in boxes) {
            val dStart = box.dataOffset.toInt()
            val dEnd = box.endOffset.toInt()
            when (box.type) {
                in containers -> shiftOffsetsRecursive(buf, dStart, dEnd, delta)
                "stco" -> {
                    if (dStart + 8 <= dEnd) {
                        val bb = ByteBuffer.wrap(buf, dStart, dEnd - dStart).order(ByteOrder.BIG_ENDIAN)
                        bb.int // version + flags
                        val count = bb.int
                        for (i in 0 until count) {
                            if (bb.remaining() < 4) break
                            val pos = bb.position()
                            val oldVal = bb.int.toLong() and 0xFFFFFFFFL
                            val newVal = (oldVal + delta).coerceAtLeast(0L)
                            bb.putInt(pos, newVal.toInt())
                            bb.position(pos + 4)
                        }
                    }
                }
                "co64" -> {
                    if (dStart + 8 <= dEnd) {
                        val bb = ByteBuffer.wrap(buf, dStart, dEnd - dStart).order(ByteOrder.BIG_ENDIAN)
                        bb.int // version + flags
                        val count = bb.int
                        for (i in 0 until count) {
                            if (bb.remaining() < 8) break
                            val pos = bb.position()
                            val oldVal = bb.long
                            val newVal = (oldVal + delta).coerceAtLeast(0L)
                            bb.putLong(pos, newVal)
                            bb.position(pos + 8)
                        }
                    }
                }
            }
        }
    }

    private fun overwriteBoxWithFree(raf: RandomAccessFile, box: BoxHeader) {
        if (box.size < 8) return
        raf.seek(box.offset + 4)
        raf.write("free".toByteArray(StandardCharsets.ISO_8859_1))
        val zeros = ByteArray(4096)
        var remaining = box.dataSize
        raf.seek(box.dataOffset)
        while (remaining > 0) {
            val chunk = minOf(remaining, zeros.size.toLong()).toInt()
            raf.write(zeros, 0, chunk)
            remaining -= chunk
        }
    }

    private fun zeroMvhdOrMdhdTimestamps(raf: RandomAccessFile, box: BoxHeader) {
        if (box.dataSize < 12) return
        raf.seek(box.dataOffset)
        val version = raf.read()
        raf.seek(box.dataOffset + 4)
        if (version == 1 && box.dataSize >= 20) {
            raf.write(ByteArray(16)) // 8-byte creation + 8-byte mod
        } else if (version == 0 && box.dataSize >= 12) {
            raf.write(ByteArray(8)) // 4-byte creation + 4-byte mod
        }
    }

    private fun zeroTkhdTimestamps(raf: RandomAccessFile, box: BoxHeader) {
        zeroMvhdOrMdhdTimestamps(raf, box)
    }

    private data class UdtaParseResult(
        val location: String?,
        val hasChapters: Boolean,
        val hasArtwork: Boolean,
        val artworkSize: Int
    )

    private fun parseUdta(buf: ByteArray, start: Int, end: Int, tags: MutableMap<String, String>): UdtaParseResult {
        var location: String? = null
        var hasChapters = false
        var hasArtwork = false
        var artworkSize = 0

        val children = parseMemBoxes(buf, start, end)
        for (c in children) {
            when (c.type) {
                "\u00A9xyz" -> {
                    val str = readQuickTimeString(buf, c.dataOffset.toInt(), c.dataSize.toInt())
                    if (str.isNotBlank()) location = str
                }
                "chpl" -> hasChapters = true
                "meta" -> {
                    val res = parseMetaBox(buf, c.dataOffset.toInt(), c.endOffset.toInt(), tags)
                    if (res.location != null) location = res.location
                    if (res.hasArtwork) {
                        hasArtwork = true
                        artworkSize = res.artworkSize
                    }
                }
                else -> {
                    val normalizedKey = atomToTagKey(c.type)
                    if (normalizedKey != null) {
                        val str = readQuickTimeString(buf, c.dataOffset.toInt(), c.dataSize.toInt())
                        if (str.isNotBlank()) tags[normalizedKey] = str
                    }
                }
            }
        }
        return UdtaParseResult(location, hasChapters, hasArtwork, artworkSize)
    }

    private fun parseMetaBox(buf: ByteArray, start: Int, end: Int, tags: MutableMap<String, String>): UdtaParseResult {
        var location: String? = null
        var hasArtwork = false
        var artworkSize = 0
        // ISO meta box has 4-byte version/flags; QuickTime meta box may not
        val innerStart = if (start + 12 <= end) {
            val probe = String(buf, start + 4, 4, StandardCharsets.ISO_8859_1)
            if (probe in setOf("hdlr", "keys", "ilst")) start else start + 4
        } else start

        val children = parseMemBoxes(buf, innerStart, end)
        val qtKeys = mutableListOf<String>()

        children.firstOrNull { it.type == "keys" }?.let { keysBox ->
            val ks = keysBox.dataOffset.toInt()
            val ke = keysBox.endOffset.toInt()
            if (ks + 8 <= ke) {
                val bb = ByteBuffer.wrap(buf, ks, ke - ks).order(ByteOrder.BIG_ENDIAN)
                bb.int // version/flags
                val count = bb.int
                for (i in 0 until count) {
                    if (bb.remaining() < 8) break
                    val kSize = bb.int
                    val ns = ByteArray(4)
                    bb.get(ns)
                    val strLen = (kSize - 8).coerceIn(0, bb.remaining())
                    val kBytes = ByteArray(strLen)
                    bb.get(kBytes)
                    qtKeys.add(String(kBytes, StandardCharsets.UTF_8))
                }
            }
        }

        children.firstOrNull { it.type == "ilst" }?.let { ilst ->
            val items = parseMemBoxes(buf, ilst.dataOffset.toInt(), ilst.endOffset.toInt())
            for (item in items) {
                val dataBoxes = parseMemBoxes(buf, item.dataOffset.toInt(), item.endOffset.toInt())
                val dataBox = dataBoxes.firstOrNull { it.type == "data" } ?: continue
                val dStart = dataBox.dataOffset.toInt()
                val dSize = dataBox.dataSize.toInt()
                if (dSize <= 8) continue
                val payloadStart = dStart + 8
                val payloadLen = dSize - 8

                if (item.type == "covr") {
                    hasArtwork = true
                    artworkSize = payloadLen
                    continue
                }

                // Check QuickTime indexed key (when item type is 1-based index into qtKeys)
                val keyIndex = ByteBuffer.wrap(item.type.toByteArray(StandardCharsets.ISO_8859_1)).order(ByteOrder.BIG_ENDIAN).int
                val qtKeyName = if (keyIndex in 1..qtKeys.size) qtKeys[keyIndex - 1] else null

                val textValue = String(buf, payloadStart, payloadLen, StandardCharsets.UTF_8).trim('\u0000', ' ')
                if (textValue.isBlank()) continue

                if (qtKeyName != null) {
                    if (qtKeyName.contains("location", ignoreCase = true)) {
                        location = textValue
                    } else {
                        val normKey = normalizeQtKey(qtKeyName)
                        tags[normKey] = textValue
                    }
                } else {
                    val normKey = atomToTagKey(item.type)
                    if (normKey != null) {
                        tags[normKey] = textValue
                    } else if (item.type == "\u00A9xyz") {
                        location = textValue
                    }
                }
            }
        }

        return UdtaParseResult(location, false, hasArtwork, artworkSize)
    }

    private fun parseMvhd(buf: ByteArray, start: Int, size: Int): Triple<Long, Long, Double> {
        if (size < 20) return Triple(0L, 0L, 0.0)
        val bb = ByteBuffer.wrap(buf, start, size).order(ByteOrder.BIG_ENDIAN)
        val version = bb.get().toInt() and 0xFF
        bb.position(bb.position() + 3)
        return if (version == 1 && size >= 32) {
            val creation = bb.long
            val mod = bb.long
            val timescale = bb.int.toLong() and 0xFFFFFFFFL
            val duration = bb.long
            val sec = if (timescale > 0) duration.toDouble() / timescale else 0.0
            Triple(creation, mod, sec)
        } else {
            val creation = bb.int.toLong() and 0xFFFFFFFFL
            val mod = bb.int.toLong() and 0xFFFFFFFFL
            val timescale = bb.int.toLong() and 0xFFFFFFFFL
            val duration = bb.int.toLong() and 0xFFFFFFFFL
            val sec = if (timescale > 0) duration.toDouble() / timescale else 0.0
            Triple(creation, mod, sec)
        }
    }

    private fun parseTrak(buf: ByteArray, start: Int, end: Int): TrackSummary? {
        val children = parseMemBoxes(buf, start, end)
        var width = 0
        var height = 0
        var rotation = 0
        var creation = 0L
        var handlerType = "unkn"
        var handlerName = ""
        var language = "und"

        children.firstOrNull { it.type == "tkhd" }?.let { tkhd ->
            val ts = tkhd.dataOffset.toInt()
            val sz = tkhd.dataSize.toInt()
            if (sz >= 84) {
                val bb = ByteBuffer.wrap(buf, ts, sz).order(ByteOrder.BIG_ENDIAN)
                val version = bb.get().toInt() and 0xFF
                bb.position(bb.position() + 3)
                if (version == 1 && sz >= 96) {
                    creation = bb.long
                    bb.long // mod
                    bb.int // trackId
                    bb.int // reserved
                    bb.long // duration
                } else {
                    creation = bb.int.toLong() and 0xFFFFFFFFL
                    bb.int // mod
                    bb.int // trackId
                    bb.int // reserved
                    bb.int // duration
                }
                bb.position(bb.position() + 16) // reserved + layer + alt + volume + reserved
                // 3x3 matrix (9 ints, 16.16 fixed point)
                val a = bb.int.toDouble() / 65536.0
                val b = bb.int.toDouble() / 65536.0
                bb.int
                val c = bb.int.toDouble() / 65536.0
                val d = bb.int.toDouble() / 65536.0
                bb.position(bb.position() + 16)
                width = (bb.int ushr 16)
                height = (bb.int ushr 16)
                val angle = Math.toDegrees(kotlin.math.atan2(b, a)).toInt()
                rotation = ((angle % 360) + 360) % 360
                if (rotation !in setOf(0, 90, 180, 270) && c == 0.0 && d == 0.0) rotation = 0
            }
        }

        children.firstOrNull { it.type == "mdia" }?.let { mdia ->
            val mChildren = parseMemBoxes(buf, mdia.dataOffset.toInt(), mdia.endOffset.toInt())
            mChildren.firstOrNull { it.type == "mdhd" }?.let { mdhd ->
                val ms = mdhd.dataOffset.toInt()
                val msz = mdhd.dataSize.toInt()
                if (msz >= 22) {
                    val bb = ByteBuffer.wrap(buf, ms, msz).order(ByteOrder.BIG_ENDIAN)
                    val version = bb.get().toInt() and 0xFF
                    bb.position(if (version == 1) 32 else 20)
                    if (bb.remaining() >= 2) {
                        val langBits = bb.short.toInt() and 0xFFFF
                        val c1 = ((langBits shr 10) and 0x1F) + 0x60
                        val c2 = ((langBits shr 5) and 0x1F) + 0x60
                        val c3 = (langBits and 0x1F) + 0x60
                        language = "${c1.toChar()}${c2.toChar()}${c3.toChar()}"
                    }
                }
            }
            mChildren.firstOrNull { it.type == "hdlr" }?.let { hdlr ->
                val hs = hdlr.dataOffset.toInt()
                val hsz = hdlr.dataSize.toInt()
                if (hsz >= 12) {
                    handlerType = String(buf, hs + 8, 4, StandardCharsets.ISO_8859_1)
                    if (hsz > 24) {
                        handlerName = String(buf, hs + 24, hsz - 24, StandardCharsets.UTF_8)
                            .trim('\u0000', ' ')
                    }
                }
            }
        }

        return TrackSummary(
            handlerType = handlerType,
            handlerName = handlerName,
            widthPx = width,
            heightPx = height,
            rotationDegrees = rotation,
            language = language,
            creationSecondsSince1904 = creation
        )
    }

    private fun readChildBoxes(raf: RandomAccessFile, start: Long, end: Long): List<BoxHeader> {
        val result = mutableListOf<BoxHeader>()
        var pos = start
        val header = ByteArray(8)
        while (pos + 8 <= end) {
            raf.seek(pos)
            if (raf.read(header) < 8) break
            val size32 = ByteBuffer.wrap(header, 0, 4).order(ByteOrder.BIG_ENDIAN).int.toLong() and 0xFFFFFFFFL
            val type = String(header, 4, 4, StandardCharsets.ISO_8859_1)
            var headerSize = 8
            val boxSize = when (size32) {
                0L -> end - pos
                1L -> {
                    if (pos + 16 > end) break
                    val ext = ByteArray(8)
                    raf.readFully(ext)
                    headerSize = 16
                    ByteBuffer.wrap(ext).order(ByteOrder.BIG_ENDIAN).long
                }
                else -> size32
            }
            if (boxSize < headerSize || pos + boxSize > end) break
            result.add(BoxHeader(type, pos, boxSize, headerSize))
            pos += boxSize
        }
        return result
    }

    private fun parseMemBoxes(buf: ByteArray, start: Int, end: Int): List<BoxHeader> {
        val result = mutableListOf<BoxHeader>()
        var pos = start
        while (pos + 8 <= end) {
            val size32 = ByteBuffer.wrap(buf, pos, 4).order(ByteOrder.BIG_ENDIAN).int.toLong() and 0xFFFFFFFFL
            val type = String(buf, pos + 4, 4, StandardCharsets.ISO_8859_1)
            var headerSize = 8
            val boxSize = when (size32) {
                0L -> (end - pos).toLong()
                1L -> {
                    if (pos + 16 > end) break
                    headerSize = 16
                    ByteBuffer.wrap(buf, pos + 8, 8).order(ByteOrder.BIG_ENDIAN).long
                }
                else -> size32
            }
            if (boxSize < headerSize || pos + boxSize > end) break
            result.add(BoxHeader(type, pos.toLong(), boxSize, headerSize))
            pos += boxSize.toInt()
        }
        return result
    }

    private fun readQuickTimeString(buf: ByteArray, start: Int, len: Int): String {
        if (len <= 0) return ""
        if (len >= 4) {
            val strLen = ((buf[start].toInt() and 0xFF) shl 8) or (buf[start + 1].toInt() and 0xFF)
            if (strLen in 1..(len - 4)) {
                return String(buf, start + 4, strLen, StandardCharsets.UTF_8).trim('\u0000', ' ')
            }
        }
        return String(buf, start, len, StandardCharsets.UTF_8).trim('\u0000', ' ')
    }

    private fun copyRange(raf: RandomAccessFile, offset: Long, length: Long, fos: FileOutputStream) {
        raf.seek(offset)
        val buf = ByteArray(32 * 1024)
        var remaining = length
        while (remaining > 0) {
            val toRead = minOf(remaining, buf.size.toLong()).toInt()
            val r = raf.read(buf, 0, toRead)
            if (r == -1) break
            fos.write(buf, 0, r)
            remaining -= r
        }
    }

    fun formatMacTimestamp(secondsSince1904: Long): String? {
        if (secondsSince1904 <= 0L) return null
        val epochSeconds = secondsSince1904 - 2082844800L
        if (epochSeconds <= 0L) return null
        val df = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss 'UTC'", java.util.Locale.US).apply {
            timeZone = java.util.TimeZone.getTimeZone("UTC")
        }
        return df.format(java.util.Date(epochSeconds * 1000L))
    }

    private fun atomToTagKey(atom: String): String? = when (atom) {
        "\u00A9nam" -> "title"
        "\u00A9ART" -> "artist"
        "aART" -> "album_artist"
        "\u00A9alb" -> "album"
        "\u00A9gen" -> "genre"
        "\u00A9day" -> "year"
        "\u00A9cmt" -> "comment"
        "\u00A9too" -> "encoder"
        "\u00A9lyr" -> "lyrics"
        "desc" -> "description"
        "cprt" -> "copyright"
        else -> null
    }

    private fun tagKeyToAtom(key: String): String? = when (key) {
        "title" -> "\u00A9nam"
        "artist" -> "\u00A9ART"
        "album_artist" -> "aART"
        "album" -> "\u00A9alb"
        "genre" -> "\u00A9gen"
        "year" -> "\u00A9day"
        "comment" -> "\u00A9cmt"
        "encoder" -> "\u00A9too"
        "lyrics" -> "\u00A9lyr"
        "description" -> "desc"
        "copyright" -> "cprt"
        else -> null
    }

    private fun normalizeQtKey(qtKey: String): String = when {
        qtKey.endsWith(".make", ignoreCase = true) -> "device_make"
        qtKey.endsWith(".model", ignoreCase = true) -> "device_model"
        qtKey.endsWith(".software", ignoreCase = true) -> "encoder"
        qtKey.endsWith(".creationdate", ignoreCase = true) -> "year"
        qtKey.endsWith(".author", ignoreCase = true) -> "artist"
        qtKey.endsWith(".title", ignoreCase = true) -> "title"
        qtKey.endsWith(".comment", ignoreCase = true) -> "comment"
        qtKey.endsWith(".description", ignoreCase = true) -> "description"
        qtKey.endsWith(".copyright", ignoreCase = true) -> "copyright"
        else -> qtKey.substringAfterLast('.')
    }

    private fun intToBeBytes(v: Int): ByteArray = byteArrayOf(
        ((v shr 24) and 0xFF).toByte(),
        ((v shr 16) and 0xFF).toByte(),
        ((v shr 8) and 0xFF).toByte(),
        (v and 0xFF).toByte()
    )
}
