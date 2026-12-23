package com.smartwarehouse.scanner.ui.search

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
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
internal fun DriverPlatformIconBadge(
    platform: DriverPlatform,
    sizeDp: Dp = 26.dp,
    fontSp: TextUnit = 13.sp
) {
    Box(
        modifier = Modifier
            .size(sizeDp)
            .clip(RoundedCornerShape(7.dp))
            .background(Color(platform.primaryColorHex)),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = platform.shortCode,
            color = Color.White,
            fontWeight = FontWeight.Black,
            fontSize = fontSp
        )
    }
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
    val activePlatform = prefs.resolvedActivePlatform()
    val brandPrimary = Color(activePlatform.primaryColorHex)
    val brandDark = Color(activePlatform.darkColorHex)
    val brandSoftBg = Color(activePlatform.softBgHex)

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
    val activeTip = remember(visibleRecords) { visibleRecords.sumOf { it.effectiveTipVnd() } }
    val activeNet = activeInc - activeExp
    val activeOrders = remember(visibleRecords) { visibleRecords.count { it.isIncome && !it.isStandaloneTip() } }
    val activePhotosCount = remember(visibleRecords) { visibleRecords.sumOf { it.photoPaths.size } }

    val summaryFile = remember(ver, activeDayKey) { GrabTikTokStore.summaryPhotoFile(ctx, activeDayKey) }
    val summaryExists = summaryFile.exists() && summaryFile.length() > 0L
    val summaryThumbBmp = remember(ver, activeDayKey, summaryExists) {
        if (summaryExists) loadGrabBmp(summaryFile.absolutePath, 420) else null
    }

    var showEditorFlow by remember { mutableStateOf(false) }
    var editorLaunchCameraFirst by remember { mutableStateOf(true) }
    var editorDefaultIncome by remember { mutableStateOf(true) }
    var editorInitialReason by remember { mutableStateOf("Đơn đồ ăn") }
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

    fun switchPlatform(nextPlat: DriverPlatform) {
        if (nextPlat == activePlatform) return
        GrabTikTokStore.savePrefs(ctx, prefs.copy(activePlatform = nextPlat.id))
        scope.launch(Dispatchers.IO) {
            GrabTikTokStore.generateDailySummaryImage(ctx, activeDayKey, activeDateStr)
        }
        notice = if (nextPlat == DriverPlatform.SHOPEE) {
            "🧡 Đã chuyển sang chế độ Shopee (nền cam)!"
        } else {
            "🛵 Đã chuyển sang chế độ Grab (nền xanh)!"
        }
    }

    fun refreshSummaryImage(openViewerAfter: Boolean = false) {
        generatingSummary = true
        scope.launch(Dispatchers.IO) {
            val res = GrabTikTokStore.generateDailySummaryImage(ctx, activeDayKey, activeDateStr)
            withContext(Dispatchers.Main) {
                generatingSummary = false
                res.onSuccess { f ->
                    notice = "✓ Đã cập nhật Tấm Ảnh Tổng Kết ngày $activeDateStr!"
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
                // Top Header (tự đổi nền Cam Shopee hoặc Xanh Grab!)
                Row(
                    Modifier.fillMaxWidth().background(brandPrimary).padding(horizontal = 10.dp, vertical = 7.dp),
                    Arrangement.SpaceBetween,
                    Alignment.CenterVertically
                ) {
                    Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Surface(shape = RoundedCornerShape(8.dp), color = Color.White.copy(alpha = 0.22f)) {
                            Text(
                                activePlatform.shortCode,
                                color = Color.White,
                                fontWeight = FontWeight.Black,
                                fontSize = 15.sp,
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp)
                            )
                        }
                        Column(Modifier.weight(1f)) {
                            Text(
                                "${activePlatform.label} • Ảnh TikTok (Ẩn)",
                                color = Color.White,
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 14.5.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text("🔒 Kho ảnh ẩn • Excel Tuần $weekNum", color = Color.White.copy(alpha = 0.88f), fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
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
                    // 0. Thanh chọn nhanh nền tảng: Grab (nền xanh) vs Shopee (nền cam)
                    item(key = "platform_switcher") {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            val isGrab = activePlatform == DriverPlatform.GRAB
                            val isShopee = activePlatform == DriverPlatform.SHOPEE
                            Button(
                                onClick = { switchPlatform(DriverPlatform.GRAB) },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (isGrab) Color(DriverPlatform.GRAB.primaryColorHex) else Color(0xFFE8F5E9),
                                    contentColor = if (isGrab) Color.White else Color(DriverPlatform.GRAB.darkColorHex)
                                ),
                                border = if (!isGrab) BorderStroke(1.dp, Color(DriverPlatform.GRAB.primaryColorHex)) else null,
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                                modifier = Modifier.weight(1f).height(38.dp)
                            ) {
                                Text(if (isGrab) "✓ G  Grab (Xanh)" else "G  Grab", fontWeight = FontWeight.ExtraBold, fontSize = 12.5.sp)
                            }
                            Button(
                                onClick = { switchPlatform(DriverPlatform.SHOPEE) },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (isShopee) Color(DriverPlatform.SHOPEE.primaryColorHex) else Color(0xFFFFF3E0),
                                    contentColor = if (isShopee) Color.White else Color(DriverPlatform.SHOPEE.darkColorHex)
                                ),
                                border = if (!isShopee) BorderStroke(1.dp, Color(DriverPlatform.SHOPEE.primaryColorHex)) else null,
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                                modifier = Modifier.weight(1f).height(38.dp)
                            ) {
                                Text(if (isShopee) "✓ S  Shopee (Cam)" else "S  Shopee", fontWeight = FontWeight.ExtraBold, fontSize = 12.5.sp)
                            }
                        }
                    }

                    // 1. Thẻ hành động siêu tốc + 3 cột Thu / Chi / Tổng kết + Tiền tip + Mục tiêu ngày
                    item(key = "grab_hero_card") {
                        Card(
                            shape = RoundedCornerShape(14.dp),
                            colors = CardDefaults.cardColors(containerColor = brandSoftBg),
                            border = BorderStroke(1.dp, brandPrimary),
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
                                        color = brandDark
                                    )
                                    Text(
                                        "$activeOrders đơn • $activePhotosCount ảnh" + if (activeTip > 0L) " • 🎁 Tip +${MinhDecisionEngine.formatVnd(activeTip)}" else "",
                                        fontSize = 10.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = brandDark,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }

                                // 3 cột chuẩn Excel: Cột A Thu nhập | Cột B Chi tiêu | Cột C Tổng kết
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

                                // Thanh Mục tiêu ngày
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
                                                color = brandDark
                                            )
                                            Text("Sửa ✎", fontSize = 10.sp, color = Color(0xFF1565C0), fontWeight = FontWeight.Bold)
                                        }
                                        LinearProgressIndicator(
                                            progress = { (pct / 100f).coerceIn(0f, 1f) },
                                            color = if (pct >= 100) Color(0xFFFF8F00) else brandPrimary,
                                            trackColor = Color.White,
                                            modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp))
                                        )
                                    }
                                }

                                // 3 nút ghi siêu tốc: [+ Chụp Đơn] · [🎁 Tip] · [− Chi tiêu]
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                    Button(
                                        onClick = {
                                            editorDefaultIncome = true
                                            editorInitialReason = "Đơn đồ ăn"
                                            editorLaunchCameraFirst = true
                                            showEditorFlow = true
                                        },
                                        colors = ButtonDefaults.buttonColors(containerColor = brandPrimary),
                                        shape = RoundedCornerShape(10.dp),
                                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                                        modifier = Modifier.weight(1.3f).height(42.dp)
                                    ) {
                                        Icon(Icons.Default.CameraAlt, null, Modifier.size(16.dp))
                                        Spacer(Modifier.width(3.dp))
                                        Text("+ Đơn ${activePlatform.label}", fontWeight = FontWeight.ExtraBold, fontSize = 11.5.sp, maxLines = 1)
                                    }
                                    Button(
                                        onClick = {
                                            editorDefaultIncome = true
                                            editorInitialReason = "Tiền tip"
                                            editorLaunchCameraFirst = false
                                            showEditorFlow = true
                                        },
                                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFFA000), contentColor = Color.Black),
                                        shape = RoundedCornerShape(10.dp),
                                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                                        modifier = Modifier.weight(0.75f).height(42.dp)
                                    ) {
                                        Text("🎁 Tip", fontWeight = FontWeight.ExtraBold, fontSize = 11.5.sp, maxLines = 1)
                                    }
                                    Button(
                                        onClick = {
                                            editorDefaultIncome = false
                                            editorInitialReason = ""
                                            editorLaunchCameraFirst = true
                                            showEditorFlow = true
                                        },
                                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFC62828)),
                                        shape = RoundedCornerShape(10.dp),
                                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                                        modifier = Modifier.weight(0.85f).height(42.dp)
                                    ) {
                                        Text("− Chi", fontWeight = FontWeight.ExtraBold, fontSize = 11.5.sp, maxLines = 1)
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
                            border = BorderStroke(1.dp, if (isGpsTracking) brandPrimary else Color(0xFF1565C0)),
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

                    // 2. THẺ RIÊNG: TẤM ẢNH TỔNG KẾT NGÀY (9:16 TIKTOK)
                    if (selectedDayFilter != null) {
                        val posterCardBg = if (activePlatform == DriverPlatform.SHOPEE) Color(0xFF2B120C) else Color(0xFF10251C)
                        val posterAccent = if (activePlatform == DriverPlatform.SHOPEE) Color(0xFFFF7043) else Color(0xFF00E676)
                        item(key = "grab_summary_poster_card") {
                            Card(
                                shape = RoundedCornerShape(14.dp),
                                colors = CardDefaults.cardColors(containerColor = posterCardBg),
                                border = BorderStroke(1.2.dp, posterAccent),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                        Box(
                                            Modifier
                                                .width(62.dp)
                                                .height(106.dp)
                                                .clip(RoundedCornerShape(8.dp))
                                                .background(Color.Black.copy(alpha = 0.35f))
                                                .border(1.dp, posterAccent, RoundedCornerShape(8.dp))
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
                                                    Icon(Icons.Default.Image, null, tint = posterAccent, modifier = Modifier.size(22.dp))
                                                    Text("9:16", color = posterAccent, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                                }
                                            }
                                        }

                                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                            Text("🎬 Tấm Ảnh Tổng Kết (${activePlatform.label})", color = Color(0xFFFFD54F), fontWeight = FontWeight.ExtraBold, fontSize = 13.sp)
                                            Text(
                                                "Ghi rõ Thu nhập, Tiền tip, Chi tiêu, Thực nhận & km GPS. Tự xếp cuối cùng khi gửi sang TikTok / CapCut!",
                                                color = Color(0xFFF5F5F5),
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
                                                    border = BorderStroke(0.8.dp, posterAccent),
                                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                                    modifier = Modifier.height(28.dp)
                                                ) {
                                                    Text("Câu chốt", color = posterAccent, fontSize = 10.5.sp)
                                                }
                                            }
                                        }
                                    }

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
                                            colors = ButtonDefaults.buttonColors(containerColor = posterAccent, contentColor = if (activePlatform == DriverPlatform.SHOPEE) Color.White else Color.Black),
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
                                                notice = "✓ Đã copy Caption & Hashtag TikTok!"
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
                                    Text("Tuần $weekNum (${weekDays.first().dateStr.take(5)} – ${weekDays.last().dateStr})", fontWeight = FontWeight.Bold, fontSize = 12.sp, color = brandDark)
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

                    // 4. Dãy ảnh đơn & chi tiêu trong ngày (phân biệt rõ nền Cam Shopee / nền Xanh Grab + nhãn Tip)
                    if (visibleRecords.isEmpty()) {
                        item(key = "grab_empty") {
                            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant), modifier = Modifier.fillMaxWidth()) {
                                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text("Chưa có đơn / ảnh nào.", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                    Text("Chọn Grab (xanh) hoặc Shopee (cam) ở trên rồi bấm '+ Đơn' để chụp ảnh lồng tiền siêu nhanh!", fontSize = 11.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    } else {
                        items(visibleRecords, key = { it.id }) { rec ->
                            val plat = rec.resolvedPlatform()
                            val tipVal = rec.effectiveTipVnd()
                            val thumbPath = rec.photoPaths.firstOrNull()
                            val thumbBmp = remember(thumbPath) { loadGrabBmp(thumbPath, 240) }
                            val rowBg = when {
                                !rec.isIncome -> Color(0xFFFFEBEE)
                                plat == DriverPlatform.SHOPEE -> Color(0xFFFFF3E0)
                                else -> Color(0xFFF1F8E9)
                            }
                            val rowBorder = when {
                                !rec.isIncome -> Color(0xFFEF9A9A)
                                plat == DriverPlatform.SHOPEE -> Color(0xFFFF8A65)
                                else -> Color(0xFF66BB6A)
                            }
                            Card(
                                shape = RoundedCornerShape(11.dp),
                                colors = CardDefaults.cardColors(containerColor = rowBg),
                                border = BorderStroke(0.8.dp, rowBorder),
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
                                            // Huy hiệu góc trên trái: S cam (Shopee) hoặc G xanh (Grab)
                                            Box(Modifier.align(Alignment.TopStart).padding(2.dp)) {
                                                DriverPlatformIconBadge(platform = plat, sizeDp = 18.dp, fontSp = 10.sp)
                                            }
                                            if (rec.photoPaths.size > 1) {
                                                Surface(color = Color(0xAA000000), shape = RoundedCornerShape(4.dp), modifier = Modifier.align(Alignment.BottomEnd).padding(2.dp)) {
                                                    Text("+${rec.photoPaths.size - 1}", color = Color.White, fontSize = 9.5.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 4.dp))
                                                }
                                            }
                                        }
                                    } else {
                                        DriverPlatformIconBadge(platform = plat, sizeDp = 46.dp, fontSp = 19.sp)
                                    }

                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                            Surface(shape = RoundedCornerShape(4.dp), color = Color(plat.primaryColorHex)) {
                                                Text(plat.label, color = Color.White, fontSize = 9.5.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp))
                                            }
                                            Text("${rec.timeLabel} • ${rec.dateLabel}", fontSize = 10.sp, color = Color.Gray, fontWeight = FontWeight.SemiBold)
                                        }
                                        Text(
                                            rec.caption.ifBlank { if (rec.isIncome) (rec.incomeReason.ifBlank { "Đơn ${plat.label}" }) else "Chi tiêu" },
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                            if (rec.incomeReason.isNotBlank() && rec.isIncome) {
                                                Text(rec.incomeReason, fontSize = 10.sp, color = Color(plat.darkColorHex), fontWeight = FontWeight.SemiBold)
                                            }
                                            if (tipVal > 0L) {
                                                Surface(shape = RoundedCornerShape(4.dp), color = Color(0xFFFFECB3)) {
                                                    Text("🎁 Tip +${MinhDecisionEngine.formatVnd(tipVal)}", fontSize = 9.5.sp, fontWeight = FontWeight.ExtraBold, color = Color(0xFFE65100), modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp))
                                                }
                                            }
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

    if (showEditorFlow) {
        GrabPhotoEditorDialog(
            openCameraImmediately = editorLaunchCameraFirst,
            initialIsIncome = editorDefaultIncome,
            initialPlatform = activePlatform,
            initialIncomeReason = editorInitialReason,
            onSaved = { rec, excelPath ->
                showEditorFlow = false
                selectedDayFilter = rec.dayKey
                notice = if (excelPath != null) {
                    "✓ Đã lưu [${rec.resolvedPlatform().label}] ẩn trong app & tự cập nhật $excelPath!"
                } else {
                    "✓ Đã lưu [${rec.resolvedPlatform().label}] ${MinhDecisionEngine.formatSignedVnd(rec.signedVnd())}!"
                }
            },
            onDismiss = { showEditorFlow = false }
        )
    }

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

    // Sửa nhanh 1 bản ghi (hỗ trợ sửa cả nền tảng Grab/Shopee + lý do + Tiền tip)
    editingRecord?.let { target ->
        var ePlat by remember(target) { mutableStateOf(target.resolvedPlatform()) }
        var eInc by remember(target) { mutableStateOf(target.isIncome) }
        var eAmt by remember(target) { mutableStateOf(target.amountVnd.toString()) }
        var eTip by remember(target) { mutableStateOf(if (target.tipVnd > 0L) target.tipVnd.toString() else "") }
        var eReason by remember(target) { mutableStateOf(target.incomeReason) }
        var eCap by remember(target) { mutableStateOf(target.caption) }
        AlertDialog(
            onDismissRequest = { editingRecord = null },
            title = { Text("Sửa thông tin đơn / thu chi", fontSize = 16.sp, fontWeight = FontWeight.Bold) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = ePlat == DriverPlatform.GRAB, onClick = { ePlat = DriverPlatform.GRAB }, label = { Text("G Grab", fontWeight = FontWeight.Bold) }, modifier = Modifier.weight(1f))
                        FilterChip(selected = ePlat == DriverPlatform.SHOPEE, onClick = { ePlat = DriverPlatform.SHOPEE }, label = { Text("S Shopee", fontWeight = FontWeight.Bold) }, modifier = Modifier.weight(1f))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = eInc, onClick = { eInc = true }, label = { Text("+ Thu nhập", fontWeight = FontWeight.Bold) }, modifier = Modifier.weight(1f))
                        FilterChip(selected = !eInc, onClick = { eInc = false }, label = { Text("− Chi tiêu", fontWeight = FontWeight.Bold) }, modifier = Modifier.weight(1f))
                    }
                    OutlinedTextField(value = eAmt, onValueChange = { eAmt = it }, label = { Text("Tổng số tiền (VD: 25k)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    if (eInc) {
                        OutlinedTextField(value = eReason, onValueChange = { eReason = it }, label = { Text("Lý do thu nhập (VD: Đơn đồ ăn, Tiền tip...)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(value = eTip, onValueChange = { eTip = it }, label = { Text("Trong đó Tiền tip (VD: 10k, bỏ trống nếu 0)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    }
                    OutlinedTextField(value = eCap, onValueChange = { eCap = it }, label = { Text("Ghi chú / Tên đơn") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                }
            },
            confirmButton = {
                Button(onClick = {
                    val amt = DailyDiaryStore.parseMoneyVnd(eAmt)
                    val tip = if (eInc) DailyDiaryStore.parseMoneyVnd(eTip).coerceAtMost(amt) else 0L
                    GrabTikTokStore.updateRecord(
                        ctx,
                        target.copy(
                            platform = ePlat.id,
                            isIncome = eInc,
                            amountVnd = amt,
                            incomeReason = if (eInc) eReason.trim() else "",
                            tipVnd = tip,
                            caption = eCap.trim()
                        )
                    )
                    notice = "✓ Đã cập nhật Ảnh Tổng kết & Excel tuần!"
                    editingRecord = null
                }) { Text("Lưu") }
            },
            dismissButton = { TextButton(onClick = { editingRecord = null }) { Text("Hủy") } }
        )
    }

    if (showExcelDialog) {
        var exporting by remember { mutableStateOf(false) }
        var exportPath by remember { mutableStateOf<String?>(null) }
        var exportFile by remember { mutableStateOf<File?>(null) }
        var exportErr by remember { mutableStateOf<String?>(null) }

        AlertDialog(
            onDismissRequest = { if (!exporting) showExcelDialog = false },
            title = {
                Column {
                    Text("📊 Excel Grab & Shopee Tuần $weekNum (.xlsx)", fontSize = 15.5.sp, fontWeight = FontWeight.ExtraBold, color = brandPrimary)
                    Text("7 sheet ngày + Sheet 8 Tổng kết cả tuần", fontSize = 11.5.sp, color = Color.Gray)
                }
            },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Card(colors = CardDefaults.cardColors(containerColor = brandSoftBg), modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text("Cấu trúc từng Sheet ngày:", fontWeight = FontWeight.Bold, fontSize = 12.sp, color = brandDark)
                            Text("• Cột A: Thu nhập (+) • Cột B: Chi tiêu (−) • Cột C: Tổng kết cộng dồn", fontSize = 11.sp)
                            Text("• Cột D: Ghi chú / Lý do • Cột E: Nền tảng (Grab/Shopee) • Cột F: Tiền tip (+)", fontSize = 11.sp)
                            Text("• Sheet 8 [TongKet_Tuan$weekNum]: Tự cộng tổng Thu, Chi, Tổng kết, Tiền tip & km GPS cả 7 ngày!", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Color(0xFF004D40))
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
                        colors = ButtonDefaults.buttonColors(containerColor = brandPrimary)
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
    initialPlatform: DriverPlatform = DriverPlatform.GRAB,
    initialIncomeReason: String = "Đơn đồ ăn",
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

    var selectedPlatform by remember { mutableStateOf(initialPlatform) }
    var isIncome by remember { mutableStateOf(initialIsIncome) }
    var selectedIncomeReason by remember { mutableStateOf(if (initialIsIncome) initialIncomeReason.ifBlank { "Đơn đồ ăn" } else "") }
    var amountText by remember { mutableStateOf("") }
    var tipText by remember { mutableStateOf("") }
    var captionText by remember {
        mutableStateOf(
            when {
                !initialIsIncome -> "Đổ xăng"
                initialIncomeReason == "Tiền tip" -> "Tiền tip khách thưởng"
                else -> "Đơn #${priorOrders + 1}"
            }
        )
    }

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

    val isStandaloneTipMode = isIncome && selectedIncomeReason == "Tiền tip"
    val baseMag = remember(amountText) { DailyDiaryStore.parseMoneyVnd(amountText) }
    val bonusTipMag = remember(tipText, isIncome, isStandaloneTipMode) {
        if (!isIncome || isStandaloneTipMode) 0L else DailyDiaryStore.parseMoneyVnd(tipText)
    }
    val totalMag = baseMag + bonusTipMag
    val effectiveTipToSave = when {
        !isIncome -> 0L
        isStandaloneTipMode -> baseMag
        else -> bonusTipMag
    }
    val curSigned = if (totalMag == 0L) 0L else if (isIncome) totalMag else -totalMag
    val runningNet = priorNet + curSigned

    val mainLine = remember(selectedPlatform, captionText, curSigned, bonusTipMag, isStandaloneTipMode) {
        val c = captionText.trim()
        val platTag = selectedPlatform.label
        val mStr = if (curSigned != 0L) MinhDecisionEngine.formatSignedVnd(curSigned) else ""
        val tipSuffix = if (bonusTipMag > 0L && !isStandaloneTipMode) " (Tip +${MinhDecisionEngine.formatVnd(bonusTipMag)})" else ""
        when {
            c.isNotEmpty() && mStr.isNotEmpty() -> "$platTag • $c • $mStr$tipSuffix"
            mStr.isNotEmpty() -> "$platTag • $mStr$tipSuffix"
            c.isNotEmpty() -> "$platTag • $c"
            else -> ""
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
            title = if (isIncome) "Chụp ảnh đơn ${selectedPlatform.label} (+)" else "Chụp ảnh chi tiêu (−)",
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

    val accentColor = if (isIncome) Color(selectedPlatform.primaryColorHex) else Color(0xFFC62828)

    Dialog(onDismissRequest = { if (!saving) { cleanupTemps(); onDismiss() } }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding()) {
                val canSave = !saving && (tempPhotos.isNotEmpty() || totalMag > 0L || captionText.isNotBlank())
                fun triggerSave() {
                    if (!canSave) return
                    saving = true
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
                            autoExportExcel = autoExportExcel,
                            activePlatform = selectedPlatform.id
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
                            amountVnd = totalMag,
                            caption = captionText,
                            location = addrLine,
                            autoExportExcel = autoExportExcel,
                            timestampMs = createdMs,
                            platform = selectedPlatform.id,
                            incomeReason = if (isIncome) selectedIncomeReason else "",
                            tipVnd = effectiveTipToSave
                        )
                        withContext(Dispatchers.Main) {
                            saving = false
                            tempPhotos.clear()
                            onSaved(rec, excelPath)
                        }
                    }
                }

                // Top Bar (Đổi màu Cam Shopee / Xanh Grab / Đỏ Chi tiêu)
                Row(
                    Modifier.fillMaxWidth().background(accentColor).padding(horizontal = 8.dp, vertical = 6.dp),
                    Arrangement.SpaceBetween,
                    Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            if (isIncome) "Ghi thu ${selectedPlatform.label} (${selectedIncomeReason.ifBlank { "Thu nhập" }})"
                            else "Ghi chi tiêu (−)",
                            color = Color.White,
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp
                        )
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
                    Modifier.fillMaxWidth().height(215.dp).background(Color.Black).clipToBounds()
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

                // Form điền tiền siêu tốc
                Column(
                    Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    // Chọn nền tảng nhanh: Grab (xanh) / Shopee (cam)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        val isG = selectedPlatform == DriverPlatform.GRAB
                        val isS = selectedPlatform == DriverPlatform.SHOPEE
                        Button(
                            onClick = { selectedPlatform = DriverPlatform.GRAB },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (isG) Color(DriverPlatform.GRAB.primaryColorHex) else Color(0xFFE8F5E9),
                                contentColor = if (isG) Color.White else Color(DriverPlatform.GRAB.darkColorHex)
                            ),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                            modifier = Modifier.weight(1f).height(34.dp)
                        ) { Text(if (isG) "✓ G Grab" else "G Grab", fontWeight = FontWeight.ExtraBold, fontSize = 11.5.sp) }
                        Button(
                            onClick = { selectedPlatform = DriverPlatform.SHOPEE },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (isS) Color(DriverPlatform.SHOPEE.primaryColorHex) else Color(0xFFFFF3E0),
                                contentColor = if (isS) Color.White else Color(DriverPlatform.SHOPEE.darkColorHex)
                            ),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                            modifier = Modifier.weight(1f).height(34.dp)
                        ) { Text(if (isS) "✓ S Shopee" else "S Shopee", fontWeight = FontWeight.ExtraBold, fontSize = 11.5.sp) }
                    }

                    // Chọn + Thu / − Chi + Số tiền
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Button(
                            onClick = {
                                isIncome = true
                                if (selectedIncomeReason.isBlank()) selectedIncomeReason = "Đơn đồ ăn"
                                if (captionText.isBlank() || captionText in listOf("Đổ xăng", "Ăn cơm", "Uống nước", "Gửi xe")) {
                                    captionText = "Đơn #${priorOrders + 1}"
                                }
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (isIncome) Color(selectedPlatform.primaryColorHex) else Color(0xFFE0E0E0),
                                contentColor = if (isIncome) Color.White else Color.DarkGray
                            ),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                            modifier = Modifier.height(46.dp)
                        ) { Text("+ Thu", fontWeight = FontWeight.ExtraBold, fontSize = 12.5.sp) }

                        Button(
                            onClick = {
                                isIncome = false
                                tipText = ""
                                if (captionText.startsWith("Đơn #") || captionText.contains("tip", true)) captionText = "Đổ xăng"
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
                            label = {
                                Text(
                                    if (isStandaloneTipMode) "Tiền tip (VD: 10k, 20k)" else "Số tiền (VD: 25k)",
                                    fontSize = 11.sp
                                )
                            },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text),
                            modifier = Modifier.weight(1f)
                        )
                    }

                    // Dải chạm nhanh tiền
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        val quickAmts = when {
                            isStandaloneTipMode -> listOf("5k", "10k", "15k", "20k", "30k", "50k", "100k")
                            isIncome -> listOf("15k", "18k", "22k", "25k", "30k", "40k", "50k", "80k")
                            else -> listOf("15k", "20k", "30k", "40k", "50k", "70k", "100k")
                        }
                        quickAmts.forEach { q ->
                            AssistChip(onClick = { amountText = q }, label = { Text(q, fontSize = 11.sp, fontWeight = FontWeight.Bold) })
                        }
                    }

                    // Lý do thu nhập (có Tiền tip!) + Tiền tip kèm đơn
                    if (isIncome) {
                        Text("Lý do thu nhập:", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Color(selectedPlatform.darkColorHex))
                        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            val incomeReasons = listOf("Đơn đồ ăn", "Tiền tip", "Đơn giao hàng", "Chở khách", "Thưởng mốc", "Thưởng ngày")
                            incomeReasons.forEach { r ->
                                FilterChip(
                                    selected = selectedIncomeReason == r,
                                    onClick = {
                                        selectedIncomeReason = r
                                        if (r == "Tiền tip") {
                                            tipText = ""
                                            captionText = "Tiền tip khách thưởng"
                                        } else if (captionText == "Tiền tip khách thưởng" || captionText.isBlank()) {
                                            captionText = "Đơn #${priorOrders + 1}"
                                        }
                                    },
                                    label = {
                                        Text(
                                            if (r == "Tiền tip") "🎁 Tiền tip" else r,
                                            fontSize = 10.5.sp,
                                            fontWeight = if (selectedIncomeReason == r) FontWeight.ExtraBold else FontWeight.Medium
                                        )
                                    }
                                )
                            }
                        }

                        // Khi đang ghi đơn hàng -> cho phép bấm thêm Tiền tip kèm đơn siêu nhanh!
                        if (!isStandaloneTipMode) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                OutlinedTextField(
                                    value = tipText,
                                    onValueChange = { tipText = it },
                                    singleLine = true,
                                    label = { Text("🎁 Tiền tip kèm đơn (tùy chọn)", fontSize = 10.5.sp) },
                                    modifier = Modifier.weight(1f)
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    listOf("5k", "10k", "20k").forEach { tq ->
                                        FilledTonalButton(
                                            onClick = { tipText = tq },
                                            contentPadding = PaddingValues(horizontal = 7.dp, vertical = 0.dp),
                                            modifier = Modifier.height(36.dp)
                                        ) { Text("+$tq", fontSize = 10.5.sp, fontWeight = FontWeight.Bold) }
                                    }
                                }
                            }
                        }
                    }

                    // Chữ điền lên ảnh + gợi ý
                    OutlinedTextField(
                        value = captionText,
                        onValueChange = { captionText = it },
                        singleLine = true,
                        label = { Text("Ghi chú lên ảnh & Excel", fontSize = 11.sp) },
                        modifier = Modifier.fillMaxWidth()
                    )

                    if (!isIncome) {
                        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            listOf("Đổ xăng", "Ăn cơm", "Uống nước", "Gửi xe", "Sửa xe", "Nạp ví").forEach { c ->
                                AssistChip(onClick = { captionText = c }, label = { Text(c, fontSize = 10.5.sp) })
                            }
                        }
                    }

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
                            else "✓ Lưu [${selectedPlatform.label}] (${MinhDecisionEngine.formatSignedVnd(runningNet)})",
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 13.sp
                        )
                    }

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
