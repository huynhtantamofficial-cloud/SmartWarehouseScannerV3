package com.smartwarehouse.scanner.ui.search

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.smartwarehouse.scanner.search.FullAppBackup
import com.smartwarehouse.scanner.search.Ship32ShareHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private fun formatBackupSize(b: Long): String = when {
    b >= 1024L * 1024L -> String.format(Locale.getDefault(), "%.1f MB", b / (1024.0 * 1024.0))
    b >= 1024L -> "${b / 1024L} KB"
    else -> "$b B"
}

private fun estimateAppBackupBytes(ctx: Context): Long {
    val dataDir = File(ctx.applicationInfo.dataDir)
    return listOf("files", "shared_prefs", "databases").sumOf { dir ->
        val root = File(dataDir, dir)
        if (!root.exists()) 0L else root.walkTopDown()
            .filter { it.isFile && !(dir == "files" && it.name.startsWith("SmartWarehouse_FULL_") && it.name.endsWith(".zip")) }
            .sumOf { it.length() }
    }
}

@Composable
fun FullAppBackupContent(modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var sizeText by remember { mutableStateOf("...") }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }
    var isErr by remember { mutableStateOf(false) }
    var pendingUri by remember { mutableStateOf<Uri?>(null) }
    var restoredCount by remember { mutableStateOf<Int?>(null) }

    LaunchedEffect(Unit) {
        sizeText = formatBackupSize(withContext(Dispatchers.IO) { estimateAppBackupBytes(ctx) })
    }

    val savePicker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        busy = true; isErr = false; status = "Đang nén & lưu toàn bộ app..."
        scope.launch {
            val res = withContext(Dispatchers.IO) {
                FullAppBackup.exportFullZip(ctx).mapCatching { f ->
                    ctx.contentResolver.openOutputStream(uri)?.use { out ->
                        FileInputStream(f).use { it.copyTo(out) }
                    } ?: error("Không ghi được file đích")
                    formatBackupSize(f.length())
                }
            }
            busy = false
            res.onSuccess { sz -> status = "Đã lưu file backup ($sz) thành công!" }
                .onFailure { e -> isErr = true; status = "Lỗi lưu: ${e.message}" }
        }
    }

    val restorePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) pendingUri = uri
    }

    Column(modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            "1 file .zip duy nhất gồm: ảnh gốc, Gửi Liệu 32, Thư viện liệu, Excel tra cứu, danh mục AI Hỏi, Bot Token & Chat ID Telegram.",
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text("Dung lượng ước tính: ~$sizeText", fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)

        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())

        status?.let {
            Text(it, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = if (isErr) Color(0xFFC62828) else Color(0xFF2E7D32))
        }

        Button(
            enabled = !busy,
            onClick = {
                busy = true; isErr = false; status = "Đang nén toàn bộ app..."
                scope.launch {
                    val res = withContext(Dispatchers.IO) { FullAppBackup.exportFullZip(ctx) }
                    busy = false
                    res.onSuccess { f ->
                        status = "Đã tạo: ${f.name} (${formatBackupSize(f.length())})"
                        Ship32ShareHelper.shareSingleFile(ctx, f).onFailure { e ->
                            isErr = true; status = "Đã nén nhưng lỗi gửi: ${e.message}"
                        }
                    }.onFailure { e -> isErr = true; status = "Lỗi nén: ${e.message}" }
                }
            },
            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF2E7D32)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(Icons.Default.Share, null, Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("Sao lưu & Gửi (Zalo/Drive)", fontSize = 13.sp, fontWeight = FontWeight.Bold)
        }

        OutlinedButton(
            enabled = !busy,
            onClick = {
                val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.getDefault()).format(Date())
                savePicker.launch("SmartWarehouse_FULL_${stamp}.zip")
            },
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(Icons.Default.Save, null, Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("Lưu file .zip vào máy", fontSize = 13.sp, fontWeight = FontWeight.Bold)
        }

        Spacer(Modifier.height(2.dp))

        OutlinedButton(
            enabled = !busy,
            onClick = { restorePicker.launch(arrayOf("*/*")) },
            colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFFC62828)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(Icons.Default.Restore, null, Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("Khôi phục từ file .zip", fontSize = 13.sp, fontWeight = FontWeight.Bold)
        }
    }

    pendingUri?.let { uri ->
        AlertDialog(
            onDismissRequest = { pendingUri = null },
            title = { Text("Ghi đè dữ liệu hiện tại?", fontWeight = FontWeight.Bold) },
            text = { Text("Toàn bộ dữ liệu và cài đặt trên máy này sẽ được thay bằng bản sao lưu bạn chọn.") },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFC62828)),
                    onClick = {
                        pendingUri = null; busy = true; isErr = false; status = "Đang khôi phục..."
                        scope.launch {
                            val res = withContext(Dispatchers.IO) { FullAppBackup.importFullZip(ctx, uri) }
                            busy = false
                            res.onSuccess { n -> restoredCount = n }
                                .onFailure { e -> isErr = true; status = "Lỗi khôi phục: ${e.message}" }
                        }
                    }
                ) { Text("Khôi phục") }
            },
            dismissButton = { TextButton(onClick = { pendingUri = null }) { Text("Hủy") } }
        )
    }

    restoredCount?.let { n ->
        AlertDialog(
            onDismissRequest = {},
            title = { Text("Khôi phục thành công!", fontWeight = FontWeight.Bold, color = Color(0xFF2E7D32)) },
            text = { Text("Đã nạp lại $n tệp. Khởi động lại app để áp dụng toàn bộ dữ liệu và cấu hình Telegram.") },
            confirmButton = {
                Button(onClick = { FullAppBackup.restartApp(ctx) }) { Text("Khởi động lại ngay") }
            }
        )
    }
}

@Composable
fun AppBackupDialog(onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Sao lưu & Khôi phục toàn app", fontSize = 16.sp, fontWeight = FontWeight.Bold) },
        text = { FullAppBackupContent(Modifier.fillMaxWidth()) },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Đóng") } }
    )
}
