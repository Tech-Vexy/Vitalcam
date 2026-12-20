package com.vitalcam.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.activity.compose.setContent
import com.vitalcam.app.navigation.AppNavHost
import com.vitalcam.app.ui.theme.VitalCamTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            VitalCamTheme {
                AppNavHost()
            }
        }
    }
}