package com.smartwarehouse.scanner.salary

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Calendar

enum class ReportRange(val label: String) {
    TODAY("Hôm nay"),
    WEEK("Tuần"),
    HALF_MONTH("½ tháng"),
    MONTH("Tháng"),
    CUSTOM("Tùy chọn")
}

@Composable
fun SalaryReportTab(
    profile: SalaryProfile?,
    year: Int,
    month: Int,
    records: Map<String, WorkDayRecord>,
    isPaid: Boolean,
    onChangeMonth: (Int) -> Unit,
    onTogglePaid: () -> Unit,
    onOpenPayslip: (MonthlyCalcResult, String) -> Unit,
    onGoToSettings: () -> Unit
) {
    val ctx = LocalContext.current
    if (profile == null) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xFFF4F6F8))
                .padding(20.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(Icons.Default.ReceiptLong, null, tint = SalaryGreen, modifier = Modifier.size(54.dp))
            Spacer(Modifier.height(12.dp))
            Text("Chưa có mẫu công thức tính lương", fontWeight = FontWeight.Bold, fontSize = 17.sp)
            Spacer(Modifier.height(6.dp))
            Text(
                "App không cài sẵn công thức cứng. Vào Cài đặt để copy Prompt gửi Gemini rồi dán JSON của công ty hoặc công việc của bạn vào.",
                fontSize = 13.sp,
                color = Color(0xFF546E7A),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center
            )
            Spacer(Modifier.height(16.dp))
            Button(
                onClick = onGoToSettings,
                colors = ButtonDefaults.buttonColors(containerColor = SalaryGreen),
                shape = RoundedCornerShape(12.dp)
            ) {
                Text("Mở Cài đặt Prompt / JSON", fontWeight = FontWeight.Bold)
            }
        }
        return
    }

    var range by remember { mutableStateOf(ReportRange.MONTH) }
    var customStart by remember { mutableIntStateOf(1) }
    var customEnd by remember { mutableIntStateOf(15) }
    var showCustomDialog by remember { mutableStateOf(false) }

    val todayCal = remember { Calendar.getInstance() }
    val maxDay = remember(year, month) {
        Calendar.getInstance().apply { set(year, month - 1, 1) }.getActualMaximum(Calendar.DAY_OF_MONTH)
    }

    val dayFilter: (Int) -> Boolean = remember(range, year, month, customStart, customEnd) {
        val isCurMonth = todayCal.get(Calendar.YEAR) == year && (todayCal.get(Calendar.MONTH) + 1) == month
        val refDay = if (isCurMonth) todayCal.get(Calendar.DAY_OF_MONTH) else 1
        when (range) {
            ReportRange.TODAY -> { d -> d == refDay }
            ReportRange.WEEK -> { d ->
                val c = Calendar.getInstance().apply { set(year, month - 1, refDay) }
                val dow = c.get(Calendar.DAY_OF_WEEK) - 1
                val startW = (refDay - dow).coerceAtLeast(1)
                val endW = (startW + 6).coerceAtMost(maxDay)
                d in startW..endW
            }
            ReportRange.HALF_MONTH -> { d -> d in 1..15 }
            ReportRange.MONTH -> { _ -> true }
            ReportRange.CUSTOM -> { d -> d in customStart.coerceAtMost(customEnd)..customEnd.coerceAtLeast(customStart) }
        }
    }

    val periodLabel = remember(range, year, month, customStart, customEnd, maxDay) {
        val mStr = String.format("%02d", month)
        when (range) {
            ReportRange.TODAY -> {
                val d = todayCal.get(Calendar.DAY_OF_MONTH)
                "Ngày ${String.format("%02d", d)}/$mStr/$year"
            }
            ReportRange.WEEK -> "Tuần trong tháng $mStr/$year"
            ReportRange.HALF_MONTH -> "Kỳ lương 01/$mStr/$year - 15/$mStr/$year"
            ReportRange.MONTH -> "Kỳ lương 01/$mStr/$year - ${String.format("%02d", maxDay)}/$mStr/$year"
            ReportRange.CUSTOM -> "Kỳ lương ${String.format("%02d", customStart)}/$mStr/$year - ${String.format("%02d", customEnd)}/$mStr/$year"
        }
    }

    val result = remember(profile, year, month, records, dayFilter) {
        FormulaEngine.calculateMonth(profile, year, month, records, dayFilter)
    }

    val v = result.values
    val thucLinh = v["thuc_linh"] ?: v["tong_thu_nhap"] ?: result.sumDailyIncome
    val luong1Cong = v["luong_1_cong"] ?: 0.0
    val luongCb = v["luong_cb"] ?: 0.0
    val congChuan = v["cong_chuan"] ?: 0.0
    val luongChinh = v["luong_chinh"] ?: 0.0
    val tongOt = v["tong_ot"] ?: 0.0
    val tongPc = v["tong_pc"] ?: 0.0
    val pcThang = v["pc_thang"] ?: 0.0

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFFF4F6F8))
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            ReportRange.entries.forEach { r ->
                val selected = range == r
                Surface(
                    onClick = {
                        range = r
                        if (r == ReportRange.CUSTOM) showCustomDialog = true
                    },
                    shape = RoundedCornerShape(50),
                    color = if (selected) SalaryGreen else Color.White,
                    border = if (selected) null else BorderStroke(1.dp, Color(0xFFE0E5EC))
                ) {
                    Text(
                        text = r.label,
                        color = if (selected) Color.White else Color(0xFF37474F),
                        fontSize = 12.5.sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp)
                    )
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = { onChangeMonth(-1) }) {
                Icon(Icons.Default.ChevronLeft, "Tháng trước", tint = SalaryGreen)
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Tháng $month $year", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Color(0xFF1A1C1E))
                Icon(Icons.Default.CalendarMonth, null, tint = SalaryGreen, modifier = Modifier.size(18.dp))
            }
            IconButton(onClick = { onChangeMonth(1) }) {
                Icon(Icons.Default.ChevronRight, "Tháng sau", tint = SalaryGreen)
            }
        }

        Card(
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = SalaryGreen),
            elevation = CardDefaults.cardElevation(defaultElevation = 3.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Top
                ) {
                    Column {
                        Text("Thu nhập ước tính", color = Color.White.copy(alpha = 0.88f), fontSize = 13.sp)
                        Spacer(Modifier.height(4.dp))
                        Row(verticalAlignment = Alignment.Bottom) {
                            Text(
                                formatVnd(thucLinh),
                                color = Color.White,
                                fontSize = 28.sp,
                                fontWeight = FontWeight.ExtraBold
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                "đ",
                                color = Color.White,
                                fontSize = 20.sp,
                                fontWeight = FontWeight.Bold,
                                textDecoration = TextDecoration.Underline,
                                modifier = Modifier.padding(bottom = 3.dp)
                            )
                        }
                    }
                    Surface(shape = RoundedCornerShape(10.dp), color = Color.White.copy(alpha = 0.16f)) {
                        Icon(Icons.Default.Payments, null, tint = Color.White, modifier = Modifier.padding(8.dp).size(24.dp))
                    }
                }

                HorizontalDivider(color = Color.White.copy(alpha = 0.2f))

                if (luongCb > 0 && congChuan > 0) {
                    GreenSummaryRow(
                        "Lương 1 công = ${formatVnd(luongCb)} ÷ ${formatNum(congChuan)} công chuẩn",
                        "${formatVnd(luong1Cong)} đ"
                    )
                }
                if (result.totalCong > 0) {
                    val qdText = if (result.totalCongQd != result.totalCong) {
                        "${formatNum(result.totalCong)} → ${formatNum(result.totalCongQd)} công"
                    } else {
                        "${formatNum(result.totalCong)} công"
                    }
                    GreenSummaryRow("Công quy đổi hệ số", qdText)
                }
                if (luongChinh > 0) GreenSummaryRow("Lương chính / công", "${formatVnd(luongChinh)} đ")
                if (tongOt > 0) GreenSummaryRow("Tăng ca", "+${formatVnd(tongOt)} đ")
                if (tongPc > 0) GreenSummaryRow("Phụ cấp", "+${formatVnd(tongPc)} đ")

                profile.payslipIncome.filter { it.stt.contains(",") }.forEach { subRow ->
                    val subVal = v[subRow.key] ?: 0.0
                    val extra = if (subRow.sub.isNotEmpty()) " · ${renderSubTemplate(subRow.sub, v)}" else ""
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(start = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("• ${subRow.label}$extra", color = Color.White.copy(alpha = 0.85f), fontSize = 12.sp)
                        Text("+${formatVnd(subVal)} đ", color = Color.White.copy(alpha = 0.92f), fontSize = 12.sp, fontWeight = FontWeight.Medium)
                    }
                }

                Spacer(Modifier.height(4.dp))

                Surface(
                    onClick = { onOpenPayslip(result, periodLabel) },
                    shape = RoundedCornerShape(12.dp),
                    color = Color.White.copy(alpha = 0.18f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(vertical = 11.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.ReceiptLong, null, tint = Color.White, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Xem phiếu lương", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                        Spacer(Modifier.width(4.dp))
                        Icon(Icons.Default.ChevronRight, null, tint = Color.White, modifier = Modifier.size(18.dp))
                    }
                }

                TextButton(
                    onClick = { SalaryExporter.shareAttendanceCsv(ctx, result, periodLabel) },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.FileDownload, null, tint = Color.White, modifier = Modifier.size(17.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Xuất bảng chấm công (Excel CSV)", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }

                Surface(
                    onClick = onTogglePaid,
                    shape = RoundedCornerShape(12.dp),
                    color = if (isPaid) Color.White.copy(alpha = 0.22f) else Color.Transparent,
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.45f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(vertical = 10.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            if (isPaid) Icons.Default.CheckCircle else Icons.Default.RadioButtonUnchecked,
                            null,
                            tint = Color.White,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            if (isPaid) "Đã nhận lương kỳ này ✓" else "Đánh dấu đã nhận lương kỳ này",
                            color = Color.White,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }
        }

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            StatMiniCard(
                modifier = Modifier.weight(1f),
                icon = Icons.Default.EventAvailable,
                iconTint = SalaryGreen,
                iconBg = SalaryGreenBg,
                value = formatNum(result.totalCong),
                subtitle = "Ngày công"
            )
            StatMiniCard(
                modifier = Modifier.weight(1f),
                icon = Icons.Default.Schedule,
                iconTint = Color(0xFF00838F),
                iconBg = Color(0xFFE0F7FA),
                value = formatHoursLabel(result.totalHours),
                subtitle = "Tổng giờ"
            )
        }

        Text("Chi tiết từng ngày", fontSize = 17.sp, fontWeight = FontWeight.Bold, color = Color(0xFF1A1C1E))

        if (result.days.isEmpty()) {
            Card(
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = Color.White),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    "Chưa có dữ liệu chấm công trong khoảng thời gian này.",
                    color = Color(0xFF607D8B),
                    fontSize = 13.sp,
                    modifier = Modifier.padding(16.dp)
                )
            }
        } else {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = Color.White),
                elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    result.days.forEachIndexed { idx, d ->
                        DailyBreakdownRow(d)
                        if (idx < result.days.lastIndex) {
                            HorizontalDivider(color = Color(0xFFECEFF1))
                        }
                    }

                    HorizontalDivider(color = Color(0xFFCFD8DC), thickness = 1.2.dp)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Cộng các ngày ở trên", color = Color(0xFF546E7A), fontSize = 13.sp)
                        Text(formatVnd(result.sumDailyIncome), fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                    }
                    if (pcThang > 0) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Phụ cấp tính theo tháng", color = Color(0xFF546E7A), fontSize = 13.sp)
                            Text("+${formatVnd(pcThang)}", color = SalaryGreen, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                        }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Thu nhập ước tính", fontWeight = FontWeight.Bold, fontSize = 14.5.sp)
                        Text("${formatVnd(thucLinh)} đ", color = SalaryGreen, fontWeight = FontWeight.ExtraBold, fontSize = 15.5.sp)
                    }
                }
            }
        }
    }

    if (showCustomDialog) {
        AlertDialog(
            onDismissRequest = { showCustomDialog = false },
            title = { Text("Chọn khoảng ngày trong tháng $month", fontWeight = FontWeight.Bold, fontSize = 15.sp) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Từ ngày: $customStart  →  Đến ngày: $customEnd")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { customStart = 1; customEnd = 15 }) { Text("1 - 15") }
                        OutlinedButton(onClick = { customStart = 16; customEnd = maxDay }) { Text("16 - $maxDay") }
                        OutlinedButton(onClick = { customStart = 1; customEnd = maxDay }) { Text("Cả tháng") }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = { showCustomDialog = false },
                    colors = ButtonDefaults.buttonColors(containerColor = SalaryGreen)
                ) { Text("Áp dụng") }
            }
        )
    }
}

@Composable
private fun GreenSummaryRow(left: String, right: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(left, color = Color.White.copy(alpha = 0.9f), fontSize = 12.5.sp, modifier = Modifier.weight(1f))
        Text(right, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun StatMiniCard(
    modifier: Modifier,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    iconTint: Color,
    iconBg: Color,
    value: String,
    subtitle: String
) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = Color.White),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Box(
                modifier = Modifier.size(34.dp).clip(CircleShape).background(iconBg),
                contentAlignment = Alignment.Center
            ) {
                Icon(icon, null, tint = iconTint, modifier = Modifier.size(18.dp))
            }
            Text(value, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold, color = Color(0xFF1A1C1E))
            Text(subtitle, fontSize = 12.sp, color = Color(0xFF607D8B))
        }
    }
}

@Composable
private fun DailyBreakdownRow(d: DailyCalcResult) {
    val dv = d.values
    val tienCong = dv["tien_cong"] ?: 0.0
    val tienOt = dv["tien_ot"] ?: 0.0
    val phuCap = dv["phu_cap"] ?: 0.0
    val thucNhan = dv["thuc_nhan"] ?: (tienCong + tienOt + phuCap)
    val baseHours = d.record.netWorkHours()

    val (badgeLabel, badgeTint, badgeBg) = when (d.record.status) {
        WorkStatus.NIGHT -> Triple(d.record.shiftLabel.ifBlank { "Ca đêm" }, Color(0xFF3949AB), Color(0xFFE8EAF6))
        WorkStatus.LEAVE -> Triple("Nghỉ phép", Color(0xFF1E88E5), Color(0xFFE3F2FD))
        WorkStatus.OFF -> Triple("Nghỉ", SalaryRed, Color(0xFFFFEBEE))
        else -> Triple(d.record.shiftLabel.ifBlank { "Đủ công" }, SalaryGreen, SalaryGreenBg)
    }

    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(34.dp)) {
            Text(
                String.format("%02d", d.dayOfMonth),
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                color = if (d.isSunday) SalaryRed else Color(0xFF1A1C1E)
            )
            Text(
                d.dowLabel,
                fontSize = 11.5.sp,
                color = if (d.isSunday) SalaryRed else Color(0xFF78909C)
            )
        }

        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(shape = RoundedCornerShape(50), color = badgeBg, modifier = Modifier.weight(1f)) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Box(Modifier.size(7.dp).clip(CircleShape).background(badgeTint))
                        Text(badgeLabel, color = badgeTint, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    }
                }
                Spacer(Modifier.width(10.dp))
                Column(horizontalAlignment = Alignment.End) {
                    Text(formatHoursLabel(baseHours), fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFF37474F))
                    if (d.record.ot > 0.0) {
                        Text("+${formatHoursLabel(d.record.ot)}", fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = SalaryOrange)
                    }
                }
            }

            if (d.record.hasWork) {
                if (tienCong > 0.0) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Tiền công (${d.record.startTime}-${d.record.endTime})", color = Color(0xFF607D8B), fontSize = 12.sp)
                        Text(formatVnd(tienCong), fontSize = 12.5.sp, color = Color(0xFF263238))
                    }
                }
                if (tienOt > 0.0) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Tăng ca", color = Color(0xFF607D8B), fontSize = 12.sp)
                        Text("+${formatVnd(tienOt)}", fontSize = 12.5.sp, color = SalaryOrange, fontWeight = FontWeight.Medium)
                    }
                }
                if (phuCap > 0.0) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Phụ cấp", color = Color(0xFF607D8B), fontSize = 12.sp)
                        Text("+${formatVnd(phuCap)}", fontSize = 12.5.sp, color = SalaryGreen, fontWeight = FontWeight.Medium)
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Thực nhận", fontWeight = FontWeight.Bold, fontSize = 13.sp, color = Color(0xFF1A1C1E))
                    Text("${formatVnd(thucNhan)} đ", fontWeight = FontWeight.Bold, fontSize = 13.sp, color = Color(0xFF1A1C1E))
                }
            }
        }
    }
}

fun renderSubTemplate(template: String, vars: Map<String, Double>): String {
    var out = template
    val regex = Regex("\\{([a-zA-Z0-9_]+)\\}")
    regex.findAll(template).forEach { m ->
        val key = m.groupValues[1]
        val v = vars[key] ?: 0.0
        val formatted = if (v >= 1000.0) formatVnd(v) else formatNum(v)
        out = out.replace("{$key}", formatted)
    }
    return out
}
