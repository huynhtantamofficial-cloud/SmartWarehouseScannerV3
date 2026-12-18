package com.smartwarehouse.scanner.ui.search

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import com.smartwarehouse.scanner.search.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Calendar

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PersonalExpenseDialog(onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val expVer by PersonalExpenseStore.version.collectAsState()
    val diaryVer by DailyDiaryStore.version.collectAsState()
    val progVer by MinhProgressStore.version.collectAsState()

    var weekOffset by remember { mutableIntStateOf(0) } // 0 = tuần hiện tại, -1 = tuần trước
    val anchorMs = remember(weekOffset) {
        Calendar.getInstance().apply { add(Calendar.WEEK_OF_YEAR, weekOffset) }.timeInMillis
    }
    val weekDays = remember(anchorMs) { WeeklyExpenseXlsxExporter.weekDaysFor(anchorMs) }
    val weekNum = weekDays.first().weekNumber
    val todayKey = remember { WeeklyExpenseXlsxExporter.formatDayKeyFromMs(System.currentTimeMillis()) }

    var includeDiaryInView by remember { mutableStateOf(true) }
    var selectedDayFilter by remember(weekOffset) { mutableStateOf<String?>(null) } // null = Cả tuần

    val weekEntries = remember(expVer, diaryVer, anchorMs, includeDiaryInView) {
        PersonalExpenseStore.mergedEntriesForWeek(ctx, anchorMs, includeDiaryInView)
    }
    val visibleEntries = remember(weekEntries, selectedDayFilter) {
        if (selectedDayFilter == null) weekEntries else weekEntries.filter { it.dayKey == selectedDayFilter }
    }
    val prog = remember(progVer) { MinhProgressStore.load(ctx) }
    val todayTotalSpent = remember(expVer, diaryVer, todayKey) {
        DailyDisciplineStore.todayExpenseTotalVnd(ctx, todayKey)
    }
    val keptToday = prog.dailyBudgetLimitVnd - todayTotalSpent

    val weekIncome = remember(weekEntries) { weekEntries.filter { it.isIncome }.sumOf { it.amountVnd } }
    val weekExpense = remember(weekEntries) { weekEntries.filter { !it.isIncome }.sumOf { it.amountVnd } }

    // Form nhập nhanh
    var isIncome by remember { mutableStateOf(false) } // mặc định "-" (Chi)
    var amountTxt by remember { mutableStateOf("") }
    var reasonTxt by remember { mutableStateOf("") }
    var locationTxt by remember { mutableStateOf(PersonalExpenseStore.getRecentShortLocations(ctx).firstOrNull().orEmpty()) }
    var fetchingLoc by remember { mutableStateOf(false) }
    var nearbyShortLocs by remember { mutableStateOf<List<String>>(PersonalExpenseStore.getRecentShortLocations(ctx)) }
    var showLocPicker by remember { mutableStateOf(false) }

    var editingEntry by remember { mutableStateOf<ExpenseEntry?>(null) }
    var showExportDialog by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf<String?>(null) }
    var hookFeedback by remember { mutableStateOf<ExpenseHookFeedback?>(null) }

    fun fetchGpsShort() {
        fetchingLoc = true
        scope.launch(Dispatchers.IO) {
            val list = PersonalExpenseStore.fetchShortLocations(ctx)
            withContext(Dispatchers.Main) {
                fetchingLoc = false
                nearbyShortLocs = list
                if (list.isNotEmpty()) {
                    locationTxt = list.first()
                    notice = "Đã lấy định vị gọn: ${list.first()}"
                } else {
                    notice = "Chưa lấy được GPS — bạn có thể tự gõ vị trí ngắn."
                }
            }
        }
    }

    val locPermLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { res ->
        if (res.values.any { it }) fetchGpsShort()
        else notice = "Chưa cấp quyền vị trí — bạn có thể tự gõ tay."
    }

    fun requestGpsOrFetch() {
        val fine = ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val coarse = ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (fine || coarse) fetchGpsShort()
        else locPermLauncher.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
    }

    // Tự động lấy định vị ngắn lần đầu nếu ô vị trí đang trống và đã có quyền GPS
    LaunchedEffect(Unit) {
        if (locationTxt.isBlank()) {
            val fine = ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
            val coarse = ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
            if (fine || coarse) fetchGpsShort()
        }
    }

    fun saveQuickEntry() {
        val parsed = DailyDiaryStore.parseMoneyVnd(amountTxt)
        if (parsed <= 0L) {
            notice = "Vui lòng nhập số tiền (VD: 25k, 50000)"
            return
        }
        // Nếu đang xem ngày cụ thể trong tuần thì gắn ngày đó, không thì gắn thời điểm hiện tại
        val targetMs = if (selectedDayFilter != null && selectedDayFilter != todayKey) {
            val dayIdx = weekDays.indexOfFirst { it.dayKey == selectedDayFilter }
            if (dayIdx >= 0) {
                val nowCal = Calendar.getInstance()
                val base = WeeklyExpenseXlsxExporter.weekMondayMs(anchorMs)
                Calendar.getInstance().apply {
                    timeInMillis = base
                    add(Calendar.DAY_OF_MONTH, dayIdx)
                    set(Calendar.HOUR_OF_DAY, nowCal.get(Calendar.HOUR_OF_DAY))
                    set(Calendar.MINUTE, nowCal.get(Calendar.MINUTE))
                }.timeInMillis
            } else System.currentTimeMillis()
        } else System.currentTimeMillis()

        val (saved, fb) = PersonalExpenseStore.addEntryAndEvaluate(
            ctx = ctx,
            isIncome = isIncome,
            amountVnd = parsed,
            reason = reasonTxt,
            location = locationTxt,
            timestampMs = targetMs
        )
        amountTxt = ""
        reasonTxt = ""
        hookFeedback = fb
        notice = "✓ Đã tự lưu: ${MinhDecisionEngine.formatSignedVnd(saved.signedAmount())} • ${saved.reason}"
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
                // Header
                Row(
                    Modifier.fillMaxWidth().background(Color(0xFF1B5E20)).padding(horizontal = 10.dp, vertical = 7.dp),
                    Arrangement.SpaceBetween,
                    Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Chi Tiêu & Xuất Excel Tuần", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("7 sheet ngày + Sheet 8 Báo cáo Tuần $weekNum", color = Color(0xFFC8E6C9), fontSize = 10.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Button(
                        onClick = { showExportDialog = true },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFFD54F), contentColor = Color.Black),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                        modifier = Modifier.height(32.dp)
                    ) {
                        Icon(Icons.Default.TableChart, null, Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Xuất Excel", fontSize = 11.5.sp, fontWeight = FontWeight.ExtraBold)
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
                    // 1. Khung Nhập Nhanh: [+] [-] Số tiền + Lý do + Vị trí ngắn + Lưu ngay
                    item(key = "quick_entry_card") {
                        Card(
                            shape = RoundedCornerShape(12.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                            border = BorderStroke(1.dp, if (isIncome) Color(0xFF2E7D32) else Color(0xFFC62828)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                                // Hàng 1: Nút [-] [+] và ô Số tiền
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Button(
                                        onClick = { isIncome = false },
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = if (!isIncome) Color(0xFFC62828) else Color(0xFFE0E0E0),
                                            contentColor = if (!isIncome) Color.White else Color.DarkGray
                                        ),
                                        contentPadding = PaddingValues(0.dp),
                                        modifier = Modifier.size(46.dp)
                                    ) {
                                        Text("−", fontSize = 22.sp, fontWeight = FontWeight.ExtraBold)
                                    }
                                    Button(
                                        onClick = { isIncome = true },
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = if (isIncome) Color(0xFF2E7D32) else Color(0xFFE0E0E0),
                                            contentColor = if (isIncome) Color.White else Color.DarkGray
                                        ),
                                        contentPadding = PaddingValues(0.dp),
                                        modifier = Modifier.size(46.dp)
                                    ) {
                                        Text("+", fontSize = 22.sp, fontWeight = FontWeight.ExtraBold)
                                    }
                                    OutlinedTextField(
                                        value = amountTxt,
                                        onValueChange = { amountTxt = it },
                                        singleLine = true,
                                        label = { Text(if (isIncome) "Thu (+ VNĐ, VD: 500k)" else "Chi (− VNĐ, VD: 25k)", fontSize = 11.sp) },
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text),
                                        modifier = Modifier.weight(1f)
                                    )
                                }

                                // Dải chọn nhanh số tiền phổ biến (1 chạm)
                                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                    listOf("15k", "20k", "25k", "30k", "35k", "50k", "100k").forEach { quick ->
                                        AssistChip(
                                            onClick = { amountTxt = quick },
                                            label = { Text(quick, fontSize = 11.sp, fontWeight = FontWeight.Bold) }
                                        )
                                    }
                                }

                                // Hàng 2: 1 dòng Lý do
                                OutlinedTextField(
                                    value = reasonTxt,
                                    onValueChange = { reasonTxt = it },
                                    singleLine = true,
                                    label = { Text("Lý do (VD: Ăn sáng, Cơm trưa, Đổ xăng...)", fontSize = 11.sp) },
                                    modifier = Modifier.fillMaxWidth()
                                )

                                // Dải gợi ý lý do 1 chạm
                                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                    val suggestions = if (isIncome) listOf("Lương", "Tăng ca", "Thưởng", "Thu thêm")
                                    else listOf("Ăn sáng", "Cơm trưa", "Ăn tối", "Đổ xăng", "Mua nước", "Gửi cha mẹ")
                                    suggestions.forEach { sg ->
                                        AssistChip(
                                            onClick = { reasonTxt = sg },
                                            label = { Text(sg, fontSize = 10.5.sp) }
                                        )
                                    }
                                }

                                // Hàng 3: 1 dòng Vị trí ngắn gọn + Nút lấy GPS + Chọn vị trí gần đây
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                    OutlinedTextField(
                                        value = locationTxt,
                                        onValueChange = { locationTxt = it },
                                        singleLine = true,
                                        label = { Text("Vị trí ngắn gọn (tự sửa được)", fontSize = 11.sp) },
                                        modifier = Modifier.weight(1f)
                                    )
                                    FilledTonalIconButton(
                                        onClick = { requestGpsOrFetch() },
                                        modifier = Modifier.size(44.dp)
                                    ) {
                                        if (fetchingLoc) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                                        else Icon(Icons.Default.MyLocation, "Lấy định vị gọn")
                                    }
                                    FilledTonalIconButton(
                                        onClick = { showLocPicker = true },
                                        modifier = Modifier.size(44.dp)
                                    ) {
                                        Icon(Icons.Default.Place, "Chọn vị trí gần đây")
                                    }
                                }

                                // Hàng 4: Nút Lưu ngay
                                Button(
                                    onClick = { saveQuickEntry() },
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = if (isIncome) Color(0xFF2E7D32) else Color(0xFFC62828)
                                    ),
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.fillMaxWidth().height(42.dp)
                                ) {
                                    Icon(Icons.Default.Save, null, Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        if (isIncome) "✓ Tự lưu khoản THU (+)" else "✓ Tự lưu khoản CHI (−)",
                                        fontWeight = FontWeight.ExtraBold,
                                        fontSize = 13.sp
                                    )
                                }
                                Text(
                                    "Mẹo chống trùng: Có chụp ảnh ghi bên Nhật ký; chi nhanh không ảnh ghi tại đây (tự cộng gộp sang Kỷ luật & Excel).",
                                    fontSize = 10.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    notice?.let { msg ->
                        item(key = "exp_notice") {
                            Text(msg, fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = Color(0xFF1565C0))
                        }
                    }

                    hookFeedback?.let { fb ->
                        item(key = "exp_hook_fb") {
                            val bg = if (fb.isPositive) Color(0xFFE8F5E9) else Color(0xFFFFEBEE)
                            val bd = if (fb.isPositive) Color(0xFF2E7D32) else Color(0xFFC62828)
                            Card(
                                shape = RoundedCornerShape(10.dp),
                                colors = CardDefaults.cardColors(containerColor = bg),
                                border = BorderStroke(1.dp, bd),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(Modifier.padding(9.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                                        Text(fb.headline, fontWeight = FontWeight.ExtraBold, fontSize = 12.sp, color = bd, modifier = Modifier.weight(1f))
                                        IconButton(onClick = { hookFeedback = null }, modifier = Modifier.size(22.dp)) {
                                            Icon(Icons.Default.Close, "Ẩn", modifier = Modifier.size(15.dp), tint = bd)
                                        }
                                    }
                                    Text(fb.detail, fontSize = 11.sp, color = Color.DarkGray)
                                    if (fb.unlockedRescueXp > 0 && prog.pendingRescueXp > 0) {
                                        Button(
                                            onClick = {
                                                MinhProgressStore.claimFridayRescue(ctx, todayKey)
                                                hookFeedback = null
                                                notice = "🤖 Cứu ván Friday thành công! Đã gỡ lại +${prog.pendingRescueXp} XP."
                                            },
                                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1565C0)),
                                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                            modifier = Modifier.fillMaxWidth().height(32.dp)
                                        ) {
                                            Text("🤖 Cứu ván Friday (+${prog.pendingRescueXp} XP)", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // 2. Thanh điều hướng Tuần + Tóm tắt Hôm nay & Tuần
                    item(key = "week_summary_bar") {
                        Card(
                            shape = RoundedCornerShape(10.dp),
                            colors = CardDefaults.cardColors(containerColor = Color(0xFFE8F5E9)),
                            border = BorderStroke(0.8.dp, Color(0xFF43A047)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(Modifier.padding(9.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                                    OutlinedButton(
                                        onClick = { weekOffset -= 1 },
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                        modifier = Modifier.height(28.dp)
                                    ) { Text("◀ Tuần trước", fontSize = 10.5.sp) }
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        Text("Tuần $weekNum (${weekDays.first().dateStr.take(5)} – ${weekDays.last().dateStr})", fontWeight = FontWeight.ExtraBold, fontSize = 12.sp, color = Color(0xFF1B5E20))
                                        if (weekOffset != 0) {
                                            Text("Về tuần này", fontSize = 10.sp, color = Color(0xFF1565C0), fontWeight = FontWeight.Bold, modifier = Modifier.clickable { weekOffset = 0 })
                                        }
                                    }
                                    OutlinedButton(
                                        onClick = { weekOffset += 1 },
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                        modifier = Modifier.height(28.dp)
                                    ) { Text("Tuần sau ▶", fontSize = 10.5.sp) }
                                }
                                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                                    Text("Thu tuần: +${MinhDecisionEngine.formatVnd(weekIncome)}", fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = Color(0xFF2E7D32))
                                    Text("Chi tuần: -${MinhDecisionEngine.formatVnd(weekExpense)}", fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = Color(0xFFC62828))
                                }
                                Text(
                                    if (keptToday >= 0L) "Hôm nay: Đã chi ${MinhDecisionEngine.formatVnd(todayTotalSpent)} / ${MinhDecisionEngine.formatVnd(prog.dailyBudgetLimitVnd)} → Còn giữ ${MinhDecisionEngine.formatSignedVnd(keptToday)}"
                                    else "Hôm nay: Đã chi ${MinhDecisionEngine.formatVnd(todayTotalSpent)} / ${MinhDecisionEngine.formatVnd(prog.dailyBudgetLimitVnd)} → Vượt ${MinhDecisionEngine.formatSignedVnd(keptToday)}",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (keptToday >= 0L) Color(0xFF004D40) else Color(0xFFB71C1C)
                                )
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Checkbox(checked = includeDiaryInView, onCheckedChange = { includeDiaryInView = it }, modifier = Modifier.size(22.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Gộp chung thu/chi từ Nhật ký ảnh (đồng bộ cả Excel)", fontSize = 11.sp, color = Color.DarkGray)
                                }
                                if (keptToday > 0L && !prog.isSavingsSettledForDay(todayKey)) {
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Button(
                                            onClick = {
                                                MinhProgressStore.settleDailySurplusToGoal(ctx, todayKey, toGoldGoal = true, surplusVnd = keptToday)
                                                    .onSuccess { notice = it }.onFailure { notice = it.message }
                                            },
                                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFF8F00)),
                                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                                            modifier = Modifier.weight(1f).height(30.dp)
                                        ) { Text("💍 Chốt +${MinhDecisionEngine.formatVnd(keptToday)} → Vàng", fontSize = 10.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                                        Button(
                                            onClick = {
                                                MinhProgressStore.settleDailySurplusToGoal(ctx, todayKey, toGoldGoal = false, surplusVnd = keptToday)
                                                    .onSuccess { notice = it }.onFailure { notice = it.message }
                                            },
                                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1565C0)),
                                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                                            modifier = Modifier.weight(1f).height(30.dp)
                                        ) { Text("🚀 Chốt → Vốn KD", fontSize = 10.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                                    }
                                } else if (prog.isSavingsSettledForDay(todayKey)) {
                                    Text("✓ Đã chốt tiền dư hôm nay vào quỹ mục tiêu!", fontSize = 10.5.sp, fontWeight = FontWeight.Bold, color = Color(0xFF2E7D32))
                                }
                            }
                        }
                    }

                    // 3. Dải lọc 7 ngày trong tuần (tương ứng 7 sheet Excel)
                    item(key = "day_tabs") {
                        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            FilterChip(
                                selected = selectedDayFilter == null,
                                onClick = { selectedDayFilter = null },
                                label = { Text("Cả tuần (${weekEntries.size})", fontSize = 11.sp, fontWeight = FontWeight.Bold) }
                            )
                            weekDays.forEach { d ->
                                val cnt = weekEntries.count { it.dayKey == d.dayKey }
                                FilterChip(
                                    selected = selectedDayFilter == d.dayKey,
                                    onClick = { selectedDayFilter = d.dayKey },
                                    label = {
                                        Text(
                                            "${d.shortDow} ${d.dateStr.take(5)}" + if (cnt > 0) " ($cnt)" else "",
                                            fontSize = 11.sp,
                                            fontWeight = if (d.dayKey == todayKey) FontWeight.ExtraBold else FontWeight.Medium
                                        )
                                    }
                                )
                            }
                        }
                    }

                    // 4. Danh sách từng giao dịch (chạm vào để sửa mọi ô xuất Excel)
                    if (visibleEntries.isEmpty()) {
                        item(key = "empty_list") {
                            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant), modifier = Modifier.fillMaxWidth()) {
                                Text(
                                    "Chưa có giao dịch nào trong khung thời gian này. Nhập nhanh ở trên hoặc chuyển sang ngày khác.",
                                    fontSize = 12.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(14.dp)
                                )
                            }
                        }
                    } else {
                        items(visibleEntries, key = { it.id }) { item ->
                            val isFromDiary = item.id.startsWith("diary_")
                            Card(
                                shape = RoundedCornerShape(10.dp),
                                colors = CardDefaults.cardColors(
                                    containerColor = if (item.isIncome) Color(0xFFE8F5E9) else MaterialTheme.colorScheme.surfaceVariant
                                ),
                                border = BorderStroke(0.7.dp, if (item.isIncome) Color(0xFF66BB6A) else Color(0xFFEF9A9A)),
                                modifier = Modifier.fillMaxWidth().clickable {
                                    if (!isFromDiary) editingEntry = item
                                    else notice = "Mục này lấy từ Nhật ký ảnh — mở Nhật ký để sửa nếu cần."
                                }
                            ) {
                                Row(
                                    Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text(
                                            WeeklyExpenseXlsxExporter.formatFullDateCell(item.timestampMs),
                                            fontSize = 10.5.sp,
                                            color = Color(0xFF00695C),
                                            fontWeight = FontWeight.Bold
                                        )
                                        Text(
                                            item.reason,
                                            fontSize = 13.5.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                            if (item.location.isNotBlank()) {
                                                Text("📍 ${item.location}", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                                            }
                                            if (isFromDiary) {
                                                Text("• Nhật ký ảnh", fontSize = 10.sp, color = Color(0xFF6A1B9A), fontWeight = FontWeight.SemiBold)
                                            }
                                        }
                                    }
                                    Column(horizontalAlignment = Alignment.End) {
                                        Text(
                                            MinhDecisionEngine.formatSignedVnd(item.signedAmount()),
                                            fontWeight = FontWeight.ExtraBold,
                                            fontSize = 13.5.sp,
                                            color = if (item.isIncome) Color(0xFF2E7D32) else Color(0xFFC62828)
                                        )
                                        if (!isFromDiary) {
                                            Row {
                                                IconButton(onClick = { editingEntry = item }, modifier = Modifier.size(26.dp)) {
                                                    Icon(Icons.Default.Edit, "Sửa ô", modifier = Modifier.size(16.dp))
                                                }
                                                IconButton(onClick = { PersonalExpenseStore.deleteEntry(ctx, item.id) }, modifier = Modifier.size(26.dp)) {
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
    }

    // ---- Dialog: Chọn vị trí ngắn gần đây / GPS ----
    if (showLocPicker) {
        AlertDialog(
            onDismissRequest = { showLocPicker = false },
            title = { Text("Chọn nhanh vị trí ngắn", fontSize = 15.sp, fontWeight = FontWeight.Bold) },
            text = {
                Column(Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (nearbyShortLocs.isEmpty()) {
                        Text("Chưa có vị trí nào — bấm nút GPS để quét hoặc gõ trực tiếp.", fontSize = 12.sp)
                    } else {
                        nearbyShortLocs.forEach { loc ->
                            OutlinedButton(
                                onClick = { locationTxt = loc; showLocPicker = false },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("📍 $loc", fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showLocPicker = false; requestGpsOrFetch() }) { Text("Quét lại GPS") }
            },
            dismissButton = { TextButton(onClick = { showLocPicker = false }) { Text("Đóng") } }
        )
    }

    // ---- Dialog: Sửa từng ô của 1 giao dịch (từng ô trên app đều xuất Excel được) ----
    editingEntry?.let { target ->
        var eIncome by remember(target) { mutableStateOf(target.isIncome) }
        var eAmount by remember(target) { mutableStateOf(target.amountVnd.toString()) }
        var eReason by remember(target) { mutableStateOf(target.reason) }
        var eLoc by remember(target) { mutableStateOf(target.location) }
        AlertDialog(
            onDismissRequest = { editingEntry = null },
            title = { Text("Sửa từng ô giao dịch", fontSize = 16.sp, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(WeeklyExpenseXlsxExporter.formatFullDateCell(target.timestampMs), fontSize = 11.5.sp, color = Color(0xFF00695C), fontWeight = FontWeight.Bold)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = !eIncome, onClick = { eIncome = false }, label = { Text("− Chi tiêu", fontWeight = FontWeight.Bold) }, modifier = Modifier.weight(1f))
                        FilterChip(selected = eIncome, onClick = { eIncome = true }, label = { Text("+ Thu nhập", fontWeight = FontWeight.Bold) }, modifier = Modifier.weight(1f))
                    }
                    OutlinedTextField(value = eAmount, onValueChange = { eAmount = it }, label = { Text("Số tiền (VNĐ)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = eReason, onValueChange = { eReason = it }, label = { Text("Lý do") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = eLoc, onValueChange = { eLoc = it }, label = { Text("Vị trí ngắn gọn") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                }
            },
            confirmButton = {
                Button(onClick = {
                    val amt = DailyDiaryStore.parseMoneyVnd(eAmount)
                    if (amt > 0L) {
                        PersonalExpenseStore.updateEntry(
                            ctx,
                            target.copy(isIncome = eIncome, amountVnd = amt, reason = eReason, location = eLoc)
                        )
                        notice = "Đã cập nhật giao dịch!"
                        editingEntry = null
                    }
                }) { Text("Lưu thay đổi") }
            },
            dismissButton = { TextButton(onClick = { editingEntry = null }) { Text("Hủy") } }
        )
    }

    // ---- Dialog: Xuất File Excel 8 Sheet Theo Tuần (.xlsx) ----
    if (showExportDialog) {
        var exporting by remember { mutableStateOf(false) }
        var exportResultPath by remember { mutableStateOf<String?>(null) }
        var exportCacheFile by remember { mutableStateOf<File?>(null) }
        var exportErr by remember { mutableStateOf<String?>(null) }

        AlertDialog(
            onDismissRequest = { if (!exporting) showExportDialog = false },
            title = {
                Column {
                    Text("📊 Xuất Excel Tuần $weekNum (.xlsx)", fontSize = 16.sp, fontWeight = FontWeight.ExtraBold, color = Color(0xFF1B5E20))
                    Text("${weekDays.first().dateStr} → ${weekDays.last().dateStr} (8 Sheet tự động)", fontSize = 11.5.sp, color = Color.Gray)
                }
            },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFFE8F5E9)), modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text("Cấu trúc 8 Sheet sẽ tạo tự động:", fontWeight = FontWeight.Bold, fontSize = 12.sp, color = Color(0xFF1B5E20))
                            weekDays.forEachIndexed { idx, d ->
                                val cnt = weekEntries.count { it.dayKey == d.dayKey }
                                Text("• Sheet ${idx + 1}: [${d.sheetName}] ($cnt mục)", fontSize = 11.sp)
                            }
                            Text("• Sheet 8: [BaoCao_Tuan$weekNum] — Thống kê & Báo cáo tiến độ cả tuần (có công thức Excel tự tính)", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Color(0xFF004D40))
                        }
                    }
                    Text("Các cột mỗi sheet ngày: A = Ngày (đủ Số tuần, Thứ, Ngày/Tháng/Năm) | B = Số tiền (+/-) | C = Lý do | D = Vị trí ngắn | E = Nguồn.", fontSize = 11.sp, color = Color.DarkGray)

                    exportResultPath?.let { p ->
                        Card(colors = CardDefaults.cardColors(containerColor = Color(0xFFE3F2FD)), modifier = Modifier.fillMaxWidth()) {
                            Text("✓ Đã lưu thành công:\n$p", fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = Color(0xFF0D47A1), modifier = Modifier.padding(8.dp))
                        }
                    }
                    exportErr?.let { err ->
                        Text("Lỗi xuất Excel: $err", fontSize = 11.5.sp, color = Color(0xFFC62828), fontWeight = FontWeight.Bold)
                    }
                }
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (exportCacheFile != null) {
                        Button(
                            onClick = { PersonalExpenseStore.shareExcelFile(ctx, exportCacheFile!!) },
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
                                val res = PersonalExpenseStore.exportWeeklyExcel(ctx, anchorMs, includeDiaryInView)
                                withContext(Dispatchers.Main) {
                                    exporting = false
                                    res.onSuccess { (path, cacheF) ->
                                        exportResultPath = path
                                        exportCacheFile = cacheF
                                    }.onFailure { e ->
                                        exportErr = e.message ?: "Lỗi không xác định"
                                    }
                                }
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1B5E20))
                    ) {
                        Text(if (exporting) "Đang xuất..." else "Xuất .xlsx", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
            },
            dismissButton = {
                TextButton(enabled = !exporting, onClick = { showExportDialog = false }) { Text("Đóng") }
            }
        )
    }
}
