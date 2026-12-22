package com.smartwarehouse.scanner.ui.search

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.foundation.*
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.smartwarehouse.scanner.search.*
import java.util.Locale

@SuppressLint("BatteryLife")
private fun requestIgnoreBatteryOptimizations(ctx: android.content.Context) {
    runCatching {
        val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
            data = Uri.parse("package:${ctx.packageName}")
        }
        ctx.startActivity(intent)
    }.onFailure {
        runCatching { ctx.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }
    }
}

@Composable
fun GrabFuelAndGpsDialog(
    activeDayKey: String,
    activeDateLabel: String,
    onToggleGpsTracking: (Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    val ctx = LocalContext.current
    val ver by GrabGpsFuelStore.version.collectAsState()
    val isTracking by GrabGpsFuelStore.isTrackingRunning.collectAsState()

    val track = remember(ver, activeDayKey) { GrabGpsFuelStore.getDayTrack(ctx, activeDayKey) }
    val fuelRecords = remember(ver) { GrabGpsFuelStore.loadFuelRecords(ctx) }
    val fuelSettings = remember(ver) { GrabGpsFuelStore.loadFuelSettings(ctx) }
    val eff = remember(ver, activeDayKey) { GrabGpsFuelStore.getEfficiencySummary(ctx, activeDayKey) }

    var amountTxt by remember { mutableStateOf("50k") }
    var priceTxt by remember(fuelSettings.lastPricePerLiterVnd) { mutableStateOf(fuelSettings.lastPricePerLiterVnd.toString()) }
    var odoTxt by remember { mutableStateOf("") }
    var noteTxt by remember { mutableStateOf("") }
    var syncToExpense by remember { mutableStateOf(true) }
    var showCostSettings by remember { mutableStateOf(false) }
    var showManualKmDialog by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf<String?>(null) }

    val parsedAmount = remember(amountTxt) { DailyDiaryStore.parseMoneyVnd(amountTxt) }
    val parsedPrice = remember(priceTxt) { DailyDiaryStore.parseMoneyVnd(priceTxt).coerceAtLeast(1_000L) }
    val previewLiters = if (parsedAmount > 0L) parsedAmount.toDouble() / parsedPrice.toDouble() else 0.0

    val pm = remember { ctx.getSystemService(android.content.Context.POWER_SERVICE) as PowerManager }
    val batteryUnrestricted = remember(ver) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) pm.isIgnoringBatteryOptimizations(ctx.packageName) else true
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
                // Header
                Row(
                    Modifier.fillMaxWidth().background(Color(0xFF0D47A1)).padding(horizontal = 10.dp, vertical = 8.dp),
                    Arrangement.SpaceBetween,
                    Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("⛽ Đổ Xăng & Đo GPS Thực Tế", color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 15.sp)
                        Text("Đo đường chạy ngầm kiểu Relive • Tính lít xăng & VNĐ/km", color = Color(0xFFBBDEFB), fontSize = 10.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    IconButton(onClick = { showCostSettings = true }, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Default.Settings, "Cài đặt chi phí xe", tint = Color(0xFFFFD54F))
                    }
                    IconButton(onClick = onDismiss, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Default.Close, "Đóng", tint = Color.White)
                    }
                }

                LazyColumn(
                    Modifier.fillMaxSize().padding(horizontal = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(9.dp),
                    contentPadding = PaddingValues(top = 8.dp, bottom = 36.dp)
                ) {
                    // 1. Thẻ GPS Đo Quãng Đường Thực Tế (Kiểu Relive) + Bản đồ vệt đường đi
                    item(key = "gps_relive_card") {
                        Card(
                            shape = RoundedCornerShape(14.dp),
                            colors = CardDefaults.cardColors(containerColor = Color(0xFF0B192C)),
                            border = BorderStroke(1.2.dp, if (isTracking) Color(0xFF00E676) else Color(0xFF37474F)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(Modifier.padding(11.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            if (isTracking) "🛰️ ĐANG ĐO GPS NGẦM (BÁM ĐƯỜNG)" else "🛰️ Đo km GPS ngầm (đang tắt)",
                                            color = if (isTracking) Color(0xFF00E676) else Color(0xFFB0BEC5),
                                            fontWeight = FontWeight.ExtraBold,
                                            fontSize = 12.5.sp
                                        )
                                        Text(
                                            "Cộng dồn từng đoạn cong thực tế (không đo đường chim bay, tự lọc nhiễu khi dừng đèn đỏ)",
                                            color = Color(0xFFCFD8DC),
                                            fontSize = 10.5.sp
                                        )
                                    }
                                    Switch(
                                        checked = isTracking,
                                        onCheckedChange = { onToggleGpsTracking(it) }
                                    )
                                }

                                // 3 chỉ số sống GPS ngày đang xem
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Surface(shape = RoundedCornerShape(8.dp), color = Color(0xFF132A46), modifier = Modifier.weight(1f)) {
                                        Column(Modifier.padding(7.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                            Text("Ngày $activeDateLabel", fontSize = 9.5.sp, color = Color(0xFF90CAF9), maxLines = 1)
                                            Text(GrabGpsFuelLogic.formatKm(track.totalKm()), fontSize = 14.sp, fontWeight = FontWeight.ExtraBold, color = Color(0xFF00E676))
                                        }
                                    }
                                    Surface(shape = RoundedCornerShape(8.dp), color = Color(0xFF132A46), modifier = Modifier.weight(1f)) {
                                        Column(Modifier.padding(7.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                            Text("Từ lần đổ trước", fontSize = 9.5.sp, color = Color(0xFFFFD54F), maxLines = 1)
                                            Text(GrabGpsFuelLogic.formatKm(eff.kmSinceLastFill), fontSize = 14.sp, fontWeight = FontWeight.ExtraBold, color = Color(0xFFFFD54F))
                                        }
                                    }
                                    Surface(shape = RoundedCornerShape(8.dp), color = Color(0xFF132A46), modifier = Modifier.weight(1f)) {
                                        Column(Modifier.padding(7.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                            Text("Di chuyển", fontSize = 9.5.sp, color = Color(0xFFCFD8DC), maxLines = 1)
                                            Text(GrabGpsFuelLogic.formatDuration(track.activeMovingSeconds), fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Color.White)
                                        }
                                    }
                                }

                                // Mini bản đồ vẽ vệt đường đã chạy trong ngày kiểu Relive
                                if (track.trailPoints.size >= 2) {
                                    ReliveMiniTrailCanvas(
                                        points = track.trailPoints,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(105.dp)
                                            .clip(RoundedCornerShape(9.dp))
                                            .background(Color(0xFF07111E))
                                    )
                                }

                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    OutlinedButton(
                                        onClick = { showManualKmDialog = true },
                                        border = BorderStroke(0.8.dp, Color(0xFF64B5F6)),
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                        modifier = Modifier.weight(1f).height(32.dp)
                                    ) {
                                        Text("+ Cộng bù km tay", color = Color(0xFF90CAF9), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                    }
                                    if (!batteryUnrestricted) {
                                        OutlinedButton(
                                            onClick = { requestIgnoreBatteryOptimizations(ctx) },
                                            border = BorderStroke(0.8.dp, Color(0xFFFFD54F)),
                                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                            modifier = Modifier.weight(1f).height(32.dp)
                                        ) {
                                            Text("⚡ Pin không hạn chế", color = Color(0xFFFFD54F), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // 2. Bảng Phân Tích Tiêu Hao Nhiên Liệu & Chi Phí Xe (VNĐ/km)
                    item(key = "fuel_efficiency_card") {
                        Card(
                            shape = RoundedCornerShape(12.dp),
                            colors = CardDefaults.cardColors(containerColor = Color(0xFFFFF8E1)),
                            border = BorderStroke(0.9.dp, Color(0xFFFFB300)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                                    Text("📊 Định mức tiêu hao & Chi phí xe", fontWeight = FontWeight.ExtraBold, fontSize = 13.sp, color = Color(0xFFE65100))
                                    Text(
                                        if (eff.isMeasuredFromHistory) "Đo thực tế ✓" else "Ước tính mặc định",
                                        fontSize = 10.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = if (eff.isMeasuredFromHistory) Color(0xFF2E7D32) else Color.Gray
                                    )
                                }
                                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                                    Column {
                                        Text("Hiệu suất xe", fontSize = 10.5.sp, color = Color.DarkGray)
                                        Text(
                                            if (eff.avgKmPerLiter != null && eff.avgLitersPer100Km != null)
                                                "${String.format(Locale.US, "%.1f", eff.avgKmPerLiter)} km/lít (${String.format(Locale.US, "%.2f", eff.avgLitersPer100Km)}L/100km)"
                                            else "Cần thêm 1 lần đổ sau khi chạy km",
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.ExtraBold,
                                            color = Color(0xFF1B5E20)
                                        )
                                    }
                                    Column(horizontalAlignment = Alignment.End) {
                                        Text("Chi phí / 1 km", fontSize = 10.5.sp, color = Color.DarkGray)
                                        Text(
                                            "${eff.effectiveFuelVndPerKm.toLong()}đ xăng + ${eff.maintenanceVndPerKm.toLong()}đ xe",
                                            fontSize = 11.5.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = Color(0xFFC62828)
                                        )
                                    }
                                }
                                HorizontalDivider(color = Color(0xFFFFE082))
                                Text(
                                    "Hôm nay (${GrabGpsFuelLogic.formatKm(track.totalKm())}): Xăng ~${MinhDecisionEngine.formatVnd(eff.estimatedFuelCostForTodayKmVnd)} • Khấu hao nhớt/lốp ~${MinhDecisionEngine.formatVnd(eff.estimatedMaintenanceForTodayKmVnd)} → Tổng ~${MinhDecisionEngine.formatVnd(eff.totalEstimatedCostTodayVnd())}",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color(0xFF4E342E)
                                )
                            }
                        }
                    }

                    // 3. Form Ghi Lần Đổ Xăng Mới
                    item(key = "fuel_form_card") {
                        Card(
                            shape = RoundedCornerShape(12.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                            border = BorderStroke(0.8.dp, Color(0xFF1565C0)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                                Text("⛽ Ghi lần đổ xăng mới", fontWeight = FontWeight.ExtraBold, fontSize = 13.5.sp, color = Color(0xFF0D47A1))
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    OutlinedTextField(
                                        value = amountTxt,
                                        onValueChange = { amountTxt = it },
                                        singleLine = true,
                                        label = { Text("Số tiền đổ (VD: 50k)", fontSize = 10.5.sp) },
                                        modifier = Modifier.weight(1f)
                                    )
                                    OutlinedTextField(
                                        value = priceTxt,
                                        onValueChange = { priceTxt = it },
                                        singleLine = true,
                                        label = { Text("Giá 1 lít (VNĐ/L)", fontSize = 10.5.sp) },
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                        modifier = Modifier.weight(1f)
                                    )
                                }

                                // Chọn nhanh số tiền đổ xăng
                                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                    listOf("30k", "50k", "60k", "70k", "80k", "100k").forEach { q ->
                                        AssistChip(onClick = { amountTxt = q }, label = { Text(q, fontSize = 11.sp, fontWeight = FontWeight.Bold) })
                                    }
                                }

                                Surface(shape = RoundedCornerShape(8.dp), color = Color(0xFFE3F2FD), modifier = Modifier.fillMaxWidth()) {
                                    Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text(
                                            "⛽ Quy đổi: ${GrabGpsFuelLogic.formatLiters(previewLiters)} (với giá ${MinhDecisionEngine.formatVnd(parsedPrice)}/lít)",
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.ExtraBold,
                                            color = Color(0xFF0D47A1)
                                        )
                                        Text(
                                            "Quãng đường GPS từ lần đổ trước: ${GrabGpsFuelLogic.formatKm(eff.kmSinceLastFill)}" +
                                                if (eff.kmSinceLastFill >= 1.0 && previewLiters > 0.01)
                                                    " → ~${String.format(Locale.US, "%.1f", eff.kmSinceLastFill / previewLiters)} km/lít"
                                                else " (hoặc nhập ODO bên dưới)",
                                            fontSize = 11.sp,
                                            color = Color(0xFF1565C0)
                                        )
                                    }
                                }

                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    OutlinedTextField(
                                        value = odoTxt,
                                        onValueChange = { odoTxt = it },
                                        singleLine = true,
                                        label = { Text("Số ODO đồng hồ xe (tùy chọn)", fontSize = 10.sp) },
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                        modifier = Modifier.weight(1f)
                                    )
                                    OutlinedTextField(
                                        value = noteTxt,
                                        onValueChange = { noteTxt = it },
                                        singleLine = true,
                                        label = { Text("Ghi chú (VD: RON95)", fontSize = 10.sp) },
                                        modifier = Modifier.weight(1f)
                                    )
                                }

                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Checkbox(checked = syncToExpense, onCheckedChange = { syncToExpense = it })
                                    Text("Tự ghi trừ vào Chi tiêu Grab hôm nay & Excel tuần", fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                                }

                                Button(
                                    enabled = parsedAmount > 0L,
                                    onClick = {
                                        val parsedOdo = odoTxt.replace(",", ".").trim().toDoubleOrNull()
                                        val rec = GrabGpsFuelStore.recordFuelFill(
                                            ctx = ctx,
                                            amountVnd = parsedAmount,
                                            pricePerLiterVnd = parsedPrice,
                                            odoKm = parsedOdo,
                                            note = noteTxt,
                                            syncToGrabExpense = syncToExpense
                                        )
                                        odoTxt = ""
                                        noteTxt = ""
                                        notice = if (rec.kmPerLiter != null) {
                                            "✓ Đã lưu đổ ${GrabGpsFuelLogic.formatLiters(rec.liters)}! Chặng vừa rồi: ${GrabGpsFuelLogic.formatKm(rec.kmUsedForCalc)} (${String.format(Locale.US, "%.1f", rec.kmPerLiter)} km/lít • ${rec.vndPerKm?.toLong()}đ/km)."
                                        } else {
                                            "✓ Đã lưu mốc đổ ${GrabGpsFuelLogic.formatLiters(rec.liters)} (${MinhDecisionEngine.formatVnd(rec.amountVnd)}). Lần đổ tiếp theo app sẽ tự báo mức tiêu hao chính xác!"
                                        }
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0D47A1)),
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.fillMaxWidth().height(42.dp)
                                ) {
                                    Icon(Icons.Default.Save, null, Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("✓ Lưu lần đổ xăng này", fontWeight = FontWeight.ExtraBold, fontSize = 13.sp)
                                }
                            }
                        }
                    }

                    notice?.let { msg ->
                        item(key = "fuel_notice") {
                            Text(msg, fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = Color(0xFF1B5E20))
                        }
                    }

                    // 4. Lịch sử các lần đổ xăng & mức tiêu hao từng đợt
                    item(key = "fuel_hist_header") {
                        Text(
                            "📜 Lịch sử đổ xăng (${fuelRecords.size} lần • Tổng ${GrabGpsFuelLogic.formatLiters(eff.totalLiters)} / ${MinhDecisionEngine.formatVnd(eff.totalFuelSpentVnd)})",
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.5.sp,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }

                    if (fuelRecords.isEmpty()) {
                        item(key = "fuel_empty") {
                            Text("Chưa có lần đổ xăng nào được lưu.", fontSize = 12.sp, color = Color.Gray)
                        }
                    } else {
                        items(fuelRecords, key = { it.id }) { item ->
                            Card(
                                shape = RoundedCornerShape(10.dp),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text("${item.timeLabel} • ${item.dateLabel}" + if (item.note.isNotBlank()) " • ${item.note}" else "", fontSize = 10.5.sp, color = Color.Gray, fontWeight = FontWeight.SemiBold)
                                        Text(
                                            "${MinhDecisionEngine.formatVnd(item.amountVnd)} = ${GrabGpsFuelLogic.formatLiters(item.liters)} (giá ${MinhDecisionEngine.formatVnd(item.pricePerLiterVnd)}/L)",
                                            fontSize = 12.5.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                        if (item.kmPerLiter != null && item.vndPerKm != null) {
                                            Text(
                                                "Chạy ${GrabGpsFuelLogic.formatKm(item.kmUsedForCalc)} → ${String.format(Locale.US, "%.1f", item.kmPerLiter)} km/lít • ${String.format(Locale.US, "%.2f", item.litersPer100Km ?: 0.0)}L/100km • ${item.vndPerKm.toLong()}đ/km",
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = Color(0xFF1B5E20)
                                            )
                                        } else {
                                            Text(
                                                if (item.odoKm != null) "Mốc ODO: ${String.format(Locale.US, "%.1f", item.odoKm)} km (chờ lần đổ kế tiếp)"
                                                else "Lần đổ làm mốc tính tiêu hao cho đợt sau",
                                                fontSize = 10.5.sp,
                                                color = Color(0xFF1565C0)
                                            )
                                        }
                                    }
                                    IconButton(onClick = { GrabGpsFuelStore.deleteFuelRecord(ctx, item.id) }, modifier = Modifier.size(28.dp)) {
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

    // Dialog cộng bù km bằng tay
    if (showManualKmDialog) {
        var extraKmTxt by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showManualKmDialog = false },
            title = { Text("Cộng bù km (nếu quên bật GPS)", fontSize = 15.5.sp, fontWeight = FontWeight.Bold) },
            text = {
                OutlinedTextField(
                    value = extraKmTxt,
                    onValueChange = { extraKmTxt = it },
                    label = { Text("Số km cần cộng thêm (VD: 12.5)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(onClick = {
                    val v = extraKmTxt.replace(",", ".").toDoubleOrNull() ?: 0.0
                    if (v > 0.0) {
                        GrabGpsFuelStore.addManualExtraKm(ctx, activeDayKey, v)
                        notice = "✓ Đã cộng thêm ${GrabGpsFuelLogic.formatKm(v)} vào ngày $activeDateLabel!"
                    }
                    showManualKmDialog = false
                }) { Text("Cộng thêm") }
            },
            dismissButton = { TextButton(onClick = { showManualKmDialog = false }) { Text("Hủy") } }
        )
    }

    // Dialog cài đặt mức khấu hao xe & giá xăng mặc định
    if (showCostSettings) {
        var fallbackTxt by remember(fuelSettings) { mutableStateOf(fuelSettings.fallbackFuelVndPerKm.toString()) }
        var maintTxt by remember(fuelSettings) { mutableStateOf(fuelSettings.maintenanceVndPerKm.toString()) }
        AlertDialog(
            onDismissRequest = { showCostSettings = false },
            title = { Text("⚙️ Cài đặt chi phí xe / km", fontSize = 15.5.sp, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Dùng để ước tính chi phí chạy xe hàng ngày theo số km GPS đo được.", fontSize = 11.5.sp, color = Color.Gray)
                    OutlinedTextField(
                        value = fallbackTxt,
                        onValueChange = { fallbackTxt = it },
                        label = { Text("Tiền xăng ước tính/km khi chưa đo (VNĐ)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = maintTxt,
                        onValueChange = { maintTxt = it },
                        label = { Text("Khấu hao nhớt, lốp, bảo dưỡng/km (VNĐ)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    GrabGpsFuelStore.saveFuelSettings(
                        ctx,
                        fuelSettings.copy(
                            fallbackFuelVndPerKm = DailyDiaryStore.parseMoneyVnd(fallbackTxt).coerceAtLeast(50L),
                            maintenanceVndPerKm = DailyDiaryStore.parseMoneyVnd(maintTxt).coerceAtLeast(0L)
                        )
                    )
                    showCostSettings = false
                }) { Text("Lưu") }
            },
            dismissButton = { TextButton(onClick = { showCostSettings = false }) { Text("Hủy") } }
        )
    }
}

@Composable
private fun ReliveMiniTrailCanvas(points: List<GpsTrailPoint>, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.padding(10.dp)) {
        if (points.size < 2) return@Canvas
        val minLat = points.minOf { it.lat }
        val maxLat = points.maxOf { it.lat }
        val minLng = points.minOf { it.lng }
        val maxLng = points.maxOf { it.lng }
        val latSpan = (maxLat - minLat).coerceAtLeast(0.0005)
        val lngSpan = (maxLng - minLng).coerceAtLeast(0.0005)

        val pad = 12f
        val drawW = (size.width - pad * 2f).coerceAtLeast(1f)
        val drawH = (size.height - pad * 2f).coerceAtLeast(1f)

        fun ptOffset(p: GpsTrailPoint): Offset {
            val x = pad + (((p.lng - minLng) / lngSpan) * drawW).toFloat()
            val y = size.height - pad - (((p.lat - minLat) / latSpan) * drawH).toFloat()
            return Offset(x, y)
        }

        val path = Path()
        points.forEachIndexed { idx, p ->
            val o = ptOffset(p)
            if (idx == 0) path.moveTo(o.x, o.y) else path.lineTo(o.x, o.y)
        }

        drawPath(
            path = path,
            color = Color(0xFF00E676),
            style = Stroke(width = 5f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
        // Điểm xuất phát (xanh dương) & điểm hiện tại (vàng)
        drawCircle(color = Color(0xFF40C4FF), radius = 7f, center = ptOffset(points.first()))
        drawCircle(color = Color(0xFFFFD54F), radius = 8f, center = ptOffset(points.last()))
    }
}
