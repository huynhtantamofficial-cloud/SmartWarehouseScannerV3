package com.smartwarehouse.scanner.ui.backup

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.smartwarehouse.scanner.backup.BackupManager
import com.smartwarehouse.scanner.backup.WarehouseBackupEnvelope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.*
import javax.inject.Inject

@HiltViewModel
class BackupViewModel @Inject constructor(val manager: BackupManager) : ViewModel() {
    private val _lastBackup = MutableStateFlow(manager.getLastBackupTime())
    val lastBackup = _lastBackup.asStateFlow()

    private val _message = MutableStateFlow("")
    val message = _message.asStateFlow()

    private val _pendingRestore = MutableStateFlow<WarehouseBackupEnvelope?>(null)
    val pendingRestore = _pendingRestore.asStateFlow()

    fun refreshTime() { _lastBackup.value = manager.getLastBackupTime() }
    fun setMessage(msg: String) { _message.value = msg }

    fun prepareRestore(rawJson: String) {
        manager.validateBackup(rawJson)
            .onSuccess { _pendingRestore.value = it }
            .onFailure { _message.value = "Lỗi file backup: ${it.message}" }
    }

    fun confirmRestore() {
        val env = _pendingRestore.value ?: return
        viewModelScope.launch {
            manager.restoreFromEnvelope(env)
                .onSuccess { _message.value = "Phục hồi thành công: ${env.zones.size} khu vực, ${env.cartons.size} thùng." }
                .onFailure { _message.value = "Phục hồi thất bại: ${it.message}" }
            _pendingRestore.value = null
        }
    }

    fun cancelRestore() { _pendingRestore.value = null }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BackupScreen(onBack: () -> Unit, viewModel: BackupViewModel = hiltViewModel()) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val lastBackup by viewModel.lastBackup.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()
    val pending by viewModel.pendingRestore.collectAsStateWithLifecycle()
    val fmt = remember { SimpleDateFormat("dd/MM/yyyy HH:mm:ss", Locale.getDefault()) }

    val saveLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) {
            scope.launch {
                runCatching {
                    val data = viewModel.manager.createBackupJson()
                    context.contentResolver.openOutputStream(uri)?.use { it.write(data.toByteArray()) }
                    viewModel.refreshTime()
                    viewModel.setMessage("Đã lưu file backup thành công vào bộ nhớ máy.")
                }.onFailure { viewModel.setMessage("Lỗi lưu file: ${it.message}") }
            }
        }
    }

    val restoreLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching {
                val raw = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }.orEmpty()
                viewModel.prepareRestore(raw)
            }.onFailure { viewModel.setMessage("Không đọc được file: ${it.message}") }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Sao lưu & Phục hồi") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Quay lại") } }
            )
        }
    ) { p ->
        Column(Modifier.fillMaxSize().padding(p).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp)) {
                    Text("Lần sao lưu gần nhất", fontWeight = FontWeight.Bold)
                    Text(if (lastBackup == 0L) "Chưa từng sao lưu" else fmt.format(Date(lastBackup)))
                }
            }

            Button(
                onClick = { saveLauncher.launch("warehouse_v3_backup_${System.currentTimeMillis()}.json") },
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Default.Save, null); Spacer(Modifier.width(8.dp)); Text("Xuất file Backup vào máy")
            }

            OutlinedButton(
                onClick = {
                    scope.launch {
                        runCatching {
                            val uri = viewModel.manager.exportToShareableUri()
                            viewModel.refreshTime()
                            val intent = Intent(Intent.ACTION_SEND).apply {
                                type = "application/json"
                                putExtra(Intent.EXTRA_STREAM, uri)
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                            context.startActivity(Intent.createChooser(intent, "Chia sẻ file Backup"))
                        }.onFailure { viewModel.setMessage("Lỗi chia sẻ: ${it.message}") }
                    }
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Default.Share, null); Spacer(Modifier.width(8.dp)); Text("Chia sẻ file Backup (Zalo/Drive...)")
            }

            OutlinedButton(
                onClick = { restoreLauncher.launch(arrayOf("application/json", "*/*")) },
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Default.Restore, null); Spacer(Modifier.width(8.dp)); Text("Phục hồi từ file Backup")
            }

            if (message.isNotBlank()) {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
                    Text(message, modifier = Modifier.padding(12.dp))
                }
            }
        }
    }

    pending?.let { env ->
        AlertDialog(
            onDismissRequest = viewModel::cancelRestore,
            title = { Text("Xác nhận phục hồi dữ liệu") },
            text = { Text("File hợp lệ (${env.zones.size} khu vực, ${env.cartons.size} thùng). Phục hồi sẽ ghi đè dữ liệu hiện tại. Bạn có chắc chắn?") },
            confirmButton = { TextButton(onClick = viewModel::confirmRestore) { Text("Đồng ý ghi đè", color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton(onClick = viewModel::cancelRestore) { Text("Hủy") } }
        )
    }
}
