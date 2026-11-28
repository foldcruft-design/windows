package com.example.engine

import com.example.disk.PartitionTableWriter
import com.example.fs.ExFatWriter
import com.example.fs.Fat32Writer
import com.example.iso.IsoEntry
import com.example.iso.IsoImageReader
import com.example.iso.RandomAccessSource
import com.example.model.ByteFormatter
import com.example.model.FlashProgress
import com.example.model.FlashStage
import com.example.model.LogLevel
import com.example.model.PartitionScheme
import com.example.usb.RawBlockDevice
import java.io.IOException
import java.util.Locale
import java.util.concurrent.CancellationException

/**
 * Core dual-partition Windows bootable USB flashing engine.
 *
 * Partition 1 (FAT32, >= 1 GiB, label BOOT_EFI):
 *   Contains efi/, boot/, bootmgr, bootmgr.efi, autorun.inf, setup.exe, and sources/boot.wim.
 *   Natively recognized by UEFI (including Secure Boot) and Legacy BIOS (MBR active flag).
 *
 * Partition 2 (exFAT, remaining capacity, label WIN_DATA):
 *   Contains sources/ (including >4 GB install.wim / install.esd) and all remaining Windows payload.
 */
class BootableUsbFlasher(
    private val onProgress: (FlashProgress) -> Unit,
    private val onLog: (LogLevel, String) -> Unit,
    private val isCancelled: () -> Boolean,
    private val minBootPartitionBytes: Long = 1024L * 1024L * 1024L,
) {
    fun flash(
        isoSource: RandomAccessSource,
        blockDevice: RawBlockDevice,
        scheme: PartitionScheme,
    ) {
        val startTimeMs = System.currentTimeMillis()
        var lastEmitMs = 0L

        fun checkCancelled() {
            if (isCancelled()) throw CancellationException("Операция отменена пользователем")
        }

        fun emit(
            stage: FlashStage,
            progress: Float,
            bytesWritten: Long = 0L,
            totalBytes: Long = 0L,
            currentFile: String = "",
            force: Boolean = false,
        ) {
            val now = System.currentTimeMillis()
            if (!force && now - lastEmitMs < 200L) return
            lastEmitMs = now

            val elapsedSec = ((now - startTimeMs).coerceAtLeast(1L)) / 1000.0
            val speed = if (bytesWritten > 0L && elapsedSec > 0.25) {
                (bytesWritten / elapsedSec).toLong()
            } else {
                0L
            }
            val eta = if (speed > 0L && totalBytes > bytesWritten) {
                (totalBytes - bytesWritten) / speed
            } else {
                -1L
            }
            onProgress(
                FlashProgress(
                    stage = stage,
                    overallProgress = progress.coerceIn(0f, 1f),
                    bytesWritten = bytesWritten,
                    totalBytes = totalBytes,
                    speedBytesPerSec = speed,
                    etaSeconds = eta,
                    currentFile = currentFile,
                ),
            )
        }

        checkCancelled()
        emit(FlashStage.PARSING_ISO, 0.02f, force = true)
        onLog(LogLevel.INFO, "Чтение структуры ISO/UDF (размер ${ByteFormatter.formatBytes(isoSource.size)})…")

        val isoReader = IsoImageReader(isoSource)
        val parsedIso = isoReader.parse()
        onLog(
            LogLevel.SUCCESS,
            "Обнаружен ${parsedIso.formatLabel}, том «${parsedIso.volumeLabel}», записей: ${parsedIso.entries.size}",
        )

        val bootEntries = mutableListOf<IsoEntry>()
        val dataEntries = mutableListOf<IsoEntry>()

        for (entry in parsedIso.entries) {
            if (isBootPartitionEntry(entry)) {
                bootEntries.add(entry)
            }
            if (isDataPartitionEntry(entry)) {
                dataEntries.add(entry)
            }
        }

        val bootFiles = bootEntries.filter { !it.isDirectory }
        val dataFiles = dataEntries.filter { !it.isDirectory }
        val bootContentBytes = bootFiles.sumOf { it.size }
        val dataContentBytes = dataFiles.sumOf { it.size }
        val totalCopyBytes = (bootContentBytes + dataContentBytes).coerceAtLeast(1L)

        val installWim = dataFiles.firstOrNull {
            val lower = it.path.lowercase(Locale.ROOT)
            lower == "sources/install.wim" || lower == "sources/install.esd" || lower == "sources/install.swm"
        }
        if (installWim != null) {
            onLog(
                LogLevel.INFO,
                "Образ ОС: ${installWim.path} (${ByteFormatter.formatBytes(installWim.size)}) → раздел 2 (exFAT)",
            )
        }

        checkCancelled()
        emit(FlashStage.WRITING_PARTITION_TABLE, 0.05f, 0L, totalCopyBytes, force = true)
        val plan = PartitionTableWriter.computePlan(
            scheme = scheme,
            blockSize = blockDevice.blockSize,
            totalSectors = blockDevice.blockCount,
            bootContentBytes = bootContentBytes,
            minBootPartitionBytes = minBootPartitionBytes,
        )

        if (dataContentBytes > plan.dataPartitionBytes - 8L * 1024 * 1024) {
            throw IOException(
                "Размер данных Windows (${ByteFormatter.formatBytes(dataContentBytes)}) превышает ёмкость раздела exFAT (${ByteFormatter.formatBytes(plan.dataPartitionBytes)}).",
            )
        }

        onLog(
            LogLevel.INFO,
            "Запись ${scheme.shortLabel}: P1 FAT32 = ${ByteFormatter.formatBytes(plan.bootPartitionBytes)}, P2 exFAT = ${ByteFormatter.formatBytes(plan.dataPartitionBytes)}",
        )
        PartitionTableWriter.writePartitionTable(blockDevice, plan)
        onLog(LogLevel.SUCCESS, "Таблица разделов ${scheme.shortLabel} успешно записана")

        // Stage: Format Partition 1 (FAT32)
        checkCancelled()
        emit(FlashStage.FORMATTING_FAT32, 0.08f, 0L, totalCopyBytes, force = true)
        val fat32 = Fat32Writer(
            device = blockDevice,
            partitionStartLba = plan.bootPartitionStartLba,
            partitionSectors = plan.bootPartitionSectors,
            volumeLabel = "BOOT_EFI",
        )
        fat32.formatHeaders()
        onLog(LogLevel.INFO, "Раздел 1 отформатирован в FAT32 (LBA ${plan.bootPartitionStartLba})")

        // Stage: Copy UEFI/BIOS boot files + boot.wim to Partition 1
        var bytesCopied = 0L
        emit(FlashStage.COPYING_BOOT_FILES, 0.10f, bytesCopied, totalCopyBytes, force = true)

        for (dir in bootEntries.filter { it.isDirectory }) {
            checkCancelled()
            fat32.ensureDirectory(dir.path)
        }
        for (file in bootFiles) {
            checkCancelled()
            fat32.writeFileStream(file.path, file.size) { onChunk ->
                isoReader.streamEntry(file) { buf, count ->
                    checkCancelled()
                    onChunk(buf, count)
                    bytesCopied += count
                    val frac = 0.10f + 0.85f * (bytesCopied.toFloat() / totalCopyBytes.toFloat())
                    emit(FlashStage.COPYING_BOOT_FILES, frac, bytesCopied, totalCopyBytes, file.path)
                }
            }
        }
        fat32.finalizeFileSystem()
        onLog(
            LogLevel.SUCCESS,
            "Загрузочный раздел FAT32 записан (${bootFiles.size} файлов, ${ByteFormatter.formatBytes(bootContentBytes)})",
        )

        // Stage: Format Partition 2 (exFAT)
        checkCancelled()
        emit(
            FlashStage.FORMATTING_EXFAT,
            0.10f + 0.85f * (bytesCopied.toFloat() / totalCopyBytes.toFloat()),
            bytesCopied,
            totalCopyBytes,
            force = true,
        )
        val exFat = ExFatWriter(
            device = blockDevice,
            partitionStartLba = plan.dataPartitionStartLba,
            partitionSectors = plan.dataPartitionSectors,
            volumeLabel = "WIN_DATA",
        )
        exFat.formatHeaders()
        onLog(LogLevel.INFO, "Раздел 2 отформатирован в exFAT (LBA ${plan.dataPartitionStartLba})")

        // Stage: Stream install.wim (>4 GB) and remaining Windows files to Partition 2
        for (dir in dataEntries.filter { it.isDirectory }) {
            checkCancelled()
            exFat.ensureDirectory(dir.path)
        }
        for (file in dataFiles) {
            checkCancelled()
            exFat.writeFileStream(file.path, file.size) { onChunk ->
                isoReader.streamEntry(file) { buf, count ->
                    checkCancelled()
                    onChunk(buf, count)
                    bytesCopied += count
                    val frac = 0.10f + 0.85f * (bytesCopied.toFloat() / totalCopyBytes.toFloat())
                    emit(FlashStage.COPYING_WINDOWS_DATA, frac, bytesCopied, totalCopyBytes, file.path)
                }
            }
        }

        // Finalize exFAT metadata + sync device
        checkCancelled()
        emit(FlashStage.FINALIZING, 0.97f, bytesCopied, totalCopyBytes, "Allocation Bitmap & Directory Tree", force = true)
        exFat.finalizeFileSystem()
        blockDevice.sync()

        onLog(
            LogLevel.SUCCESS,
            "Раздел данных exFAT записан (${dataFiles.size} файлов, ${ByteFormatter.formatBytes(dataContentBytes)})",
        )
        emit(FlashStage.COMPLETED, 1.0f, totalCopyBytes, totalCopyBytes, "", force = true)
        onLog(LogLevel.SUCCESS, "Загрузочная USB-флешка успешно создана!")
    }

    companion object {
        fun isBootPartitionEntry(entry: IsoEntry): Boolean {
            val lower = entry.path.lowercase(Locale.ROOT)
            if (lower == "sources/boot.wim") return true
            if (entry.isDirectory && lower == "sources") return true
            if (lower == "efi" || lower.startsWith("efi/")) return true
            if (lower == "boot" || lower.startsWith("boot/")) return true
            if (!lower.contains('/')) {
                return lower == "bootmgr" ||
                    lower == "bootmgr.efi" ||
                    lower == "autorun.inf" ||
                    lower == "setup.exe"
            }
            return false
        }

        fun isDataPartitionEntry(entry: IsoEntry): Boolean {
            val lower = entry.path.lowercase(Locale.ROOT)
            // Keep sources/boot.wim only on FAT32 boot partition to save space and speed up flashing
            if (lower == "sources/boot.wim") return false
            // Everything else (including sources/install.wim >4GB, support/, setup.exe, autorun.inf) goes to exFAT
            return true
        }
    }
}
