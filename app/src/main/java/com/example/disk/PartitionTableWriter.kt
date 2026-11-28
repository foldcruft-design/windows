package com.example.disk

import com.example.model.PartitionPlan
import com.example.model.PartitionScheme
import com.example.usb.RawBlockDevice
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID
import java.util.zip.CRC32

object PartitionTableWriter {

    private const val ALIGN_BYTES = 1024L * 1024L
    private const val MIN_BOOT_PARTITION_BYTES = 1024L * 1024L * 1024L
    private const val BOOT_PARTITION_HEADROOM_BYTES = 256L * 1024L * 1024L
    private const val GPT_ENTRY_COUNT = 128
    private const val GPT_ENTRY_SIZE = 128

    private val GUID_EFI_SYSTEM = UUID.fromString("C12A7328-F81F-11D2-BA4B-00A0C93EC93B")
    private val GUID_MICROSOFT_BASIC_DATA = UUID.fromString("EBD0A0A2-B9E5-4433-87C0-68B6B72699C7")

    fun computePlan(
        scheme: PartitionScheme,
        blockSize: Int,
        totalSectors: Long,
        bootContentBytes: Long,
        minBootPartitionBytes: Long = MIN_BOOT_PARTITION_BYTES,
    ): PartitionPlan {
        require(blockSize >= 512 && (blockSize and (blockSize - 1)) == 0) {
            "Неподдерживаемый размер сектора USB: $blockSize"
        }

        val sectorsPerMiB = ALIGN_BYTES / blockSize.toLong()
        val p1StartLba = sectorsPerMiB

        val headroom = minOf(BOOT_PARTITION_HEADROOM_BYTES, minBootPartitionBytes / 2L)
        val desiredBootBytes = maxOf(minBootPartitionBytes, bootContentBytes + headroom)
        val bootMiB = (desiredBootBytes + ALIGN_BYTES - 1L) / ALIGN_BYTES
        val p1Sectors = bootMiB * sectorsPerMiB

        val p2StartLba = p1StartLba + p1Sectors
        val reservedEndSectors = if (scheme == PartitionScheme.GPT_UEFI) {
            1L + ((GPT_ENTRY_COUNT * GPT_ENTRY_SIZE) + blockSize - 1) / blockSize
        } else {
            0L
        }
        val lastUsableLba = totalSectors - 1L - reservedEndSectors
        val p2Sectors = lastUsableLba - p2StartLba + 1L

        if (p2Sectors < sectorsPerMiB * 16L) {
            throw IOException("Недостаточно места на USB-флешке для раздела Windows Data (требуется накопитель от 8 ГБ).")
        }

        return PartitionPlan(
            scheme = scheme,
            blockSize = blockSize,
            totalSectors = totalSectors,
            bootPartitionStartLba = p1StartLba,
            bootPartitionSectors = p1Sectors,
            dataPartitionStartLba = p2StartLba,
            dataPartitionSectors = p2Sectors,
        )
    }

    fun writePartitionTable(device: RawBlockDevice, plan: PartitionPlan) {
        val wipeSectors = minOf(64L, plan.bootPartitionStartLba)
        device.writeBlocks(0L, ByteBuffer.wrap(ByteArray((wipeSectors * plan.blockSize).toInt())))

        val endWipeCount = minOf(34L, plan.totalSectors)
        device.writeBlocks(plan.totalSectors - endWipeCount, ByteBuffer.wrap(ByteArray((endWipeCount * plan.blockSize).toInt())))

        when (plan.scheme) {
            PartitionScheme.GPT_UEFI -> writeGpt(device, plan)
            PartitionScheme.MBR_BIOS -> writeMbr(device, plan)
        }
    }

    private fun writeGpt(device: RawBlockDevice, plan: PartitionPlan) {
        val bs = plan.blockSize
        val totalSectors = plan.totalSectors
        val entryArrayBytes = GPT_ENTRY_COUNT * GPT_ENTRY_SIZE
        val entryArraySectors = (entryArrayBytes + bs - 1) / bs
        val firstUsableLba = 2L + entryArraySectors
        val backupEntryStartLba = totalSectors - 1L - entryArraySectors
        val lastUsableLba = backupEntryStartLba - 1L

        val pmbr = ByteArray(bs)
        val pmbrEntry = 446
        pmbr[pmbrEntry + 2] = 0x02
        pmbr[pmbrEntry + 4] = 0xEE.toByte()
        pmbr[pmbrEntry + 5] = 0xFF.toByte()
        pmbr[pmbrEntry + 6] = 0xFF.toByte()
        pmbr[pmbrEntry + 7] = 0xFF.toByte()
        putU32LE(pmbr, pmbrEntry + 8, 1L)
        putU32LE(pmbr, pmbrEntry + 12, minOf(totalSectors - 1L, 0xFFFFFFFFL))
        pmbr[510] = 0x55
        pmbr[511] = 0xAA.toByte()
        device.writeBlocks(0L, ByteBuffer.wrap(pmbr))

        val entriesBuf = ByteArray(entryArraySectors * bs)
        writeGptEntry(entriesBuf, 0, GUID_EFI_SYSTEM, UUID.randomUUID(), plan.bootPartitionStartLba, plan.bootPartitionStartLba + plan.bootPartitionSectors - 1L, 0L, "BOOT_EFI")
        writeGptEntry(entriesBuf, 1, GUID_MICROSOFT_BASIC_DATA, UUID.randomUUID(), plan.dataPartitionStartLba, plan.dataPartitionStartLba + plan.dataPartitionSectors - 1L, 0L, "WIN_DATA")

        val entriesCrc = crc32(entriesBuf, 0, entryArrayBytes)
        val diskGuid = UUID.randomUUID()

        val primaryHeader = buildGptHeader(bs, 1L, totalSectors - 1L, firstUsableLba, lastUsableLba, diskGuid, 2L, entriesCrc)
        device.writeBlocks(1L, ByteBuffer.wrap(primaryHeader))
        device.writeBlocks(2L, ByteBuffer.wrap(entriesBuf))

        val backupHeader = buildGptHeader(bs, totalSectors - 1L, 1L, firstUsableLba, lastUsableLba, diskGuid, backupEntryStartLba, entriesCrc)
        device.writeBlocks(backupEntryStartLba, ByteBuffer.wrap(entriesBuf))
        device.writeBlocks(totalSectors - 1L, ByteBuffer.wrap(backupHeader))
    }

    private fun buildGptHeader(
        blockSize: Int,
        myLba: Long,
        alternateLba: Long,
        firstUsableLba: Long,
        lastUsableLba: Long,
        diskGuid: UUID,
        partitionEntriesLba: Long,
        entriesCrc32: Long,
    ): ByteArray {
        val header = ByteArray(blockSize)
        val bb = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN)
        "EFI PART".forEachIndexed { idx, ch -> header[idx] = ch.code.toByte() }
        bb.putInt(8, 0x00010000)
        bb.putInt(12, 92)
        bb.putLong(24, myLba)
        bb.putLong(32, alternateLba)
        bb.putLong(40, firstUsableLba)
        bb.putLong(48, lastUsableLba)
        putGuidMixedEndian(header, 56, diskGuid)
        bb.putLong(72, partitionEntriesLba)
        bb.putInt(80, GPT_ENTRY_COUNT)
        bb.putInt(84, GPT_ENTRY_SIZE)
        bb.putInt(88, entriesCrc32.toInt())
        bb.putInt(16, crc32(header, 0, 92).toInt())
        return header
    }

    private fun writeGptEntry(
        buf: ByteArray,
        index: Int,
        typeGuid: UUID,
        uniqueGuid: UUID,
        firstLba: Long,
        lastLba: Long,
        attributes: Long,
        name: String,
    ) {
        val off = index * GPT_ENTRY_SIZE
        val bb = ByteBuffer.wrap(buf).order(ByteOrder.LITTLE_ENDIAN)
        putGuidMixedEndian(buf, off, typeGuid)
        putGuidMixedEndian(buf, off + 16, uniqueGuid)
        bb.putLong(off + 32, firstLba)
        bb.putLong(off + 40, lastLba)
        bb.putLong(off + 48, attributes)
        name.take(35).forEachIndexed { i, ch -> bb.putShort(off + 56 + i * 2, ch.code.toShort()) }
    }

    private fun writeMbr(device: RawBlockDevice, plan: PartitionPlan) {
        val mbr = ByteArray(plan.blockSize)
        val bootCode = byteArrayOf(
            0x33.toByte(), 0xC0.toByte(), 0x8E.toByte(), 0xD0.toByte(), 0xBC.toByte(), 0x00.toByte(), 0x7C.toByte(),
            0x8E.toByte(), 0xD8.toByte(), 0x8E.toByte(), 0xC0.toByte(), 0xBE.toByte(), 0x00.toByte(), 0x7C.toByte(),
            0xBF.toByte(), 0x00.toByte(), 0x06.toByte(), 0xB9.toByte(), 0x00.toByte(), 0x01.toByte(), 0xFC.toByte(),
            0xF3.toByte(), 0xA5.toByte(), 0xEA.toByte(), 0x1D.toByte(), 0x06.toByte(), 0x00.toByte(), 0x00.toByte(),
            0xBE.toByte(), 0xBE.toByte(), 0x07.toByte(), 0xB3.toByte(), 0x04.toByte(), 0x80.toByte(), 0x3C.toByte(),
            0x80.toByte(), 0x74.toByte(), 0x0E.toByte(), 0x83.toByte(), 0xC6.toByte(), 0x10.toByte(), 0xFE.toByte(),
            0xCB.toByte(), 0x75.toByte(), 0xF3.toByte(), 0xCD.toByte(), 0x18.toByte(), 0xEB.toByte(), 0xFE.toByte(),
            0x8B.toByte(), 0x44.toByte(), 0x08.toByte(), 0x8B.toByte(), 0x5C.toByte(), 0x0A.toByte(), 0x66.toByte(),
            0x6A.toByte(), 0x00.toByte(), 0x53.toByte(), 0x50.toByte(), 0x68.toByte(), 0x00.toByte(), 0x00.toByte(),
            0x68.toByte(), 0x00.toByte(), 0x7C.toByte(), 0x68.toByte(), 0x01.toByte(), 0x00.toByte(), 0x68.toByte(),
            0x10.toByte(), 0x00.toByte(), 0xB4.toByte(), 0x42.toByte(), 0x8B.toByte(), 0xF4.toByte(), 0xCD.toByte(),
            0x13.toByte(), 0x72.toByte(), 0xDF.toByte(), 0x83.toByte(), 0xC4.toByte(), 0x10.toByte(), 0xEA.toByte(),
            0x00.toByte(), 0x7C.toByte(), 0x00.toByte(), 0x00.toByte(),
        )
        System.arraycopy(bootCode, 0, mbr, 0, bootCode.size)
        putU32LE(mbr, 440, (System.currentTimeMillis() xor 0x5A3C91F7L) and 0xFFFFFFFFL)
        writeMbrEntry(mbr, 446, true, 0x0C, plan.bootPartitionStartLba, plan.bootPartitionSectors)
        writeMbrEntry(mbr, 462, false, 0x07, plan.dataPartitionStartLba, minOf(plan.dataPartitionSectors, 0xFFFFFFFFL))
        mbr[510] = 0x55
        mbr[511] = 0xAA.toByte()
        device.writeBlocks(0L, ByteBuffer.wrap(mbr))
    }

    private fun writeMbrEntry(mbr: ByteArray, entryOffset: Int, bootable: Boolean, type: Int, startLba: Long, sectorCount: Long) {
        mbr[entryOffset] = if (bootable) 0x80.toByte() else 0x00
        mbr[entryOffset + 1] = 0xFE.toByte()
        mbr[entryOffset + 2] = 0xFF.toByte()
        mbr[entryOffset + 3] = 0xFF.toByte()
        mbr[entryOffset + 4] = type.toByte()
        mbr[entryOffset + 5] = 0xFE.toByte()
        mbr[entryOffset + 6] = 0xFF.toByte()
        mbr[entryOffset + 7] = 0xFF.toByte()
        putU32LE(mbr, entryOffset + 8, startLba)
        putU32LE(mbr, entryOffset + 12, sectorCount)
    }

    fun putGuidMixedEndian(dest: ByteArray, offset: Int, uuid: UUID) {
        val msb = uuid.mostSignificantBits
        val lsb = uuid.leastSignificantBits
        val d1 = (msb ushr 32).toInt()
        val d2 = ((msb ushr 16) and 0xFFFFL).toInt()
        val d3 = (msb and 0xFFFFL).toInt()
        dest[offset] = (d1 and 0xFF).toByte()
        dest[offset + 1] = ((d1 ushr 8) and 0xFF).toByte()
        dest[offset + 2] = ((d1 ushr 16) and 0xFF).toByte()
        dest[offset + 3] = ((d1 ushr 24) and 0xFF).toByte()
        dest[offset + 4] = (d2 and 0xFF).toByte()
        dest[offset + 5] = ((d2 ushr 8) and 0xFF).toByte()
        dest[offset + 6] = (d3 and 0xFF).toByte()
        dest[offset + 7] = ((d3 ushr 8) and 0xFF).toByte()
        for (i in 0 until 8) {
            dest[offset + 8 + i] = ((lsb ushr (56 - i * 8)) and 0xFFL).toByte()
        }
    }

    private fun putU32LE(dest: ByteArray, offset: Int, value: Long) {
        dest[offset] = (value and 0xFFL).toByte()
        dest[offset + 1] = ((value ushr 8) and 0xFFL).toByte()
        dest[offset + 2] = ((value ushr 16) and 0xFFL).toByte()
        dest[offset + 3] = ((value ushr 24) and 0xFFL).toByte()
    }

    fun crc32(data: ByteArray, offset: Int, length: Int): Long {
        val crc = CRC32()
        crc.update(data, offset, length)
        return crc.value
    }
}
