package com.smartwarehouse.scanner.ui.search

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.smartwarehouse.scanner.search.*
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
            .filter { it.isFile && !(dir == "files" && ((it.name.startsWith("SmartWarehouse_FULL_") && it.name.endsWith(".zip")) || it.parentFile?.name == "offline_movies")) }
            .sumOf { it.length() }
    }
}

@Composable
fun FullAppBackupContent(modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var sizeText by remember { mutableStateOf("...") }
    var pendingPhotos by remember { mutableIntStateOf(0) }
    var syncedPhotos by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }
    var isErr by remember { mutableStateOf(false) }
    var pendingUri by remember { mutableStateOf<Uri?>(null) }
    var restoredCount by remember { mutableStateOf<Int?>(null) }
    val syncState by TelegramSyncManager.state.collectAsState()

    fun refreshStats() {
        scope.launch {
            val (sz, pend, sync) = withContext(Dispatchers.IO) {
                Triple(
                    formatBackupSize(estimateAppBackupBytes(ctx)),
                    MaterialInfoStore.totalPendingPhotos(ctx),
                    MaterialInfoStore.totalSyncedPhotos(ctx)
                )
            }
            sizeText = sz
            pendingPhotos = pend
            syncedPhotos = sync
        }
    }

    LaunchedEffect(Unit, syncState.version) { refreshStats() }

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

    Column(modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            "1 bản Backup duy nhất gồm toàn bộ: Kho, Tìm liệu, Gửi 32, TT Liệu nhiều ảnh (đã nén nhẹ), Bảng tính lương JSON & Chấm công, Bot Token & Chat ID Telegram.",
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Card(shape = RoundedCornerShape(10.dp), colors = CardDefaults.cardColors(containerColor = Color(0xFFE8F5E9)), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Dung lượng gói Backup: ~$sizeText", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Color(0xFF1B5E20))
                Text("Ảnh gốc lưu trên Telegram: $syncedPhotos tấm • Chờ đẩy: $pendingPhotos tấm", fontSize = 11.5.sp, color = Color(0xFF2E7D32))
                if (pendingPhotos > 0) {
                    Spacer(Modifier.height(2.dp))
                    OutlinedButton(
                        onClick = { TelegramSyncManager.triggerSync(ctx, force = true) },
                        enabled = !syncState.isSyncing && !busy,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        modifier = Modifier.fillMaxWidth().height(34.dp)
                    ) {
                        Icon(Icons.Default.CloudUpload, null, Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            if (syncState.isSyncing) (syncState.status ?: "Đang đẩy ảnh gốc...")
                            else "Đẩy $pendingPhotos ảnh gốc lên Telegram để nén nhẹ backup",
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }

        if (busy || syncState.isSyncing) LinearProgressIndicator(Modifier.fillMaxWidth())

        status?.let {
            Text(it, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = if (isErr) Color(0xFFC62828) else Color(0xFF2E7D32))
        }

        Button(
            enabled = !busy && !syncState.isSyncing,
            onClick = {
                busy = true; isErr = false; status = "Đang đóng gói & gửi thẳng lên Telegram..."
                scope.launch {
                    val res = withContext(Dispatchers.IO) { FullAppBackup.exportAndUploadToTelegram(ctx) }
                    busy = false
                    res.onSuccess { f ->
                        status = "Đã gửi backup (${formatBackupSize(f.length())}) lên nhóm Telegram ✓"
                    }.onFailure { e ->
                        isErr = true
                        status = "Lỗi gửi Telegram: ${e.message}"
                    }
                }
            },
            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0288D1)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(Icons.Default.Send, null, Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("Sao lưu & Gửi lên Telegram", fontSize = 13.sp, fontWeight = FontWeight.Bold)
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
            Text("Sao lưu & Gửi (Zalo / Drive)", fontSize = 13.sp, fontWeight = FontWeight.Bold)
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

        HorizontalDivider(Modifier.padding(vertical = 2.dp))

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
            text = { Text("Toàn bộ dữ liệu, công thức lương và cài đặt trên máy này sẽ được thay bằng bản sao lưu bạn chọn.") },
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
            text = { Text("Đã nạp lại $n tệp cùng cấu hình Telegram. Khởi động lại app để áp dụng ngay.") },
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
