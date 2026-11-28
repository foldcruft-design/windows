package com.example.ui

import android.app.Application
import android.content.Intent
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
import com.example.model.FlashStage
import com.example.model.IsoMetadata
import com.example.model.LogEntry
import com.example.model.LogLevel
import com.example.model.PartitionPlan
import com.example.model.PartitionScheme
import com.example.model.UsbDriveInfo
import com.example.service.FlashCoordinator
import com.example.service.UsbFlashForegroundService
import com.example.usb.UsbDriveManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.Locale

data class BootForgeUiState(
    val drives: List<UsbDriveInfo> = emptyList(),
    val selectedDeviceId: Int? = null,
    val selectedIso: IsoMetadata? = null,
    val isAnalyzingIso: Boolean = false,
    val isoError: String? = null,
    val partitionScheme: PartitionScheme = PartitionScheme.GPT_UEFI,
    val previewPlan: PartitionPlan? = null,
    val flashProgress: FlashProgress = FlashProgress(),
    val logs: List<LogEntry> = emptyList(),
    val isConsoleExpanded: Boolean = false,
) {
    val selectedDrive: UsbDriveInfo?
        get() = drives.firstOrNull { it.deviceId == selectedDeviceId } ?: drives.firstOrNull()

    val canStartFlash: Boolean
        get() {
            val drive = selectedDrive ?: return false
            val iso = selectedIso ?: return false
            return drive.hasPermission &&
                drive.capacityBytes > 0L &&
                !isAnalyzingIso &&
                !flashProgress.isActive &&
                iso.totalEntries > 0
        }
}

class BootForgeViewModel(application: Application) : AndroidViewModel(application) {

    private val usbDriveManager = UsbDriveManager(application)
    private var unregisterReceivers: (() -> Unit)? = null

    private val _drives = MutableStateFlow<List<UsbDriveInfo>>(emptyList())
    private val _selectedDeviceId = MutableStateFlow<Int?>(null)
    private val _selectedIso = MutableStateFlow<IsoMetadata?>(null)
    private val _isAnalyzingIso = MutableStateFlow(false)
    private val _isoError = MutableStateFlow<String?>(null)
    private val _scheme = MutableStateFlow(PartitionScheme.GPT_UEFI)
    private val _consoleExpanded = MutableStateFlow(false)

    private val deviceAndIsoState = combine(
        _drives,
        _selectedDeviceId,
        _selectedIso,
        _isAnalyzingIso,
        _isoError,
    ) { drives, selectedId, iso, analyzing, isoErr ->
        DeviceIsoSnapshot(drives, selectedId, iso, analyzing, isoErr)
    }

    val uiState: StateFlow<BootForgeUiState> = combine(
        deviceAndIsoState,
        _scheme,
        FlashCoordinator.progress,
        FlashCoordinator.logs,
        _consoleExpanded,
    ) { snap, scheme, progress, logs, expanded ->
        val activeDrive = snap.drives.firstOrNull { it.deviceId == snap.selectedId } ?: snap.drives.firstOrNull()
        val plan = computePreviewPlan(activeDrive, snap.iso, scheme)
        BootForgeUiState(
            drives = snap.drives,
            selectedDeviceId = activeDrive?.deviceId,
            selectedIso = snap.iso,
            isAnalyzingIso = snap.analyzing,
            isoError = snap.isoErr,
            partitionScheme = scheme,
            previewPlan = plan,
            flashProgress = progress,
            logs = logs,
            isConsoleExpanded = expanded,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = BootForgeUiState(),
    )

    private data class DeviceIsoSnapshot(
        val drives: List<UsbDriveInfo>,
        val selectedId: Int?,
        val iso: IsoMetadata?,
        val analyzing: Boolean,
        val isoErr: String?,
    )

    init {
        FlashCoordinator.appendLog(LogLevel.INFO, "BootForge готов. Подключите USB-флешку через OTG (без root).")
        unregisterReceivers = usbDriveManager.registerUsbReceivers(
            onDevicesChanged = {
                FlashCoordinator.appendLog(LogLevel.INFO, "Обновление шины USB OTG…")
                refreshUsbDrives()
            },
            onPermissionResult = { device, granted ->
                val label = device?.productName ?: device?.deviceName ?: "USB"
                if (granted) {
                    FlashCoordinator.appendLog(LogLevel.SUCCESS, "Доступ USB Host получен: $label")
                } else {
                    FlashCoordinator.appendLog(LogLevel.WARN, "В доступе USB Host отказано: $label")
                }
                refreshUsbDrives()
            },
        )
        refreshUsbDrives()
    }

    fun refreshUsbDrives() {
        if (FlashCoordinator.progress.value.isActive) return
        viewModelScope.launch(Dispatchers.IO) {
            val found = runCatching { usbDriveManager.scanDrives() }.getOrElse { err ->
                FlashCoordinator.appendLog(LogLevel.ERROR, "Ошибка сканирования USB: ${err.message}")
                emptyList()
            }
            _drives.value = found
            if (found.none { it.deviceId == _selectedDeviceId.value }) {
                _selectedDeviceId.value = found.firstOrNull()?.deviceId
            }
            if (found.isNotEmpty()) {
                val summary = found.joinToString { d ->
                    val size = if (d.capacityBytes > 0L) ByteFormatter.formatBytes(d.capacityBytes) else "нужен доступ"
                    "${d.productName} ($size)"
                }
                FlashCoordinator.appendLog(LogLevel.INFO, "Найдено USB Mass Storage: $summary")
            }
        }
    }

    fun selectDrive(deviceId: Int) {
        _selectedDeviceId.value = deviceId
    }

    fun requestUsbPermission(drive: UsbDriveInfo) {
        FlashCoordinator.appendLog(LogLevel.INFO, "Запрос разрешения Android USB Host для ${drive.productName}…")
        usbDriveManager.requestPermission(drive.usbDevice)
    }

    fun selectPartitionScheme(scheme: PartitionScheme) {
        if (FlashCoordinator.progress.value.isActive) return
        _scheme.value = scheme
    }

    fun toggleConsole() {
        _consoleExpanded.value = !_consoleExpanded.value
    }

    fun onIsoSelected(uri: Uri) {
        val ctx = getApplication<Application>()
        runCatching {
            ctx.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        _isAnalyzingIso.value = true
        _isoError.value = null
        FlashCoordinator.appendLog(LogLevel.INFO, "Анализ выбранного ISO через SAF FileChannel…")

        viewModelScope.launch(Dispatchers.IO) {
            try {
                val displayName = resolveDisplayName(uri)
                SafRandomAccessSource.open(ctx, uri).use { src ->
                    val reader = IsoImageReader(src)
                    val parsed = reader.parse()

                    val files = parsed.entries.filter { !it.isDirectory }
                    val installWim = files.firstOrNull {
                        val lower = it.path.lowercase(Locale.ROOT)
                        lower == "sources/install.wim" || lower == "sources/install.esd" || lower == "sources/install.swm"
                    }
                    val bootWim = files.firstOrNull { it.path.lowercase(Locale.ROOT) == "sources/boot.wim" }
                    val bootContentBytes = files.filter { BootableUsbFlasher.isBootPartitionEntry(it) }.sumOf { it.size }
                    val hasUefi = files.any {
                        val l = it.path.lowercase(Locale.ROOT)
                        l.startsWith("efi/boot/") && l.endsWith(".efi")
                    }
                    val hasLegacy = files.any { it.path.lowercase(Locale.ROOT) == "bootmgr" }

                    val metadata = IsoMetadata(
                        uri = uri,
                        displayName = displayName,
                        fileSizeBytes = src.size,
                        volumeLabel = parsed.volumeLabel,
                        formatLabel = parsed.formatLabel,
                        totalEntries = parsed.entries.size,
                        totalContentBytes = files.sumOf { it.size },
                        installWimPath = installWim?.path,
                        installWimSizeBytes = installWim?.size ?: 0L,
                        bootWimSizeBytes = bootWim?.size ?: 0L,
                        bootPartitionContentBytes = bootContentBytes,
                        hasUefiBootloader = hasUefi,
                        hasLegacyBootmgr = hasLegacy,
                    )

                    _selectedIso.value = metadata
                    FlashCoordinator.appendLog(
                        LogLevel.SUCCESS,
                        "ISO «$displayName»: ${parsed.formatLabel}, ${files.size} файлов, install.wim = ${ByteFormatter.formatBytes(metadata.installWimSizeBytes)}",
                    )
                }
            } catch (e: Exception) {
                val msg = e.message ?: "Не удалось прочитать ISO-образ"
                _isoError.value = msg
                _selectedIso.value = null
                FlashCoordinator.appendLog(LogLevel.ERROR, "Ошибка ISO: $msg")
            } finally {
                _isAnalyzingIso.value = false
            }
        }
    }

    fun startFlashing() {
        val state = uiState.value
        val drive = state.selectedDrive ?: return
        val iso = state.selectedIso ?: return
        if (!state.canStartFlash) return

        _consoleExpanded.value = true
        UsbFlashForegroundService.startFlash(
            context = getApplication(),
            deviceId = drive.deviceId,
            isoUri = iso.uri,
            scheme = state.partitionScheme,
        )
    }

    fun cancelFlashing() {
        UsbFlashForegroundService.cancelFlash(getApplication())
    }

    fun resetFlashResult() {
        if (!FlashCoordinator.progress.value.isActive) {
            FlashCoordinator.resetToIdle()
        }
    }

    private fun computePreviewPlan(
        drive: UsbDriveInfo?,
        iso: IsoMetadata?,
        scheme: PartitionScheme,
    ): PartitionPlan? {
        if (drive == null || !drive.hasPermission || drive.blockCount <= 0L) return null
        val bootBytes = iso?.bootPartitionContentBytes ?: (650L * 1024L * 1024L)
        return runCatching {
            PartitionTableWriter.computePlan(
                scheme = scheme,
                blockSize = drive.blockSize,
                totalSectors = drive.blockCount,
                bootContentBytes = bootBytes,
            )
        }.getOrNull()
    }

    private fun resolveDisplayName(uri: Uri): String {
        val resolver = getApplication<Application>().contentResolver
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val name = cursor.getString(0)
                if (!name.isNullOrBlank()) return name
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/') ?: "windows.iso"
    }

    override fun onCleared() {
        unregisterReceivers?.invoke()
        super.onCleared()
    }
}
