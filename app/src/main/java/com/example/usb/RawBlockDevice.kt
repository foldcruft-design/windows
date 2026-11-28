package com.example.usb

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbInterface
import android.hardware.usb.UsbManager
import android.os.Build
import androidx.core.content.ContextCompat
import com.example.model.UsbDriveInfo
import me.jahnen.libaums.core.UsbMassStorageDevice
import me.jahnen.libaums.core.driver.BlockDeviceDriver
import me.jahnen.libaums.core.driver.BlockDeviceDriverFactory
import me.jahnen.libaums.core.usb.UsbCommunication
import me.jahnen.libaums.core.usb.UsbCommunicationFactory
import java.io.Closeable
import java.io.IOException
import java.nio.ByteBuffer

/**
 * Block-level storage abstraction (512B/4KB LBA sectors) used by partition & filesystem writers.
 */
interface RawBlockDevice : Closeable {
    val blockSize: Int
    val blockCount: Long
    val capacityBytes: Long
        get() = blockCount * blockSize.toLong()

    @Throws(IOException::class)
    fun readBlocks(startBlock: Long, buffer: ByteBuffer)

    @Throws(IOException::class)
    fun writeBlocks(startBlock: Long, buffer: ByteBuffer)

    fun sync() = Unit
}

/**
 * Direct USB Mass Storage (SCSI Bulk-Only Transport) block device powered by libaums + Android UsbManager.
 *
 * Bypasses partition-table mounting in UsbMassStorageDevice.init() so it works even on raw,
 * unformatted, corrupted, or exFAT/NTFS drives without root permissions.
 */
class LibaumsBlockDevice private constructor(
    private val usbCommunication: UsbCommunication,
    private val driver: BlockDeviceDriver,
) : RawBlockDevice {

    override val blockSize: Int = driver.blockSize
    override val blockCount: Long = driver.blocks

    // 128 sectors (64 KiB on 512B drives) keeps each SCSI WRITE(10) well within Android USB bulk limits
    private val maxBlocksPerTransfer: Int = (65536 / blockSize).coerceAtLeast(1)

    @Throws(IOException::class)
    override fun readBlocks(startBlock: Long, buffer: ByteBuffer) {
        val totalBytes = buffer.remaining()
        if (totalBytes == 0) return
        require(totalBytes % blockSize == 0) {
            "Размер чтения ($totalBytes) должен быть кратен размеру сектора ($blockSize)"
        }
        val totalBlocks = totalBytes / blockSize
        var doneBlocks = 0
        val originalLimit = buffer.limit()

        while (doneBlocks < totalBlocks) {
            val chunkBlocks = minOf(maxBlocksPerTransfer, totalBlocks - doneBlocks)
            val chunkBytes = chunkBlocks * blockSize
            val chunkStartPos = buffer.position()
            buffer.limit(chunkStartPos + chunkBytes)
            withRetry("чтения LBA ${startBlock + doneBlocks}") {
                buffer.position(chunkStartPos)
                driver.read(startBlock + doneBlocks, buffer)
            }
            buffer.limit(originalLimit)
            doneBlocks += chunkBlocks
        }
    }

    @Throws(IOException::class)
    override fun writeBlocks(startBlock: Long, buffer: ByteBuffer) {
        val totalBytes = buffer.remaining()
        if (totalBytes == 0) return
        require(totalBytes % blockSize == 0) {
            "Размер записи ($totalBytes) должен быть кратен размеру сектора ($blockSize)"
        }
        val totalBlocks = totalBytes / blockSize
        var doneBlocks = 0
        val originalLimit = buffer.limit()

        while (doneBlocks < totalBlocks) {
            val chunkBlocks = minOf(maxBlocksPerTransfer, totalBlocks - doneBlocks)
            val chunkBytes = chunkBlocks * blockSize
            val chunkStartPos = buffer.position()
            buffer.limit(chunkStartPos + chunkBytes)
            withRetry("записи LBA ${startBlock + doneBlocks}") {
                buffer.position(chunkStartPos)
                driver.write(startBlock + doneBlocks, buffer)
            }
            buffer.limit(originalLimit)
            doneBlocks += chunkBlocks
        }
    }

    private inline fun withRetry(opName: String, action: () -> Unit) {
        var lastError: Exception? = null
        for (attempt in 1..3) {
            try {
                action()
                return
            } catch (e: Exception) {
                lastError = e
                if (attempt < 3) {
                    Thread.sleep(60L * attempt)
                }
            }
        }
        throw IOException("Ошибка USB SCSI при $opName: ${lastError?.message}", lastError)
    }

    override fun close() {
        runCatching { usbCommunication.close() }
    }

    companion object {
        private const val SUBCLASS_SCSI = 6
        private const val PROTOCOL_BULK_ONLY = 0x50

        @Throws(IOException::class)
        fun open(usbManager: UsbManager, usbDevice: UsbDevice): LibaumsBlockDevice {
            if (!usbManager.hasPermission(usbDevice)) {
                throw IOException("Нет разрешения Android USB Host для устройства ${usbDevice.deviceName}")
            }

            val endpoints = findMassStorageInterface(usbDevice)
                ?: throw IOException("Устройство не поддерживает стандарт USB Mass Storage Bulk-Only (BOT)")

            val comm = UsbCommunicationFactory.createUsbCommunication(
                usbManager = usbManager,
                usbDevice = usbDevice,
                usbInterface = endpoints.usbInterface,
                outEndpoint = endpoints.outEndpoint,
                inEndpoint = endpoints.inEndpoint,
            )

            try {
                val driver = BlockDeviceDriverFactory.createBlockDevice(comm, lun = 0.toByte())
                driver.init()
                if (driver.blockSize <= 0 || driver.blocks <= 0L) {
                    throw IOException("USB-накопитель вернул нулевой размер (возможно, не вставлена карта памяти)")
                }
                return LibaumsBlockDevice(comm, driver)
            } catch (e: Exception) {
                runCatching { comm.close() }
                throw if (e is IOException) e else IOException("Ошибка инициализации SCSI: ${e.message}", e)
            }
        }

        data class MassStorageEndpoints(
            val usbInterface: UsbInterface,
            val outEndpoint: UsbEndpoint,
            val inEndpoint: UsbEndpoint,
        )

        fun findMassStorageInterface(device: UsbDevice): MassStorageEndpoints? {
            var fallback: MassStorageEndpoints? = null
            for (i in 0 until device.interfaceCount) {
                val intf = device.getInterface(i)
                if (intf.interfaceClass != UsbConstants.USB_CLASS_MASS_STORAGE) continue

                var outEp: UsbEndpoint? = null
                var inEp: UsbEndpoint? = null
                for (e in 0 until intf.endpointCount) {
                    val ep = intf.getEndpoint(e)
                    if (ep.type == UsbConstants.USB_ENDPOINT_XFER_BULK) {
                        if (ep.direction == UsbConstants.USB_DIR_OUT && outEp == null) {
                            outEp = ep
                        } else if (ep.direction == UsbConstants.USB_DIR_IN && inEp == null) {
                            inEp = ep
                        }
                    }
                }
                if (outEp != null && inEp != null) {
                    val pair = MassStorageEndpoints(intf, outEp, inEp)
                    if (intf.interfaceSubclass == SUBCLASS_SCSI && intf.interfaceProtocol == PROTOCOL_BULK_ONLY) {
                        return pair
                    }
                    if (fallback == null) fallback = pair
                }
            }
            return fallback
        }
    }
}

/**
 * Discovers OTG USB Mass Storage devices, manages Android USB Host permissions safely on API 24-36,
 * and probes block capacity via libaums.
 */
class UsbDriveManager(private val context: Context) {

    private val usbManager = context.getSystemService(Context.USB_SERVICE) as UsbManager

    fun scanDrives(): List<UsbDriveInfo> {
        val seenIds = LinkedHashSet<Int>()
        val usbDevices = mutableListOf<UsbDevice>()

        // Primary discovery via libaums
        runCatching {
            UsbMassStorageDevice.getMassStorageDevices(context).forEach { msd ->
                if (seenIds.add(msd.usbDevice.deviceId)) {
                    usbDevices.add(msd.usbDevice)
                }
            }
        }

        // Secondary discovery directly via Android UsbManager (catches raw/exFAT drives too)
        usbManager.deviceList.values.forEach { dev ->
            if (LibaumsBlockDevice.findMassStorageInterface(dev) != null && seenIds.add(dev.deviceId)) {
                usbDevices.add(dev)
            }
        }

        return usbDevices.map { device ->
            val hasPerm = usbManager.hasPermission(device)
            var capacity = 0L
            var blockSize = 512
            var blockCount = 0L

            if (hasPerm) {
                runCatching {
                    LibaumsBlockDevice.open(usbManager, device).use { blockDev ->
                        capacity = blockDev.capacityBytes
                        blockSize = blockDev.blockSize
                        blockCount = blockDev.blockCount
                    }
                }
            }

            val cleanProduct = device.productName?.trim().takeUnless { it.isNullOrEmpty() }
                ?: "USB Flash Drive"
            val cleanMfg = device.manufacturerName?.trim().takeUnless { it.isNullOrEmpty() }
                ?: "USB Mass Storage"

            UsbDriveInfo(
                deviceId = device.deviceId,
                deviceName = device.deviceName,
                productName = cleanProduct,
                manufacturerName = cleanMfg,
                vendorId = device.vendorId,
                productId = device.productId,
                hasPermission = hasPerm,
                capacityBytes = capacity,
                blockSize = blockSize,
                blockCount = blockCount,
                usbDevice = device,
            )
        }
    }

    fun requestPermission(device: UsbDevice) {
        val intent = Intent(ACTION_USB_PERMISSION).setPackage(context.packageName)
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        } else {
            PendingIntent.FLAG_UPDATE_CURRENT
        }
        val pendingIntent = PendingIntent.getBroadcast(context, device.deviceId, intent, flags)
        usbManager.requestPermission(device, pendingIntent)
    }

    fun registerUsbReceivers(
        onDevicesChanged: () -> Unit,
        onPermissionResult: (UsbDevice?, Boolean) -> Unit,
    ): () -> Unit {
        val permReceiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                if (intent?.action != ACTION_USB_PERMISSION) return
                val device = getUsbDeviceExtra(intent)
                val granted = intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)
                onPermissionResult(device, granted)
            }
        }

        val attachDetachReceiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                when (intent?.action) {
                    UsbManager.ACTION_USB_DEVICE_ATTACHED,
                    UsbManager.ACTION_USB_DEVICE_DETACHED,
                    -> onDevicesChanged()
                }
            }
        }

        ContextCompat.registerReceiver(
            context,
            permReceiver,
            IntentFilter(ACTION_USB_PERMISSION),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )

        val hwFilter = IntentFilter().apply {
            addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
            addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
        }
        ContextCompat.registerReceiver(
            context,
            attachDetachReceiver,
            hwFilter,
            ContextCompat.RECEIVER_EXPORTED,
        )

        return {
            runCatching { context.unregisterReceiver(permReceiver) }
            runCatching { context.unregisterReceiver(attachDetachReceiver) }
        }
    }

    @Suppress("DEPRECATION")
    private fun getUsbDeviceExtra(intent: Intent): UsbDevice? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
        } else {
            intent.getParcelableExtra(UsbManager.EXTRA_DEVICE)
        }
    }

    companion object {
        const val ACTION_USB_PERMISSION = "com.aistudio.bootforge.action.USB_PERMISSION"
    }
}
