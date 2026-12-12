package com.smartwarehouse.scanner.ui.search

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import com.smartwarehouse.scanner.search.AppBackupHelper
import kotlinx.coroutines.*

@Composable
fun AppBackupDialog(onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var lightSize by remember { mutableStateOf("...") }
    var fullSize by remember { mutableStateOf("...") }
    var busyMsg by remember { mutableStateOf<String?>(null) }
    var statusMsg by remember { mutableStateOf<String?>(null) }
    var isError by remember { mutableStateOf(false) }
    var pendingRestoreUri by remember { mutableStateOf<Uri?>(null) }
    var restoredCount by remember { mutableStateOf<Int?>(null) }

    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) {
            val l = AppBackupHelper.estimateSizeBytes(ctx, false)
            val f = AppBackupHelper.estimateSizeBytes(ctx, true)
            withContext(Dispatchers.Main) {
                lightSize = AppBackupHelper.formatSize(l)
                fullSize = AppBackupHelper.formatSize(f)
            }
        }
    }

    val pickZip = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) pendingRestoreUri = uri
    }

    fun runBackup(full: Boolean) {
        busyMsg = if (full) "Đang nén gói đầy đủ..." else "Đang nén gói nhẹ..."
        statusMsg = null; isError = false
        scope.launch(Dispatchers.IO) {
            val res = AppBackupHelper.createAndSaveBackup(ctx, full)
            withContext(Dispatchers.Main) {
                busyMsg = null
                res.onSuccess { r ->
                    statusMsg = "Đã lưu: ${r.fileName} (${AppBackupHelper.formatSize(r.sizeBytes)}, ${r.fileCount} tệp) vào Download/SmartWarehouseBackup"
                    AppBackupHelper.shareBackup(ctx, r.uri, r.fileName)
                }.onFailure { e ->
                    isError = true
                    statusMsg = "Lỗi sao lưu: ${e.message}"
                }
            }
        }
    }

    AlertDialog(
        onDismissRequest = { if (busyMsg == null) onDismiss() },
        title = { Text("Sao lưu & Khôi phục (.zip)", fontSize = 16.sp, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("File lưu vào Download/SmartWarehouseBackup và tự mở menu gửi lên Google Drive hoặc Zalo.", fontSize = 11.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (busyMsg != null) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(vertical = 8.dp)) {
                        CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.5.dp)
                        Text(busyMsg!!, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                    }
                } else {
                    Button(
                        onClick = { runBackup(false) },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF2E7D32), contentColor = Color.White),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.Backup, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
                        Text("Sao lưu gói nhẹ (~$lightSize)", fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
                    }
                    Text("Gồm toàn bộ chữ, lịch sử tìm kiếm & Thư viện Thông tin liệu (kèm ảnh thùng). Không kèm ảnh Gửi liệu 32.", fontSize = 10.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)

                    OutlinedButton(onClick = { runBackup(true) }, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Default.Archive, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
                        Text("Sao lưu đầy đủ (~$fullSize)", fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
                    }
                    Text("Gồm gói nhẹ + toàn bộ ảnh gốc Gửi liệu 32 (dùng khi đổi máy).", fontSize = 10.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)

                    HorizontalDivider(Modifier.padding(vertical = 4.dp))

                    OutlinedButton(
                        onClick = { pickZip.launch(arrayOf("application/zip", "application/octet-stream", "*/*")) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.Restore, null, Modifier.size(18.dp), tint = Color(0xFFE65100)); Spacer(Modifier.width(6.dp))
                        Text("Chọn file .zip để khôi phục", fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = Color(0xFFE65100))
                    }
                }
                statusMsg?.let {
                    Text(it, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, color = if (isError) MaterialTheme.colorScheme.error else Color(0xFF1565C0))
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss, enabled = busyMsg == null) { Text("Đóng") } }
    )

    pendingRestoreUri?.let { uri ->
        AlertDialog(
            onDismissRequest = { pendingRestoreUri = null },
            title = { Text("Xác nhận khôi phục?", fontWeight = FontWeight.Bold, color = Color(0xFFE65100)) },
            text = { Text("Dữ liệu hiện tại sẽ được thay thế bằng dữ liệu trong file ZIP đã chọn. App sẽ tự kiểm tra file trước khi ghi đè.") },
            confirmButton = {
                Button(
                    onClick = {
                        pendingRestoreUri = null
                        busyMsg = "Đang kiểm tra & giải nén..."
                        statusMsg = null; isError = false
                        scope.launch(Dispatchers.IO) {
                            val res = AppBackupHelper.restoreFromUri(ctx, uri)
                            withContext(Dispatchers.Main) {
                                busyMsg = null
                                res.onSuccess { n -> restoredCount = n }
                                    .onFailure { e -> isError = true; statusMsg = "Không thể khôi phục: ${e.message}" }
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFE65100), contentColor = Color.White)
                ) { Text("Khôi phục") }
            },
            dismissButton = { TextButton(onClick = { pendingRestoreUri = null }) { Text("Hủy") } }
        )
    }

    restoredCount?.let { n ->
        AlertDialog(
            onDismissRequest = {},
            title = { Text("Khôi phục thành công!", fontWeight = FontWeight.Bold, color = Color(0xFF2E7D32)) },
            text = { Text("Đã phục hồi $n tệp dữ liệu. Bấm nút bên dưới để khởi động lại app và nạp dữ liệu mới.") },
            confirmButton = {
                Button(onClick = { AppBackupHelper.restartApp(ctx) }) { Text("Khởi động lại ngay") }
            }
        )
    }
}
