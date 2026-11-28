package com.example.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.hardware.usb.UsbManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.example.MainActivity
import com.example.R
import com.example.engine.BootableUsbFlasher
import com.example.iso.SafRandomAccessSource
import com.example.model.ByteFormatter
import com.example.model.FlashProgress
import com.example.model.FlashStage
import com.example.model.LogLevel
import com.example.usb.LibaumsBlockDevice
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * Foreground Service (dataSync) keeping CPU awake and showing real-time progress
 * while streaming gigabytes from SAF ISO -> USB OTG Mass Storage blocks.
 */
class UsbFlashForegroundService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var wakeLock: PowerManager.WakeLock? = null
    private lateinit var notificationManager: NotificationManager

    override fun onCreate() {
        super.onCreate()
        notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        ensureNotificationChannel()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_CANCEL_FLASH -> {
                FlashCoordinator.activeJob?.cancel()
                return START_NOT_STICKY
            }
            ACTION_START_FLASH -> {
                val request = FlashCoordinator.pendingRequest
                if (request == null) {
                    stopSelf()
                    return START_NOT_STICKY
                }
                startForegroundCompat(
                    buildNotification(
                        title = getString(R.string.notif_title_flashing),
                        text = getString(R.string.stage_opening_usb),
                        progressPercent = 0,
                        indeterminate = true,
                    ),
                )
                launchFlashingJob(request)
            }
        }
        return START_NOT_STICKY
    }

    private fun launchFlashingJob(request: FlashRequest) {
        acquireWakeLock()
        val flasher = BootableUsbFlasher()

        FlashCoordinator.activeJob = serviceScope.launch {
            var lastNotifTimeMs = 0L
            try {
                FlashCoordinator.updateProgress(
                    FlashProgress(stage = FlashStage.OPENING_USB, overallProgress = 0.01f),
                )
                val usbManager = getSystemService(Context.USB_SERVICE) as UsbManager
                FlashCoordinator.appendLog(
                    LogLevel.INFO,
                    "Открытие USB Mass Storage устройства ${request.usbDevice.deviceName} через libaums…",
                )

                LibaumsBlockDevice.open(usbManager, request.usbDevice).use { blockDevice ->
                    FlashCoordinator.appendLog(
                        LogLevel.SUCCESS,
                        "SCSI блок готов: ${ByteFormatter.formatBytes(blockDevice.capacityBytes)} " +
                            "(${blockDevice.blockCount} секторов по ${blockDevice.blockSize} Б)",
                    )

                    SafRandomAccessSource.open(applicationContext, request.isoUri).use { isoSource ->
                        flasher.flash(
                            isoSource = isoSource,
                            usbDevice = blockDevice,
                            scheme = request.scheme,
                            onProgress = { progress ->
                                FlashCoordinator.updateProgress(progress)
                                val now = System.currentTimeMillis()
                                if (now - lastNotifTimeMs >= 600L || progress.stage == FlashStage.COMPLETED) {
                                    lastNotifTimeMs = now
                                    val pct = (progress.overallProgress * 100f).toInt().coerceIn(0, 100)
                                    val speedMb = progress.speedBytesPerSec / (1024.0 * 1024.0)
                                    val body = if (progress.speedBytesPerSec > 0L) {
                                        String.format(
                                            Locale.US,
                                            "%d%% · %.1f МБ/с · %s",
                                            pct,
                                            speedMb,
                                            progress.currentFile.substringAfterLast('/'),
                                        )
                                    } else {
                                        stageLabel(progress.stage)
                                    }
                                    notificationManager.notify(
                                        NOTIFICATION_ID,
                                        buildNotification(
                                            title = getString(R.string.notif_title_flashing),
                                            text = body,
                                            progressPercent = pct,
                                            indeterminate = false,
                                        ),
                                    )
                                }
                            },
                            onLog = { level, msg ->
                                FlashCoordinator.appendLog(level, msg)
                            },
                        )
                    }
                }

                // Completed successfully
                notificationManager.notify(
                    RESULT_NOTIFICATION_ID,
                    buildResultNotification(
                        title = getString(R.string.notif_title_done),
                        text = "Загрузочная флешка (${request.scheme.shortLabel}) успешно создана!",
                    ),
                )
            } catch (_: CancellationException) {
                FlashCoordinator.appendLog(LogLevel.WARN, "Операция записи остановлена пользователем.")
                FlashCoordinator.updateProgress(
                    FlashProgress(stage = FlashStage.CANCELLED, overallProgress = 0f),
                )
            } catch (e: Throwable) {
                val msg = e.message ?: "Неизвестная ошибка записи USB"
                FlashCoordinator.appendLog(LogLevel.ERROR, "Сбой: $msg")
                FlashCoordinator.updateProgress(
                    FlashProgress(
                        stage = FlashStage.FAILED,
                        overallProgress = FlashCoordinator.progress.value.overallProgress,
                        errorMessage = msg,
                    ),
                )
                notificationManager.notify(
                    RESULT_NOTIFICATION_ID,
                    buildResultNotification(
                        title = getString(R.string.notif_title_error),
                        text = msg,
                    ),
                )
            } finally {
                FlashCoordinator.pendingRequest = null
                FlashCoordinator.activeJob = null
                releaseWakeLock()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }
    }

    private fun startForegroundCompat(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceCompat.startForeground(
                this,
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notif_channel_name),
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = "Прогресс записи загрузочной USB-флешки Windows"
                setShowBadge(false)
            }
            notificationManager.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(
        title: String,
        text: String,
        progressPercent: Int,
        indeterminate: Boolean,
    ): Notification {
        val openAppIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setProgress(100, progressPercent, indeterminate)
            .setContentIntent(openAppIntent)
            .build()
    }

    private fun buildResultNotification(title: String, text: String): Notification {
        val openAppIntent = PendingIntent.getActivity(
            this,
            1,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(text)
            .setAutoCancel(true)
            .setContentIntent(openAppIntent)
            .build()
    }

    private fun stageLabel(stage: FlashStage): String = when (stage) {
        FlashStage.OPENING_USB -> getString(R.string.stage_opening_usb)
        FlashStage.PARSING_ISO -> getString(R.string.stage_parsing_iso)
        FlashStage.WRITING_PARTITION_TABLE -> getString(R.string.stage_writing_table)
        FlashStage.FORMATTING_FAT32 -> getString(R.string.stage_formatting_fat32)
        FlashStage.COPYING_BOOT_FILES -> getString(R.string.stage_copying_boot)
        FlashStage.FORMATTING_EXFAT -> getString(R.string.stage_formatting_exfat)
        FlashStage.COPYING_WINDOWS_DATA -> getString(R.string.stage_copying_data)
        FlashStage.FINALIZING -> getString(R.string.stage_finalizing)
        FlashStage.COMPLETED -> getString(R.string.stage_completed)
        FlashStage.FAILED -> getString(R.string.stage_failed)
        FlashStage.CANCELLED -> getString(R.string.stage_cancelled)
        FlashStage.IDLE -> getString(R.string.stage_idle)
    }

    private fun acquireWakeLock() {
        if (wakeLock == null) {
            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "BootForge::UsbFlashWakeLock").apply {
                setReferenceCounted(false)
                acquire(60L * 60L * 1000L) // Max 60 min safety timeout
            }
        }
    }

    private fun releaseWakeLock() {
        runCatching {
            if (wakeLock?.isHeld == true) wakeLock?.release()
        }
        wakeLock = null
    }

    override fun onDestroy() {
        releaseWakeLock()
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        const val ACTION_START_FLASH = "com.aistudio.bootforge.START_FLASH"
        const val ACTION_CANCEL_FLASH = "com.aistudio.bootforge.CANCEL_FLASH"
        private const val CHANNEL_ID = "bootforge_usb_flash_channel"
        private const val NOTIFICATION_ID = 4001
        private const val RESULT_NOTIFICATION_ID = 4002
    }
}
