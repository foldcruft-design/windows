package com.example.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.model.ByteFormatter
import com.example.model.FlashStage
import com.example.ui.glass.LiquidGlassScaffoldBackdrop
import com.example.ui.glass.LiquidGlassSurface
import com.example.ui.glass.LiquidGlassTone
import com.example.ui.theme.GlassWhite
import com.example.ui.theme.InkBlack
import com.example.ui.theme.InkSecondary

@Composable
fun BootForgeScreen(
    viewModel: BootForgeViewModel,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val progress by viewModel.flashProgress.collectAsStateWithLifecycle()
    val logs by viewModel.consoleLogs.collectAsStateWithLifecycle()
    val context = LocalContext.current

    val isoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            viewModel.onIsoPicked(uri)
        }
    }

    val notifPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { _ ->
        viewModel.confirmAndStartFlash()
    }

    val controlsEnabled = !progress.isActive

    LiquidGlassScaffoldBackdrop(modifier = Modifier.fillMaxSize()) {
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = Color.Transparent,
            contentWindowInsets = WindowInsets.safeDrawing,
        ) { innerPadding ->
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            ) {
                val isExpandedLayout = maxWidth >= 820.dp

                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.TopCenter,
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = if (isExpandedLayout) 1120.dp else 680.dp)
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 16.dp, vertical = 14.dp)
                            .navigationBarsPadding(),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        BootForgeGlassHeader(stage = progress.stage)

                        if (isExpandedLayout) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(16.dp),
                                verticalAlignment = Alignment.Top,
                            ) {
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(16.dp),
                                ) {
                                    UsbDriveSection(
                                        drives = uiState.drives,
                                        selectedDriveId = uiState.selectedDrive?.deviceId,
                                        isScanning = uiState.isScanningUsb,
                                        controlsEnabled = controlsEnabled,
                                        onRefresh = viewModel::refreshUsbDrives,
                                        onSelectDrive = viewModel::selectDrive,
                                        onGrantPermission = viewModel::requestUsbPermission,
                                    )
                                    IsoSelectorSection(
                                        selectedIso = uiState.selectedIso,
                                        isAnalyzing = uiState.isAnalyzingIso,
                                        isoError = uiState.isoError,
                                        controlsEnabled = controlsEnabled,
                                        onPickIso = { isoPickerLauncher.launch(arrayOf("*/*")) },
                                    )
                                }
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(16.dp),
                                ) {
                                    PartitionSchemeSection(
                                        selectedScheme = uiState.selectedScheme,
                                        previewPlan = uiState.previewPartitionPlan,
                                        controlsEnabled = controlsEnabled,
                                        onSelectScheme = viewModel::selectScheme,
                                    )
                                    FlashProgressPanel(
                                        progress = progress,
                                        canStartFlash = uiState.canStartFlash,
                                        onStartClick = viewModel::requestFlashConfirmation,
                                        onCancelClick = viewModel::cancelFlash,
                                        onResetClick = viewModel::resetAfterCompletion,
                                    )
                                    DiagnosticConsoleCard(
                                        logs = logs,
                                        expanded = uiState.showConsole,
                                        onToggle = viewModel::toggleConsole,
                                    )
                                }
                            }
                        } else {
                            UsbDriveSection(
                                drives = uiState.drives,
                                selectedDriveId = uiState.selectedDrive?.deviceId,
                                isScanning = uiState.isScanningUsb,
                                controlsEnabled = controlsEnabled,
                                onRefresh = viewModel::refreshUsbDrives,
                                onSelectDrive = viewModel::selectDrive,
                                onGrantPermission = viewModel::requestUsbPermission,
                            )
                            IsoSelectorSection(
                                selectedIso = uiState.selectedIso,
                                isAnalyzing = uiState.isAnalyzingIso,
                                isoError = uiState.isoError,
                                controlsEnabled = controlsEnabled,
                                onPickIso = { isoPickerLauncher.launch(arrayOf("*/*")) },
                            )
                            PartitionSchemeSection(
                                selectedScheme = uiState.selectedScheme,
                                previewPlan = uiState.previewPartitionPlan,
                                controlsEnabled = controlsEnabled,
                                onSelectScheme = viewModel::selectScheme,
                            )
                            FlashProgressPanel(
                                progress = progress,
                                canStartFlash = uiState.canStartFlash,
                                onStartClick = viewModel::requestFlashConfirmation,
                                onCancelClick = viewModel::cancelFlash,
                                onResetClick = viewModel::resetAfterCompletion,
                            )
                            DiagnosticConsoleCard(
                                logs = logs,
                                expanded = uiState.showConsole,
                                onToggle = viewModel::toggleConsole,
                            )
                        }

                        Spacer(Modifier.height(12.dp))
                    }
                }
            }
        }
    }

    // Liquid Glass Destructive Wipe Confirmation Dialog
    val driveToWipe = uiState.selectedDrive
    if (uiState.showConfirmDialog && driveToWipe != null) {
        Dialog(onDismissRequest = viewModel::dismissConfirmation) {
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
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Warning,
                            contentDescription = null,
                            tint = InkBlack,
                            modifier = Modifier.size(24.dp),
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
                            uiState.selectedScheme.displayName,
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = InkSecondary,
                    )

                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        GlassActionButton(
                            text = stringResource(R.string.confirm_dialog_proceed),
                            tone = LiquidGlassTone.DARK,
                            onClick = {
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                                    ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
                                    PackageManager.PERMISSION_GRANTED
                                ) {
                                    notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                } else {
                                    viewModel.confirmAndStartFlash()
                                }
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("confirm_wipe_button"),
                        )
                        GlassActionButton(
                            text = stringResource(R.string.confirm_dialog_cancel),
                            tone = LiquidGlassTone.LIGHT,
                            onClick = viewModel::dismissConfirmation,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("cancel_wipe_dialog_button"),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun BootForgeGlassHeader(stage: FlashStage) {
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
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.weight(1f),
            ) {
                LiquidGlassSurface(
                    modifier = Modifier.size(44.dp),
                    cornerRadius = 15.dp,
                    tone = LiquidGlassTone.DARK,
                    blurRadius = 3.dp,
                    refractionHeight = 10.dp,
                    refractionAmount = 16.dp,
                    shadowElevation = 6.dp,
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Filled.Bolt,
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
                        text = stringResource(R.string.app_subtitle),
                        style = MaterialTheme.typography.labelSmall,
                        color = InkSecondary,
                    )
                }
            }

            val (badgeText, filled) = when {
                stage == FlashStage.COMPLETED -> "ГОТОВО" to true
                stage == FlashStage.FAILED -> "ОШИБКА" to true
                stage != FlashStage.IDLE && stage != FlashStage.CANCELLED -> "ЗАПИСЬ" to true
                else -> "NO ROOT" to false
            }
            MonochromePill(text = badgeText, filled = filled)
        }
    }
}
