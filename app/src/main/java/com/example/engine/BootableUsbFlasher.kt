package com.example.engine

import com.example.disk.PartitionTableWriter
import com.example.fs.ExFatWriter
import com.example.fs.Fat32Writer
import com.example.iso.IsoEntry
import com.example.iso.IsoImageReader
import com.example.iso.ParsedIsoImage
import com.example.iso.RandomAccessSource
import com.example.model.ByteFormatter
import com.example.model.FlashProgress
import com.example.model.FlashStage
import com.example.model.IsoMetadata
import com.example.model.LogLevel
import com.example.model.PartitionScheme
import com.example.usb.RawBlockDevice
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.IOException
import java.util.Locale

/**
 * End-to-end streaming engine that transforms a raw USB flash drive into a dual-partition
 * bootable Windows installer drive (FAT32 EFI Boot + exFAT Windows Data) directly from an ISO.
 */
class BootableUsbFlasher {

    companion object {
        private const val FAT32_MAX_FILE_BYTES = 4_294_967_295L

        /**
         * Determines whether an ISO file belongs on Partition 1 (FAT32 Boot/EFI).
         * Keeps Partition 1 lean and Secure Boot ready: includes EFI, boot/, bootmgr*,
         * sources/boot.wim, and small setup files while excluding >4GB install.wim/install.esd.
         */
        fun isBootPartitionFile(entry: IsoEntry): Boolean {
            if (entry.isDirectory) return false
            if (entry.size >= FAT32_MAX_FILE_BYTES) return false
            val lower = entry.path.lowercase(Locale.US).trim('/')
            if (lower.startsWith("sources/install.")) return false
            return lower.startsWith("efi/") ||
                lower.startsWith("boot/") ||
                lower == "bootmgr" ||
                lower == "bootmgr.efi" ||
                lower == "autorun.inf" ||
                lower == "setup.exe" ||
                lower == "sources/boot.wim" ||
                lower == "sources/lang.ini" ||
                lower == "sources/ei.cfg" ||
                lower == "sources/pid.txt" ||
                lower == "sources/boot.sdi"
        }

        /**
         * Determines whether an ISO file belongs on Partition 2 (exFAT Windows Data).
         * Includes sources/install.wim (even >4GB), all remaining sources/, support/, and root files.
         * Excludes sources/boot.wim (already loaded into RAM from Partition 1) to save ~600MB on 8GB drives.
         */
        fun isDataPartitionFile(entry: IsoEntry): Boolean {
            if (entry.isDirectory) return false
            val lower = entry.path.lowercase(Locale.US).trim('/')
            return lower != "sources/boot.wim"
        }

        fun extractMetadata(
            uri: android.net.Uri,
            displayName: String,
            fileSizeBytes: Long,
            parsed: ParsedIsoImage,
        ): IsoMetadata {
            var totalContentBytes = 0L
            var installWimPath: String? = null
            var installWimSize = 0L
            var bootWimSize = 0L
            var bootPartitionContentBytes = 0L
            var hasUefi = false
            var hasLegacy = false

            for (entry in parsed.entries) {
                if (entry.isDirectory) continue
                totalContentBytes += entry.size
                val lower = entry.path.lowercase(Locale.US).trim('/')
                if (lower == "sources/install.wim" || lower == "sources/install.esd" || lower == "sources/install.swm") {
                    if (entry.size >= installWimSize) {
                        installWimPath = entry.path
                        installWimSize = entry.size
                    }
                }
                if (lower == "sources/boot.wim") {
                    bootWimSize = entry.size
                }
                if (lower == "efi/boot/bootx64.efi" || lower == "efi/boot/bootaa64.efi" || lower == "bootmgr.efi") {
                    hasUefi = true
                }
                if (lower == "bootmgr" || lower == "boot/bcd") {
                    hasLegacy = true
                }
                if (isBootPartitionFile(entry)) {
                    bootPartitionContentBytes += entry.size
                }
            }

            return IsoMetadata(
                uri = uri,
                displayName = displayName,
                fileSizeBytes = fileSizeBytes,
                volumeLabel = parsed.volumeLabel,
                formatLabel = parsed.formatLabel,
                totalEntries = parsed.entries.size,
                totalContentBytes = totalContentBytes,
                installWimPath = installWimPath,
                installWimSizeBytes = installWimSize,
                bootWimSizeBytes = bootWimSize,
                bootPartitionContentBytes = bootPartitionContentBytes,
                hasUefiBootloader = hasUefi,
                hasLegacyBootmgr = hasLegacy,
            )
        }
    }

    suspend fun flash(
        isoSource: RandomAccessSource,
        usbDevice: RawBlockDevice,
        scheme: PartitionScheme,
        minBootPartitionBytes: Long = 1024L * 1024L * 1024L,
        onProgress: (FlashProgress) -> Unit,
        onLog: (LogLevel, String) -> Unit,
    ) {
        val ctx = currentCoroutineContext()
        ctx.ensureActive()

        onProgress(FlashProgress(stage = FlashStage.PARSING_ISO, overallProgress = 0.02f))
        onLog(LogLevel.INFO, "Чтение таблицы каталогов ISO/UDF (размер образа: ${ByteFormatter.formatBytes(isoSource.size)})…")

        val reader = IsoImageReader(isoSource)
        val parsed = reader.parse()
        onLog(
            LogLevel.SUCCESS,
            "Обнаружен формат ${parsed.formatLabel}, том «${parsed.volumeLabel}», элементов: ${parsed.entries.size}",
        )

        val bootFiles = parsed.entries.filter { isBootPartitionFile(it) }
        val dataFiles = parsed.entries.filter { isDataPartitionFile(it) }
        val bootDirs = parsed.entries.filter {
            it.isDirectory && (
                it.path.lowercase(Locale.US).startsWith("efi") ||
                    it.path.lowercase(Locale.US).startsWith("boot") ||
                    it.path.lowercase(Locale.US) == "sources"
                )
        }
        val dataDirs = parsed.entries.filter { it.isDirectory }

        val bootFilesBytes = bootFiles.sumOf { it.size }
        val dataFilesBytes = dataFiles.sumOf { it.size }
        val totalCopyBytes = (bootFilesBytes + dataFilesBytes).coerceAtLeast(1L)

        // Compute dual-partition layout
        val plan = PartitionTableWriter.computePlan(
            scheme = scheme,
            blockSize = usbDevice.blockSize,
            totalSectors = usbDevice.blockCount,
            bootContentBytes = bootFilesBytes,
            minBootPartitionBytes = minBootPartitionBytes,
        )

        if (plan.dataPartitionBytes < dataFilesBytes + 32L * 1024 * 1024) {
            throw IOException(
                "Недостаточно места на USB-флешке: нужно минимум " +
                    "${ByteFormatter.formatBytes(plan.bootPartitionBytes + dataFilesBytes + 64L * 1024 * 1024)}, " +
                    "доступно ${ByteFormatter.formatBytes(usbDevice.capacityBytes)}.",
            )
        }

        ctx.ensureActive()
        onProgress(FlashProgress(stage = FlashStage.WRITING_PARTITION_TABLE, overallProgress = 0.05f, totalBytes = totalCopyBytes))
        onLog(
            LogLevel.INFO,
            "Разметка ${scheme.shortLabel}: P1 FAT32 [LBA ${plan.bootPartitionStartLba}, ${ByteFormatter.formatBytes(plan.bootPartitionBytes)}] + " +
                "P2 exFAT [LBA ${plan.dataPartitionStartLba}, ${ByteFormatter.formatBytes(plan.dataPartitionBytes)}]",
        )
        PartitionTableWriter.writePartitionTable(usbDevice, plan)
        onLog(LogLevel.SUCCESS, "Таблица разделов ${scheme.shortLabel} записана и проверена CRC32")

        // Throughput tracker
        val startTimeNs = System.nanoTime()
        var bytesWritten = 0L
        var lastUiUpdateNs = 0L

        fun emitCopyProgress(stage: FlashStage, currentFile: String, force: Boolean = false) {
            val now = System.nanoTime()
            if (!force && now - lastUiUpdateNs < 120_000_000L) return
            lastUiUpdateNs = now
            val elapsedSec = ((now - startTimeNs) / 1_000_000_000.0).coerceAtLeast(0.1)
            val speed = (bytesWritten / elapsedSec).toLong()
            val remaining = (totalCopyBytes - bytesWritten).coerceAtLeast(0L)
            val eta = if (speed > 1024L) remaining / speed else -1L
            val copyFraction = (bytesWritten.toFloat() / totalCopyBytes.toFloat()).coerceIn(0f, 1f)
            val overall = 0.08f + copyFraction * 0.87f
            onProgress(
                FlashProgress(
                    stage = stage,
                    overallProgress = overall,
                    bytesWritten = bytesWritten,
                    totalBytes = totalCopyBytes,
                    speedBytesPerSec = speed,
                    etaSeconds = eta,
                    currentFile = currentFile,
                ),
            )
        }

        // Stage: Partition 1 (FAT32 EFI Boot)
        ctx.ensureActive()
        onProgress(
            FlashProgress(
                stage = FlashStage.FORMATTING_FAT32,
                overallProgress = 0.07f,
                bytesWritten = 0L,
                totalBytes = totalCopyBytes,
            ),
        )
        onLog(LogLevel.INFO, "Инициализация FAT32 на Разделе 1 (BOOT_EFI)…")
        val fat32 = Fat32Writer(
            device = usbDevice,
            partitionStartLba = plan.bootPartitionStartLba,
            partitionSectors = plan.bootPartitionSectors,
            volumeLabel = "BOOT_EFI",
        )
        for (dir in bootDirs) {
            fat32.createDirectory(dir.path)
        }

        onLog(LogLevel.INFO, "Запись загрузочных файлов EFI и boot.wim (${bootFiles.size} файлов, ${ByteFormatter.formatBytes(bootFilesBytes)})…")
        for (entry in bootFiles) {
            ctx.ensureActive()
            emitCopyProgress(FlashStage.COPYING_BOOT_FILES, entry.path, force = true)
            fat32.writeFile(entry.path, entry.size) { onChunk ->
                reader.streamEntry(entry) { buf, count ->
                    if (Thread.currentThread().isInterrupted) throw CancellationException("Отменено пользователем")
                    onChunk(buf, count)
                    bytesWritten += count
                    emitCopyProgress(FlashStage.COPYING_BOOT_FILES, entry.path)
                }
            }
        }
        onLog(LogLevel.INFO, "Сброс метаданных FAT32 (VBR, FSInfo, FAT1/FAT2)…")
        fat32.flush()
        onLog(LogLevel.SUCCESS, "Раздел 1 (FAT32 BOOT_EFI) успешно записан!")

        // Stage: Partition 2 (exFAT Windows Data)
        ctx.ensureActive()
        onProgress(
            FlashProgress(
                stage = FlashStage.FORMATTING_EXFAT,
                overallProgress = 0.08f + (bytesWritten.toFloat() / totalCopyBytes) * 0.87f,
                bytesWritten = bytesWritten,
                totalBytes = totalCopyBytes,
            ),
        )
        onLog(LogLevel.INFO, "Инициализация exFAT на Разделе 2 (WIN_DATA, поддержка файлов > 4 ГБ)…")
        val exFat = ExFatWriter(
            device = usbDevice,
            partitionStartLba = plan.dataPartitionStartLba,
            partitionSectors = plan.dataPartitionSectors,
            volumeLabel = "WIN_DATA",
        )
        for (dir in dataDirs) {
            exFat.createDirectory(dir.path)
        }

        onLog(LogLevel.INFO, "Потоковая запись файлов Windows (${dataFiles.size} файлов, ${ByteFormatter.formatBytes(dataFilesBytes)})…")
        for (entry in dataFiles) {
            ctx.ensureActive()
            val isHuge = entry.size >= 1024L * 1024L * 1024L
            if (isHuge) {
                onLog(LogLevel.INFO, "Потоковая запись крупного файла ${entry.path} (${ByteFormatter.formatBytes(entry.size)})…")
            }
            emitCopyProgress(FlashStage.COPYING_WINDOWS_DATA, entry.path, force = true)
            exFat.writeFile(entry.path, entry.size) { onChunk ->
                reader.streamEntry(entry) { buf, count ->
                    if (Thread.currentThread().isInterrupted) throw CancellationException("Отменено пользователем")
                    onChunk(buf, count)
                    bytesWritten += count
                    emitCopyProgress(FlashStage.COPYING_WINDOWS_DATA, entry.path)
                }
            }
        }

        // Stage: Finalizing
        ctx.ensureActive()
        onProgress(
            FlashProgress(
                stage = FlashStage.FINALIZING,
                overallProgress = 0.96f,
                bytesWritten = bytesWritten,
                totalBytes = totalCopyBytes,
                currentFile = "Запись exFAT Bitmap, Up-case и Boot Checksum…",
            ),
        )
        onLog(LogLevel.INFO, "Запись Allocation Bitmap, Up-case Table и резервных загрузочных секторов exFAT…")
        exFat.flush()
        usbDevice.sync()

        val elapsedSec = ((System.nanoTime() - startTimeNs) / 1_000_000_000.0).coerceAtLeast(0.1)
        val avgSpeed = (bytesWritten / elapsedSec).toLong()
        onLog(
            LogLevel.SUCCESS,
            "Готово! Записано ${ByteFormatter.formatBytes(bytesWritten)} за ${ByteFormatter.formatDuration(elapsedSec.toLong())} " +
                "(средняя скорость ${String.format(Locale.US, "%.1f", avgSpeed / (1024.0 * 1024.0))} МБ/с).",
        )
        onProgress(
            FlashProgress(
                stage = FlashStage.COMPLETED,
                overallProgress = 1f,
                bytesWritten = bytesWritten,
                totalBytes = totalCopyBytes,
                speedBytesPerSec = avgSpeed,
                etaSeconds = 0L,
                currentFile = "",
            ),
        )
    }
}
