package com.example.ui.screens

import android.Manifest
import android.content.ActivityNotFoundException
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.ScriptGenerator
import com.example.ui.components.GlassButton
import com.example.ui.components.GlassTopBar
import com.example.ui.glass.LiquidGlassSurface
import com.example.ui.glass.LiquidGlassTone
import com.example.ui.theme.GlassMist
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.InkBlack
import com.example.ui.theme.InkCharcoal
import com.example.ui.theme.InkSecondary
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.util.BatFileStorage
import com.example.util.SaveScriptResult

/**
 * Экран просмотра содержимого create_usb.bat, разбора каждой команды diskpart
 * и быстрого сохранения / копирования / отправки файла на ПК.
 */
@Composable
fun ScriptPreviewScreen(
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val batContent = remember { ScriptGenerator.generateCreateUsbBat() }
    var statusMessage by remember { mutableStateOf<String?>(null) }

    fun saveDirect() {
        statusMessage = when (val res = BatFileStorage.saveDirectlyWithoutFileManager(context, batContent)) {
            is SaveScriptResult.SavedToDownloads ->
                context.getString(R.string.msg_script_saved_downloads, res.displayLocation)
            is SaveScriptResult.SavedToAppFolder ->
                context.getString(R.string.msg_script_saved_app_dir, res.filePath)
            is SaveScriptResult.SavedViaSaf ->
                context.getString(R.string.msg_script_saved_saf)
            is SaveScriptResult.Error -> res.message
        }
    }

    val createDocLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/plain"),
    ) { uri ->
        if (uri != null) {
            statusMessage = when (val res = BatFileStorage.writeToSafUri(context, uri, batContent)) {
                is SaveScriptResult.SavedViaSaf -> context.getString(R.string.msg_script_saved_saf)
                is SaveScriptResult.Error -> res.message
                else -> context.getString(R.string.msg_script_saved_saf)
            }
        }
    }

    fun startSave() {
        if (BatFileStorage.hasSystemFileManager(context)) {
            try {
                createDocLauncher.launch(ScriptGenerator.BAT_FILE_NAME)
            } catch (_: ActivityNotFoundException) {
                saveDirect()
            }
        } else {
            saveDirect()
        }
    }

    val permLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) startSave() else {
            BatFileStorage.saveDirectlyWithoutFileManager(context, batContent)
            statusMessage = context.getString(R.string.msg_permission_denied)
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
                GlassTopBar(
                    title = stringResource(R.string.script_screen_title),
                    subtitle = stringResource(R.string.script_screen_subtitle),
                    onBackClick = onBack,
                )

                AnimatedVisibility(visible = statusMessage != null) {
                    LiquidGlassSurface(
                        modifier = Modifier.fillMaxWidth(),
                        cornerRadius = 18.dp,
                        tone = LiquidGlassTone.ELEVATED,
                        isHighlighted = true,
                        shadowElevation = 6.dp,
                    ) {
                        Text(
                            text = statusMessage.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = InkBlack,
                            modifier = Modifier.padding(14.dp),
                        )
                    }
                }

                // Расшифровка команд diskpart
                LiquidGlassSurface(
                    modifier = Modifier.fillMaxWidth(),
                    cornerRadius = 24.dp,
                    tone = LiquidGlassTone.LIGHT,
                    shadowElevation = 10.dp,
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = "Команды diskpart внутри скрипта",
                            style = MaterialTheme.typography.titleSmall,
                            color = InkBlack,
                        )
                        HorizontalDivider(color = HairlineBorder.copy(alpha = 0.55f))
                        ScriptGenerator.diskpartSummaryCommands.forEach { (cmd, desc) ->
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = cmd,
                                    style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                                    color = InkBlack,
                                    fontWeight = FontWeight.Bold,
                                )
                                Text(
                                    text = desc,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = InkSecondary,
                                )
                            }
                        }
                    }
                }

                // Полный исходный код create_usb.bat
                LiquidGlassSurface(
                    modifier = Modifier.fillMaxWidth(),
                    cornerRadius = 24.dp,
                    tone = LiquidGlassTone.ELEVATED,
                    shadowElevation = 10.dp,
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            text = ScriptGenerator.BAT_FILE_NAME,
                            style = MaterialTheme.typography.labelMedium,
                            color = InkBlack,
                            fontWeight = FontWeight.Bold,
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(GlassMist.copy(alpha = 0.85f))
                                .border(1.dp, Color.White, RoundedCornerShape(14.dp))
                                .horizontalScroll(rememberScrollState())
                                .padding(12.dp),
                        ) {
                            Text(
                                text = batContent.trimEnd(),
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                color = InkCharcoal,
                            )
                        }
                    }
                }

                GlassButton(
                    text = stringResource(R.string.btn_download_bat),
                    icon = Icons.Filled.Download,
                    tone = LiquidGlassTone.DARK,
                    onClick = {
                        if (BatFileStorage.hasWritePermission(context)) {
                            startSave()
                        } else {
                            permLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("preview_save_bat_button"),
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    GlassButton(
                        text = stringResource(R.string.btn_copy_script),
                        icon = Icons.Filled.ContentCopy,
                        tone = LiquidGlassTone.LIGHT,
                        onClick = {
                            BatFileStorage.copyToClipboard(context, ScriptGenerator.BAT_FILE_NAME, batContent)
                            statusMessage = context.getString(R.string.msg_copied)
                        },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("preview_copy_bat_button"),
                    )
                    GlassButton(
                        text = stringResource(R.string.btn_share_script),
                        icon = Icons.Filled.Share,
                        tone = LiquidGlassTone.LIGHT,
                        onClick = { BatFileStorage.shareBatScript(context, batContent) },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("preview_share_bat_button"),
                    )
                }

                Spacer(Modifier.height(10.dp))
            }
        }
    }
}
