package com.smartwarehouse.scanner.ui.search

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.smartwarehouse.scanner.search.*
import kotlinx.coroutines.*

/**
 * Thẻ cảnh báo & phân loại mã hàng tức thì (Hàng 32 vs Kho Đồng An).
 * Cho phép đảo nhanh 1 chạm nếu mã luân phiên chuyển kho, hoặc lưu nhanh mã mới vào danh mục.
 */
@Composable
fun CatalogStatusBanner(
    rawCode: String,
    modifier: Modifier = Modifier,
    onOpenCatalog: (() -> Unit)? = null
) {
    val ctx = LocalContext.current
    val catVer by MasterCatalog.version.collectAsState()
    val trimmed = rawCode.trim()
    if (trimmed.length < 2) return

    val item = remember(trimmed, catVer) { MasterCatalog.find(ctx, trimmed) }

    when (item?.status) {
        "HANG_32" -> {
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = Color(0xFFE8F5E9),
                border = BorderStroke(1.dp, Color(0xFF4CAF50)),
                modifier = modifier.fillMaxWidth()
            ) {
                Row(
                    Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(Icons.Default.CheckCircle, null, tint = Color(0xFF2E7D32), modifier = Modifier.size(18.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            "✓ HÀNG 32 (VSIP 2)" + if (item.group.isNotBlank()) " • ${item.group}" else "",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFF1B5E20)
                        )
                        if (item.note.isNotBlank()) {
                            Text(item.note, fontSize = 11.sp, color = Color(0xFF2E7D32), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    TextButton(
                        onClick = { MasterCatalog.toggleWarehouse(ctx, item.code) },
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                        modifier = Modifier.height(28.dp)
                    ) {
                        Text("Đổi → ĐA", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Color(0xFFC62828))
                    }
                }
            }
        }
        "DONG_AN" -> {
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = Color(0xFFFFEBEE),
                border = BorderStroke(1.5.dp, Color(0xFFD32F2F)),
                modifier = modifier.fillMaxWidth()
            ) {
                Row(
                    Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(Icons.Default.Warning, null, tint = Color(0xFFC62828), modifier = Modifier.size(20.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            "⚠ CẢNH BÁO: HÀNG KHO ĐỒNG AN!",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = Color(0xFFB71C1C)
                        )
                        val sub = listOfNotNull(item.group.ifBlank { null }, item.note.ifBlank { null }).joinToString(" • ")
                        if (sub.isNotBlank()) {
                            Text(sub, fontSize = 11.sp, color = Color(0xFFC62828), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    TextButton(
                        onClick = { MasterCatalog.toggleWarehouse(ctx, item.code) },
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                        modifier = Modifier.height(28.dp)
                    ) {
                        Text("Đổi → 32", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Color(0xFF1B5E20))
                    }
                }
            }
        }
        "CHO_DUYET" -> {
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = Color(0xFFFFF8E1),
                border = BorderStroke(1.dp, Color(0xFFFFA000)),
                modifier = modifier.fillMaxWidth()
            ) {
                Row(
                    Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text("? Chờ duyệt:", fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = Color(0xFFE65100), modifier = Modifier.weight(1f))
                    AssistChip(
                        onClick = { MasterCatalog.confirm(ctx, item.code, true) },
                        label = { Text("✓ Hàng 32", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Color(0xFF1B5E20)) }
                    )
                    AssistChip(
                        onClick = { MasterCatalog.confirm(ctx, item.code, false) },
                        label = { Text("✗ Đồng An", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Color(0xFFC62828)) }
                    )
                }
            }
        }
        else -> {
            if (trimmed.length >= 4) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = Color(0xFFF1F5F9),
                    border = BorderStroke(0.8.dp, Color(0xFFCBD5E1)),
                    modifier = modifier.fillMaxWidth()
                ) {
                    Row(
                        Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text("Mã mới chưa phân loại:", fontSize = 11.sp, color = Color(0xFF475569), modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        AssistChip(
                            onClick = { MasterCatalog.upsert(ctx, trimmed, "HANG_32") },
                            label = { Text("+ Lưu 32", fontSize = 10.5.sp, fontWeight = FontWeight.Bold, color = Color(0xFF1B5E20)) }
                        )
                        AssistChip(
                            onClick = { MasterCatalog.upsert(ctx, trimmed, "DONG_AN") },
                            label = { Text("+ Lưu ĐA", fontSize = 10.5.sp, fontWeight = FontWeight.Bold, color = Color(0xFFC62828)) }
                        )
                        if (onOpenCatalog != null) {
                            IconButton(onClick = onOpenCatalog, modifier = Modifier.size(26.dp)) {
                                Icon(Icons.Default.ListAlt, "Mở danh mục", tint = Color(0xFF1565C0), modifier = Modifier.size(16.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun AiConfirmDialog(onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val hasPending = remember { MasterCatalog.getPending(ctx).isNotEmpty() }
    CatalogManagerDialog(initialTab = if (hasPending) 0 else 1, onDismiss = onDismiss)
}

@Composable
fun CatalogManagerDialog(initialTab: Int = 1, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val catVer by MasterCatalog.version.collectAsState()
    var tab by remember { mutableIntStateOf(initialTab) } // 0=Chờ duyệt, 1=Hàng 32, 2=Đồng An, 3=Tất cả
    var query by remember { mutableStateOf("") }
    var skipIdx by remember { mutableIntStateOf(0) }
    var pendingNote by remember { mutableStateOf("") }
    var editingItem by remember { mutableStateOf<CatalogItem?>(null) }
    var isAddingNew by remember { mutableStateOf(false) }
    var deletingItem by remember { mutableStateOf<CatalogItem?>(null) }
    var exporting by remember { mutableStateOf(false) }
    var importing by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf<String?>(null) }

    val all = remember(catVer) { MasterCatalog.load(ctx).values.toList() }
    val pending = remember(all) { all.filter { it.status == "CHO_DUYET" } }
    val list32 = remember(all) { all.filter { it.status == "HANG_32" } }
    val listDa = remember(all) { all.filter { it.status == "DONG_AN" } }

    val pickExcel = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            importing = true
            notice = "Đang đọc & cập nhật danh mục từ Excel..."
            scope.launch {
                val res = withContext(Dispatchers.IO) {
                    SimpleXlsxReader.importAndCache(ctx, uri).map { cache ->
                        MasterCatalog.importFromExcelCache(ctx, cache)
                    }
                }
                importing = false
                res.onSuccess { (upd, skip) ->
                    notice = "Đã cập nhật $upd mã vào danh mục (bỏ qua $skip dòng)."
                }.onFailure { e ->
                    notice = "Lỗi nhập Excel: ${e.message}"
                }
            }
        }
    }

    val displayedList = remember(all, tab, query) {
        val base = when (tab) {
            0 -> pending
            1 -> list32
            2 -> listDa
            else -> all
        }
        val toks = query.trim().lowercase().split(Regex("\\s+")).filter { it.isNotBlank() }
        if (toks.isEmpty()) base
        else base.filter { it ->
            val blob = "${it.code} ${it.group} ${it.note} ${it.status}".lowercase()
            toks.all { blob.contains(it) }
        }
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
                // Header
                Row(
                    Modifier.fillMaxWidth().background(Color(0xFF1B5E20)).padding(horizontal = 10.dp, vertical = 6.dp),
                    Arrangement.SpaceBetween,
                    Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Danh Mục Phân Loại 32 / Đồng An", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                        Text("Hàng 32: ${list32.size} • Đồng An: ${listDa.size} • Chờ duyệt: ${pending.size}", color = Color(0xFFC8E6C9), fontSize = 11.sp)
                    }
                    Button(
                        onClick = { isAddingNew = true; editingItem = CatalogItem("", if (tab == 2) "DONG_AN" else "HANG_32") },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF00E676), contentColor = Color.Black),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                        modifier = Modifier.height(30.dp)
                    ) {
                        Icon(Icons.Default.Add, null, Modifier.size(15.dp))
                        Text("Thêm mã", fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                    }
                    IconButton(onClick = onDismiss, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Default.Close, "Đóng", tint = Color.White)
                    }
                }

                Column(Modifier.fillMaxSize().padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    // 4 Tabs
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(
                            selected = tab == 0,
                            onClick = { tab = 0 },
                            label = { Text("Chờ duyệt (${pending.size})", fontSize = 11.5.sp, fontWeight = if (tab == 0) FontWeight.Bold else FontWeight.Normal) }
                        )
                        FilterChip(
                            selected = tab == 1,
                            onClick = { tab = 1 },
                            label = { Text("Hàng 32 (${list32.size})", fontSize = 11.5.sp, fontWeight = if (tab == 1) FontWeight.Bold else FontWeight.Normal) }
                        )
                        FilterChip(
                            selected = tab == 2,
                            onClick = { tab = 2 },
                            label = { Text("Đồng An (${listDa.size})", fontSize = 11.5.sp, fontWeight = if (tab == 2) FontWeight.Bold else FontWeight.Normal) }
                        )
                        FilterChip(
                            selected = tab == 3,
                            onClick = { tab = 3 },
                            label = { Text("Tất cả (${all.size})", fontSize = 11.5.sp, fontWeight = if (tab == 3) FontWeight.Bold else FontWeight.Normal) }
                        )
                    }

                    notice?.let {
                        Text(it, color = Color(0xFF1565C0), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }

                    if (tab == 0) {
                        // Giao diện duyệt nhanh mã chờ
                        val cur = pending.getOrNull(if (pending.isEmpty()) 0 else skipIdx % pending.size)
                        if (cur == null) {
                            Card(colors = CardDefaults.cardColors(containerColor = Color(0xFFE8F5E9)), modifier = Modifier.fillMaxWidth()) {
                                Text(
                                    "Đã duyệt hết mã chờ! Khi nào gặp mã lạ, AI sẽ tự lưu vào đây. Bạn cũng có thể chuyển qua tab Hàng 32 hoặc Đồng An để sửa danh sách có sẵn.",
                                    Modifier.padding(12.dp),
                                    fontSize = 13.sp,
                                    color = Color(0xFF1B5E20)
                                )
                            }
                        } else {
                            Card(colors = CardDefaults.cardColors(containerColor = Color(0xFFFFF8E1)), modifier = Modifier.fillMaxWidth()) {
                                Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text("Mã ${(skipIdx % pending.size) + 1}/${pending.size}", fontSize = 11.sp, color = Color(0xFFE65100), fontWeight = FontWeight.Bold)
                                    Text(cur.code, fontSize = 19.sp, fontWeight = FontWeight.ExtraBold, color = Color.Black)
                                    if (cur.group.isNotBlank()) Text("Nhóm: ${cur.group}", fontSize = 12.sp, color = Color.DarkGray)
                                    if (cur.note.isNotBlank()) Text("Ghi chú cũ: ${cur.note}", fontSize = 12.sp, color = Color.DarkGray)
                                    Text("Lý do: ${cur.reason.ifBlank { "Mã này thuộc Hàng 32 hay Kho Đồng An?" }}", fontSize = 12.5.sp, color = Color(0xFFBF360C), fontWeight = FontWeight.Medium)
                                }
                            }
                            OutlinedTextField(
                                value = pendingNote,
                                onValueChange = { pendingNote = it },
                                singleLine = true,
                                placeholder = { Text("Ghi chú thêm (vd: sếp báo chuyển 32...)", fontSize = 12.sp) },
                                modifier = Modifier.fillMaxWidth()
                            )
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(
                                    onClick = { MasterCatalog.confirm(ctx, cur.code, true, pendingNote); pendingNote = ""; notice = "Đã lưu [${cur.code}] → Hàng 32" },
                                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF2E7D32)),
                                    modifier = Modifier.weight(1f)
                                ) { Text("✓ Hàng 32", fontSize = 12.5.sp, fontWeight = FontWeight.Bold) }
                                Button(
                                    onClick = { MasterCatalog.confirm(ctx, cur.code, false, pendingNote); pendingNote = ""; notice = "Đã lưu [${cur.code}] → Đồng An" },
                                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFC62828)),
                                    modifier = Modifier.weight(1f)
                                ) { Text("⚠ Đồng An", fontSize = 12.5.sp, fontWeight = FontWeight.Bold) }
                            }
                            if (pending.size > 1) {
                                TextButton(onClick = { skipIdx++; pendingNote = "" }, modifier = Modifier.align(Alignment.End)) {
                                    Text("Để sau, xem mã tiếp ›", fontSize = 12.sp)
                                }
                            }
                        }
                        Spacer(Modifier.weight(1f))
                    } else {
                        // Danh sách có thể tìm kiếm, đảo kho 1 chạm, sửa và xóa
                        OutlinedTextField(
                            value = query,
                            onValueChange = { query = it },
                            singleLine = true,
                            placeholder = { Text("Tìm đầu/giữa/cuối mã, nhóm hoặc ghi chú...", fontSize = 12.5.sp) },
                            leadingIcon = { Icon(Icons.Default.Search, null, Modifier.size(18.dp)) },
                            trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Icons.Default.Clear, "Xóa") } },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Text(
                            "Hiển thị ${displayedList.size} mã • Chạm nút \"Đổi →\" để chuyển kho nhanh khi luân phiên",
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (displayedList.isEmpty()) {
                            Box(Modifier.weight(1f).fillMaxWidth(), Alignment.Center) {
                                Text("Không có mã nào trong mục này.", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
                            }
                        } else {
                            LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp), contentPadding = PaddingValues(bottom = 8.dp)) {
                                items(displayedList, key = { it.code }) { item ->
                                    val is32 = item.status == "HANG_32"
                                    val isDa = item.status == "DONG_AN"
                                    val badgeBg = when {
                                        is32 -> Color(0xFFE8F5E9)
                                        isDa -> Color(0xFFFFEBEE)
                                        else -> Color(0xFFFFF8E1)
                                    }
                                    val badgeFg = when {
                                        is32 -> Color(0xFF1B5E20)
                                        isDa -> Color(0xFFC62828)
                                        else -> Color(0xFFE65100)
                                    }
                                    Card(
                                        shape = RoundedCornerShape(8.dp),
                                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Row(
                                            Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                    Text(item.code, fontWeight = FontWeight.Bold, fontSize = 13.5.sp)
                                                    Surface(shape = RoundedCornerShape(4.dp), color = badgeBg) {
                                                        Text(
                                                            when {
                                                                is32 -> "Hàng 32"
                                                                isDa -> "Đồng An"
                                                                else -> "Chờ duyệt"
                                                            },
                                                            color = badgeFg,
                                                            fontSize = 10.sp,
                                                            fontWeight = FontWeight.Bold,
                                                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                                        )
                                                    }
                                                }
                                                val sub = listOfNotNull(
                                                    item.group.ifBlank { null },
                                                    item.note.ifBlank { null },
                                                    item.updatedAt.ifBlank { null }
                                                ).joinToString(" • ")
                                                if (sub.isNotBlank()) {
                                                    Text(sub, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                }
                                            }
                                            OutlinedButton(
                                                onClick = {
                                                    val next = MasterCatalog.toggleWarehouse(ctx, item.code)
                                                    notice = "Đã chuyển [${item.code}] → ${if (next == "HANG_32") "Hàng 32" else "Đồng An"}"
                                                },
                                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                                modifier = Modifier.height(30.dp)
                                            ) {
                                                Text(
                                                    if (is32) "Đổi → ĐA" else "Đổi → 32",
                                                    fontSize = 11.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    color = if (is32) Color(0xFFC62828) else Color(0xFF1B5E20)
                                                )
                                            }
                                            IconButton(
                                                onClick = { isAddingNew = false; editingItem = item },
                                                modifier = Modifier.size(30.dp)
                                            ) { Icon(Icons.Default.Edit, "Sửa", modifier = Modifier.size(17.dp)) }
                                            IconButton(
                                                onClick = { deletingItem = item },
                                                modifier = Modifier.size(30.dp)
                                            ) { Icon(Icons.Default.DeleteOutline, "Xóa", tint = Color(0xFFEF5350), modifier = Modifier.size(17.dp)) }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Hàng nút Nhập / Xuất Excel danh mục
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            enabled = !importing && !exporting,
                            onClick = { pickExcel.launch(arrayOf("*/*")) },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.UploadFile, null, Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(if (importing) "Đang nhập..." else "Nhập Excel", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                        OutlinedButton(
                            enabled = !exporting && !importing,
                            onClick = {
                                exporting = true
                                scope.launch {
                                    val hdr = listOf("MA_LIEU", "TRANG_THAI", "NHOM", "GHI_CHU", "LY_DO_HOI", "NGAY_CAP_NHAT")
                                    fun rows(st: String) = all.filter { it.status == st }.map { listOf(it.code, it.status, it.group, it.note, it.reason, it.updatedAt) }
                                    val cache = ExcelCache("DanhMuc_MaHang_32_DongAn", listOf(
                                        ExcelSheetData("Hang_32", hdr, rows("HANG_32")),
                                        ExcelSheetData("Kho_Dong_An", hdr, rows("DONG_AN")),
                                        ExcelSheetData("Cho_Duyet", hdr, rows("CHO_DUYET"))
                                    ))
                                    val res = withContext(Dispatchers.IO) { ExcelCacheExporter.export(ctx, cache) }
                                    exporting = false
                                    res.onSuccess { Ship32ShareHelper.shareSingleFile(ctx, it) }
                                        .onFailure { Toast.makeText(ctx, "Lỗi xuất: ${it.message}", Toast.LENGTH_SHORT).show() }
                                }
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.FileDownload, null, Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(if (exporting) "Đang xuất..." else "Xuất Excel", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }

    editingItem?.let { target ->
        var codeTxt by remember(target) { mutableStateOf(target.code) }
        var statusVal by remember(target) { mutableStateOf(if (target.status == "DONG_AN") "DONG_AN" else "HANG_32") }
        var groupTxt by remember(target) { mutableStateOf(target.group) }
        var noteTxt by remember(target) { mutableStateOf(target.note) }
        AlertDialog(
            onDismissRequest = { editingItem = null },
            title = { Text(if (isAddingNew) "Thêm mã vào danh mục" else "Sửa phân loại mã hàng", fontSize = 16.sp, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = codeTxt,
                        onValueChange = { codeTxt = it },
                        label = { Text("Mã hàng *") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = statusVal == "HANG_32",
                            onClick = { statusVal = "HANG_32" },
                            label = { Text("✓ Hàng 32 (VSIP 2)", fontSize = 12.sp, fontWeight = FontWeight.Bold) },
                            modifier = Modifier.weight(1f)
                        )
                        FilterChip(
                            selected = statusVal == "DONG_AN",
                            onClick = { statusVal = "DONG_AN" },
                            label = { Text("⚠ Kho Đồng An", fontSize = 12.sp, fontWeight = FontWeight.Bold) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                    OutlinedTextField(
                        value = groupTxt,
                        onValueChange = { groupTxt = it },
                        label = { Text("Nhóm / Dòng hàng (tùy chọn)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = noteTxt,
                        onValueChange = { noteTxt = it },
                        label = { Text("Ghi chú (vd: Luân phiên T12)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    enabled = codeTxt.trim().isNotEmpty(),
                    onClick = {
                        MasterCatalog.upsert(
                            ctx = ctx,
                            rawCode = codeTxt,
                            status = statusVal,
                            group = groupTxt,
                            note = noteTxt,
                            oldCodeToReplace = if (isAddingNew) null else target.code
                        )
                        notice = "Đã lưu [${MasterCatalog.cleanKey(codeTxt)}] → ${if (statusVal == "HANG_32") "Hàng 32" else "Đồng An"}"
                        editingItem = null
                    }
                ) { Text("Lưu") }
            },
            dismissButton = { TextButton(onClick = { editingItem = null }) { Text("Hủy") } }
        )
    }

    deletingItem?.let { target ->
        AlertDialog(
            onDismissRequest = { deletingItem = null },
            title = { Text("Xóa mã khỏi danh mục?") },
            text = { Text("Xóa [${target.code}] khỏi danh sách phân loại 32 / Đồng An?") },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    onClick = {
                        MasterCatalog.delete(ctx, target.code)
                        notice = "Đã xóa [${target.code}]"
                        deletingItem = null
                    }
                ) { Text("Xóa") }
            },
            dismissButton = { TextButton(onClick = { deletingItem = null }) { Text("Hủy") } }
        )
    }
}
