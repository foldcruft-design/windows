package com.example

import android.content.Intent
import android.graphics.Color
import android.hardware.usb.UsbManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import com.example.ui.BootForgeViewModel
import com.example.ui.navigation.AsusBootHelperNavHost
import com.example.ui.theme.BootForgeTheme

/**
 * Точка входа объединённого приложения BootForge (OTG-запись Windows USB без root + ASUS Boot Helper).
 * Включает edge-to-edge режим со светлыми системными панелями под бело-серый дизайн Liquid Glass.
 */
class MainActivity : ComponentActivity() {

    private val bootForgeViewModel: BootForgeViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
        )
        setContent {
            BootForgeTheme {
                AsusBootHelperNavHost(usbViewModel = bootForgeViewModel)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.action == UsbManager.ACTION_USB_DEVICE_ATTACHED) {
            bootForgeViewModel.refreshUsbDrives()
        }
    }
}
