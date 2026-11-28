package com.example.service

import android.content.Context
import android.content.Intent
import android.hardware.usb.UsbDevice
import android.net.Uri
import androidx.core.content.ContextCompat
import com.example.model.FlashProgress
import com.example.model.FlashStage
import com.example.model.LogEntry
import com.example.model.LogLevel
import com.example.model.PartitionScheme
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class FlashRequest(
    val usbDevice: UsbDevice,
    val isoUri: Uri,
    val isoDisplayName: String,
    val scheme: PartitionScheme,
)

/**
 * Process-scoped coordinator bridging the Foreground Service and Jetpack Compose UI.
 * Survives configuration changes and screen rotation during multi-GB USB flashing.
 */
object FlashCoordinator {

    private val _progress = MutableStateFlow(FlashProgress())
    val progress: StateFlow<FlashProgress> = _progress.asStateFlow()

    private val _logs = MutableStateFlow<List<LogEntry>>(emptyList())
    val logs: StateFlow<List<LogEntry>> = _logs.asStateFlow()

    @Volatile
    internal var pendingRequest: FlashRequest? = null

    @Volatile
    internal var activeJob: Job? = null

    private val timeFormat = SimpleDateFormat("HH:mm:ss", Locale.US)

    fun startFlash(context: Context, request: FlashRequest) {
        if (_progress.value.isActive) return
        pendingRequest = request
        _logs.value = emptyList()
        _progress.value = FlashProgress(stage = FlashStage.OPENING_USB, overallProgress = 0.01f)
        appendLog(LogLevel.INFO, "Запуск службы записи для «${request.isoDisplayName}» (${request.scheme.shortLabel})")

        val intent = Intent(context, UsbFlashForegroundService::class.java).apply {
            action = UsbFlashForegroundService.ACTION_START_FLASH
        }
        ContextCompat.startForegroundService(context, intent)
    }

    fun cancelFlash(context: Context) {
        appendLog(LogLevel.WARN, "Получен запрос на остановку записи…")
        activeJob?.cancel()
        val intent = Intent(context, UsbFlashForegroundService::class.java).apply {
            action = UsbFlashForegroundService.ACTION_CANCEL_FLASH
        }
        runCatching { context.startService(intent) }
    }

    fun resetState() {
        if (!_progress.value.isActive) {
            _progress.value = FlashProgress(stage = FlashStage.IDLE)
        }
    }

    internal fun updateProgress(value: FlashProgress) {
        _progress.value = value
    }

    fun appendLog(level: LogLevel, message: String) {
        val ts = synchronized(timeFormat) { timeFormat.format(Date()) }
        _logs.update { current ->
            val next = current + LogEntry(timestamp = ts, level = level, message = message)
            if (next.size > 200) next.takeLast(200) else next
        }
    }
}
