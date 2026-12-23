package com.smartwarehouse.scanner.ui.search
import com.smartwarehouse.scanner.salary.SalaryMainDialog
import androidx.compose.material.icons.filled.Payments

import android.content.*
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTransformGestures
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
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.*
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
    fun appendToTable(rawText: String, zId: String, zName: String) {
        val parsed = searchListRepo.parseStructuredItems(rawText); if (parsed.isEmpty()) return
        viewModelScope.launch { val ex = cartonRepo.findExistingMatchesForTargets(parsed.map { it.code }); searchListRepo.appendStructuredItems(parsed, zId.ifBlank { "default" }, zName.ifBlank { "Kho chính" }, ex) }
    }
    fun replaceTable(rawText: String, zId: String, zName: String) {
        val parsed = searchListRepo.parseStructuredItems(rawText); if (parsed.isEmpty()) return
        viewModelScope.launch { val ex = cartonRepo.findExistingMatchesForTargets(parsed.map { it.code }); searchListRepo.startStructuredSession(parsed, zId.ifBlank { "default" }, zName.ifBlank { "Kho chính" }, ex) }
    }
    fun addManualItem(ctx: Context, code: String, note: String, photoUri: Uri?, zId: String, zName: String) {
        val c = code.trim(); if (c.isEmpty()) return
        val item = SearchTargetItem(code = c, note = note.trim())
        viewModelScope.launch {
            val ex = cartonRepo.findExistingMatchesForTargets(listOf(c))
            searchListRepo.appendStructuredItems(listOf(item), zId.ifBlank { "default" }, zName.ifBlank { "Kho chính" }, ex)
            if (photoUri != null) setSinglePhoto(ctx, c, photoUri)
        }
    }
    fun setSinglePhoto(ctx: Context, code: String, uri: Uri, onDone: (String) -> Unit = {}) {
        viewModelScope.launch {
            val old = session.value.items.firstOrNull { it.code == code }?.photoUris.orEmpty()
            WarehousePhotoStore.saveCompressedPhoto(ctx, uri, session.value.sessionDateKey)
                .onSuccess { path ->
                    old.forEach { searchListRepo.removeItemPhotoUri(code, it); WarehousePhotoStore.deletePhotoFile(it) }
                    searchListRepo.addItemPhotoUri(code, path); onDone("Đã lưu ảnh cho $code")
                }
                .onFailure { onDone("Lỗi ảnh: ${it.message}") }
        }
    }
    fun clearPhoto(code: String) {
        val old = session.value.items.firstOrNull { it.code == code }?.photoUris.orEmpty()
        old.forEach { searchListRepo.removeItemPhotoUri(code, it); WarehousePhotoStore.deletePhotoFile(it) }
    }
    fun copyUnfoundFromHistory(entry: DailyHistoryEntry, zId: String, zName: String) {
        val unfound = entry.items.filter { !it.found }; if (unfound.isEmpty()) return
        viewModelScope.launch { val ex = cartonRepo.findExistingMatchesForTargets(unfound.map { it.code }); searchListRepo.appendStructuredItems(unfound, zId.ifBlank { "default" }, zName.ifBlank { "Kho chính" }, ex) }
    }
    fun toggleChecked(code: String) = searchListRepo.toggleItemChecked(code)
    fun updateNote(code: String, note: String) = searchListRepo.updateItemNote(code, note)
    fun removeCode(code: String) { clearPhoto(code); searchListRepo.removeItem(code) }
    fun renameCode(oldCode: String, newRaw: String, zId: String, zName: String, onDone: (String) -> Unit) {
        val newCode = newRaw.trim()
        if (newCode.isEmpty() || newCode == oldCode) return
        val oldItem = session.value.items.firstOrNull { it.code == oldCode } ?: return
        if (session.value.items.any { it.code.equals(newCode, ignoreCase = true) && it.code != oldCode }) { onDone("Mã [$newCode] đã tồn tại!"); return }
        viewModelScope.launch {
            val updated = oldItem.copy(code = newCode, photoUris = emptyList())
            searchListRepo.removeItem(oldCode)
            val ex = cartonRepo.findExistingMatchesForTargets(listOf(newCode))
            searchListRepo.appendStructuredItems(listOf(updated), zId.ifBlank { "default" }, zName.ifBlank { "Kho chính" }, ex)
            oldItem.photoUris.forEach { searchListRepo.addItemPhotoUri(newCode, it) }
            if (oldItem.found && session.value.items.firstOrNull { it.code == newCode }?.found == false) searchListRepo.toggleItemChecked(newCode)
            onDone("Đã sửa: $oldCode → $newCode")
        }
    }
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
    var excelQuery by remember { mutableStateOf("") }
    var showInputBox by remember { mutableStateOf(!session.isActive) }
    var showManualAdd by remember { mutableStateOf(false) }
    var manualCode by remember { mutableStateOf("") }
    var manualNote by remember { mutableStateOf("") }
    var batchPhotoUris by remember { mutableStateOf<List<Uri>>(emptyList()) }
    var showHistory by remember { mutableStateOf(false) }; var showExcelLookup by remember { mutableStateOf(false) }; var showShip32 by remember { mutableStateOf(false) }; var showContainerSign by remember { mutableStateOf(false) }; var showMovies by remember { mutableStateOf(false) }; var showDiary by remember { mutableStateOf(false) }; var showGrabTikTok by remember { mutableStateOf(false) }; var showPlanner by remember { mutableStateOf(false) }; var showDiscipline by remember { mutableStateOf(false) }; var showExpense by remember { mutableStateOf(false) }; var showPersonalBackup by remember { mutableStateOf(false) }; var showReminders by remember { mutableStateOf(false) }; var showSalary by remember { mutableStateOf(false) }; var showFeatureSettings by remember { mutableStateOf(false) }; val featVer by AppFeatureSettingsStore.version.collectAsState(); val featCfg = remember(featVer) { AppFeatureSettingsStore.load(ctx) }; var showMatLib by remember { mutableStateOf(false) }; var showBackup by remember { mutableStateOf(false) }; var showCatalogMgr by remember { mutableStateOf(false) }; var promptMatCode by remember { mutableStateOf<String?>(null) }; var matVer by remember { mutableStateOf(0) }; val catVer by MasterCatalog.version.collectAsState(); val signVer by ContainerSignStore.version.collectAsState(); val unsignedSignCount = remember(signVer) { ContainerSignStore.loadAll(ctx).count { !it.isSigned } }; val matMap = remember(matVer) { MaterialInfoStore.loadAll(ctx).associateBy { it.code.trim().uppercase() } }
    var showExportDialog by remember { mutableStateOf(false) }
    var editingNoteCode by remember { mutableStateOf<String?>(null) }
    var deletingCode by remember { mutableStateOf<String?>(null) }
    var confirmEditCode by remember { mutableStateOf<String?>(null) }
    var editingCodeTarget by remember { mutableStateOf<String?>(null) }
    var editingCodeText by remember { mutableStateOf("") }
    var photoDialogCode by remember { mutableStateOf<String?>(null) }
    var pendingCamCode by remember { mutableStateOf<String?>(null) }
    var pendingCamUri by remember { mutableStateOf<Uri?>(null) }
    var selZoneId by remember { mutableStateOf("") }
    var newZoneName by remember { mutableStateOf("") }
    var newMode by remember { mutableStateOf(false) }
    var zoneMenuOpen by remember { mutableStateOf(false) }
    var noticeMsg by remember { mutableStateOf<String?>(null) }

    val pickMultiple = rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris ->
        if (uris.isNotEmpty()) batchPhotoUris = uris
    }
    val pickOne = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        val t = photoDialogCode ?: pendingCamCode
        if (uri != null && t != null) vm.setSinglePhoto(ctx, t, uri) { noticeMsg = it }
        pendingCamCode = null
    }
    val takePic = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val t = pendingCamCode; val u = pendingCamUri
        if (ok && t != null && u != null) vm.setSinglePhoto(ctx, t, u) { noticeMsg = it }
        pendingCamCode = null; pendingCamUri = null
    }
    fun launchCamera(code: String) {
        val f = File(File(ctx.cacheDir, "cam_tmp").apply { mkdirs() }, "cam_${System.currentTimeMillis()}.jpg")
        val u = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", f)
        pendingCamCode = code; pendingCamUri = u; takePic.launch(u)
    }

    LaunchedEffect(session.isActive) { if (!session.isActive) showInputBox = true }
    LaunchedEffect(zones) { if (selZoneId.isEmpty() && zones.isNotEmpty()) selZoneId = zones.first().recordId; if (zones.isEmpty()) newMode = true }
    val visibleItems = remember(session.items, excelQuery) { CodeSortHelper.sortItems(session.items.filter { it.matchesExcelQuery(excelQuery) }) }
    fun copyCompact(list: List<SearchTargetItem>, label: String) {
        (ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("Report", vm.compactTextFor(list)))
        noticeMsg = "Đã copy ($label) — dán gửi ngay!"; showExportDialog = false
    }
    val activeZone = zones.firstOrNull { it.recordId == selZoneId }

    Box(Modifier.fillMaxSize()) {
    Scaffold(
        topBar = {
            val findOn = featCfg.isEnabled(AppFeatureSettingsStore.F_FIND)
            TopAppBar(
                title = {
                    val baseTitle = if (findOn) featCfg.labelOf(AppFeatureSettingsStore.F_FIND) else "Cá nhân"
                    val t = if (findOn && session.isActive) "$baseTitle (${session.foundCount}/${session.totalCount})" else baseTitle
                    Text(t, fontWeight = FontWeight.Bold, fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                },
                actions = {
                    if (findOn) {
                        IconButton(onClick = { pickMultiple.launch("image/*") }, modifier = Modifier.size(34.dp)) { Icon(Icons.Default.Collections, "Nhập chùm ảnh") }
                        IconButton(onClick = { showManualAdd = !showManualAdd }, modifier = Modifier.size(34.dp)) { Icon(Icons.Default.EditNote, "Thêm thủ công") }
                    }
                    if (featCfg.isEnabled(AppFeatureSettingsStore.F_CATALOG)) {
                        val pendCat = remember(catVer) { MasterCatalog.getPending(ctx).size }
                        val catLbl = featCfg.labelOf(AppFeatureSettingsStore.F_CATALOG)
                        Surface(onClick = { showCatalogMgr = true }, shape = RoundedCornerShape(50), color = if (pendCat > 0) Color(0xFFFF6F00) else Color(0xFF1B5E20)) {
                            Text(if (pendCat > 0) "$catLbl ($pendCat)" else catLbl, color = Color.White, fontSize = 10.5.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp))
                        }
                    }
                    if (featCfg.isEnabled(AppFeatureSettingsStore.F_SALARY)) {
                        IconButton(onClick = { showSalary = true }, modifier = Modifier.size(34.dp)) { Icon(Icons.Default.Payments, featCfg.labelOf(AppFeatureSettingsStore.F_SALARY)) }
                    }
                    if (featCfg.isEnabled(AppFeatureSettingsStore.F_MOVIES)) {
                        IconButton(onClick = { showMovies = true }, modifier = Modifier.size(34.dp)) { Icon(Icons.Default.Movie, featCfg.labelOf(AppFeatureSettingsStore.F_MOVIES)) }
                    }
                    if (featCfg.isEnabled(AppFeatureSettingsStore.F_GRAB_TIKTOK)) {
                        IconButton(onClick = { showGrabTikTok = true }, modifier = Modifier.size(34.dp)) { Icon(Icons.Default.AddAPhoto, featCfg.labelOf(AppFeatureSettingsStore.F_GRAB_TIKTOK)) }
                    }
                    if (featCfg.isEnabled(AppFeatureSettingsStore.F_PLANNER)) {
                        IconButton(onClick = { showPlanner = true }, modifier = Modifier.size(34.dp)) { Icon(Icons.Default.PlaylistAddCheck, featCfg.labelOf(AppFeatureSettingsStore.F_PLANNER)) }
                    }
                    if (featCfg.isEnabled(AppFeatureSettingsStore.F_DISCIPLINE)) {
                        IconButton(onClick = { showDiscipline = true }, modifier = Modifier.size(34.dp)) { Icon(Icons.Default.CheckCircle, featCfg.labelOf(AppFeatureSettingsStore.F_DISCIPLINE)) }
                    }
                    if (featCfg.isEnabled(AppFeatureSettingsStore.F_EXPENSE)) {
                        IconButton(onClick = { showExpense = true }, modifier = Modifier.size(34.dp)) { Icon(Icons.Default.TableChart, featCfg.labelOf(AppFeatureSettingsStore.F_EXPENSE)) }
                    }
                        if (featCfg.isEnabled(AppFeatureSettingsStore.F_DIARY)) {
                        IconButton(onClick = { showDiary = true }, modifier = Modifier.size(34.dp)) { Icon(Icons.Default.AutoStories, featCfg.labelOf(AppFeatureSettingsStore.F_DIARY)) }
                    }
                    if (featCfg.isEnabled(AppFeatureSettingsStore.F_BACKUP)) {
                        IconButton(onClick = { if (findOn) showBackup = true else showPersonalBackup = true }, modifier = Modifier.size(34.dp)) { Icon(Icons.Default.Backup, featCfg.labelOf(AppFeatureSettingsStore.F_BACKUP)) }
                    }
                    IconButton(onClick = { showFeatureSettings = true }, modifier = Modifier.size(34.dp)) { Icon(Icons.Default.Settings, "Cài đặt tổng") }
                    if (findOn && session.isActive) {
                        IconButton(onClick = { showInputBox = !showInputBox }, modifier = Modifier.size(34.dp)) { Icon(if (showInputBox) Icons.Default.ExpandLess else Icons.Default.AddCircleOutline, "Dán list") }
                        IconButton(onClick = { showExportDialog = true }, modifier = Modifier.size(34.dp)) { Icon(Icons.Default.Share, "Xuất báo cáo") }
                        IconButton(onClick = vm::clearAll, modifier = Modifier.size(34.dp)) { Icon(Icons.Default.DeleteOutline, "Xóa hết", tint = MaterialTheme.colorScheme.error) }
                    }
                }
            )
        },
        floatingActionButton = {
            if (featCfg.isEnabled(AppFeatureSettingsStore.F_FIND) && session.isActive) {
                ExtendedFloatingActionButton(
                    onClick = {
                        val z = activeZone ?: zones.firstOrNull()
                        if (z != null) vm.startScanInZone(z.recordId, z.name, onStartScanInZone)
                        else vm.startScanNewZone("Kho chính", onStartScanInZone)
                    },
                    icon = { Icon(Icons.Default.CameraAlt, "Quét tìm") },
                    text = { Text("Quét", fontWeight = FontWeight.Bold) },
                    containerColor = Color(0xFF1B5E20),
                    contentColor = Color.White
                )
            }
        },
        bottomBar = {
            val anyWorkTab = featCfg.isEnabled(AppFeatureSettingsStore.F_FIND) ||
                featCfg.isEnabled(AppFeatureSettingsStore.F_SHIP32) ||
                featCfg.isEnabled(AppFeatureSettingsStore.F_SIGN) ||
                featCfg.isEnabled(AppFeatureSettingsStore.F_MATLIB) ||
                featCfg.isEnabled(AppFeatureSettingsStore.F_EXCEL) ||
                featCfg.isEnabled(AppFeatureSettingsStore.F_HISTORY)
            if (anyWorkTab) {
                NavigationBar {
                    if (featCfg.isEnabled(AppFeatureSettingsStore.F_FIND)) {
                        val lbl = featCfg.labelOf(AppFeatureSettingsStore.F_FIND)
                        NavigationBarItem(
                            selected = !showShip32 && !showContainerSign && !showMatLib && !showExcelLookup && !showHistory,
                            onClick = { showShip32 = false; showContainerSign = false; showMatLib = false; showExcelLookup = false; showHistory = false },
                            icon = { Icon(Icons.Default.PlaylistAddCheck, lbl) },
                            label = { Text(lbl, fontSize = 10.sp, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis) }
                        )
                    }
                    if (featCfg.isEnabled(AppFeatureSettingsStore.F_SHIP32)) {
                        val lbl = featCfg.labelOf(AppFeatureSettingsStore.F_SHIP32)
                        NavigationBarItem(
                            selected = showShip32,
                            onClick = { showContainerSign = false; showMatLib = false; showExcelLookup = false; showHistory = false; showShip32 = true },
                            icon = { Icon(Icons.Default.LocalShipping, lbl) },
                            label = { Text(lbl, fontSize = 10.sp, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis) }
                        )
                    }
                    if (featCfg.isEnabled(AppFeatureSettingsStore.F_SIGN)) {
                        val lbl = featCfg.labelOf(AppFeatureSettingsStore.F_SIGN)
                        NavigationBarItem(
                            selected = showContainerSign,
                            onClick = { showShip32 = false; showMatLib = false; showExcelLookup = false; showHistory = false; showContainerSign = true },
                            icon = {
                                BadgedBox(badge = { if (unsignedSignCount > 0) Badge { Text("$unsignedSignCount") } }) {
                                    Icon(Icons.Default.FactCheck, lbl)
                                }
                            },
                            label = { Text(lbl, fontSize = 10.sp, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis) }
                        )
                    }
                    if (featCfg.isEnabled(AppFeatureSettingsStore.F_MATLIB)) {
                        val lbl = featCfg.labelOf(AppFeatureSettingsStore.F_MATLIB)
                        NavigationBarItem(
                            selected = showMatLib,
                            onClick = { showShip32 = false; showContainerSign = false; showExcelLookup = false; showHistory = false; showMatLib = true },
                            icon = { Icon(Icons.Default.Inventory2, lbl) },
                            label = { Text(lbl, fontSize = 10.sp, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis) }
                        )
                    }
                    if (featCfg.isEnabled(AppFeatureSettingsStore.F_EXCEL)) {
                        val lbl = featCfg.labelOf(AppFeatureSettingsStore.F_EXCEL)
                        NavigationBarItem(
                            selected = showExcelLookup,
                            onClick = { showShip32 = false; showContainerSign = false; showMatLib = false; showHistory = false; showExcelLookup = true },
                            icon = { Icon(Icons.Default.TableChart, lbl) },
                            label = { Text(lbl, fontSize = 10.sp, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis) }
                        )
                    }
                    if (featCfg.isEnabled(AppFeatureSettingsStore.F_HISTORY)) {
                        val lbl = featCfg.labelOf(AppFeatureSettingsStore.F_HISTORY)
                        NavigationBarItem(
                            selected = showHistory,
                            onClick = { showShip32 = false; showContainerSign = false; showMatLib = false; showExcelLookup = false; showHistory = true },
                            icon = {
                                BadgedBox(badge = { if (history.isNotEmpty()) Badge { Text("${history.size}") } }) {
                                    Icon(Icons.Default.History, lbl)
                                }
                            },
                            label = { Text(lbl, fontSize = 10.sp, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis) }
                        )
                    }
                }
            }
        }
    ) { pad ->

        if (!featCfg.isEnabled(AppFeatureSettingsStore.F_FIND)) {
            val plannerVer by CleanTaskPlannerStore.version.collectAsState()
            val (planDone, planTotal) = remember(plannerVer) { CleanTaskPlannerStore.todaySummary(ctx) }
            val grabVer by GrabTikTokStore.version.collectAsState()
            val grabTodayKey = remember { WeeklyExpenseXlsxExporter.formatDayKeyFromMs(System.currentTimeMillis()) }
            val (grabInc, grabExp, grabOrders) = remember(grabVer, grabTodayKey) { GrabTikTokStore.dayTotals(ctx, grabTodayKey) }

            Column(
                Modifier.fillMaxSize().padding(pad).padding(14.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(11.dp)
            ) {
                if (featCfg.isEnabled(AppFeatureSettingsStore.F_GRAB_TIKTOK)) {
                    val activePlat = remember(grabVer) { GrabTikTokStore.loadPrefs(ctx).resolvedActivePlatform() }
                    Card(
                        onClick = { showGrabTikTok = true },
                        shape = RoundedCornerShape(14.dp),
                        colors = CardDefaults.cardColors(containerColor = Color(activePlat.softBgHex)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            DriverPlatformIconBadge(platform = activePlat, sizeDp = 40.dp, fontSp = 19.sp)
                            Column(Modifier.weight(1f)) {
                                Text(
                                    "${featCfg.labelOf(AppFeatureSettingsStore.F_GRAB_TIKTOK)} (${activePlat.label})",
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 16.sp,
                                    color = Color(activePlat.darkColorHex)
                                )
                                Text(
                                    if (grabOrders == 0 && grabExp == 0L) "Chụp đơn lồng tiền & tip làm TikTok, đo GPS & xuất Excel"
                                    else "Hôm nay: $grabOrders đơn • Tổng kết ${MinhDecisionEngine.formatSignedVnd(grabInc - grabExp)}",
                                    fontSize = 12.sp,
                                    color = Color(activePlat.primaryColorHex)
                                )
                            }
                        }
                    }
                }
                if (featCfg.isEnabled(AppFeatureSettingsStore.F_PLANNER)) {
                    Card(
                        onClick = { showPlanner = true },
                        shape = RoundedCornerShape(14.dp),
                        colors = CardDefaults.cardColors(containerColor = Color(0xFFE8F0FE)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Icon(Icons.Default.PlaylistAddCheck, null, tint = Color(0xFF1A73E8), modifier = Modifier.size(32.dp))
                            Column(Modifier.weight(1f)) {
                                Text(featCfg.labelOf(AppFeatureSettingsStore.F_PLANNER), fontWeight = FontWeight.Bold, fontSize = 16.sp, color = Color(0xFF174EA6))
                                Text(
                                    if (planTotal == 0) "Sạch gọn kiểu Google Tasks • Tự lặp lịch sang ngày mới"
                                    else "Hôm nay: xong $planDone/$planTotal việc • Chạm để xem & sửa",
                                    fontSize = 12.sp,
                                    color = Color(0xFF1A73E8)
                                )
                            }
                        }
                    }
                }

                // Bảng Kỷ luật cũ (Marvel) CHỈ hiện khi được bật trong Cài đặt tổng
                if (featCfg.isEnabled(AppFeatureSettingsStore.F_DISCIPLINE)) {
                    val dashDiscVer by DailyDisciplineStore.version.collectAsState()
                    val dashProgVer by MinhProgressStore.version.collectAsState()
                    val dashDiaryVer by DailyDiaryStore.version.collectAsState()
                    val dashExpVer by PersonalExpenseStore.version.collectAsState()
                    val dashPlan = remember(dashDiscVer) { DailyDisciplineStore.getOrCreateToday(ctx) }
                    val dashProg = remember(dashProgVer) { MinhProgressStore.load(ctx) }
                    val dashRank = remember(dashProg.totalXp, dashProg.useMarvelTheme) { MinhDecisionEngine.resolveLevel(dashProg.totalXp, dashProg.useMarvelTheme) }
                    val dashAvatar = remember(dashProgVer, dashRank.level, dashRank.hero.key) { MinhProgressStore.resolveAvatarPath(ctx, dashRank.level, dashRank.hero.key) }
                    val dashSpent = remember(dashDiaryVer, dashExpVer, dashPlan.dayKey) { DailyDisciplineStore.todayExpenseTotalVnd(ctx, dashPlan.dayKey) }
                    val dashKept = dashProg.dailyBudgetLimitVnd - dashSpent
                    val dashDone = dashPlan.tasks.count { it.isDone }
                    val dashTotal = dashPlan.tasks.size
                    val dashNowMin = remember(dashDiscVer, dashExpVer) {
                        val c = java.util.Calendar.getInstance()
                        c.get(java.util.Calendar.HOUR_OF_DAY) * 60 + c.get(java.util.Calendar.MINUTE)
                    }
                    val dashBest = remember(dashPlan.tasks, dashSpent, dashProg.dailyBudgetLimitVnd, dashNowMin) {
                        MinhDecisionEngine.computeBestStepNow(
                            dashNowMin,
                            dashPlan.tasks,
                            MinhState(nowMinutes = dashNowMin, spentTodayVnd = dashSpent, dailyBudgetLimitVnd = dashProg.dailyBudgetLimitVnd, useMarvelTheme = dashProg.useMarvelTheme)
                        )
                    }
                    val dashAccent = Color(dashRank.hero.colorHex)

                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = dashAccent.copy(alpha = 0.12f)),
                    border = BorderStroke(1.2.dp, dashAccent.copy(alpha = 0.5f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            SharedMarvelHeroAvatar(
                                avatarPath = dashAvatar,
                                hero = dashRank.hero,
                                sizeDp = 50.dp,
                                onClick = { showDiscipline = true }
                            )
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    "Lv.${dashRank.level}/100 • ${dashRank.title}",
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 13.5.sp,
                                    color = dashAccent,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    "${dashProg.totalXp} XP • 🔥 ${dashProg.streakDays} ngày • Xong $dashDone/$dashTotal việc",
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                LinearProgressIndicator(
                                    progress = { dashRank.progressFraction },
                                    color = dashAccent,
                                    trackColor = dashAccent.copy(alpha = 0.2f),
                                    modifier = Modifier.fillMaxWidth().height(5.dp)
                                )
                            }
                        }

                        // Hạn mức sống hôm nay
                        Surface(
                            shape = RoundedCornerShape(9.dp),
                            color = if (dashKept >= 0L) Color(0xFFE8F5E9) else Color(0xFFFFEBEE),
                            border = BorderStroke(0.8.dp, if (dashKept >= 0L) Color(0xFF43A047) else Color(0xFFE53935)),
                            modifier = Modifier.fillMaxWidth().clickable { showExpense = true }
                        ) {
                            Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                                Text(
                                    if (dashKept >= 0L) "💰 Giữ hôm nay: ${MinhDecisionEngine.formatSignedVnd(dashKept)}"
                                    else "🚨 Vượt hạn mức: ${MinhDecisionEngine.formatSignedVnd(dashKept)}",
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 12.sp,
                                    color = if (dashKept >= 0L) Color(0xFF1B5E20) else Color(0xFFB71C1C)
                                )
                                Text(
                                    "Đã chi ${MinhDecisionEngine.formatVnd(dashSpent)} / ${MinhDecisionEngine.formatVnd(dashProg.dailyBudgetLimitVnd)}",
                                    fontSize = 10.5.sp,
                                    color = Color.DarkGray
                                )
                            }
                        }

                        // Bước tốt nhất ngay lúc này
                        Surface(
                            shape = RoundedCornerShape(9.dp),
                            color = Color(0xFF004D40),
                            modifier = Modifier.fillMaxWidth().clickable { showDiscipline = true }
                        ) {
                            Column(Modifier.padding(9.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text("💎 Bước tốt nhất ngay lúc này:", fontSize = 10.5.sp, fontWeight = FontWeight.Bold, color = Color(0xFF80CBC4))
                                Text(dashBest.first, fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            }
                        }

                        // Cảnh báo đang chờ Cứu ván Friday (nếu có)
                        if (dashProg.pendingRescueXp > 0) {
                            Button(
                                onClick = { MinhProgressStore.claimFridayRescue(ctx, dashPlan.dayKey) },
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1565C0)),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                                modifier = Modifier.fillMaxWidth().height(34.dp)
                            ) {
                                Text("🤖 Cứu ván Friday (+${dashProg.pendingRescueXp} XP): ${dashProg.pendingRescueDesc}", fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }

                        // 3 nút thao tác nhanh
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            FilledTonalButton(onClick = { showDiscipline = true }, contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp), modifier = Modifier.weight(1f).height(34.dp)) {
                                Text("✓ Kỷ luật", fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                            }
                            FilledTonalButton(onClick = { showExpense = true }, contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp), modifier = Modifier.weight(1f).height(34.dp)) {
                                Text("💸 Ghi chi", fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                            }
                            FilledTonalButton(onClick = { showReminders = true }, contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp), modifier = Modifier.weight(1f).height(34.dp)) {
                                Text("🔔 Nhắc nhở", fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
                    Card(onClick = { showDiscipline = true }, shape = RoundedCornerShape(14.dp), colors = CardDefaults.cardColors(containerColor = Color(0xFFE0F2F1)), modifier = Modifier.fillMaxWidth()) {
                        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Icon(Icons.Default.CheckCircle, null, tint = Color(0xFF004D40), modifier = Modifier.size(32.dp))
                            Column(Modifier.weight(1f)) {
                                Text(featCfg.labelOf(AppFeatureSettingsStore.F_DISCIPLINE), fontWeight = FontWeight.Bold, fontSize = 16.sp, color = Color(0xFF004D40))
                                Text("Lịch khoa học theo ca, ký checklist, vinh danh & xuất báo cáo", fontSize = 12.sp, color = Color(0xFF00695C))
                            }
                        }
                    }
                }
                if (featCfg.isEnabled(AppFeatureSettingsStore.F_EXPENSE)) {
                    Card(onClick = { showExpense = true }, shape = RoundedCornerShape(14.dp), colors = CardDefaults.cardColors(containerColor = Color(0xFFE8F5E9)), modifier = Modifier.fillMaxWidth()) {
                        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Icon(Icons.Default.TableChart, null, tint = Color(0xFF1B5E20), modifier = Modifier.size(32.dp))
                            Column(Modifier.weight(1f)) {
                                Text(featCfg.labelOf(AppFeatureSettingsStore.F_EXPENSE), fontWeight = FontWeight.Bold, fontSize = 16.sp, color = Color(0xFF1B5E20))
                                Text("Ghi nhanh +/- kèm định vị ngắn & xuất Excel 8 sheet theo tuần", fontSize = 12.sp, color = Color(0xFF2E7D32))
                            }
                        }
                    }
                }
                if (featCfg.isEnabled(AppFeatureSettingsStore.F_DIARY)) {
                    Card(onClick = { showDiary = true }, shape = RoundedCornerShape(14.dp), colors = CardDefaults.cardColors(containerColor = Color(0xFFF3E5F5)), modifier = Modifier.fillMaxWidth()) {
                        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Icon(Icons.Default.AutoStories, null, tint = Color(0xFF4A148C), modifier = Modifier.size(32.dp))
                            Column(Modifier.weight(1f)) {
                                Text(featCfg.labelOf(AppFeatureSettingsStore.F_DIARY), fontWeight = FontWeight.Bold, fontSize = 16.sp, color = Color(0xFF4A148C))
                                Text("Chụp ảnh, lồng ngày giờ + thu chi cộng dồn theo ngày", fontSize = 12.sp, color = Color(0xFF6A1B9A))
                            }
                        }
                    }
                }
                if (featCfg.isEnabled(AppFeatureSettingsStore.F_MOVIES)) {
                    Card(onClick = { showMovies = true }, shape = RoundedCornerShape(14.dp), colors = CardDefaults.cardColors(containerColor = Color(0xFFE3F2FD)), modifier = Modifier.fillMaxWidth()) {
                        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Icon(Icons.Default.Movie, null, tint = Color(0xFF1565C0), modifier = Modifier.size(32.dp))
                            Column(Modifier.weight(1f)) {
                                Text(featCfg.labelOf(AppFeatureSettingsStore.F_MOVIES), fontWeight = FontWeight.Bold, fontSize = 16.sp, color = Color(0xFF0D47A1))
                                Text("Tải phim nền 6 luồng & xem offline full màn hình", fontSize = 12.sp, color = Color(0xFF1976D2))
                            }
                        }
                    }
                }
                if (featCfg.isEnabled(AppFeatureSettingsStore.F_SALARY)) {
                    Card(onClick = { showSalary = true }, shape = RoundedCornerShape(14.dp), colors = CardDefaults.cardColors(containerColor = Color(0xFFE8F5E9)), modifier = Modifier.fillMaxWidth()) {
                        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Icon(Icons.Default.Payments, null, tint = Color(0xFF2E7D32), modifier = Modifier.size(32.dp))
                            Column(Modifier.weight(1f)) {
                                Text(featCfg.labelOf(AppFeatureSettingsStore.F_SALARY), fontWeight = FontWeight.Bold, fontSize = 16.sp, color = Color(0xFF1B5E20))
                                Text("Theo dõi chấm công, tăng ca & lương tháng", fontSize = 12.sp, color = Color(0xFF388E3C))
                            }
                        }
                    }
                }
                if (featCfg.isEnabled(AppFeatureSettingsStore.F_BACKUP)) {
                    Card(onClick = { showPersonalBackup = true }, shape = RoundedCornerShape(14.dp), colors = CardDefaults.cardColors(containerColor = Color(0xFFFFF3E0)), modifier = Modifier.fillMaxWidth()) {
                        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Icon(Icons.Default.Backup, null, tint = Color(0xFFE65100), modifier = Modifier.size(32.dp))
                            Column(Modifier.weight(1f)) {
                                Text(featCfg.labelOf(AppFeatureSettingsStore.F_BACKUP), fontWeight = FontWeight.Bold, fontSize = 16.sp, color = Color(0xFFE65100))
                                Text("Sao lưu & khôi phục trọn bộ Kỷ luật, Marvel, Chi tiêu, Nhật ký", fontSize = 12.sp, color = Color(0xFFF57C00))
                            }
                        }
                    }
                }
            }
        } else {
        LazyColumn(Modifier.fillMaxSize().padding(pad).padding(horizontal = 8.dp), contentPadding = PaddingValues(top = 8.dp, bottom = 80.dp)) {
            if (showManualAdd) {
                item(key = "manual_add") {
                    Card(shape = RoundedCornerShape(8.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant), modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
                        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("Thêm mã hàng thủ công", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                            OutlinedTextField(value = manualCode, onValueChange = { manualCode = it }, label = { Text("Mã hàng *") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                            CatalogStatusBanner(rawCode = manualCode, onOpenCatalog = { showCatalogMgr = true })
                            OutlinedTextField(value = manualNote, onValueChange = { manualNote = it }, label = { Text("Ghi chú (tùy chọn)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(onClick = { pickMultiple.launch("image/*") }, modifier = Modifier.weight(1f)) { Icon(Icons.Default.Collections, null, Modifier.size(16.dp)); Spacer(Modifier.width(4.dp)); Text("Chọn 20-30 ảnh", fontSize = 11.5.sp) }
                                Button(onClick = {
                                    vm.addManualItem(ctx, manualCode, manualNote, null, activeZone?.recordId.orEmpty(), activeZone?.name.orEmpty())
                                    noticeMsg = "Đã thêm ${manualCode.trim()}!"; manualCode = ""; manualNote = ""
                                }, enabled = manualCode.trim().isNotEmpty(), modifier = Modifier.weight(1f)) { Text("Lưu mã", fontSize = 12.sp) }
                            }
                        }
                    }
                }
            }
            if (showInputBox) {
                item(key = "input_panel") {
                    Column(Modifier.fillMaxWidth().padding(bottom = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Button(onClick = { pickMultiple.launch("image/*") }, modifier = Modifier.fillMaxWidth().height(46.dp)) {
                            Icon(Icons.Default.Collections, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
                            Text("Nhập chùm ảnh (20–30 ảnh) + OCR Zoom", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        }
                        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                            Text("Hoặc dán nhanh danh sách mã:", fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                            OutlinedButton(onClick = {
                                (ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("GeminiPrompt", GEMINI_PROMPT_TEMPLATE))
                                noticeMsg = "Đã copy Prompt!"
                            }, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp), modifier = Modifier.height(28.dp)) { Text("Copy Prompt", fontSize = 11.sp) }
                        }
                        OutlinedTextField(value = rawText, onValueChange = { rawText = it }, placeholder = { Text("Mỗi dòng 1 mã hàng...") }, modifier = Modifier.fillMaxWidth().heightIn(min = 76.dp, max = 120.dp))
                        if (rawText.trim().length >= 3) {
                            val (h32List, daList, unkList) = remember(rawText, catVer) { MasterCatalog.inspectTextCodes(ctx, rawText) }
                            if (h32List.isNotEmpty() || daList.isNotEmpty() || unkList.isNotEmpty()) {
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = if (daList.isNotEmpty()) Color(0xFFFFEBEE) else Color(0xFFE8F5E9),
                                    border = BorderStroke(1.dp, if (daList.isNotEmpty()) Color(0xFFD32F2F) else Color(0xFF4CAF50)),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                        Text(
                                            "Phân loại nhanh: ✓ ${h32List.size} Hàng 32 • ⚠ ${daList.size} Đồng An • ? ${unkList.size} chưa phân loại",
                                            fontSize = 11.5.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = if (daList.isNotEmpty()) Color(0xFFB71C1C) else Color(0xFF1B5E20)
                                        )
                                        if (daList.isNotEmpty()) {
                                            Text(
                                                "⚠ Mã Đồng An: " + daList.joinToString(", ") { it.code },
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = Color(0xFFC62828)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        if (session.isActive) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(onClick = { vm.appendToTable(rawText, activeZone?.recordId.orEmpty(), activeZone?.name.orEmpty()); rawText = ""; showInputBox = false; noticeMsg = "Đã cộng thêm!" }, enabled = rawText.trim().isNotEmpty(), modifier = Modifier.weight(1.3f).height(44.dp)) { Text("+ Cộng thêm list", fontSize = 12.sp) }
                                OutlinedButton(onClick = { vm.replaceTable(rawText, activeZone?.recordId.orEmpty(), activeZone?.name.orEmpty()); rawText = ""; showInputBox = false }, enabled = rawText.trim().isNotEmpty(), modifier = Modifier.weight(1f).height(44.dp)) { Text("Tạo mới", fontSize = 12.sp) }
                            }
                        } else {
                            OutlinedButton(onClick = { vm.replaceTable(rawText, activeZone?.recordId.orEmpty(), activeZone?.name.orEmpty()); rawText = ""; showInputBox = false }, enabled = rawText.trim().isNotEmpty(), modifier = Modifier.fillMaxWidth().height(44.dp)) { Text("Tạo danh sách từ văn bản", fontWeight = FontWeight.Bold) }
                        }
                    }
                }
            }
            if (session.isActive) {
                item(key = "table_header") {
                    Row(Modifier.fillMaxWidth().padding(bottom = 2.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                        Text("Ngày: ${session.sessionDateLabel}", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFF1B5E20))
                        TextButton(onClick = { vm.archiveNow(); noticeMsg = "Đã lưu lịch sử ngày ${session.sessionDateLabel}!" }, contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp)) { Text("Lưu lịch sử ngay", fontSize = 12.sp) }
                    }
                    noticeMsg?.let { Text(it, color = Color(0xFF1565C0), fontWeight = FontWeight.SemiBold, fontSize = 12.sp, modifier = Modifier.padding(bottom = 4.dp)) }
                    OutlinedTextField(value = excelQuery, onValueChange = { excelQuery = it }, singleLine = true, placeholder = { Text("Tìm kiểu Excel: gõ vài số đầu/giữa/đuôi...", fontSize = 12.5.sp) }, leadingIcon = { Icon(Icons.Default.Search, null, Modifier.size(18.dp)) }, trailingIcon = { if (excelQuery.isNotEmpty()) IconButton(onClick = { excelQuery = "" }) { Icon(Icons.Default.Clear, "Xóa tìm") } }, modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp))
                    OutlinedButton(onClick = { showExportDialog = true }, modifier = Modifier.fillMaxWidth().height(38.dp)) { Icon(Icons.Default.Share, null, Modifier.size(16.dp)); Spacer(Modifier.width(6.dp)); Text("Xuất Ảnh (3 chế độ) / Văn bản gọn", fontSize = 12.5.sp) }
                    Spacer(Modifier.height(6.dp))
                    Row(Modifier.fillMaxWidth().background(Color(0xFF1B5E20)).border(1.dp, Color(0xFF424242)).padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("✓", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp, modifier = Modifier.width(38.dp).padding(horizontal = 12.dp))
                        Text("STT", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 12.sp, modifier = Modifier.width(32.dp))
                        Text("Mã hàng", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 12.sp, modifier = Modifier.weight(1f))
                        Text("Trạng thái", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 12.sp, modifier = Modifier.width(92.dp).padding(end = 6.dp))
                    }
                }
                itemsIndexed(visibleItems, key = { _, it -> it.code }) { idx, item ->
                    val rowBg = if (item.found) Color(0xFF212121) else if (idx % 2 == 0) Color.White else Color(0xFFF5F5F5)
                    val txtColor = if (item.found) Color.White else Color.Black
                    val doneTime = if (item.found && item.foundAtMs > 0L) ROW_TIME_FMT.format(Date(item.foundAtMs)) else ""
                    val hasPhoto = item.photoUris.isNotEmpty()
                    Column(Modifier.fillMaxWidth().background(rowBg).border(0.5.dp, Color(0xFF9E9E9E))) {
                        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.width(38.dp), contentAlignment = Alignment.Center) { Checkbox(checked = item.found, onCheckedChange = { checked -> editingNoteCode = null; vm.toggleChecked(item.code); if (checked) promptMatCode = item.code }, modifier = Modifier.size(32.dp)) }
                            Text("${idx + 1}", color = txtColor, fontSize = 12.sp, modifier = Modifier.width(32.dp))
                            val catEntry = remember(item.code, catVer) { MasterCatalog.find(ctx, item.code) }
                            Column(Modifier.weight(1f).padding(end = 4.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(item.code, color = txtColor, fontWeight = FontWeight.Bold, fontSize = 14.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, textDecoration = if (item.found) TextDecoration.LineThrough else TextDecoration.None, modifier = Modifier.weight(1f, fill = false).clickable { confirmEditCode = item.code })
                                    if (catEntry != null) {
                                        val isDa = catEntry.status == "DONG_AN"
                                        val is32 = catEntry.status == "HANG_32"
                                        Surface(
                                            onClick = { showCatalogMgr = true },
                                            shape = RoundedCornerShape(4.dp),
                                            color = when { isDa -> Color(0xFFD32F2F); is32 -> Color(0xFF2E7D32); else -> Color(0xFFEF6C00) }
                                        ) {
                                            Text(
                                                when { isDa -> "⚠ ĐA"; is32 -> "32"; else -> "?" },
                                                color = Color.White,
                                                fontSize = 9.5.sp,
                                                fontWeight = FontWeight.ExtraBold,
                                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                                            )
                                        }
                                    }
                                }
                                matMap[item.code.trim().uppercase()]?.let { mi -> val h = listOfNotNull(mi.description.ifBlank { null }, if (mi.photoCount > 1) "[${mi.photoCount} ảnh]" else if (mi.hasAnyPhoto()) "[Ảnh]" else null).joinToString(" "); if (h.isNotEmpty()) Text("ℹ $h", color = Color(0xFF1565C0), fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.clickable { promptMatCode = item.code }) }
                            }
                            Column(Modifier.width(92.dp).padding(end = 6.dp)) {
                                Text(if (item.found) "ĐÃ CÓ" else "Chưa thấy", color = if (item.found) Color(0xFF69F0AE) else Color(0xFFD32F2F), fontWeight = FontWeight.Bold, fontSize = 11.5.sp)
                                if (doneTime.isNotEmpty()) Text(doneTime, color = Color(0xFFB9F6CA), fontSize = 10.sp)
                            }
                        }
                        Row(Modifier.fillMaxWidth().padding(start = 38.dp), verticalAlignment = Alignment.CenterVertically) {
                            FastExcelCell("Ghi chú:", item.note, "Thêm ghi chú...", txtColor, editingNoteCode == item.code, { editingNoteCode = item.code }, { editingNoteCode = null }, { vm.updateNote(item.code, it) }, Modifier.weight(1f))
                            Row(Modifier.height(30.dp).border(0.5.dp, Color(0xFFBDBDBD)).clickable { photoDialogCode = item.code }.padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(if (hasPhoto) Icons.Default.Image else Icons.Default.AddAPhoto, null, tint = if (hasPhoto) Color(0xFF00C853) else txtColor.copy(alpha = 0.6f), modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(3.dp))
                                Text(if (hasPhoto) "Xem ảnh" else "Ảnh", color = if (hasPhoto) Color(0xFF00C853) else txtColor.copy(alpha = 0.7f), fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                            }
                            Box(Modifier.width(34.dp).height(30.dp).border(0.5.dp, Color(0xFFBDBDBD)).clickable { deletingCode = item.code }, contentAlignment = Alignment.Center) { Icon(Icons.Default.DeleteOutline, "Xóa", tint = Color(0xFFEF5350), modifier = Modifier.size(16.dp)) }
                        }
                    }
                }
            }
        }
        }
    }

    if (batchPhotoUris.isNotEmpty()) {
        BatchPhotoSplitDialog(activePendingCodes = session.items.filter { !it.found }.map { it.code.trim().uppercase() }.toSet(), 
            photoUris = batchPhotoUris,
            onAddItem = { c, n, u -> vm.addManualItem(ctx, c, n, u, activeZone?.recordId.orEmpty(), activeZone?.name.orEmpty()); showInputBox = false; noticeMsg = "Đã lưu $c!" },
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
        val path = session.items.firstOrNull { it.code == code }?.photoUris?.lastOrNull()
        SinglePhotoViewerDialog(code, path, { launchCamera(code) }, { pickOne.launch("image/*") }, { vm.clearPhoto(code) }, { photoDialogCode = null })
    }
    confirmEditCode?.let { target ->
        AlertDialog(onDismissRequest = { confirmEditCode = null }, title = { Text("Sửa mã hàng?") }, text = { Text("Bạn có chắc muốn sửa mã [$target] không?") }, confirmButton = { Button(onClick = { editingCodeTarget = target; editingCodeText = target; confirmEditCode = null }) { Text("Sửa") } }, dismissButton = { TextButton(onClick = { confirmEditCode = null }) { Text("Hủy") } })
    }
    editingCodeTarget?.let { target ->
        AlertDialog(onDismissRequest = { editingCodeTarget = null }, title = { Text("Chỉnh sửa mã hàng", fontSize = 16.sp, fontWeight = FontWeight.Bold) }, text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { OutlinedTextField(value = editingCodeText, onValueChange = { editingCodeText = it }, label = { Text("Mã hàng mới") }, singleLine = true, modifier = Modifier.fillMaxWidth()); CatalogStatusBanner(rawCode = editingCodeText, onOpenCatalog = { showCatalogMgr = true }); if (editingCodeText.contains("To") || editingCodeText.contains("TO") || editingCodeText.contains("to")) { OutlinedButton(onClick = { editingCodeText = editingCodeText.replace("To", "T0").replace("TO", "T0").replace("to", "T0") }, modifier = Modifier.fillMaxWidth()) { Text("Sửa nhanh To/TO → T0", fontSize = 12.sp) } } } }, confirmButton = { Button(onClick = { vm.renameCode(target, editingCodeText, activeZone?.recordId.orEmpty(), activeZone?.name.orEmpty()) { noticeMsg = it }; editingCodeTarget = null }, enabled = editingCodeText.trim().isNotEmpty()) { Text("Lưu") } }, dismissButton = { TextButton(onClick = { editingCodeTarget = null }) { Text("Hủy") } })
    }
    deletingCode?.let { target ->
        AlertDialog(onDismissRequest = { deletingCode = null }, title = { Text("Xóa mã khỏi list?") }, text = { Text("Xóa mã \"$target\"?") }, confirmButton = { Button(onClick = { vm.removeCode(target); deletingCode = null }, colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)) { Text("Xóa") } }, dismissButton = { TextButton(onClick = { deletingCode = null }) { Text("Hủy") } })
    }
    if (showBackup) { AppBackupDialog(onDismiss = { showBackup = false }) }
    if (showCatalogMgr) { CatalogManagerDialog(onDismiss = { showCatalogMgr = false }) }
    if (showMatLib) { MaterialInfoLibraryDialog(onChanged = { matVer++ }, onDismiss = { showMatLib = false }) }
    promptMatCode?.let { mc -> EditMaterialInfoDialog(initialCode = mc, lockCode = true, dismissLabel = "Bỏ qua", onSaved = { matVer++; noticeMsg = "Đã lưu thông tin liệu [$mc]"; promptMatCode = null }, onDismiss = { promptMatCode = null }) }
    if (showShip32) { Ship32MainDialog(onDismiss = { showShip32 = false }) }
    if (showContainerSign) { ContainerSignDialog(onDismiss = { showContainerSign = false }) }
    if (showExcelLookup) { ExcelLookupDialog(onAddCode = { c, n -> vm.addManualItem(ctx, c, n, null, activeZone?.recordId.orEmpty(), activeZone?.name.orEmpty()); showInputBox = false }, onDismiss = { showExcelLookup = false }) }
    if (showHistory) {
        DailyHistoryDialog(history, { showHistory = false }, { ExcelTableImageExporter.exportHistoryAndShare(ctx, it) }, { vm.copyUnfoundFromHistory(it, activeZone?.recordId.orEmpty(), activeZone?.name.orEmpty()); showHistory = false; showInputBox = false; noticeMsg = "Đã chép mã chưa xong từ ${it.dateLabel}!" }, vm::deleteHistory)
    }
    if (showMovies) { OfflineMovieDialog(onDismiss = { showMovies = false }) }
    if (showGrabTikTok) { GrabTikTokDialog(onDismiss = { showGrabTikTok = false }) }
    if (showPlanner) { CleanTaskPlannerDialog(onDismiss = { showPlanner = false }) }
    if (showDiscipline) { DailyDisciplineDialog(onDismiss = { showDiscipline = false }) }
    if (showExpense) { PersonalExpenseDialog(onDismiss = { showExpense = false }) }
    if (showPersonalBackup) { PersonalBackupDialog(onOpenLegacyWarehouseBackup = { showBackup = true }, onDismiss = { showPersonalBackup = false }) }
    if (showReminders) { DisciplineRemindersDialog(onDismiss = { showReminders = false }) }
    if (showDiary) { DailyDiaryDialog(onDismiss = { showDiary = false }) }
    if (showSalary) { SalaryMainDialog(onDismiss = { showSalary = false }) }
    if (showFeatureSettings) { AppFeatureSettingsDialog(onDismiss = { showFeatureSettings = false }) }
    }
}

@Composable
private fun SinglePhotoViewerDialog(code: String, path: String?, onCamera: () -> Unit, onGallery: () -> Unit, onDelete: () -> Unit, onDismiss: () -> Unit) {
    var zoom by remember { mutableFloatStateOf(1f) }
    var pan by remember { mutableStateOf(Offset.Zero) }
    var boxSize by remember { mutableStateOf(IntSize.Zero) }
    val bmp = remember(path) { path?.let { BitmapFactory.decodeFile(it)?.asImageBitmap() } }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = Color.Black) {
            Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
                Row(Modifier.fillMaxWidth().background(Color(0xFF1B5E20)).padding(8.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    Text("Ảnh mã: $code", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    IconButton(onClick = { if (zoom < 2f) zoom = 2.5f else { zoom = 1f; pan = Offset.Zero } }) { Icon(Icons.Default.ZoomIn, "Phóng", tint = Color.White) }
                    IconButton(onClick = onDismiss) { Icon(Icons.Default.Close, "Đóng", tint = Color.White) }
                }
                Box(Modifier.fillMaxWidth().weight(1f).clipToBounds().onSizeChanged { boxSize = it }.pointerInput(Unit) {
                    detectTransformGestures { _, panChange, zoomChange, _ ->
                        val nz = (zoom * zoomChange).coerceIn(1f, 5f)
                        val mx = (nz - 1f) * boxSize.width * 0.6f; val my = (nz - 1f) * boxSize.height * 0.6f
                        zoom = nz; pan = if (nz <= 1f) Offset.Zero else Offset((pan.x + panChange.x).coerceIn(-mx, mx), (pan.y + panChange.y).coerceIn(-my, my))
                    }
                }, contentAlignment = Alignment.Center) {
                    if (bmp != null) Image(bitmap = bmp, contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize().graphicsLayer(scaleX = zoom, scaleY = zoom, translationX = pan.x, translationY = pan.y))
                    else Text("Chưa có ảnh cho mã này", color = Color.LightGray)
                }
                Row(Modifier.fillMaxWidth().background(Color(0xFF1E1E1E)).padding(10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = onCamera, modifier = Modifier.weight(1f)) { Icon(Icons.Default.CameraAlt, null, Modifier.size(16.dp)); Spacer(Modifier.width(4.dp)); Text("Chụp", fontSize = 12.sp) }
                    OutlinedButton(onClick = onGallery, modifier = Modifier.weight(1f)) { Icon(Icons.Default.PhotoLibrary, null, Modifier.size(16.dp)); Spacer(Modifier.width(4.dp)); Text("Thư viện", fontSize = 12.sp, color = Color.White) }
                    if (path != null) IconButton(onClick = onDelete) { Icon(Icons.Default.Delete, "Xóa ảnh", tint = Color(0xFFEF5350)) }
                }
            }
        }
    }
}

@Composable
private fun DailyHistoryDialog(history: List<DailyHistoryEntry>, onDismiss: () -> Unit, onShareEntry: (DailyHistoryEntry) -> Unit, onCopyUnfound: (DailyHistoryEntry) -> Unit, onDelete: (String) -> Unit) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
                Row(Modifier.fillMaxWidth().padding(8.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) { IconButton(onClick = onDismiss) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Đóng") }; Text("Lịch Sử Theo Ngày", fontWeight = FontWeight.Bold, fontSize = 17.sp); Spacer(Modifier.width(48.dp)) }
                if (history.isEmpty()) Box(Modifier.fillMaxSize(), Alignment.Center) { Text("Chưa có lịch sử ngày cũ.", color = MaterialTheme.colorScheme.onSurfaceVariant) }
                else LazyColumn(Modifier.fillMaxSize().padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(history, key = { it.id }) { entry ->
                        Card(shape = RoundedCornerShape(10.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) { Text("Ngày ${entry.dateLabel} (${entry.foundCount}/${entry.totalCount})", fontWeight = FontWeight.Bold, color = Color(0xFF1B5E20)); IconButton(onClick = { onDelete(entry.id) }, modifier = Modifier.size(28.dp)) { Icon(Icons.Default.Delete, "Xóa", tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(18.dp)) } }
                                entry.items.forEachIndexed { i, it -> Text("${i + 1}. ${it.code} — ${if (it.found) "✓ Đã có" else "✗ Chưa thấy"}", fontSize = 12.sp, color = if (it.found) Color(0xFF2E7D32) else Color(0xFFC62828)) }
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) { OutlinedButton(onClick = { onShareEntry(entry) }, modifier = Modifier.weight(1f)) { Text("Gửi ảnh", fontSize = 12.sp) }; if (entry.foundCount < entry.totalCount) Button(onClick = { onCopyUnfound(entry) }, modifier = Modifier.weight(1f)) { Text("Làm tiếp mã thiếu", fontSize = 12.sp) } }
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
