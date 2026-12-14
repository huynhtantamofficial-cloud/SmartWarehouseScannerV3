package com.smartwarehouse.scanner.salary

import android.content.pm.PackageManager
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import kotlinx.coroutines.launch
import java.io.File
import java.util.Calendar

val SalaryGreen = Color(0xFF0F9D76)
val SalaryGreenBg = Color(0xFFE6F7F1)
val SalaryOrange = Color(0xFFF57C00)
val SalaryRed = Color(0xFFD32F2F)

@Suppress("DEPRECATION")
private fun resolveProviderAuthority(ctx: android.content.Context): String {
    return try {
        val info = ctx.packageManager.getPackageInfo(ctx.packageName, PackageManager.GET_PROVIDERS)
        val fp = info.providers?.firstOrNull { it.name.contains("FileProvider") }
        fp?.authority ?: "${ctx.packageName}.fileprovider"
    } catch (_: Exception) {
        "${ctx.packageName}.fileprovider"
    }
}

@Composable
fun SalaryCalendarTab(
    activeProfile: SalaryProfile?,
    year: Int,
    month: Int,
    records: Map<String, WorkDayRecord>,
    monthlyResult: MonthlyCalcResult?,
    onChangeMonth: (Int) -> Unit,
    onUpdateRecord: (String, WorkDayRecord?) -> Unit,
    onGoToSettings: () -> Unit
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()

    val todayCal = remember { Calendar.getInstance() }
    val isCurrentMonth = todayCal.get(Calendar.YEAR) == year && (todayCal.get(Calendar.MONTH) + 1) == month
    val todayDay = todayCal.get(Calendar.DAY_OF_MONTH)

    var selectedDay by remember(year, month) { mutableIntStateOf(if (isCurrentMonth) todayDay else 1) }
    var showDayDialog by remember { mutableStateOf(false) }

    val firstCal = remember(year, month) {
        Calendar.getInstance().apply { set(year, month - 1, 1) }
    }
    val startOffset = firstCal.get(Calendar.DAY_OF_WEEK) - 1
    val maxDay = firstCal.getActualMaximum(Calendar.DAY_OF_MONTH)
    val sundaysCount = remember(year, month) { TimeHelper.countSundaysInMonth(year, month) }
    val totalCells = ((startOffset + maxDay + 6) / 7) * 7
    val selectedKey = makeDateKey(year, month, selectedDay)
    val selectedRec = records[selectedKey]

    val availableShifts = remember(activeProfile) {
        val custom = activeProfile?.shifts.orEmpty()
        if (custom.isNotEmpty()) custom else ShiftOption.universalDefaults()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFFF4F6F8))
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Nhắc nhẹ nếu chưa dán JSON công thức công ty nào
        if (activeProfile == null) {
            Surface(
                onClick = onGoToSettings,
                shape = RoundedCornerShape(14.dp),
                color = Color(0xFFFFF8E1),
                border = BorderStroke(1.dp, Color(0xFFFFB300)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(Icons.Default.AutoAwesome, null, tint = SalaryOrange)
                    Column(Modifier.weight(1f)) {
                        Text("Chưa có công thức tính lương", fontWeight = FontWeight.Bold, fontSize = 13.5.sp, color = Color(0xFF5D4037))
                        Text("Bấm vào đây → Copy Prompt gửi Gemini rồi dán JSON để tự tính lương & dự tính trước.", fontSize = 11.5.sp, color = Color(0xFF6D4C41))
                    }
                    Icon(Icons.Default.ChevronRight, null, tint = SalaryOrange)
                }
            }
        }

        // Khung Lịch Tháng
        Card(
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = Color.White),
            elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(Modifier.padding(14.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        onClick = { onChangeMonth(-1) },
                        shape = CircleShape,
                        color = SalaryGreenBg,
                        modifier = Modifier.size(36.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(Icons.Default.ChevronLeft, "Tháng trước", tint = SalaryGreen)
                        }
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            "Tháng $month $year",
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFF1A1C1E)
                        )
                        val congSum = monthlyResult?.totalCong ?: records.values.filter { it.hasWork }.sumOf { it.cong }
                        val otSum = monthlyResult?.totalOt ?: records.values.filter { it.hasWork }.sumOf { it.ot }
                        Text(
                            "${formatNum(congSum)} công · ${formatNum(otSum)}h tăng ca · Chuẩn lịch ${maxDay - sundaysCount}d",
                            fontSize = 11.5.sp,
                            color = Color(0xFF607D8B)
                        )
                    }
                    Surface(
                        onClick = { onChangeMonth(1) },
                        shape = CircleShape,
                        color = SalaryGreenBg,
                        modifier = Modifier.size(36.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(Icons.Default.ChevronRight, "Tháng sau", tint = SalaryGreen)
                        }
                    }
                }

                Spacer(Modifier.height(14.dp))

                Row(Modifier.fillMaxWidth()) {
                    listOf("CN", "T2", "T3", "T4", "T5", "T6", "T7").forEachIndexed { idx, label ->
                        Text(
                            text = label,
                            modifier = Modifier.weight(1f),
                            textAlign = TextAlign.Center,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (idx == 0) SalaryRed else Color(0xFF607D8B)
                        )
                    }
                }

                Spacer(Modifier.height(8.dp))

                for (row in 0 until totalCells / 7) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        for (col in 0 until 7) {
                            val cellIdx = row * 7 + col
                            val day = cellIdx - startOffset + 1
                            if (day < 1 || day > maxDay) {
                                Spacer(Modifier.weight(1f).height(54.dp))
                            } else {
                                val dKey = makeDateKey(year, month, day)
                                val rec = records[dKey]
                                val isToday = isCurrentMonth && day == todayDay
                                val isSelected = day == selectedDay
                                val isSun = col == 0

                                val bgColor = when {
                                    isToday && rec == null -> SalaryGreen
                                    rec?.status == WorkStatus.WORK -> SalaryGreenBg
                                    rec?.status == WorkStatus.NIGHT -> Color(0xFFE8EAF6)
                                    rec?.status == WorkStatus.LEAVE -> Color(0xFFE3F2FD)
                                    rec?.status == WorkStatus.OFF -> Color(0xFFFFEBEE)
                                    else -> Color.Transparent
                                }
                                val borderColor = when {
                                    isSelected -> Color(0xFF0A6B50)
                                    rec?.status == WorkStatus.WORK -> SalaryGreen
                                    rec?.status == WorkStatus.NIGHT -> Color(0xFF3949AB)
                                    rec?.status == WorkStatus.LEAVE -> Color(0xFF1E88E5)
                                    rec?.status == WorkStatus.OFF -> SalaryRed
                                    else -> Color.Transparent
                                }
                                val borderWidth = if (isSelected) 2.2.dp else if (rec != null) 1.3.dp else 0.dp
                                val textColor = when {
                                    isToday && rec == null -> Color.White
                                    isSun && rec == null -> SalaryRed
                                    else -> Color(0xFF1A1C1E)
                                }

                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(54.dp)
                                        .clickable {
                                            selectedDay = day
                                            showDayDialog = true
                                        },
                                    contentAlignment = Alignment.TopCenter
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .padding(top = 4.dp)
                                            .fillMaxWidth()
                                            .height(40.dp)
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(bgColor)
                                            .then(
                                                if (borderWidth > 0.dp) Modifier.border(borderWidth, borderColor, RoundedCornerShape(10.dp))
                                                else Modifier
                                            ),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = if (day == 1) "1/$month" else "$day",
                                            fontSize = if (day == 1) 12.sp else 14.sp,
                                            fontWeight = if (rec != null || isToday || isSelected) FontWeight.Bold else FontWeight.Medium,
                                            color = textColor
                                        )
                                    }

                                    // Chấm tròn cam báo giờ OT
                                    if (rec != null && rec.ot > 0.0) {
                                        Box(
                                            modifier = Modifier
                                                .align(Alignment.TopEnd)
                                                .size(19.dp)
                                                .clip(CircleShape)
                                                .background(SalaryOrange),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text(
                                                formatNum(rec.ot),
                                                color = Color.White,
                                                fontSize = 8.5.sp,
                                                fontWeight = FontWeight.Bold,
                                                maxLines = 1
                                            )
                                        }
                                    }

                                    // Dấu nhỏ nếu có bấm thẻ
                                    if (rec != null && rec.punches.isNotEmpty()) {
                                        Box(
                                            modifier = Modifier
                                                .align(Alignment.TopStart)
                                                .size(15.dp)
                                                .clip(CircleShape)
                                                .background(Color(0xFF0288D1)),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text(
                                                "${rec.punches.size}",
                                                color = Color.White,
                                                fontSize = 8.sp,
                                                fontWeight = FontWeight.Bold
                                            )
                                        }
                                    }

                                    if (isToday) {
                                        Text(
                                            "Hôm nay",
                                            fontSize = 8.5.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = SalaryGreen,
                                            maxLines = 1,
                                            modifier = Modifier.align(Alignment.BottomCenter)
                                        )
                                    } else if (rec != null && rec.hasWork) {
                                        val tag = if (rec.shiftCode in 1..3) "Ca${rec.shiftCode}"
                                        else if (rec.shiftCode == 12) "12h"
                                        else if (rec.cong != 1.0) "${formatNum(rec.cong)}c"
                                        else ""
                                        if (tag.isNotEmpty()) {
                                            Text(
                                                tag,
                                                fontSize = 8.5.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = Color(0xFF0A6B50),
                                                modifier = Modifier.align(Alignment.BottomCenter)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    StatusLegendDot("Đi làm", SalaryGreen, SalaryGreenBg)
                    StatusLegendDot("Ca đêm", Color(0xFF3949AB), Color(0xFFE8EAF6))
                    StatusLegendDot("Phép", Color(0xFF1E88E5), Color(0xFFE3F2FD))
                    StatusLegendDot("Nghỉ", SalaryRed, Color(0xFFFFEBEE))
                }
            }
        }

        // Thẻ chi tiết ngày đang chọn + Bấm thẻ nhanh
        Surface(
            onClick = { showDayDialog = true },
            shape = RoundedCornerShape(14.dp),
            color = Color.White,
            border = BorderStroke(1.dp, Color(0xFFE0E5EC)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        "Ngày $selectedDay/$month/$year",
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp
                    )
                    val desc = when {
                        selectedRec == null -> "Chạm vào đây để chọn Ca làm, Từ giờ – Đến giờ, Tăng ca & Bấm thẻ"
                        selectedRec.hasWork -> "${selectedRec.shiftLabel.ifBlank { "Đi làm" }} (${selectedRec.startTime}–${selectedRec.endTime}) · ${formatNum(selectedRec.cong)} công · OT ${formatNum(selectedRec.ot)}h"
                        selectedRec.isLeave -> "Nghỉ phép"
                        else -> "Nghỉ không lương"
                    }
                    Text(desc, fontSize = 12.sp, color = Color(0xFF546E7A))
                    if (selectedRec != null && selectedRec.punches.isNotEmpty()) {
                        Text(
                            "Bấm thẻ (${selectedRec.punches.size} lần): " + selectedRec.punches.joinToString(" → ") { it.time },
                            fontSize = 11.5.sp,
                            color = Color(0xFF0277BD),
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
                Icon(Icons.Default.EditCalendar, "Mở bảng chấm công ngày", tint = SalaryGreen, modifier = Modifier.size(22.dp))
            }
        }

        // Thanh thao tác nhanh dưới đáy
        Card(
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = Color.White),
            elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                QuickActionBtn("Chọn ca/giờ", Icons.Default.AccessTimeFilled, SalaryGreen, SalaryGreenBg) {
                    showDayDialog = true
                }
                QuickActionBtn("Bấm thẻ", Icons.Default.CameraAlt, Color(0xFF0288D1), Color(0xFFE1F5FE)) {
                    showDayDialog = true
                }
                QuickActionBtn("Nghỉ phép", Icons.Default.Umbrella, Color(0xFF1E88E5), Color(0xFFE3F2FD)) {
                    onUpdateRecord(selectedKey, WorkDayRecord(selectedKey, WorkStatus.LEAVE, cong = 0.0, ot = 0.0))
                }
                QuickActionBtn("Nghỉ", Icons.Default.Hotel, Color(0xFF607D8B), Color(0xFFECEFF1)) {
                    onUpdateRecord(selectedKey, WorkDayRecord(selectedKey, WorkStatus.OFF, cong = 0.0, ot = 0.0))
                }
                QuickActionBtn("Xóa ngày", Icons.Default.Cancel, SalaryRed, Color(0xFFFFEBEE)) {
                    onUpdateRecord(selectedKey, null)
                }
            }
        }
    }

    if (showDayDialog) {
        DayWorkAndPunchDialog(
            year = year,
            month = month,
            day = selectedDay,
            dateKey = selectedKey,
            existing = selectedRec,
            shifts = availableShifts,
            dailyInputDefs = activeProfile?.dailyInputs.orEmpty(),
            hoursPerDay = activeProfile?.meta?.hoursPerDay ?: 8.0,
            companyName = activeProfile?.meta?.company ?: activeProfile?.profileName.orEmpty(),
            onDismiss = { showDayDialog = false },
            onSave = { updatedRec ->
                onUpdateRecord(selectedKey, updatedRec)
                showDayDialog = false
            }
        )
    }
}

@Composable
private fun DayWorkAndPunchDialog(
    year: Int,
    month: Int,
    day: Int,
    dateKey: String,
    existing: WorkDayRecord?,
    shifts: List<ShiftOption>,
    dailyInputDefs: List<DailyInputDef>,
    hoursPerDay: Double,
    companyName: String,
    onDismiss: () -> Unit,
    onSave: (WorkDayRecord) -> Unit
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()

    var status by remember(dateKey) { mutableStateOf(existing?.status ?: WorkStatus.WORK) }
    val initShift = remember(dateKey, shifts) {
        shifts.firstOrNull { it.id == existing?.shiftId } ?: shifts.firstOrNull() ?: ShiftOption.universalDefaults().first()
    }
    var selectedShiftId by remember(dateKey) { mutableStateOf(existing?.shiftId ?: initShift.id) }
    var shiftLabel by remember(dateKey) { mutableStateOf(existing?.shiftLabel?.ifBlank { initShift.label } ?: initShift.label) }
    var shiftCode by remember(dateKey) { mutableIntStateOf(existing?.shiftCode ?: initShift.shiftCode) }
    var startTime by remember(dateKey) { mutableStateOf(existing?.startTime ?: initShift.start) }
    var endTime by remember(dateKey) { mutableStateOf(existing?.endTime ?: initShift.end) }
    var breakText by remember(dateKey) { mutableStateOf(formatNum(existing?.breakHours ?: initShift.breakHours)) }
    var congText by remember(dateKey) { mutableStateOf(formatNum(existing?.cong ?: 1.0)) }
    var otText by remember(dateKey) { mutableStateOf(formatNum(existing?.ot ?: 0.0)) }
    var isHoliday by remember(dateKey) { mutableStateOf(existing?.isHoliday ?: false) }

    val customInputTexts = remember(dateKey, dailyInputDefs) {
        mutableStateMapOf<String, String>().apply {
            dailyInputDefs.forEach { def ->
                val v = existing?.customInputs?.get(def.key) ?: def.defaultValue
                put(def.key, formatNum(v))
            }
        }
    }

    val punches = remember(dateKey) {
        mutableStateListOf<CardPunchEntry>().apply {
            existing?.punches?.let { addAll(it) }
        }
    }

    var pendingPhotoFile by remember { mutableStateOf<File?>(null) }
    var pendingPunchTime by remember { mutableStateOf("") }
    var pendingPunchLabel by remember { mutableStateOf("") }
    var uploadingStatus by remember { mutableStateOf<String?>(null) }

    val cameraLauncher = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { success ->
        val f = pendingPhotoFile
        if (success && f != null && f.exists()) {
            val punchIdx = punches.size + 1
            val timeStr = pendingPunchTime.ifBlank { TelegramUploader.nowTimeHHmm() }
            val lbl = pendingPunchLabel.ifBlank { "Lần $punchIdx" }
            TelegramUploader.stampAndSavePunchPhoto(f, timeStr, "$day/$month/$year", lbl)

            val newEntry = CardPunchEntry(
                id = "p_${System.currentTimeMillis()}",
                time = timeStr,
                label = lbl,
                photoPath = f.absolutePath
            )
            punches.add(newEntry)
            val entryIdx = punches.lastIndex

            val tgCfg = SalaryStore.loadTelegramConfig(ctx)
            if (tgCfg.isConfigured && tgCfg.autoUpload) {
                uploadingStatus = "Đang gửi ảnh bấm thẻ lên Telegram..."
                scope.launch {
                    val caption = buildString {
                        append("🕒 Bấm thẻ #$punchIdx ($lbl) lúc $timeStr\n")
                        append("📅 Ngày: $day/$month/$year\n")
                        append("🏭 Ca: $shiftLabel ($startTime - $endTime)")
                        if (companyName.isNotBlank()) append("\n🏢 $companyName")
                    }
                    val res = TelegramUploader.uploadPhoto(tgCfg, f, caption)
                    if (res.ok) {
                        if (entryIdx in punches.indices) {
                            punches[entryIdx] = punches[entryIdx].copy(
                                telegramSent = true,
                                telegramMessageId = res.messageId
                            )
                        }
                        uploadingStatus = "Đã lưu ảnh & đẩy lên Telegram ✓"
                    } else {
                        uploadingStatus = "Đã lưu trên máy (Lỗi Telegram: ${res.error})"
                    }
                }
            } else {
                uploadingStatus = "Đã lưu ảnh bấm thẻ trên máy ✓"
            }
        }
    }

    fun launchPunchCamera(customLabel: String) {
        try {
            val dir = SalaryStore.punchPhotosDir(ctx, year, month)
            val file = File(dir, "punch_${dateKey}_${System.currentTimeMillis()}.jpg")
            val uri: Uri = FileProvider.getUriForFile(ctx, resolveProviderAuthority(ctx), file)
            pendingPhotoFile = file
            pendingPunchTime = TelegramUploader.nowTimeHHmm()
            pendingPunchLabel = customLabel
            cameraLauncher.launch(uri)
        } catch (e: Exception) {
            Toast.makeText(ctx, "Không mở được camera: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    val grossHrs = TimeHelper.calcDurationHours(startTime, endTime)
    val brkHrs = breakText.replace(",", ".").toDoubleOrNull() ?: 0.0
    val netHrs = (grossHrs - brkHrs).coerceAtLeast(0.0)

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Scaffold(
            topBar = {
                Surface(color = Color.White, shadowElevation = 2.dp) {
                    Row(
                        modifier = Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 8.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = onDismiss) { Icon(Icons.Default.ArrowBack, "Đóng") }
                        Column(Modifier.weight(1f)) {
                            Text("Chấm công ngày $day/$month/$year", fontSize = 16.5.sp, fontWeight = FontWeight.Bold)
                            Text("Chọn ca làm, khung giờ vào/ra & bấm thẻ", fontSize = 11.5.sp, color = Color(0xFF607D8B))
                        }
                    }
                }
            },
            bottomBar = {
                Surface(color = Color.White, shadowElevation = 6.dp) {
                    Button(
                        onClick = {
                            val cMap = LinkedHashMap<String, Double>()
                            customInputTexts.forEach { (k, txt) ->
                                cMap[k] = txt.replace(".", "").replace(",", ".").toDoubleOrNull() ?: 0.0
                            }
                            val rec = WorkDayRecord(
                                dateKey = dateKey,
                                status = status,
                                shiftId = selectedShiftId,
                                shiftLabel = shiftLabel,
                                shiftCode = shiftCode,
                                startTime = startTime.trim(),
                                endTime = endTime.trim(),
                                breakHours = brkHrs,
                                cong = congText.replace(",", ".").toDoubleOrNull() ?: 1.0,
                                ot = otText.replace(",", ".").toDoubleOrNull() ?: 0.0,
                                isHoliday = isHoliday,
                                customInputs = cMap,
                                punches = punches.toList()
                            )
                            onSave(rec)
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = SalaryGreen),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(14.dp).height(48.dp)
                    ) {
                        Icon(Icons.Default.Check, null)
                        Spacer(Modifier.width(6.dp))
                        Text("Lưu ngày $day/$month", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                    }
                }
            },
            containerColor = Color(0xFFF4F6F8)
        ) { pad ->
            Column(
                modifier = Modifier.fillMaxSize().padding(pad).verticalScroll(rememberScrollState()).padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // 1. Trạng thái ngày
                Card(shape = RoundedCornerShape(14.dp), colors = CardDefaults.cardColors(containerColor = Color.White)) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("1. Trạng thái làm việc", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf(
                                WorkStatus.WORK to "Đi làm",
                                WorkStatus.NIGHT to "Ca đêm",
                                WorkStatus.LEAVE to "Nghỉ phép",
                                WorkStatus.OFF to "Nghỉ"
                            ).forEach { (st, lb) ->
                                FilterChip(
                                    selected = status == st,
                                    onClick = { status = st },
                                    label = { Text(lb, fontSize = 12.sp) }
                                )
                            }
                        }
                    }
                }

                // 2. Chọn Ca & Khung giờ Từ mấy giờ -> Đến mấy giờ
                if (status == WorkStatus.WORK || status == WorkStatus.NIGHT) {
                    Card(shape = RoundedCornerShape(14.dp), colors = CardDefaults.cardColors(containerColor = Color.White)) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text("2. Bạn đi ca nào & Từ mấy giờ tới mấy giờ?", fontWeight = FontWeight.Bold, fontSize = 14.sp)

                            Row(
                                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                shifts.forEach { sh ->
                                    FilterChip(
                                        selected = selectedShiftId == sh.id,
                                        onClick = {
                                            selectedShiftId = sh.id
                                            shiftLabel = sh.label
                                            shiftCode = sh.shiftCode
                                            startTime = sh.start
                                            endTime = sh.end
                                            breakText = formatNum(sh.breakHours)
                                            status = if (sh.isNight) WorkStatus.NIGHT else WorkStatus.WORK
                                            val net = (TimeHelper.calcDurationHours(sh.start, sh.end) - sh.breakHours).coerceAtLeast(0.0)
                                            if (net > hoursPerDay) {
                                                congText = "1"
                                                otText = formatNum(net - hoursPerDay)
                                            } else {
                                                congText = formatNum(if (hoursPerDay > 0) net / hoursPerDay else 1.0)
                                            }
                                        },
                                        label = { Text(sh.label, fontSize = 11.5.sp) }
                                    )
                                }
                            }

                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(
                                    value = startTime,
                                    onValueChange = { startTime = it },
                                    label = { Text("Từ giờ (VD: 07:30)") },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                                OutlinedTextField(
                                    value = endTime,
                                    onValueChange = { endTime = it },
                                    label = { Text("Đến giờ (VD: 19:30)") },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                            }

                            // Khung giờ hay gặp ở các công ty
                            Row(
                                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                listOf(
                                    Triple("06:00 - 14:00", "06:00", "14:00"),
                                    Triple("14:00 - 22:00", "14:00", "22:00"),
                                    Triple("22:00 - 06:00", "22:00", "06:00"),
                                    Triple("07:30 - 19:30", "07:30", "19:30"),
                                    Triple("06:00 - 18:00", "06:00", "18:00"),
                                    Triple("05:00 - 17:00", "05:00", "17:00"),
                                    Triple("08:00 - 17:00", "08:00", "17:00")
                                ).forEach { (lbl, s, e) ->
                                    Surface(
                                        onClick = {
                                            startTime = s
                                            endTime = e
                                            if (s == "08:00" && e == "17:00") breakText = "1"
                                        },
                                        shape = RoundedCornerShape(8.dp),
                                        color = if (startTime == s && endTime == e) SalaryGreen else SalaryGreenBg
                                    ) {
                                        Text(
                                            lbl,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = if (startTime == s && endTime == e) Color.White else SalaryGreen,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
                                        )
                                    }
                                }
                            }

                            Surface(shape = RoundedCornerShape(10.dp), color = Color(0xFFF1F8E9), modifier = Modifier.fillMaxWidth()) {
                                Text(
                                    "Tổng thời gian: ${formatNum(grossHrs)}h · Trừ nghỉ: ${formatNum(brkHrs)}h → Làm thực tế: ${formatNum(netHrs)}h",
                                    fontSize = 12.sp,
                                    color = Color(0xFF2E7D32),
                                    fontWeight = FontWeight.Medium,
                                    modifier = Modifier.padding(10.dp)
                                )
                            }

                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(
                                    value = breakText,
                                    onValueChange = { breakText = it },
                                    label = { Text("Nghỉ trưa/ca (h)") },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                                OutlinedTextField(
                                    value = congText,
                                    onValueChange = { congText = it },
                                    label = { Text("Số công") },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                                OutlinedTextField(
                                    value = otText,
                                    onValueChange = { otText = it },
                                    label = { Text("Tăng ca (h)") },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                            }

                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(checked = isHoliday, onCheckedChange = { isHoliday = it })
                                Text("Ngày Lễ / Tết (is_le = 1)", fontSize = 13.sp)
                            }
                        }
                    }

                    // Các ô nhập bổ sung động từ JSON (VD: doanh thu / số chuyến Grab...)
                    if (dailyInputDefs.isNotEmpty()) {
                        Card(shape = RoundedCornerShape(14.dp), colors = CardDefaults.cardColors(containerColor = Color.White)) {
                            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("Chỉ số bổ sung theo mẫu công việc", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                dailyInputDefs.forEach { def ->
                                    OutlinedTextField(
                                        value = customInputTexts[def.key] ?: "0",
                                        onValueChange = { customInputTexts[def.key] = it },
                                        label = { Text("${def.label} (${def.key})") },
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                        singleLine = true,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                            }
                        }
                    }
                }

                // 3. Mục Bấm Thẻ (hỗ trợ nhiều lần/ngày + Chụp ảnh gửi thẳng Telegram)
                Card(shape = RoundedCornerShape(14.dp), colors = CardDefaults.cardColors(containerColor = Color.White)) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text("3. Bấm thẻ & Chụp ảnh đối chiếu", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                Text("Hỗ trợ 2, 4, 6+ lần/ngày • Tự gửi Telegram nếu đã nối", fontSize = 11.sp, color = Color(0xFF607D8B))
                            }
                        }

                        uploadingStatus?.let { st ->
                            Surface(shape = RoundedCornerShape(8.dp), color = SalaryGreenBg, modifier = Modifier.fillMaxWidth()) {
                                Text(st, fontSize = 11.5.sp, color = Color(0xFF0A6B50), modifier = Modifier.padding(8.dp))
                            }
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            Button(
                                onClick = { launchPunchCamera("Lần ${punches.size + 1}") },
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0288D1)),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Default.CameraAlt, null, Modifier.size(17.dp))
                                Spacer(Modifier.width(5.dp))
                                Text("Chụp thẻ Lần ${punches.size + 1}", fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
                            }
                            OutlinedButton(
                                onClick = {
                                    val idx = punches.size + 1
                                    punches.add(
                                        CardPunchEntry(
                                            id = "p_${System.currentTimeMillis()}",
                                            time = TelegramUploader.nowTimeHHmm(),
                                            label = "Lần $idx"
                                        )
                                    )
                                },
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Icon(Icons.Default.AddAlarm, null, Modifier.size(17.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("+ Ghi giờ", fontSize = 12.sp)
                            }
                        }

                        if (punches.isEmpty()) {
                            Text("Chưa có lượt bấm thẻ nào trong ngày này.", fontSize = 12.sp, color = Color(0xFF78909C))
                        } else {
                            punches.forEachIndexed { idx, p ->
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = Color(0xFFF8FAFC),
                                    border = BorderStroke(1.dp, Color(0xFFE2E8F0)),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(Modifier.weight(1f)) {
                                            Text(
                                                "Lần ${idx + 1} (${p.label.ifBlank { "Bấm thẻ" }}): ${p.time}",
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 13.sp
                                            )
                                            val tag = buildString {
                                                if (p.photoPath.isNotEmpty()) append("📷 Có ảnh")
                                                if (p.telegramSent) append(" • ✈️ Đã lên Telegram")
                                            }
                                            if (tag.isNotEmpty()) {
                                                Text(tag, fontSize = 11.sp, color = SalaryGreen)
                                            }
                                        }
                                        IconButton(
                                            onClick = {
                                                if (p.photoPath.isNotEmpty()) runCatching { File(p.photoPath).delete() }
                                                punches.removeAt(idx)
                                            },
                                            modifier = Modifier.size(30.dp)
                                        ) {
                                            Icon(Icons.Default.DeleteOutline, "Xóa lượt", tint = SalaryRed, modifier = Modifier.size(18.dp))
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

@Composable
private fun StatusLegendDot(label: String, dotColor: Color, bg: Color) {
    Surface(shape = RoundedCornerShape(50), color = bg) {
        Row(
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Box(Modifier.size(7.dp).clip(CircleShape).background(dotColor))
            Text(label, fontSize = 10.sp, color = dotColor, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun QuickActionBtn(
    label: String,
    icon: ImageVector,
    tint: Color,
    bg: Color,
    onClick: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.width(58.dp).clickable(onClick = onClick)
    ) {
        Box(
            modifier = Modifier.size(40.dp).clip(CircleShape).background(bg),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, label, tint = tint, modifier = Modifier.size(21.dp))
        }
        Spacer(Modifier.height(4.dp))
        Text(
            label,
            fontSize = 10.sp,
            color = Color(0xFF37474F),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center
        )
    }
}
