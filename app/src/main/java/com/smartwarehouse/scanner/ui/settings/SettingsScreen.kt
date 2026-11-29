package com.smartwarehouse.scanner.ui.settings

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.smartwarehouse.scanner.settings.ScanSettings
import com.smartwarehouse.scanner.settings.ScanSettingsRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject
import kotlin.math.roundToInt

@HiltViewModel
class SettingsViewModel @Inject constructor(private val repo: ScanSettingsRepository) : ViewModel() {
    val settings = repo.settingsFlow.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), ScanSettings())
    fun setAntiDup(enabled: Boolean) { viewModelScope.launch { repo.updateAntiDuplicate(enabled) } }
    fun setCooldown(sec: Int) { viewModelScope.launch { repo.updateCooldownSeconds(sec) } }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(onBack: () -> Unit, viewModel: SettingsViewModel = hiltViewModel()) {
    val s by viewModel.settings.collectAsStateWithLifecycle()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Cài đặt quét OCR") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Quay lại") } }
            )
        }
    ) { p ->
        Column(Modifier.fillMaxSize().padding(p).padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Chống quét lặp tem đang đứng trước camera", style = MaterialTheme.typography.titleMedium)
                    Text("Giữ nguyên 1 bản ghi khi cùng 1 tem vẫn nằm trong khung hình", style = MaterialTheme.typography.bodySmall)
                }
                Switch(checked = s.antiDuplicateEnabled, onCheckedChange = viewModel::setAntiDup)
            }

            Column {
                Text("Thời gian chờ chống lặp: ${s.cooldownSeconds} giây", style = MaterialTheme.typography.titleMedium)
                Slider(
                    value = s.cooldownSeconds.toFloat(),
                    onValueChange = { viewModel.setCooldown(it.roundToInt()) },
                    valueRange = 1f..15f,
                    steps = 13
                )
            }
        }
    }
}
