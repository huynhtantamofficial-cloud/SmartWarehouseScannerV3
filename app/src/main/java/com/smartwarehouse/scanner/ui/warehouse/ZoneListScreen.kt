package com.smartwarehouse.scanner.ui.warehouse
import com.smartwarehouse.scanner.salary.SalaryMainDialog

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.smartwarehouse.scanner.database.CartonEntity
import com.smartwarehouse.scanner.database.CartonStatus
import com.smartwarehouse.scanner.database.CartonWithZone
import com.smartwarehouse.scanner.database.ZoneWithStats
import com.smartwarehouse.scanner.inventory.LabelImageStore
import com.smartwarehouse.scanner.ui.inventory.ZoomableImageViewerDialog
import java.text.SimpleDateFormat
import java.util.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ZoneListScreen(
    onOpenCamera: (String) -> Unit,
    onOpenCartons: (String) -> Unit,
    onOpenGlobalSearch: () -> Unit,
    onOpenSearchList: () -> Unit = {},
    onOpenHistory: () -> Unit,
    onOpenBackup: () -> Unit,
    onOpenSettings: () -> Unit,
    viewModel: ZoneViewModel = hiltViewModel()
) {
    val zones by viewModel.zones.collectAsStateWithLifecycle()
    val matchedCartons by viewModel.matchedCartons.collectAsStateWithLifecycle()
    val searchQuery by viewModel.searchQuery.collectAsStateWithLifecycle()
    var showCreate by remember { mutableStateOf(false) }
    var editingZone by remember { mutableStateOf<ZoneWithStats?>(null) }
    var deletingZone by remember { mutableStateOf<ZoneWithStats?>(null) }
    var zoomingCarton by remember { mutableStateOf<CartonEntity?>(null) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Kho hàng V3", fontWeight = FontWeight.Bold) },
                actions = {
                    TextButton(onClick = onOpenSearchList) {
                        Icon(Icons.Default.PlaylistAddCheck, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Tìm List")
                    }
                    IconButton(onClick = onOpenGlobalSearch) { Icon(Icons.Default.Search, "Tìm") }
                    IconButton(onClick = onOpenHistory) { Icon(Icons.Default.History, "Lịch sử") }
                    var showSalary by remember { mutableStateOf(false) }; if (showSalary) SalaryMainDialog(onDismiss = { showSalary = false }); IconButton(onClick = { showSalary = true }) { Icon(Icons.Default.Payments, "Tính lương") }; IconButton(onClick = onOpenBackup) { Icon(Icons.Default.Backup, "Sao lưu") }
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
                placeholder = { Text("Tìm khu vực, mã Code, tên SP, PO, Lot...") },
                leadingIcon = { Icon(Icons.Default.Search, null) },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = { viewModel.onSearchQueryChange("") }) {
                            Icon(Icons.Default.Clear, "Xóa tìm kiếm")
                        }
                    }
                },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)
            )

            val hasQuery = searchQuery.trim().isNotEmpty()
            if (zones.isEmpty() && (!hasQuery || matchedCartons.isEmpty())) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        if (hasQuery) "Không tìm thấy khu vực hoặc mã hàng nào khớp '$searchQuery'."
                        else "Chưa có khu vực nào. Bấm '+ Thêm khu vực'.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 88.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (hasQuery && matchedCartons.isNotEmpty()) {
                        item(key = "header_cartons") {
                            val zoneNames = matchedCartons.map { it.zoneName }.distinct().joinToString(", ")
                            Text(
                                "Tìm thấy ${matchedCartons.size} thùng tại: $zoneNames",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        items(matchedCartons, key = { "c_${it.carton.recordId}" }) { item ->
                            HomeCartonResultCard(
                                item = item,
                                onOpenZone = { onOpenCartons(item.carton.zoneId) },
                                onZoomImage = { zoomingCarton = item.carton },
                                onExport = { viewModel.exportCarton(item.carton.recordId) },
                                onRestore = { viewModel.restoreCarton(item.carton.recordId) }
                            )
                        }
                    }
                    if (zones.isNotEmpty()) {
                        if (hasQuery) {
                            item(key = "header_zones") {
                                Text("Khu vực khớp (${zones.size})", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                            }
                        }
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
    }

    zoomingCarton?.let { zc ->
        ZoomableImageViewerDialog(carton = zc, onDismiss = { zoomingCarton = null })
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
private fun HomeCartonResultCard(
    item: CartonWithZone,
    onOpenZone: () -> Unit,
    onZoomImage: () -> Unit,
    onExport: () -> Unit,
    onRestore: () -> Unit
) {
    val context = LocalContext.current
    val c = item.carton
    val fmt = remember { SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault()) }
    val hasImage = remember(c.recordId) { LabelImageStore.imageFile(context, c.recordId).exists() }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                Text(
                    c.materialCode.ifBlank { c.code.ifBlank { c.barcodeValue.ifBlank { "Không rõ mã" } } },
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )
                Badge { Text("Vị trí: ${item.zoneName}") }
            }
            if (c.productName.isNotBlank()) Text("SP: ${c.productName}", style = MaterialTheme.typography.bodySmall)
            if (c.specification.isNotBlank()) Text("Spec: ${c.specification}", style = MaterialTheme.typography.bodySmall)
            Text("SL: ${c.quantity.ifBlank { "-" }} | PO: ${c.poNumber.ifBlank { "-" }} | Lot: ${c.lotNumber.ifBlank { "-" }}", style = MaterialTheme.typography.bodySmall)
            if (c.date.isNotBlank()) Text("Ngày: ${c.date}", style = MaterialTheme.typography.bodySmall)
            if (c.supplier.isNotBlank()) Text("NCC: ${c.supplier}", style = MaterialTheme.typography.bodySmall)
            if (c.barcodeValue.isNotBlank()) Text("Barcode: ${c.barcodeValue}", style = MaterialTheme.typography.bodySmall)
            Text("Nhập: ${fmt.format(Date(c.importedAt))} | ${if (c.status == CartonStatus.IN_STOCK) "TRONG KHO" else "ĐÃ XUẤT"}", style = MaterialTheme.typography.labelSmall)
            if (c.rawOcrText.isNotBlank()) {
                HorizontalDivider(Modifier.padding(vertical = 4.dp))
                Text("Toàn bộ nội dung tem:", fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.labelMedium)
                Text(c.rawOcrText, style = MaterialTheme.typography.bodySmall)
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (hasImage) {
                    OutlinedButton(onClick = onZoomImage) {
                        Icon(Icons.Default.Image, null, Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Ảnh tem")
                    }
                }
                TextButton(onClick = onOpenZone) { Text("Mở khu vực") }
                if (c.status == CartonStatus.IN_STOCK) {
                    Button(onClick = onExport, Modifier.weight(1f)) { Text("ĐÃ XUẤT") }
                } else {
                    OutlinedButton(onClick = onRestore, Modifier.weight(1f)) { Text("KHÔI PHỤC") }
                }
            }
        }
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
