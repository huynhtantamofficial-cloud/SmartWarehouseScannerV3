package com.smartwarehouse.scanner.ui.search

import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGestures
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Calendar
import kotlin.math.min

private fun loadGrabBmp(path: String?, maxDim: Int): ImageBitmap? {
    if (path.isNullOrBlank()) return null
    val f = File(path)
    if (!f.exists() || f.length() <= 0L) return null
    return runCatching {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, opts)
        val w = opts.outWidth.coerceAtLeast(1)
        val h = opts.outHeight.coerceAtLeast(1)
        var sample = 1
        while (w / sample > maxDim || h / sample > maxDim) sample *= 2
        BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sample })?.asImageBitmap()
    }.getOrNull()
}

@Composable
fun GrabTikTokDialog(onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val ver by GrabTikTokStore.version.collectAsState()

    var weekOffset by remember { mutableIntStateOf(0) }
    val anchorMs = remember(weekOffset) {
        Calendar.getInstance().apply { add(Calendar.WEEK_OF_YEAR, weekOffset) }.timeInMillis
    }
    val weekDays = remember(anchorMs) { WeeklyExpenseXlsxExporter.weekDaysFor(anchorMs) }
    val weekNum = weekDays.first().weekNumber
    val todayKey = remember { WeeklyExpenseXlsxExporter.formatDayKeyFromMs(System.currentTimeMillis()) }

    var selectedDayFilter by remember(weekOffset) { mutableStateOf<String?>(todayKey) }
    val allRecords = remember(ver) { GrabTikTokStore.loadAll(ctx) }
    val weekDayKeys = remember(weekDays) { weekDays.map { it.dayKey }.toSet() }
    val weekRecords = remember(allRecords, weekDayKeys) { allRecords.filter { it.dayKey in weekDayKeys } }
    val visibleRecords = remember(weekRecords, selectedDayFilter) {
        if (selectedDayFilter == null) weekRecords else weekRecords.filter { it.dayKey == selectedDayFilter }
    }

    val activeDayKey = selectedDayFilter ?: todayKey
    val activeInc = remember(visibleRecords) { visibleRecords.sumOf { it.incomeVnd() } }
    val activeExp = remember(visibleRecords) { visibleRecords.sumOf { it.expenseVnd() } }
    val activeNet = activeInc - activeExp
    val activeOrders = remember(visibleRecords) { visibleRecords.count { it.isIncome } }
    val activePhotosCount = remember(visibleRecords) { visibleRecords.sumOf { it.photoPaths.size } }

    var showEditorFlow by remember { mutableStateOf(false) }
    var editorLaunchCameraFirst by remember { mutableStateOf(true) }
    var viewingPhotoPath by remember { mutableStateOf<String?>(null) }
    var editingRecord by remember { mutableStateOf<GrabTripRecord?>(null) }
    var showExcelDialog by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf<String?>(null) }

    val grabGreen = Color(0xFF00893D)

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
                // Top Header
                Row(
                    Modifier.fillMaxWidth().background(grabGreen).padding(horizontal = 10.dp, vertical = 7.dp),
                    Arrangement.SpaceBetween,
                    Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Grab • Nhật ký Ảnh TikTok", color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("Chụp đơn, lồng tiền lên ảnh & tự xuất Excel Tuần $weekNum", color = Color(0xFFC8E6C9), fontSize = 10.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Button(
                        onClick = { showExcelDialog = true },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFFD54F), contentColor = Color.Black),
                        contentPadding = PaddingValues(horizontal = 9.dp, vertical = 0.dp),
                        modifier = Modifier.height(31.dp)
                    ) {
                        Icon(Icons.Default.TableChart, null, Modifier.size(15.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Excel Tuần", fontSize = 11.sp, fontWeight = FontWeight.ExtraBold)
                    }
                    Spacer(Modifier.width(2.dp))
                    IconButton(onClick = onDismiss, modifier = Modifier.size(30.dp)) {
                        Icon(Icons.Default.Close, "Đóng", tint = Color.White)
                    }
                }

                LazyColumn(
                    Modifier.fillMaxSize().padding(horizontal = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(top = 8.dp, bottom = 36.dp)
                ) {
                    // 1. Thẻ hành động chính: Chụp ảnh đơn + Tóm tắt Thu / Chi / Tổng kết
                    item(key = "grab_hero_card") {
                        Card(
                            shape = RoundedCornerShape(14.dp),
                            colors = CardDefaults.cardColors(containerColor = Color(0xFFE8F5E9)),
                            border = BorderStroke(1.dp, grabGreen),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(Modifier.padding(11.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                                    Text(
                                        if (selectedDayFilter == null) "📊 Tổng kết Tuần $weekNum"
                                        else if (selectedDayFilter == todayKey) "🛵 Hôm nay ($todayKey)"
                                        else "📅 Ngày $selectedDayFilter",
                                        fontWeight = FontWeight.ExtraBold,
                                        fontSize = 13.5.sp,
                                        color = Color(0xFF1B5E20)
                                    )
                                    Text("$activeOrders đơn • $activePhotosCount ảnh", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Color(0xFF2E7D32))
                                }

                                // 3 cột chuẩn y chang Excel: Cột A Thu nhập | Cột B Chi tiêu | Cột C Tổng kết
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Surface(shape = RoundedCornerShape(8.dp), color = Color.White, modifier = Modifier.weight(1f)) {
                                        Column(Modifier.padding(7.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                            Text("Thu nhập (+)", fontSize = 10.sp, color = Color.Gray)
                                            Text(MinhDecisionEngine.formatVnd(activeInc), fontSize = 12.sp, fontWeight = FontWeight.ExtraBold, color = Color(0xFF1B5E20), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        }
                                    }
                                    Surface(shape = RoundedCornerShape(8.dp), color = Color.White, modifier = Modifier.weight(1f)) {
                                        Column(Modifier.padding(7.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                            Text("Chi tiêu (−)", fontSize = 10.sp, color = Color.Gray)
                                            Text(MinhDecisionEngine.formatVnd(activeExp), fontSize = 12.sp, fontWeight = FontWeight.ExtraBold, color = Color(0xFFC62828), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        }
                                    }
                                    Surface(shape = RoundedCornerShape(8.dp), color = Color(0xFFFFF8E1), border = BorderStroke(0.7.dp, Color(0xFFFFB300)), modifier = Modifier.weight(1f)) {
                                        Column(Modifier.padding(7.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                            Text("Tổng kết", fontSize = 10.sp, color = Color(0xFFE65100), fontWeight = FontWeight.Bold)
                                            Text(
                                                MinhDecisionEngine.formatSignedVnd(activeNet),
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.ExtraBold,
                                                color = if (activeNet >= 0L) Color(0xFF0D47A1) else Color(0xFFB71C1C),
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }

                                // Nút chụp ảnh đơn siêu to & Nút chia sẻ chùm ảnh làm video TikTok
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Button(
                                        onClick = {
                                            editorLaunchCameraFirst = true
                                            showEditorFlow = true
                                        },
                                        colors = ButtonDefaults.buttonColors(containerColor = grabGreen),
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier.weight(1.35f).height(42.dp)
                                    ) {
                                        Icon(Icons.Default.CameraAlt, null, Modifier.size(18.dp))
                                        Spacer(Modifier.width(5.dp))
                                        Text("Chụp ảnh đơn / Chi", fontWeight = FontWeight.ExtraBold, fontSize = 12.5.sp)
                                    }
                                    FilledTonalButton(
                                        onClick = {
                                            editorLaunchCameraFirst = false
                                            showEditorFlow = true
                                        },
                                        shape = RoundedCornerShape(10.dp),
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                        modifier = Modifier.weight(0.75f).height(42.dp)
                                    ) {
                                        Icon(Icons.Default.PhotoLibrary, null, Modifier.size(16.dp))
                                        Spacer(Modifier.width(3.dp))
                                        Text("Thư viện", fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                                    }
                                }

                                if (activePhotosCount > 0) {
                                    OutlinedButton(
                                        onClick = {
                                            val ok = GrabTikTokStore.shareDayPhotosForTikTok(ctx, activeDayKey)
                                            if (!ok) notice = "Ngày $activeDayKey chưa có ảnh nào để chia sẻ."
                                        },
                                        border = BorderStroke(1.dp, Color(0xFF1565C0)),
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                        modifier = Modifier.fillMaxWidth().height(34.dp)
                                    ) {
                                        Icon(Icons.Default.Share, null, tint = Color(0xFF1565C0), modifier = Modifier.size(15.dp))
                                        Spacer(Modifier.width(5.dp))
                                        Text("Gửi chùm ảnh ngày $activeDayKey làm video TikTok / CapCut", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Color(0xFF1565C0))
                                    }
                                }
                            }
                        }
                    }

                    notice?.let { m ->
                        item(key = "grab_notice") {
                            Text(m, fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = Color(0xFF1565C0))
                        }
                    }

                    // 2. Điều hướng Tuần + Lọc 7 ngày trong tuần (ứng với 7 sheet Excel)
                    item(key = "grab_week_nav") {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                                OutlinedButton(
                                    onClick = { weekOffset -= 1; selectedDayFilter = null },
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                    modifier = Modifier.height(28.dp)
                                ) { Text("◀ Tuần trước", fontSize = 10.5.sp) }
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text("Tuần $weekNum (${weekDays.first().dateStr.take(5)} – ${weekDays.last().dateStr})", fontWeight = FontWeight.Bold, fontSize = 12.sp, color = Color(0xFF1B5E20))
                                    if (weekOffset != 0) {
                                        Text("Về tuần này", fontSize = 10.sp, color = Color(0xFF1565C0), fontWeight = FontWeight.Bold, modifier = Modifier.clickable { weekOffset = 0; selectedDayFilter = todayKey })
                                    }
                                }
                                OutlinedButton(
                                    onClick = { weekOffset += 1; selectedDayFilter = null },
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                    modifier = Modifier.height(28.dp)
                                ) { Text("Tuần sau ▶", fontSize = 10.5.sp) }
                            }

                            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                FilterChip(
                                    selected = selectedDayFilter == null,
                                    onClick = { selectedDayFilter = null },
                                    label = { Text("Cả tuần (${weekRecords.size})", fontSize = 11.sp, fontWeight = FontWeight.Bold) }
                                )
                                weekDays.forEach { d ->
                                    val cnt = weekRecords.count { it.dayKey == d.dayKey }
                                    FilterChip(
                                        selected = selectedDayFilter == d.dayKey,
                                        onClick = { selectedDayFilter = d.dayKey },
                                        label = {
                                            Text(
                                                "${d.shortDow} ${d.dateStr.take(5)}" + if (cnt > 0) " ($cnt)" else "",
                                                fontSize = 11.sp,
                                                fontWeight = if (d.dayKey == todayKey) FontWeight.ExtraBold else FontWeight.Normal
                                            )
                                        }
                                    )
                                }
                            }
                        }
                    }

                    // 3. Danh sách ảnh & đơn trong ngày/tuần
                    if (visibleRecords.isEmpty()) {
                        item(key = "grab_empty") {
                            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant), modifier = Modifier.fillMaxWidth()) {
                                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text("Chưa có đơn / ảnh nào ở mục này.", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                    Text("Bấm 'Chụp ảnh đơn / Chi' ở trên → lồng số tiền trực tiếp lên ảnh → app tự lưu vào album Pictures/GrabTikTok/$todayKey để làm TikTok và tự xuất file Excel 8 sheet!", fontSize = 11.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    } else {
                        items(visibleRecords, key = { it.id }) { rec ->
                            val thumbPath = rec.photoPaths.firstOrNull()
                            val thumbBmp = remember(thumbPath) { loadGrabBmp(thumbPath, 240) }
                            Card(
                                shape = RoundedCornerShape(11.dp),
                                colors = CardDefaults.cardColors(
                                    containerColor = if (rec.isIncome) Color(0xFFF1F8E9) else Color(0xFFFFF3E0)
                                ),
                                border = BorderStroke(0.7.dp, if (rec.isIncome) Color(0xFF66BB6A) else Color(0xFFFFB74D)),
                                modifier = Modifier.fillMaxWidth().clickable {
                                    if (thumbPath != null) viewingPhotoPath = thumbPath
                                    else editingRecord = rec
                                }
                            ) {
                                Row(
                                    Modifier.fillMaxWidth().padding(8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(9.dp)
                                ) {
                                    if (thumbBmp != null) {
                                        Box(Modifier.size(64.dp).clip(RoundedCornerShape(8.dp)).background(Color.Black)) {
                                            Image(thumbBmp, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                                            if (rec.photoPaths.size > 1) {
                                                Surface(color = Color(0xAA000000), shape = RoundedCornerShape(4.dp), modifier = Modifier.align(Alignment.BottomEnd).padding(2.dp)) {
                                                    Text("+${rec.photoPaths.size - 1}", color = Color.White, fontSize = 9.5.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 4.dp))
                                                }
                                            }
                                        }
                                    } else {
                                        Box(
                                            Modifier.size(56.dp).clip(RoundedCornerShape(8.dp)).background(if (rec.isIncome) Color(0xFFC8E6C9) else Color(0xFFFFE0B2)),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(if (rec.isIncome) Icons.Default.Payments else Icons.Default.LocalShipping, null, tint = if (rec.isIncome) Color(0xFF1B5E20) else Color(0xFFE65100))
                                        }
                                    }

                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text("${rec.timeLabel} • ${rec.dateLabel}", fontSize = 10.5.sp, color = Color.Gray, fontWeight = FontWeight.SemiBold)
                                        Text(rec.caption.ifBlank { if (rec.isIncome) "Đơn Grab" else "Chi tiêu" }, fontSize = 13.5.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                        if (rec.location.isNotBlank()) {
                                            Text("📍 ${rec.location}", fontSize = 10.5.sp, color = Color.DarkGray, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        }
                                    }

                                    Column(horizontalAlignment = Alignment.End) {
                                        Text(
                                            MinhDecisionEngine.formatSignedVnd(rec.signedVnd()),
                                            fontWeight = FontWeight.ExtraBold,
                                            fontSize = 13.5.sp,
                                            color = if (rec.isIncome) Color(0xFF1B5E20) else Color(0xFFC62828)
                                        )
                                        Row {
                                            IconButton(onClick = { editingRecord = rec }, modifier = Modifier.size(28.dp)) {
                                                Icon(Icons.Default.Edit, "Sửa", modifier = Modifier.size(16.dp))
                                            }
                                            IconButton(onClick = {
                                                GrabTikTokStore.deleteRecord(ctx, rec.id)
                                                notice = "Đã xóa & cập nhật lại file Excel tuần!"
                                            }, modifier = Modifier.size(28.dp)) {
                                                Icon(Icons.Default.DeleteOutline, "Xóa", tint = Color(0xFFE53935), modifier = Modifier.size(17.dp))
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

    // ---- Luồng Chụp & Sửa chữ trực tiếp trên ảnh Grab/TikTok ----
    if (showEditorFlow) {
        GrabPhotoEditorDialog(
            openCameraImmediately = editorLaunchCameraFirst,
            onSaved = { rec, excelPath ->
                showEditorFlow = false
                selectedDayFilter = rec.dayKey
                notice = if (excelPath != null) {
                    "✓ Đã lưu ảnh vào Album Pictures/GrabTikTok/${rec.dayKey} & tự cập nhật $excelPath!"
                } else {
                    "✓ Đã lưu đơn ${MinhDecisionEngine.formatSignedVnd(rec.signedVnd())}!"
                }
            },
            onDismiss = { showEditorFlow = false }
        )
    }

    // ---- Xem phóng to ảnh đã đóng dấu ----
    viewingPhotoPath?.let { path ->
        val bmp = remember(path) { loadGrabBmp(path, 2000) }
        Dialog(onDismissRequest = { viewingPhotoPath = null }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            Box(Modifier.fillMaxSize().background(Color.Black).clickable { viewingPhotoPath = null }, contentAlignment = Alignment.Center) {
                if (bmp != null) {
                    Image(bmp, null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
                }
                IconButton(
                    onClick = { viewingPhotoPath = null },
                    modifier = Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(12.dp)
                ) {
                    Icon(Icons.Default.Close, "Đóng", tint = Color.White)
                }
            }
        }
    }

    // ---- Sửa nhanh tiền / ghi chú của 1 bản ghi ----
    editingRecord?.let { target ->
        var eInc by remember(target) { mutableStateOf(target.isIncome) }
        var eAmt by remember(target) { mutableStateOf(target.amountVnd.toString()) }
        var eCap by remember(target) { mutableStateOf(target.caption) }
        AlertDialog(
            onDismissRequest = { editingRecord = null },
            title = { Text("Sửa thông tin đơn / chi tiêu", fontSize = 16.sp, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = eInc, onClick = { eInc = true }, label = { Text("+ Thu nhập", fontWeight = FontWeight.Bold) }, modifier = Modifier.weight(1f))
                        FilterChip(selected = !eInc, onClick = { eInc = false }, label = { Text("− Chi tiêu", fontWeight = FontWeight.Bold) }, modifier = Modifier.weight(1f))
                    }
                    OutlinedTextField(value = eAmt, onValueChange = { eAmt = it }, label = { Text("Số tiền (VD: 25k, 35000)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = eCap, onValueChange = { eCap = it }, label = { Text("Ghi chú / Tên đơn") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                }
            },
            confirmButton = {
                Button(onClick = {
                    val amt = DailyDiaryStore.parseMoneyVnd(eAmt)
                    GrabTikTokStore.updateRecord(ctx, target.copy(isIncome = eInc, amountVnd = amt, caption = eCap.trim()))
                    notice = "✓ Đã cập nhật & đồng bộ lại Excel tuần!"
                    editingRecord = null
                }) { Text("Lưu") }
            },
            dismissButton = { TextButton(onClick = { editingRecord = null }) { Text("Hủy") } }
        )
    }

    // ---- Xuất / Mở / Chia sẻ File Excel Tuần 8 Sheet ----
    if (showExcelDialog) {
        var exporting by remember { mutableStateOf(false) }
        var exportPath by remember { mutableStateOf<String?>(null) }
        var exportFile by remember { mutableStateOf<File?>(null) }
        var exportErr by remember { mutableStateOf<String?>(null) }

        AlertDialog(
            onDismissRequest = { if (!exporting) showExcelDialog = false },
            title = {
                Column {
                    Text("📊 Excel Chạy Grab Tuần $weekNum (.xlsx)", fontSize = 15.5.sp, fontWeight = FontWeight.ExtraBold, color = grabGreen)
                    Text("7 sheet ngày + Sheet 8 Tổng kết cả tuần", fontSize = 11.5.sp, color = Color.Gray)
                }
            },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFFE8F5E9)), modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text("Cấu trúc từng Sheet ngày:", fontWeight = FontWeight.Bold, fontSize = 12.sp, color = Color(0xFF1B5E20))
                            Text("• Cột A: Thu nhập (+) • Cột B: Chi tiêu (−) • Cột C: Tổng kết cộng dồn (tự tính công thức)", fontSize = 11.sp)
                            Text("• Cột D: Ghi chú / Đơn • Cột E: Ngày & Giờ • Cột F: Số ảnh", fontSize = 11.sp)
                            Text("• Sheet 8 [TongKet_Tuan$weekNum]: Tự cộng tổng Thu, Chi, Tổng kết ròng cả 7 ngày!", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Color(0xFF004D40))
                        }
                    }
                    exportPath?.let { p ->
                        Card(colors = CardDefaults.cardColors(containerColor = Color(0xFFE3F2FD)), modifier = Modifier.fillMaxWidth()) {
                            Text("✓ Đã xuất file:\n$p", fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = Color(0xFF0D47A1), modifier = Modifier.padding(8.dp))
                        }
                    }
                    exportErr?.let { e -> Text("Lỗi: $e", color = Color(0xFFC62828), fontSize = 11.5.sp, fontWeight = FontWeight.Bold) }
                }
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (exportFile != null) {
                        Button(
                            onClick = { GrabTikTokStore.shareExcelFile(ctx, exportFile!!) },
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1565C0))
                        ) {
                            Icon(Icons.Default.Share, null, Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Mở / Gửi", fontSize = 12.sp)
                        }
                    }
                    Button(
                        enabled = !exporting,
                        onClick = {
                            exporting = true
                            exportErr = null
                            scope.launch(Dispatchers.IO) {
                                val res = GrabTikTokStore.exportWeeklyExcel(ctx, anchorMs)
                                withContext(Dispatchers.Main) {
                                    exporting = false
                                    res.onSuccess { (p, f) ->
                                        exportPath = p
                                        exportFile = f
                                    }.onFailure { e -> exportErr = e.message }
                                }
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = grabGreen)
                    ) {
                        Text(if (exporting) "Đang xuất..." else "Xuất .xlsx", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
            },
            dismissButton = { TextButton(enabled = !exporting, onClick = { showExcelDialog = false }) { Text("Đóng") } }
        )
    }
}

@Composable
private fun GrabPhotoEditorDialog(
    openCameraImmediately: Boolean,
    onSaved: (GrabTripRecord, String?) -> Unit,
    onDismiss: () -> Unit
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current

    val createdMs = remember { System.currentTimeMillis() }
    val todayKey = remember { WeeklyExpenseXlsxExporter.formatDayKeyFromMs(createdMs) }
    val (priorInc, priorExp, priorOrders) = remember(todayKey) { GrabTikTokStore.dayTotals(ctx, todayKey) }
    val priorNet = priorInc - priorExp

    var showCamera by remember { mutableStateOf(openCameraImmediately) }
    val tempPhotos = remember { mutableStateListOf<String>() }
    var selectedIdx by remember { mutableIntStateOf(0) }
    var imgVer by remember { mutableIntStateOf(0) }

    // Mặc định là Thu nhập (+) cho tài xế Grab, tự gợi ý tên "Đơn #N"
    var isIncome by remember { mutableStateOf(true) }
    var amountText by remember { mutableStateOf("") }
    var captionText by remember { mutableStateOf("Đơn #${priorOrders + 1}") }

    // Công tắc bật/tắt thông tin lồng lên ảnh TikTok (MẶC ĐỊNH TẮT VỊ TRÍ!)
    var showRunningTotalOnPhoto by remember { mutableStateOf(true) }
    var showDateTimeOnPhoto by remember { mutableStateOf(true) }
    var includeLocation by remember { mutableStateOf(false) } // TẮT MẶC ĐỊNH theo yêu cầu
    var locationText by remember { mutableStateOf("") }
    var loadingLoc by remember { mutableStateOf(false) }
    var autoExportExcel by remember { mutableStateOf(true) }
    var stampAllPhotos by remember { mutableStateOf(true) }

    // Kiểu chữ nổi bật dễ đọc cho TikTok
    var xFrac by remember { mutableFloatStateOf(0.05f) }
    var yFrac by remember { mutableFloatStateOf(0.70f) }
    var sizeScale by remember { mutableFloatStateOf(1.05f) }
    var fontIdx by remember { mutableIntStateOf(0) }
    var colorIdx by remember { mutableIntStateOf(1) } // 0=Trắng, 1=Vàng nổi TikTok, 2=Xanh Grab, 3=Đen
    var withDarkBg by remember { mutableStateOf(true) }
    var previewBoxSize by remember { mutableStateOf(IntSize.Zero) }
    var saving by remember { mutableStateOf(false) }

    val colorNames = listOf("Trắng", "Vàng nổi", "Xanh lá", "Đen")
    val composeColors = listOf(Color.White, Color(0xFFFFEB3B), Color(0xFF00E676), Color.Black)
    val androidColors = listOf(android.graphics.Color.WHITE, 0xFFFFEB3B.toInt(), 0xFF00E676.toInt(), android.graphics.Color.BLACK)
    val fontNames = listOf("Mặc định", "Cổ điển", "Máy chữ", "Nghiêng")

    val activeComposeColor = composeColors[colorIdx]
    val activeAndroidColor = androidColors[colorIdx]
    val activeShadowColor = if (colorIdx == 3) Color.White else Color.Black
    val activeFontFamily = when (fontIdx) {
        1, 3 -> FontFamily.Serif
        2 -> FontFamily.Monospace
        else -> FontFamily.SansSerif
    }
    val activeFontStyle = if (fontIdx == 3) FontStyle.Italic else FontStyle.Normal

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

    // Tự mở thư viện nếu người dùng bấm nút "Thư viện" từ màn hình chính
    LaunchedEffect(openCameraImmediately) {
        if (!openCameraImmediately) {
            pickGallery.launch("image/*")
        }
    }

    fun cleanupTemps() {
        tempPhotos.forEach { runCatching { File(it).delete() } }
        tempPhotos.clear()
    }

    fun fetchLocationIfRequested() {
        loadingLoc = true
        scope.launch(Dispatchers.IO) {
            val shortList = PersonalExpenseStore.fetchShortLocations(ctx)
            withContext(Dispatchers.Main) {
                loadingLoc = false
                if (shortList.isNotEmpty()) locationText = shortList.first()
            }
        }
    }

    val parsedMag = remember(amountText) { DailyDiaryStore.parseMoneyVnd(amountText) }
    val curSigned = if (parsedMag == 0L) 0L else if (isIncome) parsedMag else -parsedMag
    val runningNet = priorNet + curSigned

    val mainLine = remember(captionText, curSigned) {
        val c = captionText.trim()
        val mStr = if (curSigned != 0L) MinhDecisionEngine.formatSignedVnd(curSigned) else ""
        when {
            c.isNotEmpty() && mStr.isNotEmpty() -> "$c • $mStr"
            mStr.isNotEmpty() -> mStr
            else -> c
        }
    }
    val runningTotalLine = remember(showRunningTotalOnPhoto, curSigned, runningNet) {
        if (!showRunningTotalOnPhoto) ""
        else "Tổng kết hôm nay: ${MinhDecisionEngine.formatSignedVnd(runningNet)}"
    }
    val dateTimeLine = remember(showDateTimeOnPhoto, createdMs) {
        if (!showDateTimeOnPhoto) "" else ship32Fmt(createdMs, "HH:mm • dd/MM/yyyy")
    }
    val addrLine = if (includeLocation) locationText.trim() else ""
    val hasAnyStamp = mainLine.isNotBlank() || runningTotalLine.isNotBlank() || dateTimeLine.isNotBlank() || addrLine.isNotBlank()

    if (showCamera) {
        Ship32CameraDialog(
            title = "Chụp ảnh Grab / TikTok (${tempPhotos.size} ảnh) • Đóng để điền tiền",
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

    val grabGreen = Color(0xFF00893D)

    Dialog(onDismissRequest = { if (!saving) { cleanupTemps(); onDismiss() } }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding()) {
                val canSave = !saving && (tempPhotos.isNotEmpty() || parsedMag > 0L || captionText.isNotBlank())
                fun triggerSave() {
                    if (!canSave) return
                    saving = true
                    scope.launch(Dispatchers.IO) {
                        val (rec, excelPath) = GrabTikTokStore.commitNewRecord(
                            ctx = ctx,
                            tempPhotoPaths = tempPhotos.toList(),
                            mainLine = mainLine,
                            runningTotalLine = runningTotalLine,
                            dateTimeLine = dateTimeLine,
                            addressLine = addrLine,
                            xFrac = xFrac,
                            yFrac = yFrac,
                            sizeScale = sizeScale,
                            fontIdx = fontIdx,
                            textColorArgb = activeAndroidColor,
                            withDarkBg = withDarkBg,
                            stampAllPhotos = stampAllPhotos,
                            selectedPhotoIndex = selectedIdx,
                            isIncome = isIncome,
                            amountVnd = parsedMag,
                            caption = captionText,
                            location = addrLine,
                            autoExportExcel = autoExportExcel,
                            timestampMs = createdMs
                        )
                        withContext(Dispatchers.Main) {
                            saving = false
                            tempPhotos.clear()
                            onSaved(rec, excelPath)
                        }
                    }
                }

                // Top Bar
                Row(
                    Modifier.fillMaxWidth().background(grabGreen).padding(horizontal = 8.dp, vertical = 6.dp),
                    Arrangement.SpaceBetween,
                    Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Sửa ảnh đơn & Lưu Excel", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                        Text("Kéo chữ trực tiếp trên ảnh • Lưu vào Album TikTok", color = Color(0xFFC8E6C9), fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Button(
                        enabled = canSave,
                        onClick = { triggerSave() },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFFD54F), contentColor = Color.Black),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                        modifier = Modifier.height(32.dp)
                    ) {
                        Text(if (saving) "Đang lưu..." else "✓ Lưu", fontWeight = FontWeight.ExtraBold, fontSize = 12.sp)
                    }
                    Spacer(Modifier.width(4.dp))
                    IconButton(onClick = { if (!saving) { cleanupTemps(); onDismiss() } }, modifier = Modifier.size(30.dp)) {
                        Icon(Icons.Default.Close, "Hủy", tint = Color.White)
                    }
                }

                // Khung xem trước ảnh + kéo chữ trực tiếp
                val curPath = tempPhotos.getOrNull(selectedIdx)
                val curBmp = produceState<ImageBitmap?>(initialValue = null, curPath, imgVer) {
                    value = withContext(Dispatchers.IO) { loadGrabBmp(curPath, 1400) }
                }.value

                Box(
                    Modifier.fillMaxWidth().height(250.dp).background(Color.Black).clipToBounds()
                        .onSizeChanged { if (it != previewBoxSize) previewBoxSize = it },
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

                        Image(curBmp, null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())

                        if (hasAnyStamp && previewBoxSize.width > 0 && previewBoxSize.height > 0) {
                            val maxW = with(density) { (dispW * 0.90f).toDp() }
                            val shadow = Shadow(color = activeShadowColor, offset = Offset(1.5f, 1.5f), blurRadius = 4f)
                            Box(
                                Modifier.align(Alignment.TopStart)
                                    .offset { IntOffset((ox + xFrac * dispW).toInt(), (oy + yFrac * dispH).toInt()) }
                                    .widthIn(max = maxW)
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
                                        if (withDarkBg) Modifier.background(
                                            if (colorIdx == 3) Color.White.copy(alpha = 0.75f) else Color.Black.copy(alpha = 0.60f),
                                            RoundedCornerShape(6.dp)
                                        ) else Modifier
                                    )
                                    .padding(horizontal = 7.dp, vertical = 4.dp)
                            ) {
                                Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                                    if (mainLine.isNotBlank()) {
                                        Text(mainLine, color = activeComposeColor, fontSize = (13.5f * sizeScale).sp, fontWeight = FontWeight.ExtraBold, fontFamily = activeFontFamily, fontStyle = activeFontStyle, style = TextStyle(shadow = shadow), maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    }
                                    if (runningTotalLine.isNotBlank()) {
                                        Text(runningTotalLine, color = activeComposeColor.copy(alpha = 0.95f), fontSize = (10.8f * sizeScale).sp, fontWeight = FontWeight.Bold, fontFamily = activeFontFamily, fontStyle = activeFontStyle, style = TextStyle(shadow = shadow), maxLines = 1)
                                    }
                                    if (dateTimeLine.isNotBlank()) {
                                        Text(dateTimeLine, color = activeComposeColor.copy(alpha = 0.90f), fontSize = (9.5f * sizeScale).sp, fontFamily = activeFontFamily, fontStyle = activeFontStyle, style = TextStyle(shadow = shadow), maxLines = 1)
                                    }
                                    if (addrLine.isNotBlank()) {
                                        Text(addrLine, color = activeComposeColor.copy(alpha = 0.90f), fontSize = (9.5f * sizeScale).sp, fontFamily = activeFontFamily, fontStyle = activeFontStyle, style = TextStyle(shadow = shadow), maxLines = 2)
                                    }
                                }
                            }
                        }

                        // Nút Xoay / Xóa ảnh
                        Row(Modifier.align(Alignment.TopEnd).padding(6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Surface(onClick = { if (curPath != null && Ship32Store.rotateSavedPhoto90(curPath)) imgVer++ }, shape = RoundedCornerShape(6.dp), color = Color(0xAA000000)) {
                                Icon(Icons.Default.RotateRight, "Xoay", tint = Color.White, modifier = Modifier.padding(6.dp).size(18.dp))
                            }
                            Surface(onClick = {
                                val rem = tempPhotos.removeAt(selectedIdx)
                                runCatching { File(rem).delete() }
                                selectedIdx = selectedIdx.coerceAtMost((tempPhotos.size - 1).coerceAtLeast(0))
                            }, shape = RoundedCornerShape(6.dp), color = Color(0xAAC62828)) {
                                Icon(Icons.Default.Delete, "Xóa ảnh", tint = Color.White, modifier = Modifier.padding(6.dp).size(18.dp))
                            }
                        }
                    } else {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Chưa có ảnh — chụp đơn ngay hoặc lưu tiền không ảnh", color = Color.LightGray, fontSize = 12.sp)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(onClick = { showCamera = true }, colors = ButtonDefaults.buttonColors(containerColor = grabGreen)) {
                                    Icon(Icons.Default.CameraAlt, null, Modifier.size(16.dp)); Spacer(Modifier.width(4.dp)); Text("Chụp ảnh")
                                }
                                OutlinedButton(onClick = { pickGallery.launch("image/*") }) { Text("Thư viện", color = Color.White) }
                            }
                        }
                    }
                }

                // Form chỉnh chữ, tiền, bật/tắt vị trí & kiểu chữ TikTok
                Column(
                    Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    // Chụp thêm / Chọn thêm ảnh nếu đã có ảnh
                    if (tempPhotos.isNotEmpty()) {
                        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            OutlinedButton(onClick = { showCamera = true }, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp), modifier = Modifier.height(30.dp)) {
                                Icon(Icons.Default.AddAPhoto, null, Modifier.size(14.dp)); Spacer(Modifier.width(4.dp)); Text("Chụp thêm", fontSize = 11.sp)
                            }
                            OutlinedButton(onClick = { pickGallery.launch("image/*") }, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp), modifier = Modifier.height(30.dp)) {
                                Text("+ Thư viện", fontSize = 11.sp)
                            }
                            tempPhotos.forEachIndexed { idx, _ ->
                                FilterChip(selected = idx == selectedIdx, onClick = { selectedIdx = idx }, label = { Text("Ảnh ${idx + 1}", fontSize = 10.5.sp) })
                            }
                        }
                    }

                    // Chọn Thu nhập (Đơn) hoặc Chi tiêu + Số tiền
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Button(
                            onClick = {
                                isIncome = true
                                if (captionText.isBlank() || captionText in listOf("Đổ xăng", "Ăn uống", "Uống nước")) {
                                    captionText = "Đơn #${priorOrders + 1}"
                                }
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (isIncome) grabGreen else Color(0xFFE0E0E0),
                                contentColor = if (isIncome) Color.White else Color.DarkGray
                            ),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                            modifier = Modifier.height(46.dp)
                        ) { Text("+ Thu đơn", fontWeight = FontWeight.ExtraBold, fontSize = 12.sp) }

                        Button(
                            onClick = {
                                isIncome = false
                                if (captionText.startsWith("Đơn #")) captionText = "Đổ xăng"
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (!isIncome) Color(0xFFC62828) else Color(0xFFE0E0E0),
                                contentColor = if (!isIncome) Color.White else Color.DarkGray
                            ),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                            modifier = Modifier.height(46.dp)
                        ) { Text("− Chi tiêu", fontWeight = FontWeight.ExtraBold, fontSize = 12.sp) }

                        OutlinedTextField(
                            value = amountText,
                            onValueChange = { amountText = it },
                            singleLine = true,
                            label = { Text("Số tiền (VD: 25k)", fontSize = 11.sp) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text),
                            modifier = Modifier.weight(1f)
                        )
                    }

                    // Dải chọn nhanh tiền
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        val quickAmts = if (isIncome) listOf("15k", "18k", "22k", "25k", "30k", "40k", "50k", "80k")
                        else listOf("15k", "20k", "30k", "40k", "50k", "70k", "100k")
                        quickAmts.forEach { q ->
                            AssistChip(onClick = { amountText = q }, label = { Text(q, fontSize = 11.sp, fontWeight = FontWeight.Bold) })
                        }
                    }

                    // Chữ điền trực tiếp lên ảnh
                    OutlinedTextField(
                        value = captionText,
                        onValueChange = { captionText = it },
                        singleLine = true,
                        label = { Text("Chữ hiện lên ảnh & Excel (tự sửa trực tiếp)", fontSize = 11.sp) },
                        modifier = Modifier.fillMaxWidth()
                    )

                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        val chips = if (isIncome) listOf("Đơn #${priorOrders + 1}", "Đơn đồ ăn", "Đơn giao hàng", "Chở khách", "Khách tip", "Thưởng Grab")
                        else listOf("Đổ xăng", "Ăn trưa", "Uống nước", "Gửi xe", "Sửa xe", "Nạp ví")
                        chips.forEach { c ->
                            AssistChip(onClick = { captionText = c }, label = { Text(c, fontSize = 10.5.sp) })
                        }
                    }

                    // Công tắc Bật / Tắt từng thành phần lồng ảnh (Kèm công tắc Tắt/Bật vị trí!)
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant), modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                                Text("Hiện Tổng kết hôm nay trên ảnh", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                Switch(checked = showRunningTotalOnPhoto, onCheckedChange = { showRunningTotalOnPhoto = it })
                            }
                            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                                Text("Hiện Ngày & Giờ trên ảnh", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                Switch(checked = showDateTimeOnPhoto, onCheckedChange = { showDateTimeOnPhoto = it })
                            }
                            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                                Text("Kèm Vị trí GPS trên ảnh (mặc định tắt)", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                Switch(
                                    checked = includeLocation,
                                    onCheckedChange = { on ->
                                        includeLocation = on
                                        if (on && locationText.isBlank()) fetchLocationIfRequested()
                                    }
                                )
                            }
                            if (includeLocation) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                    OutlinedTextField(
                                        value = locationText,
                                        onValueChange = { locationText = it },
                                        singleLine = true,
                                        label = { Text("Vị trí ngắn gọn", fontSize = 10.5.sp) },
                                        modifier = Modifier.weight(1f)
                                    )
                                    FilledTonalIconButton(onClick = { fetchLocationIfRequested() }, modifier = Modifier.size(40.dp)) {
                                        if (loadingLoc) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                                        else Icon(Icons.Default.MyLocation, "Lấy GPS")
                                    }
                                }
                            }
                            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                                Text("Tự động xuất cập nhật Excel Tuần", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                Switch(checked = autoExportExcel, onCheckedChange = { autoExportExcel = it })
                            }
                        }
                    }

                    // Chọn Màu, Font, Nền mờ, Cỡ chữ
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                        colorNames.forEachIndexed { idx, nm ->
                            FilterChip(selected = colorIdx == idx, onClick = { colorIdx = idx }, label = { Text(nm, fontSize = 10.5.sp) })
                        }
                        FilterChip(selected = withDarkBg, onClick = { withDarkBg = !withDarkBg }, label = { Text("Nền mờ", fontSize = 10.5.sp) })
                    }
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                        fontNames.forEachIndexed { idx, nm ->
                            FilterChip(selected = fontIdx == idx, onClick = { fontIdx = idx }, label = { Text(nm, fontSize = 10.5.sp) })
                        }
                    }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("Cỡ chữ", fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.width(8.dp))
                        Slider(value = sizeScale, onValueChange = { sizeScale = it }, valueRange = 0.7f..1.6f, modifier = Modifier.weight(1f))
                    }

                    Button(
                        enabled = canSave,
                        onClick = { triggerSave() },
                        colors = ButtonDefaults.buttonColors(containerColor = grabGreen),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth().height(44.dp)
                    ) {
                        Icon(Icons.Default.Save, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (saving) "Đang lưu ảnh & xuất Excel..." else "✓ Lưu ảnh TikTok & Xuất Excel ngay", fontWeight = FontWeight.ExtraBold, fontSize = 13.sp)
                    }
                    Spacer(Modifier.height(20.dp))
                }
            }
        }
    }
}
