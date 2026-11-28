package com.example.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.Usb
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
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
import com.example.ui.components.GlassButton
import com.example.ui.components.GlassPill
import com.example.ui.glass.LiquidGlassSurface
import com.example.ui.glass.LiquidGlassTone
import com.example.ui.theme.GlassWhite
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.InkBlack
import com.example.ui.theme.InkCharcoal
import com.example.ui.theme.InkMuted
import com.example.ui.theme.InkSecondary
import com.example.ui.theme.ProgressTrackGray

@Composable
fun GlassSectionHeader(
    icon: ImageVector,
    title: String,
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.weight(1f),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = InkBlack,
                modifier = Modifier.size(18.dp),
            )
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = InkBlack,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        trailing?.invoke()
    }
}

@Composable
fun UsbDriveSectionCard(
    drives: List<UsbDriveInfo>,
    selectedDeviceId: Int?,
    isBusy: Boolean,
    onRefresh: () -> Unit,
    onSelectDrive: (Int) -> Unit,
    onRequestPermission: (UsbDriveInfo) -> Unit,
) {
    LiquidGlassSurface(
        modifier = Modifier.fillMaxWidth(),
        cornerRadius = 26.dp,
        tone = LiquidGlassTone.LIGHT,
        blurRadius = 5.dp,
        refractionHeight = 16.dp,
        refractionAmount = 24.dp,
        shadowElevation = 11.dp,
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            GlassSectionHeader(
                icon = Icons.Filled.Usb,
                title = stringResource(R.string.section_usb_drive),
                trailing = {
                    LiquidGlassSurface(
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("refresh_usb_button"),
                        cornerRadius = 16.dp,
                        tone = LiquidGlassTone.ELEVATED,
                        blurRadius = 4.dp,
                        refractionHeight = 10.dp,
                        refractionAmount = 16.dp,
                        shadowElevation = 4.dp,
                        enabled = !isBusy,
                        onClick = onRefresh,
                        contentAlignment = Alignment.Center,
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Refresh,
                                contentDescription = stringResource(R.string.action_refresh_usb),
                                tint = if (isBusy) InkMuted else InkBlack,
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                text = stringResource(R.string.action_refresh_usb),
                                style = MaterialTheme.typography.labelMedium,
                                color = if (isBusy) InkMuted else InkBlack,
                            )
                        }
                    }
                },
            )

            if (drives.isEmpty()) {
                LiquidGlassSurface(
                    modifier = Modifier.fillMaxWidth(),
                    cornerRadius = 18.dp,
                    tone = LiquidGlassTone.ELEVATED,
                    blurRadius = 3.dp,
                    refractionHeight = 10.dp,
                    refractionAmount = 14.dp,
                    shadowElevation = 2.dp,
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.usb_empty_title),
                            style = MaterialTheme.typography.titleSmall,
                            color = InkBlack,
                        )
                        Text(
                            text = stringResource(R.string.usb_empty_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = InkSecondary,
                        )
                    }
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    drives.forEach { drive ->
                        UsbDriveItemCard(
                            drive = drive,
                            isSelected = drive.deviceId == selectedDeviceId,
                            enabled = !isBusy,
                            onSelect = { onSelectDrive(drive.deviceId) },
                            onGrantPermission = { onRequestPermission(drive) },
                        )
                    }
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
    LiquidGlassSurface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("usb_drive_card_${drive.deviceId}"),
        cornerRadius = 18.dp,
        tone = if (isSelected) LiquidGlassTone.ELEVATED else LiquidGlassTone.LIGHT,
        blurRadius = 4.dp,
        refractionHeight = 12.dp,
        refractionAmount = 18.dp,
        shadowElevation = if (isSelected) 6.dp else 3.dp,
        isHighlighted = isSelected,
        enabled = enabled,
        onClick = onSelect,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = drive.productName,
                        style = MaterialTheme.typography.titleSmall,
                        color = InkBlack,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "${drive.manufacturerName} · VID:PID ${drive.vidPidHex}",
                        style = MaterialTheme.typography.labelSmall,
                        color = InkSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.width(8.dp))
                GlassPill(
                    text = if (drive.hasPermission) {
                        stringResource(R.string.usb_ready_badge)
                    } else {
                        stringResource(R.string.usb_locked_badge)
                    },
                    filled = drive.hasPermission,
                )
            }

            if (drive.hasPermission) {
                val capStr = if (drive.capacityBytes > 0L) ByteFormatter.formatBytes(drive.capacityBytes) else "Определение…"
                Text(
                    text = stringResource(
                        R.string.usb_block_info,
                        capStr,
                        drive.blockSize,
                        "${drive.blockCount} LBA",
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = InkCharcoal,
                )
            } else {
                // Stacked vertically so narrow 360dp screens never clip text or squeeze the button
                Text(
                    text = stringResource(R.string.usb_permission_needed),
                    style = MaterialTheme.typography.bodySmall,
                    color = InkSecondary,
                )
                GlassButton(
                    text = stringResource(R.string.action_grant_usb_permission),
                    icon = Icons.Filled.LockOpen,
                    tone = LiquidGlassTone.DARK,
                    enabled = enabled,
                    onClick = onGrantPermission,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("grant_usb_permission_button"),
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun IsoPickerSectionCard(
    iso: IsoMetadata?,
    isAnalyzing: Boolean,
    isoError: String?,
    isBusy: Boolean,
    onPickIso: () -> Unit,
) {
    LiquidGlassSurface(
        modifier = Modifier.fillMaxWidth(),
        cornerRadius = 26.dp,
        tone = LiquidGlassTone.LIGHT,
        blurRadius = 5.dp,
        refractionHeight = 16.dp,
        refractionAmount = 24.dp,
        shadowElevation = 11.dp,
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            GlassSectionHeader(
                icon = Icons.Filled.Album,
                title = stringResource(R.string.section_iso_image),
                trailing = if (iso != null) {
                    { GlassPill(text = iso.formatLabel, filled = false) }
                } else null,
            )

            when {
                isAnalyzing -> {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(22.dp),
                            strokeWidth = 2.5.dp,
                            color = InkBlack,
                            trackColor = ProgressTrackGray,
                        )
                        Text(
                            text = stringResource(R.string.iso_analyzing),
                            style = MaterialTheme.typography.bodyMedium,
                            color = InkCharcoal,
                        )
                    }
                }

                iso != null -> {
                    LiquidGlassSurface(
                        modifier = Modifier.fillMaxWidth(),
                        cornerRadius = 18.dp,
                        tone = LiquidGlassTone.ELEVATED,
                        blurRadius = 3.dp,
                        refractionHeight = 10.dp,
                        refractionAmount = 14.dp,
                        shadowElevation = 3.dp,
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = iso.displayName,
                                style = MaterialTheme.typography.titleSmall,
                                color = InkBlack,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = "Том: ${iso.volumeLabel} · Размер: ${ByteFormatter.formatBytes(iso.fileSizeBytes)} · Записей: ${iso.totalEntries}",
                                style = MaterialTheme.typography.bodySmall,
                                color = InkSecondary,
                            )
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                if (iso.installWimPath != null) {
                                    GlassPill(
                                        text = "${iso.installWimPath.substringAfterLast('/')}: ${ByteFormatter.formatBytes(iso.installWimSizeBytes)}",
                                        filled = iso.isInstallWimOver4Gb,
                                    )
                                }
                                if (iso.isInstallWimOver4Gb) {
                                    GlassPill(
                                        text = stringResource(R.string.iso_large_wim_badge),
                                        filled = true,
                                    )
                                }
                                if (iso.hasUefiBootloader) {
                                    GlassPill(
                                        text = stringResource(R.string.iso_uefi_ok_badge),
                                        filled = false,
                                    )
                                }
                            }
                        }
                    }
                }

                else -> {
                    Text(
                        text = stringResource(R.string.iso_empty_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = InkSecondary,
                    )
                }
            }

            if (isoError != null) {
                LiquidGlassSurface(
                    modifier = Modifier.fillMaxWidth(),
                    cornerRadius = 16.dp,
                    tone = LiquidGlassTone.ELEVATED,
                    isHighlighted = true,
                    shadowElevation = 2.dp,
                ) {
                    Text(
                        text = isoError,
                        style = MaterialTheme.typography.bodySmall,
                        color = InkBlack,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(12.dp),
                    )
                }
            }

            GlassButton(
                text = if (iso == null) stringResource(R.string.action_pick_iso) else stringResource(R.string.action_change_iso),
                icon = Icons.Filled.FolderOpen,
                tone = if (iso == null) LiquidGlassTone.DARK else LiquidGlassTone.ELEVATED,
                enabled = !isBusy && !isAnalyzing,
                onClick = onPickIso,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("pick_iso_button"),
            )
        }
    }
}

@Composable
fun PartitionSchemeSectionCard(
    selectedScheme: PartitionScheme,
    previewPlan: PartitionPlan?,
    isBusy: Boolean,
    onSelectScheme: (PartitionScheme) -> Unit,
) {
    LiquidGlassSurface(
        modifier = Modifier.fillMaxWidth(),
        cornerRadius = 26.dp,
        tone = LiquidGlassTone.LIGHT,
        blurRadius = 5.dp,
        refractionHeight = 16.dp,
        refractionAmount = 24.dp,
        shadowElevation = 11.dp,
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            GlassSectionHeader(
                icon = Icons.Filled.Memory,
                title = stringResource(R.string.section_partition_scheme),
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                SchemeOptionPill(
                    title = PartitionScheme.GPT_UEFI.shortLabel,
                    subtitle = "UEFI / Secure Boot",
                    selected = selectedScheme == PartitionScheme.GPT_UEFI,
                    enabled = !isBusy,
                    onClick = { onSelectScheme(PartitionScheme.GPT_UEFI) },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("scheme_gpt_button"),
                )
                SchemeOptionPill(
                    title = PartitionScheme.MBR_BIOS.shortLabel,
                    subtitle = "Legacy / ASUS 2012",
                    selected = selectedScheme == PartitionScheme.MBR_BIOS,
                    enabled = !isBusy,
                    onClick = { onSelectScheme(PartitionScheme.MBR_BIOS) },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("scheme_mbr_button"),
                )
            }

            Text(
                text = if (selectedScheme == PartitionScheme.GPT_UEFI) {
                    stringResource(R.string.scheme_gpt_desc)
                } else {
                    stringResource(R.string.scheme_mbr_desc)
                },
                style = MaterialTheme.typography.bodySmall,
                color = InkSecondary,
            )

            PartitionLayoutDiagram(plan = previewPlan)
        }
    }
}

@Composable
private fun SchemeOptionPill(
    title: String,
    subtitle: String,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    LiquidGlassSurface(
        modifier = modifier.minimumInteractiveComponentSize(),
        cornerRadius = 18.dp,
        tone = if (selected) LiquidGlassTone.DARK else LiquidGlassTone.ELEVATED,
        blurRadius = 4.dp,
        refractionHeight = 12.dp,
        refractionAmount = 18.dp,
        shadowElevation = if (selected) 8.dp else 3.dp,
        isHighlighted = selected,
        enabled = enabled,
        onClick = onClick,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (selected) {
                    Icon(
                        imageVector = Icons.Filled.CheckCircle,
                        contentDescription = null,
                        tint = GlassWhite,
                        modifier = Modifier.size(15.dp),
                    )
                }
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelLarge,
                    color = if (selected) GlassWhite else InkBlack,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = if (selected) GlassWhite.copy(alpha = 0.72f) else InkSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun PartitionLayoutDiagram(plan: PartitionPlan?) {
    val p1Text = if (plan != null) {
        "P1 · FAT32 (BOOT_EFI) · ${ByteFormatter.formatBytes(plan.bootPartitionBytes)}"
    } else {
        "P1 · FAT32 (BOOT_EFI) · ≥ 1.00 ГБ (EFI + boot.wim)"
    }
    val p2Text = if (plan != null) {
        "P2 · exFAT (WIN_DATA) · ${ByteFormatter.formatBytes(plan.dataPartitionBytes)}"
    } else {
        "P2 · exFAT (WIN_DATA) · Остальное место (install.wim > 4 ГБ)"
    }
    val p1Fraction = if (plan != null && plan.totalSectors > 0L) {
        (plan.bootPartitionSectors.toFloat() / plan.totalSectors.toFloat()).coerceIn(0.18f, 0.35f)
    } else {
        0.24f
    }

    LiquidGlassSurface(
        modifier = Modifier.fillMaxWidth(),
        cornerRadius = 16.dp,
        tone = LiquidGlassTone.ELEVATED,
        blurRadius = 3.dp,
        refractionHeight = 8.dp,
        refractionAmount = 12.dp,
        shadowElevation = 2.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = stringResource(R.string.partition_map_title),
                style = MaterialTheme.typography.labelMedium,
                color = InkCharcoal,
            )

            // Monochrome segmented liquid bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(14.dp)
                    .clip(RoundedCornerShape(7.dp))
                    .border(0.75.dp, HairlineBorder, RoundedCornerShape(7.dp)),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Box(
                    modifier = Modifier
                        .weight(p1Fraction)
                        .fillMaxHeight()
                        .background(InkBlack),
                )
                Box(
                    modifier = Modifier
                        .weight(1f - p1Fraction)
                        .fillMaxHeight()
                        .background(
                            Brush.horizontalGradient(
                                listOf(Color(0xFF8E95A3), Color(0xFFBDC3CE)),
                            ),
                        ),
                )
            }

            // Stacked vertically so narrow 360dp displays show full labels cleanly
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                LegendRow(dotColor = InkBlack, text = p1Text)
                LegendRow(dotColor = Color(0xFF8E95A3), text = p2Text)
            }
        }
    }
}

@Composable
private fun LegendRow(dotColor: Color, text: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(dotColor),
        )
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = InkSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
fun FlashProgressCard(progress: FlashProgress) {
    val stageTitle = when (progress.stage) {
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

    val pct = (progress.overallProgress * 100f).toInt().coerceIn(0, 100)

    LiquidGlassSurface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("flash_progress_card"),
        cornerRadius = 24.dp,
        tone = LiquidGlassTone.ELEVATED,
        blurRadius = 5.dp,
        refractionHeight = 16.dp,
        refractionAmount = 24.dp,
        shadowElevation = 10.dp,
        isHighlighted = progress.isActive || progress.stage == FlashStage.COMPLETED,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = stageTitle,
                    style = MaterialTheme.typography.titleSmall,
                    color = InkBlack,
                    modifier = Modifier.weight(1f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "$pct%",
                    style = MaterialTheme.typography.titleMedium,
                    color = InkBlack,
                    fontWeight = FontWeight.Bold,
                )
            }

            // Monochrome sleek progress bar
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(10.dp)
                    .clip(RoundedCornerShape(5.dp))
                    .background(ProgressTrackGray),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(progress.overallProgress.coerceIn(0.02f, 1f))
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(5.dp))
                        .background(InkBlack),
                )
            }

            if (progress.totalBytes > 0L) {
                val speed = if (progress.speedBytesPerSec > 0L) {
                    "${ByteFormatter.formatBytes(progress.speedBytesPerSec)}/с"
                } else {
                    "—"
                }
                val eta = ByteFormatter.formatDuration(progress.etaSeconds)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "${ByteFormatter.formatBytes(progress.bytesWritten)} / ${ByteFormatter.formatBytes(progress.totalBytes)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = InkSecondary,
                    )
                    Text(
                        text = "$speed · Ост.: $eta",
                        style = MaterialTheme.typography.labelSmall,
                        color = InkCharcoal,
                        fontWeight = FontWeight.Medium,
                    )
                }
            }

            if (progress.currentFile.isNotEmpty()) {
                Text(
                    text = progress.currentFile,
                    style = MaterialTheme.typography.bodySmall,
                    color = InkMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            if (!progress.errorMessage.isNullOrBlank()) {
                Text(
                    text = progress.errorMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = InkBlack,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}

@Composable
fun DiagnosticConsoleCard(
    logs: List<LogEntry>,
    expanded: Boolean,
    onToggle: () -> Unit,
) {
    LiquidGlassSurface(
        modifier = Modifier.fillMaxWidth(),
        cornerRadius = 24.dp,
        tone = LiquidGlassTone.LIGHT,
        blurRadius = 5.dp,
        refractionHeight = 14.dp,
        refractionAmount = 20.dp,
        shadowElevation = 9.dp,
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .minimumInteractiveComponentSize()
                    .testTag("console_toggle_row")
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Terminal,
                        contentDescription = null,
                        tint = InkBlack,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = "${stringResource(R.string.console_title)} (${logs.size})",
                        style = MaterialTheme.typography.titleSmall,
                        color = InkBlack,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                LiquidGlassSurface(
                    modifier = Modifier
                        .size(36.dp)
                        .testTag("console_toggle_button"),
                    cornerRadius = 12.dp,
                    tone = LiquidGlassTone.ELEVATED,
                    blurRadius = 3.dp,
                    refractionHeight = 8.dp,
                    refractionAmount = 12.dp,
                    shadowElevation = 3.dp,
                    onClick = onToggle,
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                        contentDescription = stringResource(R.string.console_toggle_cd),
                        tint = InkBlack,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }

            AnimatedVisibility(visible = expanded) {
                // Bounded Column with verticalScroll avoids LazyColumn-inside-verticalScroll crashes
                val consoleScroll = rememberScrollState()
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 12.dp, end = 12.dp, bottom = 12.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color(0xFF14171D).copy(alpha = 0.90f))
                        .heightIn(min = 84.dp, max = 210.dp)
                        .verticalScroll(consoleScroll)
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    logs.asReversed().forEach { entry ->
                        val prefix = when (entry.level) {
                            LogLevel.INFO -> "[INF]"
                            LogLevel.SUCCESS -> "[OK ]"
                            LogLevel.WARN -> "[WRN]"
                            LogLevel.ERROR -> "[ERR]"
                        }
                        val lineColor = when (entry.level) {
                            LogLevel.SUCCESS -> GlassWhite
                            LogLevel.ERROR -> Color(0xFFFFFFFF)
                            LogLevel.WARN -> Color(0xFFD5DAE3)
                            LogLevel.INFO -> Color(0xFFA7B0BE)
                        }
                        Text(
                            text = "${entry.timestamp} $prefix ${entry.message}",
                            style = MaterialTheme.typography.labelSmall,
                            color = lineColor,
                            fontWeight = if (entry.level == LogLevel.ERROR || entry.level == LogLevel.SUCCESS) {
                                FontWeight.SemiBold
                            } else {
                                FontWeight.Normal
                            },
                        )
                    }
                }
            }
        }
    }
}
