package com.smartwarehouse.scanner.ui.inventory

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.smartwarehouse.scanner.database.CartonEntity
import com.smartwarehouse.scanner.database.CartonStatus
import com.smartwarehouse.scanner.inventory.DuplicatePlan
import com.smartwarehouse.scanner.inventory.LabelImageStore
import com.smartwarehouse.scanner.ui.search.CatalogStatusBanner
import java.text.SimpleDateFormat
import java.util.*

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun CartonListScreen(
    onBack: () -> Unit,
    onOpenCamera: (String) -> Unit,
    viewModel: CartonListViewModel = hiltViewModel()
) {
    val context = LocalContext.current
    val zoneName by viewModel.zoneName.collectAsStateWithLifecycle()
    val cartons by viewModel.cartons.collectAsStateWithLifecycle()
    val query by viewModel.searchQuery.collectAsStateWithLifecycle()
    val filter by viewModel.statusFilter.collectAsStateWithLifecycle()
    val sort by viewModel.sortOption.collectAsStateWithLifecycle()
    val selected by viewModel.selectedIds.collectAsStateWithLifecycle()

    var showSortMenu by remember { mutableStateOf(false) }
    var showManualDialog by remember { mutableStateOf(false) }
    var editingCarton by remember { mutableStateOf<CartonEntity?>(null) }
    var viewingCarton by remember { mutableStateOf<CartonEntity?>(null) }
    var feedbackMsg by remember { mutableStateOf<String?>(null) }
    var dupSummary by remember { mutableStateOf<DuplicatePlan?>(null) }
    val autoNotice by viewModel.autoDedupNotice.collectAsStateWithLifecycle()
    LaunchedEffect(autoNotice) { if (autoNotice != null) { feedbackMsg = autoNotice; viewModel.autoDedupNotice.value = null } }
    var zoomingCarton by remember { mutableStateOf<CartonEntity?>(null) }
    var lensCarton by remember { mutableStateOf<CartonEntity?>(null) }

    Scaffold(
        topBar = {
            if (selected.isNotEmpty()) {
                TopAppBar(
                    title = { Text("Đã chọn ${selected.size}") },
                    navigationIcon = {
                        IconButton(onClick = viewModel::clearSelection) {
                            Icon(Icons.Default.Close, "Bỏ chọn")
                        }
                    },
                    actions = {
                        IconButton(onClick = viewModel::deleteSelected) {
                            Icon(Icons.Default.Delete, "Xóa mục đã chọn")
                        }
                    }
                )
            } else {
                TopAppBar(
                    title = { Text("$zoneName (${cartons.size})") },
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, "Quay lại")
                        }
                    },
                    actions = {
                        TextButton(onClick = {
                            val s = viewModel.analyzeDuplicates()
                            if (s.duplicateCount == 0) {
                                feedbackMsg = "Không có tem nào bị trùng trong khu vực này."
                            } else {
                                dupSummary = s
                            }
                        }) {
                            Icon(Icons.Default.AutoDelete, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Xóa trùng")
                        }
                        IconButton(onClick = { showManualDialog = true }) {
                            Icon(Icons.Default.AddCircleOutline, "Nhập thủ công")
                        }
                        IconButton(onClick = { showSortMenu = true }) {
                            Icon(Icons.Default.Sort, "Sắp xếp")
                        }
                        DropdownMenu(expanded = showSortMenu, onDismissRequest = { showSortMenu = false }) {
                            DropdownMenuItem(text = { Text("Mới nhất") }, onClick = { viewModel.sortOption.value = SortOption.NEWEST; showSortMenu = false })
                            DropdownMenuItem(text = { Text("Cũ nhất") }, onClick = { viewModel.sortOption.value = SortOption.OLDEST; showSortMenu = false })
                            DropdownMenuItem(text = { Text("Theo mã Code A-Z") }, onClick = { viewModel.sortOption.value = SortOption.MATERIAL_ASC; showSortMenu = false })
                        }
                    }
                )
            }
        },
        floatingActionButton = {
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SmallFloatingActionButton(onClick = { showManualDialog = true }) {
                    Icon(Icons.Default.EditNote, "Thêm thủ công")
                }
                ExtendedFloatingActionButton(
                    onClick = { onOpenCamera(viewModel.zoneId) },
                    icon = { Icon(Icons.Default.CameraAlt, null) },
                    text = { Text("Quét tem") }
                )
            }
        }
    ) { pad ->
        Column(Modifier.fillMaxSize().padding(pad).padding(horizontal = 12.dp)) {
            feedbackMsg?.let { msg ->
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp)
                ) {
                    Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                        Text(msg, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                        IconButton(onClick = { feedbackMsg = null }) { Icon(Icons.Default.Close, "Đóng") }
                    }
                }
            }

            OutlinedTextField(
                value = query,
                onValueChange = { viewModel.searchQuery.value = it },
                modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                placeholder = { Text("Lọc theo Code, tên SP, PO, Lot, ngày...") },
                leadingIcon = { Icon(Icons.Default.Search, null) },
                singleLine = true
            )

            Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = filter == StatusFilter.ALL, onClick = { viewModel.statusFilter.value = StatusFilter.ALL }, label = { Text("Tất cả") })
                FilterChip(selected = filter == StatusFilter.IN_STOCK, onClick = { viewModel.statusFilter.value = StatusFilter.IN_STOCK }, label = { Text("Đang lưu") })
                FilterChip(selected = filter == StatusFilter.EXPORTED, onClick = { viewModel.statusFilter.value = StatusFilter.EXPORTED }, label = { Text("Đã xuất") })
            }

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(bottom = 96.dp)
            ) {
                items(cartons, key = { it.recordId }) { c ->
                    val isSel = c.recordId in selected
                    val hasImage = remember(c.recordId) { LabelImageStore.imageFile(context, c.recordId).exists() }
                    val mainCode = c.materialCode.ifBlank { c.code.ifBlank { c.barcodeValue.ifBlank { "Không có Code" } } }

                    Card(
                        modifier = Modifier.fillMaxWidth().combinedClickable(
                            onClick = {
                                if (selected.isNotEmpty()) viewModel.toggleSelect(c.recordId)
                                else viewingCarton = c
                            },
                            onLongClick = { viewModel.toggleSelect(c.recordId) }
                        ),
                        colors = CardDefaults.cardColors(
                            containerColor = if (isSel) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceVariant
                        )
                    ) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                                Text(mainCode, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                                Text(
                                    if (c.status == CartonStatus.IN_STOCK) "TRONG KHO" else "ĐÃ XUẤT",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (c.status == CartonStatus.IN_STOCK) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.tertiary
                                )
                            }
                            if (c.productName.isNotBlank()) Text("SP: ${c.productName}", style = MaterialTheme.typography.bodyMedium)
                            if (c.specification.isNotBlank()) Text("Spec: ${c.specification}", style = MaterialTheme.typography.bodySmall)
                            Text("SL: ${c.quantity.ifBlank { "-" }} | PO: ${c.poNumber.ifBlank { "-" }} | Lot: ${c.lotNumber.ifBlank { "-" }}", style = MaterialTheme.typography.bodySmall)
                            Text("Nhập: ${formatTime(c.importedAt)}", style = MaterialTheme.typography.labelSmall)
                            if (query.isNotBlank()) {
                                if (c.date.isNotBlank()) Text("Ngày: ${c.date}", style = MaterialTheme.typography.bodySmall)
                                if (c.supplier.isNotBlank()) Text("NCC: ${c.supplier}", style = MaterialTheme.typography.bodySmall)
                                if (c.barcodeValue.isNotBlank()) Text("Barcode: ${c.barcodeValue}", style = MaterialTheme.typography.bodySmall)
                                if (c.rawOcrText.isNotBlank()) {
                                    HorizontalDivider(Modifier.padding(vertical = 4.dp))
                                    Text("Toàn bộ nội dung tem:", fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.labelMedium)
                                    Text(c.rawOcrText, style = MaterialTheme.typography.bodySmall)
                                }
                            }
                            Row(Modifier.fillMaxWidth(), Arrangement.End) {
                                if (hasImage) {
                                    TextButton(onClick = { zoomingCarton = c }) {
                                        Icon(Icons.Default.Image, null, Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("Ảnh tem")
                                    }
                                }
                                if (hasImage) {
                                    TextButton(onClick = { lensCarton = c }) { Text("Chọn chữ", color = MaterialTheme.colorScheme.secondary) }
                                }
                                TextButton(onClick = { editingCarton = c }) { Text("Sửa") }
                                if (c.status == CartonStatus.IN_STOCK) {
                                    TextButton(onClick = { viewModel.exportCarton(c.recordId) }) { Text("Xuất") }
                                } else {
                                    TextButton(onClick = { viewModel.restoreCarton(c.recordId) }) { Text("Nhập lại") }
                                }
                                TextButton(onClick = { viewModel.deleteOne(c.recordId) }) {
                                    Text("Xóa", color = MaterialTheme.colorScheme.error)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    dupSummary?.let { s ->
        AlertDialog(
            onDismissRequest = { dupSummary = null },
            title = { Text("Xóa bản quét trùng") },
            text = { Text("Tìm thấy ${s.duplicateCount} bản quét trùng (${s.groupCount} nhóm tem). Hệ thống sẽ giữ lại 1 bản ảnh nét nhất & đầy đủ văn bản nhất cho mỗi tem, đồng thời xóa các bản thừa.") },
            confirmButton = {
                Button(onClick = {
                    viewModel.executeDeduplicate(s) { msg -> feedbackMsg = msg }
                    dupSummary = null
                }) { Text("Xóa ${s.duplicateCount} bản thừa") }
            },
            dismissButton = { TextButton(onClick = { dupSummary = null }) { Text("Hủy") } }
        )
    }

    if (showManualDialog) {
        ManualCartonDialog(
            onDismiss = { showManualDialog = false },
            onSave = { code, name, spec, qty, po, lot, date, supplier ->
                viewModel.addManualCarton(code, name, spec, qty, po, lot, date, supplier) { ok, msg ->
                    feedbackMsg = msg
                    if (ok) showManualDialog = false
                }
            }
        )
    }

    lensCarton?.let { lc ->
        LensTextPickerDialog(carton = lc, onDismiss = { lensCarton = null }, onSaveUpdatedCarton = { updated -> viewModel.updateCarton(updated); lensCarton = null; feedbackMsg = "Đã lưu chữ chọn từ ảnh!" })
    }
    zoomingCarton?.let { zc ->
        ZoomableImageViewerDialog(carton = zc, onDismiss = { zoomingCarton = null })
    }

    viewingCarton?.let { item ->
        CartonDetailDialog(
            carton = item,
            onDismiss = { viewingCarton = null },
            onZoom = { zoomingCarton = item },
            onEdit = {
                viewingCarton = null
                editingCarton = item
            }
        )
    }

    editingCarton?.let { c ->
        CartonEditDialog(
            c = c,
            onDismiss = { editingCarton = null },
            onSave = { updated ->
                viewModel.updateCarton(updated)
                editingCarton = null
            }
        )
    }
}

@Composable
private fun ManualCartonDialog(
    onDismiss: () -> Unit,
    onSave: (String, String, String, String, String, String, String, String) -> Unit
) {
    var code by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    var spec by remember { mutableStateOf("") }
    var qty by remember { mutableStateOf("") }
    var po by remember { mutableStateOf("") }
    var lot by remember { mutableStateOf("") }
    var date by remember { mutableStateOf("") }
    var supplier by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Thêm thùng thủ công") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = code, onValueChange = { code = it }, label = { Text("Mã Code *") }, singleLine = true)
                CatalogStatusBanner(rawCode = code)
                OutlinedTextField(value = qty, onValueChange = { qty = it }, label = { Text("Số lượng (VD: 10000 PCS)") }, singleLine = true)
                OutlinedTextField(value = po, onValueChange = { po = it }, label = { Text("Số PO") }, singleLine = true)
                OutlinedTextField(value = lot, onValueChange = { lot = it }, label = { Text("Số Lot") }, singleLine = true)
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Tên sản phẩm") }, singleLine = true)
                OutlinedTextField(value = spec, onValueChange = { spec = it }, label = { Text("Quy cách (Spec)") }, singleLine = true)
                OutlinedTextField(value = date, onValueChange = { date = it }, label = { Text("Ngày / Date") }, singleLine = true)
                OutlinedTextField(value = supplier, onValueChange = { supplier = it }, label = { Text("Nhà cung cấp") }, singleLine = true)
            }
        },
        confirmButton = {
            Button(onClick = { onSave(code, name, spec, qty, po, lot, date, supplier) }) { Text("Lưu vào kho") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Hủy") } }
    )
}
@Composable
private fun CartonDetailDialog(
    carton: CartonEntity,
    onDismiss: () -> Unit,
    onZoom: () -> Unit,
    onEdit: () -> Unit
) {
    val context = LocalContext.current
    val bmp = remember(carton.recordId) { LabelImageStore.loadBitmap(context, carton.recordId) }
    DisposableEffect(bmp) { onDispose { bmp?.recycle() } }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(carton.materialCode.ifBlank { carton.code.ifBlank { "Chi tiết thùng" } }) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                bmp?.let {
                    Image(
                        bitmap = it.asImageBitmap(),
                        contentDescription = "Ảnh tem",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxWidth().heightIn(max = 260.dp).clickable { onZoom() }
                    )
                    OutlinedButton(onClick = onZoom, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Default.ZoomIn, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Phóng to ảnh toàn màn hình")
                    }
                } ?: Text("Không có ảnh lưu kèm cho thùng này.", style = MaterialTheme.typography.bodySmall)

                if (carton.productName.isNotBlank()) Text("Tên SP: ${carton.productName}")
                if (carton.specification.isNotBlank()) Text("Spec: ${carton.specification}")
                Text("SL: ${carton.quantity.ifBlank { "-" }} | PO: ${carton.poNumber.ifBlank { "-" }} | Lot: ${carton.lotNumber.ifBlank { "-" }}")
                if (carton.date.isNotBlank()) Text("Ngày: ${carton.date}")
                if (carton.supplier.isNotBlank()) Text("NCC: ${carton.supplier}")
                if (carton.barcodeValue.isNotBlank()) Text("Barcode: ${carton.barcodeValue}")
                if (carton.rawOcrText.isNotBlank()) {
                    HorizontalDivider()
                    Text("Toàn bộ chữ đọc được trên tem:", fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.labelLarge)
                    Text(carton.rawOcrText, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = { Button(onClick = onEdit) { Text("Chỉnh sửa") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Đóng") } }
    )
}

@Composable
private fun CartonEditDialog(c: CartonEntity, onDismiss: () -> Unit, onSave: (CartonEntity) -> Unit) {
    var code by remember { mutableStateOf(c.materialCode.ifBlank { c.code }) }
    var name by remember { mutableStateOf(c.productName) }
    var spec by remember { mutableStateOf(c.specification) }
    var qty by remember { mutableStateOf(c.quantity) }
    var po by remember { mutableStateOf(c.poNumber) }
    var lot by remember { mutableStateOf(c.lotNumber) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Sửa thông tin thùng") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = code, onValueChange = { code = it }, label = { Text("Mã Code") })
                CatalogStatusBanner(rawCode = code)
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Tên SP") })
                OutlinedTextField(value = spec, onValueChange = { spec = it }, label = { Text("Quy cách") })
                OutlinedTextField(value = qty, onValueChange = { qty = it }, label = { Text("Số lượng") })
                OutlinedTextField(value = po, onValueChange = { po = it }, label = { Text("Số PO") })
                OutlinedTextField(value = lot, onValueChange = { lot = it }, label = { Text("Số Lot") })
            }
        },
        confirmButton = {
            Button(onClick = {
                val clean = code.trim()
                onSave(c.copy(materialCode = clean, code = clean, productName = name.trim(), specification = spec.trim(), quantity = qty.trim(), poNumber = po.trim(), lotNumber = lot.trim()))
            }) { Text("Lưu") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Hủy") } }
    )
}

private fun formatTime(ms: Long): String = SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault()).format(Date(ms))
