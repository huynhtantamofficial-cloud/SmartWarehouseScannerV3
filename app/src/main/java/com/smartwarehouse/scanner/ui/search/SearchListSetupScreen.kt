package com.smartwarehouse.scanner.ui.search

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.smartwarehouse.scanner.inventory.CartonRepository
import com.smartwarehouse.scanner.search.ExcelTableImageExporter
import com.smartwarehouse.scanner.search.SearchListRepository
import com.smartwarehouse.scanner.warehouse.WarehouseRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class SearchListSetupViewModel @Inject constructor(
    private val warehouseRepo: WarehouseRepository,
    private val cartonRepo: CartonRepository,
    private val searchListRepo: SearchListRepository
) : ViewModel() {
    val zones = warehouseRepo.observeZones("").stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val session = searchListRepo.session

    fun buildExcelTable(rawText: String, batchMev: String, zId: String, zName: String) {
        val codes = searchListRepo.parseRawCodes(rawText)
        if (codes.isEmpty()) return
        viewModelScope.launch {
            val existing = cartonRepo.findExistingMatchesForTargets(codes)
            searchListRepo.startSearchSession(codes, zId.ifBlank { "default" }, zName.ifBlank { "Kho chính" }, existing, batchMev.trim())
        }
    }

    fun toggleChecked(code: String) = searchListRepo.toggleItemChecked(code)
    fun updateMev(code: String, mev: String) = searchListRepo.updateItemMev(code, mev)
    fun updateNote(code: String, note: String) = searchListRepo.updateItemNote(code, note)
    fun clearAll() = searchListRepo.clearSession()

    fun startScanInZone(zId: String, zName: String, go: (String) -> Unit) {
        val cur = session.value
        val pre = cur.items.filter { it.found }.associate { it.code to it.foundZoneName }
        searchListRepo.startSearchSession(cur.items.map { it.code }, zId, zName, pre, cur.batchMev)
        go(zId)
    }

    fun startScanNewZone(newName: String, go: (String) -> Unit) {
        val c = newName.trim(); if (c.isEmpty()) return
        viewModelScope.launch { warehouseRepo.createZone(c, "Tìm theo bảng Excel").onSuccess { z -> startScanInZone(z.recordId, z.name, go) } }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchListSetupScreen(onBack: () -> Unit, onStartScanInZone: (String) -> Unit, vm: SearchListSetupViewModel = hiltViewModel()) {
    val zones by vm.zones.collectAsStateWithLifecycle()
    val session by vm.session.collectAsStateWithLifecycle()
    val ctx = LocalContext.current
    var rawText by remember { mutableStateOf("") }
    var batchMev by remember { mutableStateOf(session.batchMev) }
    var showInputBox by remember { mutableStateOf(!session.isActive) }
    var selZoneId by remember { mutableStateOf("") }
    var newZoneName by remember { mutableStateOf("") }
    var newMode by remember { mutableStateOf(false) }
    var zoneMenuOpen by remember { mutableStateOf(false) }
    var exportMsg by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(session.isActive) { if (!session.isActive) showInputBox = true }
    LaunchedEffect(zones) {
        if (selZoneId.isEmpty() && zones.isNotEmpty()) selZoneId = zones.first().recordId
        if (zones.isEmpty()) newMode = true
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Kiểm Hàng", fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Quay lại") } },
                actions = {
                    if (session.isActive) {
                        TextButton(onClick = { showInputBox = !showInputBox }) { Text(if (showInputBox) "Ẩn nhập" else "+ List", fontSize = 12.sp) }
                        TextButton(onClick = {
                            ExcelTableImageExporter.exportAndShare(ctx, session)
                                .onSuccess { exportMsg = "Đã lưu ảnh full cột & mở chia sẻ!" }
                                .onFailure { exportMsg = "Lỗi: ${it.message}" }
                        }) { Icon(Icons.Default.Share, null, Modifier.size(16.dp)); Spacer(Modifier.width(3.dp)); Text("Gửi", fontSize = 12.sp) }
                        IconButton(onClick = vm::clearAll) { Icon(Icons.Default.DeleteOutline, "Xóa", tint = MaterialTheme.colorScheme.error) }
                    }
                }
            )
        },
        bottomBar = {
            if (session.isActive) {
                Surface(tonalElevation = 4.dp, shadowElevation = 6.dp, modifier = Modifier.fillMaxWidth().navigationBarsPadding()) {
                    Column(Modifier.padding(horizontal = 10.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            FilterChip(selected = !newMode && zones.isNotEmpty(), onClick = { if (zones.isNotEmpty()) newMode = false }, label = { Text("Khu có sẵn", fontSize = 12.sp) })
                            FilterChip(selected = newMode, onClick = { newMode = true }, label = { Text("+ Khu mới", fontSize = 12.sp) })
                            Spacer(Modifier.weight(1f))
                            Text("${session.foundCount}/${session.totalCount} đã có", fontWeight = FontWeight.Bold, color = Color(0xFF1B5E20), fontSize = 13.sp)
                        }
                        if (newMode || zones.isEmpty()) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(value = newZoneName, onValueChange = { newZoneName = it }, placeholder = { Text("Tên khu mới (VD: Kệ B)", fontSize = 13.sp) }, singleLine = true, modifier = Modifier.weight(1f))
                                Button(onClick = { vm.startScanNewZone(newZoneName, onStartScanInZone) }, enabled = newZoneName.trim().isNotEmpty(), modifier = Modifier.height(50.dp)) {
                                    Icon(Icons.Default.CameraAlt, null); Spacer(Modifier.width(4.dp)); Text("Quét")
                                }
                            }
                        } else {
                            val chosen = zones.firstOrNull { it.recordId == selZoneId }
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Box(Modifier.weight(1f)) {
                                    OutlinedButton(onClick = { zoneMenuOpen = true }, modifier = Modifier.fillMaxWidth().height(46.dp)) {
                                        Text(chosen?.name ?: "Chọn khu vực", maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                        Icon(Icons.Default.ArrowDropDown, null)
                                    }
                                    DropdownMenu(expanded = zoneMenuOpen, onDismissRequest = { zoneMenuOpen = false }) {
                                        zones.forEach { z -> DropdownMenuItem(text = { Text("${z.name} (${z.inStockCount} thùng)") }, onClick = { selZoneId = z.recordId; zoneMenuOpen = false }) }
                                    }
                                }
                                Button(onClick = { if (chosen != null) vm.startScanInZone(chosen.recordId, chosen.name, onStartScanInZone) }, enabled = chosen != null, modifier = Modifier.height(46.dp)) {
                                    Icon(Icons.Default.CameraAlt, null); Spacer(Modifier.width(6.dp)); Text("Quét tìm")
                                }
                            }
                        }
                    }
                }
            }
        }
    ) { pad ->
        LazyColumn(Modifier.fillMaxSize().padding(pad).padding(horizontal = 8.dp), contentPadding = PaddingValues(vertical = 8.dp)) {
            if (showInputBox) {
                item {
                    Column(Modifier.fillMaxWidth().padding(bottom = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedTextField(
                            value = rawText, onValueChange = { rawText = it },
                            label = { Text("Dán chuỗi mã hàng (VD: - [ ] 1010163753301...)") },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 96.dp, max = 150.dp)
                        )
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            OutlinedTextField(value = batchMev, onValueChange = { batchMev = it }, label = { Text("Mã MEV (Cont)") }, singleLine = true, modifier = Modifier.weight(1f))
                            Button(
                                onClick = {
                                    val z = zones.firstOrNull { it.recordId == selZoneId }
                                    vm.buildExcelTable(rawText, batchMev, z?.recordId.orEmpty(), z?.name.orEmpty())
                                    showInputBox = false
                                },
                                enabled = rawText.trim().isNotEmpty(),
                                modifier = Modifier.height(54.dp)
                            ) { Text("Tạo bảng\n(Nhỏ→Lớn)", fontSize = 12.sp) }
                        }
                    }
                }
            }
            if (session.isActive) {
                item {
                    exportMsg?.let { Text(it, color = Color(0xFF1565C0), fontWeight = FontWeight.SemiBold, fontSize = 12.sp, modifier = Modifier.padding(bottom = 4.dp)) }
                    OutlinedButton(
                        onClick = {
                            ExcelTableImageExporter.exportAndShare(ctx, session)
                                .onSuccess { exportMsg = "Đã lưu ảnh full cột & mở chia sẻ!" }
                                .onFailure { exportMsg = "Lỗi: ${it.message}" }
                        },
                        modifier = Modifier.fillMaxWidth().height(40.dp)
                    ) { Icon(Icons.Default.Share, null, Modifier.size(16.dp)); Spacer(Modifier.width(6.dp)); Text("Chụp & Gửi ảnh bảng cho sếp (Full cột)", fontSize = 13.sp) }
                    Spacer(Modifier.height(6.dp))
                    Row(Modifier.fillMaxWidth().background(Color(0xFF1B5E20)).border(1.dp, Color(0xFF424242)).padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("✓", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp, modifier = Modifier.width(38.dp).padding(horizontal = 12.dp))
                        Text("STT", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 12.sp, modifier = Modifier.width(34.dp))
                        Text("Mã hàng (Nhỏ → Lớn)", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 12.sp, modifier = Modifier.weight(1f))
                        Text("Vị trí / TT", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 12.sp, modifier = Modifier.width(86.dp).padding(end = 6.dp))
                    }
                }
                itemsIndexed(session.items, key = { _, it -> it.code }) { idx, item ->
                    val rowBg = if (item.found) Color(0xFF212121) else if (idx % 2 == 0) Color.White else Color(0xFFF5F5F5)
                    val txtColor = if (item.found) Color.White else Color.Black
                    val strike = if (item.found) TextDecoration.LineThrough else TextDecoration.None
                    Column(Modifier.fillMaxWidth().background(rowBg).border(0.5.dp, Color(0xFF9E9E9E))) {
                        Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.width(38.dp), contentAlignment = Alignment.Center) {
                                Checkbox(checked = item.found, onCheckedChange = { vm.toggleChecked(item.code) }, modifier = Modifier.size(32.dp))
                            }
                            Text("${idx + 1}", color = txtColor, fontSize = 12.sp, modifier = Modifier.width(34.dp))
                            Text(item.code, color = txtColor, fontWeight = FontWeight.Bold, fontSize = 14.sp, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis, textDecoration = strike, modifier = Modifier.weight(1f).padding(end = 4.dp))
                            Text(if (item.found) "ĐÃ CÓ • ${item.foundZoneName}" else "Chưa thấy", color = if (item.found) Color(0xFF69F0AE) else Color(0xFFD32F2F), fontWeight = FontWeight.Bold, fontSize = 11.sp, maxLines = 2, lineHeight = 13.sp, modifier = Modifier.width(86.dp).padding(end = 6.dp))
                        }
                        Row(Modifier.fillMaxWidth().padding(start = 38.dp)) {
                            ExcelCellInput("MEV:", item.mevCode, "Nhập MEV", txtColor, { vm.updateMev(item.code, it) }, Modifier.weight(0.45f))
                            ExcelCellInput("Note:", item.note, "Ghi chú...", txtColor, { vm.updateNote(item.code, it) }, Modifier.weight(0.55f))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ExcelCellInput(prefix: String, value: String, placeholder: String, textColor: Color, onChange: (String) -> Unit, modifier: Modifier = Modifier) {
    Row(modifier.border(0.5.dp, Color(0xFFBDBDBD)).padding(horizontal = 6.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("$prefix ", color = textColor.copy(alpha = 0.65f), fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
        BasicTextField(
            value = value, onValueChange = onChange, singleLine = true,
            textStyle = LocalTextStyle.current.copy(color = textColor, fontSize = 12.sp),
            modifier = Modifier.weight(1f),
            decorationBox = { inner -> if (value.isEmpty()) Text(placeholder, color = textColor.copy(alpha = 0.4f), fontSize = 11.sp, maxLines = 1); inner() }
        )
    }
}
