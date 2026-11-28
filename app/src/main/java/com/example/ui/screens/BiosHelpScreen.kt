package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.ui.components.GlassPill
import com.example.ui.components.GlassStepCard
import com.example.ui.components.GlassTopBar
import com.example.ui.glass.LiquidGlassSurface
import com.example.ui.glass.LiquidGlassTone
import com.example.ui.theme.GlassMist
import com.example.ui.theme.GlassWhite
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.InkBlack
import com.example.ui.theme.InkCharcoal
import com.example.ui.theme.InkSecondary
import com.example.ui.theme.JetBrainsMonoFontFamily

private data class BiosStep(
    val id: Int,
    val number: String,
    val title: String,
    val description: String,
    val keyBadge: String? = null,
)

/**
 * Экран помощи по настройке ASUS Aptio Setup Utility 2012 (Legacy BIOS):
 * отключение Launch PXE OpROM и настройка Boot Option #1 (жёсткий диск / флешка).
 */
@Composable
fun BiosHelpScreen(
    onBack: () -> Unit,
) {
    val steps = remember {
        listOf(
            BiosStep(
                id = 1,
                number = "01",
                title = "Войдите в Aptio Setup Utility",
                description = "Полностью выключите ноутбук ASUS, вставьте MBR/FAT32 флешку в порт USB 2.0 (чёрный разъём), включите питание и сразу часто нажимайте клавишу F2.",
                keyBadge = "F2",
            ),
            BiosStep(
                id = 2,
                number = "02",
                title = "Перейдите на вкладку «Boot»",
                description = "Стрелками ← → на клавиатуре откройте вкладку Boot в верхнем меню Aptio Setup Utility 2012.",
                keyBadge = "Boot",
            ),
            BiosStep(
                id = 3,
                number = "03",
                title = "Отключите Launch PXE OpROM",
                description = "Выберите пункт «Launch PXE OpROM» (или «Launch PXE OpROM policy»), нажмите Enter и переведите значение в [Disabled]. Это уберёт попытку загрузки по сети.",
                keyBadge = "Disabled",
            ),
            BiosStep(
                id = 4,
                number = "04",
                title = "Настройте Boot Option #1 (Жёсткий диск)",
                description = "В разделе «Boot Option Priorities» откройте «Boot Option #1» и выберите жёсткий диск (P0: ... / Hard Drive) на первое место. Если для установки нужно загрузиться с USB, используйте меню выбора по клавише ESC при включении или временно откройте «Hard Drive BBS Priorities» и поднимите USB на 1-е место.",
                keyBadge = "Option #1",
            ),
            BiosStep(
                id = 5,
                number = "05",
                title = "Сохраните настройки и перезагрузите",
                description = "Нажмите клавишу F10 («Save & Exit»), выберите «Yes» и нажмите Enter. Ноутбук перезагрузится с новыми параметрами BIOS.",
                keyBadge = "F10 → Yes",
            ),
        )
    }

    var completedIds by remember { mutableStateOf(setOf<Int>()) }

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
                    title = stringResource(R.string.bios_screen_title),
                    subtitle = stringResource(R.string.bios_screen_subtitle),
                    onBackClick = onBack,
                )

                // Монохромная стеклянная схема вкладки Boot в Aptio Setup Utility 2012
                LiquidGlassSurface(
                    modifier = Modifier.fillMaxWidth(),
                    cornerRadius = 24.dp,
                    tone = LiquidGlassTone.ELEVATED,
                    shadowElevation = 10.dp,
                    isHighlighted = true,
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "Aptio Setup Utility 2012 · Boot",
                                style = MaterialTheme.typography.labelMedium,
                                color = InkBlack,
                                fontWeight = FontWeight.Bold,
                            )
                            GlassPill(text = "Legacy BIOS", filled = true)
                        }

                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(GlassMist.copy(alpha = 0.78f))
                                .border(1.dp, Color.White, RoundedCornerShape(14.dp))
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            AptioRow(name = "Launch PXE OpROM", value = "[Disabled]", highlighted = true)
                            HorizontalDivider(color = HairlineBorder.copy(alpha = 0.5f))
                            AptioRow(name = "Boot Option #1", value = "[P0: Hard Drive]", highlighted = true)
                            HorizontalDivider(color = HairlineBorder.copy(alpha = 0.5f))
                            AptioRow(name = "Boot Option #2", value = "[USB / DVD]", highlighted = false)
                            HorizontalDivider(color = HairlineBorder.copy(alpha = 0.5f))
                            AptioRow(name = "Hard Drive BBS Priorities", value = "Enter ▸", highlighted = false)
                        }

                        Text(
                            text = "Подсказка: на ноутбуках ASUS 2012 года USB-флешка часто скрыта внутри подменю «Hard Drive BBS Priorities» как второй жёсткий диск. А клавиша ESC при старте открывает разовое меню выбора загрузки без изменения Boot Option #1.",
                            style = MaterialTheme.typography.bodySmall,
                            color = InkSecondary,
                        )
                    }
                }

                // Пошаговый чеклист настройки BIOS
                steps.forEach { step ->
                    val isDone = step.id in completedIds
                    GlassStepCard(
                        stepNumber = step.number,
                        title = step.title,
                        description = step.description,
                        badgeValue = step.keyBadge,
                        checked = isDone,
                        onToggle = {
                            completedIds = if (isDone) completedIds - step.id else completedIds + step.id
                        },
                        modifier = Modifier.testTag("bios_step_${step.id}"),
                    )
                }

                Spacer(Modifier.height(10.dp))
            }
        }
    }
}

@Composable
private fun AptioRow(
    name: String,
    value: String,
    highlighted: Boolean,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(if (highlighted) InkBlack else Color.Transparent)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = name,
            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
            color = if (highlighted) GlassWhite else InkCharcoal,
            fontWeight = if (highlighted) FontWeight.SemiBold else FontWeight.Normal,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
            color = if (highlighted) GlassWhite else InkSecondary,
            fontWeight = FontWeight.Bold,
        )
    }
}
