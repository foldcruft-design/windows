package com.example

import com.example.disk.PartitionTableWriter
import com.example.engine.BootableUsbFlasher
import com.example.fs.ExFatWriter
import com.example.fs.Fat32Writer
import com.example.iso.ByteArrayRandomAccessSource
import com.example.iso.IsoImageReader
import com.example.model.FlashStage
import com.example.model.PartitionScheme
import com.example.usb.RawBlockDevice
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets

/**
 * In-memory block device verifying byte-accurate GPT/MBR tables, FAT32, exFAT, and streaming ISO/UDF flashing.
 */
class BootForgeEngineTest {

    private class MemoryBlockDevice(
        override val blockSize: Int = 512,
        override val blockCount: Long,
    ) : RawBlockDevice {
        val data = ByteArray((blockCount * blockSize).toInt())

        override fun readBlocks(startBlock: Long, buffer: ByteBuffer) {
            val offset = (startBlock * blockSize).toInt()
            val len = buffer.remaining()
            buffer.put(data, offset, len)
        }

        override fun writeBlocks(startBlock: Long, buffer: ByteBuffer) {
            val offset = (startBlock * blockSize).toInt()
            val len = buffer.remaining()
            buffer.get(data, offset, len)
        }

        override fun close() = Unit
    }

    @Test
    fun `GPT dual partition table has valid protective MBR and IEEE CRC32 checksums`() {
        // 96 MiB virtual disk (196,608 sectors of 512B)
        val totalSectors = 96L * 1024L * 1024L / 512L
        val dev = MemoryBlockDevice(blockSize = 512, blockCount = totalSectors)

        val plan = PartitionTableWriter.computePlan(
            scheme = PartitionScheme.GPT_UEFI,
            blockSize = 512,
            totalSectors = totalSectors,
            bootContentBytes = 1024L * 1024L,
            minBootPartitionBytes = 40L * 1024L * 1024L,
        )
        PartitionTableWriter.writePartitionTable(dev, plan)

        // Check Protective MBR at LBA 0
        assertEquals(0xEE.toByte(), dev.data[446 + 4])
        assertEquals(0x55.toByte(), dev.data[510])
        assertEquals(0xAA.toByte(), dev.data[511])

        // Check Primary GPT Header at LBA 1
        val primary = dev.data.copyOfRange(512, 1024)
        assertEquals("EFI PART", String(primary, 0, 8, StandardCharsets.US_ASCII))
        val storedHeaderCrc = ByteBuffer.wrap(primary).order(ByteOrder.LITTLE_ENDIAN).getInt(16).toLong() and 0xFFFFFFFFL
        val headerCopy = primary.copyOf()
        headerCopy[16] = 0; headerCopy[17] = 0; headerCopy[18] = 0; headerCopy[19] = 0
        val computedHeaderCrc = PartitionTableWriter.crc32(headerCopy, 0, 92)
        assertEquals(computedHeaderCrc, storedHeaderCrc)

        // Check Partition Entry Array CRC32 (LBA 2..33)
        val storedEntriesCrc = ByteBuffer.wrap(primary).order(ByteOrder.LITTLE_ENDIAN).getInt(88).toLong() and 0xFFFFFFFFL
        val computedEntriesCrc = PartitionTableWriter.crc32(dev.data, 2 * 512, 128 * 128)
        assertEquals(computedEntriesCrc, storedEntriesCrc)

        // Check Backup GPT Header at last LBA
        val backupOffset = ((totalSectors - 1L) * 512L).toInt()
        val backup = dev.data.copyOfRange(backupOffset, backupOffset + 512)
        assertEquals("EFI PART", String(backup, 0, 8, StandardCharsets.US_ASCII))
        val backupMyLba = ByteBuffer.wrap(backup).order(ByteOrder.LITTLE_ENDIAN).getLong(24)
        val backupAltLba = ByteBuffer.wrap(backup).order(ByteOrder.LITTLE_ENDIAN).getLong(32)
        assertEquals(totalSectors - 1L, backupMyLba)
        assertEquals(1L, backupAltLba)
    }

    @Test
    fun `MBR dual partition table writes active FAT32 and exFAT entries`() {
        val totalSectors = 96L * 1024L * 1024L / 512L
        val dev = MemoryBlockDevice(blockSize = 512, blockCount = totalSectors)

        val plan = PartitionTableWriter.computePlan(
            scheme = PartitionScheme.MBR_BIOS,
            blockSize = 512,
            totalSectors = totalSectors,
            bootContentBytes = 1024L * 1024L,
            minBootPartitionBytes = 40L * 1024L * 1024L,
        )
        PartitionTableWriter.writePartitionTable(dev, plan)

        // Partition 1: Active (0x80), Type 0x0C (FAT32 LBA)
        assertEquals(0x80.toByte(), dev.data[446])
        assertEquals(0x0C.toByte(), dev.data[446 + 4])
        // Partition 2: Inactive (0x00), Type 0x07 (exFAT/NTFS)
        assertEquals(0x00.toByte(), dev.data[462])
        assertEquals(0x07.toByte(), dev.data[462 + 4])
        // MBR signature
        assertEquals(0x55.toByte(), dev.data[510])
        assertEquals(0xAA.toByte(), dev.data[511])
    }

    @Test
    fun `FAT32 and exFAT writers produce valid boot sectors and checksums`() {
        // 96 MiB virtual disk
        val totalSectors = 96L * 1024L * 1024L / 512L
        val dev = MemoryBlockDevice(blockSize = 512, blockCount = totalSectors)

        // Partition 1: 40 MiB FAT32 (>65,525 clusters at 512B/cluster)
        val p1Start = 2048L
        val p1Sectors = 40L * 1024L * 1024L / 512L
        val fat32 = Fat32Writer(dev, p1Start, p1Sectors, "BOOT_EFI")
        val efiPayload = "UEFI_BOOTX64_BINARY_TEST_PAYLOAD".toByteArray()
        fat32.writeFile("efi/boot/bootx64.efi", efiPayload.size.toLong()) { onChunk ->
            onChunk(efiPayload, efiPayload.size)
        }
        fat32.flush()

        val fatVbrOff = (p1Start * 512L).toInt()
        assertEquals("MSDOS5.0", String(dev.data, fatVbrOff + 3, 8, StandardCharsets.US_ASCII))
        assertEquals("FAT32   ", String(dev.data, fatVbrOff + 82, 8, StandardCharsets.US_ASCII))
        assertEquals(0x55.toByte(), dev.data[fatVbrOff + 510])
        assertEquals(0xAA.toByte(), dev.data[fatVbrOff + 511])
        // Backup VBR at sector 6 matches primary VBR
        val fatBkOff = ((p1Start + 6L) * 512L).toInt()
        assertArrayEquals(
            dev.data.copyOfRange(fatVbrOff, fatVbrOff + 512),
            dev.data.copyOfRange(fatBkOff, fatBkOff + 512),
        )

        // Partition 2: 50 MiB exFAT
        val p2Start = p1Start + p1Sectors
        val p2Sectors = 50L * 1024L * 1024L / 512L
        val exFat = ExFatWriter(dev, p2Start, p2Sectors, "WIN_DATA")
        val wimPayload = ByteArray(128 * 1024) { (it and 0xFF).toByte() }
        exFat.writeFile("sources/install.wim", wimPayload.size.toLong()) { onChunk ->
            onChunk(wimPayload, wimPayload.size)
        }
        exFat.flush()

        val exVbrOff = (p2Start * 512L).toInt()
        assertEquals("EXFAT   ", String(dev.data, exVbrOff + 3, 8, StandardCharsets.US_ASCII))
        assertEquals(0x55.toByte(), dev.data[exVbrOff + 510])
        assertEquals(0xAA.toByte(), dev.data[exVbrOff + 511])

        // Verify exFAT Main Boot Region checksum at sector 11
        val mainRegion = dev.data.copyOfRange(exVbrOff, exVbrOff + 12 * 512)
        val expectedBootCsum = ExFatWriter.computeBootRegionChecksum(mainRegion, 512)
        val storedBootCsum = ByteBuffer.wrap(mainRegion, 11 * 512, 4).order(ByteOrder.LITTLE_ENDIAN).int.toLong() and 0xFFFFFFFFL
        assertEquals(expectedBootCsum, storedBootCsum)

        // Verify Backup Boot Region (sectors 12..23) matches Main Boot Region (sectors 0..11)
        val backupRegion = dev.data.copyOfRange(exVbrOff + 12 * 512, exVbrOff + 24 * 512)
        assertArrayEquals(mainRegion, backupRegion)
    }

    @Test
    fun `end to end ISO9660 parsing and BootableUsbFlasher completes cleanly`() = runTest {
        val isoBytes = buildMinimalWindowsIso9660()
        val isoSource = ByteArrayRandomAccessSource(isoBytes)

        val parsed = IsoImageReader(isoSource).parse()
        assertEquals("WIN11_TEST", parsed.volumeLabel)
        assertTrue(parsed.entries.any { it.path.equals("efi/boot/bootx64.efi", ignoreCase = true) })
        assertTrue(parsed.entries.any { it.path.equals("sources/install.wim", ignoreCase = true) })

        // Virtual 96 MiB USB drive
        val totalSectors = 96L * 1024L * 1024L / 512L
        val usb = MemoryBlockDevice(blockSize = 512, blockCount = totalSectors)

        var lastStage = FlashStage.IDLE
        val flasher = BootableUsbFlasher()
        flasher.flash(
            isoSource = isoSource,
            usbDevice = usb,
            scheme = PartitionScheme.GPT_UEFI,
            minBootPartitionBytes = 40L * 1024L * 1024L,
            onProgress = { lastStage = it.stage },
            onLog = { _, _ -> },
        )

        assertEquals(FlashStage.COMPLETED, lastStage)
    }

    /**
     * Constructs a valid minimal ISO9660 image in memory containing:
     * - efi/boot/bootx64.efi
     * - sources/boot.wim
     * - sources/install.wim
     */
    private fun buildMinimalWindowsIso9660(): ByteArray {
        val sector = 2048
        val image = ByteArray(32 * sector)

        fun putU16Both(off: Int, v: Int) {
            image[off] = (v and 0xFF).toByte()
            image[off + 1] = ((v ushr 8) and 0xFF).toByte()
            image[off + 2] = ((v ushr 8) and 0xFF).toByte()
            image[off + 3] = (v and 0xFF).toByte()
        }

        fun putU32Both(off: Int, v: Int) {
            image[off] = (v and 0xFF).toByte()
            image[off + 1] = ((v ushr 8) and 0xFF).toByte()
            image[off + 2] = ((v ushr 16) and 0xFF).toByte()
            image[off + 3] = ((v ushr 24) and 0xFF).toByte()
            image[off + 4] = ((v ushr 24) and 0xFF).toByte()
            image[off + 5] = ((v ushr 16) and 0xFF).toByte()
            image[off + 6] = ((v ushr 8) and 0xFF).toByte()
            image[off + 7] = (v and 0xFF).toByte()
        }

        fun writeDirRecord(base: Int, lba: Int, size: Int, isDir: Boolean, name: String): Int {
            val nameBytes = name.toByteArray(StandardCharsets.ISO_8859_1)
            val recLen = 33 + nameBytes.size + if ((33 + nameBytes.size) % 2 == 1) 1 else 0
            image[base] = recLen.toByte()
            putU32Both(base + 2, lba)
            putU32Both(base + 10, size)
            image[base + 25] = if (isDir) 0x02 else 0x00
            putU16Both(base + 28, 1)
            image[base + 32] = nameBytes.size.toByte()
            System.arraycopy(nameBytes, 0, image, base + 33, nameBytes.size)
            return base + recLen
        }

        // Sector 16: Primary Volume Descriptor
        val pvd = 16 * sector
        image[pvd] = 1
        System.arraycopy("CD001".toByteArray(), 0, image, pvd + 1, 5)
        image[pvd + 6] = 1
        System.arraycopy("WIN11_TEST".padEnd(32, ' ').toByteArray(), 0, image, pvd + 40, 32)
        putU32Both(pvd + 80, 32)
        putU16Both(pvd + 128, sector)
        // Root dir record at pvd + 156 -> Sector 18
        writeDirRecord(pvd + 156, lba = 18, size = sector, isDir = true, name = "\u0000")

        // Sector 17: Volume Descriptor Set Terminator
        val term = 17 * sector
        image[term] = 255.toByte()
        System.arraycopy("CD001".toByteArray(), 0, image, term + 1, 5)
        image[term + 6] = 1

        // Sector 18: Root directory -> efi (19), sources (21)
        var pos = 18 * sector
        pos = writeDirRecord(pos, 18, sector, true, "\u0000")
        pos = writeDirRecord(pos, 18, sector, true, "\u0001")
        pos = writeDirRecord(pos, 19, sector, true, "efi")
        writeDirRecord(pos, 21, sector, true, "sources")

        // Sector 19: efi/ -> boot (20)
        pos = 19 * sector
        pos = writeDirRecord(pos, 19, sector, true, "\u0000")
        pos = writeDirRecord(pos, 18, sector, true, "\u0001")
        writeDirRecord(pos, 20, sector, true, "boot")

        // Sector 20: efi/boot/ -> bootx64.efi (22)
        val efiData = "FAKE_PE32_PLUS_BOOTX64_EFI".toByteArray()
        System.arraycopy(efiData, 0, image, 22 * sector, efiData.size)
        pos = 20 * sector
        pos = writeDirRecord(pos, 20, sector, true, "\u0000")
        pos = writeDirRecord(pos, 19, sector, true, "\u0001")
        writeDirRecord(pos, 22, efiData.size, false, "bootx64.efi;1")

        // Sector 21: sources/ -> boot.wim (23), install.wim (24)
        val bootWim = ByteArray(1024) { 0x42 }
        val installWim = ByteArray(4096) { 0x57 }
        System.arraycopy(bootWim, 0, image, 23 * sector, bootWim.size)
        System.arraycopy(installWim, 0, image, 24 * sector, installWim.size)
        pos = 21 * sector
        pos = writeDirRecord(pos, 21, sector, true, "\u0000")
        pos = writeDirRecord(pos, 18, sector, true, "\u0001")
        pos = writeDirRecord(pos, 23, bootWim.size, false, "boot.wim;1")
        writeDirRecord(pos, 24, installWim.size, false, "install.wim;1")

        return image
    }
}
