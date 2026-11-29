package com.smartwarehouse.scanner.ui.warehouse

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.smartwarehouse.scanner.database.ZoneWithStats

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ZoneListScreen(
    onOpenCamera: (String) -> Unit,
    onOpenCartons: (String) -> Unit,
    onOpenGlobalSearch: () -> Unit,
    onOpenHistory: () -> Unit,
    onOpenBackup: () -> Unit,
    onOpenSettings: () -> Unit,
    viewModel: ZoneViewModel = hiltViewModel()
) {
    val zones by viewModel.zones.collectAsStateWithLifecycle()
    val searchQuery by viewModel.searchQuery.collectAsStateWithLifecycle()
    var showCreate by remember { mutableStateOf(false) }
    var editingZone by remember { mutableStateOf<ZoneWithStats?>(null) }
    var deletingZone by remember { mutableStateOf<ZoneWithStats?>(null) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Kho hàng V3", fontWeight = FontWeight.Bold) },
                actions = {
                    IconButton(onClick = onOpenGlobalSearch) { Icon(Icons.Default.Search, "Tìm") }
                    IconButton(onClick = onOpenHistory) { Icon(Icons.Default.History, "Lịch sử") }
                    IconButton(onClick = onOpenBackup) { Icon(Icons.Default.Backup, "Sao lưu") }
                    IconButton(onClick = onOpenSettings) { Icon(Icons.Default.Settings, "Cài đặt") }
                }
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { showCreate = true },
                icon = { Icon(Icons.Default.Add, null) },
                text = { Text("Thêm khu vực") }
            )
        }
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = viewModel::onSearchQueryChange,
                placeholder = { Text("Tìm khu vực (Dãy 1, Kho A...)") },
                leadingIcon = { Icon(Icons.Default.Search, null) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)
            )
            if (zones.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("Chưa có khu vực nào. Bấm '+ Thêm khu vực'.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 88.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(zones, key = { it.recordId }) { zone ->
                        ZoneCard(
                            zone = zone,
                            onScan = { onOpenCamera(zone.recordId) },
                            onList = { onOpenCartons(zone.recordId) },
                            onEdit = { editingZone = zone },
                            onDelete = { deletingZone = zone }
                        )
                    }
                }
            }
        }
    }

    if (showCreate) {
        ZoneEditorDialog("Tạo khu vực mới", "", "", { showCreate = false }) { n, d ->
            viewModel.createZone(n, d); showCreate = false
        }
    }
    editingZone?.let { z ->
        ZoneEditorDialog("Sửa khu vực", z.name, z.description, { editingZone = null }) { n, d ->
            viewModel.updateZone(z.recordId, n, d); editingZone = null
        }
    }
    deletingZone?.let { z ->
        AlertDialog(
            onDismissRequest = { deletingZone = null },
            title = { Text("Xác nhận xóa") },
            text = { Text("Xóa '${z.name}' và toàn bộ ${z.inStockCount + z.exportedCount} thùng bên trong?") },
            confirmButton = {
                TextButton(onClick = { viewModel.deleteZone(z.recordId); deletingZone = null }) {
                    Text("Xóa", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { deletingZone = null }) { Text("Hủy") } }
        )
    }
}

@Composable
private fun ZoneCard(
    zone: ZoneWithStats, onScan: () -> Unit, onList: () -> Unit,
    onEdit: () -> Unit, onDelete: () -> Unit
) {
    Card(Modifier.fillMaxWidth(), elevation = CardDefaults.cardElevation(2.dp)) {
        Column(Modifier.padding(16.dp)) {
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(zone.name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    if (zone.description.isNotBlank()) Text(zone.description, style = MaterialTheme.typography.bodySmall)
                }
                IconButton(onClick = onEdit) { Icon(Icons.Default.Edit, "Sửa") }
                IconButton(onClick = onDelete) { Icon(Icons.Default.Delete, "Xóa", tint = MaterialTheme.colorScheme.error) }
            }
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Text("Đang lưu: ${zone.inStockCount}", fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary)
                Text("Đã xuất: ${zone.exportedCount}", color = MaterialTheme.colorScheme.secondary)
            }
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onScan, Modifier.weight(1f)) {
                    Icon(Icons.Default.CameraAlt, null); Spacer(Modifier.width(6.dp)); Text("Quét OCR")
                }
                OutlinedButton(onClick = onList, Modifier.weight(1f)) {
                    Icon(Icons.Default.Inventory2, null); Spacer(Modifier.width(6.dp)); Text("DS Thùng")
                }
            }
        }
    }
}

@Composable
private fun ZoneEditorDialog(
    title: String, initName: String, initDesc: String,
    onDismiss: () -> Unit, onConfirm: (String, String) -> Unit
) {
    var name by remember { mutableStateOf(initName) }
    var desc by remember { mutableStateOf(initDesc) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text("Tên khu vực") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(desc, { desc = it }, label = { Text("Ghi chú") }, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = { TextButton(enabled = name.isNotBlank(), onClick = { onConfirm(name, desc) }) { Text("Lưu") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Hủy") } }
    )
}
