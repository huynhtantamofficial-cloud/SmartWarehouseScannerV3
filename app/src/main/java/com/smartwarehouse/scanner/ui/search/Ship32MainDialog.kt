package com.smartwarehouse.scanner.ui.search

import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.pointer.pointerInput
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
    var showExport by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf<String?>(null) }

    val todayKey = remember { ship32Fmt(System.currentTimeMillis(), "yyyy-MM-dd") }
    val todaySent = pallets.count { it.dateKey == todayKey && it.status == PalletStatus.SENT }
    val todayDraft = pallets.count { it.dateKey == todayKey && it.status == PalletStatus.DRAFT }
    val filtered = remember(pallets, query) { pallets.filter { it.matchesQuery(query) } }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
                Row(Modifier.fillMaxWidth().background(Color(0xFF1B5E20)).padding(horizontal = 10.dp, vertical = 6.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    Text("Gửi Liệu 32 (VSIP 2)", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.5.sp, modifier = Modifier.weight(1f))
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
                                        Text("Tem/mã: ${p.items.size} (${p.allItemPhotoPaths().size} ảnh)  •  Ảnh pallet: ${p.validPalletPhotos().size}", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
    if (showStorage) {
        Ship32StorageDialog(onChanged = { pallets = Ship32Store.loadAll(ctx); notice = it }, onDismiss = { showStorage = false })
    }
    if (showExport) {
        Ship32ExportDialog(
            todayCount = pallets.count { it.dateKey == todayKey },
            filteredCount = filtered.size,
            totalCount = pallets.size,
            onExport = { list, tag ->
                showExport = false
                Ship32ExcelExporter.exportAndShare(ctx, list, tag).onSuccess { notice = "Đã lưu & mở gửi: $it" }.onFailure { notice = "Lỗi: ${it.message}" }
            },
            todayList = pallets.filter { it.dateKey == todayKey },
            filteredList = filtered,
            allList = pallets,
            onDismiss = { showExport = false }
        )
    }
}

@Composable
private fun PalletDetailDialog(pallet: Ship32Pallet, onUpdate: (Ship32Pallet) -> Unit, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var camMode by remember { mutableStateOf<String?>(null) } // "TEM" | "PALLET"
    var editingItem by remember { mutableStateOf<Ship32Item?>(null) }
    var isNewManual by remember { mutableStateOf(false) }
    var viewingPhoto by remember { mutableStateOf<Pair<String, Boolean>?>(null) } // path to isPalletPhoto
    var photoVer by remember { mutableIntStateOf(0) }
    var msg by remember { mutableStateOf<String?>(null) }

    val pickTemGallery = rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris ->
        if (uris.isNotEmpty()) {
            scope.launch(Dispatchers.IO) {
                val added = uris.mapNotNull { u -> Ship32Store.saveOriginalUri(ctx, u).getOrNull()?.let { Ship32Item(photoPath = it) } }
                withContext(Dispatchers.Main) {
                    if (added.isNotEmpty()) { onUpdate(pallet.copy(items = pallet.items + added)); msg = "Đã thêm ${added.size} ảnh gốc" }
                }
            }
        }
    }

    val itemPhotos = pallet.allItemPhotoPaths()
    val palletPhotos = pallet.validPalletPhotos()
    val allPhotos = itemPhotos + palletPhotos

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
                    }) { Text(if (pallet.status == PalletStatus.SENT) "Mở lại" else "Đánh dấu gửi", color = Color.Yellow, fontSize = 11.5.sp, fontWeight = FontWeight.Bold) }
                    IconButton(onClick = onDismiss, modifier = Modifier.size(32.dp)) { Icon(Icons.Default.Close, "Đóng", tint = Color.White) }
                }
                LazyColumn(Modifier.fillMaxSize().padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(bottom = 20.dp)) {
                    item {
                        msg?.let { Text(it, color = Color(0xFF1565C0), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(bottom = 4.dp)) }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Button(onClick = { camMode = "TEM" }, modifier = Modifier.weight(1.3f), contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp)) {
                                Icon(Icons.Default.CameraAlt, null, Modifier.size(16.dp)); Spacer(Modifier.width(4.dp)); Text("Chụp tem", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                            OutlinedButton(onClick = { pickTemGallery.launch("image/*") }, modifier = Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 6.dp, vertical = 8.dp)) { Text("+ Thư viện", fontSize = 11.5.sp) }
                            OutlinedButton(onClick = { isNewManual = true; editingItem = Ship32Item() }, modifier = Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 6.dp, vertical = 8.dp)) { Text("+ Mã tay", fontSize = 11.5.sp) }
                        }
                        Spacer(Modifier.height(6.dp))
                        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Button(
                                onClick = { Ship32ShareHelper.sharePhotos(ctx, allPhotos).onSuccess { msg = "Đang gửi $it ảnh" }.onFailure { msg = it.message } },
                                enabled = allPhotos.isNotEmpty(),
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0068FF), contentColor = Color.White),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp), modifier = Modifier.height(34.dp)
                            ) { Icon(Icons.Default.Share, null, Modifier.size(15.dp)); Spacer(Modifier.width(4.dp)); Text("Gửi tất cả (${allPhotos.size})", fontSize = 11.5.sp) }
                            OutlinedButton(
                                onClick = { Ship32ShareHelper.sharePhotos(ctx, itemPhotos).onSuccess { msg = "Đang gửi $it ảnh tem" }.onFailure { msg = it.message } },
                                enabled = itemPhotos.isNotEmpty(),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp), modifier = Modifier.height(34.dp)
                            ) { Text("Gửi ảnh tem (${itemPhotos.size})", fontSize = 11.5.sp) }
                            OutlinedButton(
                                onClick = { Ship32ShareHelper.sharePhotos(ctx, palletPhotos).onSuccess { msg = "Đang gửi $it ảnh pallet" }.onFailure { msg = it.message } },
                                enabled = palletPhotos.isNotEmpty(),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp), modifier = Modifier.height(34.dp)
                            ) { Text("Gửi ảnh pallet (${palletPhotos.size})", fontSize = 11.5.sp) }
                        }
                        HorizontalDivider(Modifier.padding(vertical = 8.dp))
                        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                            Text("Ảnh nguyên Pallet (${palletPhotos.size})", fontWeight = FontWeight.Bold, fontSize = 13.5.sp)
                            Button(
                                onClick = { camMode = "PALLET" },
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFE65100), contentColor = Color.White),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp), modifier = Modifier.height(34.dp)
                            ) { Icon(Icons.Default.LocalShipping, null, Modifier.size(15.dp)); Spacer(Modifier.width(4.dp)); Text(if (pallet.status == PalletStatus.SENT) "✓ Đã chốt (+Ảnh)" else "Chụp & Chốt gửi", fontSize = 11.5.sp) }
                        }
                        if (palletPhotos.isNotEmpty()) {
                            Spacer(Modifier.height(6.dp))
                            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                palletPhotos.forEach { path ->
                                    val thumb = remember(path, photoVer) { loadScaledBmp(path, 320) }
                                    Box(Modifier.size(92.dp).clip(RoundedCornerShape(8.dp)).background(Color.Black).clickable { viewingPhoto = path to true }, contentAlignment = Alignment.Center) {
                                        if (thumb != null) Image(bitmap = thumb, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                                    }
                                }
                            }
                        }
                        HorizontalDivider(Modifier.padding(vertical = 8.dp))
                        Text("Danh sách tem / mã hàng (${pallet.items.size})", fontWeight = FontWeight.Bold, fontSize = 13.5.sp)
                    }
                    itemsIndexed(pallet.items, key = { _, it -> it.id }) { idx, it ->
                        val hasFile = !it.photoPath.isNullOrBlank() && File(it.photoPath).exists()
                        val thumb = remember(it.photoPath, photoVer) { if (hasFile) loadScaledBmp(it.photoPath, 240) else null }
                        Card(shape = RoundedCornerShape(8.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant), modifier = Modifier.fillMaxWidth()) {
                            Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Box(Modifier.size(60.dp).clip(RoundedCornerShape(6.dp)).background(Color.DarkGray).clickable(enabled = hasFile) { it.photoPath?.let { p -> viewingPhoto = p to false } }, contentAlignment = Alignment.Center) {
                                    if (thumb != null) Image(bitmap = thumb, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                                    else Icon(Icons.Default.ImageNotSupported, null, tint = Color.LightGray, modifier = Modifier.size(22.dp))
                                }
                                Column(Modifier.weight(1f).clickable { isNewManual = false; editingItem = it }, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text("${idx + 1}. " + it.code.ifBlank { "(Chạm để ghi mã hàng)" }, fontWeight = FontWeight.Bold, fontSize = 13.5.sp, color = if (it.code.isBlank()) Color(0xFFE65100) else MaterialTheme.colorScheme.onSurface)
                                    val sub = buildList {
                                        add(it.packType.label)
                                        if (it.boxNo.isNotBlank()) add("Thùng: ${it.boxNo}")
                                        if (it.qty.isNotBlank()) add("SL: ${it.qty}")
                                    }.joinToString(" • ")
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
    }

    camMode?.let { mode ->
        val isPallet = mode == "PALLET"
        Ship32CameraDialog(
            title = if (isPallet) "Chụp nguyên Pallet #${pallet.palletNumber}" else "Chụp tem • Pallet #${pallet.palletNumber}",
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
    viewingPhoto?.let { (path, isPallet) ->
        Ship32PhotoViewerDialog(
            path = path, version = photoVer,
            onRotate = { if (Ship32Store.rotateSavedPhoto90(path)) photoVer++ },
            onShare = { Ship32ShareHelper.sharePhotos(ctx, listOf(path)) },
            onDelete = {
                File(path).delete()
                val updated = if (isPallet) pallet.copy(palletPhotoPaths = pallet.palletPhotoPaths.filterNot { it == path })
                else pallet.copy(items = pallet.items.map { if (it.photoPath == path) it.copy(photoPath = null) else it })
                onUpdate(updated); viewingPhoto = null
            },
            onDismiss = { viewingPhoto = null }
        )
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
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PackType.entries.forEach { t -> FilterChip(selected = packType == t, onClick = { packType = t }, label = { Text(t.label, fontSize = 12.sp) }) }
                }
                OutlinedTextField(value = code, onValueChange = { code = it }, label = { Text("Mã hàng") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                if (packType == PackType.LOOSE) {
                    OutlinedTextField(value = boxNo, onValueChange = { boxNo = it }, label = { Text("Số thùng ghi bên ngoài") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                }
                OutlinedTextField(value = qty, onValueChange = { qty = it }, label = { Text("Số lượng") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = note, onValueChange = { note = it }, label = { Text("Ghi chú") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = { Button(onClick = { onSave(item.copy(code = code.trim(), packType = packType, boxNo = boxNo.trim(), qty = qty.trim(), note = note.trim())) }) { Text("Lưu") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Hủy") } }
    )
}

@Composable
private fun Ship32PhotoViewerDialog(path: String, version: Int, onRotate: () -> Unit, onShare: () -> Unit, onDelete: () -> Unit, onDismiss: () -> Unit) {
    var zoom by remember { mutableFloatStateOf(1f) }
    var pan by remember { mutableStateOf(Offset.Zero) }
    var boxSize by remember { mutableStateOf(IntSize.Zero) }
    val bmp = remember(path, version) { loadScaledBmp(path, 2560) }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = Color.Black) {
            Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
                Row(Modifier.fillMaxWidth().background(Color(0xFF1B5E20)).padding(6.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    Text("Ảnh gốc", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp, modifier = Modifier.padding(start = 6.dp).weight(1f))
                    IconButton(onClick = { zoom = 1f; pan = Offset.Zero; onRotate() }) { Icon(Icons.Default.RotateRight, "Xoay 90°", tint = Color.White) }
                    IconButton(onClick = onShare) { Icon(Icons.Default.Share, "Chia sẻ", tint = Color.White) }
                    IconButton(onClick = onDelete) { Icon(Icons.Default.Delete, "Xóa", tint = Color(0xFFFF8A80)) }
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
                }
            }
        }
    }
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
