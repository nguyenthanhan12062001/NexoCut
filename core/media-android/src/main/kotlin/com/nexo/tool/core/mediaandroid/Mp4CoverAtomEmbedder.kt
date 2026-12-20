package com.nexo.tool.core.mediaandroid

import com.nexo.tool.core.nativeengine.NexoCoreEngine
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.charset.StandardCharsets

/**
 * Injects an ISO-BMFF / QuickTime `udta -> meta -> hdlr + ilst -> covr -> data` box into an MP4
 * file's `moov` container cleanly. Supports both trailing `moov` (`ftyp -> mdat -> moov`) and
 * fast-start leading `moov` (`ftyp -> moov -> mdat` with automatic `stco`/`co64` offset shifting).
 */
object Mp4CoverAtomEmbedder {

    private data class TopLevelBox(
        val type: String,
        val offset: Long,
        val size: Long,
        val headerSize: Int
    )

    fun injectCoverAtom(
        mp4File: File,
        coverMimeType: String,
        coverBytes: ByteArray,
        coreEngine: NexoCoreEngine
    ): Boolean {
        if (!mp4File.exists() || coverBytes.isEmpty()) return false
        val udtaBox = coreEngine.buildMp4UdtaCoverBox(coverMimeType, coverBytes).getOrNull()
            ?.takeIf { it.isNotEmpty() } ?: return false

        val fileLength = mp4File.length()
        if (fileLength < 16L) return false

        val boxes = readTopLevelBoxes(mp4File, fileLength)
        val moovBox = boxes.firstOrNull { it.type == "moov" } ?: return false
        if (moovBox.size > 64L * 1024L * 1024L || moovBox.headerSize != 8) return false

        val oldMoovBytes = ByteArray(moovBox.size.toInt())
        RandomAccessFile(mp4File, "r").use { raf ->
            raf.seek(moovBox.offset)
            raf.readFully(oldMoovBytes)
        }

        val rebuiltMoov = rebuildMoovWithUdta(oldMoovBytes, udtaBox) ?: return false
        val sizeDelta = rebuiltMoov.size.toLong() - moovBox.size
        val firstMdatOffset = boxes.firstOrNull { it.type == "mdat" }?.offset ?: Long.MAX_VALUE
        val moovPrecedesMdat = moovBox.offset < firstMdatOffset
        val isMoovAtEof = (moovBox.offset + moovBox.size) == fileLength

        if (moovPrecedesMdat && sizeDelta != 0L) {
            shiftChunkOffsetsInBox(rebuiltMoov, 8, rebuiltMoov.size, firstMdatOffset, sizeDelta)
        }

        if (!moovPrecedesMdat && isMoovAtEof) {
            RandomAccessFile(mp4File, "rw").use { raf ->
                raf.seek(moovBox.offset)
                raf.write(rebuiltMoov)
                raf.setLength(moovBox.offset + rebuiltMoov.size.toLong())
            }
            return true
        }

        val tmpFile = File(mp4File.parentFile, "${mp4File.name}.covrtmp")
        if (tmpFile.exists()) tmpFile.delete()
        try {
            FileInputStream(mp4File).use { input ->
                FileOutputStream(tmpFile).use { output ->
                    copyExact(input, output, moovBox.offset)
                    output.write(rebuiltMoov)
                    skipExact(input, moovBox.size)
                    copyExact(input, output, fileLength - (moovBox.offset + moovBox.size))
                }
            }
            if (!tmpFile.renameTo(mp4File)) {
                tmpFile.copyTo(mp4File, overwrite = true)
                tmpFile.delete()
            }
            return true
        } catch (_: Throwable) {
            tmpFile.delete()
            return false
        }
    }

    private fun readTopLevelBoxes(file: File, fileLength: Long): List<TopLevelBox> {
        val result = mutableListOf<TopLevelBox>()
        RandomAccessFile(file, "r").use { raf ->
            var pos = 0L
            val hdr = ByteArray(16)
            while (pos + 8L <= fileLength) {
                raf.seek(pos)
                raf.readFully(hdr, 0, 8)
                val size32 = readUInt32(hdr, 0)
                val type = String(hdr, 4, 4, StandardCharsets.ISO_8859_1)
                val headerSize: Int
                val boxSize: Long
                when (size32) {
                    0L -> {
                        headerSize = 8
                        boxSize = fileLength - pos
                    }
                    1L -> {
                        if (pos + 16L > fileLength) break
                        raf.readFully(hdr, 8, 8)
                        headerSize = 16
                        boxSize = readInt64(hdr, 8)
                    }
                    else -> {
                        headerSize = 8
                        boxSize = size32
                    }
                }
                if (boxSize < headerSize || pos + boxSize > fileLength) break
                result.add(TopLevelBox(type = type, offset = pos, size = boxSize, headerSize = headerSize))
                pos += boxSize
            }
        }
        return result
    }

    private fun rebuildMoovWithUdta(oldMoov: ByteArray, newUdtaBox: ByteArray): ByteArray? {
        if (oldMoov.size < 8) return null
        val children = mutableListOf<ByteArray>()
        var existingUdtaPayload: ByteArray? = null
        var offset = 8

        while (offset + 8 <= oldMoov.size) {
            val childSize = readUInt32(oldMoov, offset).toInt()
            if (childSize < 8 || offset + childSize > oldMoov.size) return null
            val childType = String(oldMoov, offset + 4, 4, StandardCharsets.ISO_8859_1)
            val slice = oldMoov.copyOfRange(offset, offset + childSize)
            if (childType == "udta") {
                existingUdtaPayload = stripMetaFromUdta(slice)
            } else {
                children.add(slice)
            }
            offset += childSize
        }

        val finalUdta = if (existingUdtaPayload != null && existingUdtaPayload.isNotEmpty()) {
            val newMeta = newUdtaBox.copyOfRange(8, newUdtaBox.size)
            val udtaTotal = 8 + existingUdtaPayload.size + newMeta.size
            ByteArray(udtaTotal).also { buf ->
                writeUInt32(buf, 0, udtaTotal.toLong())
                "udta".toByteArray(StandardCharsets.ISO_8859_1).copyInto(buf, 4)
                existingUdtaPayload.copyInto(buf, 8)
                newMeta.copyInto(buf, 8 + existingUdtaPayload.size)
            }
        } else {
            newUdtaBox
        }
        children.add(finalUdta)

        val totalSize = 8 + children.sumOf { it.size }
        return ByteArray(totalSize).also { out ->
            writeUInt32(out, 0, totalSize.toLong())
            "moov".toByteArray(StandardCharsets.ISO_8859_1).copyInto(out, 4)
            var cursor = 8
            for (child in children) {
                child.copyInto(out, cursor)
                cursor += child.size
            }
        }
    }

    private fun stripMetaFromUdta(udta: ByteArray): ByteArray {
        val kept = mutableListOf<ByteArray>()
        var offset = 8
        while (offset + 8 <= udta.size) {
            val childSize = readUInt32(udta, offset).toInt()
            if (childSize < 8 || offset + childSize > udta.size) break
            val childType = String(udta, offset + 4, 4, StandardCharsets.ISO_8859_1)
            if (childType != "meta") {
                kept.add(udta.copyOfRange(offset, offset + childSize))
            }
            offset += childSize
        }
        if (kept.isEmpty()) return ByteArray(0)
        val total = kept.sumOf { it.size }
        return ByteArray(total).also { buf ->
            var cursor = 0
            for (item in kept) {
                item.copyInto(buf, cursor)
                cursor += item.size
            }
        }
    }

    private fun shiftChunkOffsetsInBox(
        buf: ByteArray,
        start: Int,
        end: Int,
        thresholdOffset: Long,
        delta: Long
    ) {
        var pos = start
        while (pos + 8 <= end) {
            val size = readUInt32(buf, pos).toInt()
            if (size < 8 || pos + size > end) break
            val type = String(buf, pos + 4, 4, StandardCharsets.ISO_8859_1)
            when (type) {
                "trak", "mdia", "minf", "stbl" -> {
                    shiftChunkOffsetsInBox(buf, pos + 8, pos + size, thresholdOffset, delta)
                }
                "stco" -> if (size >= 16) {
                    val count = readUInt32(buf, pos + 12).toInt()
                    for (i in 0 until count) {
                        val entryPos = pos + 16 + i * 4
                        if (entryPos + 4 > pos + size) break
                        val cur = readUInt32(buf, entryPos)
                        if (cur >= thresholdOffset) {
                            writeUInt32(buf, entryPos, cur + delta)
                        }
                    }
                }
                "co64" -> if (size >= 16) {
                    val count = readUInt32(buf, pos + 12).toInt()
                    for (i in 0 until count) {
                        val entryPos = pos + 16 + i * 8
                        if (entryPos + 8 > pos + size) break
                        val cur = readInt64(buf, entryPos)
                        if (cur >= thresholdOffset) {
                            writeInt64(buf, entryPos, cur + delta)
                        }
                    }
                }
            }
            pos += size
        }
    }

    private fun copyExact(input: FileInputStream, output: FileOutputStream, byteCount: Long) {
        val buf = ByteArray(256 * 1024)
        var remaining = byteCount
        while (remaining > 0L) {
            val toRead = minOf(buf.size.toLong(), remaining).toInt()
            val read = input.read(buf, 0, toRead)
            if (read <= 0) break
            output.write(buf, 0, read)
            remaining -= read.toLong()
        }
    }

    private fun skipExact(input: FileInputStream, byteCount: Long) {
        var remaining = byteCount
        while (remaining > 0L) {
            val skipped = input.skip(remaining)
            if (skipped <= 0L) {
                if (input.read() < 0) break
                remaining -= 1L
            } else {
                remaining -= skipped
            }
        }
    }

    private fun readUInt32(buf: ByteArray, offset: Int): Long =
        ((buf[offset].toLong() and 0xFFL) shl 24) or
            ((buf[offset + 1].toLong() and 0xFFL) shl 16) or
            ((buf[offset + 2].toLong() and 0xFFL) shl 8) or
            (buf[offset + 3].toLong() and 0xFFL)

    private fun writeUInt32(buf: ByteArray, offset: Int, value: Long) {
        buf[offset] = ((value ushr 24) and 0xFFL).toByte()
        buf[offset + 1] = ((value ushr 16) and 0xFFL).toByte()
        buf[offset + 2] = ((value ushr 8) and 0xFFL).toByte()
        buf[offset + 3] = (value and 0xFFL).toByte()
    }

    private fun readInt64(buf: ByteArray, offset: Int): Long =
        ((buf[offset].toLong() and 0xFFL) shl 56) or
            ((buf[offset + 1].toLong() and 0xFFL) shl 48) or
            ((buf[offset + 2].toLong() and 0xFFL) shl 40) or
            ((buf[offset + 3].toLong() and 0xFFL) shl 32) or
            ((buf[offset + 4].toLong() and 0xFFL) shl 24) or
            ((buf[offset + 5].toLong() and 0xFFL) shl 16) or
            ((buf[offset + 6].toLong() and 0xFFL) shl 8) or
            (buf[offset + 7].toLong() and 0xFFL)

    private fun writeInt64(buf: ByteArray, offset: Int, value: Long) {
        for (i in 0 until 8) {
            buf[offset + i] = ((value ushr ((7 - i) * 8)) and 0xFFL).toByte()
        }
    }
}
