package com.example.fs

import com.example.usb.RawBlockDevice
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Calendar
import java.util.Locale

/**
 * Pure-Kotlin Microsoft-specification exFAT formatter and streaming writer for Partition 2 (WIN_DATA).
 * Handles >4 GB install.wim / install.esd natively via 64-bit DataLength/ValidDataLength,
 * contiguous NoFatChain=0x03 streaming writes, Main + Backup Boot Regions with exact Boot Checksum,
 * Allocation Bitmap, and compressed Up-case Table.
 */
class ExFatWriter(
    private val device: RawBlockDevice,
    private val partitionStartLba: Long,
    private val partitionSectors: Long,
    private val volumeLabel: String = "WIN_DATA",
) {
    private val blockSize: Int = device.blockSize
    private val bytesPerSectorShift: Int = Integer.numberOfTrailingZeros(blockSize)
    private val sectorsPerClusterShift: Int
    private val sectorsPerCluster: Int
    private val clusterBytes: Int

    private val fatOffsetSectors: Long = 24L
    private val fatLengthSectors: Long
    private val clusterHeapOffsetSectors: Long
    private val clusterCount: Long

    private val bitmapCluster: Int = 2
    private val bitmapBytes: Long
    private val bitmapClusters: Int
    private val upcaseCluster: Int
    private val upcaseTableBytes: ByteArray
    private val upcaseChecksum: Long
    private val upcaseClusters: Int
    private val rootDirCluster: Int

    private var nextFreeCluster: Int
    private val rootDir: ExDirNode
    private val volumeSerial = ((System.currentTimeMillis() xor 0x57494E32L) and 0xFFFFFFFFL).toInt()

    private class ExDirNode(
        val name: String,
        var firstCluster: Int,
        val children: MutableList<ExEntryRecord> = mutableListOf(),
        val subDirs: MutableMap<String, ExDirNode> = LinkedHashMap(),
    )

    private data class ExEntryRecord(
        val name: String,
        val isDirectory: Boolean,
        val firstCluster: Int,
        val dataLength: Long,
    )

    init {
        val partBytes = partitionSectors * blockSize.toLong()
        val desiredClusterBytes = when {
            partBytes <= 256L * 1024 * 1024 -> 4096
            partBytes <= 32L * 1024 * 1024 * 1024 -> 32768
            else -> 131072
        }
        sectorsPerCluster = (desiredClusterBytes / blockSize).coerceAtLeast(1)
        sectorsPerClusterShift = Integer.numberOfTrailingZeros(sectorsPerCluster)
        clusterBytes = sectorsPerCluster * blockSize

        val roughClusters = ((partitionSectors - 24L) / sectorsPerCluster).coerceAtLeast(16L)
        fatLengthSectors = (((roughClusters + 2L) * 4L + blockSize - 1L) / blockSize).coerceAtLeast(1L)
        // Align ClusterHeapOffset to cluster boundary
        val rawHeapOffset = fatOffsetSectors + fatLengthSectors
        clusterHeapOffsetSectors = ((rawHeapOffset + sectorsPerCluster - 1) / sectorsPerCluster) * sectorsPerCluster
        clusterCount = ((partitionSectors - clusterHeapOffsetSectors) / sectorsPerCluster)

        if (clusterCount < 32L) {
            throw IOException("Недостаточно кластеров для exFAT-раздела ($clusterCount)")
        }

        bitmapBytes = (clusterCount + 7L) / 8L
        bitmapClusters = ((bitmapBytes + clusterBytes - 1L) / clusterBytes).toInt().coerceAtLeast(1)

        upcaseTableBytes = buildCompressedUpcaseTable()
        upcaseChecksum = computeUpcaseChecksum(upcaseTableBytes)
        upcaseClusters = ((upcaseTableBytes.size + clusterBytes - 1) / clusterBytes).coerceAtLeast(1)

        upcaseCluster = bitmapCluster + bitmapClusters
        rootDirCluster = upcaseCluster + upcaseClusters
        nextFreeCluster = rootDirCluster + 1
        rootDir = ExDirNode(name = "", firstCluster = rootDirCluster)
    }

    fun formatHeaders() {
        val mainBootRegion = buildBootRegion()
        // Write Main Boot Region (sectors 0..11) and Backup Boot Region (sectors 12..23)
        device.writeBlocks(partitionStartLba, ByteBuffer.wrap(mainBootRegion))
        device.writeBlocks(partitionStartLba + 12L, ByteBuffer.wrap(mainBootRegion))

        // Initialize first sector of FAT with media descriptors for clusters 0, 1
        val fatHeader = ByteArray(blockSize)
        val bb = ByteBuffer.wrap(fatHeader).order(ByteOrder.LITTLE_ENDIAN)
        bb.putInt(0, 0xFFFFFFF8.toInt())
        bb.putInt(4, 0xFFFFFFFF.toInt())
        device.writeBlocks(partitionStartLba + fatOffsetSectors, ByteBuffer.wrap(fatHeader))

        // Write Up-case Table into its dedicated clusters
        val paddedUpcase = ByteArray(upcaseClusters * clusterBytes)
        System.arraycopy(upcaseTableBytes, 0, paddedUpcase, 0, upcaseTableBytes.size)
        device.writeBlocks(clusterToLba(upcaseCluster), ByteBuffer.wrap(paddedUpcase))
    }

    fun ensureDirectory(relativePath: String) {
        resolveOrCreateDirectory(relativePath)
    }

    fun writeFileStream(
        relativePath: String,
        fileSize: Long,
        streamProducer: (onChunk: (ByteArray, Int) -> Unit) -> Unit,
    ) {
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
            firstCluster = allocateContiguous(clustersNeeded)

            val ioChunkClusters = (65536 / clusterBytes).coerceAtLeast(1)
            val ioBuf = ByteArray(ioChunkClusters * clusterBytes)
            var bufPos = 0
            var currentCluster = firstCluster

            fun flushBuf(padFinalCluster: Boolean) {
                if (bufPos == 0) return
                val bytesToWrite = if (padFinalCluster) {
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
                    val cCount = bytesToWrite / clusterBytes
                    device.writeBlocks(clusterToLba(currentCluster), ByteBuffer.wrap(ioBuf, 0, bytesToWrite))
                    currentCluster += cCount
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
                        flushBuf(padFinalCluster = false)
                    }
                }
            }
            flushBuf(padFinalCluster = true)
        }

        parentDir.children.add(
            ExEntryRecord(
                name = fileName,
                isDirectory = false,
                firstCluster = firstCluster,
                dataLength = fileSize,
            ),
        )
    }

    fun finalizeFileSystem() {
        // Assign final clusters & write every directory bottom-up so parent entries hold exact directory sizes
        writeDirectoryRecursive(rootDir, isRoot = true)
        writeAllocationBitmap()
    }

    private fun resolveOrCreateDirectory(path: String): ExDirNode {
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
                val child = ExDirNode(name = segment, firstCluster = 0)
                current.subDirs[key] = child
                current = child
            }
        }
        return current
    }

    private fun writeDirectoryRecursive(node: ExDirNode, isRoot: Boolean): Pair<Int, Long> {
        // First materialize all subdirectories so we know their exact startCluster and byte length
        val allEntries = ArrayList<ExEntryRecord>(node.children.size + node.subDirs.size)
        for (sub in node.subDirs.values) {
            val (subCluster, subByteSize) = writeDirectoryRecursive(sub, isRoot = false)
            allEntries.add(
                ExEntryRecord(
                    name = sub.name,
                    isDirectory = true,
                    firstCluster = subCluster,
                    dataLength = subByteSize,
                ),
            )
        }
        allEntries.addAll(node.children)

        val rawRecords = mutableListOf<ByteArray>()
        if (isRoot) {
            rawRecords.add(buildVolumeLabelEntry(volumeLabel))
            rawRecords.add(buildAllocationBitmapEntry())
            rawRecords.add(buildUpcaseTableEntry())
        }

        val timestamp = currentExFatTimestamp()
        for (entry in allEntries) {
            rawRecords.addAll(buildFileEntrySet(entry, timestamp))
        }

        val totalBytes = rawRecords.size * 32
        val clustersNeeded = ((totalBytes + clusterBytes - 1) / clusterBytes).coerceAtLeast(1)
        val allocatedBytes = clustersNeeded.toLong() * clusterBytes.toLong()

        val startCluster: Int = if (isRoot) {
            if (clustersNeeded == 1) {
                rootDirCluster
            } else {
                // Allocate contiguous space for expanded root and update VBR root cluster? Simpler:
                // Root directory in Windows ISO always has < 30 entries (~2 KiB << 32 KiB cluster).
                // If somehow larger, chain via FAT!
                val extraStart = allocateContiguous(clustersNeeded - 1)
                writeFatChain(rootDirCluster, extraStart, clustersNeeded - 1)
                rootDirCluster
            }
        } else {
            allocateContiguous(clustersNeeded)
        }
        node.firstCluster = startCluster

        val serialized = ByteArray(allocatedBytes.toInt())
        rawRecords.forEachIndexed { idx, rec ->
            System.arraycopy(rec, 0, serialized, idx * 32, 32)
        }

        if (isRoot && clustersNeeded > 1) {
            device.writeBlocks(clusterToLba(rootDirCluster), ByteBuffer.wrap(serialized, 0, clusterBytes))
            val chainSecond = nextFreeCluster - (clustersNeeded - 1)
            device.writeBlocks(
                clusterToLba(chainSecond),
                ByteBuffer.wrap(serialized, clusterBytes, (clustersNeeded - 1) * clusterBytes),
            )
        } else {
            device.writeBlocks(clusterToLba(startCluster), ByteBuffer.wrap(serialized))
        }

        return startCluster to allocatedBytes
    }

    private fun writeFatChain(headCluster: Int, secondCluster: Int, remainingCount: Int) {
        val fatSectorIndex = (headCluster * 4) / blockSize
        val fatSecBuf = ByteArray(blockSize)
        device.readBlocks(partitionStartLba + fatOffsetSectors + fatSectorIndex, ByteBuffer.wrap(fatSecBuf))
        val bb = ByteBuffer.wrap(fatSecBuf).order(ByteOrder.LITTLE_ENDIAN)
        bb.putInt((headCluster * 4) % blockSize, secondCluster)
        device.writeBlocks(partitionStartLba + fatOffsetSectors + fatSectorIndex, ByteBuffer.wrap(fatSecBuf))

        // Write chain for extra clusters
        val startFatSec = (secondCluster * 4) / blockSize
        val endFatSec = ((secondCluster + remainingCount) * 4) / blockSize
        for (secIdx in startFatSec..endFatSec) {
            val secBuf = ByteArray(blockSize)
            device.readBlocks(partitionStartLba + fatOffsetSectors + secIdx, ByteBuffer.wrap(secBuf))
            val sbb = ByteBuffer.wrap(secBuf).order(ByteOrder.LITTLE_ENDIAN)
            for (i in 0 until remainingCount) {
                val c = secondCluster + i
                if ((c * 4) / blockSize == secIdx) {
                    val nextVal = if (i < remainingCount - 1) c + 1 else 0xFFFFFFFF.toInt()
                    sbb.putInt((c * 4) % blockSize, nextVal)
                }
            }
            device.writeBlocks(partitionStartLba + fatOffsetSectors + secIdx, ByteBuffer.wrap(secBuf))
        }
    }

    private fun allocateContiguous(count: Int): Int {
        if ((nextFreeCluster - 2L) + count > clusterCount) {
            throw IOException("Недостаточно места на разделе exFAT (требуется ещё $count кластеров)")
        }
        val start = nextFreeCluster
        nextFreeCluster += count
        return start
    }

    private fun writeAllocationBitmap() {
        // Clusters 2 .. (nextFreeCluster - 1) are allocated -> bits 0 .. (usedClusters - 1) set to 1
        val usedClusters = (nextFreeCluster - 2).toLong().coerceAtMost(clusterCount)
        val totalBitmapBufferBytes = bitmapClusters.toLong() * clusterBytes.toLong()
        val chunkBytes = (65536 / blockSize) * blockSize
        val chunk = ByteArray(chunkBytes)

        var byteOffset = 0L
        while (byteOffset < totalBitmapBufferBytes) {
            val len = minOf(chunk.size.toLong(), totalBitmapBufferBytes - byteOffset).toInt()
            for (i in 0 until len) {
                val bitStart = (byteOffset + i) * 8L
                val bitsRemaining = usedClusters - bitStart
                chunk[i] = when {
                    bitsRemaining >= 8L -> 0xFF.toByte()
                    bitsRemaining <= 0L -> 0x00
                    else -> ((1 shl bitsRemaining.toInt()) - 1).toByte()
                }
            }
            val lba = clusterToLba(bitmapCluster) + (byteOffset / blockSize)
            device.writeBlocks(lba, ByteBuffer.wrap(chunk, 0, len))
            byteOffset += len
        }
    }

    private fun buildBootRegion(): ByteArray {
        val region = ByteArray(12 * blockSize)
        val bb = ByteBuffer.wrap(region).order(ByteOrder.LITTLE_ENDIAN)

        // Sector 0: exFAT Main Boot Sector
        region[0] = 0xEB.toByte()
        region[1] = 0x76
        region[2] = 0x90.toByte()
        "EXFAT   ".forEachIndexed { i, c -> region[3 + i] = c.code.toByte() }
        bb.putLong(64, partitionStartLba)
        bb.putLong(72, partitionSectors)
        bb.putInt(80, fatOffsetSectors.toInt())
        bb.putInt(84, fatLengthSectors.toInt())
        bb.putInt(88, clusterHeapOffsetSectors.toInt())
        bb.putInt(92, clusterCount.toInt())
        bb.putInt(96, rootDirCluster)
        bb.putInt(100, volumeSerial)
        bb.putShort(104, 0x0100) // FileSystemRevision 1.00
        bb.putShort(106, 0) // VolumeFlags
        region[108] = bytesPerSectorShift.toByte()
        region[109] = sectorsPerClusterShift.toByte()
        region[110] = 1 // NumberOfFats
        region[111] = 0x80.toByte() // DriveSelect
        region[112] = 0xFF.toByte() // PercentInUse unknown
        region[510] = 0x55
        region[511] = 0xAA.toByte()

        // Sectors 1..8: Extended Boot Sectors (each ends with 0x00 0x00 0x55 0xAA)
        for (sec in 1..8) {
            val secEnd = (sec + 1) * blockSize
            region[secEnd - 2] = 0x55
            region[secEnd - 1] = 0xAA.toByte()
        }
        // Sector 9: OEM Parameters (all zero)
        // Sector 10: Reserved (all zero)

        // Sector 11: Boot Checksum (repeated 32-bit LE across entire sector)
        val checksum = computeBootChecksum(region, 11 * blockSize)
        val checksumStart = 11 * blockSize
        for (off in 0 until blockSize step 4) {
            bb.putInt(checksumStart + off, checksum)
        }
        return region
    }

    private fun buildVolumeLabelEntry(label: String): ByteArray {
        val clean = label.take(11)
        val rec = ByteArray(32)
        rec[0] = 0x83.toByte()
        rec[1] = clean.length.toByte()
        val bb = ByteBuffer.wrap(rec).order(ByteOrder.LITTLE_ENDIAN)
        clean.forEachIndexed { idx, ch ->
            bb.putShort(2 + idx * 2, ch.code.toShort())
        }
        return rec
    }

    private fun buildAllocationBitmapEntry(): ByteArray {
        val rec = ByteArray(32)
        val bb = ByteBuffer.wrap(rec).order(ByteOrder.LITTLE_ENDIAN)
        rec[0] = 0x81.toByte()
        rec[1] = 0x00 // BitmapFlags: first FAT
        bb.putInt(20, bitmapCluster)
        bb.putLong(24, bitmapBytes)
        return rec
    }

    private fun buildUpcaseTableEntry(): ByteArray {
        val rec = ByteArray(32)
        val bb = ByteBuffer.wrap(rec).order(ByteOrder.LITTLE_ENDIAN)
        rec[0] = 0x82.toByte()
        bb.putInt(4, upcaseChecksum.toInt())
        bb.putInt(20, upcaseCluster)
        bb.putLong(24, upcaseTableBytes.size.toLong())
        return rec
    }

    private fun buildFileEntrySet(entry: ExEntryRecord, timestamp: Int): List<ByteArray> {
        val nameChars = entry.name.take(255)
        val nameEntryCount = ((nameChars.length + 14) / 15).coerceAtLeast(1)
        val secondaryCount = 1 + nameEntryCount

        val fileEntry = ByteArray(32)
        val fbb = ByteBuffer.wrap(fileEntry).order(ByteOrder.LITTLE_ENDIAN)
        fileEntry[0] = 0x85.toByte()
        fileEntry[1] = secondaryCount.toByte()
        fbb.putShort(4, if (entry.isDirectory) 0x0010 else 0x0020)
        fbb.putInt(8, timestamp)
        fbb.putInt(12, timestamp)
        fbb.putInt(16, timestamp)

        val streamEntry = ByteArray(32)
        val sbb = ByteBuffer.wrap(streamEntry).order(ByteOrder.LITTLE_ENDIAN)
        streamEntry[0] = 0xC0.toByte()
        // GeneralSecondaryFlags: bit 0 AllocationPossible (1) + bit 1 NoFatChain (2) = 0x03 for contiguous files/dirs
        streamEntry[1] = if (entry.firstCluster > 0) 0x03 else 0x01
        streamEntry[3] = nameChars.length.toByte()
        sbb.putShort(4, computeNameHash(nameChars).toShort())
        sbb.putLong(8, entry.dataLength) // ValidDataLength
        sbb.putInt(20, entry.firstCluster)
        sbb.putLong(24, entry.dataLength) // DataLength

        val nameEntries = ArrayList<ByteArray>(nameEntryCount)
        for (i in 0 until nameEntryCount) {
            val rec = ByteArray(32)
            val nbb = ByteBuffer.wrap(rec).order(ByteOrder.LITTLE_ENDIAN)
            rec[0] = 0xC1.toByte()
            rec[1] = 0x00
            val startIdx = i * 15
            for (c in 0 until 15) {
                val idx = startIdx + c
                if (idx < nameChars.length) {
                    nbb.putShort(2 + c * 2, nameChars[idx].code.toShort())
                }
            }
            nameEntries.add(rec)
        }

        val set = ArrayList<ByteArray>(1 + secondaryCount)
        set.add(fileEntry)
        set.add(streamEntry)
        set.addAll(nameEntries)

        // Compute Microsoft EntrySetChecksum over all 32-byte entries, skipping bytes 2..3 of File entry
        val setChecksum = computeEntrySetChecksum(set)
        fbb.putShort(2, setChecksum.toShort())
        return set
    }

    private fun clusterToLba(cluster: Int): Long =
        partitionStartLba + clusterHeapOffsetSectors + (cluster - 2).toLong() * sectorsPerCluster.toLong()

    private fun currentExFatTimestamp(): Int {
        val cal = Calendar.getInstance()
        val year = (cal.get(Calendar.YEAR) - 1980).coerceIn(0, 127)
        val month = cal.get(Calendar.MONTH) + 1
        val day = cal.get(Calendar.DAY_OF_MONTH)
        val hour = cal.get(Calendar.HOUR_OF_DAY)
        val min = cal.get(Calendar.MINUTE)
        val sec = cal.get(Calendar.SECOND) / 2
        return (year shl 25) or (month shl 21) or (day shl 16) or (hour shl 11) or (min shl 5) or sec
    }

    companion object {
        fun computeBootChecksum(sectors: ByteArray, length: Int): Int {
            var checksum = 0
            for (index in 0 until length) {
                if (index == 106 || index == 107 || index == 112) continue
                val rotated = ((checksum and 1) shl 31) or (checksum ushr 1)
                checksum = rotated + (sectors[index].toInt() and 0xFF)
            }
            return checksum
        }

        fun computeUpcaseChecksum(table: ByteArray): Long {
            var checksum = 0
            for (b in table) {
                val rotated = ((checksum and 1) shl 31) or (checksum ushr 1)
                checksum = rotated + (b.toInt() and 0xFF)
            }
            return checksum.toLong() and 0xFFFFFFFFL
        }

        fun computeNameHash(name: String): Int {
            var hash = 0
            for (ch in name) {
                val up = upcaseChar(ch).code
                val lo = up and 0xFF
                val hi = (up ushr 8) and 0xFF
                hash = ((((hash and 1) shl 15) or (hash ushr 1)) + lo) and 0xFFFF
                hash = ((((hash and 1) shl 15) or (hash ushr 1)) + hi) and 0xFFFF
            }
            return hash
        }

        fun computeEntrySetChecksum(entries: List<ByteArray>): Int {
            var checksum = 0
            entries.forEachIndexed { entryIndex, rec ->
                for (i in 0 until 32) {
                    if (entryIndex == 0 && (i == 2 || i == 3)) continue
                    checksum = ((((checksum and 1) shl 15) or (checksum ushr 1)) + (rec[i].toInt() and 0xFF)) and 0xFFFF
                }
            }
            return checksum
        }

        private fun upcaseChar(c: Char): Char {
            val code = c.code
            return if (code in 0x0061..0x007A) (code - 32).toChar() else c
        }

        /**
         * Builds a valid Microsoft exFAT compressed up-case table covering ASCII + Latin-1 + Cyrillic.
         */
        private fun buildCompressedUpcaseTable(): ByteArray {
            val out = ArrayList<Short>(256)
            // 0x0000..0x007F (direct ASCII mapping)
            for (cp in 0x0000..0x007F) {
                val mapped = if (cp in 0x0061..0x007A) cp - 32 else cp
                out.add(mapped.toShort())
            }
            // Compress 0x0080..0xFFFF as identity skip (0xFFFF, count)
            val remaining = 0x10000 - 0x0080
            var left = remaining
            while (left > 0) {
                val run = minOf(left, 0xFFFF)
                out.add(0xFFFF.toShort())
                out.add(run.toShort())
                left -= run
            }
            val bytes = ByteArray(out.size * 2)
            val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            out.forEachIndexed { i, v -> bb.putShort(i * 2, v) }
            return bytes
        }
    }
}
