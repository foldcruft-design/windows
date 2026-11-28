package com.example.iso

import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import java.io.Closeable
import java.io.FileInputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.channels.FileChannel

/**
 * Random-access 64-bit byte source allowing streaming ISO9660/UDF parsing
 * directly from Storage Access Framework (SAF) URIs without extracting to internal storage.
 */
interface RandomAccessSource : Closeable {
    val size: Long
    fun readAt(offset: Long, dest: ByteArray, destOffset: Int = 0, length: Int = dest.size - destOffset): Int
}

class SafRandomAccessSource private constructor(
    private val pfd: ParcelFileDescriptor,
    private val fis: FileInputStream,
    private val channel: FileChannel,
    override val size: Long,
) : RandomAccessSource {

    override fun readAt(offset: Long, dest: ByteArray, destOffset: Int, length: Int): Int {
        if (length <= 0 || offset >= size) return 0
        val toRead = minOf(length.toLong(), size - offset).toInt()
        val buffer = ByteBuffer.wrap(dest, destOffset, toRead)
        var totalRead = 0
        var pos = offset
        while (totalRead < toRead) {
            val n = channel.read(buffer, pos)
            if (n <= 0) break
            totalRead += n
            pos += n
        }
        return totalRead
    }

    override fun close() {
        runCatching { channel.close() }
        runCatching { fis.close() }
        runCatching { pfd.close() }
    }

    companion object {
        @Throws(IOException::class)
        fun open(context: Context, uri: Uri): SafRandomAccessSource {
            val pfd = context.contentResolver.openFileDescriptor(uri, "r")
                ?: throw IOException("Не удалось открыть ISO-файл через SAF (ParcelFileDescriptor == null)")
            val fis = FileInputStream(pfd.fileDescriptor)
            val channel = fis.channel
            val statSize = pfd.statSize
            val channelSize = runCatching { channel.size() }.getOrDefault(-1L)
            val actualSize = when {
                channelSize > 0L -> channelSize
                statSize > 0L -> statSize
                else -> throw IOException("Не удалось определить размер ISO-образа")
            }
            return SafRandomAccessSource(pfd, fis, channel, actualSize)
        }
    }
}

class ByteArrayRandomAccessSource(private val data: ByteArray) : RandomAccessSource {
    override val size: Long get() = data.size.toLong()

    override fun readAt(offset: Long, dest: ByteArray, destOffset: Int, length: Int): Int {
        if (offset < 0L || offset >= data.size || length <= 0) return 0
        val available = minOf(length.toLong(), data.size.toLong() - offset).toInt()
        System.arraycopy(data, offset.toInt(), dest, destOffset, available)
        return available
    }

    override fun close() = Unit
}
