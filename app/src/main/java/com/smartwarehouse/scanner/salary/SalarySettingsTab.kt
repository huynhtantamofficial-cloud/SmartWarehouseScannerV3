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
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

@Composable
fun SalarySettingsTab(
    profiles: List<SalaryProfile>,
    activeProfile: SalaryProfile,
    onSelectProfile: (String) -> Unit,
    onSaveProfile: (SalaryProfile, Boolean) -> Unit,
    onDeleteProfile: (String) -> Unit
) {
    val ctx = LocalContext.current
    var notice by remember { mutableStateOf<String?>(null) }

    // Trạng thái Phương pháp 2 (Prompt -> JSON)
    var showJsonDialog by remember { mutableStateOf(false) }
    var jsonIsNew by remember { mutableStateOf(true) }
    var jsonDraft by remember { mutableStateOf("") }
    var jsonError by remember { mutableStateOf<String?>(null) }

    // Trạng thái Phương pháp 1 (Tạo thủ công trên app)
    var showManualDialog by remember { mutableStateOf(false) }

    // Trạng thái Bộ dự tính thu nhập (1 ngày / 1 tuần / 1 tháng)
    var simWeekdays by remember { mutableIntStateOf(26) }
    var simSundays by remember { mutableIntStateOf(4) }
    var simOtPerDay by remember { mutableStateOf("0") }
    var simNightDays by remember { mutableIntStateOf(0) }

    var company by remember(activeProfile.id, activeProfile.meta) { mutableStateOf(activeProfile.meta.company) }
    var address by remember(activeProfile.id, activeProfile.meta) { mutableStateOf(activeProfile.meta.address) }
    var empId by remember(activeProfile.id, activeProfile.meta) { mutableStateOf(activeProfile.meta.empId) }
    var empName by remember(activeProfile.id, activeProfile.meta) { mutableStateOf(activeProfile.meta.empName) }
    var role by remember(activeProfile.id, activeProfile.meta) { mutableStateOf(activeProfile.meta.role) }
    val paramTexts = remember(activeProfile.id, activeProfile.params) {
        mutableStateMapOf<String, String>().apply {
            activeProfile.params.forEach { put(it.key, formatNum(it.value)) }
        }
    }

    // Ghép giá trị đang gõ trên form để dự tính nhảy số ngay lập tức
    val liveProfile = remember(activeProfile, paramTexts.toMap()) {
        val liveParams = activeProfile.params.map { p ->
            val v = paramTexts[p.key]?.replace(',', '.')?.toDoubleOrNull() ?: p.value
            p.copy(value = v)
        }
        activeProfile.copy(params = liveParams)
    }

    val forecast = remember(liveProfile, simWeekdays, simSundays, simOtPerDay, simNightDays) {
        val otVal = simOtPerDay.replace(',', '.').toDoubleOrNull() ?: 0.0
        SalarySimulator.simulate(
            profile = liveProfile,
            weekdaysPerMonth = simWeekdays,
            sundaysPerMonth = simSundays,
            otHoursPerDay = otVal,
            nightDaysPerMonth = simNightDays,
            weekdaysPerWeek = 6
        )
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

        // 1. Chọn mẫu & 2 Phương pháp tạo công thức lương
        Card(
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = Color.White),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Mẫu lương công ty", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                    if (profiles.none { it.profileName.contains("XP Power") }) {
                        Surface(
                            onClick = {
                                val xp = SalarySimulator.defaultXpPowerMags()
                                onSaveProfile(xp, true)
                                notice = "Đã thêm mẫu XP Power - Lầu 3 Mags (CN x2)!"
                            },
                            shape = RoundedCornerShape(50),
                            color = SalaryGreenBg
                        ) {
                            Text(
                                "+ Mẫu XP Power",
                                color = SalaryGreen,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    profiles.forEach { p ->
                        FilterChip(
                            selected = p.id == activeProfile.id,
                            onClick = { onSelectProfile(p.id) },
                            label = { Text(p.profileName, fontSize = 12.sp) }
                        )
                    }
                }

                Text("Chọn 1 trong 2 cách tạo công thức mới:", fontSize = 12.sp, color = Color(0xFF546E7A), fontWeight = FontWeight.SemiBold)

                // Phương pháp 1: Tạo thủ công ngay trên App
                Button(
                    onClick = { showManualDialog = true },
                    colors = ButtonDefaults.buttonColors(containerColor = SalaryGreen),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.Tune, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Cách 1: Tạo thủ công trên App", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                }

                // Phương pháp 2: Dùng Prompt Gemini -> Dán JSON
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(
                        onClick = {
                            val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            cm.setPrimaryClip(ClipData.newPlainText("SalaryPrompt", SALARY_PROMPT_TEMPLATE))
                            notice = "Đã copy Prompt! Mở Gemini, dán prompt + ảnh bảng lương để lấy JSON."
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 9.dp)
                    ) {
                        Icon(Icons.Default.ContentCopy, null, Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Cách 2: Copy Prompt", fontSize = 12.sp)
                    }
                    OutlinedButton(
                        onClick = {
                            jsonIsNew = true
                            jsonDraft = ""
                            jsonError = null
                            showJsonDialog = true
                        },
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, SalaryGreen),
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 9.dp)
                    ) {
                        Icon(Icons.Default.DataObject, null, tint = SalaryGreen, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Dán JSON", color = SalaryGreen, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }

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
                        Text("Xem / Sửa JSON mẫu này", fontSize = 12.sp)
                    }
                    Spacer(Modifier.weight(1f))
                    if (profiles.size > 1) {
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

        // 2. Bảng Dự Tính Thu Nhập Trước Khi Đi Làm (1 Ngày / 1 Tuần / 1 Tháng)
        Card(
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = Color.White),
            border = BorderStroke(1.2.dp, SalaryGreen.copy(alpha = 0.45f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(Icons.Default.Calculate, null, tint = SalaryGreen, modifier = Modifier.size(20.dp))
                    Text("Dự tính thu nhập trước (1 tuần / 1 tháng)", fontWeight = FontWeight.Bold, fontSize = 15.sp, color = Color(0xFF0A6B50))
                }
                Text(
                    "Chọn lịch làm dự kiến để xem trước mức lương của mẫu \"${liveProfile.profileName}\":",
                    fontSize = 12.sp,
                    color = Color(0xFF546E7A)
                )

                // Chọn nhanh kịch bản
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FilterChip(
                        selected = simWeekdays == 26 && simSundays == 0 && simOtPerDay == "0",
                        onClick = { simWeekdays = 26; simSundays = 0; simOtPerDay = "0"; simNightDays = 0 },
                        label = { Text("Chỉ 8h (nghỉ CN)", fontSize = 11.5.sp) }
                    )
                    FilterChip(
                        selected = simWeekdays == 26 && simSundays == 4 && simOtPerDay == "0",
                        onClick = { simWeekdays = 26; simSundays = 4; simOtPerDay = "0"; simNightDays = 0 },
                        label = { Text("8h + 4 CN (0 OT)", fontSize = 11.5.sp) }
                    )
                    FilterChip(
                        selected = simOtPerDay == "2",
                        onClick = { simWeekdays = 26; simSundays = 4; simOtPerDay = "2"; simNightDays = 0 },
                        label = { Text("OT 2h/ngày + 4 CN", fontSize = 11.5.sp) }
                    )
                    FilterChip(
                        selected = simOtPerDay == "4",
                        onClick = { simWeekdays = 26; simSundays = 4; simOtPerDay = "4"; simNightDays = 0 },
                        label = { Text("OT 4h/ngày + 4 CN", fontSize = 11.5.sp) }
                    )
                }

                // Tùy chỉnh chi tiết số ngày CN & giờ OT
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Số CN đi làm/tháng: $simSundays ngày", fontSize = 12.sp, fontWeight = FontWeight.Medium)
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            listOf(0, 2, 4, 5).forEach { cnt ->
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

                // 3 Ô kết quả 1 Ngày - 1 Tuần - 1 Tháng
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ForecastBox(
                        modifier = Modifier.weight(1f),
                        title = "1 Ngày (8h)",
                        amount = "${formatVnd(forecast.oneNormalDay)} đ",
                        sub = if (simSundays > 0) "CN: ${formatVnd(forecast.oneSundayDay)}đ" else "Ngày thường",
                        bg = Color(0xFFF1F8E9),
                        accent = Color(0xFF2E7D32)
                    )
                    ForecastBox(
                        modifier = Modifier.weight(1f),
                        title = "1 Tuần dự tính",
                        amount = "${formatVnd(forecast.oneWeekTotal)} đ",
                        sub = if (simSundays > 0) "6 ngày + 1 CN" else "6 ngày làm",
                        bg = Color(0xFFE0F7FA),
                        accent = Color(0xFF00695C)
                    )
                }

                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = SalaryGreen,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("1 Tháng dự kiến (${formatNum(forecast.totalCongQd)} công QĐ)", color = Color.White.copy(alpha = 0.9f), fontSize = 12.5.sp)
                            Text("${formatVnd(forecast.oneMonthTotal)} đ", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold)
                        }
                        Text(
                            "Lương công: ${formatVnd(forecast.oneMonthBasePay)}đ · OT: ${formatVnd(forecast.oneMonthOtPay)}đ · Phụ cấp: ${formatVnd(forecast.oneMonthAllowance)}đ" +
                                if (forecast.oneMonthDeduction > 0) " · Trừ: -${formatVnd(forecast.oneMonthDeduction)}đ" else "",
                            color = Color.White.copy(alpha = 0.88f),
                            fontSize = 11.sp
                        )
                    }
                }
            }
        }

        // 3. Thông số lương chỉnh nhanh
        Card(
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = Color.White),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Thông số tính lương (tự cập nhật dự tính ở trên)", fontWeight = FontWeight.Bold, fontSize = 14.5.sp)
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
            }
        }

        // 4. Thông tin in trên phiếu lương
        Card(
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = Color.White),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Thông tin phiếu lương", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                OutlinedTextField(value = company, onValueChange = { company = it }, label = { Text("Tên công ty") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = address, onValueChange = { address = it }, label = { Text("Địa chỉ") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = empId, onValueChange = { empId = it }, label = { Text("Mã nhân viên") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = empName, onValueChange = { empName = it }, label = { Text("Họ và tên") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = role, onValueChange = { role = it }, label = { Text("Chức danh") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            }
        }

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
                notice = "Đã lưu cài đặt cho ${updated.profileName}"
            },
            colors = ButtonDefaults.buttonColors(containerColor = SalaryGreen),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth().height(46.dp)
        ) {
            Icon(Icons.Default.Save, null, Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("Lưu cài đặt", fontWeight = FontWeight.Bold)
        }
    }

    // Dialog Phương pháp 1: Tạo mẫu lương thủ công trên app
    if (showManualDialog) {
        ManualProfileBuilderDialog(
            onDismiss = { showManualDialog = false },
            onCreated = { created ->
                onSaveProfile(created, true)
                notice = "Đã tạo mẫu thủ công: ${created.profileName}"
                showManualDialog = false
            }
        )
    }

    // Dialog Phương pháp 2: Dán / Sửa JSON
    if (showJsonDialog) {
        AlertDialog(
            onDismissRequest = { showJsonDialog = false },
            title = { Text(if (jsonIsNew) "Dán JSON mẫu lương từ Gemini" else "Chỉnh sửa JSON công thức", fontWeight = FontWeight.Bold, fontSize = 15.5.sp) },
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
                            val finalPf = if (jsonIsNew) parsed.copy(id = "pf_${System.currentTimeMillis()}") else parsed.copy(id = activeProfile.id)
                            val testRec = mapOf("2026-12-01" to WorkDayRecord("2026-12-01", WorkStatus.WORK, 1.0, 2.0))
                            val check = FormulaEngine.calculateMonth(finalPf, 2026, 12, testRec)
                            if (check.errors.isNotEmpty()) {
                                jsonError = "Lỗi công thức:\n" + check.errors.take(3).joinToString("\n")
                            } else {
                                onSaveProfile(finalPf, jsonIsNew)
                                notice = if (jsonIsNew) "Đã thêm mẫu: ${finalPf.profileName}" else "Đã cập nhật JSON: ${finalPf.profileName}"
                                showJsonDialog = false
                            }
                        } catch (e: Exception) {
                            jsonError = "JSON chưa đúng định dạng: ${e.message}"
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = SalaryGreen)
                ) { Text("Kiểm tra & Lưu") }
            },
            dismissButton = {
                TextButton(onClick = { showJsonDialog = false }) { Text("Hủy") }
            }
        )
    }
}

@Composable
private fun ForecastBox(
    modifier: Modifier,
    title: String,
    amount: String,
    sub: String,
    bg: Color,
    accent: Color
) {
    Surface(shape = RoundedCornerShape(12.dp), color = bg, modifier = modifier) {
        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, fontSize = 11.5.sp, color = Color(0xFF455A64), fontWeight = FontWeight.Medium)
            Text(amount, fontSize = 14.5.sp, color = accent, fontWeight = FontWeight.ExtraBold)
            Text(sub, fontSize = 10.5.sp, color = Color(0xFF607D8B))
        }
    }
}

@Composable
private fun ManualProfileBuilderDialog(
    onDismiss: () -> Unit,
    onCreated: (SalaryProfile) -> Unit
) {
    var profileName by remember { mutableStateOf("") }
    var company by remember { mutableStateOf("") }
    var role by remember { mutableStateOf("") }
    var empName by remember { mutableStateOf("Huỳnh Tấn Tam") }
    var luongCb by remember { mutableStateOf("7200000") }
    var congChuan by remember { mutableStateOf("26") }
    var hsCn by remember { mutableStateOf("2.0") }
    var hsOtThuong by remember { mutableStateOf("1.5") }
    var hsOtCn by remember { mutableStateOf("2.0") }
    var pcCaDem by remember { mutableStateOf("30") }
    var pcNgayCong by remember { mutableStateOf("0") }
    var deductBhxh by remember { mutableStateOf(false) }

    val allowances = remember {
        mutableStateListOf(
            "Phụ cấp chuyên cần" to "300000",
            "Phụ cấp đi lại, nhà ở" to "250000",
            "Phụ cấp hỗ trợ vị trí" to "0"
        )
    }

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
                        Text("Tạo mẫu lương thủ công", fontSize = 17.sp, fontWeight = FontWeight.Bold)
                    }
                }
            },
            bottomBar = {
                Surface(color = Color.White, shadowElevation = 6.dp) {
                    Button(
                        onClick = {
                            val built = SalarySimulator.buildManualProfile(
                                profileName = profileName.ifBlank { "${company.ifBlank { "Công ty mới" }} - ${role.ifBlank { "8h" }}" },
                                company = company.ifBlank { "Công ty mới" },
                                empName = empName,
                                empId = "",
                                role = role,
                                luongCb = luongCb.replace(".", "").replace(",", ".").toDoubleOrNull() ?: 7200000.0,
                                congChuan = congChuan.replace(",", ".").toDoubleOrNull() ?: 26.0,
                                hoursPerDay = 8.0,
                                hsCn = hsCn.replace(",", ".").toDoubleOrNull() ?: 2.0,
                                hsOtThuong = hsOtThuong.replace(",", ".").toDoubleOrNull() ?: 1.5,
                                hsOtCn = hsOtCn.replace(",", ".").toDoubleOrNull() ?: 2.0,
                                pcCaDemPercent = pcCaDem.replace(",", ".").toDoubleOrNull() ?: 30.0,
                                monthlyAllowances = allowances.map {
                                    it.first to (it.second.replace(".", "").replace(",", ".").toDoubleOrNull() ?: 0.0)
                                },
                                dailyAllowancePerCong = pcNgayCong.replace(".", "").replace(",", ".").toDoubleOrNull() ?: 0.0,
                                deductBhxh105 = deductBhxh
                            )
                            onCreated(built)
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = SalaryGreen),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(14.dp).height(48.dp)
                    ) {
                        Icon(Icons.Default.Check, null)
                        Spacer(Modifier.width(6.dp))
                        Text("Tạo mẫu & Xem dự tính ngay", fontWeight = FontWeight.Bold, fontSize = 14.5.sp)
                    }
                }
            },
            containerColor = Color(0xFFF4F6F8)
        ) { pad ->
            Column(
                modifier = Modifier.fillMaxSize().padding(pad).verticalScroll(rememberScrollState()).padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Card(shape = RoundedCornerShape(14.dp), colors = CardDefaults.cardColors(containerColor = Color.White)) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("1. Tên công ty & Vị trí", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                        OutlinedTextField(value = company, onValueChange = { company = it }, label = { Text("Tên công ty (VD: XP Power)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(value = role, onValueChange = { role = it }, label = { Text("Bộ phận / Vị trí (VD: Lầu 3 Mags)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(value = profileName, onValueChange = { profileName = it }, label = { Text("Tên gợi nhớ mẫu (để trống tự ghép)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(value = empName, onValueChange = { empName = it }, label = { Text("Họ tên của bạn") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    }
                }

                Card(shape = RoundedCornerShape(14.dp), colors = CardDefaults.cardColors(containerColor = Color.White)) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("2. Lương cơ bản & Hệ số Chủ nhật / Tăng ca", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = luongCb,
                                onValueChange = { luongCb = it },
                                label = { Text("Lương cơ bản") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                singleLine = true,
                                modifier = Modifier.weight(1.4f)
                            )
                            OutlinedTextField(
                                value = congChuan,
                                onValueChange = { congChuan = it },
                                label = { Text("Công chuẩn") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = hsCn,
                                onValueChange = { hsCn = it },
                                label = { Text("Hệ số CN (VD: 2.0)") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = pcCaDem,
                                onValueChange = { pcCaDem = it },
                                label = { Text("Ca đêm (%)") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = hsOtThuong,
                                onValueChange = { hsOtThuong = it },
                                label = { Text("OT thường (1.5)") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = hsOtCn,
                                onValueChange = { hsOtCn = it },
                                label = { Text("OT Chủ nhật (2.0)") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }

                Card(shape = RoundedCornerShape(14.dp), colors = CardDefaults.cardColors(containerColor = Color.White)) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("3. Các khoản phụ cấp hàng tháng", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                            TextButton(onClick = { allowances.add("Phụ cấp thêm" to "0") }) {
                                Icon(Icons.Default.Add, null, Modifier.size(16.dp))
                                Text("Thêm dòng", fontSize = 12.sp)
                            }
                        }
                        allowances.forEachIndexed { idx, pair ->
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                OutlinedTextField(
                                    value = pair.first,
                                    onValueChange = { allowances[idx] = it to pair.second },
                                    label = { Text("Tên phụ cấp", fontSize = 11.sp) },
                                    singleLine = true,
                                    modifier = Modifier.weight(1.3f)
                                )
                                OutlinedTextField(
                                    value = pair.second,
                                    onValueChange = { allowances[idx] = pair.first to it },
                                    label = { Text("Số tiền", fontSize = 11.sp) },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                                if (allowances.size > 1) {
                                    IconButton(onClick = { allowances.removeAt(idx) }, modifier = Modifier.size(32.dp)) {
                                        Icon(Icons.Default.Close, "Xóa", tint = SalaryRed, modifier = Modifier.size(16.dp))
                                    }
                                }
                            }
                        }
                        OutlinedTextField(
                            value = pcNgayCong,
                            onValueChange = { pcNgayCong = it },
                            label = { Text("Phụ cấp tính theo từng ngày công (nếu có)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = deductBhxh, onCheckedChange = { deductBhxh = it })
                            Text("Tự động trừ BHXH 10,5% lương cơ bản", fontSize = 13.sp)
                        }
                    }
                }
            }
        }
    }
}
