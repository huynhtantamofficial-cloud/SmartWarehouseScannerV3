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
    var showJsonDialog by remember { mutableStateOf(false) }
    var jsonIsNew by remember { mutableStateOf(true) }
    var jsonDraft by remember { mutableStateOf("") }
    var jsonError by remember { mutableStateOf<String?>(null) }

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

        Card(
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = Color.White),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Mẫu công thức lương (Prompt → JSON)", fontWeight = FontWeight.Bold, fontSize = 15.sp)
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
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(
                        onClick = {
                            val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            cm.setPrimaryClip(ClipData.newPlainText("SalaryPrompt", SALARY_PROMPT_TEMPLATE))
                            notice = "Đã copy Prompt mẫu! Mở Gemini, dán prompt kèm ảnh phiếu lương để lấy JSON."
                        },
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp)
                    ) {
                        Icon(Icons.Default.ContentCopy, null, Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Copy Prompt", fontSize = 12.sp)
                    }
                    Button(
                        onClick = {
                            jsonIsNew = true
                            jsonDraft = ""
                            jsonError = null
                            showJsonDialog = true
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = SalaryGreen),
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp)
                    ) {
                        Icon(Icons.Default.Add, null, Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Dán JSON mới", fontSize = 12.sp)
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
                        Text("Sửa JSON mẫu này", fontSize = 12.sp)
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

        Card(
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = Color.White),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Thông số tính lương", fontWeight = FontWeight.Bold, fontSize = 15.sp)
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
                val updatedParams = activeProfile.params.map { p ->
                    val v = paramTexts[p.key]?.replace(',', '.')?.toDoubleOrNull() ?: p.value
                    p.copy(value = v)
                }
                val updated = activeProfile.copy(
                    meta = activeProfile.meta.copy(
                        company = company.trim(),
                        address = address.trim(),
                        empId = empId.trim(),
                        empName = empName.trim(),
                        role = role.trim()
                    ),
                    params = updatedParams
                )
                onSaveProfile(updated, false)
                notice = "Đã lưu thay đổi cho ${updated.profileName}"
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

    if (showJsonDialog) {
        AlertDialog(
            onDismissRequest = { showJsonDialog = false },
            title = { Text(if (jsonIsNew) "Dán JSON mẫu lương mới" else "Chỉnh sửa JSON công thức", fontWeight = FontWeight.Bold, fontSize = 15.5.sp) },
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
