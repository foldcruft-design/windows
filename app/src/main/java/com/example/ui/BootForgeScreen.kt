package com.example.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.model.ByteFormatter
import com.example.model.FlashStage
import com.example.ui.theme.AmberPulse
import com.example.ui.theme.CrimsonError
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.EmeraldReady

@Composable
fun BootForgeScreen(
    viewModel: BootForgeViewModel,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val progress by viewModel.flashProgress.collectAsStateWithLifecycle()
    val logs by viewModel.consoleLogs.collectAsStateWithLifecycle()
    val context = LocalContext.current

    // SAF OpenDocument picker supporting all OEM file managers for .iso files
    val isoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            viewModel.onIsoPicked(uri)
        }
    }

    // Android 13+ notification permission launcher before starting Foreground Service
    val notifPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { _ ->
        // Proceed with flashing regardless of notification grant; UI still displays live progress
        viewModel.confirmAndStartFlash()
    }

    val controlsEnabled = !progress.isActive

    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .drawBehind {
                // Subtle radial cyan ambient glow behind the dark hardware canvas
                drawRect(color = Color(0xFF0A0F18))
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(Color(0x2200D4FF), Color.Transparent),
                        center = Offset(size.width * 0.85f, size.height * 0.08f),
                        radius = size.width * 0.75f,
                    ),
                )
            },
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
                    // Header bar
                    BootForgeHeader(stage = progress.stage)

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

    // Destructive Wipe Confirmation Dialog
    val driveToWipe = uiState.selectedDrive
    if (uiState.showConfirmDialog && driveToWipe != null) {
        AlertDialog(
            onDismissRequest = viewModel::dismissConfirmation,
            containerColor = MaterialTheme.colorScheme.surface,
            icon = {
                Icon(
                    imageVector = Icons.Filled.Warning,
                    contentDescription = null,
                    tint = AmberPulse,
                    modifier = Modifier.size(28.dp),
                )
            },
            title = {
                Text(
                    text = stringResource(R.string.confirm_dialog_title),
                    style = MaterialTheme.typography.headlineSmall,
                )
            },
            text = {
                Text(
                    text = stringResource(
                        R.string.confirm_dialog_body,
                        driveToWipe.productName,
                        ByteFormatter.formatBytes(driveToWipe.capacityBytes),
                        uiState.selectedScheme.displayName,
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            },
            confirmButton = {
                Button(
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
                    colors = ButtonDefaults.buttonColors(
                        containerColor = CrimsonError,
                        contentColor = Color.White,
                    ),
                    modifier = Modifier.testTag("confirm_wipe_button"),
                ) {
                    Text(
                        text = stringResource(R.string.confirm_dialog_proceed),
                        fontWeight = FontWeight.Bold,
                    )
                }
            },
            dismissButton = {
                TextButton(
                    onClick = viewModel::dismissConfirmation,
                    modifier = Modifier.testTag("cancel_wipe_dialog_button"),
                ) {
                    Text(stringResource(R.string.confirm_dialog_cancel))
                }
            },
        )
    }
}

@Composable
private fun BootForgeHeader(stage: FlashStage) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(13.dp))
                    .background(
                        Brush.linearGradient(
                            listOf(Color(0xFF00D4FF), Color(0xFF0284C7)),
                        ),
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Filled.Bolt,
                    contentDescription = null,
                    tint = Color(0xFF04131D),
                    modifier = Modifier.size(26.dp),
                )
            }
            Column {
                Text(
                    text = stringResource(R.string.app_name),
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = stringResource(R.string.app_subtitle),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        val (badgeText, badgeColor) = when {
            stage == FlashStage.COMPLETED -> "ГОТОВО" to EmeraldReady
            stage == FlashStage.FAILED -> "ОШИБКА" to CrimsonError
            stage != FlashStage.IDLE && stage != FlashStage.CANCELLED -> "ЗАПИСЬ" to AmberPulse
            else -> "NO ROOT" to ElectricCyan
        }
        StatusPill(text = badgeText, accent = badgeColor)
    }
}
