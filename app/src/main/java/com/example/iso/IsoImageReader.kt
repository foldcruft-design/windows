package com.example.iso

import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets

data class IsoExtent(
    val offsetBytes: Long,
    val lengthBytes: Long,
    val inlineData: ByteArray? = null,
)

data class IsoEntry(
    val path: String,
    val name: String,
    val isDirectory: Boolean,
    val size: Long,
    val extents: List<IsoExtent>,
)

data class ParsedIsoImage(
    val formatLabel: String,
    val volumeLabel: String,
    val entries: List<IsoEntry>,
)

/**
 * Streaming UDF 1.02 (ECMA-167) and ISO9660/Joliet reader supporting multi-extent >4GB install.wim.
 */
class IsoImageReader(private val source: RandomAccessSource) {

    fun parse(): ParsedIsoImage {
        if (hasUdfVolumeRecognition()) {
            try {
                return parseUdf()
            } catch (e: Exception) {
                if (hasIso9660Signature()) {
                    return parseIso9660()
                }
                throw IOException("Ошибка разбора UDF-структуры ISO: ${e.message}", e)
            }
        }
        if (hasIso9660Signature()) {
            return parseIso9660()
        }
        throw IOException("Файл не является корректным образом ISO9660 или UDF")
    }

    fun streamEntry(
        entry: IsoEntry,
        chunkSize: Int = 256 * 1024,
        onChunk: (bytes: ByteArray, count: Int) -> Unit,
    ) {
        if (entry.isDirectory || entry.size == 0L) return
        val buffer = ByteArray(chunkSize)
        var remainingTotal = entry.size

        for (extent in entry.extents) {
            if (remainingTotal <= 0L) break
            val inline = extent.inlineData
            if (inline != null) {
                val count = minOf(inline.size.toLong(), remainingTotal).toInt()
                if (count > 0) {
                    onChunk(inline, count)
                    remainingTotal -= count
                }
                continue
            }

            var extentPos = 0L
            val extentBytes = minOf(extent.lengthBytes, remainingTotal)
            while (extentPos < extentBytes) {
                val toRead = minOf(buffer.size.toLong(), extentBytes - extentPos).toInt()
                val read = source.readAt(extent.offsetBytes + extentPos, buffer, 0, toRead)
                if (read <= 0) {
                    throw IOException("Неожиданный конец ISO при чтении ${entry.path}")
                }
                onChunk(buffer, read)
                extentPos += read
                remainingTotal -= read
            }
        }
    }

    private fun hasUdfVolumeRecognition(): Boolean {
        val sector = ByteArray(ISO_SECTOR_SIZE)
        for (lba in 16 until 48) {
            val offset = lba.toLong() * ISO_SECTOR_SIZE
            if (offset + ISO_SECTOR_SIZE > source.size) break
            if (source.readAt(offset, sector) < 6) break
            val id = String(sector, 1, 5, StandardCharsets.US_ASCII)
            if (id == "NSR02" || id == "NSR03") return true
            if (id == "TEA01") break
        }
        return false
    }

    private fun parseUdf(): ParsedIsoImage {
        val avdpSector = readAvdp()
            ?: throw IOException("Не найден UDF Anchor Volume Descriptor Pointer (AVDP)")
        val avdpBuf = ByteBuffer.wrap(avdpSector).order(ByteOrder.LITTLE_ENDIAN)
        val mvdsLength = avdpBuf.getInt(16).toLong() and 0xFFFFFFFFL
        val mvdsLocation = avdpBuf.getInt(20).toLong() and 0xFFFFFFFFL

        var blockSize = ISO_SECTOR_SIZE
        var partitionStartLba = -1L
        var fsdBlock = -1L
        var fsdLength = 0L
        var volumeLabel = "WINDOWS_UDF"

        val descriptorCount = ((mvdsLength + ISO_SECTOR_SIZE - 1) / ISO_SECTOR_SIZE).toInt().coerceAtMost(256)
        val sec = ByteArray(ISO_SECTOR_SIZE)
        for (i in 0 until descriptorCount) {
            val pos = (mvdsLocation + i) * ISO_SECTOR_SIZE
            if (source.readAt(pos, sec) < 16) break
            val tagId = readU16LE(sec, 0)
            if (tagId == 8) break
            when (tagId) {
                1 -> {
                    val label = decodeDString(sec, 24, 32)
                    if (label.isNotBlank()) volumeLabel = label
                }
                5 -> partitionStartLba = readU32LE(sec, 188)
                6 -> {
                    val lvdName = decodeDString(sec, 84, 128)
                    if (lvdName.isNotBlank()) volumeLabel = lvdName
                    val bs = readU32LE(sec, 212).toInt()
                    if (bs in 512..65536 && (bs and (bs - 1)) == 0) {
                        blockSize = bs
                    }
                    fsdLength = readU32LE(sec, 248) and 0x3FFFFFFFL
                    fsdBlock = readU32LE(sec, 252)
                }
            }
        }

        if (partitionStartLba < 0L || fsdBlock < 0L) {
            throw IOException("Не найдены Partition Descriptor или File Set Descriptor в UDF")
        }

        val partitionOffsetBytes = partitionStartLba * blockSize.toLong()
        val fsdBytes = ByteArray(maxOf(blockSize, fsdLength.toInt().coerceAtMost(4096)))
        source.readAt(partitionOffsetBytes + fsdBlock * blockSize.toLong(), fsdBytes, 0, fsdBytes.size)
        val fsdTag = readU16LE(fsdBytes, 0)
        if (fsdTag != 256) {
            throw IOException("Неверный тег File Set Descriptor: $fsdTag")
        }

        val rootIcbBlock = readU32LE(fsdBytes, 404)
        val entries = mutableListOf<IsoEntry>()
        val visitedIcbs = HashSet<Long>()
        walkUdfDirectory(rootIcbBlock, "", partitionOffsetBytes, blockSize, visitedIcbs, entries)

        return ParsedIsoImage(
            formatLabel = "UDF 1.02",
            volumeLabel = volumeLabel.trim().ifEmpty { "WINDOWS_ISO" },
            entries = entries,
        )
    }

    private fun readAvdp(): ByteArray? {
        val totalSectors = source.size / ISO_SECTOR_SIZE
        val candidates = listOf(256L, totalSectors - 1L, totalSectors - 257L)
        val sector = ByteArray(ISO_SECTOR_SIZE)
        for (lba in candidates) {
            if (lba < 0L || (lba + 1) * ISO_SECTOR_SIZE > source.size) continue
            if (source.readAt(lba * ISO_SECTOR_SIZE, sector) < ISO_SECTOR_SIZE) continue
            if (readU16LE(sector, 0) == 2) return sector
        }
        return null
    }

    private data class UdfFileRecord(
        val isDirectory: Boolean,
        val size: Long,
        val extents: List<IsoExtent>,
    )

    private fun readUdfFileEntry(icbBlock: Long, partitionOffsetBytes: Long, blockSize: Int): UdfFileRecord {
        val fe = ByteArray(blockSize)
        val feOffset = partitionOffsetBytes + icbBlock * blockSize.toLong()
        if (source.readAt(feOffset, fe) < 176) {
            throw IOException("Не удалось прочитать UDF File Entry (ICB $icbBlock)")
        }

        val tagId = readU16LE(fe, 0)
        val fileType = fe[27].toInt() and 0xFF
        val icbFlags = readU16LE(fe, 34)
        val adType = icbFlags and 0x07

        val infoLength: Long
        val lEa: Int
        val lAd: Int
        val adStartOffset: Int

        when (tagId) {
            261 -> {
                infoLength = readU64LE(fe, 56)
                lEa = readU32LE(fe, 168).toInt()
                lAd = readU32LE(fe, 172).toInt()
                adStartOffset = 176 + lEa
            }
            266 -> {
                infoLength = readU64LE(fe, 56)
                lEa = readU32LE(fe, 208).toInt()
                lAd = readU32LE(fe, 212).toInt()
                adStartOffset = 216 + lEa
            }
            else -> throw IOException("Неизвестный тег UDF File Entry: $tagId")
        }

        val isDir = fileType == 4
        val extents = mutableListOf<IsoExtent>()

        when (adType) {
            3 -> {
                val safeLen = lAd.coerceAtMost((fe.size - adStartOffset).coerceAtLeast(0))
                val inlineBytes = fe.copyOfRange(adStartOffset, adStartOffset + safeLen)
                extents.add(IsoExtent(0L, inlineBytes.size.toLong(), inlineBytes))
            }
            0, 1 -> {
                parseUdfAllocDescriptors(fe, adStartOffset, lAd, adType, partitionOffsetBytes, blockSize, extents, 0)
            }
            else -> throw IOException("Неподдерживаемый тип UDF Allocation Descriptor: $adType")
        }

        return UdfFileRecord(isDir, infoLength, extents)
    }

    private fun parseUdfAllocDescriptors(
        data: ByteArray,
        startOffset: Int,
        length: Int,
        adType: Int,
        partitionOffsetBytes: Long,
        blockSize: Int,
        outExtents: MutableList<IsoExtent>,
        depth: Int,
    ) {
        if (depth > 32) return
        val entrySize = if (adType == 0) 8 else 16
        var pos = startOffset
        val end = (startOffset + length).coerceAtMost(data.size)

        while (pos + entrySize <= end) {
            val rawLen = readU32LE(data, pos)
            val extType = ((rawLen ushr 30) and 0x03L).toInt()
            val extLen = rawLen and 0x3FFFFFFFL
            val extBlock = readU32LE(data, pos + 4)

            if (extLen == 0L) break

            when (extType) {
                0 -> outExtents.add(IsoExtent(partitionOffsetBytes + extBlock * blockSize.toLong(), extLen))
                1, 2 -> outExtents.add(IsoExtent(0L, extLen, ByteArray(extLen.toInt().coerceAtMost(65536))))
                3 -> {
                    val aedBuf = ByteArray(extLen.toInt().coerceAtLeast(blockSize).coerceAtMost(1024 * 1024))
                    val aedOffset = partitionOffsetBytes + extBlock * blockSize.toLong()
                    source.readAt(aedOffset, aedBuf, 0, aedBuf.size)
                    if (readU16LE(aedBuf, 0) == 258) {
                        val aedAdLen = readU32LE(aedBuf, 20).toInt()
                        parseUdfAllocDescriptors(
                            aedBuf,
                            24,
                            aedAdLen,
                            adType,
                            partitionOffsetBytes,
                            blockSize,
                            outExtents,
                            depth + 1,
                        )
                    }
                    break
                }
            }
            pos += entrySize
        }
    }

    private fun walkUdfDirectory(
        icbBlock: Long,
        parentPath: String,
        partitionOffsetBytes: Long,
        blockSize: Int,
        visitedIcbs: MutableSet<Long>,
        output: MutableList<IsoEntry>,
    ) {
        if (!visitedIcbs.add(icbBlock)) return
        val dirRecord = readUdfFileEntry(icbBlock, partitionOffsetBytes, blockSize)
        if (!dirRecord.isDirectory || dirRecord.size <= 0L) return

        val dirBytes = readAllRecordBytes(dirRecord)
        var pos = 0
        while (pos + 38 <= dirBytes.size) {
            val tagId = readU16LE(dirBytes, pos)
            if (tagId != 257) break

            val characteristics = dirBytes[pos + 18].toInt() and 0xFF
            val lFi = dirBytes[pos + 19].toInt() and 0xFF
            val childIcbBlock = readU32LE(dirBytes, pos + 24)
            val lIu = readU16LE(dirBytes, pos + 36)

            val nameStart = pos + 38 + lIu
            val paddedLength = ((38 + lIu + lFi + 3) / 4) * 4
            if (paddedLength <= 0 || pos + paddedLength > dirBytes.size) break

            val isDeleted = (characteristics and 0x04) != 0
            val isParent = (characteristics and 0x08) != 0

            if (!isDeleted && !isParent && lFi > 0 && nameStart + lFi <= dirBytes.size) {
                val name = decodeCs0(dirBytes, nameStart, lFi)
                if (name.isNotBlank() && name != "." && name != "..") {
                    val fullPath = if (parentPath.isEmpty()) name else "$parentPath/$name"
                    val isSubDir = (characteristics and 0x02) != 0
                    if (isSubDir) {
                        output.add(IsoEntry(fullPath, name, true, 0L, emptyList()))
                        walkUdfDirectory(childIcbBlock, fullPath, partitionOffsetBytes, blockSize, visitedIcbs, output)
                    } else {
                        val fileRec = readUdfFileEntry(childIcbBlock, partitionOffsetBytes, blockSize)
                        output.add(IsoEntry(fullPath, name, false, fileRec.size, fileRec.extents))
                    }
                }
            }
            pos += paddedLength
        }
    }

    private fun readAllRecordBytes(record: UdfFileRecord): ByteArray {
        val targetSize = record.size.coerceAtMost(32L * 1024 * 1024).toInt()
        val result = ByteArray(targetSize)
        var written = 0
        for (extent in record.extents) {
            if (written >= targetSize) break
            val inline = extent.inlineData
            if (inline != null) {
                val n = minOf(inline.size, targetSize - written)
                System.arraycopy(inline, 0, result, written, n)
                written += n
            } else {
                val n = minOf(extent.lengthBytes, (targetSize - written).toLong()).toInt()
                val read = source.readAt(extent.offsetBytes, result, written, n)
                if (read <= 0) break
                written += read
            }
        }
        return if (written == targetSize) result else result.copyOf(written)
    }

    private fun decodeDString(buf: ByteArray, offset: Int, fieldLen: Int): String {
        if (offset + fieldLen > buf.size || fieldLen < 2) return ""
        val strLen = buf[offset + fieldLen - 1].toInt() and 0xFF
        if (strLen <= 0 || strLen >= fieldLen) return ""
        return decodeCs0(buf, offset, strLen)
    }

    private fun decodeCs0(buf: ByteArray, offset: Int, len: Int): String {
        if (len <= 1 || offset + len > buf.size) return ""
        return when (buf[offset].toInt() and 0xFF) {
            8 -> String(buf, offset + 1, len - 1, StandardCharsets.ISO_8859_1)
            16 -> String(buf, offset + 1, ((len - 1) / 2) * 2, StandardCharsets.UTF_16BE)
            else -> String(buf, offset, len, StandardCharsets.ISO_8859_1).trim('\u0000')
        }
    }

    private fun hasIso9660Signature(): Boolean {
        val sector = ByteArray(8)
        if (source.readAt(16L * ISO_SECTOR_SIZE, sector) < 6) return false
        return String(sector, 1, 5, StandardCharsets.US_ASCII) == "CD001"
    }

    private fun parseIso9660(): ParsedIsoImage {
        val sector = ByteArray(ISO_SECTOR_SIZE)
        var pvdSector: ByteArray? = null
        var jolietSector: ByteArray? = null

        for (lba in 16 until 64) {
            if (source.readAt(lba.toLong() * ISO_SECTOR_SIZE, sector) < ISO_SECTOR_SIZE) break
            if (String(sector, 1, 5, StandardCharsets.US_ASCII) != "CD001") break
            val type = sector[0].toInt() and 0xFF
            if (type == 255) break
            if (type == 1 && pvdSector == null) {
                pvdSector = sector.copyOf()
            } else if (type == 2) {
                val b0 = sector[88].toInt() and 0xFF
                val b1 = sector[89].toInt() and 0xFF
                val b2 = sector[90].toInt() and 0xFF
                if (b0 == 0x25 && b1 == 0x2F && (b2 == 0x40 || b2 == 0x43 || b2 == 0x45)) {
                    jolietSector = sector.copyOf()
                }
            }
        }

        val activeVd = jolietSector ?: pvdSector
            ?: throw IOException("Не найден Primary Volume Descriptor ISO9660")
        val isJoliet = jolietSector != null

        val blockSize = readU16LE(activeVd, 128).takeIf { it > 0 } ?: ISO_SECTOR_SIZE
        val volumeLabel = if (isJoliet) {
            String(activeVd, 40, 32, StandardCharsets.UTF_16BE).trim('\u0000', ' ')
        } else {
            String(activeVd, 40, 32, StandardCharsets.ISO_8859_1).trim('\u0000', ' ')
        }

        val rootLba = readU32LE(activeVd, 156 + 2)
        val rootSize = readU32LE(activeVd, 156 + 10)

        val entries = mutableListOf<IsoEntry>()
        walkIso9660Directory(rootLba, rootSize, "", blockSize, isJoliet, entries)

        return ParsedIsoImage(
            formatLabel = if (isJoliet) "ISO9660 / Joliet" else "ISO9660",
            volumeLabel = volumeLabel.ifEmpty { "WINDOWS_ISO" },
            entries = entries,
        )
    }

    private fun walkIso9660Directory(
        dirLba: Long,
        dirSize: Long,
        parentPath: String,
        blockSize: Int,
        isJoliet: Boolean,
        output: MutableList<IsoEntry>,
    ) {
        val safeSize = dirSize.coerceAtMost(32L * 1024 * 1024).toInt()
        if (safeSize <= 0) return
        val dirData = ByteArray(safeSize)
        source.readAt(dirLba * blockSize.toLong(), dirData, 0, safeSize)

        var pos = 0
        val multiExtentFiles = LinkedHashMap<String, MutableList<IsoExtent>>()
        val multiExtentNames = LinkedHashMap<String, String>()

        while (pos < safeSize) {
            val recLen = dirData[pos].toInt() and 0xFF
            if (recLen == 0) {
                pos = ((pos / blockSize) + 1) * blockSize
                continue
            }
            if (pos + recLen > safeSize || recLen < 33) break

            val extLba = readU32LE(dirData, pos + 2)
            val dataLen = readU32LE(dirData, pos + 10)
            val flags = dirData[pos + 25].toInt() and 0xFF
            val idLen = dirData[pos + 32].toInt() and 0xFF

            if (idLen > 0 && pos + 33 + idLen <= safeSize) {
                val isDotOrDotDot = idLen == 1 && (dirData[pos + 33].toInt() == 0 || dirData[pos + 33].toInt() == 1)
                if (!isDotOrDotDot) {
                    val rawName = if (isJoliet) {
                        String(dirData, pos + 33, idLen, StandardCharsets.UTF_16BE)
                    } else {
                        String(dirData, pos + 33, idLen, StandardCharsets.ISO_8859_1)
                    }
                    val cleanName = rawName.substringBefore(';').trimEnd('.')
                    if (cleanName.isNotEmpty()) {
                        val fullPath = if (parentPath.isEmpty()) cleanName else "$parentPath/$cleanName"
                        val isDir = (flags and 0x02) != 0
                        val hasMoreExtents = (flags and 0x80) != 0

                        if (isDir) {
                            output.add(IsoEntry(fullPath, cleanName, true, 0L, emptyList()))
                            walkIso9660Directory(extLba, dataLen, fullPath, blockSize, isJoliet, output)
                        } else {
                            val ext = IsoExtent(extLba * blockSize.toLong(), dataLen)
                            if (hasMoreExtents || multiExtentFiles.containsKey(fullPath)) {
                                multiExtentFiles.getOrPut(fullPath) { mutableListOf() }.add(ext)
                                multiExtentNames[fullPath] = cleanName
                                if (!hasMoreExtents) {
                                    val exts = multiExtentFiles.remove(fullPath).orEmpty()
                                    output.add(IsoEntry(fullPath, cleanName, false, exts.sumOf { it.lengthBytes }, exts))
                                }
                            } else {
                                output.add(IsoEntry(fullPath, cleanName, false, dataLen, listOf(ext)))
                            }
                        }
                    }
                }
            }
            pos += recLen
        }

        for ((fullPath, exts) in multiExtentFiles) {
            val name = multiExtentNames[fullPath] ?: fullPath.substringAfterLast('/')
            output.add(IsoEntry(fullPath, name, false, exts.sumOf { it.lengthBytes }, exts))
        }
    }

    private fun readU16LE(b: ByteArray, off: Int): Int =
        (b[off].toInt() and 0xFF) or ((b[off + 1].toInt() and 0xFF) shl 8)

    private fun readU32LE(b: ByteArray, off: Int): Long =
        (b[off].toLong() and 0xFFL) or
            ((b[off + 1].toLong() and 0xFFL) shl 8) or
            ((b[off + 2].toLong() and 0xFFL) shl 16) or
            ((b[off + 3].toLong() and 0xFFL) shl 24)

    private fun readU64LE(b: ByteArray, off: Int): Long =
        readU32LE(b, off) or (readU32LE(b, off + 4) shl 32)

    companion object {
        const val ISO_SECTOR_SIZE = 2048
    }
}
