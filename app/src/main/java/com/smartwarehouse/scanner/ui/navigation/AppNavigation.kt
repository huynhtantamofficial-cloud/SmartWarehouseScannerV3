package com.smartwarehouse.scanner.ui.navigation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.navigation.NavType
import androidx.navigation.compose.*
import androidx.navigation.navArgument
import com.smartwarehouse.scanner.ui.camera.CameraScanScreen
import com.smartwarehouse.scanner.ui.history.HistoryScreen
import com.smartwarehouse.scanner.ui.inventory.CartonListScreen
import com.smartwarehouse.scanner.ui.search.GlobalSearchScreen
import com.smartwarehouse.scanner.ui.backup.BackupScreen
import com.smartwarehouse.scanner.ui.settings.SettingsScreen
import com.smartwarehouse.scanner.ui.warehouse.ZoneListScreen

object Routes {
    const val HOME = "home"
    const val CAMERA = "camera/{zoneId}"
    const val CARTONS = "cartons/{zoneId}"
    const val SEARCH = "search"
    const val HISTORY = "history"
    const val BACKUP = "backup"
    const val SETTINGS = "settings"
    fun camera(zoneId: String) = "camera/$zoneId"
    fun cartons(zoneId: String) = "cartons/$zoneId"
}

@Composable
fun AppNavigation() {
    val navController = rememberNavController()
    NavHost(navController = navController, startDestination = Routes.HOME) {
        composable(Routes.HOME) {
            ZoneListScreen(
                onOpenCamera = { navController.navigate(Routes.camera(it)) },
                onOpenCartons = { navController.navigate(Routes.cartons(it)) },
                onOpenGlobalSearch = { navController.navigate(Routes.SEARCH) },
                onOpenHistory = { navController.navigate(Routes.HISTORY) },
                onOpenBackup = { navController.navigate(Routes.BACKUP) },
                onOpenSettings = { navController.navigate(Routes.SETTINGS) }
            )
        }
        composable(Routes.CAMERA, listOf(navArgument("zoneId") { type = NavType.StringType })) {
            CameraScanScreen(onBack = { navController.popBackStack() })
        }
        composable(Routes.CARTONS, listOf(navArgument("zoneId") { type = NavType.StringType })) {
            CartonListScreen(
                onBack = { navController.popBackStack() },
                onOpenCamera = { navController.navigate(Routes.camera(it)) }
            )
        }
        composable(Routes.SEARCH) { GlobalSearchScreen(onBack = { navController.popBackStack() }) }
        composable(Routes.HISTORY) { HistoryScreen(onBack = { navController.popBackStack() }) }
        composable(Routes.BACKUP) { BackupScreen(onBack = { navController.popBackStack() }) }
        composable(Routes.SETTINGS) { SettingsScreen(onBack = { navController.popBackStack() }) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PlaceholderScreen(title: String, onBack: () -> Unit) {
    Scaffold(topBar = {
        TopAppBar(
            title = { Text(title) },
            navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Quay lại") } }
        )
    }) { p -> Box(Modifier.fillMaxSize().padding(p), Alignment.Center) { Text(title) } }
}
