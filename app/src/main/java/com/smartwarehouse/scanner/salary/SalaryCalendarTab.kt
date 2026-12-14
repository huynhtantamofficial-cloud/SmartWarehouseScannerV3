package com.smartwarehouse.scanner.salary

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Calendar

val SalaryGreen = Color(0xFF0F9D76)
val SalaryGreenBg = Color(0xFFE6F7F1)
val SalaryOrange = Color(0xFFF57C00)
val SalaryRed = Color(0xFFD32F2F)

@Composable
fun SalaryCalendarTab(
    year: Int,
    month: Int,
    records: Map<String, WorkDayRecord>,
    monthlyResult: MonthlyCalcResult,
    onChangeMonth: (Int) -> Unit,
    onUpdateRecord: (String, WorkDayRecord?) -> Unit
) {
    val todayCal = remember { Calendar.getInstance() }
    val isCurrentMonth = todayCal.get(Calendar.YEAR) == year && (todayCal.get(Calendar.MONTH) + 1) == month
    val todayDay = todayCal.get(Calendar.DAY_OF_MONTH)

    var selectedDay by remember(year, month) { mutableIntStateOf(if (isCurrentMonth) todayDay else 1) }
    var showEditDialog by remember { mutableStateOf(false) }

    val firstCal = remember(year, month) {
        Calendar.getInstance().apply { set(year, month - 1, 1) }
    }
    val startOffset = firstCal.get(Calendar.DAY_OF_WEEK) - 1
    val maxDay = firstCal.getActualMaximum(Calendar.DAY_OF_MONTH)
    val totalCells = ((startOffset + maxDay + 6) / 7) * 7
    val selectedKey = makeDateKey(year, month, selectedDay)
    val selectedRec = records[selectedKey]

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFFF4F6F8))
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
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
                        Text(
                            "${formatNum(monthlyResult.totalCong)} công · ${formatNum(monthlyResult.totalOt)}h tăng ca",
                            fontSize = 12.5.sp,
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
                                Spacer(Modifier.weight(1f).height(52.dp))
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
                                            if (selectedDay == day) showEditDialog = true
                                            else selectedDay = day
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

                                    if (isToday) {
                                        Text(
                                            "Hôm nay",
                                            fontSize = 8.5.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = SalaryGreen,
                                            maxLines = 1,
                                            modifier = Modifier.align(Alignment.BottomCenter)
                                        )
                                    } else if (rec != null && rec.hasWork && rec.cong != 1.0) {
                                        Text(
                                            "${formatNum(rec.cong)}c",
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

                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    StatusLegendDot("Đủ công", SalaryGreen, SalaryGreenBg)
                    StatusLegendDot("Ca đêm", Color(0xFF3949AB), Color(0xFFE8EAF6))
                    StatusLegendDot("Nghỉ phép", Color(0xFF1E88E5), Color(0xFFE3F2FD))
                    StatusLegendDot("Nghỉ", SalaryRed, Color(0xFFFFEBEE))
                }
            }
        }

        Surface(
            onClick = { showEditDialog = true },
            shape = RoundedCornerShape(14.dp),
            color = Color.White,
            border = BorderStroke(1.dp, Color(0xFFE0E5EC)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        "Ngày $selectedDay/$month/$year",
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp
                    )
                    val desc = when {
                        selectedRec == null -> "Chưa chấm công • Bấm nút bên dưới hoặc chạm để nhập"
                        selectedRec.status == WorkStatus.WORK -> "Đủ công (${formatNum(selectedRec.cong)} công · OT ${formatNum(selectedRec.ot)}h)"
                        selectedRec.status == WorkStatus.NIGHT -> "Ca đêm (${formatNum(selectedRec.cong)} công · OT ${formatNum(selectedRec.ot)}h)"
                        selectedRec.status == WorkStatus.LEAVE -> "Nghỉ phép"
                        else -> "Nghỉ không lương"
                    }
                    Text(desc, fontSize = 12.sp, color = Color(0xFF546E7A))
                }
                Icon(Icons.Default.Edit, "Chỉnh chi tiết", tint = SalaryGreen, modifier = Modifier.size(20.dp))
            }
        }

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
                QuickActionBtn("Đủ công", Icons.Default.CheckCircle, SalaryGreen, SalaryGreenBg) {
                    val ot = selectedRec?.ot ?: 0.0
                    onUpdateRecord(selectedKey, WorkDayRecord(selectedKey, WorkStatus.WORK, 1.0, ot))
                }
                QuickActionBtn("Ca đêm", Icons.Default.NightsStay, Color(0xFF3949AB), Color(0xFFE8EAF6)) {
                    val ot = selectedRec?.ot ?: 0.0
                    onUpdateRecord(selectedKey, WorkDayRecord(selectedKey, WorkStatus.NIGHT, 1.0, ot))
                }
                QuickActionBtn("Nghỉ phép", Icons.Default.Umbrella, Color(0xFF1E88E5), Color(0xFFE3F2FD)) {
                    onUpdateRecord(selectedKey, WorkDayRecord(selectedKey, WorkStatus.LEAVE, 0.0, 0.0))
                }
                QuickActionBtn("Xóa", Icons.Default.Cancel, SalaryRed, Color(0xFFFFEBEE)) {
                    onUpdateRecord(selectedKey, null)
                }
                QuickActionBtn("Tăng ca", Icons.Default.AccessTime, SalaryOrange, Color(0xFFFFF3E0)) {
                    showEditDialog = true
                }
                QuickActionBtn("Nghỉ", Icons.Default.Hotel, Color(0xFF0288D1), Color(0xFFE1F5FE)) {
                    onUpdateRecord(selectedKey, WorkDayRecord(selectedKey, WorkStatus.OFF, 0.0, 0.0))
                }
            }
        }
    }

    if (showEditDialog) {
        var congText by remember(selectedKey) { mutableStateOf(formatNum(selectedRec?.cong ?: 1.0)) }
        var otText by remember(selectedKey) { mutableStateOf(formatNum(selectedRec?.ot ?: 0.0)) }
        var status by remember(selectedKey) { mutableStateOf(selectedRec?.status ?: WorkStatus.WORK) }
        var isHoliday by remember(selectedKey) { mutableStateOf(selectedRec?.isHoliday ?: false) }

        AlertDialog(
            onDismissRequest = { showEditDialog = false },
            title = { Text("Chấm công ngày $selectedDay/$month/$year", fontWeight = FontWeight.Bold, fontSize = 16.sp) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(
                            WorkStatus.WORK to "Đi làm",
                            WorkStatus.NIGHT to "Ca đêm",
                            WorkStatus.LEAVE to "Phép",
                            WorkStatus.OFF to "Nghỉ"
                        ).forEach { (st, lb) ->
                            FilterChip(
                                selected = status == st,
                                onClick = { status = st },
                                label = { Text(lb, fontSize = 11.5.sp) }
                            )
                        }
                    }
                    if (status == WorkStatus.WORK || status == WorkStatus.NIGHT) {
                        OutlinedTextField(
                            value = congText,
                            onValueChange = { congText = it },
                            label = { Text("Số công (1 = 8h, 2 = 16h, 0.5 = nửa ngày)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = otText,
                            onValueChange = { otText = it },
                            label = { Text("Số giờ tăng ca (VD: 4.5, 5, 5.5, 6)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf("0", "2", "4.5", "5", "5.5", "6").forEach { preset ->
                                Surface(
                                    onClick = { otText = preset },
                                    shape = RoundedCornerShape(8.dp),
                                    color = if (otText == preset) SalaryOrange else Color(0xFFFFF3E0)
                                ) {
                                    Text(
                                        "${preset}h",
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = if (otText == preset) Color.White else SalaryOrange,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                    )
                                }
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = isHoliday, onCheckedChange = { isHoliday = it })
                            Text("Ngày Lễ / Tết (is_le = 1)", fontSize = 13.sp)
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val c = congText.replace(',', '.').toDoubleOrNull() ?: 1.0
                        val o = otText.replace(',', '.').toDoubleOrNull() ?: 0.0
                        onUpdateRecord(selectedKey, WorkDayRecord(selectedKey, status, c, o, isHoliday))
                        showEditDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = SalaryGreen)
                ) { Text("Lưu") }
            },
            dismissButton = {
                TextButton(onClick = { showEditDialog = false }) { Text("Đóng") }
            }
        )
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
        modifier = Modifier.width(52.dp).clickable(onClick = onClick)
    ) {
        Box(
            modifier = Modifier.size(40.dp).clip(CircleShape).background(bg),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, label, tint = tint, modifier = Modifier.size(22.dp))
        }
        Spacer(Modifier.height(4.dp))
        Text(
            label,
            fontSize = 10.5.sp,
            color = Color(0xFF37474F),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center
        )
    }
}
