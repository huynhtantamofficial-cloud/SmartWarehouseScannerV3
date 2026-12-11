package com.smartwarehouse.scanner.ui.search

import android.content.*
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.focus.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.*
import androidx.core.content.FileProvider
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.smartwarehouse.scanner.inventory.CartonRepository
import com.smartwarehouse.scanner.search.*
import com.smartwarehouse.scanner.warehouse.WarehouseRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.*
import javax.inject.Inject

private val ROW_TIME_FMT = SimpleDateFormat("HH:mm dd/MM", Locale.getDefault())
private val SMT_AREAS = listOf("Kho tạm", "Pallet QC", "Pallet dưới A Trung", "Dưới ép nhựa")
private val SOURCE_TAGS = listOf("Shopee", "Thúy Duy", "Nhóm phụ", "MES/RB")

@HiltViewModel
class SearchListSetupViewModel @Inject constructor(
    private val warehouseRepo: WarehouseRepository,
    private val cartonRepo: CartonRepository,
    private val searchListRepo: SearchListRepository
) : ViewModel() {
    val zones = warehouseRepo.observeZones("").stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val session = searchListRepo.session
    val history = searchListRepo.history
    init { searchListRepo.checkAndRolloverIfNewDay() }
    fun compactTextFor(items: List<SearchTargetItem>): String = searchListRepo.formatCompactReportText(items)
    fun appendToExcelTable(rawText: String, batchMev: String, sourceTag: String, zId: String, zName: String) {
        val parsed = searchListRepo.parseStructuredItems(rawText, sourceTag); if (parsed.isEmpty()) return
        viewModelScope.launch { val ex = cartonRepo.findExistingMatchesForTargets(parsed.map { it.code }); searchListRepo.appendStructuredItems(parsed, zId.ifBlank { "default" }, zName.ifBlank { "Kho chính" }, ex, batchMev.trim()) }
    }
    fun replaceWithNewTable(rawText: String, batchMev: String, sourceTag: String, zId: String, zName: String) {
        val parsed = searchListRepo.parseStructuredItems(rawText, sourceTag); if (parsed.isEmpty()) return
        viewModelScope.launch { val ex = cartonRepo.findExistingMatchesForTargets(parsed.map { it.code }); searchListRepo.startStructuredSession(parsed, zId.ifBlank { "default" }, zName.ifBlank { "Kho chính" }, ex, batchMev.trim()) }
    }
    fun addManualItem(ctx: Context, code: String, mev: String, area: String, tag: String, note: String, photoUri: Uri?, zId: String, zName: String) {
        val cleanCode = code.trim(); if (cleanCode.isEmpty()) return
        val line = "$cleanCode | ${mev.trim().ifEmpty { "-" }} | ${area.trim().ifEmpty { "-" }} | ${note.trim().ifEmpty { "-" }}"
        val parsed = searchListRepo.parseStructuredItems(line, tag)
        viewModelScope.launch {
            val ex = cartonRepo.findExistingMatchesForTargets(listOf(cleanCode))
            searchListRepo.appendStructuredItems(parsed, zId.ifBlank { "default" }, zName.ifBlank { "Kho chính" }, ex, mev.trim())
            if (photoUri != null) {
                WarehousePhotoStore.saveCompressedPhoto(ctx, photoUri, session.value.sessionDateKey)
                    .onSuccess { path -> searchListRepo.addItemPhotoUri(cleanCode, path) }
            }
        }
    }
    fun copyUnfoundFromHistory(entry: DailyHistoryEntry, zId: String, zName: String) {
        val unfound = entry.items.filter { !it.found }; if (unfound.isEmpty()) return
        viewModelScope.launch { val ex = cartonRepo.findExistingMatchesForTargets(unfound.map { it.code }); searchListRepo.appendStructuredItems(unfound, zId.ifBlank { "default" }, zName.ifBlank { "Kho chính" }, ex) }
    }
    fun toggleChecked(code: String) = searchListRepo.toggleItemChecked(code)
    fun updateMev(code: String, mev: String) = searchListRepo.updateItemMev(code, mev)
    fun updateNote(code: String, note: String) = searchListRepo.updateItemNote(code, note)
    fun updateArea(code: String, area: String) = searchListRepo.updateItemArea(code, area)
    fun updateSourceTag(code: String, tag: String) = searchListRepo.updateItemSourceTag(code, tag)
    fun attachPhoto(ctx: Context, code: String, uri: Uri, onDone: (String) -> Unit) {
        viewModelScope.launch {
            val dKey = session.value.sessionDateKey
            WarehousePhotoStore.saveCompressedPhoto(ctx, uri, dKey)
                .onSuccess { path -> searchListRepo.addItemPhotoUri(code, path); onDone("Đã gắn ảnh cho $code") }
                .onFailure { onDone("Lỗi ảnh: ${it.message}") }
        }
    }
    fun removePhoto(code: String, path: String) { searchListRepo.removeItemPhotoUri(code, path); WarehousePhotoStore.deletePhotoFile(path) }
    fun removeCode(code: String) = searchListRepo.removeItem(code)
    fun archiveNow() = searchListRepo.archiveCurrentSnapshot()
    fun deleteHistory(id: String) = searchListRepo.deleteHistoryEntry(id)
    fun clearAll() = searchListRepo.clearSession()
    fun startScanInZone(zId: String, zName: String, go: (String) -> Unit) { searchListRepo.updateSessionZone(zId, zName); go(zId) }
    fun startScanNewZone(newName: String, go: (String) -> Unit) { val c = newName.trim(); if (c.isEmpty()) return; viewModelScope.launch { warehouseRepo.createZone(c, "Tìm liệu SMT").onSuccess { z -> startScanInZone(z.recordId, z.name, go) } } }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchListSetupScreen(onBack: () -> Unit, onStartScanInZone: (String) -> Unit, vm: SearchListSetupViewModel = hiltViewModel()) {
    val zones by vm.zones.collectAsStateWithLifecycle()
    val session by vm.session.collectAsStateWithLifecycle()
    val history by vm.history.collectAsStateWithLifecycle()
    val ctx = LocalContext.current
    var rawText by remember { mutableStateOf("") }
    var batchMev by remember { mutableStateOf(session.batchMev) }
    var sourceTag by remember { mutableStateOf("Shopee") }
    var excelQuery by remember { mutableStateOf("") }
    var showInputBox by remember { mutableStateOf(!session.isActive) }
    var showManualAdd by remember { mutableStateOf(false) }
    var manualCode by remember { mutableStateOf("") }
    var manualNote by remember { mutableStateOf("") }
    var batchPhotoUris by remember { mutableStateOf<List<Uri>>(emptyList()) }
    var showHistory by remember { mutableStateOf(false) }
    var showExportDialog by remember { mutableStateOf(false) }
    var editingCell by remember { mutableStateOf<Pair<String, String>?>(null) }
    var deletingCode by remember { mutableStateOf<String?>(null) }
    var areaDialogCode by remember { mutableStateOf<String?>(null) }
    var photoDialogCode by remember { mutableStateOf<String?>(null) }
    var pendingCameraCode by remember { mutableStateOf<String?>(null) }
    var pendingCameraUri by remember { mutableStateOf<Uri?>(null) }
    var areaFilter by remember { mutableStateOf("Tất cả") }
    var selZoneId by remember { mutableStateOf("") }
    var newZoneName by remember { mutableStateOf("") }
    var newMode by remember { mutableStateOf(false) }
    var zoneMenuOpen by remember { mutableStateOf(false) }
    var noticeMsg by remember { mutableStateOf<String?>(null) }

    val pickMultiplePhotos = rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris ->
        if (uris.isNotEmpty()) { batchPhotoUris = uris; noticeMsg = "Đã nạp ${uris.size} ảnh — nhập từng ảnh bên dưới!" }
    }
    val pickGallery = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        val target = photoDialogCode ?: pendingCameraCode
        if (uri != null && target != null) vm.attachPhoto(ctx, target, uri) { noticeMsg = it }
        pendingCameraCode = null
    }
    val takeCamera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val target = pendingCameraCode; val camUri = pendingCameraUri
        if (ok && target != null && camUri != null) vm.attachPhoto(ctx, target, camUri) { noticeMsg = it }
        pendingCameraCode = null; pendingCameraUri = null
    }
    fun launchCameraFor(code: String) {
        val dir = File(ctx.cacheDir, "cam_tmp").apply { mkdirs() }
        val file = File(dir, "cam_${System.currentTimeMillis()}.jpg")
        val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", file)
        pendingCameraCode = code; pendingCameraUri = uri; takeCamera.launch(uri)
    }

    LaunchedEffect(session.isActive) { if (!session.isActive) showInputBox = true }
    LaunchedEffect(zones) { if (selZoneId.isEmpty() && zones.isNotEmpty()) selZoneId = zones.first().recordId; if (zones.isEmpty()) newMode = true }
    val visibleItems = remember(session.items, areaFilter, excelQuery) {
        session.items.filter { it ->
            (areaFilter == "Tất cả" || it.targetArea.contains(areaFilter, true)) && it.matchesExcelQuery(excelQuery)
        }
    }
    fun copyCompact(list: List<SearchTargetItem>, label: String) {
        val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("ReportText", vm.compactTextFor(list)))
        noticeMsg = "Đã copy văn bản ($label) — dán gửi ngay!"; showExportDialog = false
    }
    val activeZone = zones.firstOrNull { it.recordId == selZoneId }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Tìm Liệu SMT", fontWeight = FontWeight.Bold, maxLines = 1) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Quay lại") } },
                actions = {
                    IconButton(onClick = { pickMultiplePhotos.launch("image/*") }) { Icon(Icons.Default.Collections, "Nhập chùm ảnh") }
                    IconButton(onClick = { showManualAdd = !showManualAdd }) { Icon(Icons.Default.EditNote, "Thêm thủ công") }
                    IconButton(onClick = { showHistory = true }) { BadgedBox(badge = { if (history.isNotEmpty()) Badge { Text("${history.size}") } }) { Icon(Icons.Default.History, "Lịch sử") } }
                    if (session.isActive) {
                        IconButton(onClick = { showInputBox = !showInputBox }) { Icon(if (showInputBox) Icons.Default.ExpandLess else Icons.Default.AddCircleOutline, "Thêm list") }
                        IconButton(onClick = { showExportDialog = true }) { Icon(Icons.Default.Share, "Xuất báo cáo") }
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
                                OutlinedTextField(value = newZoneName, onValueChange = { newZoneName = it }, placeholder = { Text("Tên khu mới (VD: Kho tạm)", fontSize = 13.sp) }, singleLine = true, modifier = Modifier.weight(1f))
                                Button(onClick = { vm.startScanNewZone(newZoneName, onStartScanInZone) }, enabled = newZoneName.trim().isNotEmpty(), modifier = Modifier.height(50.dp)) { Icon(Icons.Default.CameraAlt, null); Spacer(Modifier.width(4.dp)); Text("Quét") }
                            }
                        } else {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Box(Modifier.weight(1f)) {
                                    OutlinedButton(onClick = { zoneMenuOpen = true }, modifier = Modifier.fillMaxWidth().height(46.dp)) { Text(activeZone?.name ?: "Chọn khu vực", maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f)); Icon(Icons.Default.ArrowDropDown, null) }
                                    DropdownMenu(expanded = zoneMenuOpen, onDismissRequest = { zoneMenuOpen = false }) { zones.forEach { z -> DropdownMenuItem(text = { Text("${z.name} (${z.inStockCount} thùng)") }, onClick = { selZoneId = z.recordId; zoneMenuOpen = false }) } }
                                }
                                Button(onClick = { if (activeZone != null) vm.startScanInZone(activeZone.recordId, activeZone.name, onStartScanInZone) }, enabled = activeZone != null, modifier = Modifier.height(46.dp)) { Icon(Icons.Default.CameraAlt, null); Spacer(Modifier.width(6.dp)); Text("Quét tìm") }
                            }
                        }
                    }
                }
            }
        }
    ) { pad ->

        LazyColumn(Modifier.fillMaxSize().padding(pad).padding(horizontal = 8.dp), contentPadding = PaddingValues(vertical = 8.dp)) {
            if (showManualAdd) {
                item(key = "manual_add_panel") {
                    Card(shape = RoundedCornerShape(8.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant), modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
                        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("Thêm mã hàng thủ công", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                            OutlinedTextField(value = manualCode, onValueChange = { manualCode = it }, label = { Text("Mã hàng *") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                            OutlinedTextField(value = manualNote, onValueChange = { manualNote = it }, label = { Text("Ghi chú / Vị trí / Cont") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(onClick = { pickMultiplePhotos.launch("image/*") }, modifier = Modifier.weight(1f)) { Icon(Icons.Default.Collections, null, Modifier.size(16.dp)); Spacer(Modifier.width(4.dp)); Text("Chọn 20-30 ảnh", fontSize = 11.5.sp) }
                                Button(onClick = {
                                    vm.addManualItem(ctx, manualCode, batchMev, "", sourceTag, manualNote, null, activeZone?.recordId.orEmpty(), activeZone?.name.orEmpty())
                                    noticeMsg = "Đã thêm mã ${manualCode.trim()}!"; manualCode = ""; manualNote = ""
                                }, enabled = manualCode.trim().isNotEmpty(), modifier = Modifier.weight(1f)) { Text("Lưu mã", fontSize = 12.sp) }
                            }
                        }
                    }
                }
            }
            if (showInputBox) {
                item(key = "input_panel") {
                    Column(Modifier.fillMaxWidth().padding(bottom = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                            Text("Dán kết quả từ Gemini hoặc list mã:", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                OutlinedButton(onClick = { pickMultiplePhotos.launch("image/*") }, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp), modifier = Modifier.height(32.dp)) { Icon(Icons.Default.Collections, null, Modifier.size(14.dp)); Spacer(Modifier.width(3.dp)); Text("Chùm ảnh", fontSize = 11.sp) }
                                OutlinedButton(onClick = {
                                    val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                    cm.setPrimaryClip(ClipData.newPlainText("GeminiPrompt", GEMINI_PROMPT_TEMPLATE))
                                    noticeMsg = "Đã copy Lệnh Prompt chuẩn!"
                                }, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp), modifier = Modifier.height(32.dp)) { Icon(Icons.Default.ContentCopy, null, Modifier.size(14.dp)); Spacer(Modifier.width(3.dp)); Text("Prompt", fontSize = 11.sp) }
                            }
                        }
                        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            SOURCE_TAGS.forEach { tag -> FilterChip(selected = sourceTag == tag, onClick = { sourceTag = tag }, label = { Text("Nguồn: $tag", fontSize = 11.5.sp) }) }
                        }
                        OutlinedTextField(value = sourceTag, onValueChange = { sourceTag = it }, label = { Text("Nhãn nguồn/nhóm giao việc") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(value = rawText, onValueChange = { rawText = it }, placeholder = { Text("VD: 1010410106118 | EGSU3598232 | - | VA1C-X-01-02 • SL: 20000") }, modifier = Modifier.fillMaxWidth().heightIn(min = 86.dp, max = 135.dp))
                        OutlinedTextField(value = batchMev, onValueChange = { batchMev = it }, label = { Text("Mã MEV / Cont chung (nếu dòng chưa có)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        if (session.isActive) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(onClick = { vm.appendToExcelTable(rawText, batchMev, sourceTag, activeZone?.recordId.orEmpty(), activeZone?.name.orEmpty()); rawText = ""; showInputBox = false; noticeMsg = "Đã cộng thêm list ($sourceTag)!" }, enabled = rawText.trim().isNotEmpty(), modifier = Modifier.weight(1.35f).height(46.dp)) { Icon(Icons.Default.Add, null, Modifier.size(18.dp)); Spacer(Modifier.width(4.dp)); Text("+ Cộng thêm list", fontSize = 12.sp) }
                                OutlinedButton(onClick = { vm.replaceWithNewTable(rawText, batchMev, sourceTag, activeZone?.recordId.orEmpty(), activeZone?.name.orEmpty()); rawText = ""; showInputBox = false }, enabled = rawText.trim().isNotEmpty(), modifier = Modifier.weight(1f).height(46.dp)) { Text("Tạo mới", fontSize = 12.sp) }
                            }
                        } else {
                            Button(onClick = { vm.replaceWithNewTable(rawText, batchMev, sourceTag, activeZone?.recordId.orEmpty(), activeZone?.name.orEmpty()); rawText = ""; showInputBox = false }, enabled = rawText.trim().isNotEmpty(), modifier = Modifier.fillMaxWidth().height(48.dp)) { Text("Tạo bảng Excel Mini (Tự chia cột)", fontWeight = FontWeight.Bold) }
                        }
                    }
                }
            }
            if (session.isActive) {
                item(key = "table_header") {
                    Row(Modifier.fillMaxWidth().padding(bottom = 2.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                        Text("Ngày: ${session.sessionDateLabel}", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFF1B5E20))
                        TextButton(onClick = { vm.archiveNow(); noticeMsg = "Đã lưu bản ghi ngày ${session.sessionDateLabel} vào Lịch sử!" }, contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp)) { Text("Lưu lịch sử ngay", fontSize = 12.sp) }
                    }
                    noticeMsg?.let { Text(it, color = Color(0xFF1565C0), fontWeight = FontWeight.SemiBold, fontSize = 12.sp, modifier = Modifier.padding(bottom = 4.dp)) }
                    OutlinedTextField(value = excelQuery, onValueChange = { excelQuery = it }, singleLine = true, placeholder = { Text("Tìm kiểu Excel: gõ vài số đầu/giữa/đuôi...", fontSize = 12.5.sp) }, leadingIcon = { Icon(Icons.Default.Search, null, Modifier.size(18.dp)) }, trailingIcon = { if (excelQuery.isNotEmpty()) IconButton(onClick = { excelQuery = "" }) { Icon(Icons.Default.Clear, "Xóa tìm") } }, modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp))
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(bottom = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("Tất cả", "Kho tạm", "Pallet QC", "A Trung", "Ép nhựa").forEach { tag -> FilterChip(selected = areaFilter == tag, onClick = { areaFilter = tag }, label = { Text(tag, fontSize = 11.5.sp) }) }
                    }
                    OutlinedButton(onClick = { showExportDialog = true }, modifier = Modifier.fillMaxWidth().height(38.dp)) { Icon(Icons.Default.Share, null, Modifier.size(16.dp)); Spacer(Modifier.width(6.dp)); Text("Xuất Ảnh (3 chế độ) / Văn bản gọn", fontSize = 12.5.sp) }
                    Spacer(Modifier.height(6.dp))
                    Row(Modifier.fillMaxWidth().background(Color(0xFF1B5E20)).border(1.dp, Color(0xFF424242)).padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("✓", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp, modifier = Modifier.width(38.dp).padding(horizontal = 12.dp))
                        Text("STT", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 12.sp, modifier = Modifier.width(34.dp))
                        Text("Mã vật tư (Chưa thấy lên đầu)", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 12.sp, modifier = Modifier.weight(1f))
                        Text("Vị trí / Giờ xong", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 12.sp, modifier = Modifier.width(96.dp).padding(end = 6.dp))
                    }
                }

                itemsIndexed(visibleItems, key = { _, it -> it.code }, contentType = { _, _ -> "excel_row" }) { idx, item ->
                    val rowBg = if (item.found) Color(0xFF212121) else if (idx % 2 == 0) Color.White else Color(0xFFF5F5F5)
                    val txtColor = if (item.found) Color.White else Color.Black
                    val doneTime = if (item.found && item.foundAtMs > 0L) ROW_TIME_FMT.format(Date(item.foundAtMs)) else ""
                    Column(Modifier.fillMaxWidth().background(rowBg).border(0.5.dp, Color(0xFF9E9E9E))) {
                        Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.width(38.dp), contentAlignment = Alignment.Center) { Checkbox(checked = item.found, onCheckedChange = { editingCell = null; vm.toggleChecked(item.code) }, modifier = Modifier.size(32.dp)) }
                            Text("${idx + 1}", color = txtColor, fontSize = 12.sp, modifier = Modifier.width(34.dp))
                            Text(item.code, color = txtColor, fontWeight = FontWeight.Bold, fontSize = 14.sp, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis, textDecoration = if (item.found) TextDecoration.LineThrough else TextDecoration.None, modifier = Modifier.weight(1f).padding(end = 4.dp))
                            Column(Modifier.width(96.dp).padding(end = 6.dp)) {
                                Text(if (item.found) "ĐÃ CÓ • ${item.foundZoneName}" else "Chưa thấy", color = if (item.found) Color(0xFF69F0AE) else Color(0xFFD32F2F), fontWeight = FontWeight.Bold, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                if (doneTime.isNotEmpty()) Text("✓ $doneTime", color = Color(0xFFB9F6CA), fontSize = 10.sp, maxLines = 1)
                            }
                        }
                        Row(Modifier.fillMaxWidth().padding(start = 38.dp), verticalAlignment = Alignment.CenterVertically) {
                            Row(Modifier.weight(0.52f).border(0.5.dp, Color(0xFFBDBDBD)).clickable { areaDialogCode = item.code }.padding(horizontal = 6.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text("Khu: ", color = txtColor.copy(alpha = 0.65f), fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                                Text(item.targetArea.ifEmpty { "Chọn khu tìm" }, color = if (item.targetArea.isEmpty()) txtColor.copy(alpha = 0.45f) else if (item.found) Color(0xFF80D8FF) else Color(0xFF1565C0), fontWeight = FontWeight.Bold, fontSize = 11.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            }
                            FastExcelCell("MEV/Cont:", item.mevCode, "MEV/Cont", txtColor, editingCell == (item.code to "MEV"), { editingCell = item.code to "MEV" }, { editingCell = null }, { vm.updateMev(item.code, it) }, Modifier.weight(0.48f))
                        }
                        Row(Modifier.fillMaxWidth().padding(start = 38.dp), verticalAlignment = Alignment.CenterVertically) {
                            FastExcelCell("Nguồn:", item.sourceTag, "Shopee/Thúy Duy/MES", txtColor, editingCell == (item.code to "TAG"), { editingCell = item.code to "TAG" }, { editingCell = null }, { vm.updateSourceTag(item.code, it) }, Modifier.weight(0.52f))
                            Row(Modifier.weight(0.48f).border(0.5.dp, Color(0xFFBDBDBD)).clickable { photoDialogCode = item.code }.padding(horizontal = 6.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.PhotoCamera, null, tint = if (item.photoUris.isNotEmpty()) Color(0xFF00E676) else txtColor.copy(alpha = 0.65f), modifier = Modifier.size(14.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Ảnh (${item.photoUris.size}/3)", color = txtColor, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                            }
                        }
                        Row(Modifier.fillMaxWidth().padding(start = 38.dp), verticalAlignment = Alignment.CenterVertically) {
                            FastExcelCell("Chi tiết:", item.note, "Vị trí, SL, QC, loại liệu...", txtColor, editingCell == (item.code to "NOTE"), { editingCell = item.code to "NOTE" }, { editingCell = null }, { vm.updateNote(item.code, it) }, Modifier.weight(1f))
                            Box(Modifier.width(34.dp).height(28.dp).border(0.5.dp, Color(0xFFBDBDBD)).clickable { deletingCode = item.code }, contentAlignment = Alignment.Center) { Icon(Icons.Default.DeleteOutline, "Xóa mã", tint = Color(0xFFEF5350), modifier = Modifier.size(16.dp)) }
                        }
                    }
                }
            }
        }
    }

    if (batchPhotoUris.isNotEmpty()) {
        BatchPhotoSplitDialog(
            photoUris = batchPhotoUris, defaultSourceTag = sourceTag, defaultMev = batchMev,
            onAddItem = { c, m, a, t, n, u -> vm.addManualItem(ctx, c, m, a, t, n, u, activeZone?.recordId.orEmpty(), activeZone?.name.orEmpty()); showInputBox = false; noticeMsg = "Đã lưu mã $c!" },
            onDismiss = { batchPhotoUris = emptyList() }
        )
    }
    if (showExportDialog) {
        AlertDialog(
            onDismissRequest = { showExportDialog = false },
            title = { Text("Chọn kiểu xuất báo cáo", fontSize = 16.sp, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("XUẤT ẢNH CHO SẾP", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Color(0xFF1B5E20))
                    Button(onClick = { showExportDialog = false; ExcelTableImageExporter.exportAndShare(ctx, session, ExportImageMode.ALL).onSuccess { noticeMsg = "Đã xuất ảnh tổng kết!" }.onFailure { noticeMsg = "Lỗi: ${it.message}" } }, modifier = Modifier.fillMaxWidth()) { Text("1. Ảnh tổng kết (Tất cả)") }
                    OutlinedButton(onClick = { showExportDialog = false; ExcelTableImageExporter.exportAndShare(ctx, session, ExportImageMode.UNFOUND).onSuccess { noticeMsg = "Đã xuất ảnh chưa tìm thấy!" }.onFailure { noticeMsg = "Lỗi: ${it.message}" } }, modifier = Modifier.fillMaxWidth()) { Text("2. Ảnh chưa tìm thấy") }
                    OutlinedButton(onClick = { showExportDialog = false; ExcelTableImageExporter.exportAndShare(ctx, session, ExportImageMode.FOUND).onSuccess { noticeMsg = "Đã xuất ảnh đã tìm thấy!" }.onFailure { noticeMsg = "Lỗi: ${it.message}" } }, modifier = Modifier.fillMaxWidth()) { Text("3. Ảnh đã tìm thấy") }
                    HorizontalDivider(Modifier.padding(vertical = 4.dp))
                    Text("XUẤT VĂN BẢN GỌN (MÃ + TRẠNG THÁI)", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Color(0xFF1565C0))
                    OutlinedButton(onClick = { copyCompact(session.items, "Tất cả") }, modifier = Modifier.fillMaxWidth()) { Text("Copy văn bản gọn (Tất cả)") }
                    OutlinedButton(onClick = { copyCompact(session.items.filter { !it.found }, "Chưa tìm thấy") }, modifier = Modifier.fillMaxWidth()) { Text("Copy văn bản (Chỉ chưa tìm thấy)") }
                }
            },
            confirmButton = { TextButton(onClick = { showExportDialog = false }) { Text("Đóng") } }
        )
    }
    photoDialogCode?.let { code ->
        val photos = session.items.firstOrNull { it.code == code }?.photoUris.orEmpty()
        AlertDialog(
            onDismissRequest = { photoDialogCode = null },
            title = { Text("Ảnh mã $code (${photos.size}/3)", fontSize = 16.sp, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (photos.size < 3) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = { pendingCameraCode = code; launchCameraFor(code) }, modifier = Modifier.weight(1f)) { Icon(Icons.Default.CameraAlt, null, Modifier.size(16.dp)); Spacer(Modifier.width(4.dp)); Text("Chụp", fontSize = 12.sp) }
                            OutlinedButton(onClick = { pickGallery.launch("image/*") }, modifier = Modifier.weight(1f)) { Icon(Icons.Default.PhotoLibrary, null, Modifier.size(16.dp)); Spacer(Modifier.width(4.dp)); Text("Thư viện", fontSize = 12.sp) }
                        }
                    }
                    photos.forEachIndexed { idx, path ->
                        val bmp = remember(path) { BitmapFactory.decodeFile(path)?.asImageBitmap() }
                        Card(shape = RoundedCornerShape(8.dp)) {
                            Column(Modifier.padding(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                                    Text("Ảnh ${idx + 1} (tem / thùng / ghi chú)", fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                                    IconButton(onClick = { vm.removePhoto(code, path) }, modifier = Modifier.size(24.dp)) { Icon(Icons.Default.Delete, "Xóa ảnh", tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(16.dp)) }
                                }
                                if (bmp != null) Image(bitmap = bmp, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxWidth().height(150.dp))
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { photoDialogCode = null }) { Text("Xong") } }
        )
    }
    areaDialogCode?.let { code ->
        AlertDialog(onDismissRequest = { areaDialogCode = null }, title = { Text("Chọn khu vực tìm mã $code", fontSize = 16.sp) }, text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { SMT_AREAS.forEach { area -> OutlinedButton(onClick = { vm.updateArea(code, area); areaDialogCode = null }, modifier = Modifier.fillMaxWidth()) { Text(area) } } } }, confirmButton = { TextButton(onClick = { areaDialogCode = null }) { Text("Đóng") } })
    }
    deletingCode?.let { target ->
        AlertDialog(onDismissRequest = { deletingCode = null }, title = { Text("Xóa mã khỏi list?") }, text = { Text("Xóa mã \"$target\" khỏi bảng kiểm hàng này?") }, confirmButton = { Button(onClick = { vm.removeCode(target); deletingCode = null; noticeMsg = "Đã xóa mã $target!" }, colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)) { Text("Xóa") } }, dismissButton = { TextButton(onClick = { deletingCode = null }) { Text("Hủy") } })
    }
    if (showHistory) {
        DailyHistoryDialog(history, { showHistory = false }, { ExcelTableImageExporter.exportHistoryAndShare(ctx, it) }, { vm.copyUnfoundFromHistory(it, activeZone?.recordId.orEmpty(), activeZone?.name.orEmpty()); showHistory = false; showInputBox = false; noticeMsg = "Đã chép các mã chưa xong từ ngày ${it.dateLabel} sang hôm nay!" }, vm::deleteHistory)
    }
}

@Composable
private fun DailyHistoryDialog(history: List<DailyHistoryEntry>, onDismiss: () -> Unit, onShareEntry: (DailyHistoryEntry) -> Unit, onCopyUnfound: (DailyHistoryEntry) -> Unit, onDelete: (String) -> Unit) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
                Row(Modifier.fillMaxWidth().padding(8.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) { IconButton(onClick = onDismiss) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Đóng") }; Text("Lịch Sử Tìm Liệu Theo Ngày", fontWeight = FontWeight.Bold, fontSize = 17.sp); Spacer(Modifier.width(48.dp)) }
                if (history.isEmpty()) Box(Modifier.fillMaxSize(), Alignment.Center) { Text("Chưa có lịch sử ngày cũ.\nQua ngày mới hệ thống sẽ tự động lưu tại đây!", color = MaterialTheme.colorScheme.onSurfaceVariant) }
                else LazyColumn(Modifier.fillMaxSize().padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(bottom = 20.dp)) {
                    items(history, key = { it.id }) { entry ->
                        Card(shape = RoundedCornerShape(10.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) { Text("Ngày ${entry.dateLabel} (${entry.foundCount}/${entry.totalCount} mã)", fontWeight = FontWeight.Bold, color = Color(0xFF1B5E20)); IconButton(onClick = { onDelete(entry.id) }, modifier = Modifier.size(28.dp)) { Icon(Icons.Default.Delete, "Xóa", tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(18.dp)) } }
                                entry.items.forEachIndexed { i, it -> val tStr = if (it.found && it.foundAtMs > 0L) " • ${ROW_TIME_FMT.format(Date(it.foundAtMs))}" else ""; val areaTag = if (it.targetArea.isNotBlank()) " [${it.targetArea}]" else ""; Text("${i + 1}. ${it.code}$areaTag — ${if (it.found) "✓ Đã có (${it.foundZoneName}$tStr)" else "✗ Chưa thấy"}", fontSize = 12.sp, color = if (it.found) Color(0xFF2E7D32) else Color(0xFFC62828)) }
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) { OutlinedButton(onClick = { onShareEntry(entry) }, modifier = Modifier.weight(1f)) { Icon(Icons.Default.Share, null, Modifier.size(16.dp)); Spacer(Modifier.width(4.dp)); Text("Gửi ảnh ngày này", fontSize = 12.sp) }; if (entry.foundCount < entry.totalCount) Button(onClick = { onCopyUnfound(entry) }, modifier = Modifier.weight(1f)) { Text("Làm tiếp mã thiếu", fontSize = 12.sp) } }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FastExcelCell(prefix: String, value: String, placeholder: String, textColor: Color, isEditing: Boolean, onStartEdit: () -> Unit, onDoneEdit: () -> Unit, onChange: (String) -> Unit, modifier: Modifier = Modifier) {
    Row(modifier.border(0.5.dp, Color(0xFFBDBDBD)).clickable { onStartEdit() }.padding(horizontal = 6.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("$prefix ", color = textColor.copy(alpha = 0.65f), fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
        if (isEditing) {
            val req = remember { FocusRequester() }; LaunchedEffect(Unit) { runCatching { req.requestFocus() } }
            BasicTextField(value = value, onValueChange = onChange, singleLine = true, textStyle = LocalTextStyle.current.copy(color = textColor, fontSize = 12.sp), keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { onDoneEdit() }), modifier = Modifier.weight(1f).focusRequester(req))
            Icon(Icons.Default.Check, "Xong", tint = Color(0xFF00C853), modifier = Modifier.size(16.dp).clickable { onDoneEdit() })
        } else Text(value.ifEmpty { placeholder }, color = if (value.isEmpty()) textColor.copy(alpha = 0.4f) else textColor, fontSize = 11.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
    }
}
