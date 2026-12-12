package com.smartwarehouse.scanner.ui.navigation

import androidx.compose.runtime.Composable
import androidx.navigation.NavType
import androidx.navigation.compose.*
import androidx.navigation.navArgument
import com.smartwarehouse.scanner.ui.backup.BackupScreen
import com.smartwarehouse.scanner.ui.camera.CameraScanScreen
import com.smartwarehouse.scanner.ui.history.HistoryScreen
import com.smartwarehouse.scanner.ui.inventory.CartonListScreen
import com.smartwarehouse.scanner.ui.search.GlobalSearchScreen
import com.smartwarehouse.scanner.ui.search.SearchListSetupScreen
import com.smartwarehouse.scanner.ui.settings.SettingsScreen
import com.smartwarehouse.scanner.ui.warehouse.ZoneListScreen

object Routes {
    const val HOME = "home"
    const val CAMERA = "camera/{zoneId}"
    const val CARTONS = "cartons/{zoneId}"
    const val SEARCH = "search"
    const val SEARCH_LIST = "search_list"
    const val HISTORY = "history"
    const val BACKUP = "backup"
    const val SETTINGS = "settings"
    fun camera(zoneId: String) = "camera/$zoneId"
    fun cartons(zoneId: String) = "cartons/$zoneId"
}

@Composable
fun AppNavigation() {
    val navController = rememberNavController()
    NavHost(navController = navController, startDestination = Routes.SEARCH_LIST) {
        composable(Routes.HOME) {
            ZoneListScreen(
                onOpenCamera = { navController.navigate(Routes.camera(it)) },
                onOpenCartons = { navController.navigate(Routes.cartons(it)) },
                onOpenGlobalSearch = { navController.navigate(Routes.SEARCH) },
                onOpenSearchList = { navController.navigate(Routes.SEARCH_LIST) },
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
        composable(Routes.SEARCH_LIST) {
            SearchListSetupScreen(
                onBack = { navController.popBackStack() },
                onStartScanInZone = { zoneId -> navController.navigate(Routes.camera(zoneId)) }
            )
        }
        composable(Routes.HISTORY) { HistoryScreen(onBack = { navController.popBackStack() }) }
        composable(Routes.BACKUP) { BackupScreen(onBack = { navController.popBackStack() }) }
        composable(Routes.SETTINGS) { SettingsScreen(onBack = { navController.popBackStack() }) }
    }
}
