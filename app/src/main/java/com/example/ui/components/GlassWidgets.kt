package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.ui.glass.LiquidGlassSurface
import com.example.ui.glass.LiquidGlassTone
import com.example.ui.theme.GlassWhite
import com.example.ui.theme.InkBlack
import com.example.ui.theme.InkCharcoal
import com.example.ui.theme.InkMuted
import com.example.ui.theme.InkSecondary

/**
 * Верхняя стеклянная панель навигации для вложенных экранов.
 */
@Composable
fun GlassTopBar(
    title: String,
    subtitle: String,
    onBackClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    LiquidGlassSurface(
        modifier = modifier.fillMaxWidth(),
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
                .padding(horizontal = 12.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            LiquidGlassSurface(
                modifier = Modifier
                    .size(48.dp)
                    .minimumInteractiveComponentSize()
                    .testTag("top_bar_back_button"),
                cornerRadius = 16.dp,
                tone = LiquidGlassTone.ELEVATED,
                blurRadius = 4.dp,
                refractionHeight = 12.dp,
                refractionAmount = 18.dp,
                shadowElevation = 6.dp,
                onClick = onBackClick,
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = stringResource(R.string.btn_back_cd),
                    tint = InkBlack,
                    modifier = Modifier.size(22.dp),
                )
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = InkBlack,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = InkSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/**
 * Основная кнопка в стиле жидкого стекла iOS 26 (тёмное графитовое или светлое хрустальное стекло).
 */
@Composable
fun GlassButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    tone: LiquidGlassTone = LiquidGlassTone.DARK,
    enabled: Boolean = true,
) {
    val contentColor = when {
        tone == LiquidGlassTone.DARK && enabled -> GlassWhite
        tone == LiquidGlassTone.DARK -> GlassWhite.copy(alpha = 0.65f)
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

/**
 * Крупная тактильная плитка меню из жидкого стекла с иконкой, заголовком и описанием.
 */
@Composable
fun GlassMenuTile(
    title: String,
    subtitle: String,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    emphasized: Boolean = false,
) {
    LiquidGlassSurface(
        modifier = modifier
            .fillMaxWidth()
            .minimumInteractiveComponentSize(),
        cornerRadius = 24.dp,
        tone = if (emphasized) LiquidGlassTone.DARK else LiquidGlassTone.LIGHT,
        blurRadius = 5.dp,
        refractionHeight = 16.dp,
        refractionAmount = 26.dp,
        shadowElevation = if (emphasized) 14.dp else 10.dp,
        onClick = onClick,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(46.dp)
                    .clip(CircleShape)
                    .background(
                        if (emphasized) Color.White.copy(alpha = 0.14f) else Color.White.copy(alpha = 0.78f),
                    )
                    .border(
                        width = 1.dp,
                        color = if (emphasized) Color.White.copy(alpha = 0.35f) else Color.White,
                        shape = CircleShape,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = if (emphasized) GlassWhite else InkBlack,
                    modifier = Modifier.size(22.dp),
                )
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    color = if (emphasized) GlassWhite else InkBlack,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (emphasized) GlassWhite.copy(alpha = 0.76f) else InkSecondary,
                )
            }

            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = if (emphasized) GlassWhite.copy(alpha = 0.8f) else InkMuted,
                modifier = Modifier.size(22.dp),
            )
        }
    }
}

/**
 * Компактная монохромная стеклянная метка-бейдж.
 */
@Composable
fun GlassPill(
    text: String,
    filled: Boolean = false,
    modifier: Modifier = Modifier,
) {
    LiquidGlassSurface(
        modifier = modifier,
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
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
        )
    }
}

/**
 * Пошаговая карточка-чекбокс для инструкций Rufus и BIOS.
 */
@Composable
fun GlassStepCard(
    stepNumber: String,
    title: String,
    description: String,
    badgeValue: String? = null,
    checked: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    LiquidGlassSurface(
        modifier = modifier
            .fillMaxWidth()
            .minimumInteractiveComponentSize(),
        cornerRadius = 22.dp,
        tone = if (checked) LiquidGlassTone.ELEVATED else LiquidGlassTone.LIGHT,
        blurRadius = 5.dp,
        refractionHeight = 16.dp,
        refractionAmount = 22.dp,
        shadowElevation = if (checked) 6.dp else 10.dp,
        isHighlighted = checked,
        onClick = onToggle,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(CircleShape)
                    .background(if (checked) InkBlack else Color.White.copy(alpha = 0.8f))
                    .border(1.dp, if (checked) InkBlack else Color.White, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                if (checked) {
                    Icon(
                        imageVector = Icons.Filled.Check,
                        contentDescription = null,
                        tint = GlassWhite,
                        modifier = Modifier.size(18.dp),
                    )
                } else {
                    Text(
                        text = stepNumber,
                        style = MaterialTheme.typography.labelMedium,
                        color = InkBlack,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleSmall,
                        color = InkBlack,
                        modifier = Modifier.weight(1f),
                    )
                    if (badgeValue != null) {
                        Spacer(Modifier.width(8.dp))
                        GlassPill(text = badgeValue, filled = true)
                    }
                }
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodySmall,
                    color = InkSecondary,
                )
            }
        }
    }
}
