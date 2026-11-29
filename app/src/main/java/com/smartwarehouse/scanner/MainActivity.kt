package com.smartwarehouse.scanner

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.smartwarehouse.scanner.ui.navigation.AppNavigation
import com.smartwarehouse.scanner.ui.theme.SmartWarehouseTheme
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { SmartWarehouseTheme { AppNavigation() } }
    }
}
