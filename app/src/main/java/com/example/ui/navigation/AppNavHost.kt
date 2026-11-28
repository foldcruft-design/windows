package com.example.ui.navigation

import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.example.ui.glass.LiquidGlassScaffoldBackdrop
import com.example.ui.screens.BiosHelpScreen
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.RufusGuideScreen
import com.example.ui.screens.ScriptPreviewScreen

/**
 * Уникальные маршруты навигации для ASUS Boot Helper.
 */
object AppRoutes {
    const val ROUTE_HOME = "home"
    const val ROUTE_RUFUS_GUIDE = "rufus_guide"
    const val ROUTE_BIOS_HELP = "bios_help"
    const val ROUTE_SCRIPT_PREVIEW = "script_preview"
}

/**
 * Корневой граф навигации, обёрнутый в общий [LiquidGlassScaffoldBackdrop],
 * чтобы эффект преломления жидкого стекла работал плавно на всех экранах.
 */
@Composable
fun AsusBootHelperNavHost(
    navController: NavHostController = rememberNavController(),
) {
    LiquidGlassScaffoldBackdrop(modifier = Modifier.fillMaxSize()) {
        NavHost(
            navController = navController,
            startDestination = AppRoutes.ROUTE_HOME,
            enterTransition = {
                fadeIn(tween(220)) + slideIntoContainer(
                    AnimatedContentTransitionScope.SlideDirection.Start,
                    tween(240),
                    initialOffset = { it / 6 },
                )
            },
            exitTransition = { fadeOut(tween(180)) },
            popEnterTransition = {
                fadeIn(tween(200)) + slideIntoContainer(
                    AnimatedContentTransitionScope.SlideDirection.End,
                    tween(240),
                    initialOffset = { it / 6 },
                )
            },
            popExitTransition = { fadeOut(tween(180)) },
        ) {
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
    }
}
