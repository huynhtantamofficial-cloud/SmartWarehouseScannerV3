package com.smartwarehouse.scanner.salary

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

@Composable
fun SalarySettingsTab(
    profiles: List<SalaryProfile>,
    activeProfile: SalaryProfile?,
    year: Int,
    month: Int,
    records: Map<String, WorkDayRecord>,
    onSelectProfile: (String) -> Unit,
    onSaveProfile: (SalaryProfile, Boolean) -> Unit,
    onDeleteProfile: (String) -> Unit,
    onUpdateMonthRecords: (Map<String, WorkDayRecord>) -> Unit
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var notice by remember { mutableStateOf<String?>(null) }

    var showJsonDialog by remember { mutableStateOf(false) }
    var jsonIsNew by remember { mutableStateOf(true) }
    var jsonDraft by remember { mutableStateOf("") }
    var jsonError by remember { mutableStateOf<String?>(null) }

    // Bộ dự tính trước (1 ngày / 1 tuần / 1 tháng) chạy trên chính JSON đang chọn
    var simSundays by remember { mutableIntStateOf(4) }
    var simOtPerDay by remember { mutableStateOf("0") }
    var simShiftIdx by remember { mutableIntStateOf(0) }
    val simDailyInputs = remember(activeProfile?.id) {
        mutableStateMapOf<String, String>().apply {
            activeProfile?.dailyInputs?.forEach { put(it.key, formatNum(it.defaultValue)) }
        }
    }

    // Cấu hình Telegram & dọn ảnh tháng
    var tgConfig by remember { mutableStateOf(SalaryStore.loadTelegramConfig(ctx)) }
    var botTokenText by remember { mutableStateOf(tgConfig.botToken) }
    var chatIdText by remember { mutableStateOf(tgConfig.chatId) }
    var autoUpload by remember { mutableStateOf(tgConfig.autoUpload) }
    var photoCount by remember(year, month, records) {
        mutableIntStateOf(SalaryStore.countMonthPhotos(ctx, year, month))
    }

    // Chỉnh thông số & meta của profile hiện tại
    var company by remember(activeProfile?.id, activeProfile?.meta) { mutableStateOf(activeProfile?.meta?.company.orEmpty()) }
    var address by remember(activeProfile?.id, activeProfile?.meta) { mutableStateOf(activeProfile?.meta?.address.orEmpty()) }
    var empId by remember(activeProfile?.id, activeProfile?.meta) { mutableStateOf(activeProfile?.meta?.empId.orEmpty()) }
    var empName by remember(activeProfile?.id, activeProfile?.meta) { mutableStateOf(activeProfile?.meta?.empName.orEmpty()) }
    var role by remember(activeProfile?.id, activeProfile?.meta) { mutableStateOf(activeProfile?.meta?.role.orEmpty()) }
    val paramTexts = remember(activeProfile?.id, activeProfile?.params) {
        mutableStateMapOf<String, String>().apply {
            activeProfile?.params?.forEach { put(it.key, formatNum(it.value)) }
        }
    }

    val liveProfile = remember(activeProfile, paramTexts.toMap()) {
        activeProfile?.copy(
            params = activeProfile.params.map { p ->
                val v = paramTexts[p.key]?.replace(",", ".")?.toDoubleOrNull() ?: p.value
                p.copy(value = v)
            }
        )
    }

    // Giả lập 1 ngày / 1 tuần / 1 tháng từ chính JSON đang chọn
    val simResult = remember(liveProfile, year, month, simSundays, simOtPerDay, simShiftIdx, simDailyInputs.toMap()) {
        if (liveProfile == null) null
        else {
            val maxDay = java.util.Calendar.getInstance().apply { set(year, month - 1, 1) }
                .getActualMaximum(java.util.Calendar.DAY_OF_MONTH)
            val cal = java.util.Calendar.getInstance()
            val sundays = mutableListOf<Int>()
            val weekdays = mutableListOf<Int>()
            for (d in 1..maxDay) {
                cal.set(year, month - 1, d)
                if (cal.get(java.util.Calendar.DAY_OF_WEEK) == java.util.Calendar.SUNDAY) sundays.add(d)
                else weekdays.add(d)
            }
            val shifts = liveProfile.shifts.ifEmpty { ShiftOption.universalDefaults() }
            val chosenShift = shifts[simShiftIdx.coerceIn(0, shifts.lastIndex)]
            val otVal = simOtPerDay.replace(",", ".").toDoubleOrNull() ?: 0.0
            val cInputs = LinkedHashMap<String, Double>()
            simDailyInputs.forEach { (k, t) -> cInputs[k] = t.replace(".", "").replace(",", ".").toDoubleOrNull() ?: 0.0 }

            val fakeRecords = LinkedHashMap<String, WorkDayRecord>()
            val netH = (TimeHelper.calcDurationHours(chosenShift.start, chosenShift.end) - chosenShift.breakHours).coerceAtLeast(0.0)
            val baseCong = if (liveProfile.meta.hoursPerDay > 0) (netH / liveProfile.meta.hoursPerDay).coerceAtLeast(0.0) else 1.0

            weekdays.forEach { d ->
                val k = makeDateKey(year, month, d)
                fakeRecords[k] = WorkDayRecord(
                    dateKey = k,
                    status = if (chosenShift.isNight) WorkStatus.NIGHT else WorkStatus.WORK,
                    shiftId = chosenShift.id,
                    shiftLabel = chosenShift.label,
                    shiftCode = chosenShift.shiftCode,
                    startTime = chosenShift.start,
                    endTime = chosenShift.end,
                    breakHours = chosenShift.breakHours,
                    cong = baseCong,
                    ot = otVal,
                    customInputs = cInputs
                )
            }
            sundays.take(simSundays.coerceIn(0, sundays.size)).forEach { d ->
                val k = makeDateKey(year, month, d)
                fakeRecords[k] = WorkDayRecord(
                    dateKey = k,
                    status = if (chosenShift.isNight) WorkStatus.NIGHT else WorkStatus.WORK,
                    shiftId = chosenShift.id,
                    shiftLabel = chosenShift.label,
                    shiftCode = chosenShift.shiftCode,
                    startTime = chosenShift.start,
                    endTime = chosenShift.end,
                    breakHours = chosenShift.breakHours,
                    cong = baseCong,
                    ot = otVal,
                    customInputs = cInputs
                )
            }
            FormulaEngine.calculateMonth(liveProfile, year, month, fakeRecords)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFFF4F6F8))
            .verticalScroll(rememberScrollState())
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        notice?.let { msg ->
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = SalaryGreenBg,
                border = BorderStroke(1.dp, SalaryGreen),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(msg, color = Color(0xFF0A6B50), fontSize = 12.5.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(10.dp))
            }
        }

        // 1. Luồng ngoài luồng duy nhất: Copy Prompt -> Gemini -> Dán JSON
        Card(
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = Color.White),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Công thức ngoài luồng (Prompt → JSON)", fontWeight = FontWeight.Bold, fontSize = 15.5.sp)
                Text(
                    "App không cài cứng công thức nào. Mỗi khi đổi công ty hoặc công việc (3 ca, 2 ca 12h, hành chính, thời vụ, chạy xe...), chỉ cần copy Prompt gửi Gemini kèm thông tin/ảnh rồi dán JSON vào đây.",
                    fontSize = 12.sp,
                    color = Color(0xFF546E7A)
                )

                if (profiles.isNotEmpty()) {
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        profiles.forEach { p ->
                            FilterChip(
                                selected = p.id == activeProfile?.id,
                                onClick = { onSelectProfile(p.id) },
                                label = { Text(p.profileName, fontSize = 12.sp) }
                            )
                        }
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(
                        onClick = {
                            val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            cm.setPrimaryClip(ClipData.newPlainText("SalaryPrompt", SALARY_PROMPT_TEMPLATE))
                            notice = "Đã copy Prompt chuẩn! Mở Gemini, dán Prompt + ảnh/mô tả lương công ty để nhận JSON."
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp)
                    ) {
                        Icon(Icons.Default.ContentCopy, null, Modifier.size(16.dp))
                        Spacer(Modifier.width(5.dp))
                        Text("1. Copy Prompt", fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                    }
                    Button(
                        onClick = {
                            jsonIsNew = true
                            jsonDraft = ""
                            jsonError = null
                            showJsonDialog = true
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = SalaryGreen),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp)
                    ) {
                        Icon(Icons.Default.DataObject, null, Modifier.size(16.dp))
                        Spacer(Modifier.width(5.dp))
                        Text("2. Dán JSON", fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
                    }
                }

                if (activeProfile != null) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        TextButton(
                            onClick = {
                                jsonIsNew = false
                                jsonDraft = activeProfile.toJson().toString(2)
                                jsonError = null
                                showJsonDialog = true
                            }
                        ) {
                            Icon(Icons.Default.Code, null, Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Xem / Sửa JSON đang dùng", fontSize = 12.sp)
                        }
                        Spacer(Modifier.weight(1f))
                        TextButton(
                            onClick = {
                                onDeleteProfile(activeProfile.id)
                                notice = "Đã xóa mẫu ${activeProfile.profileName}"
                            },
                            colors = ButtonDefaults.textButtonColors(contentColor = SalaryRed)
                        ) {
                            Icon(Icons.Default.Delete, null, Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Xóa mẫu", fontSize = 12.sp)
                        }
                    }
                }
            }
        }

        // 2. Dự tính trước (1 Ngày / 1 Tuần / 1 Tháng) từ chính file JSON vừa dán
        if (liveProfile != null && simResult != null) {
            val shifts = liveProfile.shifts.ifEmpty { ShiftOption.universalDefaults() }
            val normalDayPay = simResult.days.firstOrNull { !it.isSunday }?.values?.get("thuc_nhan") ?: 0.0
            val sundayDayPay = simResult.days.firstOrNull { it.isSunday }?.values?.get("thuc_nhan") ?: normalDayPay
            val monthNet = simResult.values["thuc_linh"] ?: simResult.values["tong_thu_nhap"] ?: simResult.sumDailyIncome
            val monthGross = simResult.values["tong_thu_nhap"] ?: simResult.sumDailyIncome
            val monthDed = simResult.values["tong_tru"] ?: 0.0
            val fixedMonthlyExtra = (monthGross - simResult.sumDailyIncome).coerceAtLeast(0.0)
            val weekPay = (normalDayPay * 6.0) + (if (simSundays > 0) sundayDayPay else 0.0) + (fixedMonthlyExtra / 4.0) - (monthDed / 4.0)

            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = Color.White),
                border = BorderStroke(1.2.dp, SalaryGreen.copy(alpha = 0.45f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(Icons.Default.Calculate, null, tint = SalaryGreen, modifier = Modifier.size(20.dp))
                        Text("Dự tính trước (1 tuần / 1 tháng)", fontWeight = FontWeight.Bold, fontSize = 15.sp, color = Color(0xFF0A6B50))
                    }
                    Text(
                        "Tháng $month/$year có ${simResult.daysInMonth} ngày (${simResult.daysInMonth - simResult.sundaysInMonth} ngày thường + ${simResult.sundaysInMonth} CN).",
                        fontSize = 12.sp,
                        color = Color(0xFF546E7A)
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        shifts.forEachIndexed { idx, sh ->
                            FilterChip(
                                selected = simShiftIdx == idx,
                                onClick = { simShiftIdx = idx },
                                label = { Text(sh.label, fontSize = 11.5.sp) }
                            )
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Số Chủ nhật đi làm: $simSundays ngày", fontSize = 12.sp, fontWeight = FontWeight.Medium)
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                listOf(0, 2, 4, 5).filter { it <= simResult.sundaysInMonth }.forEach { cnt ->
                                    Surface(
                                        onClick = { simSundays = cnt },
                                        shape = RoundedCornerShape(8.dp),
                                        color = if (simSundays == cnt) SalaryGreen else SalaryGreenBg
                                    ) {
                                        Text(
                                            "${cnt} CN",
                                            color = if (simSundays == cnt) Color.White else SalaryGreen,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                        )
                                    }
                                }
                            }
                        }
                        OutlinedTextField(
                            value = simOtPerDay,
                            onValueChange = { simOtPerDay = it },
                            label = { Text("OT/ngày (h)", fontSize = 11.sp) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            modifier = Modifier.width(105.dp)
                        )
                    }

                    liveProfile.dailyInputs.forEach { def ->
                        OutlinedTextField(
                            value = simDailyInputs[def.key] ?: "0",
                            onValueChange = { simDailyInputs[def.key] = it },
                            label = { Text("Dự kiến ${def.label} / ngày", fontSize = 11.5.sp) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Surface(shape = RoundedCornerShape(12.dp), color = Color(0xFFF1F8E9), modifier = Modifier.weight(1f)) {
                            Column(Modifier.padding(10.dp)) {
                                Text("1 Ngày thường", fontSize = 11.5.sp, color = Color(0xFF455A64))
                                Text("${formatVnd(normalDayPay)} đ", fontSize = 14.5.sp, color = Color(0xFF2E7D32), fontWeight = FontWeight.ExtraBold)
                                if (simSundays > 0) {
                                    Text("1 CN: ${formatVnd(sundayDayPay)} đ", fontSize = 10.5.sp, color = Color(0xFF607D8B))
                                }
                            }
                        }
                        Surface(shape = RoundedCornerShape(12.dp), color = Color(0xFFE0F7FA), modifier = Modifier.weight(1f)) {
                            Column(Modifier.padding(10.dp)) {
                                Text("1 Tuần dự tính", fontSize = 11.5.sp, color = Color(0xFF455A64))
                                Text("${formatVnd(weekPay.coerceAtLeast(0.0))} đ", fontSize = 14.5.sp, color = Color(0xFF00695C), fontWeight = FontWeight.ExtraBold)
                                Text(if (simSundays > 0) "6 ngày + 1 CN" else "6 ngày làm", fontSize = 10.5.sp, color = Color(0xFF607D8B))
                            }
                        }
                    }

                    Surface(shape = RoundedCornerShape(12.dp), color = SalaryGreen, modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text("1 Tháng $month/$year dự kiến", color = Color.White.copy(alpha = 0.9f), fontSize = 12.5.sp)
                                Text("${formatVnd(monthNet)} đ", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold)
                            }
                            Text(
                                "Tổng thu nhập: ${formatVnd(monthGross)}đ" + if (monthDed > 0) " · Khấu trừ: -${formatVnd(monthDed)}đ" else "",
                                color = Color.White.copy(alpha = 0.88f),
                                fontSize = 11.sp
                            )
                        }
                    }
                }
            }

            // 3. Chỉnh thông số & Thông tin phiếu lương của mẫu đang chọn
            Card(shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = Color.White), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Thông số của mẫu đang chọn", fontWeight = FontWeight.Bold, fontSize = 14.5.sp)
                    activeProfile.params.forEach { param ->
                        OutlinedTextField(
                            value = paramTexts[param.key] ?: "",
                            onValueChange = { paramTexts[param.key] = it },
                            label = { Text("${param.label} (${param.key})", fontSize = 12.sp) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    HorizontalDivider(Modifier.padding(vertical = 4.dp))
                    Text("Thông tin trên phiếu lương", fontWeight = FontWeight.Bold, fontSize = 14.5.sp)
                    OutlinedTextField(value = company, onValueChange = { company = it }, label = { Text("Tên công ty / Nơi làm") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = address, onValueChange = { address = it }, label = { Text("Địa chỉ") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = empId, onValueChange = { empId = it }, label = { Text("Mã nhân viên / Tài xế") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = empName, onValueChange = { empName = it }, label = { Text("Họ và tên") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = role, onValueChange = { role = it }, label = { Text("Chức danh / Bộ phận") }, singleLine = true, modifier = Modifier.fillMaxWidth())

                    Button(
                        onClick = {
                            val updated = liveProfile.copy(
                                meta = activeProfile.meta.copy(
                                    company = company.trim(),
                                    address = address.trim(),
                                    empId = empId.trim(),
                                    empName = empName.trim(),
                                    role = role.trim()
                                )
                            )
                            onSaveProfile(updated, false)
                            notice = "Đã lưu thông số cho ${updated.profileName}"
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = SalaryGreen),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth().height(44.dp)
                    ) {
                        Icon(Icons.Default.Save, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Lưu thông số mẫu này", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        // 4. Kết nối Telegram lưu ảnh Bấm Thẻ & Dọn dẹp cuối tháng
        Card(shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = Color.White), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(Icons.Default.Send, null, tint = Color(0xFF0288D1), modifier = Modifier.size(19.dp))
                    Text("Đồng bộ ảnh Bấm Thẻ lên Telegram", fontWeight = FontWeight.Bold, fontSize = 14.5.sp)
                }
                Text(
                    "Khi chụp ảnh bấm thẻ trên lịch, app tự gửi ảnh kèm ngày giờ lên nhóm/kênh Telegram riêng để lưu đối chiếu. Chốt công xong bấm dọn dẹp cho nhẹ máy.",
                    fontSize = 11.5.sp,
                    color = Color(0xFF546E7A)
                )
                OutlinedTextField(
                    value = botTokenText,
                    onValueChange = { botTokenText = it },
                    label = { Text("Telegram Bot Token (từ @BotFather)", fontSize = 12.sp) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = chatIdText,
                    onValueChange = { chatIdText = it },
                    label = { Text("Chat ID nhóm/kênh (VD: -1001234567890)", fontSize = 12.sp) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = autoUpload, onCheckedChange = { autoUpload = it })
                    Text("Tự động gửi ngay sau khi chụp ảnh bấm thẻ", fontSize = 12.5.sp)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    Button(
                        onClick = {
                            val next = TelegramConfig(botTokenText.trim(), chatIdText.trim(), autoUpload)
                            SalaryStore.saveTelegramConfig(ctx, next)
                            tgConfig = next
                            notice = "Đã lưu cấu hình Telegram!"
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0288D1)),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Lưu Telegram", fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
                    }
                    OutlinedButton(
                        onClick = { TelegramUploader.openTelegramApp(ctx) },
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text("Mở Telegram", fontSize = 12.sp)
                    }
                }

                HorizontalDivider(Modifier.padding(vertical = 4.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Ảnh bấm thẻ tháng $month/$year: $photoCount ảnh", fontWeight = FontWeight.SemiBold, fontSize = 12.5.sp)
                        Text("Chốt lương xong bấm xóa để giải phóng bộ nhớ", fontSize = 11.sp, color = Color(0xFF607D8B))
                    }
                    OutlinedButton(
                        onClick = {
                            scope.launch {
                                val msgIds = records.values.flatMap { it.punches }.map { it.telegramMessageId }.filter { it > 0L }
                                val tgDeleted = TelegramUploader.deleteMessages(tgConfig, msgIds)
                                val cleaned = SalaryStore.clearMonthPhotos(ctx, year, month, records)
                                onUpdateMonthRecords(cleaned)
                                photoCount = 0
                                notice = "Đã xóa sạch ảnh tháng $month/$year trên máy" +
                                    if (tgDeleted > 0) " (và thu hồi $tgDeleted tin trên Telegram)." else "."
                            }
                        },
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = SalaryRed),
                        border = BorderStroke(1.dp, SalaryRed),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Icon(Icons.Default.DeleteSweep, null, Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Xóa ảnh T$month", fontSize = 12.sp)
                    }
                }
            }
        }
    }

    if (showJsonDialog) {
        AlertDialog(
            onDismissRequest = { showJsonDialog = false },
            title = { Text(if (jsonIsNew) "Dán JSON công thức từ Gemini" else "Chỉnh sửa JSON đang dùng", fontWeight = FontWeight.Bold, fontSize = 15.5.sp) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = jsonDraft,
                        onValueChange = { jsonDraft = it; jsonError = null },
                        placeholder = { Text("{ \"profileName\": \"...\", ... }", fontSize = 12.sp) },
                        modifier = Modifier.fillMaxWidth().height(260.dp),
                        textStyle = LocalTextStyle.current.copy(fontSize = 11.5.sp)
                    )
                    jsonError?.let { err ->
                        Text(err, color = SalaryRed, fontSize = 11.5.sp)
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        try {
                            val parsed = SalaryProfile.fromJson(jsonDraft)
                            val finalPf = if (jsonIsNew || activeProfile == null) {
                                parsed.copy(id = "pf_${System.currentTimeMillis()}")
                            } else {
                                parsed.copy(id = activeProfile.id)
                            }
                            val testRec = mapOf("2026-12-01" to WorkDayRecord("2026-12-01", WorkStatus.WORK, cong = 1.0, ot = 2.0))
                            val check = FormulaEngine.calculateMonth(finalPf, 2026, 12, testRec)
                            if (check.errors.isNotEmpty()) {
                                jsonError = "Lỗi công thức:\n" + check.errors.take(3).joinToString("\n")
                            } else {
                                onSaveProfile(finalPf, jsonIsNew || activeProfile == null)
                                notice = if (jsonIsNew) "Đã nạp mẫu: ${finalPf.profileName}" else "Đã cập nhật JSON: ${finalPf.profileName}"
                                showJsonDialog = false
                            }
                        } catch (e: Exception) {
                            jsonError = "JSON chưa đúng định dạng: ${e.message}"
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = SalaryGreen)
                ) { Text("Kiểm tra & Nạp") }
            },
            dismissButton = {
                TextButton(onClick = { showJsonDialog = false }) { Text("Hủy") }
            }
        )
    }
}
