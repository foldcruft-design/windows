package com.example.model

import android.hardware.usb.UsbDevice
import android.net.Uri

enum class PartitionScheme(
    val shortLabel: String,
    val displayName: String,
) {
    GPT_UEFI("GPT / UEFI", "GPT · UEFI (Secure Boot)"),
    MBR_BIOS("MBR / BIOS", "MBR · Legacy BIOS / CSM"),
}

data class UsbDriveInfo(
    val deviceId: Int,
    val deviceName: String,
    val productName: String,
    val manufacturerName: String,
    val vendorId: Int,
    val productId: Int,
    val hasPermission: Boolean,
    val capacityBytes: Long = 0L,
    val blockSize: Int = 512,
    val blockCount: Long = 0L,
    val usbDevice: UsbDevice,
) {
    val vidPidHex: String
        get() = String.format("%04X:%04X", vendorId, productId)
}

data class IsoMetadata(
    val uri: Uri,
    val displayName: String,
    val fileSizeBytes: Long,
    val volumeLabel: String,
    val formatLabel: String,
    val totalEntries: Int,
    val totalContentBytes: Long,
    val installWimPath: String?,
    val installWimSizeBytes: Long,
    val bootWimSizeBytes: Long,
    val bootPartitionContentBytes: Long,
    val hasUefiBootloader: Boolean,
    val hasLegacyBootmgr: Boolean,
) {
    val isInstallWimOver4Gb: Boolean
        get() = installWimSizeBytes >= 4_294_967_295L

    val hasWindowsInstaller: Boolean
        get() = hasUefiBootloader || hasLegacyBootmgr || installWimPath != null || bootWimSizeBytes > 0L
}

data class PartitionPlan(
    val scheme: PartitionScheme,
    val blockSize: Int,
    val totalSectors: Long,
    val bootPartitionStartLba: Long,
    val bootPartitionSectors: Long,
    val dataPartitionStartLba: Long,
    val dataPartitionSectors: Long,
) {
    val bootPartitionBytes: Long get() = bootPartitionSectors * blockSize.toLong()
    val dataPartitionBytes: Long get() = dataPartitionSectors * blockSize.toLong()
}

enum class FlashStage {
    IDLE,
    OPENING_USB,
    PARSING_ISO,
    WRITING_PARTITION_TABLE,
    FORMATTING_FAT32,
    COPYING_BOOT_FILES,
    FORMATTING_EXFAT,
    COPYING_WINDOWS_DATA,
    FINALIZING,
    COMPLETED,
    FAILED,
    CANCELLED,
}

data class FlashProgress(
    val stage: FlashStage = FlashStage.IDLE,
    val overallProgress: Float = 0f,
    val bytesWritten: Long = 0L,
    val totalBytes: Long = 0L,
    val speedBytesPerSec: Long = 0L,
    val etaSeconds: Long = -1L,
    val currentFile: String = "",
    val errorMessage: String? = null,
) {
    val isActive: Boolean
        get() = stage != FlashStage.IDLE &&
            stage != FlashStage.COMPLETED &&
            stage != FlashStage.FAILED &&
            stage != FlashStage.CANCELLED
}

enum class LogLevel { INFO, SUCCESS, WARN, ERROR }

data class LogEntry(
    val timestamp: String,
    val level: LogLevel,
    val message: String,
)

object ByteFormatter {
    fun formatBytes(bytes: Long): String {
        if (bytes <= 0L) return "0 Б"
        val kb = 1024.0
        val mb = kb * 1024.0
        val gb = mb * 1024.0
        return when {
            bytes >= gb -> String.format("%.2f ГБ", bytes / gb)
            bytes >= mb -> String.format("%.1f МБ", bytes / mb)
            bytes >= kb -> String.format("%.1f КБ", bytes / kb)
            else -> "$bytes Б"
        }
    }

    fun formatDuration(seconds: Long): String {
        if (seconds < 0L) return "—"
        val mins = seconds / 60L
        val secs = seconds % 60L
        return if (mins > 0L) "${mins}м ${secs}с" else "${secs}с"
    }
}
