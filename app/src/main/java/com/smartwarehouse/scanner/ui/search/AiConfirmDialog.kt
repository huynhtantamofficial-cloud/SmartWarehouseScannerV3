package com.smartwarehouse.scanner.ui.search

import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.Dialog
import com.smartwarehouse.scanner.search.*
import kotlinx.coroutines.*

@Composable
fun AiConfirmDialog(onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var ver by remember { mutableIntStateOf(0) }
    var skipIdx by remember { mutableIntStateOf(0) }
    var note by remember { mutableStateOf("") }
    var exporting by remember { mutableStateOf(false) }

    val all = remember(ver) { MasterCatalog.load(ctx).values.toList() }
    val pending = remember(all) { all.filter { it.status == "CHO_DUYET" } }
    val cnt32 = remember(all) { all.count { it.status == "HANG_32" } }
    val cntDa = remember(all) { all.count { it.status == "DONG_AN" } }
    val cur = pending.getOrNull(if (pending.isEmpty()) 0 else skipIdx % pending.size)

    Dialog(onDismissRequest = onDismiss) {
        Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surface, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    Column {
                        Text("AI Hỏi xác nhận (${pending.size})", fontWeight = FontWeight.Bold, fontSize = 15.5.sp)
                        Text("Hàng 32: $cnt32  •  Đồng An: $cntDa", fontSize = 11.5.sp, color = Color(0xFF2E7D32))
                    }
                    IconButton(onClick = onDismiss, modifier = Modifier.size(30.dp)) { Icon(Icons.Default.Close, "Đóng") }
                }
                if (cur == null) {
                    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFFE8F5E9))) {
                        Text("Đã duyệt hết toàn bộ mã! Khi nào gặp mã lạ, AI sẽ tự đưa vào đây hỏi lại bạn.", Modifier.padding(12.dp), fontSize = 13.sp, color = Color(0xFF1B5E20))
                    }
                } else {
                    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFFFFF8E1))) {
                        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("Mã ${(skipIdx % pending.size) + 1}/${pending.size}", fontSize = 11.sp, color = Color(0xFFE65100), fontWeight = FontWeight.Bold)
                            Text(cur.code, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold, color = Color.Black)
                            if (cur.group.isNotBlank()) Text("Nhóm: ${cur.group}", fontSize = 12.sp, color = Color.DarkGray)
                            if (cur.note.isNotBlank()) Text("Ghi chú cũ: ${cur.note}", fontSize = 12.sp, color = Color.DarkGray)
                            Text("AI hỏi: ${cur.reason.ifBlank { "Mã này thuộc Hàng 32 hay Kho Đồng An?" }}", fontSize = 12.5.sp, color = Color(0xFFBF360C), fontWeight = FontWeight.Medium)
                        }
                    }
                    OutlinedTextField(
                        value = note, onValueChange = { note = it }, singleLine = true,
                        placeholder = { Text("Ghi chú thêm (vd: liệu trắng, sếp báo...)", fontSize = 12.sp) },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Button(onClick = {
                            MasterCatalog.confirm(ctx, cur.code, true, note); note = ""; ver++
                        }, colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF2E7D32)), modifier = Modifier.weight(1f)) {
                            Text("✓ Hàng 32", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                        Button(onClick = {
                            MasterCatalog.confirm(ctx, cur.code, false, note); note = ""; ver++
                        }, colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1565C0)), modifier = Modifier.weight(1f)) {
                            Text("✗ Đồng An", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                    if (pending.size > 1) {
                        TextButton(onClick = { skipIdx++; note = "" }, modifier = Modifier.align(Alignment.End)) {
                            Text("Chưa hỏi sếp, để sau ›", fontSize = 12.sp)
                        }
                    }
                }
                OutlinedButton(
                    enabled = !exporting,
                    onClick = {
                        exporting = true
                        scope.launch {
                            val hdr = listOf("MA_LIEU", "TRANG_THAI", "NHOM", "GHI_CHU", "LY_DO_HOI", "NGAY_CAP_NHAT")
                            fun rows(st: String) = all.filter { it.status == st }.map { listOf(it.code, it.status, it.group, it.note, it.reason, it.updatedAt) }
                            val cache = ExcelCache("DanhMuc_MaHang", listOf(
                                ExcelSheetData("Cho_Duyet", hdr, rows("CHO_DUYET")),
                                ExcelSheetData("Hang_32", hdr, rows("HANG_32")),
                                ExcelSheetData("Kho_Dong_An", hdr, rows("DONG_AN"))
                            ))
                            val res = withContext(Dispatchers.IO) { ExcelCacheExporter.export(ctx, cache) }
                            exporting = false
                            res.onSuccess { Ship32ShareHelper.shareSingleFile(ctx, it) }
                                .onFailure { Toast.makeText(ctx, "Lỗi xuất: ${it.message}", Toast.LENGTH_SHORT).show() }
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.FileDownload, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (exporting) "Đang xuất Excel..." else "Xuất Excel Backup (3 sheet)", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}
