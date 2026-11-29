package com.smartwarehouse.scanner.ui.inventory

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.smartwarehouse.scanner.database.CartonEntity
import com.smartwarehouse.scanner.database.CartonStatus
import java.text.SimpleDateFormat
import java.util.*

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun CartonListScreen(
    onBack: () -> Unit,
    onOpenCamera: (String) -> Unit,
    viewModel: CartonListViewModel = hiltViewModel()
) {
    val zoneName by viewModel.zoneName.collectAsStateWithLifecycle()
    val cartons by viewModel.cartons.collectAsStateWithLifecycle()
    val query by viewModel.searchQuery.collectAsStateWithLifecycle()
    val filter by viewModel.statusFilter.collectAsStateWithLifecycle()
    val sort by viewModel.sortOption.collectAsStateWithLifecycle()
    val selected by viewModel.selectedIds.collectAsStateWithLifecycle()

    var viewingCarton by remember { mutableStateOf<CartonEntity?>(null) }
    var editingCarton by remember { mutableStateOf<CartonEntity?>(null) }
    var confirmBulkDelete by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (selected.isEmpty()) "$zoneName (${cartons.size})" else "Đã chọn ${selected.size}") },
                navigationIcon = {
                    IconButton(onClick = { if (selected.isNotEmpty()) viewModel.clearSelection() else onBack() }) {
                        Icon(if (selected.isNotEmpty()) Icons.Default.Close else Icons.AutoMirrored.Filled.ArrowBack, "Quay lại")
                    }
                },
                actions = {
                    if (selected.isNotEmpty()) {
                        IconButton(onClick = { confirmBulkDelete = true }) {
                            Icon(Icons.Default.Delete, "Xóa nhiều", tint = MaterialTheme.colorScheme.error)
                        }
                    } else {
                        IconButton(onClick = {
                            viewModel.sortOption.value = when (sort) {
                                SortOption.NEWEST -> SortOption.OLDEST
                                SortOption.OLDEST -> SortOption.MATERIAL_ASC
                                SortOption.MATERIAL_ASC -> SortOption.NEWEST
                            }
                        }) { Icon(Icons.Default.Sort, "Sắp xếp") }
                    }
                }
            )
        },
        floatingActionButton = {
            FloatingActionButton(onClick = { onOpenCamera(viewModel.zoneId) }) {
                Icon(Icons.Default.CameraAlt, "Quét thêm")
            }
        }
    ) { p ->
        Column(Modifier.fillMaxSize().padding(p)) {
            OutlinedTextField(
                value = query, onValueChange = { viewModel.searchQuery.value = it },
                placeholder = { Text("Lọc theo mã, tên SP, PO, Lot, ngày...") },
                leadingIcon = { Icon(Icons.Default.Search, null) }, singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)
            )
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(filter == StatusFilter.ALL, { viewModel.statusFilter.value = StatusFilter.ALL }, { Text("Tất cả") })
                FilterChip(filter == StatusFilter.IN_STOCK, { viewModel.statusFilter.value = StatusFilter.IN_STOCK }, { Text("Đang lưu") })
                FilterChip(filter == StatusFilter.EXPORTED, { viewModel.statusFilter.value = StatusFilter.EXPORTED }, { Text("Đã xuất") })
            }
            if (cartons.isEmpty()) {
                Box(Modifier.fillMaxSize(), Alignment.Center) { Text("Không có thùng nào.") }
            } else {
                LazyColumn(contentPadding = PaddingValues(12.dp, 8.dp, 12.dp, 88.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(cartons, key = { it.recordId }) { c ->
                        val isSel = c.recordId in selected
                        Card(
                            colors = CardDefaults.cardColors(
                                containerColor = if (isSel) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface
                            ),
                            modifier = Modifier.fillMaxWidth().combinedClickable(
                                onClick = { if (selected.isNotEmpty()) viewModel.toggleSelect(c.recordId) else viewingCarton = c },
                                onLongClick = { viewModel.toggleSelect(c.recordId) }
                            )
                        ) {
                            Column(Modifier.padding(12.dp)) {
                                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                                    Text(c.materialCode.ifBlank { c.code.ifBlank { c.barcodeValue.ifBlank { "Chưa rõ mã" } } }, fontWeight = FontWeight.Bold)
                                    Text(
                                        if (c.status == CartonStatus.EXPORTED) "ĐÃ XUẤT" else "TRONG KHO",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (c.status == CartonStatus.EXPORTED) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primary
                                    )
                                }
                                if (c.productName.isNotBlank()) Text(c.productName, style = MaterialTheme.typography.bodySmall)
                                Text("SL: ${c.quantity.ifBlank { "-" }} | PO: ${c.poNumber.ifBlank { "-" }} \vert{} Lot: ${c.lotNumber.ifBlank { "-" }}", style = MaterialTheme.typography.bodySmall)
                                Text("Nhập: ${formatTime(c.importedAt)}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }
    }

    viewingCarton?.let { c ->
        AlertDialog(
            onDismissRequest = { viewingCarton = null },
            title = { Text("Chi tiết thùng") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("ID: ${c.recordId.take(8)}...", style = MaterialTheme.typography.labelSmall)
                    Text("Material Code: ${c.materialCode}")
                    Text("Code: ${c.code}")
                    Text("Product: ${c.productName}")
                    Text("Spec: ${c.specification}")
                    Text("Qty: ${c.quantity}")
                    Text("PO: ${c.poNumber} \vert{} Lot:${c.lotNumber}")
                    Text("Date: ${c.date} \vert{} Supplier:${c.supplier}")
                    Text("Barcode: ${c.barcodeValue}")
                    Text("Trạng thái: ${c.status}")
                    HorizontalDivider(Modifier.padding(vertical = 4.dp))
                    Text("Raw OCR:\n${c.rawOcrText}", style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = {
                Row {
                    TextButton(onClick = { editingCarton = c; viewingCarton = null }) { Text("Sửa") }
                    if (c.status == CartonStatus.IN_STOCK) {
                        TextButton(onClick = { viewModel.exportCarton(c.recordId); viewingCarton = null }) { Text("Xuất kho") }
                    } else {
                        TextButton(onClick = { viewModel.restoreCarton(c.recordId); viewingCarton = null }) { Text("Khôi phục") }
                    }
                    TextButton(onClick = { viewModel.deleteOne(c.recordId); viewingCarton = null }) { Text("Xóa", color = MaterialTheme.colorScheme.error) }
                }
            }
        )
    }

    editingCarton?.let { c ->
        CartonEditDialog(c, { editingCarton = null }) { updated ->
            viewModel.updateCarton(updated); editingCarton = null
        }
    }

    if (confirmBulkDelete) {
        AlertDialog(
            onDismissRequest = { confirmBulkDelete = false },
            title = { Text("Xóa ${selected.size} thùng?") },
            text = { Text("Các thùng đã chọn sẽ bị xóa khỏi danh sách khu vực.") },
            confirmButton = { TextButton(onClick = { viewModel.deleteSelected(); confirmBulkDelete = false }) { Text("Xóa", color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton(onClick = { confirmBulkDelete = false }) { Text("Hủy") } }
        )
    }
}

@Composable
private fun CartonEditDialog(c: CartonEntity, onDismiss: () -> Unit, onSave: (CartonEntity) -> Unit) {
    var mat by remember { mutableStateOf(c.materialCode) }
    var code by remember { mutableStateOf(c.code) }
    var name by remember { mutableStateOf(c.productName) }
    var spec by remember { mutableStateOf(c.specification) }
    var qty by remember { mutableStateOf(c.quantity) }
    var po by remember { mutableStateOf(c.poNumber) }
    var lot by remember { mutableStateOf(c.lotNumber) }
    var date by remember { mutableStateOf(c.date) }
    var sup by remember { mutableStateOf(c.supplier) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Chỉnh sửa thông tin thùng") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(mat, { mat = it }, label = { Text("Material Code") }, singleLine = true)
                OutlinedTextField(code, { code = it }, label = { Text("Code") }, singleLine = true)
                OutlinedTextField(name, { name = it }, label = { Text("Product Name") }, singleLine = true)
                OutlinedTextField(spec, { spec = it }, label = { Text("Specification") }, singleLine = true)
                OutlinedTextField(qty, { qty = it }, label = { Text("Quantity") }, singleLine = true)
                OutlinedTextField(po, { po = it }, label = { Text("PO Number") }, singleLine = true)
                OutlinedTextField(lot, { lot = it }, label = { Text("Lot Number") }, singleLine = true)
                OutlinedTextField(date, { date = it }, label = { Text("Date") }, singleLine = true)
                OutlinedTextField(sup, { sup = it }, label = { Text("Supplier") }, singleLine = true)
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onSave(c.copy(materialCode = mat, code = code, productName = name, specification = spec, quantity = qty, poNumber = po, lotNumber = lot, date = date, supplier = sup))
            }) { Text("Lưu") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Hủy") } }
    )
}

private fun formatTime(ms: Long): String = SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault()).format(Date(ms))
