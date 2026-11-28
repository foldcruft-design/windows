package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.StopCircle
import androidx.compose.material.icons.filled.Usb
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
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.model.ByteFormatter
import com.example.model.FlashStage
import com.example.ui.BootForgeUiState
import com.example.ui.BootForgeViewModel
import com.example.ui.DiagnosticConsoleCard
import com.example.ui.FlashProgressCard
import com.example.ui.IsoPickerSectionCard
import com.example.ui.PartitionSchemeSectionCard
import com.example.ui.UsbDriveSectionCard
import com.example.ui.components.GlassButton
import com.example.ui.components.GlassPill
import com.example.ui.glass.LiquidGlassSurface
import com.example.ui.glass.LiquidGlassTone
import com.example.ui.theme.GlassWhite
import com.example.ui.theme.InkBlack
import com.example.ui.theme.InkSecondary

/**
 * Основная вкладка прямой записи загрузочной USB-флешки с Windows без root-прав (OTG + libaums).
 * Оформлена полностью в бело-сером стиле жидкого стекла iOS 26.
 */
@Composable
fun UsbFlasherScreen(
    viewModel: BootForgeViewModel,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current

    var showWipeConfirmDialog by remember { mutableStateOf(false) }

    // SAF OpenDocument: используем */* т.к. Android часто классифицирует .iso как application/octet-stream
    val isoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            viewModel.onIsoSelected(uri)
        }
    }

    // Android 13+ POST_NOTIFICATIONS для отображения прогресса записи в шторке
    val notifPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) {
        viewModel.startFlashing()
    }

    fun launchFlashWithNotifCheck() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                return
            }
        }
        viewModel.startFlashing()
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = Color.Transparent,
        contentWindowInsets = WindowInsets.safeDrawing,
    ) { innerPadding ->
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter,
        ) {
            val isWide = maxWidth >= 820.dp

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = if (isWide) 1080.dp else 680.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 14.dp)
                    .navigationBarsPadding(),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                // Шапка BootForge в стиле Liquid Glass
                BootForgeHeaderCard(isFlashing = state.flashProgress.isActive)

                if (isWide) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            UsbDriveSectionCard(
                                drives = state.drives,
                                selectedDeviceId = state.selectedDeviceId,
                                isBusy = state.flashProgress.isActive,
                                onRefresh = viewModel::refreshUsbDrives,
                                onSelectDrive = viewModel::selectDrive,
                                onRequestPermission = viewModel::requestUsbPermission,
                            )
                            IsoPickerSectionCard(
                                iso = state.selectedIso,
                                isAnalyzing = state.isAnalyzingIso,
                                isoError = state.isoError,
                                isBusy = state.flashProgress.isActive,
                                onPickIso = { isoPickerLauncher.launch(arrayOf("*/*")) },
                            )
                        }
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            PartitionSchemeSectionCard(
                                selectedScheme = state.partitionScheme,
                                previewPlan = state.previewPlan,
                                isBusy = state.flashProgress.isActive,
                                onSelectScheme = viewModel::selectPartitionScheme,
                            )
                            FlashControlsAndLogsBlock(
                                state = state,
                                onRequestStart = { showWipeConfirmDialog = true },
                                onCancel = viewModel::cancelFlashing,
                                onReset = viewModel::resetFlashResult,
                                onToggleConsole = viewModel::toggleConsole,
                            )
                        }
                    }
                } else {
                    UsbDriveSectionCard(
                        drives = state.drives,
                        selectedDeviceId = state.selectedDeviceId,
                        isBusy = state.flashProgress.isActive,
                        onRefresh = viewModel::refreshUsbDrives,
                        onSelectDrive = viewModel::selectDrive,
                        onRequestPermission = viewModel::requestUsbPermission,
                    )
                    IsoPickerSectionCard(
                        iso = state.selectedIso,
                        isAnalyzing = state.isAnalyzingIso,
                        isoError = state.isoError,
                        isBusy = state.flashProgress.isActive,
                        onPickIso = { isoPickerLauncher.launch(arrayOf("*/*")) },
                    )
                    PartitionSchemeSectionCard(
                        selectedScheme = state.partitionScheme,
                        previewPlan = state.previewPlan,
                        isBusy = state.flashProgress.isActive,
                        onSelectScheme = viewModel::selectPartitionScheme,
                    )
                    FlashControlsAndLogsBlock(
                        state = state,
                        onRequestStart = { showWipeConfirmDialog = true },
                        onCancel = viewModel::cancelFlashing,
                        onReset = viewModel::resetFlashResult,
                        onToggleConsole = viewModel::toggleConsole,
                    )
                }

                // Запас под парящую стеклянную панель вкладок
                Spacer(Modifier.height(92.dp))
            }
        }
    }

    // Стеклянный диалог подтверждения стирания флешки
    val driveToWipe = state.selectedDrive
    if (showWipeConfirmDialog && driveToWipe != null) {
        Dialog(onDismissRequest = { showWipeConfirmDialog = false }) {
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
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Warning,
                            contentDescription = null,
                            tint = InkBlack,
                            modifier = Modifier.size(22.dp),
                        )
                        Text(
                            text = stringResource(R.string.confirm_dialog_title),
                            style = MaterialTheme.typography.titleMedium,
                            color = InkBlack,
                        )
                    }

                    Text(
                        text = stringResource(
                            R.string.confirm_dialog_body,
                            driveToWipe.productName,
                            ByteFormatter.formatBytes(driveToWipe.capacityBytes),
                            state.partitionScheme.displayName,
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = InkSecondary,
                    )

                    Spacer(Modifier.height(4.dp))
                    GlassButton(
                        text = stringResource(R.string.confirm_dialog_proceed),
                        icon = Icons.Filled.Bolt,
                        tone = LiquidGlassTone.DARK,
                        onClick = {
                            showWipeConfirmDialog = false
                            launchFlashWithNotifCheck()
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("confirm_wipe_proceed_button"),
                    )
                    GlassButton(
                        text = stringResource(R.string.confirm_dialog_cancel),
                        tone = LiquidGlassTone.LIGHT,
                        onClick = { showWipeConfirmDialog = false },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("confirm_wipe_cancel_button"),
                    )
                }
            }
        }
    }
}

@Composable
private fun BootForgeHeaderCard(isFlashing: Boolean) {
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
                        imageVector = Icons.Filled.Usb,
                        contentDescription = null,
                        tint = GlassWhite,
                        modifier = Modifier.size(24.dp),
                    )
                }
                Column {
                    Text(
                        text = stringResource(R.string.app_name),
                        style = MaterialTheme.typography.headlineSmall,
                        color = InkBlack,
                    )
                    Text(
                        text = "Direct USB OTG · No Root · >4 ГБ",
                        style = MaterialTheme.typography.labelSmall,
                        color = InkSecondary,
                    )
                }
            }
            GlassPill(
                text = if (isFlashing) "ЗАПИСЬ" else "FAT32 + exFAT",
                filled = isFlashing,
            )
        }
    }
}

@Composable
private fun FlashControlsAndLogsBlock(
    state: BootForgeUiState,
    onRequestStart: () -> Unit,
    onCancel: () -> Unit,
    onReset: () -> Unit,
    onToggleConsole: () -> Unit,
) {
    AnimatedVisibility(visible = state.flashProgress.stage != FlashStage.IDLE) {
        FlashProgressCard(progress = state.flashProgress)
    }

    when {
        state.flashProgress.isActive -> {
            GlassButton(
                text = stringResource(R.string.action_cancel_flash),
                icon = Icons.Filled.StopCircle,
                tone = LiquidGlassTone.ELEVATED,
                onClick = onCancel,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("cancel_flash_button"),
            )
        }

        state.flashProgress.stage == FlashStage.COMPLETED -> {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                LiquidGlassSurface(
                    modifier = Modifier.fillMaxWidth(),
                    cornerRadius = 22.dp,
                    tone = LiquidGlassTone.ELEVATED,
                    shadowElevation = 8.dp,
                    isHighlighted = true,
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.CheckCircle,
                                contentDescription = null,
                                tint = InkBlack,
                                modifier = Modifier.size(20.dp),
                            )
                            Text(
                                text = stringResource(R.string.guide_card_title),
                                style = MaterialTheme.typography.titleSmall,
                                color = InkBlack,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                        Text(
                            text = stringResource(R.string.guide_card_body),
                            style = MaterialTheme.typography.bodySmall,
                            color = InkSecondary,
                        )
                    }
                }

                GlassButton(
                    text = stringResource(R.string.action_reset_done),
                    icon = Icons.Filled.CheckCircle,
                    tone = LiquidGlassTone.DARK,
                    onClick = onReset,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("reset_flash_done_button"),
                )
            }
        }

        else -> {
            GlassButton(
                text = stringResource(R.string.action_start_flash),
                icon = Icons.Filled.Bolt,
                tone = LiquidGlassTone.DARK,
                enabled = state.canStartFlash,
                onClick = onRequestStart,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("start_flash_button"),
            )
        }
    }

    DiagnosticConsoleCard(
        logs = state.logs,
        expanded = state.isConsoleExpanded,
        onToggle = onToggleConsole,
    )
}
