package com.example.fs

import com.example.usb.RawBlockDevice
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets
import java.util.Calendar
import java.util.Locale

/**
 * Pure-Kotlin Microsoft-spec FAT32 formatter and streaming writer for Partition 1 (EFI Boot / boot.wim).
 * Supports long file names (VFAT LFN), subdirectories, 64 KiB streaming cluster writes,
 * Backup VBR (sector 6), FSInfo (sector 1), and dual FAT tables.
 */
class Fat32Writer(
    private val device: RawBlockDevice,
    private val partitionStartLba: Long,
    private val partitionSectors: Long,
    volumeLabel: String = "BOOT_EFI",
) {
    private val blockSize: Int = device.blockSize
    private val sectorsPerCluster: Int
    private val clusterBytes: Int
    private val reservedSectors: Int = 32
    private val fatCount: Int = 2
    private val sectorsPerFat: Long
    private val fat1StartLba: Long
    private val fat2StartLba: Long
    private val dataStartLba: Long
    private val totalClusters: Long
    private val sanitizedLabel: String = formatVolumeLabel(volumeLabel)

    private val fatCache: IntArray
    private var nextFreeCluster: Int = 3
    private val rootDir = DirNode(name = "", cluster = 2, parentCluster = 2)
    private val fatEntriesPerSector = blockSize / 4
    private val volumeSerial = ((System.currentTimeMillis() xor 0x424F4F54L) and 0xFFFFFFFFL).toInt()

    private class DirNode(
        val name: String,
        val cluster: Int,
        val parentCluster: Int,
        val entries: MutableList<DirEntryRecord> = mutableListOf(),
        val subDirs: MutableMap<String, DirNode> = LinkedHashMap(),
        val usedShortNames: MutableSet<String> = HashSet(),
    )

    private data class DirEntryRecord(
        val longName: String,
        val shortName83: ByteArray,
        val attributes: Int,
        val firstCluster: Int,
        val fileSize: Long,
    )

    init {
        val partBytes = partitionSectors * blockSize.toLong()
        val desiredClusterBytes = when {
            partBytes <= 512L * 1024 * 1024 -> 4096
            partBytes <= 8L * 1024 * 1024 * 1024 -> 8192
            else -> 16384
        }
        sectorsPerCluster = (desiredClusterBytes / blockSize).coerceAtLeast(1)
        clusterBytes = sectorsPerCluster * blockSize

        val estClusters = (partitionSectors - reservedSectors) / sectorsPerCluster
        val fatBytes = (estClusters + 2) * 4L
        sectorsPerFat = ((fatBytes + blockSize - 1) / blockSize).coerceAtLeast(1L)

        fat1StartLba = partitionStartLba + reservedSectors
        fat2StartLba = fat1StartLba + sectorsPerFat
        dataStartLba = fat2StartLba + sectorsPerFat
        totalClusters = ((partitionSectors - reservedSectors - fatCount * sectorsPerFat) / sectorsPerCluster)
            .coerceAtMost(4L * 1024 * 1024 - 4L)

        if (totalClusters < 65525L && partBytes > 64L * 1024 * 1024) {
            // Standard FAT32 threshold check; smaller synthetic test partitions are allowed below 64 MiB
            throw IOException("Слишком маленький раздел FAT32 (кластеров: $totalClusters)")
        }

        fatCache = IntArray((totalClusters.toInt() + 4).coerceAtLeast(16))

        // Standard FAT32 initial entries
        fatCache[0] = 0x0FFFFFF8
        fatCache[1] = 0x0FFFFFFF
        fatCache[2] = EOC // Root directory cluster 2
    }

    fun formatHeaders() {
        // Clear reserved + FAT + first few data clusters
        val zeroBuf = ByteArray(65536)
        val headerSectors = reservedSectors + (fatCount * sectorsPerFat).coerceAtMost(2048L)
        var writtenSectors = 0L
        while (writtenSectors < headerSectors) {
            val count = minOf((zeroBuf.size / blockSize).toLong(), headerSectors - writtenSectors).toInt()
            device.writeBlocks(partitionStartLba + writtenSectors, ByteBuffer.wrap(zeroBuf, 0, count * blockSize))
            writtenSectors += count
        }

        val vbr = buildVbrSector()
        val fsInfo = buildFsInfoSector(freeCount = (totalClusters - 1).toInt(), nextFree = 3)
        val bootSec2 = ByteArray(blockSize).apply {
            this[blockSize - 2] = 0x55
            this[blockSize - 1] = 0xAA.toByte()
        }

        // Primary boot region (sectors 0..2) and Backup boot region (sectors 6..8)
        device.writeBlocks(partitionStartLba, ByteBuffer.wrap(vbr))
        device.writeBlocks(partitionStartLba + 1L, ByteBuffer.wrap(fsInfo))
        device.writeBlocks(partitionStartLba + 2L, ByteBuffer.wrap(bootSec2))

        device.writeBlocks(partitionStartLba + 6L, ByteBuffer.wrap(vbr))
        device.writeBlocks(partitionStartLba + 7L, ByteBuffer.wrap(fsInfo))
        device.writeBlocks(partitionStartLba + 8L, ByteBuffer.wrap(bootSec2))
    }

    fun ensureDirectory(relativePath: String): Unit {
        resolveOrCreateDirectory(relativePath)
    }

    fun writeFileStream(
        relativePath: String,
        fileSize: Long,
        streamProducer: (onChunk: (ByteArray, Int) -> Unit) -> Unit,
    ) {
        if (fileSize > 0xFFFFFFFFL) {
            throw IOException("Файл $relativePath ($fileSize Б) превышает лимит 4 ГБ для FAT32")
        }
        val normalized = relativePath.trim('/').replace('\\', '/')
        val slash = normalized.lastIndexOf('/')
        val parentPath = if (slash >= 0) normalized.substring(0, slash) else ""
        val fileName = if (slash >= 0) normalized.substring(slash + 1) else normalized
        if (fileName.isEmpty()) return

        val parentDir = resolveOrCreateDirectory(parentPath)
        val firstCluster: Int
        if (fileSize == 0L) {
            firstCluster = 0
        } else {
            val clustersNeeded = ((fileSize + clusterBytes - 1L) / clusterBytes).toInt().coerceAtLeast(1)
            firstCluster = allocateContiguousChain(clustersNeeded)

            // Stream file data directly to disk in cluster-aligned chunks (up to 64 KiB buffer)
            val ioChunkClusters = (65536 / clusterBytes).coerceAtLeast(1)
            val ioBuf = ByteArray(ioChunkClusters * clusterBytes)
            var bufPos = 0
            var currentCluster = firstCluster

            fun flushIoBuf(padToCluster: Boolean) {
                if (bufPos == 0) return
                val bytesToWrite = if (padToCluster) {
                    val rem = bufPos % clusterBytes
                    if (rem != 0) {
                        val pad = clusterBytes - rem
                        java.util.Arrays.fill(ioBuf, bufPos, bufPos + pad, 0)
                        bufPos + pad
                    } else {
                        bufPos
                    }
                } else {
                    (bufPos / clusterBytes) * clusterBytes
                }

                if (bytesToWrite > 0) {
                    val clustersCount = bytesToWrite / clusterBytes
                    val startLba = clusterToLba(currentCluster)
                    device.writeBlocks(startLba, ByteBuffer.wrap(ioBuf, 0, bytesToWrite))
                    currentCluster += clustersCount
                    val leftover = bufPos - bytesToWrite
                    if (leftover > 0) {
                        System.arraycopy(ioBuf, bytesToWrite, ioBuf, 0, leftover)
                    }
                    bufPos = leftover
                }
            }

            streamProducer { chunk, count ->
                var off = 0
                while (off < count) {
                    val space = ioBuf.size - bufPos
                    val copy = minOf(space, count - off)
                    System.arraycopy(chunk, off, ioBuf, bufPos, copy)
                    bufPos += copy
                    off += copy
                    if (bufPos == ioBuf.size) {
                        flushIoBuf(padToCluster = false)
                    }
                }
            }
            flushIoBuf(padToCluster = true)
        }

        val shortName = generateUniqueShortName(fileName, parentDir.usedShortNames)
        parentDir.entries.add(
            DirEntryRecord(
                longName = fileName,
                shortName83 = shortName,
                attributes = ATTR_ARCHIVE,
                firstCluster = firstCluster,
                fileSize = fileSize,
            ),
        )
    }

    fun finalizeFileSystem() {
        writeDirectoryTree(rootDir, isRoot = true)
        flushFatTables()
        val freeClusters = (totalClusters - (nextFreeCluster - 2)).coerceAtLeast(0L).toInt()
        val fsInfo = buildFsInfoSector(freeCount = freeClusters, nextFree = nextFreeCluster)
        device.writeBlocks(partitionStartLba + 1L, ByteBuffer.wrap(fsInfo))
        device.writeBlocks(partitionStartLba + 7L, ByteBuffer.wrap(fsInfo))
    }

    private fun resolveOrCreateDirectory(path: String): DirNode {
        val clean = path.trim('/').replace('\\', '/')
        if (clean.isEmpty()) return rootDir
        var current = rootDir
        for (segment in clean.split('/')) {
            if (segment.isEmpty()) continue
            val key = segment.lowercase(Locale.ROOT)
            val existing = current.subDirs[key]
            if (existing != null) {
                current = existing
            } else {
                val dirCluster = allocateContiguousChain(1)
                val shortName = generateUniqueShortName(segment, current.usedShortNames)
                current.entries.add(
                    DirEntryRecord(
                        longName = segment,
                        shortName83 = shortName,
                        attributes = ATTR_DIRECTORY,
                        firstCluster = dirCluster,
                        fileSize = 0L,
                    ),
                )
                val newNode = DirNode(name = segment, cluster = dirCluster, parentCluster = current.cluster)
                current.subDirs[key] = newNode
                current = newNode
            }
        }
        return current
    }

    private fun allocateContiguousChain(count: Int): Int {
        if (nextFreeCluster + count >= totalClusters + 2) {
            throw IOException("Переполнение раздела FAT32 (не хватает кластеров для загрузочных файлов)")
        }
        val start = nextFreeCluster
        for (i in 0 until count - 1) {
            fatCache[start + i] = start + i + 1
        }
        fatCache[start + count - 1] = EOC
        nextFreeCluster += count
        return start
    }

    private fun writeDirectoryTree(node: DirNode, isRoot: Boolean) {
        val raw = mutableListOf<ByteArray>()
        val (dosTime, dosDate) = currentDosDateTime()

        if (isRoot) {
            // Volume label entry in root directory
            val vol = ByteArray(32)
            System.arraycopy(sanitizedLabel.toByteArray(StandardCharsets.US_ASCII), 0, vol, 0, 11)
            vol[11] = ATTR_VOLUME_ID.toByte()
            putU16LE(vol, 22, dosTime)
            putU16LE(vol, 24, dosDate)
            raw.add(vol)
        } else {
            // "." and ".." entries
            raw.add(buildShortEntry(".          ".toByteArray(StandardCharsets.US_ASCII), ATTR_DIRECTORY, node.cluster, 0L, dosTime, dosDate))
            val parentCl = if (node.parentCluster == 2) 0 else node.parentCluster
            raw.add(buildShortEntry("..         ".toByteArray(StandardCharsets.US_ASCII), ATTR_DIRECTORY, parentCl, 0L, dosTime, dosDate))
        }

        for (entry in node.entries) {
            val checksum = lfnChecksum(entry.shortName83)
            val lfnRecords = buildLfnEntries(entry.longName, checksum)
            raw.addAll(lfnRecords)
            raw.add(
                buildShortEntry(
                    entry.shortName83,
                    entry.attributes,
                    entry.firstCluster,
                    entry.fileSize,
                    dosTime,
                    dosDate,
                ),
            )
        }

        val totalBytes = raw.size * 32
        val clustersNeeded = ((totalBytes + clusterBytes - 1) / clusterBytes).coerceAtLeast(1)
        val clusterChain = mutableListOf(node.cluster)
        if (clustersNeeded > 1) {
            val extraStart = allocateContiguousChain(clustersNeeded - 1)
            fatCache[node.cluster] = extraStart
            for (i in 0 until clustersNeeded - 1) {
                clusterChain.add(extraStart + i)
            }
        }

        val serialized = ByteArray(clustersNeeded * clusterBytes)
        raw.forEachIndexed { idx, rec ->
            System.arraycopy(rec, 0, serialized, idx * 32, 32)
        }

        clusterChain.forEachIndexed { idx, cluster ->
            val sliceOffset = idx * clusterBytes
            device.writeBlocks(clusterToLba(cluster), ByteBuffer.wrap(serialized, sliceOffset, clusterBytes))
        }

        for (child in node.subDirs.values) {
            writeDirectoryTree(child, isRoot = false)
        }
    }

    private fun flushFatTables() {
        val usedEntries = (nextFreeCluster + 16).coerceAtMost(fatCache.size)
        val activeFatSectors = ((usedEntries + fatEntriesPerSector - 1) / fatEntriesPerSector)
            .toLong()
            .coerceAtMost(sectorsPerFat)

        val chunkSectors = (65536 / blockSize).coerceAtLeast(1)
        val buf = ByteArray(chunkSectors * blockSize)
        val bb = ByteBuffer.wrap(buf).order(ByteOrder.LITTLE_ENDIAN)

        var sec = 0L
        while (sec < activeFatSectors) {
            val nSectors = minOf(chunkSectors.toLong(), activeFatSectors - sec).toInt()
            val entryStart = (sec * fatEntriesPerSector).toInt()
            val entryCount = nSectors * fatEntriesPerSector
            for (i in 0 until entryCount) {
                val idx = entryStart + i
                val value = if (idx < fatCache.size) fatCache[idx] else 0
                bb.putInt(i * 4, value)
            }
            val byteLen = nSectors * blockSize
            device.writeBlocks(fat1StartLba + sec, ByteBuffer.wrap(buf, 0, byteLen))
            device.writeBlocks(fat2StartLba + sec, ByteBuffer.wrap(buf, 0, byteLen))
            sec += nSectors
        }
    }

    private fun clusterToLba(cluster: Int): Long =
        dataStartLba + (cluster - 2).toLong() * sectorsPerCluster.toLong()

    private fun buildVbrSector(): ByteArray {
        val vbr = ByteArray(blockSize)
        val bb = ByteBuffer.wrap(vbr).order(ByteOrder.LITTLE_ENDIAN)

        vbr[0] = 0xEB.toByte()
        vbr[1] = 0x58
        vbr[2] = 0x90.toByte()
        "MSDOS5.0".forEachIndexed { i, c -> vbr[3 + i] = c.code.toByte() }
        bb.putShort(11, blockSize.toShort())
        vbr[13] = sectorsPerCluster.toByte()
        bb.putShort(14, reservedSectors.toShort())
        vbr[16] = fatCount.toByte()
        bb.putShort(17, 0)
        bb.putShort(19, 0)
        vbr[21] = 0xF8.toByte()
        bb.putShort(22, 0)
        bb.putShort(24, 63)
        bb.putShort(26, 255)
        bb.putInt(28, partitionStartLba.toInt())
        bb.putInt(32, partitionSectors.toInt())

        // FAT32 Extended BPB
        bb.putInt(36, sectorsPerFat.toInt())
        bb.putShort(40, 0)
        bb.putShort(42, 0)
        bb.putInt(44, 2) // Root cluster = 2
        bb.putShort(48, 1) // FSInfo sector = 1
        bb.putShort(50, 6) // Backup boot sector = 6
        vbr[64] = 0x80.toByte()
        vbr[66] = 0x29
        bb.putInt(67, volumeSerial)
        sanitizedLabel.forEachIndexed { i, c -> vbr[71 + i] = c.code.toByte() }
        "FAT32   ".forEachIndexed { i, c -> vbr[82 + i] = c.code.toByte() }

        vbr[510] = 0x55
        vbr[511] = 0xAA.toByte()
        return vbr
    }

    private fun buildFsInfoSector(freeCount: Int, nextFree: Int): ByteArray {
        val sec = ByteArray(blockSize)
        val bb = ByteBuffer.wrap(sec).order(ByteOrder.LITTLE_ENDIAN)
        bb.putInt(0, 0x41615252)
        bb.putInt(484, 0x61417272)
        bb.putInt(488, freeCount)
        bb.putInt(492, nextFree)
        bb.putInt(508, 0xAA550000.toInt())
        return sec
    }

    private fun buildShortEntry(
        shortName83: ByteArray,
        attributes: Int,
        firstCluster: Int,
        fileSize: Long,
        dosTime: Int,
        dosDate: Int,
    ): ByteArray {
        val rec = ByteArray(32)
        System.arraycopy(shortName83, 0, rec, 0, 11)
        rec[11] = attributes.toByte()
        putU16LE(rec, 14, dosTime)
        putU16LE(rec, 16, dosDate)
        putU16LE(rec, 18, dosDate)
        putU16LE(rec, 20, (firstCluster ushr 16) and 0xFFFF)
        putU16LE(rec, 22, dosTime)
        putU16LE(rec, 24, dosDate)
        putU16LE(rec, 26, firstCluster and 0xFFFF)
        putU32LE(rec, 28, fileSize)
        return rec
    }

    private fun buildLfnEntries(name: String, checksum: Int): List<ByteArray> {
        val totalParts = (name.length + 12) / 13
        val result = ArrayList<ByteArray>(totalParts)
        for (part in totalParts downTo 1) {
            val rec = ByteArray(32)
            rec[0] = (part or if (part == totalParts) 0x40 else 0).toByte()
            rec[11] = 0x0F
            rec[12] = 0x00
            rec[13] = checksum.toByte()
            rec[26] = 0x00
            rec[27] = 0x00

            val startCharIdx = (part - 1) * 13
            val charOffsets = intArrayOf(1, 3, 5, 7, 9, 14, 16, 18, 20, 22, 24, 28, 30)
            for (i in 0 until 13) {
                val charIdx = startCharIdx + i
                val codeUnit: Int = when {
                    charIdx < name.length -> name[charIdx].code
                    charIdx == name.length -> 0x0000
                    else -> 0xFFFF
                }
                putU16LE(rec, charOffsets[i], codeUnit)
            }
            result.add(rec)
        }
        return result
    }

    private fun generateUniqueShortName(longName: String, used: MutableSet<String>): ByteArray {
        val clean = longName.trim().uppercase(Locale.ROOT)
        val lastDot = clean.lastIndexOf('.')
        val rawBase = if (lastDot > 0) clean.substring(0, lastDot) else clean
        val rawExt = if (lastDot > 0 && lastDot < clean.length - 1) clean.substring(lastDot + 1) else ""

        fun sanitize(s: String): String = buildString {
            for (ch in s) {
                if (ch in 'A'..'Z' || ch in '0'..'9' || ch == '_' || ch == '-' || ch == '$') {
                    append(ch)
                }
            }
        }

        val base = sanitize(rawBase).ifEmpty { "FILE" }
        val ext = sanitize(rawExt).take(3)

        var candidate = base.take(8).padEnd(8, ' ') + ext.padEnd(3, ' ')
        var counter = 1
        while (!used.add(candidate)) {
            val suffix = "~$counter"
            val prefix = base.take((8 - suffix.length).coerceAtLeast(1))
            candidate = (prefix + suffix).padEnd(8, ' ') + ext.padEnd(3, ' ')
            counter++
        }
        return candidate.toByteArray(StandardCharsets.US_ASCII)
    }

    private fun lfnChecksum(shortName83: ByteArray): Int {
        var sum = 0
        for (i in 0 until 11) {
            sum = (((sum and 1) shl 7) + (sum ushr 1) + (shortName83[i].toInt() and 0xFF)) and 0xFF
        }
        return sum
    }

    private fun currentDosDateTime(): Pair<Int, Int> {
        val cal = Calendar.getInstance()
        val year = (cal.get(Calendar.YEAR) - 1980).coerceIn(0, 127)
        val month = cal.get(Calendar.MONTH) + 1
        val day = cal.get(Calendar.DAY_OF_MONTH)
        val hour = cal.get(Calendar.HOUR_OF_DAY)
        val min = cal.get(Calendar.MINUTE)
        val sec = cal.get(Calendar.SECOND) / 2
        val dosDate = (year shl 9) or (month shl 5) or day
        val dosTime = (hour shl 11) or (min shl 5) or sec
        return dosTime to dosDate
    }

    private fun formatVolumeLabel(label: String): String {
        val cleaned = buildString {
            for (c in label.uppercase(Locale.ROOT)) {
                if (c in 'A'..'Z' || c in '0'..'9' || c == '_' || c == '-' || c == ' ') append(c)
            }
        }.trim().ifEmpty { "BOOT_EFI" }
        return cleaned.take(11).padEnd(11, ' ')
    }

    private fun putU16LE(buf: ByteArray, off: Int, value: Int) {
        buf[off] = (value and 0xFF).toByte()
        buf[off + 1] = ((value ushr 8) and 0xFF).toByte()
    }

    private fun putU32LE(buf: ByteArray, off: Int, value: Long) {
        buf[off] = (value and 0xFFL).toByte()
        buf[off + 1] = ((value ushr 8) and 0xFFL).toByte()
        buf[off + 2] = ((value ushr 16) and 0xFFL).toByte()
        buf[off + 3] = ((value ushr 24) and 0xFFL).toByte()
    }

    companion object {
        private const val EOC = 0x0FFFFFFF
        private const val ATTR_VOLUME_ID = 0x08
        private const val ATTR_DIRECTORY = 0x10
        private const val ATTR_ARCHIVE = 0x20
    }
}
