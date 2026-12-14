package com.smartwarehouse.scanner.salary

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val BorderGray = Color(0xFFB0BEC5)
private val HeaderGray = Color(0xFFF5F7F9)

@Composable
fun SalaryPayslipDialog(
    result: MonthlyCalcResult,
    periodLabel: String,
    onDismiss: () -> Unit
) {
    val ctx = LocalContext.current
    val overrides = remember { mutableStateMapOf<String, Double>() }
    var showEditDeductions by remember { mutableStateOf(false) }

    val mergedValues = remember(result, overrides.toMap()) {
        val m = LinkedHashMap<String, Double>(result.values)
        m.putAll(overrides)
        val tongThu = m["tong_thu_nhap"] ?: result.sumDailyIncome
        val tongTru = if (result.profile.payslipDeductions.isNotEmpty()) {
            result.profile.payslipDeductions.sumOf { m[it.key] ?: 0.0 }
        } else {
            m["tong_tru"] ?: 0.0
        }
        m["tong_tru"] = tongTru
        m["thuc_linh"] = tongThu - tongTru
        m
    }

    val todayStr = remember { SimpleDateFormat("'Ngày' dd 'tháng' MM 'năm' yyyy", Locale("vi", "VN")).format(Date()) }
    val meta = result.profile.meta
    val luongCb = mergedValues["luong_cb"] ?: 0.0
    val congChuan = mergedValues["cong_chuan"] ?: 0.0
    val tongThuNhap = mergedValues["tong_thu_nhap"] ?: 0.0
    val tongTru = mergedValues["tong_tru"] ?: 0.0
    val thucLinh = mergedValues["thuc_linh"] ?: 0.0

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
                        IconButton(onClick = onDismiss) {
                            Icon(Icons.Default.ArrowBack, "Quay lại", tint = Color(0xFF1A1C1E))
                        }
                        Text("Phiếu lương", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Color(0xFF1A1C1E))
                    }
                }
            },
            bottomBar = {
                Surface(color = Color.White, shadowElevation = 6.dp) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        if (result.profile.payslipDeductions.isNotEmpty()) {
                            OutlinedButton(
                                onClick = { showEditDeductions = true },
                                border = BorderStroke(1.5.dp, SalaryGreen),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.weight(0.42f).height(46.dp)
                            ) {
                                Icon(Icons.Default.EditNote, null, tint = SalaryGreen, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Thông tin", color = SalaryGreen, fontWeight = FontWeight.Bold, fontSize = 13.5.sp)
                            }
                        }
                        Button(
                            onClick = { SalaryExporter.sharePayslipImage(ctx, result, mergedValues, periodLabel, todayStr) },
                            colors = ButtonDefaults.buttonColors(containerColor = SalaryGreen),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(if (result.profile.payslipDeductions.isNotEmpty()) 0.58f else 1f).height(46.dp)
                        ) {
                            Icon(Icons.Default.Share, null, tint = Color.White, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Chia sẻ · Ảnh PNG", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.5.sp)
                        }
                    }
                }
            },
            containerColor = Color(0xFFF4F6F8)
        ) { pad ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(pad)
                    .verticalScroll(rememberScrollState())
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color.White)
                        .border(1.dp, BorderGray)
                ) {
                    if (meta.company.isNotEmpty()) {
                        PayslipSingleLine(meta.company, bold = true)
                        HorizontalDivider(color = BorderGray)
                    }
                    if (meta.address.isNotEmpty()) {
                        PayslipSingleLine("Địa chỉ: ${meta.address}")
                        HorizontalDivider(color = BorderGray)
                    }
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text("PHIẾU THU NHẬP", fontSize = 18.sp, fontWeight = FontWeight.ExtraBold, color = Color(0xFF1A1C1E))
                        Spacer(Modifier.height(2.dp))
                        Text(periodLabel, fontSize = 12.5.sp, color = Color(0xFF607D8B))
                    }
                    HorizontalDivider(color = BorderGray)
                    PayslipSingleLine(todayStr)
                    HorizontalDivider(color = BorderGray)

                    if (meta.empId.isNotEmpty()) PayslipKvRow("Mã nhân viên", meta.empId, boldVal = true)
                    if (meta.empName.isNotEmpty()) PayslipKvRow("Họ và tên", meta.empName, boldVal = true)
                    if (meta.role.isNotEmpty()) PayslipKvRow("Vị trí / Công việc", meta.role, boldVal = true)
                    if (luongCb > 0) PayslipKvRow("Lương cơ bản", formatVnd(luongCb), boldVal = true)
                    PayslipKvRow("Ngày công thực tế", formatNum(result.totalCong), boldVal = true)
                    if (congChuan > 0) PayslipKvRow("Ngày công chuẩn", formatNum(congChuan), boldVal = true)
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color.White)
                        .border(1.dp, BorderGray)
                ) {
                    PayslipTableHeader("Các khoản thu nhập")
                    result.profile.payslipIncome.forEach { row ->
                        val amount = mergedValues[row.key] ?: 0.0
                        val subText = if (row.sub.isNotEmpty()) renderSubTemplate(row.sub, mergedValues) else ""
                        PayslipDataRow(
                            stt = row.stt,
                            title = row.label,
                            sub = subText,
                            amount = formatVnd(amount),
                            bold = row.bold
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 9.dp),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Tổng cộng", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                        Text(formatVnd(tongThuNhap), fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    }
                }

                if (result.profile.payslipDeductions.isNotEmpty()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Color.White)
                            .border(1.dp, BorderGray)
                    ) {
                        PayslipTableHeader("Các khoản trừ vào lương")
                        result.profile.payslipDeductions.forEach { row ->
                            val amount = mergedValues[row.key] ?: 0.0
                            PayslipDataRow(
                                stt = row.stt,
                                title = row.label,
                                sub = "",
                                amount = formatVnd(amount),
                                bold = row.bold
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 9.dp),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("Tổng cộng", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                            Text(formatVnd(tongTru), fontWeight = FontWeight.Bold, fontSize = 14.sp)
                        }
                    }
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color.White)
                        .border(1.dp, BorderGray)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Tổng số tiền thực nhận", fontWeight = FontWeight.Bold, fontSize = 14.sp, modifier = Modifier.weight(1f))
                        Text(formatVnd(thucLinh), color = SalaryGreen, fontWeight = FontWeight.ExtraBold, fontSize = 16.sp)
                    }
                    HorizontalDivider(color = BorderGray)
                    Text(
                        text = "Bằng chữ: ${VietnameseMoney.toWords(thucLinh)}",
                        fontStyle = FontStyle.Italic,
                        fontSize = 13.sp,
                        color = Color(0xFF263238),
                        modifier = Modifier.padding(10.dp)
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 16.dp),
                    horizontalArrangement = Arrangement.SpaceAround
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("Người lập phiếu", fontWeight = FontWeight.Bold, fontSize = 13.5.sp)
                        Text("Ký và ghi rõ họ tên", fontStyle = FontStyle.Italic, fontSize = 11.5.sp, color = Color(0xFF607D8B))
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("Người nhận tiền", fontWeight = FontWeight.Bold, fontSize = 13.5.sp)
                        Text("Ký và ghi rõ họ tên", fontStyle = FontStyle.Italic, fontSize = 11.5.sp, color = Color(0xFF607D8B))
                        Spacer(Modifier.height(34.dp))
                        Text(meta.empName, fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp)
                    }
                }
            }
        }
    }

    if (showEditDeductions) {
        val texts = remember {
            mutableStateMapOf<String, String>().apply {
                result.profile.payslipDeductions.forEach { d ->
                    put(d.key, formatNum(mergedValues[d.key] ?: 0.0))
                }
            }
        }
        AlertDialog(
            onDismissRequest = { showEditDeductions = false },
            title = { Text("Điều chỉnh khoản trừ kỳ này", fontWeight = FontWeight.Bold, fontSize = 15.5.sp) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    result.profile.payslipDeductions.forEach { d ->
                        OutlinedTextField(
                            value = texts[d.key] ?: "0",
                            onValueChange = { texts[d.key] = it },
                            label = { Text(d.label) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        result.profile.payslipDeductions.forEach { d ->
                            val v = texts[d.key]?.replace(".", "")?.replace(",", ".")?.toDoubleOrNull() ?: 0.0
                            overrides[d.key] = v
                        }
                        showEditDeductions = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = SalaryGreen)
                ) { Text("Cập nhật") }
            },
            dismissButton = {
                TextButton(onClick = { showEditDeductions = false }) { Text("Hủy") }
            }
        )
    }
}

@Composable
private fun PayslipSingleLine(text: String, bold: Boolean = false) {
    Text(
        text = text,
        fontSize = 13.5.sp,
        fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal,
        color = Color(0xFF1A1C1E),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp)
    )
}

@Composable
private fun PayslipKvRow(label: String, value: String, boldVal: Boolean = false) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 5.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, fontSize = 13.sp, color = Color(0xFF37474F), modifier = Modifier.weight(0.45f))
        Text(value, fontSize = 13.sp, fontWeight = if (boldVal) FontWeight.Bold else FontWeight.Normal, modifier = Modifier.weight(0.55f))
    }
}

@Composable
private fun PayslipTableHeader(colTitle: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(HeaderGray)
            .height(IntrinsicSize.Min)
    ) {
        Text(
            "STT",
            fontWeight = FontWeight.Bold,
            fontSize = 13.sp,
            textAlign = TextAlign.Center,
            modifier = Modifier.width(44.dp).padding(vertical = 8.dp)
        )
        VerticalDivider(color = BorderGray)
        Text(
            colTitle,
            fontWeight = FontWeight.Bold,
            fontSize = 13.sp,
            modifier = Modifier.weight(1f).padding(horizontal = 8.dp, vertical = 8.dp)
        )
        VerticalDivider(color = BorderGray)
        Text(
            "Số tiền",
            fontWeight = FontWeight.Bold,
            fontSize = 13.sp,
            textAlign = TextAlign.End,
            modifier = Modifier.width(105.dp).padding(horizontal = 8.dp, vertical = 8.dp)
        )
    }
    HorizontalDivider(color = BorderGray)
}

@Composable
private fun PayslipDataRow(stt: String, title: String, sub: String, amount: String, bold: Boolean) {
    Row(
        modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            stt,
            fontSize = 12.5.sp,
            textAlign = TextAlign.Center,
            modifier = Modifier.width(44.dp).padding(vertical = 7.dp)
        )
        VerticalDivider(color = BorderGray)
        Column(modifier = Modifier.weight(1f).padding(horizontal = 8.dp, vertical = 6.dp)) {
            Text(
                title,
                fontSize = 13.sp,
                fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal,
                color = Color(0xFF1A1C1E)
            )
            if (sub.isNotEmpty()) {
                Text(sub, fontSize = 11.5.sp, color = Color(0xFF607D8B))
            }
        }
        VerticalDivider(color = BorderGray)
        Text(
            amount,
            fontSize = 13.sp,
            fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal,
            textAlign = TextAlign.End,
            modifier = Modifier.width(105.dp).padding(horizontal = 8.dp, vertical = 7.dp)
        )
    }
    HorizontalDivider(color = BorderGray)
}
