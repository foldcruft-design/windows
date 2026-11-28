package com.example.service

import com.example.model.FlashProgress
import com.example.model.FlashStage
import com.example.model.LogEntry
import com.example.model.LogLevel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Process-scoped state coordinator bridging [UsbFlashForegroundService] and [com.example.ui.BootForgeViewModel].
 */
object FlashCoordinator {
    private val _progress = MutableStateFlow(FlashProgress())
    val progress: StateFlow<FlashProgress> = _progress.asStateFlow()

    private val _logs = MutableStateFlow<List<LogEntry>>(emptyList())
    val logs: StateFlow<List<LogEntry>> = _logs.asStateFlow()

    private val cancelRequested = AtomicBoolean(false)
    private val timeFormat = SimpleDateFormat("HH:mm:ss", Locale.US)

    fun isCancelRequested(): Boolean = cancelRequested.get()

    fun requestCancel() {
        cancelRequested.set(true)
        appendLog(LogLevel.WARN, "Получен запрос на остановку записи…")
    }

    fun resetForNewJob() {
        cancelRequested.set(false)
        _progress.value = FlashProgress(stage = FlashStage.OPENING_USB, overallProgress = 0.01f)
    }

    fun resetToIdle() {
        cancelRequested.set(false)
        _progress.value = FlashProgress(stage = FlashStage.IDLE)
    }

    fun updateProgress(value: FlashProgress) {
        _progress.value = value
    }

    fun appendLog(level: LogLevel, message: String) {
        val stamp = synchronized(timeFormat) { timeFormat.format(Date()) }
        val updated = (_logs.value + LogEntry(stamp, level, message)).takeLast(160)
        _logs.value = updated
    }
}
