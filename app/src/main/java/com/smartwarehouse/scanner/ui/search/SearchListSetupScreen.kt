package com.smartwarehouse.scanner.ui.search

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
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
    val zones = warehouseRepo.observeZones("")
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val activeSession = searchListRepo.session
    private val _rawInput = MutableStateFlow("")
    val rawInput = _rawInput.asStateFlow()
    private val _parsedCodes = MutableStateFlow(listOf("").drop(1))
    val parsedCodes = _parsedCodes.asStateFlow()
    private val _existing = MutableStateFlow(mapOf("" to "") - "")
    val existing = _existing.asStateFlow()
    private val _confirmed = MutableStateFlow(false)
    val confirmed = _confirmed.asStateFlow()

    fun updateRawInput(text: String) {
        _rawInput.value = text
        _confirmed.value = false
        val codes = searchListRepo.parseRawCodes(text)
        _parsedCodes.value = codes
        viewModelScope.launch {
            _existing.value = cartonRepo.findExistingMatchesForTargets(codes)
        }
    }
    fun confirmList() {
        if (_parsedCodes.value.isNotEmpty()) _confirmed.value = true
    }

    fun startExisting(zId: String, zName: String, go: (String) -> Unit) {
        searchListRepo.startSearchSession(_parsedCodes.value, zId, zName, _existing.value)
        go(zId)
    }

    fun startNew(name: String, go: (String) -> Unit) {
        val c = name.trim()
        if (c.isEmpty()) return
        viewModelScope.launch {
            warehouseRepo.createZone(c, "Tìm theo list").onSuccess { z ->
                searchListRepo.startSearchSession(_parsedCodes.value, z.recordId, z.name, _existing.value)
                go(z.recordId)
            }
        }
    }

    fun clearSession() { searchListRepo.clearSession() }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchListSetupScreen(
    onBack: () -> Unit,
    onStartScanInZone: (String) -> Unit,
    vm: SearchListSetupViewModel = hiltViewModel()
) {
    val zones by vm.zones.collectAsStateWithLifecycle()
    val session by vm.activeSession.collectAsStateWithLifecycle()
    val raw by vm.rawInput.collectAsStateWithLifecycle()
    val codes by vm.parsedCodes.collectAsStateWithLifecycle()
    val existing by vm.existing.collectAsStateWithLifecycle()
    val confirmed by vm.confirmed.collectAsStateWithLifecycle()
    var selZone by remember { mutableStateOf("") }
    var newZone by remember { mutableStateOf("") }
    var newMode by remember { mutableStateOf(false) }

    LaunchedEffect(zones) {
        if (selZone.isEmpty() && zones.isNotEmpty()) selZone = zones.first().recordId
        if (zones.isEmpty()) newMode = true
    }
    Scaffold(topBar = {
        TopAppBar(
            title = { Text("Tìm hàng theo List", fontWeight = FontWeight.Bold) },
            navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Quay lại") } }
        )
    }) { pad ->
        LazyColumn(Modifier.fillMaxSize().padding(pad).padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (session.isActive) {
                item {
                    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFFE8F5E9))) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                                Text("Đang tìm: ${session.foundCount}/${session.totalCount}", fontWeight = FontWeight.Bold, color = Color(0xFF1B5E20))
                                TextButton(onClick = vm::clearSession) { Text("Xóa list", color = MaterialTheme.colorScheme.error) }
                            }
                            Text("Khu vực: ${session.zoneName}", style = MaterialTheme.typography.bodySmall)
                            Button(onClick = { onStartScanInZone(session.zoneId) }, modifier = Modifier.fillMaxWidth()) { Text("Tiếp tục quét tìm") }
                        }
                    }
                }
            }
            item {
                Text("Bước 1: Dán danh sách mã cần tìm", fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(4.dp))
                OutlinedTextField(
                    value = raw, onValueChange = vm::updateRawInput,
                    placeholder = { Text("Dán danh sách mã (mỗi mã 1 dòng)...") },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 130.dp, max = 200.dp)
                )
            }
            if (codes.isNotEmpty()) {
                item {
                    val already = existing.size
                    Surface(shape = RoundedCornerShape(10.dp), color = MaterialTheme.colorScheme.secondaryContainer, modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp)) {
                            Text("Nhận diện: ${codes.size} mã cần tìm", fontWeight = FontWeight.Bold)
                            Text("Đã có sẵn: $already mã • Chưa thấy: ${codes.size - already} mã", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
                items(codes, key = { it }) { code ->
                    val loc = existing[code]
                    val bg = if (loc != null) Color(0xFFE8F5E9) else MaterialTheme.colorScheme.surfaceVariant
                    Surface(shape = RoundedCornerShape(8.dp), color = bg, modifier = Modifier.fillMaxWidth()) {
                        Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                            Text(code, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                            Text(if (loc != null) "ĐÃ CÓ • $loc" else "Chưa thấy", color = if (loc != null) Color(0xFF2E7D32) else MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
                item {
                    if (!confirmed) {
                        Button(onClick = vm::confirmList, modifier = Modifier.fillMaxWidth().height(50.dp)) {
                            Icon(Icons.Default.CheckCircle, null); Spacer(Modifier.width(8.dp)); Text("Xác nhận danh sách (${codes.size} mã)")
                        }
                    } else {
                        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer), modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text("Bước 2: Chọn khu vực đang đứng quét", fontWeight = FontWeight.Bold)
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    FilterChip(selected = !newMode && zones.isNotEmpty(), onClick = { if (zones.isNotEmpty()) newMode = false }, label = { Text("Khu có sẵn") })
                                    FilterChip(selected = newMode, onClick = { newMode = true }, label = { Text("+ Tạo khu mới") })
                                }
                                if (newMode || zones.isEmpty()) {
                                    OutlinedTextField(value = newZone, onValueChange = { newZone = it }, label = { Text("Tên khu vực mới (VD: Kệ B...)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                                    Button(onClick = { vm.startNew(newZone, onStartScanInZone) }, enabled = newZone.trim().isNotEmpty(), modifier = Modifier.fillMaxWidth().height(50.dp)) {
                                        Icon(Icons.Default.CameraAlt, null); Spacer(Modifier.width(8.dp)); Text("Xác nhận & Bắt đầu quét")
                                    }
                                } else {
                                    zones.forEach { z ->
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            RadioButton(selected = selZone == z.recordId, onClick = { selZone = z.recordId })
                                            Text("${z.name} (${z.inStockCount} thùng)", modifier = Modifier.weight(1f))
                                        }
                                    }
                                    val chosen = zones.firstOrNull { it.recordId == selZone }
                                    Button(onClick = { if (chosen != null) vm.startExisting(chosen.recordId, chosen.name, onStartScanInZone) }, enabled = chosen != null, modifier = Modifier.fillMaxWidth().height(50.dp)) {
                                        Icon(Icons.Default.CameraAlt, null); Spacer(Modifier.width(8.dp)); Text("Vào quét tại: ${chosen?.name.orEmpty()}")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
