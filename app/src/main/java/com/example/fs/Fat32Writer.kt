package com.example.fs

import com.example.usb.RawBlockDevice
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets
import java.util.Calendar
import java.util.Locale

/**
 * Spec-compliant Microsoft FAT32 formatter & streaming file writer with full VFAT Long File Names (LFN).
 *
 * Used for Partition 1 (BOOT_EFI) so UEFI firmware natively reads \efi\boot\bootx64.efi, \boot\bcd,
 * and \sources\boot.wim without requiring third-party UEFI filesystem drivers (Secure Boot compatible).
 */
class Fat32Writer(
    private val device: RawBlockDevice,
    private val partitionStartLba: Long,
    private val partitionSectors: Long,
    volumeLabel: String = "BOOT_EFI",
) {
    private val blockSize: Int = device.blockSize
    private val cleanVolumeLabel: String = volumeLabel.uppercase(Locale.US)
        .filter { it in 'A'..'Z' || it in '0'..'9' || it == '_' || it == '-' || it == ' ' }
        .take(11)
        .ifEmpty { "BOOT_EFI" }

    private val reservedSectors: Int = 32
    private val numFats: Int = 2
    private val sectorsPerCluster: Int
    private val fatSizeSectors: Int
    private val totalClusters: Int
    private val clusterSizeBytes: Int
    private val dataStartSector: Long // Partition-relative LBA of Cluster 2

    private val fat: IntArray
    private var nextFreeCluster: Int = 3 // Cluster 2 is reserved for Root Directory

    private val rootDir = DirNode(name = "", parent = null)
    private val volumeSerial: Int = ((System.currentTimeMillis() xor 0x3E7A19C5L) and 0xFFFFFFFFL).toInt()
    private val dosTime: Int
    private val dosDate: Int

    private class DirNode(
        val name: String,
        val parent: DirNode?,
        var firstCluster: Int = 0,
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
        sectorsPerCluster = chooseSectorsPerCluster(partBytes, blockSize)
        clusterSizeBytes = sectorsPerCluster * blockSize

        // Iterative Microsoft FAT32 FAT size calculation
        val tmpVal1 = partitionSectors - reservedSectors
        val tmpVal2 = (256L * sectorsPerCluster + numFats) / 2L
        var computedFatSectors = ((tmpVal1 + tmpVal2 - 1L) / tmpVal2).toInt().coerceAtLeast(1)
        var computedClusters = ((partitionSectors - reservedSectors - numFats.toLong() * computedFatSectors) / sectorsPerCluster).toInt()

        // Ensure FAT has enough entries for (computedClusters + 2)
        val entriesPerSector = blockSize / 4
        val requiredFatSectors = ((computedClusters + 2) + entriesPerSector - 1) / entriesPerSector
        if (requiredFatSectors > computedFatSectors) {
            computedFatSectors = requiredFatSectors
            computedClusters = ((partitionSectors - reservedSectors - numFats.toLong() * computedFatSectors) / sectorsPerCluster).toInt()
        }

        if (computedClusters < 65525) {
            throw IOException(
                "Раздел FAT32 слишком мал ($computedClusters кластеров < 65525). " +
                    "Увеличьте размер загрузочного раздела.",
            )
        }

        fatSizeSectors = computedFatSectors
        totalClusters = computedClusters
        dataStartSector = reservedSectors.toLong() + numFats.toLong() * fatSizeSectors.toLong()

        fat = IntArray(totalClusters + 2)
        fat[0] = 0x0FFFFFF8
        fat[1] = 0x0FFFFFFF
        fat[2] = FAT_EOC // Root directory initially 1 cluster (extended on flush if needed)
        rootDir.firstCluster = 2

        val cal = Calendar.getInstance()
        val year = (cal.get(Calendar.YEAR) - 1980).coerceIn(0, 127)
        val month = cal.get(Calendar.MONTH) + 1
        val day = cal.get(Calendar.DAY_OF_MONTH)
        val hour = cal.get(Calendar.HOUR_OF_DAY)
        val min = cal.get(Calendar.MINUTE)
        val sec = cal.get(Calendar.SECOND) / 2
        dosDate = (year shl 9) or (month shl 5) or day
        dosTime = (hour shl 11) or (min shl 5) or sec
    }

    fun createDirectory(relativePath: String) {
        ensureDirectory(relativePath)
    }

    /**
     * Streams a file directly to FAT32 clusters in aligned 64 KiB USB write batches.
     */
    fun writeFile(
        relativePath: String,
        fileSize: Long,
        streamProvider: (onChunk: (ByteArray, Int) -> Unit) -> Unit,
    ) {
        if (fileSize > 0xFFFFFFFFL) {
            throw IOException("Файл $relativePath превышает лимит FAT32 (4 ГБ)")
        }
        val normalized = relativePath.trim('/')
        val parentPath = normalized.substringBeforeLast('/', "")
        val fileName = normalized.substringAfterLast('/')
        val parentDir = if (parentPath.isEmpty()) rootDir else ensureDirectory(parentPath)

        // Replace existing entry with same name if present
        parentDir.children.removeAll { it.name.equals(fileName, ignoreCase = true) }

        if (fileSize == 0L) {
            parentDir.children.add(NodeEntry.File(name = fileName, firstCluster = 0, size = 0L))
            return
        }

        val clustersNeeded = ((fileSize + clusterSizeBytes - 1L) / clusterSizeBytes).toInt()
        val firstCluster = allocateContiguousClusters(clustersNeeded)

        // Batch up to 64 KiB aligned on cluster boundaries for fast USB writes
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
                    val lba = clusterToAbsoluteLba(currentCluster)
                    device.writeBlocks(lba, ByteBuffer.wrap(writeBuf))
                    currentCluster += batchClusters
                    bufOffset = 0
                }
            }
        }

        // Flush remaining partial buffer padded to cluster boundary
        if (bufOffset > 0) {
            val tailClusters = (bufOffset + clusterSizeBytes - 1) / clusterSizeBytes
            val tailBytes = tailClusters * clusterSizeBytes
            if (tailBytes > bufOffset) {
                writeBuf.fill(0, bufOffset, tailBytes)
            }
            val lba = clusterToAbsoluteLba(currentCluster)
            device.writeBlocks(lba, ByteBuffer.wrap(writeBuf, 0, tailBytes))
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
     * Writes all directory structures (with LFN + 8.3 entries), FAT1 & FAT2 tables,
     * Primary + Backup VBR boot sectors, and FSInfo sectors.
     */
    fun flush() {
        // 1. Pre-assign starting cluster for every subdirectory (root is already cluster 2)
        assignSubdirInitialClusters(rootDir)

        // 2. Encode and write all directory clusters
        writeDirectoryTree(rootDir)

        // 3. Write FAT1 and FAT2 sequentially in 64 KiB blocks
        writeFatTables()

        // 4. Write VBR (sector 0), FSInfo (sector 1), Backup VBR (sector 6), Backup FSInfo (sector 7)
        writeBootAndFsInfo()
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
                val created = DirNode(name = part, parent = curr)
                curr.children.add(NodeEntry.Dir(created))
                created
            }
        }
        return curr
    }

    private fun allocateContiguousClusters(count: Int): Int {
        if (count <= 0) return 0
        val start = nextFreeCluster
        val end = start + count - 1
        if (end >= totalClusters + 2) {
            throw IOException("Недостаточно места в разделе FAT32 (запрошено $count кластеров)")
        }
        for (c in start until end) {
            fat[c] = c + 1
        }
        fat[end] = FAT_EOC
        nextFreeCluster = end + 1
        return start
    }

    private fun allocateSingleCluster(): Int = allocateContiguousClusters(1)

    private fun assignSubdirInitialClusters(dir: DirNode) {
        for (child in dir.children) {
            if (child is NodeEntry.Dir) {
                if (child.dir.firstCluster == 0) {
                    child.dir.firstCluster = allocateSingleCluster()
                }
                assignSubdirInitialClusters(child.dir)
            }
        }
    }

    private fun writeDirectoryTree(dir: DirNode) {
        val rawEntries = mutableListOf<ByteArray>()

        if (dir === rootDir) {
            // Volume label entry in root directory
            val volEntry = ByteArray(32)
            val labelBytes = cleanVolumeLabel.padEnd(11, ' ').toByteArray(StandardCharsets.US_ASCII)
            System.arraycopy(labelBytes, 0, volEntry, 0, 11)
            volEntry[11] = 0x08 // ATTR_VOLUME_ID
            putU16LE(volEntry, 22, dosTime)
            putU16LE(volEntry, 24, dosDate)
            rawEntries.add(volEntry)
        } else {
            // "." entry pointing to self
            rawEntries.add(buildShortEntry(".          ", 0x10, dir.firstCluster, 0L))
            // ".." entry pointing to parent (0 if parent is Root Directory per FAT32 spec)
            val parentCluster = if (dir.parent === rootDir || dir.parent == null) 0 else dir.parent.firstCluster
            rawEntries.add(buildShortEntry("..         ", 0x10, parentCluster, 0L))
        }

        val usedShortNames = HashSet<String>()
        for (child in dir.children) {
            val shortName = generateUniqueShortName(child.name, usedShortNames)
            val needsLfn = requiresLongFileName(child.name, shortName)
            if (needsLfn) {
                val checksum = shortNameChecksum(shortName)
                rawEntries.addAll(buildLfnEntries(child.name, checksum))
            }
            when (child) {
                is NodeEntry.Dir -> {
                    rawEntries.add(buildShortEntry(shortName, 0x10, child.dir.firstCluster, 0L))
                }
                is NodeEntry.File -> {
                    rawEntries.add(buildShortEntry(shortName, 0x20, child.firstCluster, child.size))
                }
            }
        }

        // Pack 32-byte entries into cluster chain (first cluster already allocated; allocate extras if needed)
        val totalBytes = rawEntries.size * 32
        val clustersNeeded = ((totalBytes + clusterSizeBytes - 1) / clusterSizeBytes).coerceAtLeast(1)
        val chain = mutableListOf(dir.firstCluster)
        while (chain.size < clustersNeeded) {
            val extra = allocateSingleCluster()
            fat[chain.last()] = extra
            chain.add(extra)
        }
        fat[chain.last()] = FAT_EOC

        val fullDirBytes = ByteArray(clustersNeeded * clusterSizeBytes)
        for (i in rawEntries.indices) {
            System.arraycopy(rawEntries[i], 0, fullDirBytes, i * 32, 32)
        }

        for (idx in chain.indices) {
            val lba = clusterToAbsoluteLba(chain[idx])
            device.writeBlocks(lba, ByteBuffer.wrap(fullDirBytes, idx * clusterSizeBytes, clusterSizeBytes))
        }

        for (child in dir.children) {
            if (child is NodeEntry.Dir) {
                writeDirectoryTree(child.dir)
            }
        }
    }

    private fun writeFatTables() {
        val fatBytesTotal = fatSizeSectors * blockSize
        val chunkSectors = (65536 / blockSize).coerceAtLeast(1)
        val chunkBuf = ByteArray(chunkSectors * blockSize)
        val bb = ByteBuffer.wrap(chunkBuf).order(ByteOrder.LITTLE_ENDIAN)

        for (fatIndex in 0 until numFats) {
            val fatBaseLba = partitionStartLba + reservedSectors.toLong() + fatIndex.toLong() * fatSizeSectors.toLong()
            var sectorOffset = 0
            while (sectorOffset < fatSizeSectors) {
                val secCount = minOf(chunkSectors, fatSizeSectors - sectorOffset)
                val byteCount = secCount * blockSize
                val startEntry = (sectorOffset * blockSize) / 4
                val entryCount = byteCount / 4
                for (i in 0 until entryCount) {
                    val idx = startEntry + i
                    val v = if (idx < fat.size) fat[idx] else 0
                    bb.putInt(i * 4, v)
                }
                device.writeBlocks(fatBaseLba + sectorOffset.toLong(), ByteBuffer.wrap(chunkBuf, 0, byteCount))
                sectorOffset += secCount
            }
        }
        check(fatBytesTotal > 0)
    }

    private fun writeBootAndFsInfo() {
        // Zero reserved area sectors 2..5 and 8..31 cleanly
        val zeroSec = ByteArray(blockSize)
        for (s in 2 until reservedSectors) {
            if (s == 6 || s == 7) continue
            device.writeBlocks(partitionStartLba + s.toLong(), ByteBuffer.wrap(zeroSec))
        }

        // VBR Boot Sector (Sector 0 & Backup Sector 6)
        val vbr = ByteArray(blockSize)
        vbr[0] = 0xEB.toByte()
        vbr[1] = 0x58
        vbr[2] = 0x90.toByte()
        System.arraycopy("MSDOS5.0".toByteArray(StandardCharsets.US_ASCII), 0, vbr, 3, 8)
        putU16LE(vbr, 11, blockSize)
        vbr[13] = sectorsPerCluster.toByte()
        putU16LE(vbr, 14, reservedSectors)
        vbr[16] = numFats.toByte()
        putU16LE(vbr, 17, 0) // RootEntCnt = 0 for FAT32
        putU16LE(vbr, 19, 0) // TotSec16 = 0
        vbr[21] = 0xF8.toByte() // Media descriptor
        putU16LE(vbr, 22, 0) // FATSz16 = 0
        putU16LE(vbr, 24, 63) // SecPerTrk
        putU16LE(vbr, 26, 255) // NumHeads
        putU32LE(vbr, 28, partitionStartLba) // HiddSec
        putU32LE(vbr, 32, partitionSectors) // TotSec32
        putU32LE(vbr, 36, fatSizeSectors.toLong()) // FATSz32
        putU16LE(vbr, 40, 0) // ExtFlags
        putU16LE(vbr, 42, 0) // FSVer 0.0
        putU32LE(vbr, 44, 2L) // RootClus = 2
        putU16LE(vbr, 48, 1) // FSInfo sector = 1
        putU16LE(vbr, 50, 6) // Backup Boot Sector = 6
        vbr[64] = 0x80.toByte() // DrvNum
        vbr[66] = 0x29 // Extended boot signature
        putU32LE(vbr, 67, volumeSerial.toLong() and 0xFFFFFFFFL)
        System.arraycopy(cleanVolumeLabel.padEnd(11, ' ').toByteArray(StandardCharsets.US_ASCII), 0, vbr, 71, 11)
        System.arraycopy("FAT32   ".toByteArray(StandardCharsets.US_ASCII), 0, vbr, 82, 8)
        vbr[510] = 0x55
        vbr[511] = 0xAA.toByte()

        device.writeBlocks(partitionStartLba, ByteBuffer.wrap(vbr))
        device.writeBlocks(partitionStartLba + 6L, ByteBuffer.wrap(vbr))

        // FSInfo Sector (Sector 1 & Backup Sector 7)
        val fsInfo = ByteArray(blockSize)
        val freeCount = ((totalClusters + 2) - nextFreeCluster).coerceAtLeast(0).toLong()
        putU32LE(fsInfo, 0, 0x41615252L) // LeadSig
        putU32LE(fsInfo, 484, 0x61417272L) // StrucSig
        putU32LE(fsInfo, 488, freeCount) // Free_Count
        putU32LE(fsInfo, 492, nextFreeCluster.toLong()) // Nxt_Free
        putU32LE(fsInfo, 508, 0xAA550000L) // TrailSig

        device.writeBlocks(partitionStartLba + 1L, ByteBuffer.wrap(fsInfo))
        device.writeBlocks(partitionStartLba + 7L, ByteBuffer.wrap(fsInfo))
    }

    private fun buildShortEntry(shortName11: String, attr: Int, firstCluster: Int, fileSize: Long): ByteArray {
        val e = ByteArray(32)
        val bytes = shortName11.padEnd(11, ' ').toByteArray(StandardCharsets.US_ASCII)
        System.arraycopy(bytes, 0, e, 0, 11)
        e[11] = attr.toByte()
        putU16LE(e, 14, dosTime)
        putU16LE(e, 16, dosDate)
        putU16LE(e, 18, dosDate)
        putU16LE(e, 20, (firstCluster ushr 16) and 0xFFFF) // FirstClusterHI
        putU16LE(e, 22, dosTime)
        putU16LE(e, 24, dosDate)
        putU16LE(e, 26, firstCluster and 0xFFFF) // FirstClusterLO
        putU32LE(e, 28, fileSize)
        return e
    }

    private fun buildLfnEntries(longName: String, checksum: Int): List<ByteArray> {
        val entryCount = (longName.length + 12) / 13
        val result = ArrayList<ByteArray>(entryCount)

        // LFN entries are stored in reverse order (last chunk first with 0x40 flag)
        for (seq in entryCount downTo 1) {
            val e = ByteArray(32)
            val ord = if (seq == entryCount) (seq or 0x40) else seq
            e[0] = ord.toByte()
            e[11] = 0x0F // ATTR_LONG_NAME
            e[12] = 0x00
            e[13] = checksum.toByte()
            e[26] = 0x00
            e[27] = 0x00

            val charStart = (seq - 1) * 13
            val charOffsets = intArrayOf(1, 3, 5, 7, 9, 14, 16, 18, 20, 22, 24, 28, 30)
            for (i in 0 until 13) {
                val idx = charStart + i
                val codeUnit = when {
                    idx < longName.length -> longName[idx].code
                    idx == longName.length -> 0x0000
                    else -> 0xFFFF
                }
                putU16LE(e, charOffsets[i], codeUnit)
            }
            result.add(e)
        }
        return result
    }

    private fun generateUniqueShortName(name: String, used: MutableSet<String>): String {
        val trimmed = name.trim().trimStart('.')
        val dotIdx = trimmed.lastIndexOf('.')
        val rawBase = if (dotIdx > 0) trimmed.substring(0, dotIdx) else trimmed
        val rawExt = if (dotIdx > 0) trimmed.substring(dotIdx + 1) else ""

        val cleanBase = sanitizeShortPart(rawBase).ifEmpty { "FILE" }
        val cleanExt = sanitizeShortPart(rawExt).take(3)

        val direct = cleanBase.take(8).padEnd(8, ' ') + cleanExt.padEnd(3, ' ')
        if (cleanBase.length <= 8 && rawBase.uppercase(Locale.US) == cleanBase &&
            rawExt.length <= 3 && rawExt.uppercase(Locale.US) == cleanExt &&
            used.add(direct)
        ) {
            return direct
        }

        var num = 1
        while (true) {
            val suffix = "~$num"
            val prefixLen = (8 - suffix.length).coerceAtLeast(1)
            val candidate = (cleanBase.take(prefixLen) + suffix).padEnd(8, ' ') + cleanExt.padEnd(3, ' ')
            if (used.add(candidate)) return candidate
            num++
        }
    }

    private fun sanitizeShortPart(part: String): String {
        val sb = StringBuilder()
        for (c in part.uppercase(Locale.US)) {
            if (c in 'A'..'Z' || c in '0'..'9' || c == '_' || c == '-' || c == '$' || c == '!') {
                sb.append(c)
            }
        }
        return sb.toString()
    }

    private fun requiresLongFileName(original: String, shortName11: String): Boolean {
        val base = shortName11.substring(0, 8).trimEnd()
        val ext = shortName11.substring(8, 11).trimEnd()
        val reconstructed = if (ext.isEmpty()) base else "$base.$ext"
        return original != reconstructed
    }

    private fun shortNameChecksum(shortName11: String): Int {
        var sum = 0
        for (i in 0 until 11) {
            sum = (((sum and 1) shl 7) + ((sum ushr 1) and 0x7F) + (shortName11[i].code and 0xFF)) and 0xFF
        }
        return sum
    }

    private fun clusterToAbsoluteLba(cluster: Int): Long {
        return partitionStartLba + dataStartSector + (cluster - 2).toLong() * sectorsPerCluster.toLong()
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

    companion object {
        private const val FAT_EOC = 0x0FFFFFFF

        private fun chooseSectorsPerCluster(partitionBytes: Long, blockSize: Int): Int {
            val targetClusterBytes = when {
                partitionBytes < 260L * 1024 * 1024 -> 512
                partitionBytes <= 8L * 1024 * 1024 * 1024 -> 4096
                partitionBytes <= 16L * 1024 * 1024 * 1024 -> 8192
                else -> 16384
            }
            return (targetClusterBytes / blockSize).coerceAtLeast(1)
        }
    }
}
