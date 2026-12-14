package com.smartwarehouse.scanner.ui.search

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.smartwarehouse.scanner.search.*
import kotlinx.coroutines.*
import java.io.File
import kotlin.math.max
import kotlin.math.min

private fun loadSignBmp(path: String?, maxDim: Int): ImageBitmap? {
    if (path.isNullOrBlank() || !File(path).exists()) return null
    return runCatching {
        val bd = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bd)
        var s = 1; while (max(bd.outWidth, bd.outHeight) / s > maxDim) s *= 2
        BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = s })?.asImageBitmap()
    }.getOrNull()
}

@Composable
fun ContainerSignDialog(onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val storeVer by ContainerSignStore.version.collectAsState()
    val syncState by TelegramSyncManager.state.collectAsState()
    val catVer by MasterCatalog.version.collectAsState()

    var statusTab by remember { mutableIntStateOf(0) } // 0=Chưa ký, 1=Đã ký, 2=Tất cả
    var selectedContainer by remember { mutableStateOf("") } // "" = tất cả công
    var query by remember { mutableStateOf("") }
    var editingEntry by remember { mutableStateOf<ContainerSignEntry?>(null) }
    var isCreatingNew by remember { mutableStateOf(false) }
    var quickCamEntryId by remember { mutableStateOf<String?>(null) }
    var deletingEntry by remember { mutableStateOf<ContainerSignEntry?>(null) }
    var viewerState by remember { mutableStateOf<Pair<ContainerSignEntry, Int>?>(null) }
    var showTgSettings by remember { mutableStateOf(false) }
    var photoVer by remember { mutableIntStateOf(0) }
    var busyShare by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf<String?>(null) }

    val allEntries = remember(storeVer) { ContainerSignStore.loadAll(ctx) }
    val unsignedList = remember(allEntries) { allEntries.filter { !it.isSigned } }
    val signedList = remember(allEntries) { allEntries.filter { it.isSigned } }
    val pendingSyncPhotos = remember(allEntries) { allEntries.sumOf { it.pendingPhotoCount() } }
    val syncedTotalPhotos = remember(allEntries) { allEntries.sumOf { it.syncedPhotoCount() } }
    val (localPhotoCount, localBytes) = remember(allEntries, photoVer) { ContainerSignStore.storageSummary(ctx) }

    // Danh sách các số công đang có (ưu tiên công có mục chưa ký)
    val containerCounts = remember(allEntries, statusTab) {
        val base = when (statusTab) {
            0 -> unsignedList
            1 -> signedList
            else -> allEntries
        }
        base.map { it.containerNo.trim().uppercase() }
            .filter { it.isNotEmpty() }
            .groupingBy { it }
            .eachCount()
            .toList()
            .sortedByDescending { it.second }
    }

    LaunchedEffect(containerCounts, statusTab) {
        if (selectedContainer.isNotEmpty() && containerCounts.none { it.first == selectedContainer }) {
            selectedContainer = ""
        }
    }

    val filtered = remember(allEntries, statusTab, selectedContainer, query) {
        val byStatus = when (statusTab) {
            0 -> unsignedList
            1 -> signedList
            else -> allEntries
        }
        val byCont = if (selectedContainer.isEmpty()) byStatus
        else byStatus.filter { it.containerNo.equals(selectedContainer, ignoreCase = true) }
        byCont.filter { it.matchesQuery(query) }
    }

    val filteredPhotoCount = remember(filtered) { filtered.sumOf { it.photoCount } }

    fun batchShareEntries(targetEntries: List<ContainerSignEntry>, label: String) {
        if (targetEntries.isEmpty() || busyShare) return
        busyShare = true
        notice = "Đang chuẩn bị gom ảnh ($label)..."
        scope.launch {
            val paths = withContext(Dispatchers.IO) {
                ContainerSignStore.prepareShareablePaths(ctx, targetEntries)
            }
            busyShare = false
            if (paths.isEmpty()) {
                notice = "Các mục đã chọn chưa có ảnh nào để gửi."
            } else {
                Ship32ShareHelper.sharePhotos(ctx, paths, "Gửi ảnh Ký list công ($label)")
                    .onSuccess { n -> notice = "Đang mở chia sẻ hàng loạt $n ảnh ($label)" }
                    .onFailure { e -> notice = "Lỗi chia sẻ: ${e.message}" }
            }
        }
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
                // Top Bar
                Row(
                    Modifier.fillMaxWidth().background(Color(0xFF1B5E20)).padding(horizontal = 10.dp, vertical = 6.dp),
                    Arrangement.SpaceBetween,
                    Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Ký List Công (Lấy Trước • Ký Sau)", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("Chưa ký: ${unsignedList.size} • Đã ký: ${signedList.size} • Tele: $syncedTotalPhotos ảnh", color = Color(0xFFC8E6C9), fontSize = 11.sp)
                    }
                    IconButton(onClick = { showTgSettings = true }, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Default.Settings, "Cài đặt Telegram", tint = Color.White, modifier = Modifier.size(19.dp))
                    }
                    Button(
                        onClick = {
                            isCreatingNew = true
                            editingEntry = ContainerSignEntry(containerNo = selectedContainer)
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF00E676), contentColor = Color.Black),
                        contentPadding = PaddingValues(horizontal = 9.dp, vertical = 2.dp),
                        modifier = Modifier.height(31.dp)
                    ) {
                        Icon(Icons.Default.Add, null, Modifier.size(16.dp))
                        Text("Thêm", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                    IconButton(onClick = onDismiss, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Default.Close, "Đóng", tint = Color.White)
                    }
                }

                Column(Modifier.fillMaxSize().padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    // Thẻ đồng bộ Telegram & Chia sẻ ảnh hàng loạt
                    Card(
                        shape = RoundedCornerShape(10.dp),
                        colors = CardDefaults.cardColors(containerColor = Color(0xFFE8F5E9)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                                Text(
                                    "Ảnh máy: $localPhotoCount file (${MaterialInfoStore.formatSize(localBytes)})",
                                    fontSize = 11.5.sp,
                                    color = Color(0xFF1B5E20),
                                    fontWeight = FontWeight.SemiBold
                                )
                                if (signedList.any { it.hasAnyPhoto() && it.isAllSynced() }) {
                                    TextButton(
                                        onClick = {
                                            val freed = ContainerSignStore.clearSignedLocalPhotos(ctx)
                                            photoVer++
                                            notice = if (freed > 0) "Đã dọn $freed ảnh của mục Đã ký (vẫn giữ trên Telegram)." else "Không có ảnh thừa cần dọn."
                                        },
                                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                                        modifier = Modifier.height(26.dp)
                                    ) {
                                        Text("Dọn ảnh đã ký", fontSize = 11.sp, color = Color(0xFFC62828), fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                            val statusBanner = notice ?: syncState.status
                            if (!statusBanner.isNullOrBlank()) {
                                Text(statusBanner, fontSize = 11.sp, color = Color(0xFF0D47A1), fontWeight = FontWeight.Medium)
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Button(
                                    onClick = { notice = null; TelegramSyncManager.triggerSync(ctx, force = true) },
                                    enabled = !syncState.isSyncing && pendingSyncPhotos > 0,
                                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1565C0)),
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                    modifier = Modifier.weight(1f).height(34.dp)
                                ) {
                                    if (syncState.isSyncing) {
                                        CircularProgressIndicator(Modifier.size(14.dp), color = Color.White, strokeWidth = 2.dp)
                                        Spacer(Modifier.width(5.dp))
                                        Text("Đang đẩy...", fontSize = 11.5.sp)
                                    } else {
                                        Icon(Icons.Default.CloudUpload, null, Modifier.size(15.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text(if (pendingSyncPhotos > 0) "Đẩy Tele ($pendingSyncPhotos)" else "Tele đã đủ ✓", fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                                    }
                                }
                                Button(
                                    onClick = {
                                        val lbl = if (selectedContainer.isNotEmpty()) "Công $selectedContainer"
                                        else when (statusTab) { 0 -> "Chưa ký"; 1 -> "Đã ký"; else -> "Tất cả" }
                                        batchShareEntries(filtered, lbl)
                                    },
                                    enabled = !busyShare && filteredPhotoCount > 0,
                                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0068FF), contentColor = Color.White),
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                    modifier = Modifier.weight(1.1f).height(34.dp)
                                ) {
                                    Icon(Icons.Default.Share, null, Modifier.size(15.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Gửi ảnh hàng loạt ($filteredPhotoCount)", fontSize = 11.5.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                                }
                            }
                        }
                    }

                    // 3 Tab trạng thái: Chưa ký | Đã ký | Tất cả
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(
                            selected = statusTab == 0,
                            onClick = { statusTab = 0 },
                            label = { Text("Chưa ký (${unsignedList.size})", fontSize = 11.5.sp, fontWeight = if (statusTab == 0) FontWeight.Bold else FontWeight.Normal) },
                            modifier = Modifier.weight(1f)
                        )
                        FilterChip(
                            selected = statusTab == 1,
                            onClick = { statusTab = 1 },
                            label = { Text("Đã ký (${signedList.size})", fontSize = 11.5.sp, fontWeight = if (statusTab == 1) FontWeight.Bold else FontWeight.Normal) },
                            modifier = Modifier.weight(1f)
                        )
                        FilterChip(
                            selected = statusTab == 2,
                            onClick = { statusTab = 2 },
                            label = { Text("Tất cả (${allEntries.size})", fontSize = 11.5.sp, fontWeight = if (statusTab == 2) FontWeight.Bold else FontWeight.Normal) },
                            modifier = Modifier.weight(1f)
                        )
                    }

                    // Lọc nhanh theo từng Số công (VD: Công 8232, Công 2017, Công 2070...)
                    if (containerCounts.isNotEmpty()) {
                        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            FilterChip(
                                selected = selectedContainer.isEmpty(),
                                onClick = { selectedContainer = "" },
                                label = { Text("Tất cả công", fontSize = 11.sp) }
                            )
                            containerCounts.forEach { (contNo, cnt) ->
                                FilterChip(
                                    selected = selectedContainer == contNo,
                                    onClick = { selectedContainer = if (selectedContainer == contNo) "" else contNo },
                                    label = { Text("Công $contNo ($cnt)", fontSize = 11.sp, fontWeight = FontWeight.Bold) }
                                )
                            }
                        }
                    }

                    // Nếu đang lọc 1 số công có mục chưa ký: nút ký xong cả công 1 chạm!
                    if (selectedContainer.isNotEmpty() && statusTab != 1) {
                        val unsignedInCont = filtered.count { !it.isSigned }
                        if (unsignedInCont > 0) {
                            OutlinedButton(
                                onClick = {
                                    val n = ContainerSignStore.markContainerSigned(ctx, selectedContainer)
                                    notice = "Đã xác nhận ký xong $n mục của Công $selectedContainer ✓"
                                },
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFF1B5E20)),
                                border = BorderStroke(1.dp, Color(0xFF2E7D32)),
                                modifier = Modifier.fillMaxWidth().height(36.dp)
                            ) {
                                Icon(Icons.Default.DoneAll, null, Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("✓ Ký xong cả Công $selectedContainer ($unsignedInCont mục)", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }

                    // Ô tìm kiếm theo số công, mã hàng, ghi chú
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        singleLine = true,
                        placeholder = { Text("Tìm số công (8232, 2070...), mã hàng hoặc ghi chú...", fontSize = 12.5.sp) },
                        leadingIcon = { Icon(Icons.Default.Search, null, Modifier.size(18.dp)) },
                        trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Icons.Default.Clear, "Xóa") } },
                        modifier = Modifier.fillMaxWidth()
                    )

                    if (filtered.isEmpty()) {
                        Box(Modifier.fillMaxSize(), Alignment.Center) {
                            Text(
                                when {
                                    allEntries.isEmpty() -> "Chưa có mục Ký list công nào.\nBấm \"+ Thêm\" để chụp tem hàng & ghi số công."
                                    statusTab == 0 -> "Tuyệt vời! Không còn mục nào chưa ký list công."
                                    else -> "Không tìm thấy mục phù hợp."
                                },
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                fontSize = 13.sp
                            )
                        }
                    } else {
                        LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(bottom = 20.dp)) {
                            items(filtered, key = { it.id }) { entry ->
                                val validPhotos = entry.photos.filter { it.hasAnyPhoto() }
                                val catMatch = remember(entry.materialCode, catVer) {
                                    if (entry.materialCode.isNotBlank()) MasterCatalog.find(ctx, entry.materialCode) else null
                                }
                                Card(
                                    shape = RoundedCornerShape(10.dp),
                                    colors = CardDefaults.cardColors(
                                        containerColor = if (entry.isSigned) Color(0xFFF1F8E9) else MaterialTheme.colorScheme.surfaceVariant
                                    ),
                                    border = BorderStroke(1.dp, if (entry.isSigned) Color(0xFFA5D6A7) else Color(0xFFFFB74D)),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        // Hàng 1: Badge Số công + Trạng thái ký + Đồng bộ Telegram
                                        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.weight(1f)) {
                                                Surface(shape = RoundedCornerShape(6.dp), color = Color(0xFF1565C0)) {
                                                    Text(
                                                        if (entry.containerNo.isNotBlank()) "CÔNG ${entry.containerNo}" else "CHƯA GHI CÔNG",
                                                        color = Color.White,
                                                        fontWeight = FontWeight.ExtraBold,
                                                        fontSize = 12.sp,
                                                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                                    )
                                                }
                                                Surface(
                                                    shape = RoundedCornerShape(6.dp),
                                                    color = if (entry.isSigned) Color(0xFF2E7D32) else Color(0xFFE65100)
                                                ) {
                                                    Text(
                                                        if (entry.isSigned) "✓ ĐÃ KÝ" else "CHƯA KÝ",
                                                        color = Color.White,
                                                        fontWeight = FontWeight.Bold,
                                                        fontSize = 10.5.sp,
                                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                                    )
                                                }
                                                if (entry.hasAnyPhoto()) {
                                                    Icon(
                                                        if (entry.isAllSynced()) Icons.Default.CloudDone else Icons.Default.CloudUpload,
                                                        contentDescription = null,
                                                        tint = if (entry.isAllSynced()) Color(0xFF2E7D32) else Color(0xFFEF6C00),
                                                        modifier = Modifier.size(16.dp)
                                                    )
                                                }
                                            }
                                            IconButton(onClick = { isCreatingNew = false; editingEntry = entry }, modifier = Modifier.size(28.dp)) {
                                                Icon(Icons.Default.Edit, "Sửa", modifier = Modifier.size(17.dp))
                                            }
                                            IconButton(onClick = { deletingEntry = entry }, modifier = Modifier.size(28.dp)) {
                                                Icon(Icons.Default.DeleteOutline, "Xóa", tint = Color(0xFFEF5350), modifier = Modifier.size(17.dp))
                                            }
                                        }

                                        // Hàng 2: Mã hàng (nếu có) + Huy hiệu 32 / Đồng An + Ghi chú
                                        if (entry.materialCode.isNotBlank()) {
                                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                                Text("Mã: ${entry.materialCode}", fontWeight = FontWeight.Bold, fontSize = 13.5.sp, color = Color(0xFF1B5E20))
                                                if (catMatch != null) {
                                                    val isDa = catMatch.status == "DONG_AN"
                                                    Surface(shape = RoundedCornerShape(4.dp), color = if (isDa) Color(0xFFD32F2F) else Color(0xFF2E7D32)) {
                                                        Text(
                                                            if (isDa) "⚠ ĐA" else "32",
                                                            color = Color.White,
                                                            fontSize = 9.5.sp,
                                                            fontWeight = FontWeight.ExtraBold,
                                                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                        if (entry.note.isNotBlank()) {
                                            Text("📝 ${entry.note}", fontSize = 12.5.sp, color = MaterialTheme.colorScheme.onSurface)
                                        }
                                        val timeInfo = buildList {
                                            add("Lấy: ${entry.createdLabel()}")
                                            if (entry.isSigned && entry.signedLabel().isNotEmpty()) add("Ký: ${entry.signedLabel()}")
                                            if (validPhotos.isNotEmpty()) add("${validPhotos.size} ảnh tem")
                                        }.joinToString(" • ")
                                        Text(timeInfo, fontSize = 10.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)

                                        // Hàng 3: Dải thumbnail nhiều ảnh tem hàng
                                        if (validPhotos.isNotEmpty()) {
                                            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                validPhotos.forEachIndexed { pIdx, p ->
                                                    val tBmp = remember(p.photoPath, photoVer) { loadSignBmp(p.photoPath, 220) }
                                                    Box(
                                                        Modifier.size(64.dp)
                                                            .clip(RoundedCornerShape(6.dp))
                                                            .background(Color.Black)
                                                            .clickable { viewerState = entry to pIdx },
                                                        contentAlignment = Alignment.Center
                                                    ) {
                                                        if (tBmp != null) Image(bitmap = tBmp, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                                                        else Icon(Icons.Default.Image, null, tint = Color.LightGray, modifier = Modifier.size(22.dp))
                                                        Box(Modifier.align(Alignment.TopStart).background(Color(0xAA000000), RoundedCornerShape(bottomEnd = 4.dp)).padding(horizontal = 4.dp)) {
                                                            Text("#${pIdx + 1}", color = Color.White, fontSize = 9.5.sp, fontWeight = FontWeight.Bold)
                                                        }
                                                        Box(Modifier.align(Alignment.BottomEnd).background(Color(0xAA000000), RoundedCornerShape(topStart = 4.dp)).padding(2.dp)) {
                                                            Icon(if (p.isSynced()) Icons.Default.CloudDone else Icons.Default.CloudUpload, null, tint = if (p.isSynced()) Color(0xFF69F0AE) else Color(0xFFFFD54F), modifier = Modifier.size(11.dp))
                                                        }
                                                    }
                                                }
                                            }
                                        }

                                        // Hàng 4: Các nút thao tác nhanh trên từng thẻ
                                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            Button(
                                                onClick = {
                                                    ContainerSignStore.toggleSigned(ctx, entry.id)
                                                    notice = if (!entry.isSigned) "Đã đánh dấu KÝ XONG Công ${entry.containerNo} ✓" else "Đã mở lại trạng thái Chưa ký."
                                                },
                                                colors = ButtonDefaults.buttonColors(
                                                    containerColor = if (entry.isSigned) Color(0xFF607D8B) else Color(0xFF2E7D32),
                                                    contentColor = Color.White
                                                ),
                                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                                modifier = Modifier.weight(1.15f).height(34.dp)
                                            ) {
                                                Icon(if (entry.isSigned) Icons.Default.Undo else Icons.Default.CheckCircle, null, Modifier.size(15.dp))
                                                Spacer(Modifier.width(4.dp))
                                                Text(if (entry.isSigned) "Mở lại" else "✓ Đã ký", fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                                            }
                                            OutlinedButton(
                                                onClick = { quickCamEntryId = entry.id },
                                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                                modifier = Modifier.weight(0.95f).height(34.dp)
                                            ) {
                                                Icon(Icons.Default.CameraAlt, null, Modifier.size(15.dp))
                                                Spacer(Modifier.width(3.dp))
                                                Text("+ Ảnh", fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                                            }
                                            if (validPhotos.isNotEmpty()) {
                                                OutlinedButton(
                                                    onClick = { batchShareEntries(listOf(entry), "Công ${entry.containerNo}") },
                                                    enabled = !busyShare,
                                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                                    modifier = Modifier.weight(1f).height(34.dp)
                                                ) {
                                                    Icon(Icons.Default.Share, null, Modifier.size(15.dp))
                                                    Spacer(Modifier.width(3.dp))
                                                    Text("Gửi (${validPhotos.size})", fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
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

    // Camera chụp thêm ảnh trực tiếp vào mục có sẵn
    quickCamEntryId?.let { targetId ->
        val target = allEntries.firstOrNull { it.id == targetId }
        Ship32CameraDialog(
            title = "Chụp thêm tem • Công ${target?.containerNo.orEmpty()}",
            singleShot = false,
            onPhotoCaptured = { raw ->
                scope.launch(Dispatchers.IO) {
                    val moved = ContainerSignStore.movePhotoToStore(ctx, raw)
                    PhotoStampHelper.ensurePortrait(moved)
                    withContext(Dispatchers.Main) {
                        ContainerSignStore.appendPhotos(ctx, targetId, listOf(moved))
                        photoVer++
                        notice = "Đã thêm ảnh tem vào Công ${target?.containerNo.orEmpty()}"
                    }
                }
            },
            onDismiss = { quickCamEntryId = null }
        )
    }

    // Hộp thoại Thêm / Sửa mục Ký list công
    editingEntry?.let { target ->
        EditContainerSignDialog(
            initial = target,
            isNew = isCreatingNew,
            recentContainers = remember(storeVer) { ContainerSignStore.recentContainerNumbers(ctx) },
            onSaved = { savedEntry ->
                ContainerSignStore.upsert(ctx, savedEntry)
                photoVer++
                notice = "Đã lưu mục Công ${savedEntry.containerNo} (${savedEntry.photoCount} ảnh)"
                editingEntry = null
            },
            onDismiss = { editingEntry = null }
        )
    }

    // Xác nhận xóa
    deletingEntry?.let { target ->
        AlertDialog(
            onDismissRequest = { deletingEntry = null },
            title = { Text("Xóa mục Công [${target.containerNo}]?") },
            text = { Text("Xóa ghi chú và toàn bộ ${target.photoCount} ảnh tem (đồng thời thu hồi trên Telegram nếu đã đẩy)?") },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    onClick = {
                        ContainerSignStore.delete(ctx, target.id)
                        deletingEntry = null
                        notice = "Đã xóa mục Công ${target.containerNo}"
                    }
                ) { Text("Xóa") }
            },
            dismissButton = { TextButton(onClick = { deletingEntry = null }) { Text("Hủy") } }
        )
    }

    // Cài đặt Telegram dùng chung
    if (showTgSettings) {
        var tk by remember { mutableStateOf(TelegramConfig.getBotToken(ctx)) }
        var cid by remember { mutableStateOf(TelegramConfig.getChatId(ctx)) }
        var autoSync by remember { mutableStateOf(TelegramConfig.isAutoSync(ctx)) }
        AlertDialog(
            onDismissRequest = { showTgSettings = false },
            title = { Text("Cài đặt Telegram Chung", fontSize = 16.sp, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Dùng chung 1 Bot & 1 Nhóm Telegram cho Ký list công, TT Liệu, Bấm thẻ và Backup.", fontSize = 11.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    OutlinedTextField(value = tk, onValueChange = { tk = it }, label = { Text("Bot Token") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = cid, onValueChange = { cid = it }, label = { Text("Chat ID (-100...)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                        Text("Tự đẩy ảnh lên Telegram", fontSize = 13.sp)
                        Switch(checked = autoSync, onCheckedChange = { autoSync = it })
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = tk.isNotBlank() && cid.isNotBlank(),
                    onClick = {
                        TelegramConfig.save(ctx, tk, cid)
                        TelegramConfig.setAutoSync(ctx, autoSync)
                        showTgSettings = false
                        if (autoSync) TelegramSyncManager.triggerSync(ctx)
                        notice = "Đã lưu cấu hình Telegram."
                    }
                ) { Text("Lưu") }
            },
            dismissButton = { TextButton(onClick = { showTgSettings = false }) { Text("Hủy") } }
        )
    }

    // Trình xem ảnh HD toàn màn hình (kéo zoom, xoay, chuyển ảnh trước/sau)
    viewerState?.let { (entry, startIdx) ->
        ContainerSignPhotoViewerDialog(
            entry = entry,
            initialIndex = startIdx,
            version = photoVer,
            onRotate = { p -> if (Ship32Store.rotateSavedPhoto90(p)) photoVer++ },
            onShareAll = { batchShareEntries(listOf(entry), "Công ${entry.containerNo}") },
            onDismiss = { viewerState = null }
        )
    }
}

@Composable
private fun EditContainerSignDialog(
    initial: ContainerSignEntry,
    isNew: Boolean,
    recentContainers: List<String>,
    onSaved: (ContainerSignEntry) -> Unit,
    onDismiss: () -> Unit
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var containerNo by remember { mutableStateOf(initial.containerNo) }
    var materialCode by remember { mutableStateOf(initial.materialCode) }
    var note by remember { mutableStateOf(initial.note) }
    var isSigned by remember { mutableStateOf(initial.isSigned) }
    val photos = remember { mutableStateListOf<ContainerSignPhoto>().apply { addAll(initial.photos) } }
    val tempFiles = remember { mutableListOf<String>() }
    var showCam by remember { mutableStateOf(false) }
    var ocrPhotoPath by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var imgVer by remember { mutableIntStateOf(0) }

    fun cleanupTemps() {
        tempFiles.forEach { runCatching { File(it).delete() } }
        tempFiles.clear()
    }

    val pickMulti = rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris ->
        if (uris.isNotEmpty()) {
            busy = true
            scope.launch(Dispatchers.IO) {
                val imported = uris.mapNotNull { u ->
                    ContainerSignStore.importFromUri(ctx, u).getOrNull()?.also { PhotoStampHelper.ensurePortrait(it) }
                }
                withContext(Dispatchers.Main) {
                    busy = false
                    imported.forEach { path ->
                        photos.add(ContainerSignPhoto(photoPath = path, isThumbnailOnly = false))
                        tempFiles.add(path)
                    }
                    imgVer++
                }
            }
        }
    }

    AlertDialog(
        onDismissRequest = { if (!busy) { cleanupTemps(); onDismiss() } },
        title = {
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                Text(if (isNew) "Thêm Ký List Công" else "Sửa Ký List Công", fontSize = 16.sp, fontWeight = FontWeight.Bold)
                if (photos.isNotEmpty()) {
                    Surface(shape = RoundedCornerShape(50), color = Color(0xFFE8F5E9)) {
                        Text("${photos.size} ảnh", color = Color(0xFF1B5E20), fontSize = 11.5.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp))
                    }
                }
            }
        },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = containerNo,
                    onValueChange = { containerNo = it },
                    label = { Text("Số công * (VD: 8232, 2017, 2070)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (recentContainers.isNotEmpty()) {
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        recentContainers.forEach { rc ->
                            AssistChip(
                                onClick = { containerNo = rc },
                                label = { Text("Công $rc", fontSize = 11.sp, fontWeight = FontWeight.Bold) }
                            )
                        }
                    }
                }

                // Nút chụp nhiều ảnh & chọn nhiều ảnh từ thư viện
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Button(
                        onClick = { showCam = true },
                        enabled = !busy,
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF2E7D32)),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                        modifier = Modifier.weight(1.1f)
                    ) {
                        Icon(Icons.Default.CameraAlt, null, Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(if (photos.isEmpty()) "Chụp nhiều ảnh" else "Chụp thêm", fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                    }
                    OutlinedButton(
                        onClick = { pickMulti.launch("image/*") },
                        enabled = !busy,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.PhotoLibrary, null, Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Thư viện", fontSize = 11.5.sp)
                    }
                }

                if (busy) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                        Text("Đang xử lý ảnh...", fontSize = 12.sp)
                    }
                }

                if (photos.isNotEmpty()) {
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        photos.forEachIndexed { idx, p ->
                            val tBmp = remember(p.photoPath, imgVer) { loadSignBmp(p.photoPath, 200) }
                            Box(
                                Modifier.size(68.dp).clip(RoundedCornerShape(8.dp)).background(Color.Black),
                                contentAlignment = Alignment.Center
                            ) {
                                if (tBmp != null) Image(bitmap = tBmp, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                                Box(Modifier.align(Alignment.TopStart).background(Color(0xAA000000), RoundedCornerShape(bottomEnd = 4.dp)).padding(horizontal = 4.dp)) {
                                    Text("#${idx + 1}", color = Color.White, fontSize = 9.5.sp, fontWeight = FontWeight.Bold)
                                }
                                IconButton(
                                    onClick = {
                                        val rem = photos.removeAt(idx)
                                        if (rem.photoPath in tempFiles) {
                                            rem.photoPath?.let { File(it).delete() }
                                            tempFiles.remove(rem.photoPath)
                                        }
                                    },
                                    modifier = Modifier.align(Alignment.TopEnd).size(22.dp).background(Color(0xAA000000), RoundedCornerShape(bottomStart = 6.dp))
                                ) {
                                    Icon(Icons.Default.Close, "Xóa ảnh", tint = Color(0xFFFF8A80), modifier = Modifier.size(14.dp))
                                }
                            }
                        }
                    }

                    val firstLocal = photos.firstOrNull { it.hasLocalFile() }?.photoPath
                    if (firstLocal != null) {
                        OutlinedButton(
                            onClick = { ocrPhotoPath = firstLocal },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            modifier = Modifier.fillMaxWidth().height(34.dp)
                        ) {
                            Icon(Icons.Default.DocumentScanner, null, Modifier.size(15.dp))
                            Spacer(Modifier.width(5.dp))
                            Text("Chạm lấy Mã hàng từ ảnh (OCR)", fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }

                OutlinedTextField(
                    value = materialCode,
                    onValueChange = { materialCode = it },
                    label = { Text("Mã hàng (nếu có)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                CatalogStatusBanner(rawCode = materialCode)

                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("Ghi chú (VD: QC đang kiểm, chưa kéo kho tạm...)") },
                    minLines = 2,
                    maxLines = 3,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    listOf("QC đang kiểm", "Chưa kéo kho tạm", "Lấy trước ký sau", "Nhiều tem").forEach { tag ->
                        AssistChip(
                            onClick = { note = if (note.isBlank()) tag else if (!note.contains(tag)) "${note.trim()} • $tag" else note },
                            label = { Text(tag, fontSize = 10.5.sp) }
                        )
                    }
                }

                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = !isSigned,
                        onClick = { isSigned = false },
                        label = { Text("Chưa ký (Ký sau)", fontSize = 11.5.sp, fontWeight = FontWeight.Bold) },
                        modifier = Modifier.weight(1f)
                    )
                    FilterChip(
                        selected = isSigned,
                        onClick = { isSigned = true },
                        label = { Text("✓ Đã ký list công", fontSize = 11.5.sp, fontWeight = FontWeight.Bold) },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        },
        confirmButton = {
            Button(
                enabled = !busy && (containerNo.trim().isNotEmpty() || materialCode.trim().isNotEmpty() || photos.isNotEmpty()),
                onClick = {
                    tempFiles.clear()
                    onSaved(
                        initial.copy(
                            containerNo = containerNo.trim(),
                            materialCode = materialCode.trim(),
                            note = note.trim(),
                            photos = photos.toList(),
                            isSigned = isSigned
                        )
                    )
                }
            ) { Text("Lưu (${photos.size} ảnh)") }
        },
        dismissButton = {
            TextButton(onClick = { if (!busy) { cleanupTemps(); onDismiss() } }) { Text("Hủy") }
        }
    )

    if (showCam) {
        Ship32CameraDialog(
            title = "Chụp tem • Công ${containerNo.trim()}",
            singleShot = false,
            onPhotoCaptured = { raw ->
                scope.launch(Dispatchers.IO) {
                    val moved = ContainerSignStore.movePhotoToStore(ctx, raw)
                    PhotoStampHelper.ensurePortrait(moved)
                    withContext(Dispatchers.Main) {
                        photos.add(ContainerSignPhoto(photoPath = moved, isThumbnailOnly = false))
                        tempFiles.add(moved)
                        imgVer++
                    }
                }
            },
            onDismiss = { showCam = false }
        )
    }

    ocrPhotoPath?.let { path ->
        QuickSinglePhotoOcrPicker(
            photoPath = path,
            onPickedText = { picked ->
                materialCode = MasterCatalog.normalizeCode(picked)
                ocrPhotoPath = null
            },
            onDismiss = { ocrPhotoPath = null }
        )
    }
}

@Composable
private fun QuickSinglePhotoOcrPicker(
    photoPath: String,
    onPickedText: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val bmp = remember(photoPath) {
        runCatching {
            val bd = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(photoPath, bd)
            var s = 1; while (max(bd.outWidth, bd.outHeight) / s > 1800) s *= 2
            BitmapFactory.decodeFile(photoPath, BitmapFactory.Options().apply { inSampleSize = s })
        }.getOrNull()
    }
    var boxes by remember { mutableStateOf<List<OcrBox>>(emptyList()) }
    var scanning by remember { mutableStateOf(true) }

    LaunchedEffect(bmp) {
        val b = bmp ?: run { scanning = false; return@LaunchedEffect }
        val client = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        client.process(InputImage.fromBitmap(b, 0))
            .addOnSuccessListener { vt ->
                val list = mutableListOf<OcrBox>()
                val bw = b.width.toFloat(); val bh = b.height.toFloat()
                for (bl in vt.textBlocks) for (ln in bl.lines) for (el in ln.elements) {
                    val r = el.boundingBox ?: continue
                    val t = el.text.trim()
                    if (t.isNotEmpty()) {
                        list += OcrBox(t, (r.left / bw).coerceIn(0f, 1f), (r.top / bh).coerceIn(0f, 1f), (r.right / bw).coerceIn(0f, 1f), (r.bottom / bh).coerceIn(0f, 1f))
                    }
                }
                boxes = list
                scanning = false
            }
            .addOnFailureListener { scanning = false }
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = Color.Black) {
            Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
                Row(Modifier.fillMaxWidth().background(Color(0xFF1B5E20)).padding(8.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    Text(if (scanning) "Đang nhận diện chữ trên tem..." else "Chạm vào khung chữ Mã hàng", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    IconButton(onClick = onDismiss) { Icon(Icons.Default.Close, "Đóng", tint = Color.White) }
                }
                Box(
                    Modifier.fillMaxWidth().weight(1f).pointerInput(boxes, bmp) {
                        detectTapGestures { tap ->
                            val b = bmp ?: return@detectTapGestures
                            if (boxes.isEmpty() || size.width <= 0 || size.height <= 0) return@detectTapGestures
                            val base = min(size.width / b.width.toFloat(), size.height / b.height.toFloat())
                            val dw = b.width * base; val dh = b.height * base
                            val nx = (tap.x - (size.width - dw) / 2f) / dw
                            val ny = (tap.y - (size.height - dh) / 2f) / dh
                            boxes.filter { nx in (it.left - 0.015f)..(it.right + 0.015f) && ny in (it.top - 0.015f)..(it.bottom + 0.015f) }
                                .minByOrNull { (it.right - it.left) * (it.bottom - it.top) }
                                ?.let { onPickedText(it.text) }
                        }
                    },
                    contentAlignment = Alignment.Center
                ) {
                    if (bmp != null) {
                        Image(bitmap = bmp.asImageBitmap(), contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
                        Canvas(Modifier.fillMaxSize()) {
                            val base = min(size.width / bmp.width.toFloat(), size.height / bmp.height.toFloat())
                            val dw = bmp.width * base; val dh = bmp.height * base
                            val ox = (size.width - dw) / 2f; val oy = (size.height - dh) / 2f
                            boxes.forEach { box ->
                                val tl = Offset(ox + box.left * dw, oy + box.top * dh)
                                val sz = Size((box.right - box.left) * dw, (box.bottom - box.top) * dh)
                                drawRect(Color(0x55FFEB3B), tl, sz)
                                drawRect(Color(0xFFFFD600), tl, sz, style = Stroke(2f))
                            }
                        }
                    }
                    if (scanning) CircularProgressIndicator(color = Color(0xFF00E676))
                }
            }
        }
    }
}

@Composable
private fun ContainerSignPhotoViewerDialog(
    entry: ContainerSignEntry,
    initialIndex: Int,
    version: Int,
    onRotate: (String) -> Unit,
    onShareAll: () -> Unit,
    onDismiss: () -> Unit
) {
    val ctx = LocalContext.current
    val validPhotos = remember(entry) { entry.photos.filter { it.hasAnyPhoto() } }
    if (validPhotos.isEmpty()) { LaunchedEffect(Unit) { onDismiss() }; return }
    var photoIdx by remember { mutableIntStateOf(initialIndex.coerceIn(0, validPhotos.lastIndex)) }
    val curPhoto = validPhotos[photoIdx.coerceIn(0, validPhotos.lastIndex)]
    var zoom by remember(curPhoto.id) { mutableFloatStateOf(1f) }
    var pan by remember(curPhoto.id) { mutableStateOf(Offset.Zero) }
    var boxSize by remember { mutableStateOf(IntSize.Zero) }
    var displayPath by remember(curPhoto.id, curPhoto.photoPath) { mutableStateOf(curPhoto.photoPath) }
    var loading by remember(curPhoto.id) { mutableStateOf(false) }

    LaunchedEffect(curPhoto.id, curPhoto.photoPath, curPhoto.telegramFileId) {
        if (!curPhoto.hasLocalFile() && curPhoto.isSynced()) {
            loading = true
            val res = withContext(Dispatchers.IO) { ContainerSignStore.getOriginalPhoto(ctx, entry, curPhoto) }
            loading = false
            res.onSuccess { displayPath = it.absolutePath }
        }
    }

    val bmp = remember(displayPath, version) { loadSignBmp(displayPath, 2560) }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = Color.Black) {
            Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
                Row(Modifier.fillMaxWidth().background(Color(0xFF1B5E20)).padding(6.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    Column(Modifier.padding(start = 6.dp).weight(1f)) {
                        Text("Công ${entry.containerNo.ifBlank { "?" }} • Ảnh ${photoIdx + 1}/${validPhotos.size}", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp, maxLines = 1)
                        Text(if (loading) "Đang kéo ảnh gốc từ Telegram..." else if (entry.materialCode.isNotBlank()) "Mã: ${entry.materialCode}" else "Tem hàng Ký list công", color = Color(0xFFC8E6C9), fontSize = 11.sp, maxLines = 1)
                    }
                    IconButton(onClick = onShareAll) { Icon(Icons.Default.Share, "Gửi hàng loạt", tint = Color.White) }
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
