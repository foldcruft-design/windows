package com.example

import com.example.disk.PartitionTableWriter
import com.example.engine.BootableUsbFlasher
import com.example.fs.ExFatWriter
import com.example.fs.Fat32Writer
import com.example.iso.IsoImageReader
import com.example.iso.RandomAccessSource
import com.example.model.FlashStage
import com.example.model.PartitionScheme
import com.example.usb.RawBlockDevice
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets

class BootForgeEngineTest {

    private class InMemoryBlockDevice(
        override val blockSize: Int = 512,
        override val blockCount: Long,
    ) : RawBlockDevice {
        val backing = ByteArray((blockCount * blockSize).toInt())

        override fun readBlocks(startBlock: Long, buffer: ByteBuffer) {
            val offset = (startBlock * blockSize).toInt()
            val len = buffer.remaining()
            buffer.put(backing, offset, len)
        }

        override fun writeBlocks(startBlock: Long, buffer: ByteBuffer) {
            val offset = (startBlock * blockSize).toInt()
            val len = buffer.remaining()
            buffer.get(backing, offset, len)
        }

        override fun close() = Unit
    }

    private class InMemoryIsoSource(private val bytes: ByteArray) : RandomAccessSource {
        override val size: Long = bytes.size.toLong()

        override fun readAt(position: Long, dest: ByteArray, destOffset: Int, length: Int): Int {
            if (position >= bytes.size) return -1
            val count = minOf(length, bytes.size - position.toInt())
            System.arraycopy(bytes, position.toInt(), dest, destOffset, count)
            return count
        }

        override fun close() = Unit
    }

    @Test
    fun gptAndMbrPartitionTablesHaveValidHeadersAndCrc32() {
        val totalSectors = (96L * 1024 * 1024) / 512L // 96 MiB virtual USB
        val gptDisk = InMemoryBlockDevice(512, totalSectors)
        val gptPlan = PartitionTableWriter.computePlan(
            scheme = PartitionScheme.GPT_UEFI,
            blockSize = 512,
            totalSectors = totalSectors,
            bootContentBytes = 10L * 1024 * 1024,
            minBootPartitionBytes = 40L * 1024 * 1024,
        )
        PartitionTableWriter.writePartitionTable(gptDisk, gptPlan)

        // Protective MBR signature + 0xEE partition type
        assertEquals(0xEE, gptDisk.backing[446 + 4].toInt() and 0xFF)
        assertEquals(0x55, gptDisk.backing[510].toInt() and 0xFF)
        assertEquals(0xAA, gptDisk.backing[511].toInt() and 0xFF)

        // Primary GPT header signature "EFI PART" + valid HeaderCRC32
        val header = gptDisk.backing.copyOfRange(512, 1024)
        assertEquals("EFI PART", String(header, 0, 8, StandardCharsets.US_ASCII))
        val bb = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN)
        val storedCrc = bb.getInt(16).toLong() and 0xFFFFFFFFL
        bb.putInt(16, 0)
        val computedCrc = PartitionTableWriter.crc32(header, 0, 92)
        assertEquals(storedCrc, computedCrc)

        // Backup GPT header signature at last LBA
        val backupHeader = gptDisk.backing.copyOfRange(((totalSectors - 1) * 512).toInt(), (totalSectors * 512).toInt())
        assertEquals("EFI PART", String(backupHeader, 0, 8, StandardCharsets.US_ASCII))

        // MBR scheme active bootable partition 1 (FAT32 LBA 0x0C) + partition 2 (exFAT 0x07)
        val mbrDisk = InMemoryBlockDevice(512, totalSectors)
        val mbrPlan = PartitionTableWriter.computePlan(
            scheme = PartitionScheme.MBR_BIOS,
            blockSize = 512,
            totalSectors = totalSectors,
            bootContentBytes = 10L * 1024 * 1024,
            minBootPartitionBytes = 40L * 1024 * 1024,
        )
        PartitionTableWriter.writePartitionTable(mbrDisk, mbrPlan)
        assertEquals(0x80, mbrDisk.backing[446].toInt() and 0xFF)
        assertEquals(0x0C, mbrDisk.backing[446 + 4].toInt() and 0xFF)
        assertEquals(0x07, mbrDisk.backing[462 + 4].toInt() and 0xFF)
        assertEquals(0x55, mbrDisk.backing[510].toInt() and 0xFF)
        assertEquals(0xAA, mbrDisk.backing[511].toInt() and 0xFF)
    }

    @Test
    fun fat32AndExFatFormatAndBootChecksumMatchSpec() {
        val totalSectors = (96L * 1024 * 1024) / 512L
        val disk = InMemoryBlockDevice(512, totalSectors)
        val plan = PartitionTableWriter.computePlan(
            scheme = PartitionScheme.GPT_UEFI,
            blockSize = 512,
            totalSectors = totalSectors,
            bootContentBytes = 4L * 1024 * 1024,
            minBootPartitionBytes = 40L * 1024 * 1024,
        )

        val fat32 = Fat32Writer(disk, plan.bootPartitionStartLba, plan.bootPartitionSectors, "BOOT_EFI")
        fat32.formatHeaders()
        fat32.writeFileStream("efi/boot/bootx64.efi", 128L) { onChunk ->
            onChunk(ByteArray(128) { 0x4D }, 128)
        }
        fat32.finalizeFileSystem()

        val fatVbrOffset = (plan.bootPartitionStartLba * 512L).toInt()
        assertEquals("FAT32   ", String(disk.backing, fatVbrOffset + 82, 8, StandardCharsets.US_ASCII))
        assertEquals(0x55, disk.backing[fatVbrOffset + 510].toInt() and 0xFF)
        assertEquals(0xAA, disk.backing[fatVbrOffset + 511].toInt() and 0xFF)
        // Backup VBR at sector 6
        val backupVbrOffset = ((plan.bootPartitionStartLba + 6L) * 512L).toInt()
        assertEquals("FAT32   ", String(disk.backing, backupVbrOffset + 82, 8, StandardCharsets.US_ASCII))

        val exFat = ExFatWriter(disk, plan.dataPartitionStartLba, plan.dataPartitionSectors, "WIN_DATA")
        exFat.formatHeaders()
        exFat.writeFileStream("sources/install.wim", 65536L) { onChunk ->
            onChunk(ByteArray(65536) { 0x57 }, 65536)
        }
        exFat.finalizeFileSystem()

        val exBootOffset = (plan.dataPartitionStartLba * 512L).toInt()
        assertEquals("EXFAT   ", String(disk.backing, exBootOffset + 3, 8, StandardCharsets.US_ASCII))
        val region11 = disk.backing.copyOfRange(exBootOffset, exBootOffset + 11 * 512)
        val expectedChecksum = ExFatWriter.computeBootChecksum(region11, region11.size)
        val storedChecksum = ByteBuffer.wrap(disk.backing, exBootOffset + 11 * 512, 4)
            .order(ByteOrder.LITTLE_ENDIAN)
            .int
        assertEquals(expectedChecksum, storedChecksum)

        // Backup exFAT boot sector at +12
        val backupExOffset = ((plan.dataPartitionStartLba + 12L) * 512L).toInt()
        assertEquals("EXFAT   ", String(disk.backing, backupExOffset + 3, 8, StandardCharsets.US_ASCII))
    }

    @Test
    fun endToEndIso9660FlasherCompletesDualPartitionWrite() {
        val isoBytes = buildSyntheticWindowsIso9660()
        val isoSource = InMemoryIsoSource(isoBytes)

        val reader = IsoImageReader(isoSource)
        val parsed = reader.parse()
        assertTrue(parsed.entries.any { it.path.equals("bootmgr", ignoreCase = true) })
        assertTrue(parsed.entries.any { it.path.equals("sources/install.wim", ignoreCase = true) })

        val totalSectors = (96L * 1024 * 1024) / 512L
        val disk = InMemoryBlockDevice(512, totalSectors)
        var finalStage = FlashStage.IDLE

        val flasher = BootableUsbFlasher(
            onProgress = { finalStage = it.stage },
            onLog = { _, _ -> },
            isCancelled = { false },
            minBootPartitionBytes = 40L * 1024 * 1024,
        )
        flasher.flash(isoSource, disk, PartitionScheme.GPT_UEFI)

        assertEquals(FlashStage.COMPLETED, finalStage)
    }

    private fun buildSyntheticWindowsIso9660(): ByteArray {
        val sector = 2048
        val iso = ByteArray(32 * sector)

        // LBA 16: Primary Volume Descriptor
        val pvdOff = 16 * sector
        iso[pvdOff] = 1
        "CD001".forEachIndexed { i, c -> iso[pvdOff + 1 + i] = c.code.toByte() }
        iso[pvdOff + 6] = 1
        "WIN11_TEST".padEnd(32, ' ').forEachIndexed { i, c -> iso[pvdOff + 40 + i] = c.code.toByte() }
        putU16LE(iso, pvdOff + 128, sector)
        // Root directory record at offset 156: LBA 18, size 2048
        writeIsoDirRecord(iso, pvdOff + 156, 18, sector, isDir = true, name = "\u0000")

        // LBA 17: Volume Descriptor Set Terminator
        val termOff = 17 * sector
        iso[termOff] = 0xFF.toByte()
        "CD001".forEachIndexed { i, c -> iso[termOff + 1 + i] = c.code.toByte() }

        // LBA 18: Root directory containing bootmgr (LBA 20, 512 B) + sources/ dir (LBA 19, 2048 B)
        var pos = 18 * sector
        pos += writeIsoDirRecord(iso, pos, 18, sector, isDir = true, name = "\u0000")
        pos += writeIsoDirRecord(iso, pos, 18, sector, isDir = true, name = "\u0001")
        pos += writeIsoDirRecord(iso, pos, 20, 512, isDir = false, name = "BOOTMGR;1")
        writeIsoDirRecord(iso, pos, 19, sector, isDir = true, name = "SOURCES")

        // LBA 19: sources/ directory containing boot.wim (LBA 21, 1024 B) and install.wim (LBA 22, 4096 B)
        var sPos = 19 * sector
        sPos += writeIsoDirRecord(iso, sPos, 19, sector, isDir = true, name = "\u0000")
        sPos += writeIsoDirRecord(iso, sPos, 18, sector, isDir = true, name = "\u0001")
        sPos += writeIsoDirRecord(iso, sPos, 21, 1024, isDir = false, name = "BOOT.WIM;1")
        writeIsoDirRecord(iso, sPos, 22, 4096, isDir = false, name = "INSTALL.WIM;1")

        // Payload sectors
        java.util.Arrays.fill(iso, 20 * sector, 20 * sector + 512, 0x42)
        java.util.Arrays.fill(iso, 21 * sector, 21 * sector + 1024, 0x57)
        java.util.Arrays.fill(iso, 22 * sector, 22 * sector + 4096, 0x49)
        return iso
    }

    private fun writeIsoDirRecord(
        buf: ByteArray,
        offset: Int,
        extentLba: Int,
        dataLen: Int,
        isDir: Boolean,
        name: String,
    ): Int {
        val nameBytes = name.toByteArray(StandardCharsets.ISO_8859_1)
        var recLen = 33 + nameBytes.size
        if (recLen % 2 != 0) recLen++
        buf[offset] = recLen.toByte()
        putU32LE(buf, offset + 2, extentLba)
        putU32LE(buf, offset + 10, dataLen)
        buf[offset + 25] = if (isDir) 0x02 else 0x00
        buf[offset + 32] = nameBytes.size.toByte()
        System.arraycopy(nameBytes, 0, buf, offset + 33, nameBytes.size)
        return recLen
    }

    private fun putU16LE(buf: ByteArray, off: Int, v: Int) {
        buf[off] = (v and 0xFF).toByte()
        buf[off + 1] = ((v ushr 8) and 0xFF).toByte()
    }

    private fun putU32LE(buf: ByteArray, off: Int, v: Int) {
        buf[off] = (v and 0xFF).toByte()
        buf[off + 1] = ((v ushr 8) and 0xFF).toByte()
        buf[off + 2] = ((v ushr 16) and 0xFF).toByte()
        buf[off + 3] = ((v ushr 24) and 0xFF).toByte()
    }
}
