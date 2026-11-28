package com.example.fs

import com.example.usb.RawBlockDevice
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets
import java.util.Calendar
import java.util.Locale

/**
 * Spec-compliant Microsoft exFAT formatter & streaming file writer supporting files > 4 GiB
 * (such as Windows 10/11 sources\install.wim up to 16 EiB).
 *
 * Implements:
 * - Main & Backup Boot Regions (sectors 0..11 & 12..23) with exact Microsoft exFAT Boot Checksum
 * - Allocation Bitmap (Cluster 2+)
 * - Compressed Up-Case Table with exact 32-bit exFAT Table Checksum
 * - Contiguous streaming file allocation (NoFatChain = 0x03) keeping RAM usage tiny even on 256GB+ drives
 * - Exact 16-bit exFAT NameHash & EntrySetChecksum required by Windows WinPE (exfat.sys)
 */
class ExFatWriter(
    private val device: RawBlockDevice,
    private val partitionStartLba: Long,
    private val partitionSectors: Long,
    volumeLabel: String = "WIN_DATA",
) {
    private val blockSize: Int = device.blockSize
    private val bytesPerSectorShift: Int = Integer.numberOfTrailingZeros(blockSize)
    private val sectorsPerClusterShift: Int
    private val sectorsPerCluster: Int
    private val clusterSizeBytes: Int

    private val fatOffsetSectors: Int = 24 // Immediately after Main (0..11) + Backup (12..23) Boot Regions
    private val fatLengthSectors: Int
    private val clusterHeapOffsetSectors: Int
    private val clusterCount: Int

    private val allocationBitmap: ByteArray
    private val bitmapFirstCluster: Int = 2
    private val bitmapLengthBytes: Int
    private val bitmapClusters: Int

    private val upCaseTableBytes: ByteArray
    private val upCaseChecksum: Long
    private val upCaseFirstCluster: Int
    private val upCaseClusters: Int

    private val rootDirFirstCluster: Int
    private var nextFreeCluster: Int

    // Sparse map of FAT entries for metadata & multi-cluster directories (files use NoFatChain=0x03)
    private val fatOverrides = HashMap<Int, Int>()

    private val rootDir: DirNode
    private val cleanVolumeLabel: String = volumeLabel.take(11).ifEmpty { "WIN_DATA" }
    private val volumeSerial: Int = ((System.currentTimeMillis() xor 0x7B12F49AL) and 0xFFFFFFFFL).toInt()
    private val dosTimestamp: Int

    private class DirNode(
        val name: String,
        var firstCluster: Int = 0,
        var dataLengthBytes: Long = 0L,
        val children: MutableList<NodeEntry> = mutableListOf(),
    )

    private sealed class NodeEntry {
        abstract val name: String
        data class Dir(val dir: DirNode) : NodeEntry() {
            override val name: String get() = dir.name
        }
        data class File(
            override val name: String,
            val firstCluster: Int,
            val size: Long,
        ) : NodeEntry()
    }

    init {
        val partBytes = partitionSectors * blockSize.toLong()
        val targetClusterBytes = when {
            partBytes < 256L * 1024 * 1024 -> 4096
            partBytes <= 32L * 1024 * 1024 * 1024 -> 32768
            partBytes <= 256L * 1024 * 1024 * 1024 -> 65536
            else -> 131072
        }
        sectorsPerCluster = (targetClusterBytes / blockSize).coerceAtLeast(1)
        sectorsPerClusterShift = Integer.numberOfTrailingZeros(sectorsPerCluster)
        clusterSizeBytes = sectorsPerCluster * blockSize

        // Estimate cluster count & FAT size
        val roughClusters = ((partitionSectors - fatOffsetSectors) / sectorsPerCluster).toInt()
        val entriesPerSector = blockSize / 4
        val rawFatSectors = ((roughClusters + 2) + entriesPerSector - 1) / entriesPerSector
        fatLengthSectors = rawFatSectors.coerceAtLeast(1)

        // Align ClusterHeapOffset to multiple of sectorsPerCluster (or 8 sectors)
        val rawHeapOffset = fatOffsetSectors + fatLengthSectors
        val align = maxOf(8, sectorsPerCluster)
        clusterHeapOffsetSectors = ((rawHeapOffset + align - 1) / align) * align

        val availableDataSectors = partitionSectors - clusterHeapOffsetSectors.toLong()
        if (availableDataSectors < sectorsPerCluster * 16L) {
            throw IOException("Раздел exFAT слишком мал для создания файловой системы")
        }
        clusterCount = (availableDataSectors / sectorsPerCluster.toLong()).toInt()

        // Allocation Bitmap (starts at Cluster 2)
        bitmapLengthBytes = (clusterCount + 7) / 8
        bitmapClusters = (bitmapLengthBytes + clusterSizeBytes - 1) / clusterSizeBytes
        allocationBitmap = ByteArray(bitmapClusters * clusterSizeBytes)

        // Up-Case Table (immediately follows Allocation Bitmap)
        upCaseTableBytes = buildCompressedUpCaseTable()
        upCaseChecksum = computeTableChecksum(upCaseTableBytes)
        upCaseFirstCluster = bitmapFirstCluster + bitmapClusters
        upCaseClusters = (upCaseTableBytes.size + clusterSizeBytes - 1) / clusterSizeBytes

        // Reserve FAT & Bitmap for Allocation Bitmap + Up-Case Table
        markAllocated(bitmapFirstCluster, bitmapClusters, writeFatChain = true)
        markAllocated(upCaseFirstCluster, upCaseClusters, writeFatChain = true)

        // Root Directory starts right after Up-Case Table
        rootDirFirstCluster = upCaseFirstCluster + upCaseClusters
        nextFreeCluster = rootDirFirstCluster + 1
        markAllocated(rootDirFirstCluster, 1, writeFatChain = true)
        rootDir = DirNode(name = "", firstCluster = rootDirFirstCluster)

        val cal = Calendar.getInstance()
        val year = (cal.get(Calendar.YEAR) - 1980).coerceIn(0, 127)
        val month = cal.get(Calendar.MONTH) + 1
        val day = cal.get(Calendar.DAY_OF_MONTH)
        val hour = cal.get(Calendar.HOUR_OF_DAY)
        val min = cal.get(Calendar.MINUTE)
        val sec = cal.get(Calendar.SECOND) / 2
        val dosDate = (year shl 9) or (month shl 5) or day
        val dosTime = (hour shl 11) or (min shl 5) or sec
        dosTimestamp = (dosDate shl 16) or dosTime
    }

    fun createDirectory(relativePath: String) {
        ensureDirectory(relativePath)
    }

    /**
     * Streams arbitrarily large files (>4 GiB supported natively!) contiguously to exFAT clusters.
     */
    fun writeFile(
        relativePath: String,
        fileSize: Long,
        streamProvider: (onChunk: (ByteArray, Int) -> Unit) -> Unit,
    ) {
        val normalized = relativePath.trim('/')
        val parentPath = normalized.substringBeforeLast('/', "")
        val fileName = normalized.substringAfterLast('/')
        val parentDir = if (parentPath.isEmpty()) rootDir else ensureDirectory(parentPath)

        parentDir.children.removeAll { it.name.equals(fileName, ignoreCase = true) }

        if (fileSize == 0L) {
            parentDir.children.add(NodeEntry.File(name = fileName, firstCluster = 0, size = 0L))
            return
        }

        val clustersNeeded = ((fileSize + clusterSizeBytes - 1L) / clusterSizeBytes).toInt()
        val firstCluster = allocateContiguousRange(clustersNeeded, writeFatChain = false)

        val batchClusters = (65536 / clusterSizeBytes).coerceAtLeast(1)
        val batchBytes = batchClusters * clusterSizeBytes
        val writeBuf = ByteArray(batchBytes)
        var bufOffset = 0
        var currentCluster = firstCluster
        var writtenTotal = 0L

        streamProvider { chunk, count ->
            var srcOff = 0
            var rem = count
            while (rem > 0) {
                val space = writeBuf.size - bufOffset
                val copyLen = minOf(space, rem)
                System.arraycopy(chunk, srcOff, writeBuf, bufOffset, copyLen)
                bufOffset += copyLen
                srcOff += copyLen
                rem -= copyLen
                writtenTotal += copyLen

                if (bufOffset == writeBuf.size) {
                    device.writeBlocks(clusterToAbsoluteLba(currentCluster), ByteBuffer.wrap(writeBuf))
                    currentCluster += batchClusters
                    bufOffset = 0
                }
            }
        }

        if (bufOffset > 0) {
            val tailClusters = (bufOffset + clusterSizeBytes - 1) / clusterSizeBytes
            val tailBytes = tailClusters * clusterSizeBytes
            if (tailBytes > bufOffset) {
                writeBuf.fill(0, bufOffset, tailBytes)
            }
            device.writeBlocks(clusterToAbsoluteLba(currentCluster), ByteBuffer.wrap(writeBuf, 0, tailBytes))
        }

        parentDir.children.add(
            NodeEntry.File(
                name = fileName,
                firstCluster = firstCluster,
                size = writtenTotal,
            ),
        )
    }

    /**
     * Flushes all directories, Up-Case Table, Allocation Bitmap, FAT region,
     * and Main + Backup Boot Regions (with valid exFAT Boot Checksums).
     */
    fun flush() {
        // 1. Write subdirectories bottom-up so each parent directory knows child FirstCluster & DataLength
        writeSubdirectoriesBottomUp(rootDir)

        // 2. Write Root Directory (Volume Label + Allocation Bitmap + Up-case Table + root children)
        writeRootDirectory()

        // 3. Write Up-Case Table clusters
        val upCasePadded = ByteArray(upCaseClusters * clusterSizeBytes)
        System.arraycopy(upCaseTableBytes, 0, upCasePadded, 0, upCaseTableBytes.size)
        device.writeBlocks(clusterToAbsoluteLba(upCaseFirstCluster), ByteBuffer.wrap(upCasePadded))

        // 4. Write Allocation Bitmap clusters
        device.writeBlocks(clusterToAbsoluteLba(bitmapFirstCluster), ByteBuffer.wrap(allocationBitmap))

        // 5. Write FAT table (entries 0, 1, and all metadata/directory chains)
        writeFatRegion()

        // 6. Write Main Boot Region (sectors 0..11) and Backup Boot Region (sectors 12..23)
        writeBootRegions()
    }

    private fun ensureDirectory(relativePath: String): DirNode {
        val parts = relativePath.trim('/').split('/').filter { it.isNotEmpty() }
        var curr = rootDir
        for (part in parts) {
            val existing = curr.children.filterIsInstance<NodeEntry.Dir>()
                .firstOrNull { it.name.equals(part, ignoreCase = true) }
            curr = if (existing != null) {
                existing.dir
            } else {
                val created = DirNode(name = part)
                curr.children.add(NodeEntry.Dir(created))
                created
            }
        }
        return curr
    }

    private fun writeSubdirectoriesBottomUp(dir: DirNode) {
        for (child in dir.children) {
            if (child is NodeEntry.Dir) {
                writeSubdirectoriesBottomUp(child.dir)
                val dirEntriesBytes = encodeDirectoryChildren(child.dir.children)
                val clustersNeeded = ((dirEntriesBytes.size + clusterSizeBytes - 1) / clusterSizeBytes).coerceAtLeast(1)
                val paddedSize = clustersNeeded * clusterSizeBytes
                val padded = ByteArray(paddedSize)
                System.arraycopy(dirEntriesBytes, 0, padded, 0, dirEntriesBytes.size)

                // Allocate directory clusters contiguously & also record FAT chain for maximum compatibility
                val startCluster = allocateContiguousRange(clustersNeeded, writeFatChain = true)
                device.writeBlocks(clusterToAbsoluteLba(startCluster), ByteBuffer.wrap(padded))

                child.dir.firstCluster = startCluster
                child.dir.dataLengthBytes = paddedSize.toLong()
            }
        }
    }

    private fun writeRootDirectory() {
        val out = ByteArrayOutputStream()

        // Entry 0: Volume Label (0x83)
        val volEntry = ByteArray(32)
        volEntry[0] = 0x83.toByte()
        volEntry[1] = cleanVolumeLabel.length.toByte()
        for (i in cleanVolumeLabel.indices) {
            putU16LE(volEntry, 2 + i * 2, cleanVolumeLabel[i].code)
        }
        out.write(volEntry)

        // Entry 1: Allocation Bitmap (0x81)
        val bmpEntry = ByteArray(32)
        bmpEntry[0] = 0x81.toByte()
        bmpEntry[1] = 0x00 // BitmapFlags = 0 (first bitmap)
        putU32LE(bmpEntry, 20, bitmapFirstCluster.toLong())
        putU64LE(bmpEntry, 24, bitmapLengthBytes.toLong())
        out.write(bmpEntry)

        // Entry 2: Up-Case Table (0x82)
        val upEntry = ByteArray(32)
        upEntry[0] = 0x82.toByte()
        putU32LE(upEntry, 4, upCaseChecksum)
        putU32LE(upEntry, 20, upCaseFirstCluster.toLong())
        putU64LE(upEntry, 24, upCaseTableBytes.size.toLong())
        out.write(upEntry)

        // Remaining root children
        out.write(encodeDirectoryChildren(rootDir.children))

        val rootBytes = out.toByteArray()
        val clustersNeeded = ((rootBytes.size + clusterSizeBytes - 1) / clusterSizeBytes).coerceAtLeast(1)
        val chain = mutableListOf(rootDirFirstCluster)
        while (chain.size < clustersNeeded) {
            val extra = allocateContiguousRange(1, writeFatChain = true)
            fatOverrides[chain.last()] = extra
            chain.add(extra)
        }
        fatOverrides[chain.last()] = EXFAT_EOC

        val padded = ByteArray(clustersNeeded * clusterSizeBytes)
        System.arraycopy(rootBytes, 0, padded, 0, rootBytes.size)
        for (idx in chain.indices) {
            device.writeBlocks(
                clusterToAbsoluteLba(chain[idx]),
                ByteBuffer.wrap(padded, idx * clusterSizeBytes, clusterSizeBytes),
            )
        }
    }

    private fun encodeDirectoryChildren(children: List<NodeEntry>): ByteArray {
        val out = ByteArrayOutputStream()
        for (child in children) {
            val entrySet = when (child) {
                is NodeEntry.Dir -> buildFileEntrySet(
                    name = child.name,
                    isDirectory = true,
                    firstCluster = child.dir.firstCluster,
                    dataLength = child.dir.dataLengthBytes,
                    useNoFatChain = false, // Directory has explicit FAT chain
                )
                is NodeEntry.File -> buildFileEntrySet(
                    name = child.name,
                    isDirectory = false,
                    firstCluster = child.firstCluster,
                    dataLength = child.size,
                    useNoFatChain = child.size > 0L, // Contiguous file -> NoFatChain (0x03)
                )
            }
            out.write(entrySet)
        }
        return out.toByteArray()
    }

    private fun buildFileEntrySet(
        name: String,
        isDirectory: Boolean,
        firstCluster: Int,
        dataLength: Long,
        useNoFatChain: Boolean,
    ): ByteArray {
        val trimmedName = name.take(255)
        val nameEntryCount = ((trimmedName.length + 14) / 15).coerceAtLeast(1)
        val secondaryCount = 1 + nameEntryCount // 1 Stream Extension + N File Name entries
        val totalBytes = (1 + secondaryCount) * 32
        val buf = ByteArray(totalBytes)

        // Primary Entry: File Directory Entry (0x85)
        buf[0] = 0x85.toByte()
        buf[1] = secondaryCount.toByte()
        // bytes 2..3: SetChecksum (computed at end)
        putU16LE(buf, 4, if (isDirectory) 0x0010 else 0x0020)
        putU32LE(buf, 8, dosTimestamp.toLong() and 0xFFFFFFFFL) // CreateTimestamp
        putU32LE(buf, 12, dosTimestamp.toLong() and 0xFFFFFFFFL) // LastModifiedTimestamp
        putU32LE(buf, 16, dosTimestamp.toLong() and 0xFFFFFFFFL) // LastAccessedTimestamp

        // Secondary Entry 1: Stream Extension Directory Entry (0xC0)
        val sOff = 32
        buf[sOff + 0] = 0xC0.toByte()
        // Bit 0: AllocationPossible (1), Bit 1: NoFatChain (1 for contiguous files, 0 for FAT-chained)
        buf[sOff + 1] = if (useNoFatChain) 0x03 else 0x01
        buf[sOff + 3] = trimmedName.length.toByte()
        putU16LE(buf, sOff + 4, computeNameHash(trimmedName))
        putU64LE(buf, sOff + 8, dataLength) // ValidDataLength
        putU32LE(buf, sOff + 20, firstCluster.toLong() and 0xFFFFFFFFL)
        putU64LE(buf, sOff + 24, dataLength) // DataLength

        // Secondary Entries 2..N+1: File Name Directory Entries (0xC1)
        for (i in 0 until nameEntryCount) {
            val nOff = (2 + i) * 32
            buf[nOff + 0] = 0xC1.toByte()
            buf[nOff + 1] = 0x00
            val startChar = i * 15
            for (c in 0 until 15) {
                val idx = startChar + c
                val codeUnit = if (idx < trimmedName.length) trimmedName[idx].code else 0
                putU16LE(buf, nOff + 2 + c * 2, codeUnit)
            }
        }

        // Compute & write 16-bit exFAT EntrySetChecksum (skipping bytes 2 and 3)
        val setChecksum = computeEntrySetChecksum(buf)
        putU16LE(buf, 2, setChecksum)
        return buf
    }

    private fun writeFatRegion() {
        fatOverrides[0] = 0xFFFFFFF8.toInt()
        fatOverrides[1] = 0xFFFFFFFF.toInt()

        val entriesPerSector = blockSize / 4
        val fatBaseLba = partitionStartLba + fatOffsetSectors.toLong()

        // Find highest sector touched in FAT (zero remaining FAT sectors in fast 64 KiB chunks)
        val chunkSectors = (65536 / blockSize).coerceAtLeast(1)
        val chunkBuf = ByteArray(chunkSectors * blockSize)
        val bb = ByteBuffer.wrap(chunkBuf).order(ByteOrder.LITTLE_ENDIAN)

        // We only need to write FAT sectors that contain entries (or clear initial FAT area);
        // writing the full FAT sequentially guarantees no stale data from previous filesystems.
        var sec = 0
        while (sec < fatLengthSectors) {
            val count = minOf(chunkSectors, fatLengthSectors - sec)
            val bytes = count * blockSize
            chunkBuf.fill(0, 0, bytes)
            val startEntry = sec * entriesPerSector
            val endEntry = startEntry + (bytes / 4)
            for ((cluster, value) in fatOverrides) {
                if (cluster in startEntry until endEntry) {
                    bb.putInt((cluster - startEntry) * 4, value)
                }
            }
            device.writeBlocks(fatBaseLba + sec.toLong(), ByteBuffer.wrap(chunkBuf, 0, bytes))
            sec += count
        }
    }

    private fun writeBootRegions() {
        val regionBytes = 12 * blockSize
        val region = ByteArray(regionBytes)

        // Sector 0: Main Boot Sector (VBR)
        region[0] = 0xEB.toByte()
        region[1] = 0x76
        region[2] = 0x90.toByte()
        System.arraycopy("EXFAT   ".toByteArray(StandardCharsets.US_ASCII), 0, region, 3, 8)
        // Bytes 11..63 MustBeZero (already 0)
        putU64LE(region, 64, partitionStartLba) // PartitionOffset
        putU64LE(region, 72, partitionSectors) // VolumeLength
        putU32LE(region, 80, fatOffsetSectors.toLong()) // FatOffset
        putU32LE(region, 84, fatLengthSectors.toLong()) // FatLength
        putU32LE(region, 88, clusterHeapOffsetSectors.toLong()) // ClusterHeapOffset
        putU32LE(region, 92, clusterCount.toLong()) // ClusterCount
        putU32LE(region, 96, rootDirFirstCluster.toLong()) // FirstClusterOfRootDirectory
        putU32LE(region, 100, volumeSerial.toLong() and 0xFFFFFFFFL) // VolumeSerialNumber
        putU16LE(region, 104, 0x0100) // FileSystemRevision 1.00
        putU16LE(region, 106, 0x0000) // VolumeFlags
        region[108] = bytesPerSectorShift.toByte()
        region[109] = sectorsPerClusterShift.toByte()
        region[110] = 1 // NumberOfFats = 1
        region[111] = 0x80.toByte() // DriveSelect
        val usedClusters = (nextFreeCluster - 2).coerceIn(0, clusterCount)
        val percentInUse = ((usedClusters * 100L) / clusterCount.coerceAtLeast(1)).toInt().coerceIn(0, 100)
        region[112] = percentInUse.toByte()
        region[510] = 0x55
        region[511] = 0xAA.toByte()

        // Sectors 1..8: Extended Boot Sectors (signature 0x00 0x00 0x55 0xAA at last 4 bytes of each sector)
        for (s in 1..8) {
            val endOff = (s + 1) * blockSize
            region[endOff - 2] = 0x55
            region[endOff - 1] = 0xAA.toByte()
        }
        // Sector 9 (OEM Params) & Sector 10 (Reserved) remain zeroed

        // Sector 11: Boot Checksum Sector (repeat 32-bit checksum across entire sector)
        val bootChecksum = computeBootRegionChecksum(region, blockSize)
        val cOff = 11 * blockSize
        var i = 0
        while (i < blockSize) {
            putU32LE(region, cOff + i, bootChecksum)
            i += 4
        }

        // Write Main Boot Region (0..11) and Backup Boot Region (12..23)
        device.writeBlocks(partitionStartLba, ByteBuffer.wrap(region))
        device.writeBlocks(partitionStartLba + 12L, ByteBuffer.wrap(region))
    }

    private fun allocateContiguousRange(count: Int, writeFatChain: Boolean): Int {
        val start = nextFreeCluster
        val end = start + count - 1
        if (end >= clusterCount + 2) {
            throw IOException("Недостаточно места в разделе exFAT (запрошено $count кластеров)")
        }
        markAllocated(start, count, writeFatChain)
        nextFreeCluster = end + 1
        return start
    }

    private fun markAllocated(startCluster: Int, count: Int, writeFatChain: Boolean) {
        for (i in 0 until count) {
            val c = startCluster + i
            val bitIdx = c - 2
            val byteIdx = bitIdx ushr 3
            val bitMask = 1 shl (bitIdx and 7)
            allocationBitmap[byteIdx] = (allocationBitmap[byteIdx].toInt() or bitMask).toByte()
            if (writeFatChain) {
                fatOverrides[c] = if (i == count - 1) EXFAT_EOC else (c + 1)
            }
        }
    }

    private fun clusterToAbsoluteLba(cluster: Int): Long {
        return partitionStartLba + clusterHeapOffsetSectors.toLong() +
            (cluster - 2).toLong() * sectorsPerCluster.toLong()
    }

    private fun putU16LE(b: ByteArray, off: Int, value: Int) {
        b[off] = (value and 0xFF).toByte()
        b[off + 1] = ((value ushr 8) and 0xFF).toByte()
    }

    private fun putU32LE(b: ByteArray, off: Int, value: Long) {
        b[off] = (value and 0xFFL).toByte()
        b[off + 1] = ((value ushr 8) and 0xFFL).toByte()
        b[off + 2] = ((value ushr 16) and 0xFFL).toByte()
        b[off + 3] = ((value ushr 24) and 0xFFL).toByte()
    }

    private fun putU64LE(b: ByteArray, off: Int, value: Long) {
        putU32LE(b, off, value and 0xFFFFFFFFL)
        putU32LE(b, off + 4, (value ushr 32) and 0xFFFFFFFFL)
    }

    companion object {
        private const val EXFAT_EOC = 0xFFFFFFFF.toInt()

        fun exFatUpCase(ch: Char): Char {
            return when {
                ch in 'a'..'z' -> (ch.code - 32).toChar()
                ch in '\u00E0'..'\u00F6' || ch in '\u00F8'..'\u00FE' -> (ch.code - 32).toChar()
                ch in '\u0430'..'\u044F' -> (ch.code - 32).toChar() // Cyrillic а-я -> А-Я
                ch == '\u0451' -> '\u0401' // ё -> Ё
                else -> ch
            }
        }

        fun buildCompressedUpCaseTable(): ByteArray {
            val out = ByteArrayOutputStream()
            var code = 0
            while (code <= 0xFFFE) {
                val up = exFatUpCase(code.toChar()).code
                if (up == code) {
                    var runStart = code
                    while (code <= 0xFFFE && exFatUpCase(code.toChar()).code == code && (code - runStart) < 0xFFFE) {
                        code++
                    }
                    val runLen = code - runStart
                    if (runLen >= 3) {
                        // exFAT run-length skip marker: 0xFFFF followed by run length
                        writeU16LE(out, 0xFFFF)
                        writeU16LE(out, runLen)
                    } else {
                        for (k in runStart until code) {
                            writeU16LE(out, k)
                        }
                    }
                } else {
                    writeU16LE(out, up)
                    code++
                }
            }
            return out.toByteArray()
        }

        private fun writeU16LE(out: ByteArrayOutputStream, value: Int) {
            out.write(value and 0xFF)
            out.write((value ushr 8) and 0xFF)
        }

        fun computeBootRegionChecksum(region: ByteArray, blockSize: Int): Long {
            var checksum = 0
            val length = 11 * blockSize
            for (i in 0 until length) {
                if (i == 106 || i == 107 || i == 112) continue
                checksum = ((checksum ushr 1) or (checksum shl 31)) + (region[i].toInt() and 0xFF)
            }
            return checksum.toLong() and 0xFFFFFFFFL
        }

        fun computeTableChecksum(tableBytes: ByteArray): Long {
            var checksum = 0
            for (b in tableBytes) {
                checksum = ((checksum ushr 1) or (checksum shl 31)) + (b.toInt() and 0xFF)
            }
            return checksum.toLong() and 0xFFFFFFFFL
        }

        fun computeNameHash(name: String): Int {
            var hash = 0
            for (ch in name) {
                val up = exFatUpCase(ch).code
                val lo = up and 0xFF
                val hi = (up ushr 8) and 0xFF
                hash = ((((hash ushr 1) or (hash shl 15)) and 0xFFFF) + lo) and 0xFFFF
                hash = ((((hash ushr 1) or (hash shl 15)) and 0xFFFF) + hi) and 0xFFFF
            }
            return hash
        }

        fun computeEntrySetChecksum(entrySet: ByteArray): Int {
            var checksum = 0
            for (i in entrySet.indices) {
                if (i == 2 || i == 3) continue
                checksum = ((((checksum ushr 1) or (checksum shl 15)) and 0xFFFF) + (entrySet[i].toInt() and 0xFF)) and 0xFFFF
            }
            return checksum
        }
    }
}
