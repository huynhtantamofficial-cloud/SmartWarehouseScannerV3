package com.smartwarehouse.scanner.ui.search

import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.smartwarehouse.scanner.search.*
import kotlinx.coroutines.*
import java.io.File
import kotlin.math.max
import kotlin.math.min

private fun loadDiaryBmp(path: String?, maxDim: Int): ImageBitmap? {
    if (path.isNullOrBlank() || !File(path).exists()) return null
    return runCatching {
        val bd = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bd)
        var s = 1; while (max(bd.outWidth, bd.outHeight) / s > maxDim) s *= 2
        BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = s })?.asImageBitmap()
    }.getOrNull()
}

@Composable
fun DailyDiaryDialog(onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val storeVer by DailyDiaryStore.version.collectAsState()
    var query by remember { mutableStateOf("") }
    var showCaptureFlow by remember { mutableStateOf(false) }
    var editingEntry by remember { mutableStateOf<DiaryEntry?>(null) }
    var deletingEntry by remember { mutableStateOf<DiaryEntry?>(null) }
    var viewerPhoto by remember { mutableStateOf<Pair<String, String>?>(null) }
    var expandedDayKey by remember { mutableStateOf(DailyDiaryStore.formatDayKey(System.currentTimeMillis())) }
    var notice by remember { mutableStateOf<String?>(null) }

    val allEntries = remember(storeVer) { DailyDiaryStore.loadAll(ctx) }
    val filtered = remember(allEntries, query) { allEntries.filter { it.matchesQuery(query) } }
    val dayFolders = remember(filtered) { DailyDiaryStore.groupByDay(filtered) }
    val todayKey = remember { DailyDiaryStore.formatDayKey(System.currentTimeMillis()) }
    val todayFolder = remember(allEntries) { DailyDiaryStore.groupByDay(allEntries).firstOrNull { it.dayKey == todayKey } }
    val todayNet = todayFolder?.totalExpense ?: 0L

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
                // Header
                Row(
                    Modifier.fillMaxWidth().background(Color(0xFF4A148C)).padding(horizontal = 10.dp, vertical = 7.dp),
                    Arrangement.SpaceBetween,
                    Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Nhật Ký Ảnh & Chi Tiêu", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.5.sp)
                        Text("Thư mục: Download/${DailyDiaryStore.PUBLIC_ROOT_FOLDER}/$todayKey", color = Color(0xFFE1BEE7), fontSize = 10.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Button(
                        onClick = { showCaptureFlow = true },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF00E676), contentColor = Color.Black),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 3.dp),
                        modifier = Modifier.height(32.dp)
                    ) {
                        Icon(Icons.Default.CameraAlt, null, Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Chụp & Ghi", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                    IconButton(onClick = onDismiss, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Default.Close, "Đóng", tint = Color.White)
                    }
                }

                Column(Modifier.fillMaxSize().padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    // Thẻ tổng kết hôm nay
                    Card(
                        shape = RoundedCornerShape(10.dp),
                        colors = CardDefaults.cardColors(containerColor = Color(0xFFF3E5F5)),
                        border = BorderStroke(1.dp, Color(0xFF8E24AA)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            Modifier.fillMaxWidth().padding(10.dp),
                            Arrangement.SpaceBetween,
                            Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text("📁 Hôm nay: $todayKey", fontWeight = FontWeight.ExtraBold, fontSize = 14.sp, color = Color(0xFF4A148C))
                                Text(
                                    "Tổng cộng dồn: ${DailyDiaryStore.formatSignedMoneyVnd(todayNet)} • ${todayFolder?.entries?.size ?: 0} mục • ${todayFolder?.totalPhotos ?: 0} ảnh",
                                    fontSize = 11.5.sp,
                                    color = if (todayNet >= 0L) Color(0xFF2E7D32) else Color(0xFFC62828),
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    "Thu/chi ở đây tự cộng gộp sang Kỷ luật & Excel Chi tiêu (tránh ghi trùng 2 nơi).",
                                    fontSize = 10.sp,
                                    color = Color(0xFF6A1B9A)
                                )
                            }
                            FilledTonalButton(
                                onClick = { showCaptureFlow = true },
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                            ) {
                                Text("+ Ghi ngay", fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }

                    notice?.let { Text(it, color = Color(0xFF1565C0), fontSize = 12.sp, fontWeight = FontWeight.SemiBold) }

                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        singleLine = true,
                        placeholder = { Text("Tìm ngày (18thg12nam2026), món ăn, vấn đề, địa chỉ...", fontSize = 12.sp) },
                        leadingIcon = { Icon(Icons.Default.Search, null, Modifier.size(18.dp)) },
                        trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Icons.Default.Clear, "Xóa") } },
                        modifier = Modifier.fillMaxWidth()
                    )

                    if (dayFolders.isEmpty()) {
                        Box(Modifier.fillMaxSize(), Alignment.Center) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Icon(Icons.Default.AutoStories, null, tint = Color.Gray, modifier = Modifier.size(46.dp))
                                Text(
                                    "Chưa có nhật ký nào.\nBấm \"Chụp & Ghi\" để chụp ảnh, lồng ngày tháng + thu/chi cộng dồn rồi lưu vào thư mục ngày.",
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    fontSize = 13.sp
                                )
                                Button(onClick = { showCaptureFlow = true }, colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF4A148C))) {
                                    Icon(Icons.Default.CameraAlt, null, Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Mở luồng chụp & chỉnh sửa", fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    } else {
                        LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(bottom = 20.dp)) {
                            items(dayFolders, key = { it.dayKey }) { folder ->
                                val isExpanded = expandedDayKey == folder.dayKey || query.isNotBlank()
                                Card(
                                    shape = RoundedCornerShape(10.dp),
                                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Row(
                                            Modifier.fillMaxWidth().clickable {
                                                expandedDayKey = if (expandedDayKey == folder.dayKey) "" else folder.dayKey
                                            },
                                            Arrangement.SpaceBetween,
                                            Alignment.CenterVertically
                                        ) {
                                            Column(Modifier.weight(1f)) {
                                                Text("📁 ${folder.dayKey} (${folder.dateLabel})", fontWeight = FontWeight.ExtraBold, fontSize = 14.sp, color = Color(0xFF4A148C))
                                                Text(
                                                    "${folder.entries.size} mục • ${folder.totalPhotos} ảnh • Tổng ngày: ${DailyDiaryStore.formatSignedMoneyVnd(folder.totalExpense)}",
                                                    fontSize = 11.5.sp,
                                                    color = if (folder.totalExpense >= 0L) Color(0xFF2E7D32) else Color(0xFFC62828),
                                                    fontWeight = FontWeight.Bold
                                                )
                                            }
                                            val allDayPhotos = folder.entries.flatMap { it.validPhotos() }
                                            if (allDayPhotos.isNotEmpty()) {
                                                IconButton(onClick = {
                                                    Ship32ShareHelper.sharePhotos(ctx, allDayPhotos, "Chia sẻ ảnh ${folder.dayKey}")
                                                        .onFailure { notice = it.message }
                                                }, modifier = Modifier.size(30.dp)) {
                                                    Icon(Icons.Default.Share, "Gửi ảnh ngày", tint = Color(0xFF1565C0), modifier = Modifier.size(18.dp))
                                                }
                                            }
                                            Icon(if (isExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore, null)
                                        }

                                        if (isExpanded) {
                                            HorizontalDivider()
                                            folder.entries.forEach { entry ->
                                                val photos = entry.validPhotos()
                                                val signed = entry.signedAmount()
                                                Card(
                                                    shape = RoundedCornerShape(8.dp),
                                                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                                                    modifier = Modifier.fillMaxWidth()
                                                ) {
                                                    Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                                        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                                                            Text("🕒 ${entry.timeLabel}", fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = Color(0xFF4A148C))
                                                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                                                if (signed != 0L) {
                                                                    val isPos = signed > 0L
                                                                    Surface(
                                                                        shape = RoundedCornerShape(50),
                                                                        color = if (isPos) Color(0xFFE8F5E9) else Color(0xFFFFEBEE)
                                                                    ) {
                                                                        Text(
                                                                            DailyDiaryStore.formatSignedMoneyVnd(signed),
                                                                            color = if (isPos) Color(0xFF2E7D32) else Color(0xFFC62828),
                                                                            fontSize = 11.sp,
                                                                            fontWeight = FontWeight.Bold,
                                                                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                                                        )
                                                                    }
                                                                }
                                                                IconButton(onClick = { editingEntry = entry }, modifier = Modifier.size(26.dp)) {
                                                                    Icon(Icons.Default.Edit, "Sửa", modifier = Modifier.size(16.dp))
                                                                }
                                                                IconButton(onClick = { deletingEntry = entry }, modifier = Modifier.size(26.dp)) {
                                                                    Icon(Icons.Default.DeleteOutline, "Xóa", tint = Color(0xFFEF5350), modifier = Modifier.size(16.dp))
                                                                }
                                                            }
                                                        }
                                                        if (entry.issueNote.isNotBlank()) {
                                                            Text(entry.issueNote, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                                        }
                                                        if (entry.address.isNotBlank()) {
                                                            Text("📍 ${entry.address}", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                        }
                                                        if (photos.isNotEmpty()) {
                                                            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                                photos.forEach { p ->
                                                                    val bmp = remember(p) { loadDiaryBmp(p, 240) }
                                                                    Box(
                                                                        Modifier.size(72.dp).clip(RoundedCornerShape(6.dp)).background(Color.Black)
                                                                            .clickable { viewerPhoto = p to "${entry.dayKey} • ${entry.timeLabel}" },
                                                                        contentAlignment = Alignment.Center
                                                                    ) {
                                                                        if (bmp != null) Image(bitmap = bmp, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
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
                            }
                        }
                    }
                }
            }
        }
    }

    if (showCaptureFlow) {
        DiaryCaptureAndEditDialog(
            onSaved = { saved ->
                showCaptureFlow = false
                expandedDayKey = saved.dayKey
                notice = "Đã lưu vào thư mục ${saved.dayKey} (${saved.photoPaths.size} ảnh) ✓"
            },
            onDismiss = { showCaptureFlow = false }
        )
    }

    editingEntry?.let { target ->
        var addr by remember(target) { mutableStateOf(target.address) }
        var note by remember(target) { mutableStateOf(target.issueNote) }
        var expTxt by remember(target) { mutableStateOf(if (target.expenseAmount > 0L) target.expenseAmount.toString() else "") }
        var isInc by remember(target) { mutableStateOf(target.isIncome) }
        AlertDialog(
            onDismissRequest = { editingEntry = null },
            title = { Text("Sửa ghi chú nhật ký", fontSize = 16.sp, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = note, onValueChange = { note = it }, label = { Text("Vấn đề xảy ra / Hành động") }, maxLines = 3, modifier = Modifier.fillMaxWidth())
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(
                            selected = !isInc,
                            onClick = { isInc = false },
                            label = { Text("− Chi", fontWeight = FontWeight.Bold) }
                        )
                        FilterChip(
                            selected = isInc,
                            onClick = { isInc = true },
                            label = { Text("+ Thu", fontWeight = FontWeight.Bold) }
                        )
                        OutlinedTextField(
                            value = expTxt,
                            onValueChange = { expTxt = it },
                            label = { Text("Số tiền (50k)") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    OutlinedTextField(value = addr, onValueChange = { addr = it }, label = { Text("Địa chỉ") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                }
            },
            confirmButton = {
                Button(onClick = {
                    DailyDiaryStore.updateEntryText(ctx, target.id, addr, note, DailyDiaryStore.parseMoneyVnd(expTxt), isInc)
                    editingEntry = null
                }) { Text("Lưu") }
            },
            dismissButton = { TextButton(onClick = { editingEntry = null }) { Text("Hủy") } }
        )
    }

    deletingEntry?.let { target ->
        AlertDialog(
            onDismissRequest = { deletingEntry = null },
            title = { Text("Xóa mục nhật ký này?") },
            text = { Text("Xóa mục lúc ${target.timeLabel} ngày ${target.dateLabel}?") },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    onClick = { DailyDiaryStore.deleteEntry(ctx, target.id); deletingEntry = null }
                ) { Text("Xóa") }
            },
            dismissButton = { TextButton(onClick = { deletingEntry = null }) { Text("Hủy") } }
        )
    }

    viewerPhoto?.let { (path, title) ->
        var zoom by remember { mutableFloatStateOf(1f) }
        var pan by remember { mutableStateOf(Offset.Zero) }
        var boxSize by remember { mutableStateOf(IntSize.Zero) }
        val bmp = remember(path) { loadDiaryBmp(path, 2560) }
        Dialog(onDismissRequest = { viewerPhoto = null }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            Surface(Modifier.fillMaxSize(), color = Color.Black) {
                Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
                    Row(Modifier.fillMaxWidth().background(Color(0xFF4A148C)).padding(8.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                        Text(title, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp, modifier = Modifier.weight(1f))
                        IconButton(onClick = { Ship32ShareHelper.sharePhotos(ctx, listOf(path)) }) { Icon(Icons.Default.Share, "Chia sẻ", tint = Color.White) }
                        IconButton(onClick = { viewerPhoto = null }) { Icon(Icons.Default.Close, "Đóng", tint = Color.White) }
                    }
                    Box(Modifier.fillMaxWidth().weight(1f).clipToBounds().onSizeChanged { boxSize = it }.pointerInput(Unit) {
                        detectTransformGestures { _, pc, zc, _ ->
                            val nz = (zoom * zc).coerceIn(1f, 5f)
                            val mx = (nz - 1f) * boxSize.width * 0.6f; val my = (nz - 1f) * boxSize.height * 0.6f
                            zoom = nz; pan = if (nz <= 1f) Offset.Zero else Offset((pan.x + pc.x).coerceIn(-mx, mx), (pan.y + pc.y).coerceIn(-my, my))
                        }
                    }, contentAlignment = Alignment.Center) {
                        if (bmp != null) Image(bitmap = bmp, contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize().graphicsLayer(scaleX = zoom, scaleY = zoom, translationX = pan.x, translationY = pan.y))
                    }
                }
            }
        }
    }
}

@Composable
private fun DiaryCaptureAndEditDialog(
    onSaved: (DiaryEntry) -> Unit,
    onDismiss: () -> Unit
) {
    val ctx = LocalContext.current
    val density = LocalDensity.current
    val screenH = LocalConfiguration.current.screenHeightDp
    val previewHeightDp = remember(screenH) { (screenH * 0.34f).coerceIn(200f, 275f).dp }
    val scope = rememberCoroutineScope()
    val createdMs = remember { System.currentTimeMillis() }
    val todayKey = remember { DailyDiaryStore.formatDayKey(createdMs) }
    val priorDayNet = remember(todayKey) { DailyDiaryStore.getDayNetTotal(ctx, todayKey) }

    val tempPhotos = remember { mutableStateListOf<String>() }
    var selectedIdx by remember { mutableIntStateOf(0) }
    var showCamera by remember { mutableStateOf(true) }
    var imgVer by remember { mutableIntStateOf(0) }
    var saving by remember { mutableStateOf(false) }

    var includeDateTime by remember { mutableStateOf(true) }
    var dateTimeText by remember { mutableStateOf(ship32Fmt(createdMs, "dd/MM/yyyy HH:mm")) }
    var includeAddress by remember { mutableStateOf(true) }
    var addressText by remember { mutableStateOf("") }
    var issueNote by remember { mutableStateOf("") }
    var expenseText by remember { mutableStateOf("") }
    var isIncome by remember { mutableStateOf(false) } // false = Chi (-), true = Thu (+)
    var showRunningTotal by remember { mutableStateOf(true) }
    var stampAllPhotos by remember { mutableStateOf(true) }

    // Định vị & danh sách vị trí kiểu Zalo
    var loadingLocation by remember { mutableStateOf(false) }
    var nearbyAddresses by remember { mutableStateOf<List<String>>(emptyList()) }
    var recentAddresses by remember { mutableStateOf(DailyDiaryStore.getRecentAddresses(ctx)) }
    var showLocationPicker by remember { mutableStateOf(false) }

    // Tùy biến kiểu chữ: Cỡ chữ, Font chữ, Màu chữ, Nền
    var sizeScale by remember { mutableFloatStateOf(0.95f) }
    var fontIdx by remember { mutableIntStateOf(0) } // 0=Hiện đại, 1=Báo chí, 2=Máy ảnh, 3=Nghiêng
    var colorIdx by remember { mutableIntStateOf(0) } // 0=Trắng, 1=Vàng, 2=Xanh lá, 3=Đen
    var withDarkBg by remember { mutableStateOf(false) }

    var xFrac by remember { mutableFloatStateOf(0.04f) }
    var yFrac by remember { mutableFloatStateOf(0.70f) }
    var previewBoxSize by remember { mutableStateOf(IntSize.Zero) }

    val fontChoices = remember {
        listOf(
            "Hiện đại" to (FontFamily.SansSerif to FontStyle.Normal),
            "Báo chí" to (FontFamily.Serif to FontStyle.Normal),
            "Máy ảnh" to (FontFamily.Monospace to FontStyle.Normal),
            "Nghiêng" to (FontFamily.Serif to FontStyle.Italic)
        )
    }
    val activeFontFamily = fontChoices[fontIdx].second.first
    val activeFontStyle = fontChoices[fontIdx].second.second

    val colorChoices = remember {
        listOf(
            "Trắng" to (Color.White to android.graphics.Color.WHITE),
            "Vàng" to (Color(0xFFFFEA00) to android.graphics.Color.rgb(255, 234, 0)),
            "Xanh" to (Color(0xFF69F0AE) to android.graphics.Color.rgb(105, 240, 174)),
            "Đen" to (Color.Black to android.graphics.Color.BLACK)
        )
    }
    val activeComposeColor = colorChoices[colorIdx].second.first
    val activeAndroidColor = colorChoices[colorIdx].second.second
    val activeShadowColor = if (colorIdx == 3) Color.White.copy(alpha = 0.85f) else Color.Black.copy(alpha = 0.9f)

    fun refreshLocations(overwriteCurrent: Boolean) {
        loadingLocation = true
        scope.launch(Dispatchers.IO) {
            val nearby = DailyDiaryStore.fetchNearbyAddresses(ctx)
            val recent = DailyDiaryStore.getRecentAddresses(ctx)
            withContext(Dispatchers.Main) {
                nearbyAddresses = nearby
                recentAddresses = recent
                if (nearby.isNotEmpty() && (overwriteCurrent || addressText.isBlank())) {
                    addressText = nearby.first()
                }
                loadingLocation = false
            }
        }
    }

    LaunchedEffect(Unit) {
        refreshLocations(overwriteCurrent = false)
    }

    fun cleanupTemps() {
        tempPhotos.forEach { runCatching { File(it).delete() } }
        tempPhotos.clear()
    }

    val pickGallery = rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris ->
        if (uris.isNotEmpty()) {
            scope.launch(Dispatchers.IO) {
                val imported = uris.mapNotNull { DailyDiaryStore.importTempUri(ctx, it).getOrNull() }
                withContext(Dispatchers.Main) {
                    tempPhotos.addAll(imported)
                    if (tempPhotos.isNotEmpty()) selectedIdx = tempPhotos.lastIndex
                    imgVer++
                }
            }
        }
    }

    val parsedMag = remember(expenseText) { DailyDiaryStore.parseMoneyVnd(expenseText) }
    val curSigned = remember(parsedMag, isIncome) {
        if (parsedMag == 0L) 0L else if (isIncome) parsedMag else -parsedMag
    }
    val runningNet = priorDayNet + curSigned

    val mainLine = remember(issueNote, curSigned) { DailyDiaryStore.buildMainLine(issueNote, curSigned) }
    val runningTotalLine = remember(showRunningTotal, curSigned, runningNet) {
        DailyDiaryStore.buildRunningTotalLine(showRunningTotal, curSigned, runningNet)
    }
    val dtLine = if (includeDateTime) dateTimeText.trim() else ""
    val addrLine = if (includeAddress) addressText.trim() else ""
    val hasAnyStamp = mainLine.isNotBlank() || runningTotalLine.isNotBlank() || dtLine.isNotBlank() || addrLine.isNotBlank()

    if (showCamera) {
        Ship32CameraDialog(
            title = "Chụp ảnh Nhật ký (${tempPhotos.size} ảnh) • Đóng để chỉnh sửa",
            singleShot = false,
            onPhotoCaptured = { raw ->
                scope.launch(Dispatchers.IO) {
                    val moved = DailyDiaryStore.moveCameraToTemp(ctx, raw)
                    withContext(Dispatchers.Main) {
                        tempPhotos.add(moved)
                        selectedIdx = tempPhotos.lastIndex
                        imgVer++
                    }
                }
            },
            onDismiss = { showCamera = false }
        )
        return
    }

    Dialog(onDismissRequest = { if (!saving) { cleanupTemps(); onDismiss() } }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding()) {
                val canSave = !saving && (tempPhotos.isNotEmpty() || issueNote.isNotBlank() || parsedMag > 0L)
                fun triggerSave() {
                    if (!canSave) return
                    saving = true
                    scope.launch(Dispatchers.IO) {
                        val entry = DailyDiaryStore.commitNewEntry(
                            ctx = ctx,
                            tempPhotoPaths = tempPhotos.toList(),
                            mainLine = mainLine,
                            runningTotalLine = runningTotalLine,
                            dateTimeLine = dtLine,
                            addressLine = addrLine,
                            xFrac = xFrac,
                            yFrac = yFrac,
                            sizeScale = sizeScale,
                            fontIdx = fontIdx,
                            textColorArgb = activeAndroidColor,
                            withDarkBg = withDarkBg,
                            stampAllPhotos = stampAllPhotos,
                            selectedPhotoIndex = selectedIdx,
                            address = if (includeAddress) addressText else "",
                            issueNote = issueNote,
                            expenseAmount = parsedMag,
                            isIncome = isIncome,
                            createdAtMs = createdMs
                        )
                        withContext(Dispatchers.Main) {
                            saving = false
                            tempPhotos.clear()
                            onSaved(entry)
                        }
                    }
                }

                // Top Bar (có sẵn nút Lưu màu xanh lá luôn dễ bấm)
                Row(
                    Modifier.fillMaxWidth().background(Color(0xFF4A148C)).padding(horizontal = 8.dp, vertical = 6.dp),
                    Arrangement.SpaceBetween,
                    Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Chỉnh sửa & Lồng chữ", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                        Text("Thư mục: $todayKey • Kéo chữ trong ảnh", color = Color(0xFFE1BEE7), fontSize = 10.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Button(
                        enabled = canSave,
                        onClick = { triggerSave() },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF00E676), contentColor = Color.Black),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                        modifier = Modifier.height(32.dp)
                    ) {
                        Text(if (saving) "Đang lưu..." else "✓ Lưu", fontSize = 12.sp, fontWeight = FontWeight.ExtraBold)
                    }
                    Spacer(Modifier.width(4.dp))
                    IconButton(onClick = { if (!saving) { cleanupTemps(); onDismiss() } }, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Default.Close, "Hủy", tint = Color.White)
                    }
                }

                // Khung xem trước ảnh: cố định chiều cao để mở/đóng bàn phím mượt, không giật co giãn
                val curPath = tempPhotos.getOrNull(selectedIdx)
                val curBmp = produceState<ImageBitmap?>(initialValue = null, curPath, imgVer) {
                    value = withContext(Dispatchers.IO) { loadDiaryBmp(curPath, 1400) }
                }.value
                Box(
                    Modifier.fillMaxWidth().height(previewHeightDp).background(Color.Black).clipToBounds()
                        .onSizeChanged { sz -> if (sz != previewBoxSize) previewBoxSize = sz },
                    contentAlignment = Alignment.Center
                ) {
                    if (curBmp != null) {
                        val bw = curBmp.width.toFloat().coerceAtLeast(1f)
                        val bh = curBmp.height.toFloat().coerceAtLeast(1f)
                        val boxW = previewBoxSize.width.toFloat().coerceAtLeast(1f)
                        val boxH = previewBoxSize.height.toFloat().coerceAtLeast(1f)
                        val fitScale = min(boxW / bw, boxH / bh)
                        val dispW = bw * fitScale
                        val dispH = bh * fitScale
                        val ox = (boxW - dispW) / 2f
                        val oy = (boxH - dispH) / 2f

                        Image(bitmap = curBmp, contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())

                        if (hasAnyStamp && previewBoxSize.width > 0 && previewBoxSize.height > 0) {
                            val maxOverlayWidthDp = with(density) { (dispW * 0.90f).toDp() }
                            val mainFontSp = (13.5f * sizeScale).sp
                            val totalFontSp = (10.8f * sizeScale).sp
                            val subFontSp = (9.5f * sizeScale).sp
                            val textShadow = Shadow(color = activeShadowColor, offset = Offset(1.5f, 1.5f), blurRadius = 4f)

                            Box(
                                Modifier.align(Alignment.TopStart)
                                    .offset {
                                        IntOffset(
                                            (ox + xFrac * dispW).toInt(),
                                            (oy + yFrac * dispH).toInt()
                                        )
                                    }
                                    .widthIn(max = maxOverlayWidthDp)
                                    .pointerInput(dispW, dispH) {
                                        detectDragGestures { change, drag ->
                                            change.consume()
                                            if (dispW > 1f && dispH > 1f) {
                                                xFrac = (xFrac + drag.x / dispW).coerceIn(0.02f, 0.70f)
                                                yFrac = (yFrac + drag.y / dispH).coerceIn(0.02f, 0.86f)
                                            }
                                        }
                                    }
                                    .then(
                                        if (withDarkBg) {
                                            Modifier.background(
                                                if (colorIdx == 3) Color.White.copy(alpha = 0.72f) else Color.Black.copy(alpha = 0.58f),
                                                RoundedCornerShape(6.dp)
                                            )
                                        } else {
                                            Modifier
                                        }
                                    )
                                    .padding(horizontal = 6.dp, vertical = 4.dp)
                            ) {
                                Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                                    if (mainLine.isNotBlank()) {
                                        Text(
                                            mainLine,
                                            color = activeComposeColor,
                                            fontSize = mainFontSp,
                                            fontWeight = FontWeight.Bold,
                                            fontFamily = activeFontFamily,
                                            fontStyle = activeFontStyle,
                                            lineHeight = (16f * sizeScale).sp,
                                            style = TextStyle(shadow = textShadow),
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    if (runningTotalLine.isNotBlank()) {
                                        Text(
                                            runningTotalLine,
                                            color = activeComposeColor.copy(alpha = 0.96f),
                                            fontSize = totalFontSp,
                                            fontWeight = FontWeight.Bold,
                                            fontFamily = activeFontFamily,
                                            fontStyle = activeFontStyle,
                                            lineHeight = (13.5f * sizeScale).sp,
                                            style = TextStyle(shadow = textShadow),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    if (dtLine.isNotBlank()) {
                                        Text(
                                            dtLine,
                                            color = activeComposeColor.copy(alpha = 0.92f),
                                            fontSize = subFontSp,
                                            fontFamily = activeFontFamily,
                                            fontStyle = activeFontStyle,
                                            lineHeight = (12f * sizeScale).sp,
                                            style = TextStyle(shadow = textShadow),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    if (addrLine.isNotBlank()) {
                                        Text(
                                            addrLine,
                                            color = activeComposeColor.copy(alpha = 0.90f),
                                            fontSize = subFontSp,
                                            fontFamily = activeFontFamily,
                                            fontStyle = activeFontStyle,
                                            lineHeight = (12f * sizeScale).sp,
                                            style = TextStyle(shadow = textShadow),
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }

                        // Nút xoay & xóa ảnh đang chọn
                        Row(Modifier.align(Alignment.TopEnd).padding(6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Surface(
                                onClick = {
                                    if (curPath != null && Ship32Store.rotateSavedPhoto90(curPath)) imgVer++
                                },
                                shape = RoundedCornerShape(6.dp),
                                color = Color(0xAA000000)
                            ) {
                                Icon(Icons.Default.RotateRight, "Xoay", tint = Color.White, modifier = Modifier.padding(6.dp).size(18.dp))
                            }
                            Surface(
                                onClick = {
                                    val rem = tempPhotos.removeAt(selectedIdx)
                                    runCatching { File(rem).delete() }
                                    selectedIdx = selectedIdx.coerceAtMost((tempPhotos.size - 1).coerceAtLeast(0))
                                },
                                shape = RoundedCornerShape(6.dp),
                                color = Color(0xAAC62828)
                            ) {
                                Icon(Icons.Default.Delete, "Xóa ảnh", tint = Color.White, modifier = Modifier.padding(6.dp).size(18.dp))
                            }
                        }
                    } else {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Chưa có ảnh nào (vẫn có thể lưu ghi chú không ảnh)", color = Color.LightGray, fontSize = 12.sp)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(onClick = { showCamera = true }) { Icon(Icons.Default.CameraAlt, null, Modifier.size(16.dp)); Spacer(Modifier.width(4.dp)); Text("Chụp ảnh") }
                                OutlinedButton(onClick = { pickGallery.launch("image/*") }) { Text("Thư viện", color = Color.White) }
                            }
                        }
                    }
                }

                // Khu vực chỉnh sửa thông tin & kiểu chữ (cuộn độc lập phía trên thanh Lưu cố định)
                Column(
                    Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    // Dải ảnh đã chụp + nút Chụp thêm / Thư viện
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        tempPhotos.forEachIndexed { i, p ->
                            val tb = remember(p, imgVer) { loadDiaryBmp(p, 160) }
                            Box(
                                Modifier.size(46.dp).clip(RoundedCornerShape(6.dp))
                                    .border(if (selectedIdx == i) 2.dp else 0.5.dp, if (selectedIdx == i) Color(0xFF00E676) else Color.Gray, RoundedCornerShape(6.dp))
                                    .clickable { selectedIdx = i },
                                contentAlignment = Alignment.Center
                            ) {
                                if (tb != null) Image(bitmap = tb, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                            }
                        }
                        FilledTonalButton(onClick = { showCamera = true }, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp), modifier = Modifier.height(34.dp)) {
                            Icon(Icons.Default.AddAPhoto, null, Modifier.size(15.dp)); Spacer(Modifier.width(3.dp)); Text("Chụp thêm", fontSize = 11.sp)
                        }
                        OutlinedButton(onClick = { pickGallery.launch("image/*") }, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp), modifier = Modifier.height(34.dp)) {
                            Icon(Icons.Default.PhotoLibrary, null, Modifier.size(15.dp)); Spacer(Modifier.width(3.dp)); Text("Thư viện", fontSize = 11.sp)
                        }
                    }

                    // Hàng 1: Chọn Font chữ đẹp
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                        fontChoices.forEachIndexed { idx, (lbl, pair) ->
                            FilterChip(
                                selected = fontIdx == idx,
                                onClick = { fontIdx = idx },
                                label = { Text(lbl, fontSize = 11.sp, fontFamily = pair.first, fontStyle = pair.second, fontWeight = FontWeight.SemiBold) }
                            )
                        }
                    }

                    // Hàng 2: Nền + Cỡ chữ + Màu chữ
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                        FilterChip(selected = !withDarkBg, onClick = { withDarkBg = !withDarkBg }, label = { Text(if (withDarkBg) "Nền mờ" else "Không nền", fontSize = 11.sp, fontWeight = FontWeight.Bold) })
                        listOf("Nhỏ" to 0.78f, "Vừa" to 0.95f, "Lớn" to 1.2f).forEach { (lbl, sc) ->
                            FilterChip(selected = sizeScale == sc, onClick = { sizeScale = sc }, label = { Text(lbl, fontSize = 11.sp) })
                        }
                        colorChoices.forEachIndexed { idx, (lbl, _) ->
                            FilterChip(selected = colorIdx == idx, onClick = { colorIdx = idx }, label = { Text(lbl, fontSize = 11.sp) })
                        }
                    }

                    // Vấn đề xảy ra / Hành động
                    OutlinedTextField(
                        value = issueNote,
                        onValueChange = { issueNote = it },
                        label = { Text("Vấn đề xảy ra / Hành động (VD: Mua xôi, Mua Sting...)", fontSize = 11.5.sp) },
                        maxLines = 2,
                        modifier = Modifier.fillMaxWidth()
                    )

                    // Thu (+) / Chi (-) gọn gàng ngay cạnh ô nhập số tiền
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Button(
                            onClick = { isIncome = false },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (!isIncome) Color(0xFFC62828) else Color(0xFFE0E0E0),
                                contentColor = if (!isIncome) Color.White else Color.DarkGray
                            ),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                            modifier = Modifier.height(50.dp)
                        ) {
                            Text("−", fontSize = 20.sp, fontWeight = FontWeight.ExtraBold)
                        }
                        Button(
                            onClick = { isIncome = true },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (isIncome) Color(0xFF2E7D32) else Color(0xFFE0E0E0),
                                contentColor = if (isIncome) Color.White else Color.DarkGray
                            ),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                            modifier = Modifier.height(50.dp)
                        ) {
                            Text("+", fontSize = 20.sp, fontWeight = FontWeight.ExtraBold)
                        }
                        OutlinedTextField(
                            value = expenseText,
                            onValueChange = { expenseText = it },
                            label = { Text(if (isIncome) "Thu vào (VD: 100k, 1.5tr)" else "Chi tiêu (VD: 20k, 50000)", fontSize = 11.5.sp) },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text),
                            modifier = Modifier.weight(1f)
                        )
                    }

                    // Hiển thị cộng dồn trực tiếp
                    if (curSigned != 0L || priorDayNet != 0L) {
                        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                            Text(
                                "Trước đó: ${DailyDiaryStore.formatSignedMoneyVnd(priorDayNet)}  →  Tổng ngày: ${DailyDiaryStore.formatSignedMoneyVnd(runningNet)}",
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (runningNet >= 0L) Color(0xFF2E7D32) else Color(0xFFC62828),
                                modifier = Modifier.weight(1f)
                            )
                            FilterChip(
                                selected = showRunningTotal,
                                onClick = { showRunningTotal = !showRunningTotal },
                                label = { Text("Hiện tổng dồn", fontSize = 10.5.sp) }
                            )
                        }
                    }

                    // Bật/tắt lồng Ngày giờ & Địa chỉ
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(selected = includeDateTime, onClick = { includeDateTime = !includeDateTime }, label = { Text("Lồng Ngày giờ", fontSize = 11.sp) }, modifier = Modifier.weight(1f))
                        FilterChip(selected = includeAddress, onClick = { includeAddress = !includeAddress }, label = { Text("Lồng Địa chỉ", fontSize = 11.sp) }, modifier = Modifier.weight(1f))
                        if (tempPhotos.size > 1) {
                            FilterChip(selected = stampAllPhotos, onClick = { stampAllPhotos = !stampAllPhotos }, label = { Text(if (stampAllPhotos) "Lồng hết" else "Chỉ ảnh này", fontSize = 11.sp) })
                        }
                    }

                    if (includeDateTime) {
                        OutlinedTextField(
                            value = dateTimeText,
                            onValueChange = { dateTimeText = it },
                            label = { Text("Ngày & Giờ lồng lên ảnh", fontSize = 11.5.sp) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    if (includeAddress) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            OutlinedTextField(
                                value = addressText,
                                onValueChange = { addressText = it },
                                label = { Text("Địa chỉ / Địa điểm", fontSize = 11.5.sp) },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            FilledTonalIconButton(
                                onClick = { refreshLocations(overwriteCurrent = true) },
                                enabled = !loadingLocation,
                                modifier = Modifier.size(44.dp)
                            ) {
                                if (loadingLocation) {
                                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                                } else {
                                    Icon(Icons.Default.MyLocation, "Lấy lại GPS", modifier = Modifier.size(20.dp))
                                }
                            }
                            FilledTonalIconButton(
                                onClick = {
                                    if (nearbyAddresses.isEmpty()) refreshLocations(overwriteCurrent = false)
                                    showLocationPicker = true
                                },
                                modifier = Modifier.size(44.dp)
                            ) {
                                Icon(Icons.Default.LocationOn, "Chọn vị trí kiểu Zalo", modifier = Modifier.size(20.dp))
                            }
                        }
                    }

                    Spacer(Modifier.height(10.dp))
                }

                // Thanh Lưu cố định dưới cùng — luôn hiện trọn vẹn, không bao giờ bị cắt mất góc
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Button(
                        enabled = canSave,
                        onClick = { triggerSave() },
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF4A148C)),
                        modifier = Modifier.fillMaxWidth().padding(start = 10.dp, end = 10.dp, top = 8.dp, bottom = 34.dp).height(44.dp)
                    ) {
                        if (saving) {
                            CircularProgressIndicator(Modifier.size(18.dp), color = Color.White, strokeWidth = 2.dp)
                            Spacer(Modifier.width(8.dp))
                            Text("Đang lồng chữ & lưu...", fontWeight = FontWeight.Bold)
                        } else {
                            Icon(Icons.Default.Save, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("✓ Lưu vào $todayKey (${tempPhotos.size} ảnh)", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        }
                    }
                }
            }
        }
    }

    // Hộp thoại chọn vị trí kiểu Zalo (nhiều gợi ý GPS gần đây + lịch sử vị trí đã lưu)
    if (showLocationPicker) {
        AlertDialog(
            onDismissRequest = { showLocationPicker = false },
            title = {
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    Text("Chọn vị trí", fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    TextButton(
                        enabled = !loadingLocation,
                        onClick = { refreshLocations(overwriteCurrent = false) }
                    ) {
                        Icon(Icons.Default.Refresh, null, Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(if (loadingLocation) "Đang tìm..." else "Định vị lại", fontSize = 12.sp)
                    }
                }
            },
            text = {
                Column(
                    Modifier.fillMaxWidth().heightIn(max = 380.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text("📍 Gợi ý quanh vị trí hiện tại", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Color(0xFF4A148C))
                    if (loadingLocation && nearbyAddresses.isEmpty()) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                            Text("Đang lấy danh sách vị trí GPS...", fontSize = 12.sp)
                        }
                    } else if (nearbyAddresses.isEmpty()) {
                        Text("Chưa lấy được GPS. Hãy bật vị trí trên máy rồi bấm \"Định vị lại\".", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    } else {
                        nearbyAddresses.forEach { addr ->
                            Card(
                                onClick = {
                                    addressText = addr
                                    showLocationPicker = false
                                },
                                shape = RoundedCornerShape(8.dp),
                                colors = CardDefaults.cardColors(
                                    containerColor = if (addressText == addr) Color(0xFFF3E5F5) else MaterialTheme.colorScheme.surfaceVariant
                                ),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Icon(Icons.Default.Place, null, tint = Color(0xFF4A148C), modifier = Modifier.size(18.dp))
                                    Text(addr, fontSize = 12.5.sp, modifier = Modifier.weight(1f))
                                }
                            }
                        }
                    }

                    if (recentAddresses.isNotEmpty()) {
                        Spacer(Modifier.height(4.dp))
                        Text("🕒 Địa điểm đã dùng gần đây", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Color(0xFF1565C0))
                        recentAddresses.forEach { addr ->
                            Card(
                                onClick = {
                                    addressText = addr
                                    showLocationPicker = false
                                },
                                shape = RoundedCornerShape(8.dp),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Icon(Icons.Default.History, null, tint = Color(0xFF1565C0), modifier = Modifier.size(18.dp))
                                    Text(addr, fontSize = 12.5.sp, modifier = Modifier.weight(1f))
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { showLocationPicker = false }) { Text("Đóng") }
            }
        )
    }
}
