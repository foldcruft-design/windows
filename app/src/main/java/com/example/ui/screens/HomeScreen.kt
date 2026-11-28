package com.example.ui.screens

import android.Manifest
import android.content.ActivityNotFoundException
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Laptop
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.SettingsApplications
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.example.R
import com.example.data.ScriptGenerator
import com.example.ui.components.GlassButton
import com.example.ui.components.GlassMenuTile
import com.example.ui.components.GlassPill
import com.example.ui.glass.LiquidGlassSurface
import com.example.ui.glass.LiquidGlassTone
import com.example.ui.theme.GlassWhite
import com.example.ui.theme.InkBlack
import com.example.ui.theme.InkCharcoal
import com.example.ui.theme.InkSecondary
import com.example.util.BatFileStorage
import com.example.util.SaveScriptResult

/**
 * Главный экран ASUS Boot Helper в стиле жидкого стекла iOS 26.
 */
@Composable
fun HomeScreen(
    onOpenRufusGuide: () -> Unit,
    onOpenBiosHelp: () -> Unit,
    onOpenScriptPreview: () -> Unit,
) {
    val context = LocalContext.current
    val batContent = remember { ScriptGenerator.generateCreateUsbBat() }

    var statusBanner by remember { mutableStateOf<String?>(null) }
    var showIsoDialog by remember { mutableStateOf(false) }

    // Фоллбэк: сохранение напрямую без файлового менеджера (MediaStore.Downloads / Downloads / App folder)
    fun runDirectFallbackSave() {
        statusBanner = when (val res = BatFileStorage.saveDirectlyWithoutFileManager(context, batContent)) {
            is SaveScriptResult.SavedToDownloads ->
                context.getString(R.string.msg_script_saved_downloads, res.displayLocation)
            is SaveScriptResult.SavedToAppFolder ->
                context.getString(R.string.msg_script_saved_app_dir, res.filePath)
            is SaveScriptResult.SavedViaSaf ->
                context.getString(R.string.msg_script_saved_saf)
            is SaveScriptResult.Error -> res.message
        }
    }

    // SAF CreateDocument: выбор места сохранения через системный файловый менеджер
    val createDocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/plain"),
    ) { uri ->
        if (uri != null) {
            statusBanner = when (val res = BatFileStorage.writeToSafUri(context, uri, batContent)) {
                is SaveScriptResult.SavedViaSaf -> context.getString(R.string.msg_script_saved_saf)
                is SaveScriptResult.Error -> res.message
                else -> context.getString(R.string.msg_script_saved_saf)
            }
        }
    }

    // Запускает системный проводник, а если на устройстве нет файлового менеджера — сохраняет напрямую
    fun proceedWithSave() {
        if (BatFileStorage.hasSystemFileManager(context)) {
            try {
                createDocumentLauncher.launch(ScriptGenerator.BAT_FILE_NAME)
            } catch (_: ActivityNotFoundException) {
                runDirectFallbackSave()
            }
        } else {
            runDirectFallbackSave()
        }
    }

    // Проверка и запрос WRITE_EXTERNAL_STORAGE для Android 9 (API 28) и ниже
    val writePermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            proceedWithSave()
        } else {
            // Даже при отказе сохраняем копию в приватную папку приложения, чтобы её можно было отправить на ПК
            BatFileStorage.saveDirectlyWithoutFileManager(context, batContent)
            statusBanner = context.getString(R.string.msg_permission_denied)
        }
    }

    fun onDownloadBatClick() {
        if (BatFileStorage.hasWritePermission(context)) {
            proceedWithSave()
        } else {
            writePermissionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        }
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = Color.Transparent,
        contentWindowInsets = WindowInsets.safeDrawing,
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 680.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 14.dp)
                    .navigationBarsPadding(),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                // Шапка приложения в стиле Liquid Glass
                LiquidGlassSurface(
                    modifier = Modifier.fillMaxWidth(),
                    cornerRadius = 26.dp,
                    tone = LiquidGlassTone.LIGHT,
                    blurRadius = 5.dp,
                    refractionHeight = 16.dp,
                    refractionAmount = 24.dp,
                    shadowElevation = 12.dp,
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 15.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier.weight(1f),
                        ) {
                            LiquidGlassSurface(
                                modifier = Modifier.size(46.dp),
                                cornerRadius = 16.dp,
                                tone = LiquidGlassTone.DARK,
                                blurRadius = 3.dp,
                                refractionHeight = 10.dp,
                                refractionAmount = 16.dp,
                                shadowElevation = 6.dp,
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Laptop,
                                    contentDescription = null,
                                    tint = GlassWhite,
                                    modifier = Modifier.size(24.dp),
                                )
                            }
                            Column {
                                Text(
                                    text = stringResource(R.string.asus_helper_title),
                                    style = MaterialTheme.typography.headlineSmall,
                                    color = InkBlack,
                                )
                                Text(
                                    text = stringResource(R.string.asus_helper_subtitle),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = InkSecondary,
                                )
                            }
                        }
                        GlassPill(text = "MBR · FAT32", filled = true)
                    }
                }

                // Приветствие и обязательное предупреждение
                LiquidGlassSurface(
                    modifier = Modifier.fillMaxWidth(),
                    cornerRadius = 24.dp,
                    tone = LiquidGlassTone.ELEVATED,
                    blurRadius = 5.dp,
                    refractionHeight = 18.dp,
                    refractionAmount = 26.dp,
                    shadowElevation = 10.dp,
                    isHighlighted = true,
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Warning,
                                contentDescription = null,
                                tint = InkBlack,
                                modifier = Modifier.size(20.dp),
                            )
                            Text(
                                text = stringResource(R.string.home_greeting),
                                style = MaterialTheme.typography.titleMedium,
                                color = InkBlack,
                            )
                        }

                        Text(
                            text = stringResource(R.string.home_warning_body),
                            style = MaterialTheme.typography.bodyLarge,
                            color = InkBlack,
                            fontWeight = FontWeight.SemiBold,
                        )

                        Text(
                            text = stringResource(R.string.home_context_note),
                            style = MaterialTheme.typography.bodySmall,
                            color = InkSecondary,
                        )
                    }
                }

                // Баннер статуса после сохранения / копирования .bat файла
                AnimatedVisibility(visible = statusBanner != null) {
                    val bannerText = statusBanner ?: ""
                    LiquidGlassSurface(
                        modifier = Modifier.fillMaxWidth(),
                        cornerRadius = 22.dp,
                        tone = LiquidGlassTone.LIGHT,
                        shadowElevation = 8.dp,
                        isHighlighted = true,
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.Top,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Info,
                                    contentDescription = null,
                                    tint = InkBlack,
                                    modifier = Modifier
                                        .padding(top = 2.dp)
                                        .size(18.dp),
                                )
                                Text(
                                    text = bannerText,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = InkCharcoal,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                GlassButton(
                                    text = stringResource(R.string.btn_share_script),
                                    icon = Icons.Filled.Share,
                                    tone = LiquidGlassTone.DARK,
                                    onClick = { BatFileStorage.shareBatScript(context, batContent) },
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("banner_share_bat_button"),
                                )
                                GlassButton(
                                    text = stringResource(R.string.btn_copy_script),
                                    icon = Icons.Filled.ContentCopy,
                                    tone = LiquidGlassTone.ELEVATED,
                                    onClick = {
                                        BatFileStorage.copyToClipboard(context, ScriptGenerator.BAT_FILE_NAME, batContent)
                                        statusBanner = context.getString(R.string.msg_copied)
                                    },
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("banner_copy_bat_button"),
                                )
                            }
                        }
                    }
                }

                // Основные функции приложения (4 главные плитки + предпросмотр скрипта)
                GlassMenuTile(
                    title = stringResource(R.string.btn_rufus_guide),
                    subtitle = stringResource(R.string.btn_rufus_guide_sub),
                    icon = Icons.Filled.MenuBook,
                    onClick = onOpenRufusGuide,
                    modifier = Modifier.testTag("rufus_guide_button"),
                )

                GlassMenuTile(
                    title = stringResource(R.string.btn_download_bat),
                    subtitle = stringResource(R.string.btn_download_bat_sub),
                    icon = Icons.Filled.Download,
                    emphasized = true,
                    onClick = ::onDownloadBatClick,
                    modifier = Modifier.testTag("download_bat_button"),
                )

                GlassMenuTile(
                    title = stringResource(R.string.btn_bios_help),
                    subtitle = stringResource(R.string.btn_bios_help_sub),
                    icon = Icons.Filled.SettingsApplications,
                    onClick = onOpenBiosHelp,
                    modifier = Modifier.testTag("bios_help_button"),
                )

                GlassMenuTile(
                    title = stringResource(R.string.btn_download_iso),
                    subtitle = stringResource(R.string.btn_download_iso_sub),
                    icon = Icons.Filled.Public,
                    onClick = { showIsoDialog = true },
                    modifier = Modifier.testTag("download_iso_button"),
                )

                GlassButton(
                    text = stringResource(R.string.btn_preview_script),
                    icon = Icons.Filled.Code,
                    tone = LiquidGlassTone.LIGHT,
                    onClick = onOpenScriptPreview,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("preview_script_button"),
                )

                Spacer(Modifier.height(92.dp))
            }
        }
    }

    // Стеклянный диалог выбора официальной страницы загрузки ISO (Windows / Linux / Rufus)
    if (showIsoDialog) {
        Dialog(onDismissRequest = { showIsoDialog = false }) {
            LiquidGlassSurface(
                modifier = Modifier.fillMaxWidth(),
                cornerRadius = 28.dp,
                tone = LiquidGlassTone.ELEVATED,
                blurRadius = 6.dp,
                refractionHeight = 18.dp,
                refractionAmount = 26.dp,
                shadowElevation = 20.dp,
            ) {
                Column(
                    modifier = Modifier.padding(22.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        text = stringResource(R.string.iso_dialog_title),
                        style = MaterialTheme.typography.titleMedium,
                        color = InkBlack,
                    )
                    Text(
                        text = stringResource(R.string.iso_dialog_body),
                        style = MaterialTheme.typography.bodySmall,
                        color = InkSecondary,
                    )

                    GlassButton(
                        text = stringResource(R.string.iso_option_windows),
                        tone = LiquidGlassTone.DARK,
                        onClick = {
                            showIsoDialog = false
                            if (!BatFileStorage.openUrlSafely(context, ScriptGenerator.WINDOWS_ISO_URL)) {
                                statusBanner = context.getString(R.string.msg_no_browser)
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("open_windows_iso_button"),
                    )

                    GlassButton(
                        text = stringResource(R.string.iso_option_linux),
                        tone = LiquidGlassTone.LIGHT,
                        onClick = {
                            showIsoDialog = false
                            if (!BatFileStorage.openUrlSafely(context, ScriptGenerator.LINUX_ISO_URL)) {
                                statusBanner = context.getString(R.string.msg_no_browser)
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("open_linux_iso_button"),
                    )

                    GlassButton(
                        text = stringResource(R.string.iso_option_rufus),
                        tone = LiquidGlassTone.LIGHT,
                        onClick = {
                            showIsoDialog = false
                            if (!BatFileStorage.openUrlSafely(context, ScriptGenerator.RUFUS_URL)) {
                                statusBanner = context.getString(R.string.msg_no_browser)
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("open_rufus_site_button"),
                    )

                    Spacer(Modifier.height(2.dp))
                    GlassButton(
                        text = stringResource(R.string.action_close),
                        tone = LiquidGlassTone.ELEVATED,
                        onClick = { showIsoDialog = false },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("close_iso_dialog_button"),
                    )
                }
            }
        }
    }
}
