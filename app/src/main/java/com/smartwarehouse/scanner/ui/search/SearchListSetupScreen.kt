package com.smartwarehouse.scanner.ui.search

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.smartwarehouse.scanner.inventory.CartonRepository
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
        val codes = cur.items.map { it.code }
        val pre = cur.items.filter { it.found }.associate { it.code to it.foundZoneName }
        searchListRepo.startSearchSession(codes, zId, zName, pre, cur.batchMev)
        go(zId)
    }

    fun startScanNewZone(newName: String, go: (String) -> Unit) {
        val c = newName.trim(); if (c.isEmpty()) return
        viewModelScope.launch {
            warehouseRepo.createZone(c, "Tìm theo bảng Excel").onSuccess { z -> startScanInZone(z.recordId, z.name, go) }
        }
    }
}
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchListSetupScreen(
    onBack: () -> Unit,
    onStartScanInZone: (String) -> Unit,
    vm: SearchListSetupViewModel = hiltViewModel()
) {
    val zones by vm.zones.collectAsStateWithLifecycle()
    val session by vm.session.collectAsStateWithLifecycle()
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var exportMsg by remember { mutableStateOf<String?>(null) }
    var rawText by remember { mutableStateOf("") }
    var batchMev by remember { mutableStateOf(session.batchMev) }
    var selZoneId by remember { mutableStateOf("") }
    var newZoneName by remember { mutableStateOf("") }
    var newMode by remember { mutableStateOf(false) }

    LaunchedEffect(zones) {
        if (selZoneId.isEmpty() && zones.isNotEmpty()) selZoneId = zones.first().recordId
        if (zones.isEmpty()) newMode = true
    }

    Scaffold(topBar = {
        TopAppBar(
            title = { Text("Bảng Kiểm Hàng", fontWeight = FontWeight.Bold) },
            navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Quay lại") } },
            actions = {
                if (session.isActive) {
                    TextButton(onClick = {
                        com.smartwarehouse.scanner.search.ExcelTableImageExporter.exportAndShare(ctx, session)
                            .onSuccess { exportMsg = "Đã lưu ảnh full cột vào Thư viện & mở chia sẻ!" }
                            .onFailure { exportMsg = "Lỗi xuất ảnh: ${it.message}" }
                    }) { Icon(Icons.Default.Share, null, Modifier.size(18.dp)); Spacer(Modifier.width(4.dp)); Text("Xuất ảnh") }
                    TextButton(onClick = vm::clearAll) { Text("Xóa", color = MaterialTheme.colorScheme.error) }
                }
            }
        )
    }) { pad ->
        LazyColumn(Modifier.fillMaxSize().padding(pad).padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item {
                OutlinedTextField(
                    value = rawText, onValueChange = { rawText = it },
                    label = { Text("Dán chuỗi mã hàng (VD: - [ ] 1010163753301...)") },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 100.dp, max = 160.dp)
                )
                Spacer(Modifier.height(6.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(value = batchMev, onValueChange = { batchMev = it }, label = { Text("Mã MEV (Mã Cont về)") }, singleLine = true, modifier = Modifier.weight(1f))
                    Button(
                        onClick = {
                            val z = zones.firstOrNull { it.recordId == selZoneId }
                            vm.buildExcelTable(rawText, batchMev, z?.recordId.orEmpty(), z?.name.orEmpty())
                        },
                        enabled = rawText.trim().isNotEmpty(),
                        modifier = Modifier.height(54.dp)
                    ) { Text("Tạo bảng\n(Nhỏ→Lớn)") }
                }
            }
            if (session.isActive) {
                item {
                    Text("Tiến độ: Đã có ${session.foundCount}/${session.totalCount} mã (Tích ô vuông để bôi đen đã có)", fontWeight = FontWeight.Bold, color = Color(0xFF1B5E20))
                    Spacer(Modifier.height(6.dp))
                    exportMsg?.let { Text(it, color = Color(0xFF1565C0), fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodySmall) }
                    OutlinedButton(onClick = {
                        com.smartwarehouse.scanner.search.ExcelTableImageExporter.exportAndShare(ctx, session)
                            .onSuccess { exportMsg = "Đã lưu ảnh full cột vào Thư viện & mở chia sẻ!" }
                            .onFailure { exportMsg = "Lỗi xuất ảnh: ${it.message}" }
                    }, modifier = Modifier.fillMaxWidth()) { Icon(Icons.Default.Share, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("Chụp & Gửi ảnh bảng cho sếp (Full cột)") }
                    Spacer(Modifier.height(6.dp))
                    val hScroll = rememberScrollState()
                    Column(Modifier.horizontalScroll(hScroll).border(1.dp, Color(0xFF757575))) {
                        Row(Modifier.background(Color(0xFF1B5E20)).padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("✓", color = Color.White, fontWeight = FontWeight.Bold, modifier = Modifier.width(46.dp).padding(horizontal = 14.dp))
                            Text("STT", color = Color.White, fontWeight = FontWeight.Bold, modifier = Modifier.width(42.dp).padding(horizontal = 4.dp))
                            Text("Mã hàng (Nhỏ → Lớn)", color = Color.White, fontWeight = FontWeight.Bold, modifier = Modifier.width(150.dp).padding(horizontal = 6.dp))
                            Text("Mã MEV (Cont)", color = Color.White, fontWeight = FontWeight.Bold, modifier = Modifier.width(125.dp).padding(horizontal = 6.dp))
                            Text("Trạng thái / Vị trí", color = Color.White, fontWeight = FontWeight.Bold, modifier = Modifier.width(120.dp).padding(horizontal = 6.dp))
                            Text("Ghi chú vấn đề", color = Color.White, fontWeight = FontWeight.Bold, modifier = Modifier.width(170.dp).padding(horizontal = 6.dp))
                        }
                        session.items.forEachIndexed { idx, item ->
                            val rowBg = if (item.found) Color(0xFF212121) else if (idx % 2 == 0) Color.White else Color(0xFFF5F5F5)
                            val txtColor = if (item.found) Color.White else Color.Black
                            val strike = if (item.found) TextDecoration.LineThrough else TextDecoration.None
                            Row(Modifier.background(rowBg).border(0.5.dp, Color(0xFFBDBDBD)), verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.width(46.dp), contentAlignment = Alignment.Center) {
                                    Checkbox(checked = item.found, onCheckedChange = { vm.toggleChecked(item.code) })
                                }
                                Text("${idx + 1}", color = txtColor, modifier = Modifier.width(42.dp).padding(horizontal = 6.dp))
                                Text(item.code, color = txtColor, fontWeight = FontWeight.Bold, textDecoration = strike, modifier = Modifier.width(150.dp).padding(horizontal = 6.dp))
                                BasicTextFieldWithBorder(value = item.mevCode, textColor = txtColor, placeholder = "Nhập MEV", onChange = { vm.updateMev(item.code, it) }, modifier = Modifier.width(125.dp))
                                Text(if (item.found) "ĐÃ CÓ (${item.foundZoneName})" else "Chưa thấy", color = if (item.found) Color(0xFF69F0AE) else Color(0xFFD32F2F), fontWeight = FontWeight.SemiBold, modifier = Modifier.width(120.dp).padding(horizontal = 6.dp))
                                BasicTextFieldWithBorder(value = item.note, textColor = txtColor, placeholder = "Ghi chú lỗi...", onChange = { vm.updateNote(item.code, it) }, modifier = Modifier.width(170.dp))
                            }
                        }
                    }
                }
                item {
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Đi quét & nhập hàng vào khu vực:", fontWeight = FontWeight.Bold)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FilterChip(selected = !newMode && zones.isNotEmpty(), onClick = { if (zones.isNotEmpty()) newMode = false }, label = { Text("Khu có sẵn") })
                                FilterChip(selected = newMode, onClick = { newMode = true }, label = { Text("+ Tạo khu mới") })
                            }
                            if (newMode || zones.isEmpty()) {
                                OutlinedTextField(value = newZoneName, onValueChange = { newZoneName = it }, label = { Text("Tên khu vực (VD: Kệ B...)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                                Button(onClick = { vm.startScanNewZone(newZoneName, onStartScanInZone) }, enabled = newZoneName.trim().isNotEmpty(), modifier = Modifier.fillMaxWidth().height(50.dp)) {
                                    Icon(Icons.Default.CameraAlt, null); Spacer(Modifier.width(8.dp)); Text("Mở Camera Chụp Liên Tục")
                                }
                            } else {
                                zones.forEach { z ->
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        RadioButton(selected = selZoneId == z.recordId, onClick = { selZoneId = z.recordId })
                                        Text("${z.name} (${z.inStockCount} thùng)", modifier = Modifier.weight(1f))
                                    }
                                }
                                val chosen = zones.firstOrNull { it.recordId == selZoneId }
                                Button(onClick = { if (chosen != null) vm.startScanInZone(chosen.recordId, chosen.name, onStartScanInZone) }, enabled = chosen != null, modifier = Modifier.fillMaxWidth().height(50.dp)) {
                                    Icon(Icons.Default.CameraAlt, null); Spacer(Modifier.width(8.dp)); Text("Vào chụp tại: ${chosen?.name.orEmpty()}")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BasicTextFieldWithBorder(value: String, textColor: Color, placeholder: String, onChange: (String) -> Unit, modifier: Modifier = Modifier) {
    androidx.compose.foundation.text.BasicTextField(
        value = value,
        onValueChange = onChange,
        singleLine = true,
        textStyle = LocalTextStyle.current.copy(color = textColor),
        modifier = modifier.border(0.5.dp, Color(0xFFBDBDBD)).padding(horizontal = 6.dp, vertical = 10.dp),
        decorationBox = { inner ->
            if (value.isEmpty()) Text(placeholder, color = textColor.copy(alpha = 0.45f), style = MaterialTheme.typography.bodySmall)
            inner()
        }
    )
}
