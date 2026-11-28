package com.example.util

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.example.data.ScriptGenerator
import java.io.File
import java.io.IOException

/**
 * Результат сохранения файла create_usb.bat на устройство.
 */
sealed class SaveScriptResult {
    data class SavedViaSaf(val uri: Uri) : SaveScriptResult()
    data class SavedToDownloads(val displayLocation: String) : SaveScriptResult()
    data class SavedToAppFolder(val filePath: String) : SaveScriptResult()
    data class Error(val message: String) : SaveScriptResult()
}

/**
 * Утилита сохранения create_usb.bat, проверки разрешений на запись в память,
 * фоллбэка при отсутствии файлового менеджера, шаринга файла и открытия ссылок в браузере.
 */
object BatFileStorage {

    /**
     * Проверяет, требуется ли runtime-разрешение WRITE_EXTERNAL_STORAGE.
     * На Android 10+ (API 29+) используется Scoped Storage (MediaStore / SAF), разрешение не требуется.
     */
    fun needsLegacyWritePermission(): Boolean = Build.VERSION.SDK_INT <= Build.VERSION_CODES.P

    /**
     * Возвращает true, если у приложения есть право записи (или версия Android >= 10).
     */
    fun hasWritePermission(context: Context): Boolean {
        if (!needsLegacyWritePermission()) return true
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.WRITE_EXTERNAL_STORAGE,
        ) == PackageManager.PERMISSION_GRANTED
    }

    /**
     * Проверяет, установлен ли в системе файловый менеджер / DocumentsUI для ACTION_CREATE_DOCUMENT.
     */
    fun hasSystemFileManager(context: Context): Boolean {
        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "text/plain"
            putExtra(Intent.EXTRA_TITLE, ScriptGenerator.BAT_FILE_NAME)
        }
        return intent.resolveActivity(context.packageManager) != null
    }

    /**
     * Записывает скрипт в Uri, выбранный пользователем через системный файловый менеджер (SAF).
     */
    fun writeToSafUri(context: Context, uri: Uri, content: String): SaveScriptResult {
        return try {
            context.contentResolver.openOutputStream(uri, "wt")?.use { out ->
                out.write(content.toByteArray(Charsets.UTF_8))
                out.flush()
            } ?: throw IOException("Не удалось открыть поток записи для выбранного файла")
            SaveScriptResult.SavedViaSaf(uri)
        } catch (e: Exception) {
            SaveScriptResult.Error(e.message ?: "Ошибка записи через системный проводник")
        }
    }

    /**
     * Прямое сохранение create_usb.bat без файлового менеджера:
     * 1. Android 10+ (API 29+): MediaStore.Downloads -> Downloads/create_usb.bat (без разрешений).
     * 2. Android 7-9 (API 24-28): публичная папка Downloads (если выдано WRITE_EXTERNAL_STORAGE).
     * 3. Фоллбэк: папка приложения Android/data/.../files/Download/create_usb.bat.
     */
    fun saveDirectlyWithoutFileManager(context: Context, content: String): SaveScriptResult {
        val bytes = content.toByteArray(Charsets.UTF_8)

        // Вариант 1: Android 10+ (Scoped Storage -> MediaStore.Downloads)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                val resolver = context.contentResolver
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, ScriptGenerator.BAT_FILE_NAME)
                    put(MediaStore.Downloads.MIME_TYPE, "text/plain")
                    put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                    put(MediaStore.Downloads.IS_PENDING, 1)
                }
                val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                if (uri != null) {
                    resolver.openOutputStream(uri)?.use { out ->
                        out.write(bytes)
                        out.flush()
                    }
                    values.clear()
                    values.put(MediaStore.Downloads.IS_PENDING, 0)
                    resolver.update(uri, values, null, null)
                    return SaveScriptResult.SavedToDownloads("Download/${ScriptGenerator.BAT_FILE_NAME}")
                }
            } catch (_: Exception) {
                // Переходим к запасному варианту в памяти приложения
            }
        } else if (hasWritePermission(context)) {
            // Вариант 2: Android 7-9 с выданным WRITE_EXTERNAL_STORAGE
            try {
                @Suppress("DEPRECATION")
                val downloadsDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                if (downloadsDir != null) {
                    if (!downloadsDir.exists()) downloadsDir.mkdirs()
                    val target = File(downloadsDir, ScriptGenerator.BAT_FILE_NAME)
                    target.writeBytes(bytes)
                    return SaveScriptResult.SavedToDownloads(target.absolutePath)
                }
            } catch (_: Exception) {
                // Переходим к запасному варианту в памяти приложения
            }
        }

        // Вариант 3: Надёжный фоллбэк в собственную директорию приложения (всегда доступен без разрешений)
        return try {
            val appDir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: context.filesDir
            if (!appDir.exists()) appDir.mkdirs()
            val target = File(appDir, ScriptGenerator.BAT_FILE_NAME)
            target.writeBytes(bytes)
            SaveScriptResult.SavedToAppFolder(target.absolutePath)
        } catch (e: Exception) {
            SaveScriptResult.Error(e.message ?: "Не удалось сохранить файл create_usb.bat")
        }
    }

    /**
     * Подготавливает временный файл в кеше и открывает системный диалог "Поделиться"
     * (удобно перекинуть create_usb.bat на ПК через Telegram, Bluetooth или почту).
     */
    fun shareBatScript(context: Context, content: String): Boolean {
        return try {
            val scriptsDir = File(context.cacheDir, "scripts").apply { mkdirs() }
            val file = File(scriptsDir, ScriptGenerator.BAT_FILE_NAME)
            file.writeText(content, Charsets.UTF_8)

            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                file,
            )
            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, ScriptGenerator.BAT_FILE_NAME)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val chooser = Intent.createChooser(sendIntent, "Отправить create_usb.bat на ПК").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(chooser)
            true
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Копирует текст в буфер обмена.
     */
    fun copyToClipboard(context: Context, label: String, text: String) {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText(label, text))
    }

    /**
     * Безопасно открывает URL в браузере; если браузер не установлен — копирует ссылку в буфер обмена.
     */
    fun openUrlSafely(context: Context, url: String): Boolean {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return try {
            context.startActivity(intent)
            true
        } catch (_: ActivityNotFoundException) {
            copyToClipboard(context, "URL", url)
            false
        }
    }
}
