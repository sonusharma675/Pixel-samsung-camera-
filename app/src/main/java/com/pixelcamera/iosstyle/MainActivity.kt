package com.pixelcamera.iosstyle

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.remember
import com.pixelcamera.iosstyle.data.SettingsRepository
import com.pixelcamera.iosstyle.ui.screens.CameraScreen
import com.pixelcamera.iosstyle.ui.theme.AppleStyleCameraTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        setContent {
            AppleStyleCameraTheme {
                val settingsRepository = remember { SettingsRepository(applicationContext) }
                CameraScreen(settingsRepository = settingsRepository)
            }
        }
    }
}
