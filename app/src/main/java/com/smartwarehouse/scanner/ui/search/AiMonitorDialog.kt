package com.smartwarehouse.scanner.ui.search

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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

@Composable
fun AiMonitorDialog(onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    var issues by remember { mutableStateOf(AppAiMonitor.getIssues(ctx)) }
    var note by remember { mutableStateOf("") }
    val pallets = remember { Ship32Store.loadAll(ctx) }
    val draftCnt = pallets.count { it.status == PalletStatus.DRAFT }
    val missingCnt = pallets.sumOf { p -> p.items.count { it.code.isBlank() || it.qty.isBlank() } }

    Dialog(onDismissRequest = onDismiss) {
        Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surface, modifier = Modifier.fillMaxWidth().fillMaxHeight(0.82f)) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    Text("Trợ lý AI & Nhật ký lỗi", fontWeight = FontWeight.Bold, fontSize = 15.5.sp)
                    IconButton(onClick = onDismiss, modifier = Modifier.size(30.dp)) { Icon(Icons.Default.Close, "Đóng") }
                }
                Card(colors = CardDefaults.cardColors(containerColor = Color(0xFFE8F5E9))) {
                    Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("Nhắc tiến độ Gửi 32:", fontWeight = FontWeight.Bold, fontSize = 12.5.sp, color = Color(0xFF1B5E20))
                        Text(
                            if (draftCnt == 0 && missingCnt == 0) "Sạch sẽ! Không có pallet treo hay tem thiếu mã/SL."
                            else "• Pallet đang soạn chưa chốt: $draftCnt\n• Tem còn thiếu Mã hàng hoặc SL: $missingCnt",
                            fontSize = 12.sp, color = Color(0xFF2E7D32)
                        )
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = note, onValueChange = { note = it }, singleLine = true,
                        placeholder = { Text("Ghi chú lỗi / chỗ bất tiện...", fontSize = 12.sp) },
                        modifier = Modifier.weight(1f)
                    )
                    Button(onClick = {
                        if (note.isNotBlank()) {
                            AppAiMonitor.addNote(ctx, note); note = ""
                            issues = AppAiMonitor.getIssues(ctx)
                        }
                    }, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 14.dp)) { Text("Lưu", fontSize = 12.sp) }
                }
                if (issues.isEmpty()) {
                    Box(Modifier.weight(1f).fillMaxWidth(), Alignment.Center) {
                        Text("Chưa ghi nhận lỗi hoặc điểm chậm nào.", fontSize = 12.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                } else {
                    LazyColumn(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(issues) { it ->
                            val bg = when (it.type) { "CRASH" -> Color(0xFFFFEBEE); "CHAM" -> Color(0xFFFFF8E1); else -> Color(0xFFE3F2FD) }
                            val tag = when (it.type) { "CRASH" -> Color(0xFFC62828); "CHAM" -> Color(0xFFE65100); else -> Color(0xFF1565C0) }
                            Card(colors = CardDefaults.cardColors(containerColor = bg)) {
                                Column(Modifier.fillMaxWidth().padding(8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text("[${it.type}] ${it.time} • ${it.screen}", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = tag)
                                    Text(it.title, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = Color.Black)
                                    if (it.detail.isNotBlank()) Text(it.detail.lines().take(3).joinToString("\n"), fontSize = 10.5.sp, color = Color.DarkGray)
                                }
                            }
                        }
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { AppAiMonitor.clearAll(ctx); issues = emptyList() }, enabled = issues.isNotEmpty(), modifier = Modifier.weight(0.9f)) {
                        Text("Đã fix", fontSize = 12.sp)
                    }
                    Button(onClick = {
                        val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        cm.setPrimaryClip(ClipData.newPlainText("ai_fix", AppAiMonitor.buildFixPrompt(ctx)))
                        Toast.makeText(ctx, "Đã copy log lỗi — dán qua chat để fix!", Toast.LENGTH_SHORT).show()
                    }, enabled = issues.isNotEmpty(), colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1565C0)), modifier = Modifier.weight(1.4f)) {
                        Icon(Icons.Default.ContentCopy, null, Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Copy đi fix", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}
