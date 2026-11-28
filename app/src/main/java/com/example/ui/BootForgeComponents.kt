package com.example.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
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
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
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
import com.example.ui.glass.LiquidGlassSurface
import com.example.ui.glass.LiquidGlassTone
import com.example.ui.theme.GlassMist
import com.example.ui.theme.GlassWhite
import com.example.ui.theme.InkBlack
import com.example.ui.theme.InkCharcoal
import com.example.ui.theme.InkMuted
import com.example.ui.theme.InkSecondary
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.ProgressTrackGray
import java.util.Locale

@Composable
fun GlassSectionCard(
    stepNumber: String,
    title: String,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    trailing: (@Composable () -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    LiquidGlassSurface(
        modifier = modifier.fillMaxWidth(),
        cornerRadius = 26.dp,
        tone = LiquidGlassTone.LIGHT,
        blurRadius = 5.dp,
        refractionHeight = 18.dp,
        refractionAmount = 26.dp,
        shadowElevation = 14.dp,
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
                    LiquidGlassSurface(
                        cornerRadius = 11.dp,
                        tone = LiquidGlassTone.DARK,
                        blurRadius = 3.dp,
                        refractionHeight = 10.dp,
                        refractionAmount = 14.dp,
                        shadowElevation = 4.dp,
                    ) {
                        Text(
                            text = stepNumber,
                            style = MaterialTheme.typography.labelMedium,
                            color = GlassWhite,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                        )
                    }
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = InkBlack,
                        modifier = Modifier.size(20.dp),
                    )
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        color = InkBlack,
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
fun GlassActionButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    tone: LiquidGlassTone = LiquidGlassTone.DARK,
    enabled: Boolean = true,
) {
    val contentColor = when {
        tone == LiquidGlassTone.DARK && enabled -> GlassWhite
        tone == LiquidGlassTone.DARK -> GlassWhite.copy(alpha = 0.72f)
        enabled -> InkBlack
        else -> InkMuted
    }

    LiquidGlassSurface(
        modifier = modifier
            .height(54.dp)
            .minimumInteractiveComponentSize(),
        cornerRadius = 27.dp,
        tone = tone,
        blurRadius = 4.dp,
        refractionHeight = 16.dp,
        refractionAmount = 28.dp,
        shadowElevation = if (enabled) 10.dp else 2.dp,
        onClick = onClick,
        enabled = enabled,
        contentAlignment = Alignment.Center,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 18.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = contentColor,
                    modifier = Modifier.size(19.dp),
                )
                Spacer(Modifier.width(8.dp))
            }
            Text(
                text = text,
                style = MaterialTheme.typography.labelLarge,
                color = contentColor,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
fun GlassChipButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    isLoading: Boolean = false,
    enabled: Boolean = true,
) {
    LiquidGlassSurface(
        modifier = modifier.minimumInteractiveComponentSize(),
        cornerRadius = 16.dp,
        tone = LiquidGlassTone.ELEVATED,
        blurRadius = 4.dp,
        refractionHeight = 12.dp,
        refractionAmount = 20.dp,
        shadowElevation = 6.dp,
        onClick = onClick,
        enabled = enabled && !isLoading,
        contentAlignment = Alignment.Center,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            if (isLoading) {
                CircularProgressIndicator(
                    modifier = Modifier.size(14.dp),
                    strokeWidth = 2.dp,
                    color = InkBlack,
                )
            } else if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = text,
                    tint = InkBlack,
                    modifier = Modifier.size(15.dp),
                )
            }
            Text(
                text = text,
                style = MaterialTheme.typography.labelSmall,
                color = InkBlack,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
            )
        }
    }
}

@Composable
fun MonochromePill(
    text: String,
    filled: Boolean = false,
) {
    LiquidGlassSurface(
        cornerRadius = 12.dp,
        tone = if (filled) LiquidGlassTone.DARK else LiquidGlassTone.ELEVATED,
        blurRadius = 3.dp,
        refractionHeight = 10.dp,
        refractionAmount = 14.dp,
        shadowElevation = 3.dp,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = if (filled) GlassWhite else InkCharcoal,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
        )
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
    GlassSectionCard(
        stepNumber = "01",
        title = stringResource(R.string.section_usb_drive),
        icon = Icons.Filled.Usb,
        trailing = {
            GlassChipButton(
                text = "Поиск",
                icon = Icons.Filled.Refresh,
                isLoading = isScanning,
                enabled = controlsEnabled,
                onClick = onRefresh,
                modifier = Modifier.testTag("refresh_usb_button"),
            )
        },
    ) {
        if (drives.isEmpty()) {
            LiquidGlassSurface(
                modifier = Modifier.fillMaxWidth(),
                cornerRadius = 18.dp,
                tone = LiquidGlassTone.ELEVATED,
                blurRadius = 4.dp,
                refractionHeight = 14.dp,
                refractionAmount = 20.dp,
                shadowElevation = 4.dp,
            ) {
                Row(
                    modifier = Modifier.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.72f))
                            .border(1.dp, Color.White, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Usb,
                            contentDescription = null,
                            tint = InkCharcoal,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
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
    LiquidGlassSurface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("usb_drive_card_${drive.deviceId}"),
        cornerRadius = 18.dp,
        tone = LiquidGlassTone.ELEVATED,
        blurRadius = 4.dp,
        refractionHeight = 14.dp,
        refractionAmount = 20.dp,
        shadowElevation = if (isSelected) 8.dp else 4.dp,
        isHighlighted = isSelected,
        onClick = onSelect,
        enabled = enabled,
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
                        tint = if (drive.hasPermission) InkBlack else InkSecondary,
                        modifier = Modifier.size(22.dp),
                    )
                    Column {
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
                }
                Spacer(Modifier.width(8.dp))
                MonochromePill(
                    text = if (drive.hasPermission) {
                        stringResource(R.string.usb_ready_badge)
                    } else {
                        stringResource(R.string.usb_locked_badge)
                    },
                    filled = drive.hasPermission,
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
                    color = InkCharcoal,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            } else {
                // Stacked layout prevents narrow-screen button text squishing
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = stringResource(R.string.usb_permission_needed),
                        style = MaterialTheme.typography.bodySmall,
                        color = InkSecondary,
                    )
                    GlassActionButton(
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
    GlassSectionCard(
        stepNumber = "02",
        title = stringResource(R.string.section_iso_image),
        icon = Icons.Filled.DiscFull,
        trailing = {
            if (selectedIso != null) {
                GlassChipButton(
                    text = stringResource(R.string.action_change_iso),
                    enabled = controlsEnabled && !isAnalyzing,
                    onClick = onPickIso,
                    modifier = Modifier.testTag("change_iso_button"),
                )
            }
        },
    ) {
        when {
            isAnalyzing -> {
                LiquidGlassSurface(
                    modifier = Modifier.fillMaxWidth(),
                    cornerRadius = 18.dp,
                    tone = LiquidGlassTone.ELEVATED,
                    shadowElevation = 4.dp,
                ) {
                    Row(
                        modifier = Modifier.padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.5.dp,
                            color = InkBlack,
                        )
                        Text(
                            text = stringResource(R.string.iso_analyzing),
                            style = MaterialTheme.typography.bodyMedium,
                            color = InkBlack,
                        )
                    }
                }
            }

            selectedIso != null -> {
                LiquidGlassSurface(
                    modifier = Modifier.fillMaxWidth(),
                    cornerRadius = 18.dp,
                    tone = LiquidGlassTone.ELEVATED,
                    shadowElevation = 6.dp,
                    isHighlighted = true,
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Verified,
                                contentDescription = null,
                                tint = InkBlack,
                                modifier = Modifier.size(22.dp),
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = selectedIso.displayName,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = InkBlack,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = "Том: ${selectedIso.volumeLabel} · ${ByteFormatter.formatBytes(selectedIso.fileSizeBytes)} · ${selectedIso.totalEntries} элементов",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = InkSecondary,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }

                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            MonochromePill(text = selectedIso.formatLabel, filled = true)
                            if (selectedIso.hasUefiBootloader) {
                                MonochromePill(
                                    text = stringResource(R.string.iso_uefi_ok_badge),
                                    filled = false,
                                )
                            }
                            if (selectedIso.isInstallWimOver4Gb) {
                                MonochromePill(
                                    text = stringResource(R.string.iso_large_wim_badge),
                                    filled = true,
                                )
                            } else if (selectedIso.installWimPath != null) {
                                MonochromePill(
                                    text = "${selectedIso.installWimPath.substringAfterLast('/')} (${ByteFormatter.formatBytes(selectedIso.installWimSizeBytes)})",
                                    filled = false,
                                )
                            }
                        }
                    }
                }
            }

            else -> {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        text = stringResource(R.string.iso_empty_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = InkSecondary,
                    )
                    GlassActionButton(
                        text = stringResource(R.string.action_pick_iso),
                        icon = Icons.Filled.FolderOpen,
                        tone = LiquidGlassTone.DARK,
                        enabled = controlsEnabled,
                        onClick = onPickIso,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("pick_iso_button"),
                    )
                }
            }
        }

        if (isoError != null) {
            Spacer(Modifier.height(10.dp))
            LiquidGlassSurface(
                modifier = Modifier.fillMaxWidth(),
                cornerRadius = 14.dp,
                tone = LiquidGlassTone.ELEVATED,
                shadowElevation = 2.dp,
                isHighlighted = true,
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Error,
                        contentDescription = null,
                        tint = InkBlack,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = isoError,
                        style = MaterialTheme.typography.bodySmall,
                        color = InkBlack,
                    )
                }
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
    GlassSectionCard(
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
    LiquidGlassSurface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(testTag),
        cornerRadius = 18.dp,
        tone = LiquidGlassTone.ELEVATED,
        blurRadius = 4.dp,
        refractionHeight = 14.dp,
        refractionAmount = 20.dp,
        shadowElevation = if (selected) 8.dp else 3.dp,
        isHighlighted = selected,
        onClick = onClick,
        enabled = enabled,
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (selected) InkBlack else InkMuted,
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
                    color = InkBlack,
                )
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodySmall,
                    color = InkSecondary,
                )
            }
            Box(
                modifier = Modifier
                    .size(20.dp)
                    .clip(CircleShape)
                    .border(
                        width = 2.dp,
                        color = if (selected) InkBlack else InkMuted,
                        shape = CircleShape,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                if (selected) {
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .clip(CircleShape)
                            .background(InkBlack),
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
    val p1Weight = (p1Bytes.toFloat() / total.toFloat()).coerceIn(0.24f, 0.44f)
    val p2Weight = (1f - p1Weight).coerceAtLeast(0.56f)

    LiquidGlassSurface(
        modifier = Modifier.fillMaxWidth(),
        cornerRadius = 18.dp,
        tone = LiquidGlassTone.ELEVATED,
        blurRadius = 4.dp,
        refractionHeight = 12.dp,
        refractionAmount = 16.dp,
        shadowElevation = 4.dp,
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.partition_map_title),
                    style = MaterialTheme.typography.labelMedium,
                    color = InkSecondary,
                )
                Text(
                    text = scheme.shortLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = InkBlack,
                    fontWeight = FontWeight.Bold,
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(34.dp)
                    .clip(RoundedCornerShape(10.dp)),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Box(
                    modifier = Modifier
                        .weight(p1Weight)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(10.dp))
                        .background(
                            Brush.horizontalGradient(
                                listOf(Color(0xFF1A1D24), Color(0xFF333844)),
                            ),
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "FAT32",
                        style = MaterialTheme.typography.labelSmall,
                        color = GlassWhite,
                        fontWeight = FontWeight.Bold,
                    )
                }
                Box(
                    modifier = Modifier
                        .weight(p2Weight)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(10.dp))
                        .background(
                            Brush.horizontalGradient(
                                listOf(Color(0xFFDDE0E7), Color(0xFFECEEF3)),
                            ),
                        )
                        .border(1.dp, Color.White, RoundedCornerShape(10.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "exFAT · install.wim (>4 ГБ)",
                        style = MaterialTheme.typography.labelSmall,
                        color = InkBlack,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 8.dp),
                    )
                }
            }

            // Two non-colliding weighted columns so narrow screens never overlap labels
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    text = "● P1: ${if (plan != null) ByteFormatter.formatBytes(plan.bootPartitionBytes) else "≥ 1.0 ГБ"} · FAT32 (EFI + boot.wim)",
                    style = MaterialTheme.typography.labelSmall,
                    color = InkBlack,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "○ P2: ${if (plan != null) ByteFormatter.formatBytes(plan.dataPartitionBytes) else "Остаток"} · exFAT (sources / install.wim)",
                    style = MaterialTheme.typography.labelSmall,
                    color = InkSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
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

    LiquidGlassSurface(
        modifier = Modifier.fillMaxWidth(),
        cornerRadius = 26.dp,
        tone = LiquidGlassTone.LIGHT,
        blurRadius = 5.dp,
        refractionHeight = 18.dp,
        refractionAmount = 26.dp,
        shadowElevation = 14.dp,
        isHighlighted = progress.isActive || progress.stage == FlashStage.COMPLETED,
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
                        Icon(
                            imageVector = stageIcon,
                            contentDescription = null,
                            tint = InkBlack,
                            modifier = Modifier.size(20.dp),
                        )
                        Text(
                            text = stageTitle(progress.stage),
                            style = MaterialTheme.typography.titleSmall,
                            color = InkBlack,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "${(animatedProgress * 100f).toInt()}%",
                        style = MaterialTheme.typography.titleMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                        color = InkBlack,
                        fontWeight = FontWeight.Bold,
                    )
                }

                LinearProgressIndicator(
                    progress = { animatedProgress },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(10.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .testTag("flash_progress_bar"),
                    color = InkBlack,
                    trackColor = ProgressTrackGray,
                )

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
                            modifier = Modifier.weight(1f),
                        )
                        TelemetryStat(
                            label = "ЗАПИСАНО",
                            value = "${ByteFormatter.formatBytes(progress.bytesWritten)} / ${ByteFormatter.formatBytes(progress.totalBytes)}",
                            modifier = Modifier.weight(1.4f),
                        )
                        TelemetryStat(
                            label = "ОСТАЛОСЬ",
                            value = ByteFormatter.formatDuration(progress.etaSeconds),
                            modifier = Modifier.weight(0.9f),
                        )
                    }
                }

                if (progress.currentFile.isNotBlank()) {
                    Text(
                        text = "▸ ${progress.currentFile}",
                        style = MaterialTheme.typography.labelSmall,
                        color = InkSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                if (progress.errorMessage != null) {
                    LiquidGlassSurface(
                        modifier = Modifier.fillMaxWidth(),
                        cornerRadius = 14.dp,
                        tone = LiquidGlassTone.ELEVATED,
                        isHighlighted = true,
                        shadowElevation = 2.dp,
                    ) {
                        Text(
                            text = progress.errorMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = InkBlack,
                            modifier = Modifier.padding(12.dp),
                        )
                    }
                }
            }

            when {
                progress.isActive -> {
                    GlassActionButton(
                        text = stringResource(R.string.action_cancel_flash),
                        tone = LiquidGlassTone.ELEVATED,
                        onClick = onCancelClick,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("cancel_flash_button"),
                    )
                }

                progress.stage == FlashStage.COMPLETED -> {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        LiquidGlassSurface(
                            modifier = Modifier.fillMaxWidth(),
                            cornerRadius = 18.dp,
                            tone = LiquidGlassTone.ELEVATED,
                            shadowElevation = 4.dp,
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    text = stringResource(R.string.guide_card_title),
                                    style = MaterialTheme.typography.titleSmall,
                                    color = InkBlack,
                                )
                                Text(
                                    text = stringResource(R.string.guide_card_body),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = InkCharcoal,
                                )
                            }
                        }

                        GlassActionButton(
                            text = stringResource(R.string.action_reset_done),
                            icon = Icons.Filled.CheckCircle,
                            tone = LiquidGlassTone.DARK,
                            onClick = onResetClick,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("reset_done_button"),
                        )
                    }
                }

                else -> {
                    GlassActionButton(
                        text = stringResource(R.string.action_start_flash),
                        icon = Icons.Filled.Usb,
                        tone = LiquidGlassTone.DARK,
                        enabled = canStartFlash,
                        onClick = onStartClick,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("start_flash_button"),
                    )
                }
            }
        }
    }
}

@Composable
private fun TelemetryStat(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = InkMuted,
            maxLines = 1,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelMedium,
            color = InkBlack,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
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
        cornerRadius = 22.dp,
        tone = LiquidGlassTone.LIGHT,
        blurRadius = 5.dp,
        refractionHeight = 14.dp,
        refractionAmount = 22.dp,
        shadowElevation = 10.dp,
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .minimumInteractiveComponentSize()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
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
                        contentDescription = stringResource(R.string.console_toggle_cd),
                        tint = InkBlack,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = stringResource(R.string.console_title),
                        style = MaterialTheme.typography.labelMedium,
                        color = InkBlack,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                GlassChipButton(
                    text = if (expanded) "Скрыть (${logs.size})" else "Открыть (${logs.size})",
                    onClick = onToggle,
                    modifier = Modifier.testTag("toggle_console_button"),
                )
            }

            AnimatedVisibility(visible = expanded) {
                if (logs.isEmpty()) {
                    Text(
                        text = "Журнал пуст — подключите OTG-флешку и выберите ISO.",
                        style = MaterialTheme.typography.labelSmall,
                        color = InkSecondary,
                        modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 14.dp),
                    )
                } else {
                    // Non-lazy bounded vertical scroll avoids nested LazyColumn-in-Scrollable conflicts
                    val recentLogs = logs.takeLast(60).asReversed()
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 14.dp, end = 14.dp, bottom = 14.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(GlassMist.copy(alpha = 0.72f))
                            .border(1.dp, Color.White.copy(alpha = 0.85f), RoundedCornerShape(14.dp))
                            .heightIn(min = 84.dp, max = 210.dp)
                            .verticalScroll(rememberScrollState())
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        recentLogs.forEach { entry ->
                            val prefix = when (entry.level) {
                                LogLevel.INFO -> "·"
                                LogLevel.SUCCESS -> "✓"
                                LogLevel.WARN -> "!"
                                LogLevel.ERROR -> "×"
                            }
                            val textColor = when (entry.level) {
                                LogLevel.INFO -> InkSecondary
                                LogLevel.SUCCESS -> InkBlack
                                LogLevel.WARN -> InkCharcoal
                                LogLevel.ERROR -> InkBlack
                            }
                            Text(
                                text = "[${entry.timestamp}] $prefix ${entry.message}",
                                style = MaterialTheme.typography.labelSmall,
                                color = textColor,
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
