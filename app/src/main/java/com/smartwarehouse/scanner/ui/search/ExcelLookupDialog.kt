package com.smartwarehouse.scanner.ui.search

import android.content.*
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.*
import com.smartwarehouse.scanner.search.*
import kotlinx.coroutines.*

@Composable
fun ExcelLookupDialog(onAddCode: (code: String, note: String) -> Unit, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var cache by remember { mutableStateOf<ExcelCache?>(null) }
    var sheetIdx by remember { mutableIntStateOf(0) }
    var query by remember { mutableStateOf("") }
    var status by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(true) }

    LaunchedEffect(Unit) {
        cache = withContext(Dispatchers.IO) { SimpleXlsxReader.loadCache(ctx) }
        loading = false
    }
    val pickXlsx = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            loading = true; status = "Đang đọc file Excel..."
            scope.launch {
                val res = withContext(Dispatchers.IO) { SimpleXlsxReader.importAndCache(ctx, uri) }
                res.onSuccess { cache = it; sheetIdx = 0; status = "Đã nạp: ${it.fileName}" }
                    .onFailure { status = "Lỗi đọc file: ${it.message}" }
                loading = false
            }
        }
    }

    val curSheet = cache?.sheets?.getOrNull(sheetIdx)
    val filtered = remember(curSheet, query) {
        val rows = curSheet?.rows ?: return@remember emptyList()
        val toks = query.trim().lowercase().split(Regex("\\s+")).filter { it.isNotBlank() }
        if (toks.isEmpty()) rows.take(200)
        else rows.filter { r -> val blob = r.joinToString(" ").lowercase(); toks.all { blob.contains(it) } }
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
                Row(Modifier.fillMaxWidth().background(Color(0xFF1B5E20)).padding(horizontal = 10.dp, vertical = 6.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Tra Cứu Excel", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                        cache?.let { Text("${it.fileName} (${curSheet?.rows?.size ?: 0} dòng)", color = Color(0xFFC8E6C9), fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    }
                    cache?.let { c ->
                        IconButton(onClick = {
                            loading = true; status = "Đang xuất lại file Excel..."
                            scope.launch {
                                val res = withContext(Dispatchers.IO) { ExcelCacheExporter.export(ctx, c) }
                                loading = false
                                res.onSuccess { f -> Ship32ShareHelper.shareSingleFile(ctx, f).onSuccess { status = "Đã xuất: ${f.name}" }.onFailure { status = "Lỗi gửi: ${it.message}" } }
                                    .onFailure { status = "Lỗi xuất: ${it.message}" }
                            }
                        }, modifier = Modifier.size(32.dp)) { Icon(Icons.Default.FileDownload, "Xuất file", tint = Color(0xFF69F0AE)) }
                    }
                    Button(onClick = { pickXlsx.launch(arrayOf("*/*")) }, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp), modifier = Modifier.height(32.dp)) {
                        Icon(Icons.Default.UploadFile, null, Modifier.size(16.dp)); Spacer(Modifier.width(4.dp))
                        Text(if (cache == null) "Chọn file" else "Đổi file", fontSize = 11.sp)
                    }
                    IconButton(onClick = onDismiss, modifier = Modifier.size(32.dp)) { Icon(Icons.Default.Close, "Đóng", tint = Color.White) }
                }
                Column(Modifier.fillMaxSize().padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    status?.let { Text(it, color = Color(0xFF1565C0), fontSize = 12.sp, fontWeight = FontWeight.SemiBold) }
                    if (loading) {
                        Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }
                    } else if (cache == null) {
                        Box(Modifier.fillMaxSize(), Alignment.Center) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text("Chưa nạp file Excel nào.\nChọn file .xlsx trong Download/DingTalk để lưu vào app.", fontSize = 13.sp)
                                Button(onClick = { pickXlsx.launch(arrayOf("*/*")) }) { Text("Chọn file Excel (.xlsx)") }
                            }
                        }
                    } else {
                        OutlinedTextField(
                            value = query, onValueChange = { query = it }, singleLine = true,
                            placeholder = { Text("Gõ vài số/chữ bất kỳ để tìm nhanh...", fontSize = 13.sp) },
                            leadingIcon = { Icon(Icons.Default.Search, null) },
                            trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Icons.Default.Clear, "Xóa") } },
                            modifier = Modifier.fillMaxWidth()
                        )
                        if ((cache?.sheets?.size ?: 0) > 1) {
                            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                cache!!.sheets.forEachIndexed { i, s -> FilterChip(selected = sheetIdx == i, onClick = { sheetIdx = i }, label = { Text("${s.name} (${s.rows.size})", fontSize = 11.sp) }) }
                            }
                        }
                        Text("Hiển thị ${filtered.size} kết quả" + if (query.isBlank() && (curSheet?.rows?.size ?: 0) > 200) " (gõ để lọc hết)" else "", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(6.dp), contentPadding = PaddingValues(bottom = 16.dp)) {
                            itemsIndexed(filtered) { _, row ->
                                val pairs = row.mapIndexedNotNull { c, v -> if (v.isBlank()) null else (curSheet?.headers?.getOrNull(c).orEmpty().ifBlank { "Cột ${c + 1}" } to v) }
                                val firstVal = pairs.firstOrNull()?.second.orEmpty()
                                val restText = pairs.drop(1).joinToString(" • ") { "${it.first}: ${it.second}" }
                                Card(shape = RoundedCornerShape(8.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant), modifier = Modifier.fillMaxWidth().clickable {
                                    (ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("Row", pairs.joinToString(" | ") { it.second }))
                                    status = "Đã copy: $firstVal"
                                }) {
                                    Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                                            Text(firstVal, fontWeight = FontWeight.Bold, fontSize = 14.sp, color = Color(0xFF1B5E20), modifier = Modifier.weight(1f))
                                            OutlinedButton(onClick = { onAddCode(firstVal, restText); status = "Đã thêm $firstVal vào list tìm!" }, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp), modifier = Modifier.height(28.dp)) { Text("+ List", fontSize = 11.sp) }
                                        }
                                        pairs.drop(1).forEach { (h, v) -> Text("$h: $v", fontSize = 12.sp) }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
