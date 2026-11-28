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
import android.net.Uri
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.engine.BootableUsbFlasher
import com.example.iso.SafRandomAccessSource
import com.example.model.ByteFormatter
import com.example.model.FlashProgress
import com.example.model.FlashStage
import com.example.model.LogLevel
import com.example.model.PartitionScheme
import com.example.usb.LibaumsBlockDevice
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Foreground Service (dataSync) executing long-running USB SCSI flashing with a PARTIAL_WAKE_LOCK
 * and live notification progress updates so Android does not kill the transfer if the screen locks.
 */
class UsbFlashForegroundService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var activeJob: Job? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var lastNotifUpdateMs: Long = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_CANCEL -> {
                FlashCoordinator.requestCancel()
                return START_NOT_STICKY
            }

            ACTION_START_FLASH -> {
                if (activeJob?.isActive == true) {
                    FlashCoordinator.appendLog(LogLevel.WARN, "Запись уже выполняется")
                    return START_NOT_STICKY
                }
                val deviceId = intent.getIntExtra(EXTRA_DEVICE_ID, -1)
                val isoUriStr = intent.getStringExtra(EXTRA_ISO_URI)
                val schemeName = intent.getStringExtra(EXTRA_SCHEME) ?: PartitionScheme.GPT_UEFI.name
                val scheme = runCatching { PartitionScheme.valueOf(schemeName) }.getOrDefault(PartitionScheme.GPT_UEFI)

                if (deviceId == -1 || isoUriStr.isNullOrBlank()) {
                    stopSelf()
                    return START_NOT_STICKY
                }

                startForegroundCompat(
                    buildNotification(
                        title = getString(R.string.notif_title_flashing),
                        body = getString(R.string.stage_opening_usb),
                        progressPercent = 0,
                        indeterminate = true,
                        ongoing = true,
                    ),
                )

                FlashCoordinator.resetForNewJob()
                acquireWakeLock()

                activeJob = serviceScope.launch {
                    runFlashPipeline(deviceId, Uri.parse(isoUriStr), scheme)
                }
            }
        }
        return START_NOT_STICKY
    }

    private fun runFlashPipeline(deviceId: Int, isoUri: Uri, scheme: PartitionScheme) {
        try {
            val usbManager = getSystemService(Context.USB_SERVICE) as UsbManager
            val usbDevice = usbManager.deviceList.values.firstOrNull { it.deviceId == deviceId }
                ?: throw IllegalStateException("USB-накопитель отключён или не найден")

            FlashCoordinator.appendLog(
                LogLevel.INFO,
                "Открытие USB SCSI: ${usbDevice.productName ?: usbDevice.deviceName}",
            )

            LibaumsBlockDevice.open(usbManager, usbDevice).use { blockDevice ->
                SafRandomAccessSource.open(this@UsbFlashForegroundService, isoUri).use { isoSource ->
                    val flasher = BootableUsbFlasher(
                        onProgress = { progress ->
                            FlashCoordinator.updateProgress(progress)
                            maybeUpdateNotification(progress)
                        },
                        onLog = { level, msg ->
                            FlashCoordinator.appendLog(level, msg)
                        },
                        isCancelled = { FlashCoordinator.isCancelRequested() },
                    )
                    flasher.flash(isoSource, blockDevice, scheme)
                }
            }

            postFinalNotification(
                title = getString(R.string.notif_title_done),
                body = getString(R.string.stage_completed),
            )
        } catch (_: CancellationException) {
            FlashCoordinator.updateProgress(
                FlashProgress(stage = FlashStage.CANCELLED, overallProgress = 0f),
            )
            FlashCoordinator.appendLog(LogLevel.WARN, "Запись остановлена пользователем")
        } catch (e: Exception) {
            val msg = e.message ?: "Неизвестная ошибка записи USB"
            FlashCoordinator.updateProgress(
                FlashProgress(
                    stage = FlashStage.FAILED,
                    overallProgress = FlashCoordinator.progress.value.overallProgress,
                    errorMessage = msg,
                ),
            )
            FlashCoordinator.appendLog(LogLevel.ERROR, msg)
            postFinalNotification(
                title = getString(R.string.notif_title_error),
                body = msg,
            )
        } finally {
            releaseWakeLock()
            stopForeground(STOP_FOREGROUND_DETACH)
            stopSelf()
        }
    }

    private fun maybeUpdateNotification(progress: FlashProgress) {
        val now = System.currentTimeMillis()
        if (now - lastNotifUpdateMs < 900L && progress.stage != FlashStage.COMPLETED) return
        lastNotifUpdateMs = now

        val pct = (progress.overallProgress * 100f).toInt().coerceIn(0, 100)
        val speedText = if (progress.speedBytesPerSec > 0L) {
            "${ByteFormatter.formatBytes(progress.speedBytesPerSec)}/с"
        } else {
            ""
        }
        val body = buildString {
            append("$pct%")
            if (speedText.isNotEmpty()) append(" · $speedText")
            if (progress.currentFile.isNotEmpty()) append(" · ${progress.currentFile.substringAfterLast('/')}")
        }

        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(
            NOTIFICATION_ID,
            buildNotification(
                title = getString(R.string.notif_title_flashing),
                body = body,
                progressPercent = pct,
                indeterminate = pct == 0,
                ongoing = true,
            ),
        )
    }

    private fun postFinalNotification(title: String, body: String) {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(
            NOTIFICATION_ID + 1,
            buildNotification(
                title = title,
                body = body,
                progressPercent = 100,
                indeterminate = false,
                ongoing = false,
            ),
        )
    }

    private fun startForegroundCompat(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun buildNotification(
        title: String,
        body: String,
        progressPercent: Int,
        indeterminate: Boolean,
        ongoing: Boolean,
    ): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val contentPi = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(title)
            .setContentText(body)
            .setContentIntent(contentPi)
            .setOngoing(ongoing)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)

        if (ongoing) {
            builder.setProgress(100, progressPercent, indeterminate)
            val cancelIntent = Intent(this, UsbFlashForegroundService::class.java).apply {
                action = ACTION_CANCEL
            }
            val cancelPi = PendingIntent.getService(
                this,
                1,
                cancelIntent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            builder.addAction(0, getString(R.string.action_cancel_flash), cancelPi)
        } else {
            builder.setAutoCancel(true)
        }
        return builder.build()
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notif_channel_name),
                NotificationManager.IMPORTANCE_LOW,
            )
            nm.createNotificationChannel(channel)
        }
    }

    private fun acquireWakeLock() {
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "BootForge::UsbFlashWakeLock").apply {
            setReferenceCounted(false)
            acquire(60L * 60L * 1000L) // up to 60 minutes for large ISOs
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
        private const val CHANNEL_ID = "bootforge_usb_flash_channel"
        private const val NOTIFICATION_ID = 4201
        private const val ACTION_START_FLASH = "com.aistudio.bootforge.START_FLASH"
        private const val ACTION_CANCEL = "com.aistudio.bootforge.CANCEL_FLASH"
        private const val EXTRA_DEVICE_ID = "extra_device_id"
        private const val EXTRA_ISO_URI = "extra_iso_uri"
        private const val EXTRA_SCHEME = "extra_scheme"

        fun startFlash(
            context: Context,
            deviceId: Int,
            isoUri: Uri,
            scheme: PartitionScheme,
        ) {
            val intent = Intent(context, UsbFlashForegroundService::class.java).apply {
                action = ACTION_START_FLASH
                putExtra(EXTRA_DEVICE_ID, deviceId)
                putExtra(EXTRA_ISO_URI, isoUri.toString())
                putExtra(EXTRA_SCHEME, scheme.name)
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun cancelFlash(context: Context) {
            val intent = Intent(context, UsbFlashForegroundService::class.java).apply {
                action = ACTION_CANCEL
            }
            context.startService(intent)
        }
    }
}
