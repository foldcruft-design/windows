package com.example.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.DiscFull
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.Usb
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.model.ByteFormatter
import com.example.model.FlashProgress
import com.example.model.FlashStage
import com.example.model.IsoMetadata
import com.example.model.LogEntry
import com.example.model.LogLevel
import com.example.model.PartitionPlan
import com.example.model.PartitionScheme
import com.example.model.UsbDriveInfo
import com.example.ui.theme.AmberPulse
import com.example.ui.theme.CrimsonError
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.EmeraldReady
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.SlateSurfaceHigh
import java.util.Locale

@Composable
fun SectionCard(
    stepNumber: String,
    title: String,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    trailing: (@Composable () -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.7f)),
    ) {
        Column(modifier = Modifier.padding(18.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.primaryContainer,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
                    ) {
                        Text(
                            text = stepNumber,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                        )
                    }
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp),
                    )
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (trailing != null) {
                    Spacer(Modifier.width(8.dp))
                    trailing()
                }
            }
            Spacer(Modifier.height(14.dp))
            content()
        }
    }
}

@Composable
fun UsbDriveSection(
    drives: List<UsbDriveInfo>,
    selectedDriveId: Int?,
    isScanning: Boolean,
    controlsEnabled: Boolean,
    onRefresh: () -> Unit,
    onSelectDrive: (Int) -> Unit,
    onGrantPermission: (UsbDriveInfo) -> Unit,
) {
    SectionCard(
        stepNumber = "01",
        title = stringResource(R.string.section_usb_drive),
        icon = Icons.Filled.Usb,
        trailing = {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .clip(RoundedCornerShape(10.dp))
                    .clickable(enabled = controlsEnabled && !isScanning, onClick = onRefresh)
                    .testTag("refresh_usb_button"),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    if (isScanning) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(14.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Filled.Refresh,
                            contentDescription = stringResource(R.string.action_refresh_usb),
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                    Text(
                        text = "Поиск",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        },
    ) {
        if (drives.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
                    .border(
                        1.dp,
                        MaterialTheme.colorScheme.outline.copy(alpha = 0.5f),
                        RoundedCornerShape(14.dp),
                    )
                    .padding(18.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primaryContainer),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Usb,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(24.dp),
                        )
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = stringResource(R.string.usb_empty_title),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = stringResource(R.string.usb_empty_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                drives.forEach { drive ->
                    val isSelected = drive.deviceId == selectedDriveId
                    UsbDriveItemCard(
                        drive = drive,
                        isSelected = isSelected,
                        enabled = controlsEnabled,
                        onSelect = { onSelectDrive(drive.deviceId) },
                        onGrantPermission = { onGrantPermission(drive) },
                    )
                }
            }
        }
    }
}

@Composable
private fun UsbDriveItemCard(
    drive: UsbDriveInfo,
    isSelected: Boolean,
    enabled: Boolean,
    onSelect: () -> Unit,
    onGrantPermission: () -> Unit,
) {
    val borderColor = when {
        isSelected && drive.hasPermission -> MaterialTheme.colorScheme.primary
        isSelected -> AmberPulse
        else -> MaterialTheme.colorScheme.outline
    }
    val containerColor = if (isSelected) {
        MaterialTheme.colorScheme.surfaceContainerHigh
    } else {
        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
    }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = containerColor,
        border = BorderStroke(if (isSelected) 1.5.dp else 1.dp, borderColor),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(enabled = enabled, onClick = onSelect)
            .testTag("usb_drive_card_${drive.deviceId}"),
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Storage,
                        contentDescription = null,
                        tint = if (drive.hasPermission) EmeraldReady else AmberPulse,
                        modifier = Modifier.size(22.dp),
                    )
                    Column {
                        Text(
                            text = drive.productName,
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = "${drive.manufacturerName} · VID:PID ${drive.vidPidHex}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                StatusPill(
                    text = if (drive.hasPermission) {
                        stringResource(R.string.usb_ready_badge)
                    } else {
                        stringResource(R.string.usb_locked_badge)
                    },
                    accent = if (drive.hasPermission) EmeraldReady else AmberPulse,
                )
            }

            Spacer(Modifier.height(10.dp))

            if (drive.hasPermission) {
                Text(
                    text = stringResource(
                        R.string.usb_block_info,
                        ByteFormatter.formatBytes(drive.capacityBytes),
                        drive.blockSize,
                        "${drive.blockCount} LBA",
                    ),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = stringResource(R.string.usb_permission_needed),
                        style = MaterialTheme.typography.bodySmall,
                        color = AmberPulse,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(8.dp))
                    Button(
                        onClick = onGrantPermission,
                        enabled = enabled,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = AmberPulse,
                            contentColor = Color(0xFF0A0F18),
                        ),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.testTag("grant_usb_permission_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.LockOpen,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.action_grant_usb_permission),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun IsoSelectorSection(
    selectedIso: IsoMetadata?,
    isAnalyzing: Boolean,
    isoError: String?,
    controlsEnabled: Boolean,
    onPickIso: () -> Unit,
) {
    SectionCard(
        stepNumber = "02",
        title = stringResource(R.string.section_iso_image),
        icon = Icons.Filled.DiscFull,
        trailing = {
            if (selectedIso != null) {
                OutlinedButton(
                    onClick = onPickIso,
                    enabled = controlsEnabled && !isAnalyzing,
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    modifier = Modifier.testTag("change_iso_button"),
                ) {
                    Text(
                        text = stringResource(R.string.action_change_iso),
                        style = MaterialTheme.typography.labelSmall,
                    )
                }
            }
        },
    ) {
        when {
            isAnalyzing -> {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .padding(18.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(22.dp),
                        strokeWidth = 2.5.dp,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        text = stringResource(R.string.iso_analyzing),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }

            selectedIso != null -> {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                        .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f), RoundedCornerShape(14.dp))
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Verified,
                            contentDescription = null,
                            tint = ElectricCyan,
                            modifier = Modifier.size(22.dp),
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = selectedIso.displayName,
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = "Том: ${selectedIso.volumeLabel} · ${ByteFormatter.formatBytes(selectedIso.fileSizeBytes)} · ${selectedIso.totalEntries} элементов",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        StatusPill(text = selectedIso.formatLabel, accent = ElectricCyan)
                        if (selectedIso.hasUefiBootloader) {
                            StatusPill(
                                text = stringResource(R.string.iso_uefi_ok_badge),
                                accent = EmeraldReady,
                            )
                        }
                        if (selectedIso.isInstallWimOver4Gb) {
                            StatusPill(
                                text = stringResource(R.string.iso_large_wim_badge),
                                accent = AmberPulse,
                            )
                        } else if (selectedIso.installWimPath != null) {
                            StatusPill(
                                text = "${selectedIso.installWimPath.substringAfterLast('/')} (${ByteFormatter.formatBytes(selectedIso.installWimSizeBytes)})",
                                accent = EmeraldReady,
                            )
                        }
                    }
                }
            }

            else -> {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        text = stringResource(R.string.iso_empty_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Button(
                        onClick = onPickIso,
                        enabled = controlsEnabled,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .testTag("pick_iso_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.FolderOpen,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = stringResource(R.string.action_pick_iso),
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }
                }
            }
        }

        if (isoError != null) {
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.errorContainer)
                    .padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Filled.Error,
                    contentDescription = null,
                    tint = CrimsonError,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = isoError,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                )
            }
        }
    }
}

@Composable
fun PartitionSchemeSection(
    selectedScheme: PartitionScheme,
    previewPlan: PartitionPlan?,
    controlsEnabled: Boolean,
    onSelectScheme: (PartitionScheme) -> Unit,
) {
    SectionCard(
        stepNumber = "03",
        title = stringResource(R.string.section_partition_scheme),
        icon = Icons.Filled.Memory,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SchemeOptionCard(
                title = stringResource(R.string.scheme_gpt_title),
                description = stringResource(R.string.scheme_gpt_desc),
                icon = Icons.Filled.Security,
                selected = selectedScheme == PartitionScheme.GPT_UEFI,
                enabled = controlsEnabled,
                testTag = "scheme_gpt_option",
                onClick = { onSelectScheme(PartitionScheme.GPT_UEFI) },
            )
            SchemeOptionCard(
                title = stringResource(R.string.scheme_mbr_title),
                description = stringResource(R.string.scheme_mbr_desc),
                icon = Icons.Filled.Computer,
                selected = selectedScheme == PartitionScheme.MBR_BIOS,
                enabled = controlsEnabled,
                testTag = "scheme_mbr_option",
                onClick = { onSelectScheme(PartitionScheme.MBR_BIOS) },
            )

            Spacer(Modifier.height(4.dp))
            PartitionLayoutDiagram(
                scheme = selectedScheme,
                plan = previewPlan,
            )
        }
    }
}

@Composable
private fun SchemeOptionCard(
    title: String,
    description: String,
    icon: ImageVector,
    selected: Boolean,
    enabled: Boolean,
    testTag: String,
    onClick: () -> Unit,
) {
    val borderColor = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
    val bgColor = if (selected) {
        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
    } else {
        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
    }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = bgColor,
        border = BorderStroke(if (selected) 1.5.dp else 1.dp, borderColor),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .testTag(testTag),
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (selected) ElectricCyan else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .padding(top = 2.dp)
                    .size(20.dp),
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Box(
                modifier = Modifier
                    .size(20.dp)
                    .clip(CircleShape)
                    .border(
                        width = 2.dp,
                        color = if (selected) ElectricCyan else MaterialTheme.colorScheme.outline,
                        shape = CircleShape,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                if (selected) {
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .clip(CircleShape)
                            .background(ElectricCyan),
                    )
                }
            }
        }
    }
}

@Composable
private fun PartitionLayoutDiagram(
    scheme: PartitionScheme,
    plan: PartitionPlan?,
) {
    val p1Bytes = plan?.bootPartitionBytes ?: (1024L * 1024L * 1024L)
    val p2Bytes = plan?.dataPartitionBytes ?: (14L * 1024L * 1024L * 1024L)
    val total = (p1Bytes + p2Bytes).coerceAtLeast(1L)
    val p1Weight = (p1Bytes.toFloat() / total.toFloat()).coerceIn(0.24f, 0.45f)
    val p2Weight = (1f - p1Weight).coerceAtLeast(0.55f)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(Color(0xFF0D1422))
            .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f), RoundedCornerShape(14.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.partition_map_title),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = scheme.shortLabel,
                style = MaterialTheme.typography.labelSmall,
                color = ElectricCyan,
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(34.dp)
                .clip(RoundedCornerShape(8.dp)),
            horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Box(
                modifier = Modifier
                    .weight(p1Weight)
                    .fillMaxHeight()
                    .background(
                        Brush.horizontalGradient(
                            listOf(Color(0xFF0284C7), ElectricCyan),
                        ),
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "FAT32",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color(0xFF04131D),
                    fontWeight = FontWeight.Bold,
                )
            }
            Box(
                modifier = Modifier
                    .weight(p2Weight)
                    .fillMaxHeight()
                    .background(
                        Brush.horizontalGradient(
                            listOf(Color(0xFF059669), EmeraldReady),
                        ),
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "exFAT · install.wim (>4 ГБ)",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color(0xFF031A11),
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "P1: ${if (plan != null) ByteFormatter.formatBytes(plan.bootPartitionBytes) else "≥ 1.0 ГБ"} (EFI + boot.wim)",
                style = MaterialTheme.typography.labelSmall,
                color = ElectricCyan,
            )
            Text(
                text = "P2: ${if (plan != null) ByteFormatter.formatBytes(plan.dataPartitionBytes) else "Остаток"} (sources)",
                style = MaterialTheme.typography.labelSmall,
                color = EmeraldReady,
            )
        }
    }
}

@Composable
fun FlashProgressPanel(
    progress: FlashProgress,
    canStartFlash: Boolean,
    onStartClick: () -> Unit,
    onCancelClick: () -> Unit,
    onResetClick: () -> Unit,
) {
    val animatedProgress by animateFloatAsState(
        targetValue = progress.overallProgress.coerceIn(0f, 1f),
        animationSpec = spring(stiffness = 220f),
        label = "flashProgressAnim",
    )

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(
            width = if (progress.isActive || progress.stage == FlashStage.COMPLETED) 1.5.dp else 1.dp,
            color = when (progress.stage) {
                FlashStage.COMPLETED -> EmeraldReady
                FlashStage.FAILED -> CrimsonError
                FlashStage.IDLE, FlashStage.CANCELLED -> MaterialTheme.colorScheme.outline
                else -> ElectricCyan
            },
        ),
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (progress.stage != FlashStage.IDLE) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        val stageIcon = when (progress.stage) {
                            FlashStage.COMPLETED -> Icons.Filled.CheckCircle
                            FlashStage.FAILED -> Icons.Filled.Error
                            FlashStage.CANCELLED -> Icons.Filled.Warning
                            else -> Icons.Filled.Usb
                        }
                        val stageTint = when (progress.stage) {
                            FlashStage.COMPLETED -> EmeraldReady
                            FlashStage.FAILED -> CrimsonError
                            FlashStage.CANCELLED -> AmberPulse
                            else -> ElectricCyan
                        }
                        Icon(
                            imageVector = stageIcon,
                            contentDescription = null,
                            tint = stageTint,
                            modifier = Modifier.size(20.dp),
                        )
                        Text(
                            text = stageTitle(progress.stage),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                    Text(
                        text = "${(animatedProgress * 100f).toInt()}%",
                        style = MaterialTheme.typography.titleMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                        color = if (progress.stage == FlashStage.COMPLETED) EmeraldReady else ElectricCyan,
                    )
                }

                LinearProgressIndicator(
                    progress = { animatedProgress },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(10.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .testTag("flash_progress_bar"),
                    color = when (progress.stage) {
                        FlashStage.COMPLETED -> EmeraldReady
                        FlashStage.FAILED -> CrimsonError
                        else -> ElectricCyan
                    },
                    trackColor = SlateSurfaceHigh,
                )

                // Telemetry metrics row: Speed, Bytes, ETA
                if (progress.totalBytes > 0L) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        val speedMb = progress.speedBytesPerSec / (1024.0 * 1024.0)
                        TelemetryStat(
                            label = "СКОРОСТЬ",
                            value = if (progress.speedBytesPerSec > 0L) {
                                String.format(Locale.US, "%.1f МБ/с", speedMb)
                            } else {
                                "—"
                            },
                            accent = AmberPulse,
                        )
                        TelemetryStat(
                            label = "ЗАПИСАНО",
                            value = "${ByteFormatter.formatBytes(progress.bytesWritten)} / ${ByteFormatter.formatBytes(progress.totalBytes)}",
                            accent = ElectricCyan,
                        )
                        TelemetryStat(
                            label = "ОСТАЛОСЬ",
                            value = ByteFormatter.formatDuration(progress.etaSeconds),
                            accent = EmeraldReady,
                        )
                    }
                }

                if (progress.currentFile.isNotBlank()) {
                    Text(
                        text = "▸ ${progress.currentFile}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                if (progress.errorMessage != null) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.errorContainer)
                            .padding(12.dp),
                    ) {
                        Text(
                            text = progress.errorMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                        )
                    }
                }
            }

            // Primary Action CTA
            when {
                progress.isActive -> {
                    OutlinedButton(
                        onClick = onCancelClick,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.5.dp, CrimsonError),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = CrimsonError),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(54.dp)
                            .testTag("cancel_flash_button"),
                    ) {
                        Text(
                            text = stringResource(R.string.action_cancel_flash),
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }
                }

                progress.stage == FlashStage.COMPLETED -> {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(MaterialTheme.colorScheme.tertiaryContainer)
                                .border(1.dp, EmeraldReady.copy(alpha = 0.5f), RoundedCornerShape(14.dp))
                                .padding(14.dp),
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    text = stringResource(R.string.guide_card_title),
                                    style = MaterialTheme.typography.titleSmall,
                                    color = EmeraldReady,
                                )
                                Text(
                                    text = stringResource(R.string.guide_card_body),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                            }
                        }

                        Button(
                            onClick = onResetClick,
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = EmeraldReady,
                                contentColor = Color(0xFF041A11),
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(54.dp)
                                .testTag("reset_done_button"),
                        ) {
                            Text(
                                text = stringResource(R.string.action_reset_done),
                                style = MaterialTheme.typography.labelLarge,
                            )
                        }
                    }
                }

                else -> {
                    Button(
                        onClick = onStartClick,
                        enabled = canStartFlash,
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = ElectricCyan,
                            contentColor = Color(0xFF04131D),
                            disabledContainerColor = SlateSurfaceHigh,
                            disabledContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(56.dp)
                            .testTag("start_flash_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Usb,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = stringResource(R.string.action_start_flash),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TelemetryStat(
    label: String,
    value: String,
    accent: Color,
) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelMedium,
            color = accent,
            fontWeight = FontWeight.Bold,
        )
    }
}

@Composable
fun DiagnosticConsoleCard(
    logs: List<LogEntry>,
    expanded: Boolean,
    onToggle: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = Color(0xFF080C14)),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)),
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .minimumInteractiveComponentSize()
                    .clickable(onClick = onToggle)
                    .padding(horizontal = 16.dp, vertical = 12.dp)
                    .testTag("toggle_console_button"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Terminal,
                        contentDescription = stringResource(R.string.console_toggle_cd),
                        tint = ElectricCyan,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = stringResource(R.string.console_title),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
                StatusPill(
                    text = "${logs.size} зап.",
                    accent = ElectricCyan,
                )
            }

            AnimatedVisibility(visible = expanded) {
                if (logs.isEmpty()) {
                    Text(
                        text = "Журнал пуст — подключите OTG-флешку и выберите ISO.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 14.dp),
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 96.dp, max = 220.dp)
                            .padding(start = 14.dp, end = 14.dp, bottom = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        items(logs.asReversed()) { entry ->
                            val color = when (entry.level) {
                                LogLevel.INFO -> Color(0xFFCBD5E1)
                                LogLevel.SUCCESS -> EmeraldReady
                                LogLevel.WARN -> AmberPulse
                                LogLevel.ERROR -> CrimsonError
                            }
                            Text(
                                text = "[${entry.timestamp}] ${entry.message}",
                                style = MaterialTheme.typography.labelSmall,
                                color = color,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun StatusPill(
    text: String,
    accent: Color,
) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = accent.copy(alpha = 0.14f),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.45f)),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = accent,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
        )
    }
}

@Composable
fun stageTitle(stage: FlashStage): String = when (stage) {
    FlashStage.IDLE -> stringResource(R.string.stage_idle)
    FlashStage.OPENING_USB -> stringResource(R.string.stage_opening_usb)
    FlashStage.PARSING_ISO -> stringResource(R.string.stage_parsing_iso)
    FlashStage.WRITING_PARTITION_TABLE -> stringResource(R.string.stage_writing_table)
    FlashStage.FORMATTING_FAT32 -> stringResource(R.string.stage_formatting_fat32)
    FlashStage.COPYING_BOOT_FILES -> stringResource(R.string.stage_copying_boot)
    FlashStage.FORMATTING_EXFAT -> stringResource(R.string.stage_formatting_exfat)
    FlashStage.COPYING_WINDOWS_DATA -> stringResource(R.string.stage_copying_data)
    FlashStage.FINALIZING -> stringResource(R.string.stage_finalizing)
    FlashStage.COMPLETED -> stringResource(R.string.stage_completed)
    FlashStage.FAILED -> stringResource(R.string.stage_failed)
    FlashStage.CANCELLED -> stringResource(R.string.stage_cancelled)
}
