package com.smartwarehouse.scanner.ui.search

import android.Manifest
import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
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
import androidx.compose.ui.platform.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.*
import com.smartwarehouse.scanner.search.*
import kotlinx.coroutines.*
import java.io.File
import kotlin.math.*

private fun loadMatBmp(path: String?, maxDim: Int): ImageBitmap? {
    if (path.isNullOrBlank() || !File(path).exists()) return null
    return runCatching {
        val bd = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bd)
        var s = 1; while (max(bd.outWidth, bd.outHeight) / s > maxDim) s *= 2
        BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = s })?.asImageBitmap()
    }.getOrNull()
}

@Composable
fun MaterialInfoLibraryDialog(onChanged: () -> Unit, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    var items by remember { mutableStateOf(MaterialInfoStore.loadAll(ctx)) }
    var query by remember { mutableStateOf("") }
    var editing by remember { mutableStateOf<Pair<MaterialInfoItem?, Boolean>?>(null) }
    var deleting by remember { mutableStateOf<MaterialInfoItem?>(null) }
    var viewingItem by remember { mutableStateOf<MaterialInfoItem?>(null) }
    var showTgConfig by remember { mutableStateOf(false) }
    var showFullBackup by remember { mutableStateOf(false) }
    var photoVer by remember { mutableIntStateOf(0) }
    var storageTick by remember { mutableIntStateOf(0) }
    var localMsg by remember { mutableStateOf<String?>(null) }
    val syncState by TelegramSyncManager.state.collectAsState()

    LaunchedEffect(syncState.version) {
        if (syncState.version > 0) {
            items = MaterialInfoStore.loadAll(ctx); storageTick++; photoVer++; localMsg = null; onChanged()
        }
    }

    val (storeCount, storeBytes) = remember(items, storageTick) { MaterialInfoStore.storageSummary(ctx) }
    val cacheBytes = remember(storageTick) { TelegramImageHelper.calcDirBytes(TelegramImageHelper.zoomCacheDir(ctx)) }
    val pendingCount = remember(items) { items.sumOf { it.pendingPhotoCount() } }
    val syncedTotal = remember(items) { items.sumOf { it.syncedPhotoCount() } }
    val filtered = remember(items, query) { items.filter { it.matchesQuery(query) } }
    val statusText = localMsg ?: syncState.status

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
                Row(Modifier.fillMaxWidth().background(Color(0xFF1B5E20)).padding(horizontal = 10.dp, vertical = 6.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Thư Viện Thông Tin Liệu", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                        Text("${items.size} mã • $syncedTotal ảnh gốc Tele • Máy: ${MaterialInfoStore.formatSize(storeBytes)}", color = Color(0xFFC8E6C9), fontSize = 11.sp)
                    }
                    IconButton(onClick = { showFullBackup = true }, modifier = Modifier.size(34.dp)) { Icon(Icons.Default.Backup, "Backup ZIP", tint = Color.White, modifier = Modifier.size(20.dp)) }
                    IconButton(onClick = { showTgConfig = true }, modifier = Modifier.size(34.dp)) { Icon(Icons.Default.Settings, "Cài đặt", tint = Color.White, modifier = Modifier.size(20.dp)) }
                    Button(onClick = { editing = null to false }, colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF00E676), contentColor = Color.Black), contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp), modifier = Modifier.height(30.dp)) {
                        Icon(Icons.Default.Add, null, Modifier.size(15.dp)); Text("Thêm", fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                    }
                    IconButton(onClick = onDismiss, modifier = Modifier.size(32.dp)) { Icon(Icons.Default.Close, "Đóng", tint = Color.White) }
                }
                Column(Modifier.fillMaxSize().padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Card(shape = RoundedCornerShape(10.dp), colors = CardDefaults.cardColors(containerColor = Color(0xFFE8F5E9)), modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("Ảnh nén máy: $storeCount file (${MaterialInfoStore.formatSize(storeBytes)}) • Cache zoom: ${MaterialInfoStore.formatSize(cacheBytes)}", fontSize = 11.5.sp, color = Color(0xFF1B5E20), fontWeight = FontWeight.Medium)
                            if (!statusText.isNullOrBlank()) Text(statusText, fontSize = 11.sp, color = Color(0xFF0D47A1))
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(
                                    onClick = { localMsg = null; TelegramSyncManager.triggerSync(ctx, force = true) },
                                    enabled = !syncState.isSyncing && pendingCount > 0,
                                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1565C0)),
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                    modifier = Modifier.weight(1f).height(34.dp)
                                ) {
                                    if (syncState.isSyncing) { CircularProgressIndicator(Modifier.size(14.dp), color = Color.White, strokeWidth = 2.dp); Spacer(Modifier.width(6.dp)); Text("Đang đẩy ngầm...", fontSize = 12.sp) }
                                    else { Icon(Icons.Default.CloudUpload, null, Modifier.size(16.dp)); Spacer(Modifier.width(4.dp)); Text(if (pendingCount > 0) "Đẩy Tele ($pendingCount ảnh)" else "Đã đồng bộ hết", fontSize = 12.sp) }
                                }
                                OutlinedButton(
                                    onClick = { TelegramImageHelper.clearZoomCache(ctx); storageTick++; localMsg = "Đã dọn cache zoom." },
                                    enabled = !syncState.isSyncing && cacheBytes > 0L,
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                    modifier = Modifier.height(34.dp)
                                ) { Icon(Icons.Default.DeleteSweep, null, Modifier.size(16.dp)); Spacer(Modifier.width(4.dp)); Text("Xóa cache", fontSize = 12.sp) }
                            }
                        }
                    }
                    OutlinedTextField(
                        value = query, onValueChange = { query = it }, singleLine = true,
                        placeholder = { Text("Tìm đầu/giữa/cuối mã, nhãn ảnh (thùng, tem) hoặc mô tả...", fontSize = 12.5.sp) },
                        leadingIcon = { Icon(Icons.Default.Search, null, Modifier.size(18.dp)) },
                        trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Icons.Default.Clear, "Xóa") } },
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (filtered.isEmpty()) {
                        Box(Modifier.fillMaxSize(), Alignment.Center) {
                            Text(if (items.isEmpty()) "Chưa có thông tin liệu nào.\nBấm \"+ Thêm\" hoặc tick tìm thấy mã để lưu." else "Không tìm thấy mã phù hợp.", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
                        }
                    } else {
                        LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(bottom = 16.dp)) {
                            items(filtered, key = { it.code }) { item ->
                                val firstLocal = item.photos.firstOrNull { it.hasLocalFile() }?.photoPath
                                val thumb = remember(firstLocal, photoVer) { if (firstLocal != null) loadMatBmp(firstLocal, 240) else null }
                                val totalP = item.photoCount
                                Card(shape = RoundedCornerShape(10.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant), modifier = Modifier.fillMaxWidth()) {
                                    Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Box(Modifier.size(66.dp).clip(RoundedCornerShape(6.dp)).background(Color.DarkGray).clickable(enabled = item.hasAnyPhoto()) { viewingItem = item }, contentAlignment = Alignment.Center) {
                                            if (thumb != null) Image(bitmap = thumb, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                                            else Icon(Icons.Default.Inventory2, null, tint = Color.LightGray, modifier = Modifier.size(24.dp))
                                            if (totalP > 1) {
                                                Box(Modifier.align(Alignment.TopStart).background(Color(0xCC1B5E20), RoundedCornerShape(bottomEnd = 6.dp)).padding(horizontal = 4.dp, vertical = 1.dp)) {
                                                    Text("$totalP ảnh", color = Color.White, fontSize = 9.5.sp, fontWeight = FontWeight.Bold)
                                                }
                                            }
                                            if (item.hasAnyPhoto()) {
                                                Box(Modifier.align(Alignment.BottomEnd).background(Color(0xAA000000), RoundedCornerShape(topStart = 4.dp)).padding(2.dp)) {
                                                    Icon(if (item.isSynced()) Icons.Default.CloudDone else Icons.Default.CloudUpload, null, tint = if (item.isSynced()) Color(0xFF69F0AE) else Color(0xFFFFD54F), modifier = Modifier.size(12.dp))
                                                }
                                            }
                                        }
                                        Column(Modifier.weight(1f).clickable { editing = item to true }, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                            Text(item.code, fontWeight = FontWeight.Bold, fontSize = 14.sp, color = Color(0xFF1B5E20))
                                            Text(item.description.ifBlank { "(Chưa có mô tả)" }, fontSize = 12.5.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                            val tag = when {
                                                totalP == 0 -> ""
                                                item.isSynced() -> " • ${item.syncedPhotoCount()}/$totalP ảnh trên Tele"
                                                else -> " • Chờ đẩy ${item.pendingPhotoCount()}/$totalP ảnh"
                                            }
                                            Text(item.dateLabel() + tag, fontSize = 10.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                        IconButton(onClick = { editing = item to true }, modifier = Modifier.size(30.dp)) { Icon(Icons.Default.Edit, "Sửa", modifier = Modifier.size(18.dp)) }
                                        IconButton(onClick = { deleting = item }, modifier = Modifier.size(30.dp)) { Icon(Icons.Default.DeleteOutline, "Xóa", tint = Color(0xFFEF5350), modifier = Modifier.size(18.dp)) }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    if (showFullBackup) AppBackupDialog(onDismiss = { showFullBackup = false })
    editing?.let { (target, locked) ->
        EditMaterialInfoDialog(initialCode = target?.code.orEmpty(), lockCode = locked, existing = target, onSaved = { items = MaterialInfoStore.loadAll(ctx); storageTick++; photoVer++; onChanged(); editing = null }, onDismiss = { editing = null })
    }
    deleting?.let { target ->
        val syncedCnt = target.syncedPhotoCount()
        val note = if (syncedCnt > 0) "Xóa mô tả, ${target.photoCount} ảnh trên máy và thu hồi $syncedCnt ảnh trên kênh Telegram?"
        else "Xóa mô tả và toàn bộ ảnh của mã này khỏi thư viện trên máy?"
        AlertDialog(
            onDismissRequest = { deleting = null }, title = { Text("Xóa thông tin [${target.code}]?") }, text = { Text(note) },
            confirmButton = { Button(onClick = { items = MaterialInfoStore.delete(ctx, target.code); storageTick++; onChanged(); deleting = null }, colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)) { Text("Xóa") } },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Hủy") } }
        )
    }
    if (showTgConfig) {
        var tk by remember { mutableStateOf(TelegramConfig.getBotToken(ctx)) }
        var cid by remember { mutableStateOf(TelegramConfig.getChatId(ctx)) }
        var autoSync by remember { mutableStateOf(TelegramConfig.isAutoSync(ctx)) }
        var wm by remember { mutableStateOf(TelegramConfig.isWatermarkEnabled(ctx)) }
        var askNote by remember { mutableStateOf(TelegramConfig.isAskNoteAfterCapture(ctx)) }
        AlertDialog(
            onDismissRequest = { showTgConfig = false },
            title = { Text("Cài đặt Telegram Chung Toàn App", fontSize = 16.sp, fontWeight = FontWeight.Bold) },
            text = { Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Dùng chung 1 Bot & 1 Nhóm Telegram cho cả Kho, Tìm liệu, Gửi 32, Bấm thẻ chấm công và Backup.", fontSize = 11.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedTextField(value = tk, onValueChange = { tk = it }, label = { Text("Bot Token") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = cid, onValueChange = { cid = it }, label = { Text("Chat ID (-100...)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) { Text("Tự đẩy Telegram ngầm", fontSize = 13.sp); Switch(checked = autoSync, onCheckedChange = { autoSync = it }) }
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) { Text("Đóng dấu ngày giờ & GPS", fontSize = 13.sp); Switch(checked = wm, onCheckedChange = { wm = it }) }
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) { Text("Chỉnh chữ & kéo vị trí", fontSize = 13.sp); Switch(checked = askNote, onCheckedChange = { askNote = it }) }
            } },
            confirmButton = { Button(onClick = {
                TelegramConfig.save(ctx, tk, cid); TelegramConfig.setAutoSync(ctx, autoSync)
                TelegramConfig.setWatermarkEnabled(ctx, wm); TelegramConfig.setAskNoteAfterCapture(ctx, askNote)
                localMsg = "Đã lưu cài đặt Telegram chung toàn app."; showTgConfig = false
                if (autoSync) TelegramSyncManager.triggerSync(ctx)
            }, enabled = tk.isNotBlank() && cid.isNotBlank()) { Text("Lưu") } },
            dismissButton = { TextButton(onClick = { showTgConfig = false }) { Text("Hủy") } }
        )
    }
    viewingItem?.let { target ->
        MaterialPhotoViewerDialog(item = target, version = photoVer, onRotate = { p -> if (Ship32Store.rotateSavedPhoto90(p)) photoVer++ }, onCacheUpdated = { storageTick++ }, onDismiss = { viewingItem = null })
    }
}

@Composable
fun EditMaterialInfoDialog(
    initialCode: String, lockCode: Boolean = false, existing: MaterialInfoItem? = null,
    dismissLabel: String = "Bỏ qua", onSaved: () -> Unit, onDismiss: () -> Unit
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val loaded = remember(initialCode, existing) { existing ?: if (initialCode.isNotBlank()) MaterialInfoStore.getByCode(ctx, initialCode) else null }
    var code by remember(initialCode) { mutableStateOf(loaded?.code ?: initialCode) }
    var desc by remember(loaded) { mutableStateOf(loaded?.description.orEmpty()) }
    val photoList = remember(loaded) { mutableStateListOf<MaterialPhotoEntry>().apply { addAll(loaded?.photos.orEmpty()) } }
    val newTempFiles = remember { mutableListOf<String>() }
    var selectedPhotoIdx by remember { mutableIntStateOf(0) }
    var showCam by remember { mutableStateOf(false) }
    var previewTarget by remember { mutableStateOf<Triple<String, Boolean, Int>?>(null) } // (path, isEditExisting, index)
    var stamping by remember { mutableStateOf(false) }
    var imgVer by remember { mutableIntStateOf(0) }
    var locAction by remember { mutableStateOf<(() -> Unit)?>(null) }

    val locPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        locAction?.invoke(); locAction = null
    }
    fun withLocPerm(forceAsk: Boolean = false, action: () -> Unit) {
        if ((forceAsk || TelegramConfig.isWatermarkEnabled(ctx)) && !PhotoStampHelper.hasLocationPermission(ctx)) {
            locAction = action
            locPerm.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
        } else action()
    }

    fun cleanupUnsavedTemps() {
        newTempFiles.forEach { runCatching { File(it).delete() } }
        newTempFiles.clear()
    }

    fun addOrUpdatePhotoAt(moved: String, lines: List<String>?, xf: Float, yf: Float, addedNote: String, editIdx: Int) {
        val clean = addedNote.trim()
        if (clean.isNotEmpty() && editIdx < 0) {
            desc = if (desc.isBlank()) clean else "$desc\n$clean"
        }
        val autoLabel = clean.ifBlank {
            when (if (editIdx >= 0) editIdx else photoList.size) {
                0 -> "Thùng ngoài"
                1 -> "Tem cuộn"
                2 -> "Tem phụ"
                else -> "Ảnh ${(if (editIdx >= 0) editIdx else photoList.size) + 1}"
            }
        }
        fun commitEntry() {
            if (editIdx in photoList.indices) {
                val old = photoList[editIdx]
                photoList[editIdx] = old.copy(
                    label = if (clean.isNotBlank()) clean else old.label,
                    photoPath = moved,
                    telegramFileId = null,
                    telegramMessageId = null,
                    isThumbnailOnly = false
                )
                selectedPhotoIdx = editIdx
            } else {
                photoList.add(
                    MaterialPhotoEntry(
                        label = autoLabel,
                        photoPath = moved,
                        isThumbnailOnly = false
                    )
                )
                selectedPhotoIdx = photoList.lastIndex
            }
            newTempFiles.add(moved)
            imgVer++
            stamping = false
        }

        if (!lines.isNullOrEmpty()) {
            stamping = true
            scope.launch(Dispatchers.IO) {
                PhotoStampHelper.stampPhoto(moved, lines, xf, yf)
                withContext(Dispatchers.Main) { commitEntry() }
            }
        } else {
            commitEntry()
        }
    }

    fun openStampEditor(idx: Int) {
        if (idx !in photoList.indices) return
        val target = photoList[idx]
        val curPath = target.photoPath ?: return
        stamping = true
        scope.launch(Dispatchers.IO) {
            val src = if (target.isThumbnailOnly && target.isSynced()) {
                MaterialInfoStore.getOriginalPhotoForZoom(ctx, code, target).getOrNull() ?: File(curPath)
            } else File(curPath)
            val dst = if (src.exists() && src.length() > 0L) {
                File(MaterialInfoStore.photoDir(ctx), "mi_edit_${System.currentTimeMillis()}_${(100..999).random()}.jpg").also {
                    src.copyTo(it, overwrite = true)
                    PhotoStampHelper.ensurePortrait(it.absolutePath)
                }.absolutePath
            } else null
            withContext(Dispatchers.Main) {
                stamping = false
                if (dst != null) previewTarget = Triple(dst, true, idx)
            }
        }
    }

    val pickMultiImg = rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris ->
        if (uris.isNotEmpty()) {
            stamping = true
            scope.launch(Dispatchers.IO) {
                val imported = uris.mapNotNull { u ->
                    MaterialInfoStore.importFromUri(ctx, u).getOrNull()?.also { PhotoStampHelper.ensurePortrait(it) }
                }
                withContext(Dispatchers.Main) {
                    stamping = false
                    imported.forEach { path ->
                        val nextIdx = photoList.size
                        val defaultLbl = when (nextIdx) { 0 -> "Thùng ngoài"; 1 -> "Tem cuộn"; else -> "Ảnh ${nextIdx + 1}" }
                        photoList.add(MaterialPhotoEntry(label = defaultLbl, photoPath = path, isThumbnailOnly = false))
                        newTempFiles.add(path)
                    }
                    if (photoList.isNotEmpty()) selectedPhotoIdx = photoList.lastIndex
                    imgVer++
                }
            }
        }
    }

    val safeIdx = selectedPhotoIdx.coerceIn(0, (photoList.size - 1).coerceAtLeast(0))
    val activeEntry = photoList.getOrNull(safeIdx)

    AlertDialog(
        onDismissRequest = { if (!stamping) { cleanupUnsavedTemps(); onDismiss() } },
        title = {
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                Text(if (lockCode) "Đặc điểm thùng & tem" else "Thêm thông tin liệu", fontSize = 16.sp, fontWeight = FontWeight.Bold)
                if (photoList.isNotEmpty()) {
                    Surface(shape = RoundedCornerShape(50), color = Color(0xFFE8F5E9)) {
                        Text("${photoList.size} ảnh", color = Color(0xFF1B5E20), fontSize = 11.5.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp))
                    }
                }
            }
        },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = code, onValueChange = { if (!lockCode) code = it }, readOnly = lockCode, label = { Text("Mã hàng *") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                CatalogStatusBanner(rawCode = code)
                OutlinedTextField(value = desc, onValueChange = { desc = it }, label = { Text("Mô tả đặc điểm / số lượng") }, placeholder = { Text("VD: liệu IC - 5000 thùng to vừa", fontSize = 12.sp) }, minLines = 2, maxLines = 3, modifier = Modifier.fillMaxWidth())

                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(onClick = { withLocPerm { showCam = true } }, enabled = !stamping, modifier = Modifier.weight(1f), contentPadding = PaddingValues(6.dp)) {
                        Icon(Icons.Default.CameraAlt, null, Modifier.size(16.dp)); Spacer(Modifier.width(4.dp)); Text(if (photoList.isEmpty()) "Chụp ảnh" else "Chụp thêm", fontSize = 11.5.sp)
                    }
                    OutlinedButton(onClick = { pickMultiImg.launch("image/*") }, enabled = !stamping, modifier = Modifier.weight(1f), contentPadding = PaddingValues(6.dp)) {
                        Icon(Icons.Default.PhotoLibrary, null, Modifier.size(16.dp)); Spacer(Modifier.width(4.dp)); Text("Chọn nhiều ảnh", fontSize = 11.5.sp)
                    }
                }

                if (stamping) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp); Text("Đang xử lý ảnh...", fontSize = 12.sp)
                }

                if (photoList.isNotEmpty()) {
                    // Dải thumbnail nhiều ảnh của mã liệu
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        photoList.forEachIndexed { idx, entry ->
                            val tBmp = remember(entry.photoPath, imgVer) { loadMatBmp(entry.photoPath, 200) }
                            val selected = idx == safeIdx
                            Box(
                                Modifier.size(64.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .border(if (selected) 2.5.dp else 1.dp, if (selected) Color(0xFF1B5E20) else Color.Gray, RoundedCornerShape(8.dp))
                                    .background(Color.Black)
                                    .clickable { selectedPhotoIdx = idx },
                                contentAlignment = Alignment.Center
                            ) {
                                if (tBmp != null) Image(bitmap = tBmp, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                                Box(Modifier.align(Alignment.TopStart).background(Color(0xAA000000), RoundedCornerShape(bottomEnd = 4.dp)).padding(horizontal = 4.dp)) {
                                    Text("#${idx + 1}", color = Color.White, fontSize = 9.5.sp, fontWeight = FontWeight.Bold)
                                }
                                Box(Modifier.align(Alignment.BottomEnd).background(Color(0xAA000000), RoundedCornerShape(topStart = 4.dp)).padding(2.dp)) {
                                    Icon(if (entry.isSynced()) Icons.Default.CloudDone else Icons.Default.CloudUpload, null, tint = if (entry.isSynced()) Color(0xFF69F0AE) else Color(0xFFFFD54F), modifier = Modifier.size(11.dp))
                                }
                            }
                        }
                    }

                    if (activeEntry != null) {
                        val activeThumb = remember(activeEntry.photoPath, imgVer) { loadMatBmp(activeEntry.photoPath, 480) }
                        Box(Modifier.fillMaxWidth().height(135.dp).clip(RoundedCornerShape(8.dp)).background(Color.Black), contentAlignment = Alignment.Center) {
                            if (activeThumb != null) Image(bitmap = activeThumb, contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
                            Row(Modifier.align(Alignment.TopEnd).padding(4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                if (safeIdx > 0) {
                                    IconButton(onClick = {
                                        val movedItem = photoList.removeAt(safeIdx)
                                        photoList.add(0, movedItem)
                                        selectedPhotoIdx = 0
                                    }, enabled = !stamping, modifier = Modifier.background(Color(0xCC2E7D32), RoundedCornerShape(6.dp)).size(30.dp)) {
                                        Icon(Icons.Default.VerticalAlignTop, "Đặt làm ảnh chính", tint = Color.White, modifier = Modifier.size(17.dp))
                                    }
                                }
                                IconButton(onClick = { withLocPerm(forceAsk = true) { openStampEditor(safeIdx) } }, enabled = !stamping, modifier = Modifier.background(Color(0xCC1565C0), RoundedCornerShape(6.dp)).size(30.dp)) {
                                    Icon(Icons.Default.Edit, "Chèn ngày giờ & ghi chú", tint = Color.White, modifier = Modifier.size(17.dp))
                                }
                                IconButton(onClick = {
                                    val removed = photoList.removeAt(safeIdx)
                                    if (removed.photoPath in newTempFiles) {
                                        removed.photoPath?.let { File(it).delete() }
                                        newTempFiles.remove(removed.photoPath)
                                    }
                                    selectedPhotoIdx = (safeIdx - 1).coerceAtLeast(0)
                                }, enabled = !stamping, modifier = Modifier.background(Color(0x88000000), RoundedCornerShape(6.dp)).size(30.dp)) {
                                    Icon(Icons.Default.Delete, "Xóa tấm này", tint = Color(0xFFFF8A80), modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                        // Nhãn phân biệt từng tấm ảnh (Thùng ngoài, Tem cuộn, Vị trí...)
                        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            listOf("Thùng ngoài", "Tem cuộn", "Tem phụ", "Vị trí kệ").forEach { preset ->
                                FilterChip(
                                    selected = activeEntry.label.equals(preset, ignoreCase = true),
                                    onClick = { photoList[safeIdx] = activeEntry.copy(label = preset) },
                                    label = { Text(preset, fontSize = 10.5.sp) }
                                )
                            }
                        }
                        OutlinedTextField(
                            value = activeEntry.label,
                            onValueChange = { photoList[safeIdx] = activeEntry.copy(label = it) },
                            label = { Text("Nhãn ảnh #${safeIdx + 1}", fontSize = 11.5.sp) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    MaterialInfoStore.upsertWithPhotos(ctx, code, desc, photoList.toList())
                    newTempFiles.clear()
                    TelegramSyncManager.triggerSync(ctx)
                    onSaved()
                },
                enabled = !stamping && code.trim().isNotEmpty() && (desc.trim().isNotEmpty() || photoList.isNotEmpty())
            ) { Text("Lưu thư viện (${photoList.size} ảnh)") }
        },
        dismissButton = {
            TextButton(onClick = { if (!stamping) { cleanupUnsavedTemps(); onDismiss() } }) { Text(dismissLabel) }
        }
    )

    if (showCam) Ship32CameraDialog(title = "Chụp ảnh liệu: ${code.trim()}", singleShot = false, onPhotoCaptured = { raw ->
        scope.launch(Dispatchers.IO) {
            val m = MaterialInfoStore.movePhotoToStore(ctx, raw)
            PhotoStampHelper.ensurePortrait(m)
            val wm = TelegramConfig.isWatermarkEnabled(ctx); val ask = TelegramConfig.isAskNoteAfterCapture(ctx)
            if (wm && ask) {
                withContext(Dispatchers.Main) { showCam = false; previewTarget = Triple(m, false, -1) }
            } else if (wm) {
                val loc = PhotoStampHelper.getLocationLine(ctx)
                val lines = PhotoStampHelper.buildLines(code, loc, desc)
                withContext(Dispatchers.Main) { addOrUpdatePhotoAt(m, lines, 0.03f, 0.78f, "", -1) }
            } else {
                withContext(Dispatchers.Main) { addOrUpdatePhotoAt(m, null, 0f, 0f, "", -1) }
            }
        }
    }, onDismiss = { showCam = false })

    previewTarget?.let { (p, isEdit, editIdx) ->
        PhotoStampPreviewDialog(
            path = p, code = code, initialNote = "",
            skipLabel = if (isEdit) "Hủy" else "Bỏ chữ",
            onConfirm = { lines, xf, yf, note -> previewTarget = null; addOrUpdatePhotoAt(p, lines, xf, yf, note, editIdx) },
            onSkipStamp = { note ->
                previewTarget = null
                if (isEdit) File(p).delete() else addOrUpdatePhotoAt(p, null, 0f, 0f, note, -1)
            }
        )
    }
}

@Composable
fun PhotoStampPreviewDialog(
    path: String, code: String, initialNote: String = "", skipLabel: String = "Bỏ chữ",
    onConfirm: (List<String>, Float, Float, String) -> Unit, onSkipStamp: (String) -> Unit
) {
    val ctx = LocalContext.current
    val density = LocalDensity.current
    val timeMs = remember(path) { System.currentTimeMillis() }
    val bmp = remember(path) { loadMatBmp(path, 1600) }
    var loc by remember(path) { mutableStateOf<String?>(null) }
    var note by remember(path) { mutableStateOf(initialNote) }
    var xFrac by remember(path) { mutableFloatStateOf(0.03f) }
    var yFrac by remember(path) { mutableFloatStateOf(0.75f) }
    var boxSize by remember { mutableStateOf(IntSize.Zero) }
    var ovSize by remember { mutableStateOf(IntSize.Zero) }
    LaunchedEffect(path) { loc = withContext(Dispatchers.IO) { PhotoStampHelper.getLocationLine(ctx) } }
    val lines = remember(code, loc, note, timeMs) { PhotoStampHelper.buildLines(code, loc, note, timeMs) }

    Dialog(
        onDismissRequest = {},
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnBackPress = false, dismissOnClickOutside = false)
    ) {
        Surface(Modifier.fillMaxSize(), color = Color.Black) {
            Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
                Row(Modifier.fillMaxWidth().background(Color(0xFF1B5E20)).padding(horizontal = 12.dp, vertical = 8.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    Text("Kéo khối chữ đến vị trí mong muốn", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    TextButton(onClick = { onSkipStamp(note) }) { Text(skipLabel, color = Color(0xFFFFD54F), fontWeight = FontWeight.Bold) }
                }
                Box(Modifier.fillMaxWidth().weight(1f).onSizeChanged { boxSize = it }, contentAlignment = Alignment.Center) {
                    if (bmp != null) {
                        Image(bitmap = bmp, contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
                        if (boxSize.width > 0 && boxSize.height > 0) {
                            val scale = min(boxSize.width.toFloat() / bmp.width, boxSize.height.toFloat() / bmp.height)
                            val dispW = bmp.width * scale; val dispH = bmp.height * scale
                            val offX = (boxSize.width - dispW) / 2f; val offY = (boxSize.height - dispH) / 2f
                            val maxX = (dispW - ovSize.width).coerceAtLeast(0f)
                            val maxY = (dispH - ovSize.height).coerceAtLeast(0f)
                            val px = offX + (xFrac * dispW).coerceIn(0f, maxX)
                            val py = offY + (yFrac * dispH).coerceIn(0f, maxY)
                            val fontSp = with(density) { (dispW * 0.028f).coerceIn(11f, 28f).toSp() }
                            val maxDp = with(density) { (dispW * 0.90f).toDp() }
                            Box(
                                Modifier.align(Alignment.TopStart)
                                    .offset { IntOffset(px.roundToInt(), py.roundToInt()) }
                                    .widthIn(max = maxDp)
                                    .onSizeChanged { ovSize = it }
                                    .background(Color(0x9B000000), RoundedCornerShape(6.dp))
                                    .border(1.dp, Color(0xAA00E676), RoundedCornerShape(6.dp))
                                    .pointerInput(dispW, dispH, ovSize) {
                                        detectDragGestures { ch, drag ->
                                            ch.consume()
                                            xFrac = ((xFrac * dispW + drag.x).coerceIn(0f, (dispW - ovSize.width).coerceAtLeast(0f))) / dispW
                                            yFrac = ((yFrac * dispH + drag.y).coerceIn(0f, (dispH - ovSize.height).coerceAtLeast(0f))) / dispH
                                        }
                                    }
                                    .padding(horizontal = 8.dp, vertical = 5.dp)
                            ) {
                                Text(lines.joinToString("\n"), color = Color.White, fontSize = fontSp, fontWeight = FontWeight.Bold, lineHeight = fontSp * 1.28f)
                            }
                        }
                    }
                }
                Column(Modifier.fillMaxWidth().background(Color(0xFF1E1E1E)).padding(horizontal = 8.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        listOf("Tờ BOM", "Văn kiện - VPP", "Hàng tạp 32").forEach { tag ->
                            AssistChip(
                                onClick = { note = if (note.isBlank()) tag else if (!note.contains(tag)) "${note.trim()} • $tag" else note },
                                label = { Text(tag, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold) }
                            )
                        }
                        (1..9).forEach { num ->
                            val token = "#$num"
                            AssistChip(
                                onClick = { note = if (note.isBlank()) "Tờ $token" else "${note.trim()} $token" },
                                label = { Text(token, color = Color(0xFF69F0AE), fontSize = 11.5.sp, fontWeight = FontWeight.Bold) }
                            )
                        }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = note, onValueChange = { note = it },
                            placeholder = { Text("Nốt trực tiếp lên ảnh (số 1..9, tờ BOM, VPP)...", fontSize = 12.sp, color = Color.LightGray) },
                            colors = OutlinedTextFieldDefaults.colors(focusedTextColor = Color.White, unfocusedTextColor = Color.White),
                            maxLines = 2, modifier = Modifier.weight(1f)
                        )
                        Button(onClick = { onConfirm(lines, xFrac, yFrac, note) }, colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF00E676), contentColor = Color.Black)) {
                            Text("Lưu", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MaterialPhotoViewerDialog(item: MaterialInfoItem, version: Int, onRotate: (String) -> Unit, onCacheUpdated: () -> Unit, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val validPhotos = remember(item) { item.photos.filter { it.hasAnyPhoto() } }
    if (validPhotos.isEmpty()) { LaunchedEffect(Unit) { onDismiss() }; return }
    var photoIdx by remember { mutableIntStateOf(0) }
    val curPhoto = validPhotos[photoIdx.coerceIn(0, validPhotos.lastIndex)]
    var zoom by remember(curPhoto.id) { mutableFloatStateOf(1f) }
    var pan by remember(curPhoto.id) { mutableStateOf(Offset.Zero) }
    var boxSize by remember { mutableStateOf(IntSize.Zero) }
    var displayPath by remember(curPhoto.id, curPhoto.photoPath) { mutableStateOf(curPhoto.photoPath) }
    var loading by remember(curPhoto.id) { mutableStateOf(false) }
    var err by remember(curPhoto.id) { mutableStateOf<String?>(null) }

    LaunchedEffect(curPhoto.id, curPhoto.photoPath, curPhoto.telegramFileId) {
        if (curPhoto.isThumbnailOnly && curPhoto.isSynced()) {
            loading = true; err = null
            val res = withContext(Dispatchers.IO) { MaterialInfoStore.getOriginalPhotoForZoom(ctx, item.code, curPhoto) }
            loading = false
            res.onSuccess { displayPath = it.absolutePath; onCacheUpdated() }.onFailure { err = it.message ?: "Lỗi tải" }
        }
    }

    val bmp = remember(displayPath, version) { loadMatBmp(displayPath, 2560) }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = Color.Black) {
            Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
                Row(Modifier.fillMaxWidth().background(Color(0xFF1B5E20)).padding(6.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    Column(Modifier.padding(start = 6.dp).weight(1f)) {
                        Text("${item.code} • Ảnh ${photoIdx + 1}/${validPhotos.size} (${curPhoto.label.ifBlank { "Ảnh" }})", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(if (loading) "Đang kéo ảnh gốc từ Telegram..." else if (err != null) "Bản xem trước ($err)" else "Bản gốc nét cao", color = Color(0xFFC8E6C9), fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    IconButton(onClick = { displayPath?.let { p -> zoom = 1f; pan = Offset.Zero; onRotate(p) } }) { Icon(Icons.Default.RotateRight, "Xoay", tint = Color.White) }
                    IconButton(onClick = onDismiss) { Icon(Icons.Default.Close, "Đóng", tint = Color.White) }
                }
                Box(Modifier.fillMaxWidth().weight(1f).clipToBounds().onSizeChanged { boxSize = it }.pointerInput(curPhoto.id) {
                    detectTransformGestures { _, pc, zc, _ ->
                        val nz = (zoom * zc).coerceIn(1f, 5f); val mx = (nz - 1f) * boxSize.width * 0.6f; val my = (nz - 1f) * boxSize.height * 0.6f
                        zoom = nz; pan = if (nz <= 1f) Offset.Zero else Offset((pan.x + pc.x).coerceIn(-mx, mx), (pan.y + pc.y).coerceIn(-my, my))
                    }
                }, contentAlignment = Alignment.Center) {
                    if (bmp != null) Image(bitmap = bmp, contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize().graphicsLayer(scaleX = zoom, scaleY = zoom, translationX = pan.x, translationY = pan.y))
                    if (loading) CircularProgressIndicator(color = Color(0xFF00E676))
                }
                if (validPhotos.size > 1) {
                    Row(Modifier.fillMaxWidth().background(Color(0xFF1E1E1E)).padding(horizontal = 12.dp, vertical = 8.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                        OutlinedButton(onClick = { if (photoIdx > 0) photoIdx-- }, enabled = photoIdx > 0) {
                            Icon(Icons.Default.ChevronLeft, null); Text("Ảnh trước", color = Color.White)
                        }
                        Text("${photoIdx + 1} / ${validPhotos.size}", color = Color.White, fontWeight = FontWeight.Bold)
                        OutlinedButton(onClick = { if (photoIdx < validPhotos.lastIndex) photoIdx++ }, enabled = photoIdx < validPhotos.lastIndex) {
                            Text("Ảnh sau", color = Color.White); Icon(Icons.Default.ChevronRight, null)
                        }
                    }
                }
            }
        }
    }
}
