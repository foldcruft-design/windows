package com.example.ui.navigation

import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Laptop
import androidx.compose.material.icons.filled.Usb
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.R
import com.example.ui.BootForgeViewModel
import com.example.ui.glass.LiquidGlassScaffoldBackdrop
import com.example.ui.glass.LiquidGlassSurface
import com.example.ui.glass.LiquidGlassTone
import com.example.ui.screens.BiosHelpScreen
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.RufusGuideScreen
import com.example.ui.screens.ScriptPreviewScreen
import com.example.ui.screens.UsbFlasherScreen
import com.example.ui.theme.GlassWhite
import com.example.ui.theme.InkBlack
import com.example.ui.theme.InkSecondary

/**
 * Уникальные маршруты навигации BootForge + ASUS Boot Helper.
 */
object AppRoutes {
    const val ROUTE_USB_FLASHER = "usb_flasher"
    const val ROUTE_HOME = "home"
    const val ROUTE_RUFUS_GUIDE = "rufus_guide"
    const val ROUTE_BIOS_HELP = "bios_help"
    const val ROUTE_SCRIPT_PREVIEW = "script_preview"
}

/**
 * Корневой граф навигации с общим фоном [LiquidGlassScaffoldBackdrop]
 * и парящей стеклянной нижней панелью вкладок («Запись USB» и «ASUS / ПК»).
 */
@Composable
fun AsusBootHelperNavHost(
    usbViewModel: BootForgeViewModel,
    navController: NavHostController = rememberNavController(),
) {
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route
    val showBottomBar = currentRoute == AppRoutes.ROUTE_USB_FLASHER || currentRoute == AppRoutes.ROUTE_HOME

    fun switchRootTab(route: String) {
        if (currentRoute == route) return
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    LiquidGlassScaffoldBackdrop(modifier = Modifier.fillMaxSize()) {
        Box(modifier = Modifier.fillMaxSize()) {
            NavHost(
                navController = navController,
                startDestination = AppRoutes.ROUTE_USB_FLASHER,
                enterTransition = {
                    fadeIn(tween(220)) + slideIntoContainer(
                        AnimatedContentTransitionScope.SlideDirection.Start,
                        tween(240),
                        initialOffset = { it / 8 },
                    )
                },
                exitTransition = { fadeOut(tween(170)) },
                popEnterTransition = {
                    fadeIn(tween(200)) + slideIntoContainer(
                        AnimatedContentTransitionScope.SlideDirection.End,
                        tween(240),
                        initialOffset = { it / 8 },
                    )
                },
                popExitTransition = { fadeOut(tween(170)) },
            ) {
                composable(AppRoutes.ROUTE_USB_FLASHER) {
                    UsbFlasherScreen(viewModel = usbViewModel)
                }

                composable(AppRoutes.ROUTE_HOME) {
                    HomeScreen(
                        onOpenRufusGuide = { navController.navigate(AppRoutes.ROUTE_RUFUS_GUIDE) },
                        onOpenBiosHelp = { navController.navigate(AppRoutes.ROUTE_BIOS_HELP) },
                        onOpenScriptPreview = { navController.navigate(AppRoutes.ROUTE_SCRIPT_PREVIEW) },
                    )
                }

                composable(AppRoutes.ROUTE_RUFUS_GUIDE) {
                    RufusGuideScreen(
                        onBack = { navController.popBackStack() },
                        onOpenBiosHelp = { navController.navigate(AppRoutes.ROUTE_BIOS_HELP) },
                    )
                }

                composable(AppRoutes.ROUTE_BIOS_HELP) {
                    BiosHelpScreen(
                        onBack = { navController.popBackStack() },
                    )
                }

                composable(AppRoutes.ROUTE_SCRIPT_PREVIEW) {
                    ScriptPreviewScreen(
                        onBack = { navController.popBackStack() },
                    )
                }
            }

            // Парящая iOS 26 Liquid Glass панель переключения вкладок
            AnimatedVisibility(
                visible = showBottomBar,
                enter = fadeIn(tween(180)) + slideInVertically(tween(220)) { it / 2 },
                exit = fadeOut(tween(150)) + slideOutVertically(tween(180)) { it / 2 },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
            ) {
                LiquidGlassSurface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 420.dp),
                    cornerRadius = 32.dp,
                    tone = LiquidGlassTone.LIGHT,
                    blurRadius = 6.dp,
                    refractionHeight = 18.dp,
                    refractionAmount = 28.dp,
                    shadowElevation = 18.dp,
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(6.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        GlassNavPill(
                            label = stringResource(R.string.tab_usb_flasher),
                            icon = Icons.Filled.Usb,
                            selected = currentRoute == AppRoutes.ROUTE_USB_FLASHER,
                            onClick = { switchRootTab(AppRoutes.ROUTE_USB_FLASHER) },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("nav_tab_usb_flasher"),
                        )
                        GlassNavPill(
                            label = stringResource(R.string.tab_asus_helper),
                            icon = Icons.Filled.Laptop,
                            selected = currentRoute == AppRoutes.ROUTE_HOME,
                            onClick = { switchRootTab(AppRoutes.ROUTE_HOME) },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("nav_tab_asus_helper"),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun GlassNavPill(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    LiquidGlassSurface(
        modifier = modifier
            .height(50.dp)
            .minimumInteractiveComponentSize(),
        cornerRadius = 25.dp,
        tone = if (selected) LiquidGlassTone.DARK else LiquidGlassTone.LIGHT,
        blurRadius = if (selected) 3.dp else 0.dp,
        refractionHeight = if (selected) 12.dp else 6.dp,
        refractionAmount = if (selected) 18.dp else 0.dp,
        shadowElevation = if (selected) 8.dp else 0.dp,
        onClick = onClick,
        contentAlignment = Alignment.Center,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (selected) GlassWhite else InkSecondary,
                modifier = Modifier.size(19.dp),
            )
            Spacer(Modifier.width(7.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = if (selected) GlassWhite else InkBlack,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
