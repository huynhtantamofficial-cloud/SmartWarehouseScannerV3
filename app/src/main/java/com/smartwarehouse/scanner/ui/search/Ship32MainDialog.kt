package com.smartwarehouse.scanner.ui.search

import android.net.Uri
import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.pager.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.layout.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.*
import com.smartwarehouse.scanner.search.*
import kotlinx.coroutines.*
import java.io.File
import kotlin.math.max

private fun loadScaledBmp(path: String?, maxDim: Int): ImageBitmap? {
    if (path.isNullOrBlank() || !File(path).exists()) return null
    return runCatching {
        val bd = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bd)
        var s = 1; while (max(bd.outWidth, bd.outHeight) / s > maxDim) s *= 2
        BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = s })?.asImageBitmap()
    }.getOrNull()
}

@Composable
fun Ship32MainDialog(onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    var pallets by remember { mutableStateOf(Ship32Store.loadAll(ctx)) }
    var query by remember { mutableStateOf("") }
    var openPalletId by remember { mutableStateOf<String?>(null) }
    var deletingPallet by remember { mutableStateOf<Ship32Pallet?>(null) }
    var showStorage by remember { mutableStateOf(false) }
    var showAi by remember { mutableStateOf(AppAiMonitor.hasCrash(ctx)) }
    var showAiAsk by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { AppAiMonitor.logScreen("Gui32_Main") }
    var showExport by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    var showBatchCam by remember { mutableStateOf(false) }
    var batchCaptured by remember { mutableStateOf<List<String>>(emptyList()) }
    var batchOcrPaths by remember { mutableStateOf<List<String>>(emptyList()) }
    var batchPalletId by remember { mutableStateOf<String?>(null) }
    var batchLoading by remember { mutableStateOf(false) }
    val pickBatchOcr = rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris ->
        if (uris.isNotEmpty()) {
            batchLoading = true
            scope.launch(Dispatchers.IO) {
                val saved = uris.mapNotNull { u ->
                    Ship32Store.saveOriginalUri(ctx, u).getOrNull()?.also { PhotoStampHelper.ensurePortrait(it) }
                }
                withContext(Dispatchers.Main) {
                    batchLoading = false
                    if (saved.isNotEmpty()) { batchPalletId = null; batchOcrPaths = saved }
                    else notice = "Không đọc được ảnh đã chọn"
                }
            }
        }
    }

    val todayKey = remember { ship32Fmt(System.currentTimeMillis(), "yyyy-MM-dd") }
    val todaySent = pallets.count { it.dateKey == todayKey && it.status == PalletStatus.SENT }
    val todayDraft = pallets.count { it.dateKey == todayKey && it.status == PalletStatus.DRAFT }
    val filtered = remember(pallets, query) { pallets.filter { it.matchesQuery(query) } }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
                Row(Modifier.fillMaxWidth().background(Color(0xFF1B5E20)).padding(horizontal = 10.dp, vertical = 6.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    Text("Gửi Liệu 32 (VSIP 2)", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.5.sp, modifier = Modifier.weight(1f))
                    val catVer by MasterCatalog.version.collectAsState(); val pCnt = remember(catVer) { MasterCatalog.getPending(ctx).size }; Surface(onClick = { showAiAsk = true }, shape = RoundedCornerShape(50), color = if (pCnt > 0) Color(0xFFFF6F00) else Color(0xFF2E7D32)) { Text(if (pCnt > 0) "32/ĐA ($pCnt)" else "32/ĐA", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)) }
                    IconButton(onClick = { showAi = true }, modifier = Modifier.size(34.dp)) { Icon(Icons.Default.BugReport, "Trợ lý AI", tint = if (AppAiMonitor.hasCrash(ctx)) Color(0xFFFF5252) else Color(0xFF69F0AE)) }
                    IconButton(onClick = { showStorage = true }, modifier = Modifier.size(34.dp)) { Icon(Icons.Default.Storage, "Dọn bộ nhớ", tint = Color.White) }
                    IconButton(onClick = { showExport = true }, modifier = Modifier.size(34.dp)) { Icon(Icons.Default.FileDownload, "Xuất Excel", tint = Color.White) }
                    IconButton(onClick = onDismiss, modifier = Modifier.size(34.dp)) { Icon(Icons.Default.Close, "Đóng", tint = Color.White) }
                }
                Column(Modifier.fillMaxSize().padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Card(shape = RoundedCornerShape(10.dp), colors = CardDefaults.cardColors(containerColor = Color(0xFF1B5E20))) {
                        Row(Modifier.fillMaxWidth().padding(12.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                            Column {
                                Text("Hôm nay đã gửi: $todaySent Pallet", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                                Text("Đang soạn: $todayDraft Pallet • Tổng lịch sử: ${pallets.size}", color = Color(0xFFC8E6C9), fontSize = 11.5.sp)
                            }
                            Button(
                                onClick = { val p = Ship32Store.createNewPallet(ctx); pallets = Ship32Store.loadAll(ctx); openPalletId = p.id },
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF00E676), contentColor = Color.Black),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                            ) { Icon(Icons.Default.Add, null, Modifier.size(16.dp)); Text("Tạo Pallet", fontWeight = FontWeight.Bold, fontSize = 12.sp) }
                        }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { batchCaptured = emptyList(); showBatchCam = true },
                            enabled = !batchLoading,
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF00897B), contentColor = Color.White),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.CameraAlt, null, Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Chụp OCR hàng loạt", fontSize = 11.5.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = { pickBatchOcr.launch("image/*") },
                            enabled = !batchLoading,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            if (batchLoading) CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
                            else Icon(Icons.Default.PhotoLibrary, null, Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(if (batchLoading) "Đang xoay dọc..." else "Nhập ảnh OCR", fontSize = 11.5.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                        }
                    }
                    notice?.let { Text(it, color = Color(0xFF1565C0), fontSize = 12.sp, fontWeight = FontWeight.SemiBold) }
                    OutlinedTextField(
                        value = query, onValueChange = { query = it }, singleLine = true,
                        placeholder = { Text("Tìm đầu/giữa/cuối mã, số thùng, ngày...", fontSize = 12.5.sp) },
                        leadingIcon = { Icon(Icons.Default.Search, null, Modifier.size(18.dp)) },
                        trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Icons.Default.Clear, "Xóa") } },
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (filtered.isEmpty()) {
                        Box(Modifier.fillMaxSize(), Alignment.Center) { Text("Chưa có Pallet nào. Bấm \"+ Tạo Pallet\" để bắt đầu.", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp) }
                    } else {
                        LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(bottom = 16.dp)) {
                            items(filtered, key = { it.id }) { p ->
                                val isSent = p.status == PalletStatus.SENT
                                val codes = p.items.mapNotNull { it.code.ifBlank { null } }.take(4).joinToString(", ")
                                Card(shape = RoundedCornerShape(10.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant), modifier = Modifier.fillMaxWidth().clickable { openPalletId = p.id }) {
                                    Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                                            Text("Pallet #${p.palletNumber} • ${p.dateLabel} (${p.timeLabel()})", fontWeight = FontWeight.Bold, fontSize = 14.sp, modifier = Modifier.weight(1f))
                                            Text(p.status.label, color = if (isSent) Color(0xFF2E7D32) else Color(0xFFE65100), fontWeight = FontWeight.Bold, fontSize = 11.5.sp)
                                            IconButton(onClick = { deletingPallet = p }, modifier = Modifier.size(28.dp)) { Icon(Icons.Default.DeleteOutline, "Xóa", tint = Color(0xFFEF5350), modifier = Modifier.size(18.dp)) }
                                        }
                                        Text("Đợt 1 (tem): ${p.allItemPhotoPaths().size} ảnh  •  Đợt 2 (chốt pallet): ${p.validPalletPhotos().size} ảnh", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        if (codes.isNotEmpty()) Text("Mã: $codes" + if (p.items.size > 4) "…" else "", fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, color = Color(0xFF1565C0), fontWeight = FontWeight.Medium)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    openPalletId?.let { pid ->
        val cur = pallets.firstOrNull { it.id == pid }
        if (cur != null) {
            PalletDetailDialog(cur, onUpdate = { updated -> pallets = Ship32Store.updatePallet(ctx, updated) }, onDismiss = { openPalletId = null })
        }
    }
    deletingPallet?.let { target ->
        AlertDialog(
            onDismissRequest = { deletingPallet = null },
            title = { Text("Xóa Pallet #${target.palletNumber}?") },
            text = { Text("Xóa toàn bộ dữ liệu và ảnh của Pallet ngày ${target.dateLabel}?") },
            confirmButton = { Button(onClick = { pallets = Ship32Store.deletePallet(ctx, target.id); deletingPallet = null }, colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)) { Text("Xóa") } },
            dismissButton = { TextButton(onClick = { deletingPallet = null }) { Text("Hủy") } }
        )
    }
    if (showBatchCam) {
        Ship32CameraDialog(
            title = "Chụp tem hàng loạt (${batchCaptured.size} ảnh)",
            singleShot = false,
            onPhotoCaptured = { raw ->
                scope.launch(Dispatchers.IO) {
                    PhotoStampHelper.ensurePortrait(raw)
                    withContext(Dispatchers.Main) { batchCaptured = batchCaptured + raw }
                }
            },
            onDismiss = {
                showBatchCam = false
                if (batchCaptured.isNotEmpty()) {
                    batchPalletId = null
                    batchOcrPaths = batchCaptured
                    batchCaptured = emptyList()
                }
            }
        )
    }
    if (batchOcrPaths.isNotEmpty()) {
        val targetPallet = remember(batchOcrPaths) {
            val all = Ship32Store.loadAll(ctx)
            val base = batchPalletId?.let { id -> all.firstOrNull { it.id == id } }
                ?: all.firstOrNull { it.dateKey == todayKey && it.status == PalletStatus.DRAFT }
                ?: Ship32Store.createNewPallet(ctx)
            val newPhotoItems = batchOcrPaths.map { path -> Ship32Item(photoPath = path) }
            val updated = base.copy(items = base.items + newPhotoItems)
            Ship32Store.updatePallet(ctx, updated)
            batchPalletId = updated.id
            updated
        }
        val livePallet = pallets.firstOrNull { it.id == targetPallet.id } ?: targetPallet
        Ship32BatchOcrDialog(
            items = livePallet.items,
            initialIndex = 0,
            onUpdateItem = { upd ->
                val latest = Ship32Store.loadAll(ctx).firstOrNull { it.id == livePallet.id } ?: livePallet
                pallets = Ship32Store.updatePallet(ctx, latest.copy(items = latest.items.map { if (it.id == upd.id) upd else it }))
            },
            onAddExtraItem = { extra ->
                val latest = Ship32Store.loadAll(ctx).firstOrNull { it.id == livePallet.id } ?: livePallet
                pallets = Ship32Store.updatePallet(ctx, latest.copy(items = latest.items + extra))
            },
            onPhotoModified = { pallets = Ship32Store.loadAll(ctx) },
            onDismiss = {
                batchOcrPaths = emptyList()
                pallets = Ship32Store.loadAll(ctx)
                batchPalletId?.let { openPalletId = it }
            }
        )
    }
    if (showAiAsk) AiConfirmDialog(onDismiss = { showAiAsk = false })
    if (showAi) AiMonitorDialog(onDismiss = { showAi = false })
    if (showStorage) Ship32StorageDialog(onChanged = { pallets = Ship32Store.loadAll(ctx); notice = it }, onDismiss = { showStorage = false })
    if (showExport) {
        Ship32ExportDialog(
            todayCount = pallets.count { it.dateKey == todayKey }, filteredCount = filtered.size, totalCount = pallets.size,
            onExport = { list, tag -> showExport = false; Ship32ExcelExporter.exportAndShare(ctx, list, tag).onSuccess { notice = "Đã lưu & mở gửi: $it" }.onFailure { notice = "Lỗi: ${it.message}" } },
            todayList = pallets.filter { it.dateKey == todayKey }, filteredList = filtered, allList = pallets, onDismiss = { showExport = false }
        )
    }
}


@Composable
private fun PalletDetailDialog(pallet: Ship32Pallet, onUpdate: (Ship32Pallet) -> Unit, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var activeTab by remember { mutableIntStateOf(0) } // 0 = Xanh (Hàng & Tem), 1 = Đỏ (Ảnh Pallet)
    var camMode by remember { mutableStateOf<String?>(null) }
    var editingItem by remember { mutableStateOf<Ship32Item?>(null) }
    var isNewManual by remember { mutableStateOf(false) }
    var viewerState by remember { mutableStateOf<Pair<Boolean, Int>?>(null) }
    var photoVer by remember { mutableIntStateOf(0) }
    var msg by remember { mutableStateOf<String?>(null) }
    var ocrStartIdx by remember { mutableStateOf<Int?>(null) }
    var stampTarget by remember { mutableStateOf<Pair<String, String>?>(null) }
    fun buildPalletXlsx(): File? {
        val rows = pallet.items.filter { it.code.isNotBlank() || it.qty.isNotBlank() }.map { it.code to it.qty }
        if (rows.isEmpty()) return null
        return Ship32SimpleXlsx.export(ctx, "Gui32_Pallet${pallet.palletNumber}_${pallet.dateKey}.xlsx", rows).getOrNull()
    }

    val pickTemGallery = rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris ->
        if (uris.isNotEmpty()) {
            scope.launch(Dispatchers.IO) {
                val added = uris.mapNotNull { u -> Ship32Store.saveOriginalUri(ctx, u).getOrNull()?.let { Ship32Item(photoPath = it) } }
                withContext(Dispatchers.Main) {
                    if (added.isNotEmpty()) { onUpdate(pallet.copy(items = pallet.items + added)); msg = "Đã thêm ${added.size} ảnh tem" }
                }
            }
        }
    }

    val itemPhotos = pallet.allItemPhotoPaths()
    val palletPhotos = pallet.validPalletPhotos()
    val greenColor = Color(0xFF2E7D32)
    val redColor = Color(0xFFC62828)

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
                Row(Modifier.fillMaxWidth().background(Color(0xFF1B5E20)).padding(horizontal = 10.dp, vertical = 6.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Pallet #${pallet.palletNumber} • ${pallet.dateLabel}", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                        Text("${pallet.status.label} • ${pallet.timeLabel()}", color = Color(0xFFC8E6C9), fontSize = 11.5.sp)
                    }
                    TextButton(onClick = {
                        val next = if (pallet.status == PalletStatus.SENT) PalletStatus.DRAFT else PalletStatus.SENT
                        onUpdate(pallet.copy(status = next, sentAtMs = if (next == PalletStatus.SENT) System.currentTimeMillis() else null))
                    }) { Text(if (pallet.status == PalletStatus.SENT) "Mở lại" else "Chốt tay", color = Color.Yellow, fontSize = 11.5.sp, fontWeight = FontWeight.Bold) }
                    IconButton(onClick = onDismiss, modifier = Modifier.size(32.dp)) { Icon(Icons.Default.Close, "Đóng", tint = Color.White) }
                }
                Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { activeTab = 0 },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (activeTab == 0) greenColor else Color.Transparent,
                            contentColor = if (activeTab == 0) Color.White else greenColor
                        ),
                        border = BorderStroke(1.5.dp, greenColor),
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(vertical = 10.dp, horizontal = 6.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.Collections, null, Modifier.size(17.dp)); Spacer(Modifier.width(5.dp))
                        Text("Hàng & Tem (${itemPhotos.size})", fontWeight = FontWeight.Bold, fontSize = 12.5.sp, maxLines = 1)
                    }
                    Button(
                        onClick = { activeTab = 1 },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (activeTab == 1) redColor else Color.Transparent,
                            contentColor = if (activeTab == 1) Color.White else redColor
                        ),
                        border = BorderStroke(1.5.dp, redColor),
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(vertical = 10.dp, horizontal = 6.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.LocalShipping, null, Modifier.size(17.dp)); Spacer(Modifier.width(5.dp))
                        Text("Ảnh Pallet (${palletPhotos.size})", fontWeight = FontWeight.Bold, fontSize = 12.5.sp, maxLines = 1)
                    }
                }
                msg?.let { Text(it, color = Color(0xFF1565C0), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 10.dp, vertical = 2.dp)) }

                if (activeTab == 0) {
                    Column(Modifier.fillMaxSize().padding(horizontal = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Button(onClick = { camMode = "TEM" }, colors = ButtonDefaults.buttonColors(containerColor = greenColor, contentColor = Color.White), modifier = Modifier.weight(1.3f), contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp)) {
                                Icon(Icons.Default.CameraAlt, null, Modifier.size(16.dp)); Spacer(Modifier.width(4.dp)); Text("Chụp tem", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                            OutlinedButton(onClick = { pickTemGallery.launch("image/*") }, modifier = Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 6.dp, vertical = 10.dp)) { Text("+ Thư viện", fontSize = 11.5.sp) }
                            OutlinedButton(onClick = { isNewManual = true; editingItem = Ship32Item() }, modifier = Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 6.dp, vertical = 10.dp)) { Text("+ Mã tay", fontSize = 11.5.sp) }
                        }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Button(
                            onClick = { if (pallet.items.all { it.isDone() }) msg = "Đã nhập xong tất cả mục!" else ocrStartIdx = 0 },
                            enabled = pallet.items.isNotEmpty(),
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF00897B), contentColor = Color.White),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                            modifier = Modifier.weight(1.3f).height(38.dp)
                        ) { Icon(Icons.Default.DocumentScanner, null, Modifier.size(16.dp)); Spacer(Modifier.width(4.dp)); Text(pallet.items.count { !it.isDone() }.let { r -> if (r > 0) "OCR ($r chưa xong)" else "OCR: Xong ✓" }, fontWeight = FontWeight.Bold, fontSize = 12.sp) }
                        OutlinedButton(
                            onClick = {
                                val f = buildPalletXlsx()
                                if (f == null) msg = "Chưa có mã hàng / SL để xuất Excel"
                                else Ship32ShareHelper.shareSingleFile(ctx, f).onSuccess { msg = "Đang gửi file Excel" }.onFailure { msg = it.message }
                            },
                            enabled = pallet.items.isNotEmpty(),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                            modifier = Modifier.weight(0.9f).height(38.dp)
                        ) { Icon(Icons.Default.Description, null, Modifier.size(16.dp)); Spacer(Modifier.width(4.dp)); Text("Gửi Excel", fontWeight = FontWeight.Bold, fontSize = 12.sp) }
                    }
                    Button(
                        onClick = {
                            Ship32ShareHelper.sharePhotos(ctx, itemPhotos)
                                .onSuccess { msg = "Đang gửi $it ảnh (album Zalo)" }
                                .onFailure { msg = it.message }
                        },
                        enabled = itemPhotos.isNotEmpty(),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0068FF), contentColor = Color.White),
                        modifier = Modifier.fillMaxWidth().height(40.dp)
                    ) { Icon(Icons.Default.Share, null, Modifier.size(16.dp)); Spacer(Modifier.width(6.dp)); Text("Chỉ gửi ảnh Zalo (${itemPhotos.size})", fontWeight = FontWeight.Bold, fontSize = 12.5.sp) }
                        if (pallet.items.isEmpty()) {
                            Box(Modifier.fillMaxSize(), Alignment.Center) { Text("Chưa có ảnh hàng hóa / tem nào.", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        } else {
                            LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(bottom = 20.dp)) {
                                itemsIndexed(pallet.items, key = { _, it -> it.id }) { idx, it ->
                                    val pIdx = it.photoPath?.let { p -> itemPhotos.indexOf(p) } ?: -1
                                    val thumb = remember(it.photoPath, photoVer) { if (pIdx >= 0) loadScaledBmp(it.photoPath, 240) else null }
                                    Card(shape = RoundedCornerShape(8.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant), modifier = Modifier.fillMaxWidth()) {
                                        Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            Box(Modifier.size(62.dp).clip(RoundedCornerShape(6.dp)).background(Color.DarkGray).clickable(enabled = pIdx >= 0) { viewerState = false to pIdx }, contentAlignment = Alignment.Center) {
                                                if (thumb != null) Image(bitmap = thumb, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                                                else Icon(Icons.Default.ImageNotSupported, null, tint = Color.LightGray, modifier = Modifier.size(22.dp))
                                            if (pIdx >= 0 && !it.photoPath.isNullOrBlank()) {
                                                Box(Modifier.align(Alignment.TopEnd).background(Color(0xCC1565C0), RoundedCornerShape(bottomStart = 6.dp)).clickable {
                                                    val lbl = if (it.qty.isNotBlank()) "${it.code.trim()} • SL: ${it.qty.trim()}" else it.code.trim()
                                                    stampTarget = it.photoPath to lbl
                                                }.padding(3.dp)) { Icon(Icons.Default.Edit, "Chèn chữ", tint = Color.White, modifier = Modifier.size(13.dp)) }
                                            }
                                            }
                                            Column(Modifier.weight(1f).clickable { isNewManual = false; editingItem = it }, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                                val catMatch = if (it.code.isNotBlank()) MasterCatalog.find(ctx, it.code) else null
                                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                                    Text("${idx + 1}. " + it.code.ifBlank { if (it.isPhotoOnlySkipped()) "(Đã bỏ qua nhập • Chỉ lưu ảnh)" else "(Chạm để ghi mã hàng)" }, fontWeight = FontWeight.Bold, fontSize = 13.5.sp, color = when { it.code.isNotBlank() -> MaterialTheme.colorScheme.onSurface; it.isPhotoOnlySkipped() -> Color(0xFF546E7A); else -> Color(0xFFE65100) }, modifier = Modifier.weight(1f, fill = false))
                                                    if (catMatch?.status == "DONG_AN") {
                                                        Surface(shape = RoundedCornerShape(4.dp), color = Color(0xFFD32F2F)) {
                                                            Text("⚠ ĐỒNG AN", color = Color.White, fontSize = 9.5.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp))
                                                        }
                                                    }
                                                }
                                                val sub = buildList { add(it.packType.label); if (it.boxNo.isNotBlank()) add("Thùng: ${it.boxNo}"); if (it.qty.isNotBlank()) add("SL: ${it.qty}") else if (it.packType.isCustomDoc) add("Không cần SL") }.joinToString(" • ")
                                                Text(sub, fontSize = 11.5.sp, color = Color(0xFF1B5E20), fontWeight = FontWeight.Medium)
                                                if (it.note.isNotBlank()) Text(it.note, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            }
                                            IconButton(onClick = { isNewManual = false; editingItem = it }, modifier = Modifier.size(30.dp)) { Icon(Icons.Default.Edit, "Sửa", modifier = Modifier.size(18.dp)) }
                                            IconButton(onClick = {
                                                it.photoPath?.let { p -> File(p).delete() }
                                                onUpdate(pallet.copy(items = pallet.items.filterNot { x -> x.id == it.id }))
                                            }, modifier = Modifier.size(30.dp)) { Icon(Icons.Default.DeleteOutline, "Xóa", tint = Color(0xFFEF5350), modifier = Modifier.size(18.dp)) }
                                        }
                                    }
                                }
                            }
                        }
                    }
                } else {
                    Column(Modifier.fillMaxSize().padding(horizontal = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { camMode = "PALLET" },
                            colors = ButtonDefaults.buttonColors(containerColor = redColor, contentColor = Color.White),
                            modifier = Modifier.fillMaxWidth().height(46.dp)
                        ) {
                            Icon(Icons.Default.CameraAlt, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
                            Text(if (pallet.status == PalletStatus.SENT) "✓ Đã chốt • Chụp thêm ảnh Pallet" else "Chụp ảnh Pallet & Chốt gửi", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        }
                        Button(
                            onClick = { Ship32ShareHelper.sharePhotos(ctx, palletPhotos).onSuccess { msg = "Đang gửi $it ảnh pallet" }.onFailure { msg = it.message } },
                            enabled = palletPhotos.isNotEmpty(),
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0068FF), contentColor = Color.White),
                            modifier = Modifier.fillMaxWidth().height(40.dp)
                        ) { Icon(Icons.Default.Share, null, Modifier.size(16.dp)); Spacer(Modifier.width(6.dp)); Text("Gửi ảnh Pallet (${palletPhotos.size})", fontWeight = FontWeight.Bold, fontSize = 12.5.sp) }
                        if (palletPhotos.isEmpty()) {
                            Box(Modifier.fillMaxSize(), Alignment.Center) { Text("Chưa có ảnh nguyên Pallet.\nBấm nút đỏ ở trên để chụp và chốt gửi.", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        } else {
                            LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(bottom = 20.dp)) {
                                itemsIndexed(palletPhotos.chunked(2)) { rowIdx, rowPaths ->
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        rowPaths.forEachIndexed { colIdx, path ->
                                            val idx = rowIdx * 2 + colIdx
                                            val thumb = remember(path, photoVer) { loadScaledBmp(path, 540) }
                                            Box(Modifier.weight(1f).aspectRatio(1f).clip(RoundedCornerShape(10.dp)).background(Color.Black).clickable { viewerState = true to idx }, contentAlignment = Alignment.Center) {
                                                if (thumb != null) Image(bitmap = thumb, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                                            IconButton(onClick = { stampTarget = path to "Pallet #${pallet.palletNumber}" }, modifier = Modifier.align(Alignment.TopEnd).padding(4.dp).background(Color(0xCC1565C0), RoundedCornerShape(6.dp)).size(30.dp)) { Icon(Icons.Default.Edit, "Chèn chữ", tint = Color.White, modifier = Modifier.size(17.dp)) }
                                            }
                                        }
                                        if (rowPaths.size == 1) Spacer(Modifier.weight(1f))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    camMode?.let { mode ->
        val isPallet = mode == "PALLET"
        Ship32CameraDialog(
            title = if (isPallet) "Chụp ảnh Pallet #${pallet.palletNumber}" else "Chụp tem • Pallet #${pallet.palletNumber}",
            singleShot = isPallet,
            onPhotoCaptured = { path ->
                val latest = Ship32Store.loadAll(ctx).firstOrNull { it.id == pallet.id } ?: pallet
                val updated = if (isPallet) latest.copy(palletPhotoPaths = latest.palletPhotoPaths + path, status = PalletStatus.SENT, sentAtMs = System.currentTimeMillis())
                else latest.copy(items = latest.items + Ship32Item(photoPath = path))
                onUpdate(updated)
                msg = if (isPallet) "Đã chốt gửi Pallet #${pallet.palletNumber}!" else "Đã thêm ảnh tem"
            },
            onDismiss = { camMode = null }
        )
    }
    editingItem?.let { item ->
        EditShip32ItemDialog(item, onSave = { saved ->
            val newList = if (isNewManual) pallet.items + saved else pallet.items.map { if (it.id == saved.id) saved else it }
            onUpdate(pallet.copy(items = newList)); editingItem = null
        }, onDismiss = { editingItem = null })
    }
    viewerState?.let { (isPalletBatch, startIdx) ->
        val paths = if (isPalletBatch) palletPhotos else itemPhotos
        val label = if (isPalletBatch) "Ảnh Pallet" else "Hàng & Tem"
        Ship32PhotoViewerDialog(
            batchTitle = label, paths = paths, initialIndex = startIdx, version = photoVer,
            onRotate = { p -> if (Ship32Store.rotateSavedPhoto90(p)) photoVer++ },
            onShare = { p -> Ship32ShareHelper.sharePhotos(ctx, listOf(p)) },
            onDelete = { p ->
                File(p).delete()
                val updated = if (isPalletBatch) pallet.copy(palletPhotoPaths = pallet.palletPhotoPaths.filterNot { it == p })
                else pallet.copy(items = pallet.items.map { if (it.photoPath == p) it.copy(photoPath = null) else it })
                onUpdate(updated)
            },
            onDismiss = { viewerState = null }
        )
    }
    ocrStartIdx?.let { start ->
        Ship32BatchOcrDialog(
            items = pallet.items,
            initialIndex = start,
            onUpdateItem = { upd -> onUpdate(pallet.copy(items = pallet.items.map { if (it.id == upd.id) upd else it })) },
            onAddExtraItem = { extra -> onUpdate(pallet.copy(items = pallet.items + extra)) },
            onPhotoModified = { photoVer++ },
            onDismiss = { ocrStartIdx = null }
        )
    }
    stampTarget?.let { (path, label) ->
        PhotoStampPreviewDialog(
            path = path, code = label, initialNote = "", skipLabel = "Hủy",
            onConfirm = { stLines, xf, yf, _ ->
                stampTarget = null
                scope.launch(Dispatchers.IO) {
                    PhotoStampHelper.ensurePortrait(path)
                    PhotoStampHelper.stampPhoto(path, stLines, xf, yf)
                    withContext(Dispatchers.Main) { photoVer++; msg = "Đã chèn thông tin lên ảnh" }
                }
            },
            onSkipStamp = { stampTarget = null }
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Ship32PhotoViewerDialog(
    batchTitle: String, paths: List<String>, initialIndex: Int, version: Int,
    onRotate: (String) -> Unit, onShare: (String) -> Unit, onDelete: (String) -> Unit, onDismiss: () -> Unit
) {
    if (paths.isEmpty()) { LaunchedEffect(Unit) { onDismiss() }; return }
    val scope = rememberCoroutineScope()
    val pagerState = rememberPagerState(initialPage = initialIndex.coerceIn(0, paths.lastIndex), pageCount = { paths.size })
    var isZoomed by remember { mutableStateOf(false) }
    val safeIdx = pagerState.currentPage.coerceIn(0, paths.lastIndex)
    val curPath = paths[safeIdx]

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = Color.Black) {
            Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
                Row(Modifier.fillMaxWidth().background(Color(0xFF1B5E20)).padding(6.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    Text("$batchTitle (${safeIdx + 1}/${paths.size})", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.5.sp, modifier = Modifier.padding(start = 6.dp).weight(1f), maxLines = 1)
                    IconButton(onClick = { onRotate(curPath) }) { Icon(Icons.Default.RotateRight, "Xoay 90°", tint = Color.White) }
                    IconButton(onClick = { onShare(curPath) }) { Icon(Icons.Default.Share, "Chia sẻ", tint = Color.White) }
                    IconButton(onClick = { onDelete(curPath) }) { Icon(Icons.Default.Delete, "Xóa", tint = Color(0xFFFF8A80)) }
                    IconButton(onClick = onDismiss) { Icon(Icons.Default.Close, "Đóng", tint = Color.White) }
                }
                HorizontalPager(state = pagerState, userScrollEnabled = !isZoomed, key = { paths[it] }, modifier = Modifier.fillMaxWidth().weight(1f)) { page ->
                    val p = paths[page]
                    val bmp = remember(p, version) { loadScaledBmp(p, 2560) }
                    var zoom by remember(p) { mutableFloatStateOf(1f) }
                    var pan by remember(p) { mutableStateOf(Offset.Zero) }
                    var boxSize by remember { mutableStateOf(IntSize.Zero) }
                    LaunchedEffect(pagerState.currentPage) { if (pagerState.currentPage != page) { zoom = 1f; pan = Offset.Zero; isZoomed = false } }
                    Box(
                        Modifier.fillMaxSize().clipToBounds().onSizeChanged { boxSize = it }
                            .pointerInput(p) {
                                detectTapGestures(onDoubleTap = {
                                    if (zoom > 1.2f) { zoom = 1f; pan = Offset.Zero; isZoomed = false }
                                    else { zoom = 2.5f; isZoomed = true }
                                })
                            }
                            .pointerInput(p) {
                                awaitEachGesture {
                                    awaitFirstDown(requireUnconsumed = false)
                                    do {
                                        val ev = awaitPointerEvent()
                                        val zc = ev.calculateZoom()
                                        val pc = ev.calculatePan()
                                        val fingers = ev.changes.count { it.pressed }
                                        if (fingers >= 2 || zoom > 1.02f) {
                                            val nz = (zoom * zc).coerceIn(1f, 5f)
                                            val mx = (nz - 1f) * boxSize.width * 0.6f
                                            val my = (nz - 1f) * boxSize.height * 0.6f
                                            zoom = nz
                                            isZoomed = nz > 1.02f
                                            pan = if (!isZoomed) Offset.Zero else Offset((pan.x + pc.x).coerceIn(-mx, mx), (pan.y + pc.y).coerceIn(-my, my))
                                            ev.changes.forEach { if (it.positionChanged()) it.consume() }
                                        }
                                    } while (ev.changes.any { it.pressed })
                                }
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        if (bmp != null) Image(bitmap = bmp, contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize().graphicsLayer(scaleX = zoom, scaleY = zoom, translationX = pan.x, translationY = pan.y))
                    }
                }
                if (paths.size > 1) {
                    Row(Modifier.fillMaxWidth().background(Color(0xFF141414)).padding(horizontal = 12.dp, vertical = 6.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                        TextButton(onClick = { scope.launch { pagerState.animateScrollToPage((safeIdx - 1).coerceAtLeast(0)) } }, enabled = safeIdx > 0) {
                            Icon(Icons.Default.ChevronLeft, null, tint = if (safeIdx > 0) Color.White else Color.Gray)
                            Text("Trước", color = if (safeIdx > 0) Color.White else Color.Gray)
                        }
                        Text("Vuốt để chuyển ảnh • Chạm đúp phóng to", color = Color.LightGray, fontSize = 11.sp)
                        TextButton(onClick = { scope.launch { pagerState.animateScrollToPage((safeIdx + 1).coerceAtMost(paths.lastIndex)) } }, enabled = safeIdx < paths.lastIndex) {
                            Text("Sau", color = if (safeIdx < paths.lastIndex) Color.White else Color.Gray)
                            Icon(Icons.Default.ChevronRight, null, tint = if (safeIdx < paths.lastIndex) Color.White else Color.Gray)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EditShip32ItemDialog(item: Ship32Item, onSave: (Ship32Item) -> Unit, onDismiss: () -> Unit) {
    var code by remember { mutableStateOf(item.code) }
    var packType by remember { mutableStateOf(item.packType) }
    var boxNo by remember { mutableStateOf(item.boxNo) }
    var qty by remember { mutableStateOf(item.qty) }
    var note by remember { mutableStateOf(item.note) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Thông tin tem / liệu", fontSize = 16.sp, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    PackType.entries.forEach { t -> FilterChip(selected = packType == t, onClick = { packType = t }, label = { Text(t.label, fontSize = 11.5.sp) }) }
                }
                OutlinedTextField(value = code, onValueChange = { code = it }, label = { Text("Mã hàng / Tên đơn (Tờ BOM, VPP...)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                if (!packType.isCustomDoc) {
                    CatalogStatusBanner(rawCode = code)
                }
                if (packType == PackType.LOOSE) {
                    OutlinedTextField(value = boxNo, onValueChange = { boxNo = it }, label = { Text("Số thùng ghi bên ngoài") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                }
                OutlinedTextField(value = qty, onValueChange = { qty = it }, label = { Text("Số lượng (có thể để trống)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = note, onValueChange = { note = it }, label = { Text("Ghi chú") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = { Button(onClick = { onSave(item.copy(code = code.trim(), packType = packType, boxNo = boxNo.trim(), qty = qty.trim(), note = note.trim(), completed = code.trim().isNotEmpty() || note.trim().isNotEmpty())) }) { Text("Lưu") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Hủy") } }
    )
}

@Composable
private fun Ship32StorageDialog(onChanged: (String) -> Unit, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    var days by remember { mutableStateOf(Ship32Store.getStorageByDay(ctx)) }
    var confirmDay by remember { mutableStateOf<DayStorageInfo?>(null) }
    val totalMb = String.format(java.util.Locale.US, "%.1f MB", days.sumOf { it.totalBytes } / 1048576.0)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Dọn bộ nhớ ảnh ($totalMb)", fontSize = 16.sp, fontWeight = FontWeight.Bold) },
        text = {
            Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Chỉ xóa ảnh để giải phóng máy. Dữ liệu chữ và lịch sử xuất Excel vẫn giữ vĩnh viễn.", fontSize = 11.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (days.isEmpty()) Text("Không còn ảnh nào đang chiếm bộ nhớ.", fontSize = 13.sp, fontWeight = FontWeight.Medium)
                days.forEach { d ->
                    Row(Modifier.fillMaxWidth().border(0.5.dp, Color.Gray, RoundedCornerShape(6.dp)).padding(8.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                        Column {
                            Text(d.dateLabel, fontWeight = FontWeight.Bold, fontSize = 13.5.sp)
                            Text("${d.photoCount} ảnh • ${d.sizeLabel()}", fontSize = 11.5.sp, color = Color(0xFF1565C0))
                        }
                        OutlinedButton(onClick = { confirmDay = d }, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp), modifier = Modifier.height(32.dp)) {
                            Text("Xóa ảnh", fontSize = 11.5.sp, color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Đóng") } }
    )
    confirmDay?.let { d ->
        AlertDialog(
            onDismissRequest = { confirmDay = null },
            title = { Text("Xóa ${d.photoCount} ảnh ngày ${d.dateLabel}?") },
            text = { Text("Giải phóng ${d.sizeLabel()}. Lịch sử chữ & Excel vẫn được giữ lại.") },
            confirmButton = {
                Button(onClick = {
                    val n = Ship32Store.deletePhotosForDate(ctx, d.dateKey)
                    days = Ship32Store.getStorageByDay(ctx); confirmDay = null
                    onChanged("Đã xóa $n ảnh ngày ${d.dateLabel}")
                }, colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)) { Text("Xóa") }
            },
            dismissButton = { TextButton(onClick = { confirmDay = null }) { Text("Hủy") } }
        )
    }
}

@Composable
private fun Ship32ExportDialog(
    todayCount: Int, filteredCount: Int, totalCount: Int,
    todayList: List<Ship32Pallet>, filteredList: List<Ship32Pallet>, allList: List<Ship32Pallet>,
    onExport: (List<Ship32Pallet>, String) -> Unit, onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Xuất file Excel (.xlsx)", fontSize = 16.sp, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("File tự lưu vào Download/SmartWarehouse32 và mở menu chia sẻ.", fontSize = 11.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Button(onClick = { onExport(todayList, "HomNay") }, enabled = todayCount > 0, modifier = Modifier.fillMaxWidth()) { Text("1. Hôm nay ($todayCount Pallet)") }
                OutlinedButton(onClick = { onExport(filteredList, "DangLoc") }, enabled = filteredCount > 0, modifier = Modifier.fillMaxWidth()) { Text("2. Đang lọc ($filteredCount Pallet)") }
                OutlinedButton(onClick = { onExport(allList, "TatCa") }, enabled = totalCount > 0, modifier = Modifier.fillMaxWidth()) { Text("3. Toàn bộ lịch sử ($totalCount Pallet)") }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Đóng") } }
    )
}