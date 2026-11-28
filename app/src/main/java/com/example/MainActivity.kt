package com.example

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.example.ui.navigation.AsusBootHelperNavHost
import com.example.ui.theme.BootForgeTheme

/**
 * Точка входа приложения ASUS Boot Helper.
 * Включает edge-to-edge режим со светлыми системными панелями под бело-серый дизайн Liquid Glass.
 */
class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
        )
        setContent {
            BootForgeTheme {
                AsusBootHelperNavHost()
            }
        }
    }
}
