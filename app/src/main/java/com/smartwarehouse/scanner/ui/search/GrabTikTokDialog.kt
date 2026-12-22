package com.smartwarehouse.scanner.ui.search

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.Manifest
import android.graphics.BitmapFactory
import android.os.Build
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
    val gpsVer by GrabGpsFuelStore.version.collectAsState()
    val isGpsTracking by GrabGpsFuelStore.isTrackingRunning.collectAsState()

    var weekOffset by remember { mutableIntStateOf(0) }
    val anchorMs = remember(weekOffset) {
        Calendar.getInstance().apply { add(Calendar.WEEK_OF_YEAR, weekOffset) }.timeInMillis
    }
    val weekDays = remember(anchorMs) { WeeklyExpenseXlsxExporter.weekDaysFor(anchorMs) }
    val weekNum = weekDays.first().weekNumber
    val todayKey = remember { WeeklyExpenseXlsxExporter.formatDayKeyFromMs(System.currentTimeMillis()) }

    var selectedDayFilter by remember(weekOffset) { mutableStateOf<String?>(todayKey) }
    val prefs = remember(ver) { GrabTikTokStore.loadPrefs(ctx) }
    val allRecords = remember(ver) { GrabTikTokStore.loadAll(ctx) }
    val weekDayKeys = remember(weekDays) { weekDays.map { it.dayKey }.toSet() }
    val weekRecords = remember(allRecords, weekDayKeys) { allRecords.filter { it.dayKey in weekDayKeys } }
    val visibleRecords = remember(weekRecords, selectedDayFilter) {
        if (selectedDayFilter == null) weekRecords else weekRecords.filter { it.dayKey == selectedDayFilter }
    }

    val activeDayKey = selectedDayFilter ?: todayKey
    val activeDateStr = remember(weekDays, activeDayKey) {
        weekDays.firstOrNull { it.dayKey == activeDayKey }?.dateStr ?: ship32Fmt(System.currentTimeMillis(), "dd/MM/yyyy")
    }
    val activeInc = remember(visibleRecords) { visibleRecords.sumOf { it.incomeVnd() } }
    val activeExp = remember(visibleRecords) { visibleRecords.sumOf { it.expenseVnd() } }
    val activeNet = activeInc - activeExp
    val activeOrders = remember(visibleRecords) { visibleRecords.count { it.isIncome } }
    val activePhotosCount = remember(visibleRecords) { visibleRecords.sumOf { it.photoPaths.size } }

    // File Ảnh Tổng Kết riêng của ngày đang xem (ẩn trong app, không lộ ra Thư viện tổng)
    val summaryFile = remember(ver, activeDayKey) { GrabTikTokStore.summaryPhotoFile(ctx, activeDayKey) }
    val summaryExists = summaryFile.exists() && summaryFile.length() > 0L
    val summaryThumbBmp = remember(ver, activeDayKey, summaryExists) {
        if (summaryExists) loadGrabBmp(summaryFile.absolutePath, 420) else null
    }

    var showEditorFlow by remember { mutableStateOf(false) }
    var editorLaunchCameraFirst by remember { mutableStateOf(true) }
    var editorDefaultIncome by remember { mutableStateOf(true) }
    var viewingPhotoPath by remember { mutableStateOf<String?>(null) }
    var editingRecord by remember { mutableStateOf<GrabTripRecord?>(null) }
    var showExcelDialog by remember { mutableStateOf(false) }
    var showTargetAndMottoDialog by remember { mutableStateOf(false) }
    var showFuelGpsDialog by remember { mutableStateOf(false) }
    var generatingSummary by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf<String?>(null) }

    val activeDayTrack = remember(gpsVer, activeDayKey) { GrabGpsFuelStore.getDayTrack(ctx, activeDayKey) }
    val activeFuelEff = remember(gpsVer, activeDayKey) { GrabGpsFuelStore.getEfficiencySummary(ctx, activeDayKey) }

    val gpsPermLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { res ->
        val grantedLoc = res[Manifest.permission.ACCESS_FINE_LOCATION] == true || res[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        if (grantedLoc || GrabGpsTrackingService.hasLocationPermission(ctx)) {
            GrabGpsTrackingService.start(ctx)
            notice = "🛰️ Đã bật đo km GPS chạy ngầm theo đường đi thực tế!"
        } else {
            notice = "Chưa cấp quyền Vị trí (GPS) nên chưa thể đo km chạy ngầm."
        }
    }

    fun toggleGpsTracking(enable: Boolean) {
        if (!enable) {
            GrabGpsTrackingService.stop(ctx)
            notice = "Đã tắt đo km GPS chạy ngầm."
            return
        }
        val perms = mutableListOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
        if (Build.VERSION.SDK_INT >= 33) perms += "android.permission.POST_NOTIFICATIONS"
        if (GrabGpsTrackingService.hasLocationPermission(ctx) && DisciplineReminderManager.hasNotificationPermission(ctx)) {
            GrabGpsTrackingService.start(ctx)
            notice = "🛰️ Đã bật đo km GPS chạy ngầm theo đường đi thực tế!"
        } else {
            gpsPermLauncher.launch(perms.toTypedArray())
        }
    }

    val grabGreen = Color(0xFF00893D)

    fun refreshSummaryImage(openViewerAfter: Boolean = false) {
        generatingSummary = true
        scope.launch(Dispatchers.IO) {
            val res = GrabTikTokStore.generateDailySummaryImage(ctx, activeDayKey, activeDateStr)
            withContext(Dispatchers.Main) {
                generatingSummary = false
                res.onSuccess { f ->
                    notice = "✓ Đã chốt Tấm Ảnh Tổng Kết ngày $activeDateStr (ẩn khỏi Thư viện máy)!"
                    if (openViewerAfter) viewingPhotoPath = f.absolutePath
                }.onFailure { e ->
                    notice = "Lỗi tạo ảnh tổng kết: ${e.message}"
                }
            }
        }
    }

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
                        Text("Grab • Ảnh TikTok (Ẩn thư viện)", color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 14.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("🔒 Kho ảnh riêng trong app • Tự xuất Excel Tuần $weekNum", color = Color(0xFFC8E6C9), fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Button(
                        onClick = { showExcelDialog = true },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFFD54F), contentColor = Color.Black),
                        contentPadding = PaddingValues(horizontal = 9.dp, vertical = 0.dp),
                        modifier = Modifier.height(30.dp)
                    ) {
                        Icon(Icons.Default.TableChart, null, Modifier.size(15.dp))
                        Spacer(Modifier.width(3.dp))
                        Text("Excel", fontSize = 11.sp, fontWeight = FontWeight.ExtraBold)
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
                    // 1. Thẻ hành động siêu tốc + 3 cột Thu / Chi / Tổng kết + Mục tiêu ngày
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
                                        else if (selectedDayFilter == todayKey) "🛵 Hôm nay ($activeDateStr)"
                                        else "📅 Ngày $activeDateStr",
                                        fontWeight = FontWeight.ExtraBold,
                                        fontSize = 13.5.sp,
                                        color = Color(0xFF1B5E20)
                                    )
                                    Text("$activeOrders đơn • $activePhotosCount ảnh ẩn", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Color(0xFF2E7D32))
                                }

                                // 3 cột y chang Excel: Cột A Thu nhập | Cột B Chi tiêu | Cột C Tổng kết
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

                                // Thanh Mục tiêu ngày tạo động lực (chạm để chỉnh mục tiêu & câu chốt)
                                if (selectedDayFilter != null && prefs.dailyTargetVnd > 0L) {
                                    val pct = ((activeNet.coerceAtLeast(0L) * 100L) / prefs.dailyTargetVnd).toInt()
                                    val remain = (prefs.dailyTargetVnd - activeNet).coerceAtLeast(0L)
                                    Column(
                                        Modifier.fillMaxWidth().clickable { showTargetAndMottoDialog = true },
                                        verticalArrangement = Arrangement.spacedBy(3.dp)
                                    ) {
                                        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                                            Text(
                                                if (remain == 0L) "🔥 Vượt mục tiêu ${MinhDecisionEngine.formatVnd(prefs.dailyTargetVnd)} ($pct%)!"
                                                else "🎯 Mục tiêu ${MinhDecisionEngine.formatVnd(prefs.dailyTargetVnd)}: $pct% (còn thiếu ${MinhDecisionEngine.formatVnd(remain)})",
                                                fontSize = 10.5.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = Color(0xFF004D40)
                                            )
                                            Text("Sửa ✎", fontSize = 10.sp, color = Color(0xFF1565C0), fontWeight = FontWeight.Bold)
                                        }
                                        LinearProgressIndicator(
                                            progress = { (pct / 100f).coerceIn(0f, 1f) },
                                            color = if (pct >= 100) Color(0xFFFF8F00) else grabGreen,
                                            trackColor = Color(0xFFC8E6C9),
                                            modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp))
                                        )
                                    }
                                }

                                // 2 nút chụp siêu tốc tách riêng: [+ Chụp Đơn Thu] và [− Chụp Chi Tiêu]
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Button(
                                        onClick = {
                                            editorDefaultIncome = true
                                            editorLaunchCameraFirst = true
                                            showEditorFlow = true
                                        },
                                        colors = ButtonDefaults.buttonColors(containerColor = grabGreen),
                                        shape = RoundedCornerShape(10.dp),
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                        modifier = Modifier.weight(1.25f).height(42.dp)
                                    ) {
                                        Icon(Icons.Default.CameraAlt, null, Modifier.size(17.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("+ Chụp đơn (+)", fontWeight = FontWeight.ExtraBold, fontSize = 12.sp)
                                    }
                                    Button(
                                        onClick = {
                                            editorDefaultIncome = false
                                            editorLaunchCameraFirst = true
                                            showEditorFlow = true
                                        },
                                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFC62828)),
                                        shape = RoundedCornerShape(10.dp),
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                        modifier = Modifier.weight(0.95f).height(42.dp)
                                    ) {
                                        Icon(Icons.Default.CameraAlt, null, Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("− Chi tiêu", fontWeight = FontWeight.ExtraBold, fontSize = 12.sp)
                                    }
                                }
                            }
                        }
                    }

                    // 1.5. THẺ GPS ĐO KM CHẠY NGẦM (KIỂU RELIVE) & ĐỔ XĂNG
                    item(key = "grab_gps_fuel_strip") {
                        Card(
                            shape = RoundedCornerShape(12.dp),
                            colors = CardDefaults.cardColors(containerColor = Color(0xFFE3F2FD)),
                            border = BorderStroke(1.dp, if (isGpsTracking) Color(0xFF00893D) else Color(0xFF1565C0)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(Modifier.padding(9.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            if (isGpsTracking) "🛰️ GPS Đang đo ngầm • ${GrabGpsFuelLogic.formatKm(activeDayTrack.totalKm())}"
                                            else "🛰️ Đo km GPS ngầm • ${GrabGpsFuelLogic.formatKm(activeDayTrack.totalKm())}",
                                            fontWeight = FontWeight.ExtraBold,
                                            fontSize = 12.5.sp,
                                            color = if (isGpsTracking) Color(0xFF006930) else Color(0xFF0D47A1)
                                        )
                                        Text(
                                            "Từ lần đổ xăng: ${GrabGpsFuelLogic.formatKm(activeFuelEff.kmSinceLastFill)} • Xăng/xe hôm nay ~${MinhDecisionEngine.formatVnd(activeFuelEff.totalEstimatedCostTodayVnd())}",
                                            fontSize = 10.5.sp,
                                            color = Color(0xFF1565C0)
                                        )
                                    }
                                    Switch(
                                        checked = isGpsTracking,
                                        onCheckedChange = { toggleGpsTracking(it) }
                                    )
                                }
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Button(
                                        onClick = { showFuelGpsDialog = true },
                                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0D47A1)),
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                        modifier = Modifier.weight(1f).height(34.dp)
                                    ) {
                                        Text("⛽ Đổ xăng • Đo tiêu hao & Lộ trình GPS", fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                        }
                    }

                    // 2. THẺ RIÊNG: TẤM ẢNH TỔNG KẾT NGÀY (9:16 TIKTOK) — tách biệt hoàn toàn với ảnh từng đơn!
                    if (selectedDayFilter != null) {
                        item(key = "grab_summary_poster_card") {
                            Card(
                                shape = RoundedCornerShape(14.dp),
                                colors = CardDefaults.cardColors(containerColor = Color(0xFF10251C)),
                                border = BorderStroke(1.2.dp, Color(0xFF00E676)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                        // Thumbnail dọc 9:16 của Tấm ảnh tổng kết
                                        Box(
                                            Modifier
                                                .width(62.dp)
                                                .height(106.dp)
                                                .clip(RoundedCornerShape(8.dp))
                                                .background(Color(0xFF1B3A2C))
                                                .border(1.dp, Color(0xFF00E676), RoundedCornerShape(8.dp))
                                                .clickable {
                                                    if (summaryExists) viewingPhotoPath = summaryFile.absolutePath
                                                    else refreshSummaryImage(openViewerAfter = true)
                                                },
                                            contentAlignment = Alignment.Center
                                        ) {
                                            if (summaryThumbBmp != null) {
                                                Image(summaryThumbBmp, "Ảnh tổng kết", contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                                            } else {
                                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                                    Icon(Icons.Default.Image, null, tint = Color(0xFF80CBC4), modifier = Modifier.size(22.dp))
                                                    Text("9:16", color = Color(0xFF80CBC4), fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                                }
                                            }
                                        }

                                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                            Text("🎬 Tấm Ảnh Tổng Kết Ngày (Riêng)", color = Color(0xFFFFD54F), fontWeight = FontWeight.ExtraBold, fontSize = 13.sp)
                                            Text(
                                                "Ghi rõ Thu nhập, Chi tiêu, Thực nhận & danh sách từng món đã chi. Tự xếp ở CUỐI clip khi gửi sang TikTok / CapCut!",
                                                color = Color(0xFFE0F2F1),
                                                fontSize = 10.8.sp
                                            )
                                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                FilledTonalButton(
                                                    enabled = !generatingSummary,
                                                    onClick = { refreshSummaryImage(openViewerAfter = true) },
                                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                                    modifier = Modifier.height(28.dp)
                                                ) {
                                                    Text(if (generatingSummary) "Đang vẽ..." else if (summaryExists) "Xem ảnh tổng" else "Tạo ảnh tổng", fontSize = 10.5.sp, fontWeight = FontWeight.Bold)
                                                }
                                                OutlinedButton(
                                                    onClick = { showTargetAndMottoDialog = true },
                                                    border = BorderStroke(0.8.dp, Color(0xFF80CBC4)),
                                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                                    modifier = Modifier.height(28.dp)
                                                ) {
                                                    Text("Câu chốt", color = Color(0xFF80CBC4), fontSize = 10.5.sp)
                                                }
                                            }
                                        }
                                    }

                                    // 2 nút chốt cuối ngày làm clip TikTok cực lẹ
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Button(
                                            onClick = {
                                                scope.launch(Dispatchers.IO) {
                                                    GrabTikTokStore.generateDailySummaryImage(ctx, activeDayKey, activeDateStr)
                                                    withContext(Dispatchers.Main) {
                                                        val ok = GrabTikTokStore.shareDayPhotosForTikTok(ctx, activeDayKey, includeSummaryAtEnd = true)
                                                        if (!ok) notice = "Ngày này chưa có dữ liệu/ảnh nào để gửi."
                                                    }
                                                }
                                            },
                                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF00E676), contentColor = Color.Black),
                                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                            modifier = Modifier.weight(1.35f).height(36.dp)
                                        ) {
                                            Icon(Icons.Default.Share, null, Modifier.size(15.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text("Gửi làm clip TikTok (${activePhotosCount + 1} ảnh)", fontWeight = FontWeight.ExtraBold, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        }
                                        OutlinedButton(
                                            onClick = {
                                                val cap = GrabTikTokStore.buildTikTokCaption(ctx, activeDayKey)
                                                (ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager)
                                                    .setPrimaryClip(ClipData.newPlainText("TikTokCaption", cap))
                                                notice = "✓ Đã copy Caption & Hashtag TikTok — dán thẳng khi đăng clip!"
                                            },
                                            border = BorderStroke(1.dp, Color(0xFFFFD54F)),
                                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                            modifier = Modifier.weight(0.75f).height(36.dp)
                                        ) {
                                            Text("Copy Caption", color = Color(0xFFFFD54F), fontSize = 10.5.sp, fontWeight = FontWeight.Bold)
                                        }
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

                    // 3. Điều hướng Tuần + 7 ngày trong tuần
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

                    // 4. Dãy ảnh đơn & chi tiêu trong ngày (tách riêng khỏi Ảnh Tổng kết ở trên)
                    if (visibleRecords.isEmpty()) {
                        item(key = "grab_empty") {
                            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant), modifier = Modifier.fillMaxWidth()) {
                                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text("Chưa có đơn / ảnh nào.", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                    Text("Bấm '+ Chụp đơn (+)' để chụp nhanh 1 phát → điền tiền → Lưu trong 3 giây. Toàn bộ ảnh nằm ẩn trong app, không làm rác Thư viện điện thoại!", fontSize = 11.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
                                        Box(Modifier.size(62.dp).clip(RoundedCornerShape(8.dp)).background(Color.Black)) {
                                            Image(thumbBmp, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                                            if (rec.photoPaths.size > 1) {
                                                Surface(color = Color(0xAA000000), shape = RoundedCornerShape(4.dp), modifier = Modifier.align(Alignment.BottomEnd).padding(2.dp)) {
                                                    Text("+${rec.photoPaths.size - 1}", color = Color.White, fontSize = 9.5.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 4.dp))
                                                }
                                            }
                                        }
                                    } else {
                                        Box(
                                            Modifier.size(54.dp).clip(RoundedCornerShape(8.dp)).background(if (rec.isIncome) Color(0xFFC8E6C9) else Color(0xFFFFE0B2)),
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
                                                notice = "Đã xóa & cập nhật lại Ảnh Tổng kết + Excel!"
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

    if (showFuelGpsDialog) {
        GrabFuelAndGpsDialog(
            activeDayKey = activeDayKey,
            activeDateLabel = activeDateStr,
            onToggleGpsTracking = { toggleGpsTracking(it) },
            onDismiss = { showFuelGpsDialog = false }
        )
    }

    // ---- Luồng Chụp siêu nhanh & Lồng tiền cộng dồn lên ảnh ----
    if (showEditorFlow) {
        GrabPhotoEditorDialog(
            openCameraImmediately = editorLaunchCameraFirst,
            initialIsIncome = editorDefaultIncome,
            onSaved = { rec, excelPath ->
                showEditorFlow = false
                selectedDayFilter = rec.dayKey
                notice = if (excelPath != null) {
                    "✓ Đã lưu ẩn trong app, cập nhật Ảnh Tổng kết & $excelPath!"
                } else {
                    "✓ Đã lưu ẩn ${MinhDecisionEngine.formatSignedVnd(rec.signedVnd())} & cập nhật Ảnh Tổng kết!"
                }
            },
            onDismiss = { showEditorFlow = false }
        )
    }

    // ---- Xem phóng to ảnh (kèm nút Gửi riêng 1 ảnh này sang TikTok/Zalo) ----
    viewingPhotoPath?.let { path ->
        val bmp = remember(path) { loadGrabBmp(path, 2000) }
        val fileObj = remember(path) { File(path) }
        Dialog(onDismissRequest = { viewingPhotoPath = null }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
                if (bmp != null) {
                    Image(bmp, null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize().clickable { viewingPhotoPath = null })
                }
                Row(
                    Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilledTonalButton(onClick = { GrabTikTokStore.shareSinglePhoto(ctx, fileObj) }) {
                        Icon(Icons.Default.Share, null, Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Gửi ảnh này", fontSize = 12.sp)
                    }
                    IconButton(onClick = { viewingPhotoPath = null }) {
                        Icon(Icons.Default.Close, "Đóng", tint = Color.White)
                    }
                }
            }
        }
    }

    // ---- Hộp thoại Chỉnh Mục tiêu ngày & Câu chốt động lực trên Ảnh Tổng kết ----
    if (showTargetAndMottoDialog) {
        var targetTxt by remember(prefs) { mutableStateOf(prefs.dailyTargetVnd.toString()) }
        var mottoTxt by remember(prefs) { mutableStateOf(prefs.summaryMotto) }
        var fastSingleShot by remember(prefs) { mutableStateOf(prefs.singleShotCamera) }
        AlertDialog(
            onDismissRequest = { showTargetAndMottoDialog = false },
            title = { Text("🎯 Mục tiêu & Ảnh Tổng kết", fontSize = 16.sp, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = targetTxt,
                        onValueChange = { targetTxt = it },
                        label = { Text("Mục tiêu thu nhập/ngày (VD: 300k, 500k)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = mottoTxt,
                        onValueChange = { mottoTxt = it },
                        label = { Text("Câu chốt cuối Tấm ảnh Tổng kết TikTok") },
                        maxLines = 2,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Chụp siêu nhanh 1 phát", fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                            Text("Chụp xong nhảy thẳng ra màn điền tiền (khỏi bấm Đóng camera)", fontSize = 10.5.sp, color = Color.Gray)
                        }
                        Switch(checked = fastSingleShot, onCheckedChange = { fastSingleShot = it })
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    val parsed = DailyDiaryStore.parseMoneyVnd(targetTxt)
                    GrabTikTokStore.savePrefs(
                        ctx,
                        prefs.copy(
                            dailyTargetVnd = parsed,
                            summaryMotto = mottoTxt.trim(),
                            singleShotCamera = fastSingleShot
                        )
                    )
                    showTargetAndMottoDialog = false
                    refreshSummaryImage(openViewerAfter = false)
                }) { Text("Lưu & Vẽ lại ảnh tổng") }
            },
            dismissButton = { TextButton(onClick = { showTargetAndMottoDialog = false }) { Text("Hủy") } }
        )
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
                    notice = "✓ Đã cập nhật Ảnh Tổng kết & Excel tuần!"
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
    initialIsIncome: Boolean = true,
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
    val savedPrefs = remember { GrabTikTokStore.loadPrefs(ctx) }

    var showCamera by remember { mutableStateOf(openCameraImmediately) }
    val tempPhotos = remember { mutableStateListOf<String>() }
    var selectedIdx by remember { mutableIntStateOf(0) }
    var imgVer by remember { mutableIntStateOf(0) }

    var isIncome by remember { mutableStateOf(initialIsIncome) }
    var amountText by remember { mutableStateOf("") }
    var captionText by remember { mutableStateOf(if (initialIsIncome) "Đơn #${priorOrders + 1}" else "Đổ xăng") }

    // Tự nạp kiểu chữ & vị trí người dùng đã chọn trước đó -> Chụp phát chỉ cần điền tiền & Lưu!
    var showRunningTotalOnPhoto by remember { mutableStateOf(savedPrefs.showRunningTotalOnPhoto) }
    var showDateTimeOnPhoto by remember { mutableStateOf(savedPrefs.showDateTimeOnPhoto) }
    var includeLocation by remember { mutableStateOf(savedPrefs.includeLocation) }
    var locationText by remember { mutableStateOf("") }
    var loadingLoc by remember { mutableStateOf(false) }
    var autoExportExcel by remember { mutableStateOf(savedPrefs.autoExportExcel) }
    var stampAllPhotos by remember { mutableStateOf(true) }
    var showStyleControls by remember { mutableStateOf(false) }

    var xFrac by remember { mutableFloatStateOf(savedPrefs.xFrac) }
    var yFrac by remember { mutableFloatStateOf(savedPrefs.yFrac) }
    var sizeScale by remember { mutableFloatStateOf(savedPrefs.sizeScale) }
    var fontIdx by remember { mutableIntStateOf(savedPrefs.fontIdx) }
    var colorIdx by remember { mutableIntStateOf(savedPrefs.colorIdx) }
    var withDarkBg by remember { mutableStateOf(savedPrefs.withDarkBg) }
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
    val runningTotalLine = remember(showRunningTotalOnPhoto, isIncome, runningNet) {
        if (!showRunningTotalOnPhoto) ""
        else if (isIncome) "Cộng dồn hôm nay: ${MinhDecisionEngine.formatSignedVnd(runningNet)}"
        else "Còn lại hôm nay: ${MinhDecisionEngine.formatSignedVnd(runningNet)}"
    }
    val dateTimeLine = remember(showDateTimeOnPhoto, createdMs) {
        if (!showDateTimeOnPhoto) "" else ship32Fmt(createdMs, "HH:mm • dd/MM/yyyy")
    }
    val addrLine = if (includeLocation) locationText.trim() else ""
    val hasAnyStamp = mainLine.isNotBlank() || runningTotalLine.isNotBlank() || dateTimeLine.isNotBlank() || addrLine.isNotBlank()

    if (showCamera) {
        Ship32CameraDialog(
            title = if (isIncome) "Chụp ảnh đơn Grab (+)" else "Chụp ảnh chi tiêu (−)",
            singleShot = savedPrefs.singleShotCamera,
            onPhotoCaptured = { raw ->
                scope.launch(Dispatchers.IO) {
                    val moved = DailyDiaryStore.moveCameraToTemp(ctx, raw)
                    withContext(Dispatchers.Main) {
                        tempPhotos.add(moved)
                        selectedIdx = tempPhotos.lastIndex
                        imgVer++
                        if (savedPrefs.singleShotCamera) showCamera = false
                    }
                }
            },
            onDismiss = { showCamera = false }
        )
        return
    }

    val accentColor = if (isIncome) Color(0xFF00893D) else Color(0xFFC62828)

    Dialog(onDismissRequest = { if (!saving) { cleanupTemps(); onDismiss() } }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding()) {
                val canSave = !saving && (tempPhotos.isNotEmpty() || parsedMag > 0L || captionText.isNotBlank())
                fun triggerSave() {
                    if (!canSave) return
                    saving = true
                    // Lưu lại kiểu chữ & vị trí ưa thích cho lần chụp sau cực lẹ
                    GrabTikTokStore.savePrefs(
                        ctx,
                        savedPrefs.copy(
                            xFrac = xFrac,
                            yFrac = yFrac,
                            sizeScale = sizeScale,
                            fontIdx = fontIdx,
                            colorIdx = colorIdx,
                            withDarkBg = withDarkBg,
                            showRunningTotalOnPhoto = showRunningTotalOnPhoto,
                            showDateTimeOnPhoto = showDateTimeOnPhoto,
                            includeLocation = includeLocation,
                            autoExportExcel = autoExportExcel
                        )
                    )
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
                    Modifier.fillMaxWidth().background(accentColor).padding(horizontal = 8.dp, vertical = 6.dp),
                    Arrangement.SpaceBetween,
                    Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(if (isIncome) "Ghi nhanh đơn thu (+)" else "Ghi nhanh chi tiêu (−)", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                        Text("🔒 Ảnh lưu ẩn • Kéo chữ trực tiếp trên ảnh", color = Color.White.copy(alpha = 0.85f), fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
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

                // Khung xem trước ảnh + kéo chữ
                val curPath = tempPhotos.getOrNull(selectedIdx)
                val curBmp = produceState<ImageBitmap?>(initialValue = null, curPath, imgVer) {
                    value = withContext(Dispatchers.IO) { loadGrabBmp(curPath, 1400) }
                }.value

                Box(
                    Modifier.fillMaxWidth().height(235.dp).background(Color.Black).clipToBounds()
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
                            Text("Chưa có ảnh — chụp ngay hoặc lưu tiền không ảnh", color = Color.LightGray, fontSize = 12.sp)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(onClick = { showCamera = true }, colors = ButtonDefaults.buttonColors(containerColor = accentColor)) {
                                    Icon(Icons.Default.CameraAlt, null, Modifier.size(16.dp)); Spacer(Modifier.width(4.dp)); Text("Chụp ảnh")
                                }
                                OutlinedButton(onClick = { pickGallery.launch("image/*") }) { Text("Thư viện", color = Color.White) }
                            }
                        }
                    }
                }

                // Form điền tiền siêu tốc (nằm gọn trên đầu không cần cuộn nhiều!)
                Column(
                    Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    // Chọn + Thu đơn / - Chi tiêu + Số tiền
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Button(
                            onClick = {
                                isIncome = true
                                if (captionText.isBlank() || captionText in listOf("Đổ xăng", "Ăn trưa", "Uống nước", "Gửi xe")) {
                                    captionText = "Đơn #${priorOrders + 1}"
                                }
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (isIncome) Color(0xFF00893D) else Color(0xFFE0E0E0),
                                contentColor = if (isIncome) Color.White else Color.DarkGray
                            ),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                            modifier = Modifier.height(46.dp)
                        ) { Text("+ Thu", fontWeight = FontWeight.ExtraBold, fontSize = 12.5.sp) }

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
                        ) { Text("− Chi", fontWeight = FontWeight.ExtraBold, fontSize = 12.5.sp) }

                        OutlinedTextField(
                            value = amountText,
                            onValueChange = { amountText = it },
                            singleLine = true,
                            label = { Text("Số tiền (VD: 25k)", fontSize = 11.sp) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text),
                            modifier = Modifier.weight(1f)
                        )
                    }

                    // Dải chạm nhanh tiền
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        val quickAmts = if (isIncome) listOf("15k", "18k", "22k", "25k", "30k", "40k", "50k", "80k")
                        else listOf("15k", "20k", "30k", "40k", "50k", "70k", "100k")
                        quickAmts.forEach { q ->
                            AssistChip(onClick = { amountText = q }, label = { Text(q, fontSize = 11.sp, fontWeight = FontWeight.Bold) })
                        }
                    }

                    // Chữ điền lên ảnh + gợi ý 1 chạm
                    OutlinedTextField(
                        value = captionText,
                        onValueChange = { captionText = it },
                        singleLine = true,
                        label = { Text("Ghi chú lên ảnh & Excel", fontSize = 11.sp) },
                        modifier = Modifier.fillMaxWidth()
                    )

                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        val chips = if (isIncome) listOf("Đơn #${priorOrders + 1}", "Đơn đồ ăn", "Đơn giao hàng", "Chở khách", "Khách tip", "Thưởng Grab")
                        else listOf("Đổ xăng", "Ăn cơm", "Uống nước", "Gửi xe", "Sửa xe", "Nạp ví")
                        chips.forEach { c ->
                            AssistChip(onClick = { captionText = c }, label = { Text(c, fontSize = 10.5.sp) })
                        }
                    }

                    // Nút Lưu to ngay tầm ngón cái!
                    Button(
                        enabled = canSave,
                        onClick = { triggerSave() },
                        colors = ButtonDefaults.buttonColors(containerColor = accentColor),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth().height(44.dp)
                    ) {
                        Icon(Icons.Default.Save, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            if (saving) "Đang lưu ẩn & cập nhật Excel..."
                            else "✓ Lưu ngay (${MinhDecisionEngine.formatSignedVnd(runningNet)})",
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 13.sp
                        )
                    }

                    // Hàng phụ: Chụp thêm ảnh + Mở rộng tùy chỉnh chữ/GPS (thu gọn mặc định cho siêu nhanh!)
                    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            OutlinedButton(onClick = { showCamera = true }, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp), modifier = Modifier.height(30.dp)) {
                                Icon(Icons.Default.AddAPhoto, null, Modifier.size(14.dp)); Spacer(Modifier.width(4.dp)); Text("Chụp thêm (${tempPhotos.size})", fontSize = 11.sp)
                            }
                            OutlinedButton(onClick = { pickGallery.launch("image/*") }, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp), modifier = Modifier.height(30.dp)) {
                                Text("+ Ảnh máy", fontSize = 11.sp)
                            }
                        }
                        TextButton(onClick = { showStyleControls = !showStyleControls }, contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp)) {
                            Text(if (showStyleControls) "Ẩn tùy chỉnh ▲" else "Màu chữ / GPS ▾", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                    }

                    if (tempPhotos.size > 1) {
                        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            tempPhotos.forEachIndexed { idx, _ ->
                                FilterChip(selected = idx == selectedIdx, onClick = { selectedIdx = idx }, label = { Text("Ảnh ${idx + 1}", fontSize = 10.5.sp) })
                            }
                        }
                    }

                    if (showStyleControls) {
                        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant), modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                                    Text("Hiện Cộng dồn / Còn lại trên ảnh", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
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
                                    Text("Tự cập nhật Excel Tuần sau khi lưu", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                    Switch(checked = autoExportExcel, onCheckedChange = { autoExportExcel = it })
                                }
                            }
                        }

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
                    }

                    Spacer(Modifier.height(16.dp))
                }
            }
        }
    }
}
