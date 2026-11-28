package com.example.ui.screens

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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.SettingsApplications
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.ScriptGenerator
import com.example.ui.components.GlassButton
import com.example.ui.components.GlassPill
import com.example.ui.components.GlassStepCard
import com.example.ui.components.GlassTopBar
import com.example.ui.glass.LiquidGlassSurface
import com.example.ui.glass.LiquidGlassTone
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.InkBlack
import com.example.ui.theme.InkSecondary
import com.example.util.BatFileStorage

private data class RufusStep(
    val id: Int,
    val number: String,
    val title: String,
    val description: String,
    val valueBadge: String? = null,
)

/**
 * Экран пошаговой инструкции настройки Rufus строго под ASUS Legacy BIOS (MBR + FAT32).
 */
@Composable
fun RufusGuideScreen(
    onBack: () -> Unit,
    onOpenBiosHelp: () -> Unit,
) {
    val context = LocalContext.current
    val steps = remember {
        listOf(
            RufusStep(
                id = 1,
                number = "01",
                title = "Скачайте Rufus на ПК",
                description = "Загрузите бесплатную портативную версию Rufus с официального сайта rufus.ie и запустите от имени администратора.",
                valueBadge = "rufus.ie",
            ),
            RufusStep(
                id = 2,
                number = "02",
                title = "Выберите флешку и ISO-образ",
                description = "В поле «Устройство» укажите вашу USB-флешку (желательно 8–32 ГБ, порт USB 2.0), затем нажмите «ВЫБРАТЬ» и укажите файл .iso.",
            ),
            RufusStep(
                id = 3,
                number = "03",
                title = "Схема раздела: строго MBR",
                description = "В пункте «Схема раздела» выберите MBR. Старый ASUS Aptio 2012 без UEFI не умеет загружаться с GPT-разметки.",
                valueBadge = "MBR",
            ),
            RufusStep(
                id = 4,
                number = "04",
                title = "Целевая система: BIOS (или UEFI-CSM)",
                description = "Убедитесь, что в поле «Целевая система» автоматически установилось значение «BIOS (или UEFI-CSM)».",
                valueBadge = "BIOS / CSM",
            ),
            RufusStep(
                id = 5,
                number = "05",
                title = "Файловая система: строго FAT32",
                description = "В разделе «Параметры форматирования» выберите файловую систему FAT32. Если образ содержит файл >4 ГБ, используйте Windows 10/Linux с install.esd или FAT32 (по умолчанию).",
                valueBadge = "FAT32",
            ),
            RufusStep(
                id = 6,
                number = "06",
                title = "Нажмите «СТАРТ» и дождитесь «ГОТОВ»",
                description = "Подтвердите очистку флешки. Когда полоса прогресса станет зелёной («ГОТОВ»), безопасно извлеките накопитель и переходите к настройке BIOS.",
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
                    title = stringResource(R.string.rufus_screen_title),
                    subtitle = stringResource(R.string.rufus_screen_subtitle),
                    onBackClick = onBack,
                )

                // Сводная стеклянная шпаргалка параметров Rufus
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
                                text = "Итоговые параметры Rufus",
                                style = MaterialTheme.typography.titleSmall,
                                color = InkBlack,
                            )
                            GlassPill(
                                text = "${completedIds.size} / ${steps.size}",
                                filled = completedIds.size == steps.size,
                            )
                        }
                        HorizontalDivider(color = HairlineBorder.copy(alpha = 0.6f))
                        RufusSummaryRow("Схема раздела", "MBR")
                        RufusSummaryRow("Целевая система", "BIOS (или UEFI-CSM)")
                        RufusSummaryRow("Файловая система", "FAT32")
                        RufusSummaryRow("Размер кластера", "По умолчанию")
                    }
                }

                // Интерактивный список шагов (нажатие отмечает шаг выполненным)
                steps.forEach { step ->
                    val isDone = step.id in completedIds
                    GlassStepCard(
                        stepNumber = step.number,
                        title = step.title,
                        description = step.description,
                        badgeValue = step.valueBadge,
                        checked = isDone,
                        onToggle = {
                            completedIds = if (isDone) completedIds - step.id else completedIds + step.id
                        },
                        modifier = Modifier.testTag("rufus_step_${step.id}"),
                    )
                }

                GlassButton(
                    text = stringResource(R.string.rufus_open_site),
                    icon = Icons.Filled.Public,
                    tone = LiquidGlassTone.LIGHT,
                    onClick = { BatFileStorage.openUrlSafely(context, ScriptGenerator.RUFUS_URL) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("rufus_open_website_button"),
                )

                GlassButton(
                    text = stringResource(R.string.rufus_go_bios),
                    icon = Icons.Filled.SettingsApplications,
                    tone = LiquidGlassTone.DARK,
                    onClick = onOpenBiosHelp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("rufus_next_bios_button"),
                )

                Spacer(Modifier.height(10.dp))
            }
        }
    }
}

@Composable
private fun RufusSummaryRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = InkSecondary,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelMedium,
            color = InkBlack,
            fontWeight = FontWeight.Bold,
        )
    }
}
