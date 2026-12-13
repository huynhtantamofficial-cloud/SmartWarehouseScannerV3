package com.smartwarehouse.scanner.ui.search

import android.Manifest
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
    val pendingCount = remember(items) { items.count { it.needsSync() } }
    val filtered = remember(items, query) { items.filter { it.matchesQuery(query) } }
    val statusText = localMsg ?: syncState.status

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
                Row(Modifier.fillMaxWidth().background(Color(0xFF1B5E20)).padding(horizontal = 10.dp, vertical = 6.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Thư Viện Thông Tin Liệu", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.5.sp)
                        Text("Đã lưu: ${items.size} mã • ${TelegramImageHelper.formatBytes(storeBytes)}", color = Color(0xFFC8E6C9), fontSize = 11.5.sp)
                    }
                    IconButton(onClick = { showTgConfig = true }, modifier = Modifier.size(34.dp)) { Icon(Icons.Default.Settings, "Cài đặt", tint = Color.White, modifier = Modifier.size(20.dp)) }
                    Button(onClick = { editing = null to false }, colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF00E676), contentColor = Color.Black), contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp), modifier = Modifier.height(32.dp)) {
                        Icon(Icons.Default.Add, null, Modifier.size(16.dp)); Text("Thêm", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                    IconButton(onClick = onDismiss, modifier = Modifier.size(34.dp)) { Icon(Icons.Default.Close, "Đóng", tint = Color.White) }
                }
                Column(Modifier.fillMaxSize().padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Card(shape = RoundedCornerShape(10.dp), colors = CardDefaults.cardColors(containerColor = Color(0xFFE8F5E9)), modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("Ảnh máy: $storeCount file (${TelegramImageHelper.formatBytes(storeBytes)}) • Cache: ${TelegramImageHelper.formatBytes(cacheBytes)}", fontSize = 11.5.sp, color = Color(0xFF1B5E20), fontWeight = FontWeight.Medium)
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
                                    else { Icon(Icons.Default.CloudUpload, null, Modifier.size(16.dp)); Spacer(Modifier.width(4.dp)); Text(if (pendingCount > 0) "Đẩy Tele ($pendingCount)" else "Đã đồng bộ hết", fontSize = 12.sp) }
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
                        placeholder = { Text("Tìm đầu/giữa/cuối mã hoặc mô tả (ic, thùng nhỏ...)...", fontSize = 12.5.sp) },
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
                                val hasPhoto = !item.photoPath.isNullOrBlank() && File(item.photoPath).exists()
                                val thumb = remember(item.photoPath, photoVer) { if (hasPhoto) loadMatBmp(item.photoPath, 240) else null }
                                Card(shape = RoundedCornerShape(10.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant), modifier = Modifier.fillMaxWidth()) {
                                    Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Box(Modifier.size(62.dp).clip(RoundedCornerShape(6.dp)).background(Color.DarkGray).clickable(enabled = hasPhoto || item.isSynced()) { viewingItem = item }, contentAlignment = Alignment.Center) {
                                            if (thumb != null) Image(bitmap = thumb, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                                            else Icon(Icons.Default.Inventory2, null, tint = Color.LightGray, modifier = Modifier.size(24.dp))
                                            if (item.isSynced() || item.needsSync()) {
                                                Box(Modifier.align(Alignment.BottomEnd).background(Color(0xAA000000), RoundedCornerShape(topStart = 4.dp)).padding(2.dp)) {
                                                    Icon(if (item.isSynced()) Icons.Default.CloudDone else Icons.Default.CloudUpload, null, tint = if (item.isSynced()) Color(0xFF69F0AE) else Color(0xFFFFD54F), modifier = Modifier.size(12.dp))
                                                }
                                            }
                                        }
                                        Column(Modifier.weight(1f).clickable { editing = item to true }, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                            Text(item.code, fontWeight = FontWeight.Bold, fontSize = 14.sp, color = Color(0xFF1B5E20))
                                            Text(item.description.ifBlank { "(Chưa có mô tả)" }, fontSize = 12.5.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
                                            val tag = if (item.isSynced()) " • Đã lên Tele" else if (item.needsSync()) " • Chờ đồng bộ" else ""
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
    editing?.let { (target, locked) ->
        EditMaterialInfoDialog(initialCode = target?.code.orEmpty(), lockCode = locked, existing = target, onSaved = { items = MaterialInfoStore.loadAll(ctx); storageTick++; onChanged(); editing = null }, onDismiss = { editing = null })
    }
    deleting?.let { target ->
        AlertDialog(
            onDismissRequest = { deleting = null }, title = { Text("Xóa thông tin [${target.code}]?") },
            text = { Text("Xóa mô tả và ảnh thùng hàng của mã này khỏi thư viện trên máy?") },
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
            onDismissRequest = { showTgConfig = false }, title = { Text("Cài đặt Telegram & Ảnh", fontSize = 16.sp, fontWeight = FontWeight.Bold) },
            text = { Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = tk, onValueChange = { tk = it }, label = { Text("Bot Token") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = cid, onValueChange = { cid = it }, label = { Text("Chat ID (-100...)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) { Text("Tự đẩy Telegram ngầm", fontSize = 13.sp); Switch(checked = autoSync, onCheckedChange = { autoSync = it }) }
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) { Text("Đóng dấu ngày giờ & GPS", fontSize = 13.sp); Switch(checked = wm, onCheckedChange = { wm = it }) }
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) { Text("Hỏi ghi chú sau khi chụp", fontSize = 13.sp); Switch(checked = askNote, onCheckedChange = { askNote = it }) }
            } },
            confirmButton = { Button(onClick = {
                TelegramConfig.save(ctx, tk, cid); TelegramConfig.setAutoSync(ctx, autoSync)
                TelegramConfig.setWatermarkEnabled(ctx, wm); TelegramConfig.setAskNoteAfterCapture(ctx, askNote)
                localMsg = "Đã lưu cài đặt."; showTgConfig = false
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
    var photoPath by remember(loaded) { mutableStateOf(loaded?.photoPath) }
    var tempCaptured by remember { mutableStateOf<String?>(null) }
    var showCam by remember { mutableStateOf(false) }
    var pendingStampPath by remember { mutableStateOf<String?>(null) }
    var extraNote by remember { mutableStateOf("") }
    var stamping by remember { mutableStateOf(false) }
    var imgVer by remember { mutableIntStateOf(0) }

    val locPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { showCam = true }
    fun finishCaptured(moved: String, noteToAdd: String) {
        val clean = noteToAdd.trim()
        if (clean.isNotEmpty()) desc = if (desc.isBlank()) clean else "$desc\n$clean"
        if (TelegramConfig.isWatermarkEnabled(ctx)) {
            stamping = true
            scope.launch(Dispatchers.IO) {
                PhotoStampHelper.stampPhoto(ctx, moved, code, clean.ifEmpty { desc })
                withContext(Dispatchers.Main) {
                    tempCaptured?.let { File(it).delete() }
                    tempCaptured = moved; photoPath = moved; imgVer++; stamping = false
                }
            }
        } else {
            tempCaptured?.let { File(it).delete() }
            tempCaptured = moved; photoPath = moved; imgVer++
        }
    }

    val pickImg = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) scope.launch(Dispatchers.IO) {
            val res = MaterialInfoStore.importFromUri(ctx, uri).getOrNull()
            withContext(Dispatchers.Main) { if (res != null) { tempCaptured?.let { File(it).delete() }; tempCaptured = res; photoPath = res; imgVer++ } }
        }
    }
    val thumb = remember(photoPath, imgVer) { loadMatBmp(photoPath, 480) }
    AlertDialog(
        onDismissRequest = { if (!stamping) { tempCaptured?.let { File(it).delete() }; onDismiss() } },
        title = { Text(if (lockCode) "Đặc điểm thùng hàng" else "Thêm thông tin liệu", fontSize = 16.sp, fontWeight = FontWeight.Bold) },
        text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(value = code, onValueChange = { if (!lockCode) code = it }, readOnly = lockCode, label = { Text("Mã hàng *") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(value = desc, onValueChange = { desc = it }, label = { Text("Mô tả thùng / số lượng") }, placeholder = { Text("VD: liệu IC - 5000 thùng to vừa", fontSize = 12.sp) }, minLines = 2, maxLines = 4, modifier = Modifier.fillMaxWidth())
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedButton(onClick = {
                    if (TelegramConfig.isWatermarkEnabled(ctx) && !PhotoStampHelper.hasLocationPermission(ctx)) {
                        locPerm.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
                    } else showCam = true
                }, modifier = Modifier.weight(1f), contentPadding = PaddingValues(6.dp)) { Icon(Icons.Default.CameraAlt, null, Modifier.size(16.dp)); Spacer(Modifier.width(4.dp)); Text("Chụp thùng", fontSize = 11.5.sp) }
                OutlinedButton(onClick = { pickImg.launch("image/*") }, modifier = Modifier.weight(1f), contentPadding = PaddingValues(6.dp)) { Icon(Icons.Default.PhotoLibrary, null, Modifier.size(16.dp)); Spacer(Modifier.width(4.dp)); Text("Thư viện", fontSize = 11.5.sp) }
            }
            if (stamping) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp); Text("Đang đóng dấu ngày giờ & GPS...", fontSize = 12.sp)
            }
            if (thumb != null) Box(Modifier.fillMaxWidth().height(130.dp).clip(RoundedCornerShape(8.dp)).background(Color.Black), contentAlignment = Alignment.Center) {
                Image(bitmap = thumb, contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
                IconButton(onClick = { tempCaptured?.let { File(it).delete() }; tempCaptured = null; photoPath = null }, modifier = Modifier.align(Alignment.TopEnd).background(Color(0x88000000), RoundedCornerShape(6.dp)).size(30.dp)) {
                    Icon(Icons.Default.Delete, "Xóa ảnh", tint = Color(0xFFFF8A80), modifier = Modifier.size(18.dp))
                }
            }
        } },
        confirmButton = { Button(onClick = {
            MaterialInfoStore.upsert(ctx, MaterialInfoItem(code = code, description = desc, photoPath = photoPath))
            TelegramSyncManager.triggerSync(ctx)
            onSaved()
        }, enabled = !stamping && code.trim().isNotEmpty() && (desc.trim().isNotEmpty() || !photoPath.isNullOrBlank())) { Text("Lưu thư viện") } },
        dismissButton = { TextButton(onClick = { if (!stamping) { tempCaptured?.let { File(it).delete() }; onDismiss() } }) { Text(dismissLabel) } }
    )
    if (showCam) Ship32CameraDialog(title = "Chụp thùng: ${code.trim()}", singleShot = true, onPhotoCaptured = { raw ->
        val m = MaterialInfoStore.movePhotoToStore(ctx, raw); showCam = false
        if (TelegramConfig.isAskNoteAfterCapture(ctx)) { extraNote = ""; pendingStampPath = m } else finishCaptured(m, "")
    }, onDismiss = { showCam = false })
    pendingStampPath?.let { p ->
        AlertDialog(
            onDismissRequest = { pendingStampPath = null; finishCaptured(p, "") },
            title = { Text("Bạn muốn điền gì thêm không?", fontSize = 15.5.sp, fontWeight = FontWeight.Bold) },
            text = { OutlinedTextField(value = extraNote, onValueChange = { extraNote = it }, placeholder = { Text("VD: kệ B2, thùng hơi móp, 5000 pcs...", fontSize = 12.sp) }, minLines = 2, maxLines = 4, modifier = Modifier.fillMaxWidth()) },
            confirmButton = { Button(onClick = { pendingStampPath = null; finishCaptured(p, extraNote) }) { Text("Ghi vào ảnh & mô tả") } },
            dismissButton = { TextButton(onClick = { pendingStampPath = null; finishCaptured(p, "") }) { Text("Bỏ qua") } }
        )
    }
}

@Composable
private fun MaterialPhotoViewerDialog(item: MaterialInfoItem, version: Int, onRotate: (String) -> Unit, onCacheUpdated: () -> Unit, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    var zoom by remember { mutableFloatStateOf(1f) }
    var pan by remember { mutableStateOf(Offset.Zero) }
    var boxSize by remember { mutableStateOf(IntSize.Zero) }
    var displayPath by remember(item.code, item.photoPath) { mutableStateOf(item.photoPath) }
    var loading by remember(item.code) { mutableStateOf(false) }
    var err by remember(item.code) { mutableStateOf<String?>(null) }
    LaunchedEffect(item.code, item.photoPath, item.telegramFileId) {
        if (item.isThumbnailOnly && item.isSynced()) {
            loading = true; err = null
            val res = withContext(Dispatchers.IO) { MaterialInfoStore.getOriginalPhotoForZoom(ctx, item) }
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
                        Text("Ảnh: ${item.code}", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(if (loading) "Đang tải bản gốc..." else if (err != null) "Bản nhỏ ($err)" else "Bản gốc nét cao", color = Color(0xFFC8E6C9), fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    IconButton(onClick = { displayPath?.let { p -> zoom = 1f; pan = Offset.Zero; onRotate(p) } }) { Icon(Icons.Default.RotateRight, "Xoay", tint = Color.White) }
                    IconButton(onClick = onDismiss) { Icon(Icons.Default.Close, "Đóng", tint = Color.White) }
                }
                Box(Modifier.fillMaxWidth().weight(1f).clipToBounds().onSizeChanged { boxSize = it }.pointerInput(Unit) {
                    detectTransformGestures { _, pc, zc, _ ->
                        val nz = (zoom * zc).coerceIn(1f, 5f); val mx = (nz - 1f) * boxSize.width * 0.6f; val my = (nz - 1f) * boxSize.height * 0.6f
                        zoom = nz; pan = if (nz <= 1f) Offset.Zero else Offset((pan.x + pc.x).coerceIn(-mx, mx), (pan.y + pc.y).coerceIn(-my, my))
                    }
                }, contentAlignment = Alignment.Center) {
                    if (bmp != null) Image(bitmap = bmp, contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize().graphicsLayer(scaleX = zoom, scaleY = zoom, translationX = pan.x, translationY = pan.y))
                    if (loading) CircularProgressIndicator(color = Color(0xFF00E676))
                }
            }
        }
    }
}
