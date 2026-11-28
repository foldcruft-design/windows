package com.example.ui

import android.app.Application
import android.content.Intent
import android.hardware.usb.UsbDevice
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.disk.PartitionTableWriter
import com.example.engine.BootableUsbFlasher
import com.example.iso.IsoImageReader
import com.example.iso.SafRandomAccessSource
import com.example.model.ByteFormatter
import com.example.model.FlashProgress
import com.example.model.IsoMetadata
import com.example.model.LogEntry
import com.example.model.LogLevel
import com.example.model.PartitionPlan
import com.example.model.PartitionScheme
import com.example.model.UsbDriveInfo
import com.example.service.FlashCoordinator
import com.example.service.FlashRequest
import com.example.usb.UsbDriveManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class BootForgeUiState(
    val drives: List<UsbDriveInfo> = emptyList(),
    val selectedDriveId: Int? = null,
    val isScanningUsb: Boolean = false,
    val selectedIso: IsoMetadata? = null,
    val isAnalyzingIso: Boolean = false,
    val isoError: String? = null,
    val selectedScheme: PartitionScheme = PartitionScheme.GPT_UEFI,
    val showConfirmDialog: Boolean = false,
    val showConsole: Boolean = false,
) {
    val selectedDrive: UsbDriveInfo?
        get() = drives.firstOrNull { it.deviceId == selectedDriveId } ?: drives.firstOrNull()

    val previewPartitionPlan: PartitionPlan?
        get() {
            val drive = selectedDrive ?: return null
            if (!drive.hasPermission || drive.blockCount <= 0L) return null
            val bootBytes = selectedIso?.bootPartitionContentBytes ?: (650L * 1024L * 1024L)
            return runCatching {
                PartitionTableWriter.computePlan(
                    scheme = selectedScheme,
                    blockSize = drive.blockSize,
                    totalSectors = drive.blockCount,
                    bootContentBytes = bootBytes,
                )
            }.getOrNull()
        }

    val canStartFlash: Boolean
        get() {
            val drive = selectedDrive ?: return false
            val iso = selectedIso ?: return false
            return drive.hasPermission && drive.capacityBytes > 0L && !isAnalyzingIso && iso.totalEntries > 0
        }
}

class BootForgeViewModel(application: Application) : AndroidViewModel(application) {

    private val usbDriveManager = UsbDriveManager(application)
    private var unregisterReceivers: (() -> Unit)? = null

    private val _uiState = MutableStateFlow(BootForgeUiState())
    val uiState: StateFlow<BootForgeUiState> = _uiState.asStateFlow()

    val flashProgress: StateFlow<FlashProgress> = FlashCoordinator.progress
    val consoleLogs: StateFlow<List<LogEntry>> = FlashCoordinator.logs

    init {
        unregisterReceivers = usbDriveManager.registerUsbReceivers(
            onDevicesChanged = {
                FlashCoordinator.appendLog(LogLevel.INFO, "Изменение USB-устройств (OTG) — сканирование…")
                refreshUsbDrives()
            },
            onPermissionResult = { device, granted ->
                onUsbPermissionResult(device, granted)
            },
        )
        refreshUsbDrives()
    }

    fun refreshUsbDrives() {
        viewModelScope.launch(Dispatchers.IO) {
            _uiState.update { it.copy(isScanningUsb = true) }
            val found = runCatching { usbDriveManager.scanDrives() }.getOrDefault(emptyList())
            _uiState.update { current ->
                val keepId = current.selectedDriveId?.takeIf { id -> found.any { it.deviceId == id } }
                    ?: found.firstOrNull()?.deviceId
                current.copy(
                    drives = found,
                    selectedDriveId = keepId,
                    isScanningUsb = false,
                )
            }
            if (found.isNotEmpty()) {
                val summary = found.joinToString("; ") { d ->
                    val cap = if (d.capacityBytes > 0L) ByteFormatter.formatBytes(d.capacityBytes) else "нет доступа"
                    "${d.productName} [${d.vidPidHex}] ($cap)"
                }
                FlashCoordinator.appendLog(LogLevel.INFO, "Найдены OTG-накопители: $summary")
            }
        }
    }

    fun selectDrive(deviceId: Int) {
        _uiState.update { it.copy(selectedDriveId = deviceId) }
    }

    fun requestUsbPermission(drive: UsbDriveInfo) {
        FlashCoordinator.appendLog(LogLevel.INFO, "Запрос разрешения Android USB Host для «${drive.productName}»…")
        usbDriveManager.requestPermission(drive.usbDevice)
    }

    private fun onUsbPermissionResult(device: UsbDevice?, granted: Boolean) {
        val name = device?.productName ?: device?.deviceName ?: "USB"
        if (granted) {
            FlashCoordinator.appendLog(LogLevel.SUCCESS, "Доступ к USB-устройству «$name» получен")
        } else {
            FlashCoordinator.appendLog(LogLevel.WARN, "Пользователь отклонил доступ к USB «$name»")
        }
        refreshUsbDrives()
    }

    fun onIsoPicked(uri: Uri) {
        val context = getApplication<Application>()
        // Persist read permission if the SAF provider allows it
        runCatching {
            context.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION,
            )
        }

        viewModelScope.launch(Dispatchers.IO) {
            _uiState.update { it.copy(isAnalyzingIso = true, isoError = null) }
            val displayName = resolveDisplayName(uri)
            FlashCoordinator.appendLog(LogLevel.INFO, "Анализ ISO-образа «$displayName» через SAF…")

            try {
                val metadata = SafRandomAccessSource.open(context, uri).use { source ->
                    val reader = IsoImageReader(source)
                    val parsed = reader.parse()
                    BootableUsbFlasher.extractMetadata(
                        uri = uri,
                        displayName = displayName,
                        fileSizeBytes = source.size,
                        parsed = parsed,
                    )
                }

                _uiState.update {
                    it.copy(
                        selectedIso = metadata,
                        isAnalyzingIso = false,
                        isoError = null,
                    )
                }

                val wimNote = metadata.installWimPath?.let { path ->
                    "$path (${ByteFormatter.formatBytes(metadata.installWimSizeBytes)})"
                } ?: "install.wim не найден"
                FlashCoordinator.appendLog(
                    LogLevel.SUCCESS,
                    "ISO проверен: ${metadata.formatLabel}, том «${metadata.volumeLabel}», $wimNote",
                )
            } catch (e: Exception) {
                val msg = e.message ?: "Не удалось прочитать ISO-образ"
                _uiState.update {
                    it.copy(
                        selectedIso = null,
                        isAnalyzingIso = false,
                        isoError = msg,
                    )
                }
                FlashCoordinator.appendLog(LogLevel.ERROR, "Ошибка анализа ISO: $msg")
            }
        }
    }

    fun selectScheme(scheme: PartitionScheme) {
        if (flashProgress.value.isActive) return
        _uiState.update { it.copy(selectedScheme = scheme) }
    }

    fun requestFlashConfirmation() {
        if (!uiState.value.canStartFlash || flashProgress.value.isActive) return
        _uiState.update { it.copy(showConfirmDialog = true) }
    }

    fun dismissConfirmation() {
        _uiState.update { it.copy(showConfirmDialog = false) }
    }

    fun confirmAndStartFlash() {
        val state = _uiState.value
        val drive = state.selectedDrive ?: return
        val iso = state.selectedIso ?: return
        _uiState.update { it.copy(showConfirmDialog = false, showConsole = true) }

        FlashCoordinator.startFlash(
            context = getApplication(),
            request = FlashRequest(
                usbDevice = drive.usbDevice,
                isoUri = iso.uri,
                isoDisplayName = iso.displayName,
                scheme = state.selectedScheme,
            ),
        )
    }

    fun cancelFlash() {
        FlashCoordinator.cancelFlash(getApplication())
    }

    fun resetAfterCompletion() {
        FlashCoordinator.resetState()
        refreshUsbDrives()
    }

    fun toggleConsole() {
        _uiState.update { it.copy(showConsole = !it.showConsole) }
    }

    private fun resolveDisplayName(uri: Uri): String {
        val resolver = getApplication<Application>().contentResolver
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0) {
                    val name = cursor.getString(idx)
                    if (!name.isNullOrBlank()) return name
                }
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/') ?: "windows.iso"
    }

    override fun onCleared() {
        unregisterReceivers?.invoke()
        unregisterReceivers = null
        super.onCleared()
    }
}
