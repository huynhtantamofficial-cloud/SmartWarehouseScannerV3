package com.smartwarehouse.scanner.ui.search

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.smartwarehouse.scanner.database.ZoneWithStats
import com.smartwarehouse.scanner.inventory.CartonRepository
import com.smartwarehouse.scanner.search.ActiveSearchSession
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

    val zones: StateFlow<List<ZoneWithStats>> = warehouseRepo.observeZones("")
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val activeSession: StateFlow<ActiveSearchSession> = searchListRepo.session

    private val _rawInput = MutableStateFlow("")
    val rawInput: StateFlow<String> = _rawInput.asStateFlow()

    private val _parsedCodes = MutableStateFlow<List<String>>(emptyList())
    val parsedCodes: StateFlow<List<String>> = _parsedCodes.asStateFlow()

    private val _existingMatches = MutableStateFlow>(emptyMap())
    val existingMatches: StateFlow> = _existingMatches.asStateFlow()

    private val _isConfirmedStep = MutableStateFlow(false)
    val isConfirmedStep: StateFlow<Boolean> = _isConfirmedStep.asStateFlow()

    fun updateRawInput(text: String) {
        _rawInput.value = text
        _isConfirmedStep.value = false
        val codes = searchListRepo.parseRawCodes(text)
        _parsedCodes.value = codes
        viewModelScope.launch {
            _existingMatches.value = cartonRepo.findExistingMatchesForTargets(codes)
        }
    }

    fun confirmParsedList() {
        if (_parsedCodes.value.isNotEmpty()) _isConfirmedStep.value = true
    }

    fun startWithExistingZone(zId: String, zName: String, go: (String) -> Unit) {
        searchListRepo.startSearchSession(_parsedCodes.value, zId, zName, _existingMatches.value)
        go(zId)
    }

    fun startWithNewZone(name: String, go: (String) -> Unit) {
        val c = name.trim()
        if (c.isEmpty()) return
        viewModelScope.launch {
            warehouseRepo.createZone(c, "Tìm theo list").onSuccess { z ->
                searchListRepo.startSearchSession(_parsedCodes.value, z.recordId, z.name, _existingMatches.value)
                go(z.recordId)
            }
        }
    }

    fun clearActiveSession() {
        searchListRepo.clearSession()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchListSetupScreen(
    onBack: () -> Unit,
    onStartScanInZone: (String) -> Unit,
    viewModel: SearchListSetupViewModel = hiltViewModel()
) {
    val zones by viewModel.zones.collectAsStateWithLifecycle()
    val activeSession by viewModel.activeSession.collectAsStateWithLifecycle()
    val rawInput by viewModel.rawInput.collectAsStateWithLifecycle()
    val parsedCodes by viewModel.parsedCodes.collectAsStateWithLifecycle()
    val existingMatches by viewModel.existingMatches.collectAsStateWithLifecycle()
    val isConfirmedStep by viewModel.isConfirmedStep.collectAsStateWithLifecycle()
    var selectedZoneId by remember { mutableStateOf("") }
    var newZoneName by remember { mutableStateOf("") }
    var createNewZoneMode by remember { mutableStateOf(false) }

    LaunchedEffect(zones) {
        if (selectedZoneId.isEmpty() && zones.isNotEmpty()) selectedZoneId = zones.first().recordId
        if (zones.isEmpty()) createNewZoneMode = true
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Tìm hàng theo List", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Quay lại") }
                }
            )
        }
    ) { pad ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(pad).padding(horizontal = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding = PaddingValues(vertical = 12.dp)
        ) {
            if (activeSession.isActive) {
                item {
                    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFFE8F5E9))) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                                Text("Đang có List (${activeSession.foundCount}/${activeSession.totalCount})", fontWeight = FontWeight.Bold, color = Color(0xFF1B5E20))
                                TextButton(onClick = viewModel::clearActiveSession) { Text("Xóa list", color = MaterialTheme.colorScheme.error) }
                            }
                            Text("Khu vực: ${activeSession.zoneName}", style = MaterialTheme.typography.bodySmall)
                            Button(onClick = { onStartScanInZone(activeSession.zoneId) }, modifier = Modifier.fillMaxWidth()) {
                                Icon(Icons.Default.CameraAlt, null); Spacer(Modifier.width(8.dp)); Text("Tiếp tục quét tìm")
                            }
                        }
                    }
                }
            }
            item {
                Text("Bước 1: Dán danh sách mã cần tìm", fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(4.dp))
                OutlinedTextField(
                    value = rawInput,
                    onValueChange = viewModel::updateRawInput,
                    placeholder = { Text("Dán danh sách mã (mỗi mã 1 dòng)...") },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 130.dp, max = 210.dp)
                )
            }
            if (parsedCodes.isNotEmpty()) {
                item {
                    val already = existingMatches.size
                    Surface(shape = RoundedCornerShape(10.dp), color = MaterialTheme.colorScheme.secondaryContainer, modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp)) {
                            Text("Nhận diện: ${parsedCodes.size} mã cần tìm", fontWeight = FontWeight.Bold)
                            Text("Đã có sẵn: $already mã • Chưa thấy: ${parsedCodes.size - already} mã", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
                items(parsedCodes, key = { it }) { code ->
                    val loc = existingMatches[code]
                    Surface(shape = RoundedCornerShape(8.dp), color = if (loc != null) Color(0xFFE8F5E9) else MaterialTheme.colorScheme.surfaceVariant, modifier = Modifier.fillMaxWidth()) {
                        Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                            Text(code, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                            Text(if (loc != null) "ĐÃ CÓ • $loc" else "Chưa thấy", color = if (loc != null) Color(0xFF2E7D32) else MaterialTheme.colorScheme.onSurfaceVariant, fontWeight = if (loc != null) FontWeight.Bold else FontWeight.Normal, style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
                item {
                    if (!isConfirmedStep) {
                        Button(onClick = viewModel::confirmParsedList, modifier = Modifier.fillMaxWidth().height(50.dp)) {
                            Icon(Icons.Default.CheckCircle, null); Spacer(Modifier.width(8.dp)); Text("Xác nhận danh sách (${parsedCodes.size} mã)")
                        }
                    } else {
                        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer), modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text("Bước 2: Chọn khu vực đang đứng quét", fontWeight = FontWeight.Bold)
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    FilterChip(selected = !createNewZoneMode && zones.isNotEmpty(), onClick = { if (zones.isNotEmpty()) createNewZoneMode = false }, label = { Text("Khu vực có sẵn") })
                                    FilterChip(selected = createNewZoneMode, onClick = { createNewZoneMode = true }, label = { Text("+ Tạo khu mới") })
                                }
                                if (createNewZoneMode || zones.isEmpty()) {
                                    OutlinedTextField(value = newZoneName, onValueChange = { newZoneName = it }, label = { Text("Tên khu vực mới (VD: Kệ B...)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                                    Button(onClick = { viewModel.startWithNewZone(newZoneName, onStartScanInZone) }, enabled = newZoneName.trim().isNotEmpty(), modifier = Modifier.fillMaxWidth().height(52.dp)) {
                                        Icon(Icons.Default.CameraAlt, null); Spacer(Modifier.width(8.dp)); Text("Xác nhận & Bắt đầu quét")
                                    }
                                } else {
                                    zones.forEach { z ->
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            RadioButton(selected = selectedZoneId == z.recordId, onClick = { selectedZoneId = z.recordId })
                                            Text("${z.name} (${z.inStockCount} thùng)", modifier = Modifier.weight(1f))
                                        }
                                    }
                                    val chosen = zones.firstOrNull { it.recordId == selectedZoneId }
                                    Button(onClick = { if (chosen != null) viewModel.startWithExistingZone(chosen.recordId, chosen.name, onStartScanInZone) }, enabled = chosen != null, modifier = Modifier.fillMaxWidth().height(52.dp)) {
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
