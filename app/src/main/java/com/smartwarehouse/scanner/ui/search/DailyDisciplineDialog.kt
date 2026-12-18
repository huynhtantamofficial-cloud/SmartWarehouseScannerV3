package com.smartwarehouse.scanner.ui.search

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.smartwarehouse.scanner.search.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DailyDisciplineDialog(onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val storeVer by DailyDisciplineStore.version.collectAsState()
    var plan by remember(storeVer) { mutableStateOf(DailyDisciplineStore.getOrCreateToday(ctx)) }

    var showCustomShift by remember { mutableStateOf(false) }
    var showAddTask by remember { mutableStateOf(false) }
    var editingTask by remember { mutableStateOf<DisciplineTask?>(null) }
    var showSummary by remember { mutableStateOf(false) }
    var showSleepInfo by remember { mutableStateOf(false) }
    var undoState by remember { mutableStateOf<Pair<DisciplineTask, Int>?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(undoState) {
        if (undoState != null) {
            delay(3500)
            undoState = null
        }
    }

    fun updatePlan(next: DisciplineDayPlan) {
        plan = next
        DailyDisciplineStore.upsertPlan(ctx, next)
    }

    fun deleteTaskImmediately(task: DisciplineTask) {
        val idx = plan.tasks.indexOfFirst { it.id == task.id }
        if (idx < 0) return
        val nextTasks = plan.tasks.filterNot { it.id == task.id }
        val nextDeleted = (plan.deletedTitles + "${task.timeLabel} ${task.title}").takeLast(30)
        updatePlan(plan.copy(tasks = nextTasks, deletedTitles = nextDeleted))
        undoState = task to idx
    }

    fun toggleSignTask(task: DisciplineTask) {
        val nowLbl = ship32Fmt(System.currentTimeMillis(), "HH:mm")
        val nextTasks = plan.tasks.map {
            if (it.id == task.id) {
                val nextDone = !it.isDone
                it.copy(
                    isDone = nextDone,
                    signedAtLabel = if (nextDone) nowLbl else ""
                )
            } else it
        }
        updatePlan(plan.copy(tasks = nextTasks))
    }

    val doneCount = plan.tasks.count { it.isDone }
    val totalCount = plan.tasks.size
    val pct = if (totalCount == 0) 0 else (doneCount * 100) / totalCount

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
            Box(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
                Column(Modifier.fillMaxSize()) {
                    // Header
                    Row(
                        Modifier.fillMaxWidth().background(Color(0xFF004D40)).padding(horizontal = 10.dp, vertical = 7.dp),
                        Arrangement.SpaceBetween,
                        Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("Kỷ Luật & Lịch Trình Khoa Học", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("${plan.dayKey} • ${plan.shiftName}", color = Color(0xFFB2DFDB), fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        IconButton(onClick = { showSleepInfo = true }, modifier = Modifier.size(32.dp)) {
                            Icon(Icons.Default.Info, "Giải thích chu kỳ ngủ", tint = Color(0xFFFFD54F))
                        }
                        Spacer(Modifier.width(2.dp))
                        Button(
                            onClick = { showSummary = true },
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFFD54F), contentColor = Color.Black),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                            modifier = Modifier.height(32.dp)
                        ) {
                            Icon(Icons.Default.EmojiEvents, null, Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Tổng kết", fontSize = 11.5.sp, fontWeight = FontWeight.ExtraBold)
                        }
                        Spacer(Modifier.width(4.dp))
                        IconButton(onClick = onDismiss, modifier = Modifier.size(32.dp)) {
                            Icon(Icons.Default.Close, "Đóng", tint = Color.White)
                        }
                    }

                    Column(Modifier.fillMaxSize().padding(horizontal = 10.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        // Dải chọn Ca làm nhanh + Tự nhập giờ
                        Row(
                            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            FilledTonalButton(
                                onClick = { showCustomShift = true },
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                                modifier = Modifier.height(32.dp)
                            ) {
                                Icon(Icons.Default.Schedule, null, Modifier.size(15.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Tự nhập giờ", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                            DailyDisciplineStore.presetNames().forEach { preset ->
                                FilterChip(
                                    selected = plan.shiftName == preset,
                                    onClick = {
                                        val fresh = DailyDisciplineStore.generatePresetPlan(preset)
                                        updatePlan(fresh.copy(reflection = plan.reflection))
                                        notice = "Đã sinh lịch khoa học cho: $preset"
                                    },
                                    label = { Text(preset, fontSize = 11.sp, fontWeight = FontWeight.SemiBold) }
                                )
                            }
                        }

                        // Thẻ tiến độ kỷ luật hôm nay
                        Card(
                            shape = RoundedCornerShape(10.dp),
                            colors = CardDefaults.cardColors(containerColor = Color(0xFFE0F2F1)),
                            border = BorderStroke(1.dp, Color(0xFF00897B)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                                    Text("Tiến độ: $doneCount/$totalCount việc ($pct%)", fontWeight = FontWeight.ExtraBold, fontSize = 13.5.sp, color = Color(0xFF004D40))
                                    FilledTonalButton(
                                        onClick = { showAddTask = true },
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                                        modifier = Modifier.height(30.dp)
                                    ) {
                                        Icon(Icons.Default.Add, null, Modifier.size(15.dp))
                                        Spacer(Modifier.width(3.dp))
                                        Text("Thêm việc", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                    }
                                }
                                LinearProgressIndicator(
                                    progress = { if (totalCount == 0) 0f else doneCount.toFloat() / totalCount.toFloat() },
                                    color = Color(0xFF00695C),
                                    trackColor = Color(0xFFB2DFDB),
                                    modifier = Modifier.fillMaxWidth().height(7.dp)
                                )
                                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                                    Text("Vuốt trái/phải để xóa • Chạm để sửa", fontSize = 10.5.sp, color = Color(0xFF00695C), modifier = Modifier.weight(1f))
                                    Text(
                                        "💡 Chu kỳ ngủ 5×90p là gì?",
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = Color(0xFF1565C0),
                                        modifier = Modifier.clickable { showSleepInfo = true }.padding(vertical = 2.dp)
                                    )
                                }
                            }
                        }

                        notice?.let { Text(it, color = Color(0xFF1565C0), fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold) }

                        // Danh sách Checklist (Vuốt trái/phải xóa ngay không hỏi xác nhận)
                        LazyColumn(
                            Modifier.fillMaxSize(),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                            contentPadding = PaddingValues(bottom = 64.dp)
                        ) {
                            items(plan.tasks, key = { it.id }) { task ->
                                val dismissState = rememberSwipeToDismissBoxState(
                                    confirmValueChange = { valTarget ->
                                        if (valTarget == SwipeToDismissBoxValue.StartToEnd || valTarget == SwipeToDismissBoxValue.EndToStart) {
                                            deleteTaskImmediately(task)
                                            true
                                        } else false
                                    }
                                )
                                SwipeToDismissBox(
                                    state = dismissState,
                                    backgroundContent = {
                                        Box(
                                            Modifier.fillMaxSize().background(Color(0xFFD32F2F), RoundedCornerShape(10.dp)).padding(horizontal = 16.dp),
                                            contentAlignment = Alignment.CenterEnd
                                        ) {
                                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                Icon(Icons.Default.Delete, null, tint = Color.White)
                                                Text("Xóa ngay", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                            }
                                        }
                                    },
                                    content = {
                                        val catColor = Color(task.category.colorHex)
                                        Card(
                                            shape = RoundedCornerShape(10.dp),
                                            colors = CardDefaults.cardColors(
                                                containerColor = if (task.isDone) Color(0xFFE8F5E9) else MaterialTheme.colorScheme.surfaceVariant
                                            ),
                                            border = BorderStroke(0.8.dp, if (task.isDone) Color(0xFF66BB6A) else catColor.copy(alpha = 0.35f)),
                                            modifier = Modifier.fillMaxWidth().clickable { editingTask = task }
                                        ) {
                                            Row(
                                                Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 7.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                                            ) {
                                                Checkbox(
                                                    checked = task.isDone,
                                                    onCheckedChange = { toggleSignTask(task) }
                                                )
                                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                        Surface(shape = RoundedCornerShape(4.dp), color = catColor.copy(alpha = 0.16f)) {
                                                            Text(
                                                                task.timeLabel,
                                                                color = catColor,
                                                                fontSize = 10.5.sp,
                                                                fontWeight = FontWeight.ExtraBold,
                                                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                                            )
                                                        }
                                                        Text(task.category.label, fontSize = 10.sp, color = catColor, fontWeight = FontWeight.SemiBold)
                                                        if (task.isDone && task.signedAtLabel.isNotBlank()) {
                                                            Text("✓ Ký ${task.signedAtLabel}", fontSize = 10.sp, color = Color(0xFF2E7D32), fontWeight = FontWeight.Bold)
                                                        }
                                                    }
                                                    Text(
                                                        task.title,
                                                        fontSize = 13.sp,
                                                        fontWeight = FontWeight.SemiBold,
                                                        textDecoration = if (task.isDone) TextDecoration.LineThrough else TextDecoration.None,
                                                        color = if (task.isDone) Color.Gray else MaterialTheme.colorScheme.onSurface
                                                    )
                                                    if (task.actualNote.isNotBlank()) {
                                                        Text("Thực tế: ${task.actualNote}", fontSize = 11.sp, color = Color(0xFF1565C0), fontWeight = FontWeight.Medium)
                                                    }
                                                }
                                                IconButton(onClick = { editingTask = task }, modifier = Modifier.size(28.dp)) {
                                                    Icon(Icons.Default.Edit, "Sửa", modifier = Modifier.size(16.dp))
                                                }
                                                IconButton(onClick = { deleteTaskImmediately(task) }, modifier = Modifier.size(28.dp)) {
                                                    Icon(Icons.Default.DeleteOutline, "Xóa ngay", tint = Color(0xFFE53935), modifier = Modifier.size(18.dp))
                                                }
                                            }
                                        }
                                    }
                                )
                            }
                        }
                    }
                }

                // Thanh Hoàn tác 3.5 giây ở đáy (không hỏi xác nhận khi xóa)
                undoState?.let { (removedTask, oldIdx) ->
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = Color(0xFF263238),
                        shadowElevation = 6.dp,
                        modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(12.dp)
                    ) {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                            Arrangement.SpaceBetween,
                            Alignment.CenterVertically
                        ) {
                            Text("Đã xóa: ${removedTask.title}", color = Color.White, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            TextButton(onClick = {
                                val list = plan.tasks.toMutableList()
                                list.add(oldIdx.coerceIn(0, list.size), removedTask)
                                updatePlan(plan.copy(tasks = list))
                                undoState = null
                            }) {
                                Text("HOÀN TÁC", color = Color(0xFF00E676), fontWeight = FontWeight.ExtraBold, fontSize = 12.sp)
                            }
                        }
                    }
                }
            }
        }
    }

    // Hộp thoại Tự nhập giờ vào/ra ca bất kỳ
    if (showCustomShift) {
        var sHour by remember { mutableStateOf("08") }
        var sMin by remember { mutableStateOf("00") }
        var eHour by remember { mutableStateOf("17") }
        var eMin by remember { mutableStateOf("00") }
        AlertDialog(
            onDismissRequest = { showCustomShift = false },
            title = { Text("Tự nhập giờ làm hôm nay", fontSize = 16.sp, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("App sẽ tự tính giờ dậy, giờ ngủ bù khoa học (6.5–7.5h), giờ dọn phòng và giờ giải trí cho bạn.", fontSize = 12.sp)
                    Text("Giờ vào làm (24h):", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = sHour, onValueChange = { if (it.length <= 2) sHour = it.filter(Char::isDigit) }, label = { Text("Giờ (0-23)") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f))
                        OutlinedTextField(value = sMin, onValueChange = { if (it.length <= 2) sMin = it.filter(Char::isDigit) }, label = { Text("Phút (0-59)") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f))
                    }
                    Text("Giờ tan làm (24h):", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = eHour, onValueChange = { if (it.length <= 2) eHour = it.filter(Char::isDigit) }, label = { Text("Giờ (0-23)") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f))
                        OutlinedTextField(value = eMin, onValueChange = { if (it.length <= 2) eMin = it.filter(Char::isDigit) }, label = { Text("Phút (0-59)") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f))
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    val sh = (sHour.toIntOrNull() ?: 8).coerceIn(0, 23)
                    val sm = (sMin.toIntOrNull() ?: 0).coerceIn(0, 59)
                    val eh = (eHour.toIntOrNull() ?: 17).coerceIn(0, 23)
                    val em = (eMin.toIntOrNull() ?: 0).coerceIn(0, 59)
                    val fresh = DailyDisciplineStore.generateCustomShiftPlan(sh, sm, eh, em)
                    updatePlan(fresh.copy(reflection = plan.reflection))
                    notice = "Đã sinh lịch tự động cho ca ${fresh.shiftName}"
                    showCustomShift = false
                }) { Text("Sinh lịch ngay") }
            },
            dismissButton = { TextButton(onClick = { showCustomShift = false }) { Text("Hủy") } }
        )
    }

    // Hộp thoại Thêm việc phát sinh
    if (showAddTask) {
        var tTime by remember { mutableStateOf(ship32Fmt(System.currentTimeMillis(), "HH:mm")) }
        var tTitle by remember { mutableStateOf("") }
        var tCat by remember { mutableStateOf(DisciplineCategory.HEALTH) }
        AlertDialog(
            onDismissRequest = { showAddTask = false },
            title = { Text("Thêm việc hôm nay", fontSize = 16.sp, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = tTime, onValueChange = { tTime = it }, label = { Text("Khung giờ (VD: 19:00)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = tTitle, onValueChange = { tTitle = it }, label = { Text("Nội dung công việc") }, maxLines = 2, modifier = Modifier.fillMaxWidth())
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        DisciplineCategory.values().forEach { c ->
                            FilterChip(selected = tCat == c, onClick = { tCat = c }, label = { Text(c.label, fontSize = 11.sp) })
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = tTitle.trim().isNotEmpty(),
                    onClick = {
                        val added = DisciplineTask(timeLabel = tTime.trim().ifBlank { "--:--" }, title = tTitle.trim(), category = tCat, isModified = true)
                        updatePlan(plan.copy(tasks = plan.tasks + added))
                        showAddTask = false
                    }
                ) { Text("Thêm") }
            },
            dismissButton = { TextButton(onClick = { showAddTask = false }) { Text("Hủy") } }
        )
    }

    // Hộp thoại Sửa việc & Ký ghi chú thực tế
    editingTask?.let { target ->
        var tTime by remember(target) { mutableStateOf(target.timeLabel) }
        var tTitle by remember(target) { mutableStateOf(target.title) }
        var tNote by remember(target) { mutableStateOf(target.actualNote) }
        var tCat by remember(target) { mutableStateOf(target.category) }
        var markDone by remember(target) { mutableStateOf(target.isDone) }
        AlertDialog(
            onDismissRequest = { editingTask = null },
            title = { Text("Sửa việc & Ký thực tế", fontSize = 16.sp, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = tTime, onValueChange = { tTime = it }, label = { Text("Khung giờ") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = tTitle, onValueChange = { tTitle = it }, label = { Text("Nội dung công việc") }, maxLines = 2, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = tNote, onValueChange = { tNote = it }, label = { Text("Ghi chú thực tế khi làm (VD: Đổi sang ăn phở 35k...)") }, maxLines = 3, modifier = Modifier.fillMaxWidth())
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        DisciplineCategory.values().forEach { c ->
                            FilterChip(selected = tCat == c, onClick = { tCat = c }, label = { Text(c.label, fontSize = 11.sp) })
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = markDone, onCheckedChange = { markDone = it })
                        Text("Đánh dấu đã hoàn thành & Ký giờ hiện tại", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = tTitle.trim().isNotEmpty(),
                    onClick = {
                        val nowLbl = ship32Fmt(System.currentTimeMillis(), "HH:mm")
                        val nextTasks = plan.tasks.map {
                            if (it.id == target.id) {
                                it.copy(
                                    timeLabel = tTime.trim(),
                                    title = tTitle.trim(),
                                    actualNote = tNote.trim(),
                                    category = tCat,
                                    isDone = markDone,
                                    signedAtLabel = if (markDone) (it.signedAtLabel.ifBlank { nowLbl }) else "",
                                    isModified = true
                                )
                            } else it
                        }
                        updatePlan(plan.copy(tasks = nextTasks))
                        editingTask = null
                    }
                ) { Text("Lưu thay đổi") }
            },
            dismissButton = { TextButton(onClick = { editingTask = null }) { Text("Hủy") } }
        )
    }

    // Bảng Vinh Danh, Đánh Giá Sức Khỏe & Xuất Báo Cáo gửi Gemini
    if (showSummary) {
        val rep = remember(plan, showSummary) { DailyDisciplineStore.evaluateDay(ctx, plan) }
        var refl by remember(plan) { mutableStateOf(plan.reflection) }
        var exportMsg by remember { mutableStateOf<String?>(null) }

        AlertDialog(
            onDismissRequest = {
                if (refl != plan.reflection) updatePlan(plan.copy(reflection = refl.trim()))
                showSummary = false
            },
            title = {
                Column {
                    Text("Bảng Vinh Danh & Sức Khỏe", fontSize = 16.sp, fontWeight = FontWeight.ExtraBold, color = Color(0xFF004D40))
                    Text("${plan.dateLabel} • ${rep.rankTitle}", fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = Color(0xFFE65100))
                }
            },
            text = {
                Column(
                    Modifier.fillMaxWidth().heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFFE0F2F1)), modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text("Hoàn thành: ${rep.completedCount}/${rep.totalCount} việc (${rep.percent}%)", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                            Text("Thu/Chi Nhật ký hôm nay: ${DailyDiaryStore.formatSignedMoneyVnd(rep.todayNetMoney)}", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = if (rep.todayNetMoney >= 0L) Color(0xFF2E7D32) else Color(0xFFC62828))
                            Text("Thích nghi: ${rep.modifiedCount} việc sửa • ${rep.deletedCount} việc xóa", fontSize = 11.5.sp, color = Color.DarkGray)
                        }
                    }

                    if (rep.praises.isNotEmpty()) {
                        Card(colors = CardDefaults.cardColors(containerColor = Color(0xFFE8F5E9)), modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text("👏 Lời khen khoa học cho cơ thể:", fontWeight = FontWeight.Bold, fontSize = 12.5.sp, color = Color(0xFF1B5E20))
                                rep.praises.forEach { Text("• $it", fontSize = 11.5.sp, color = Color(0xFF2E7D32)) }
                            }
                        }
                    }

                    if (rep.warnings.isNotEmpty()) {
                        Card(colors = CardDefaults.cardColors(containerColor = Color(0xFFFFEBEE)), modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text("⚠️ Cảnh báo cần lưu ý:", fontWeight = FontWeight.Bold, fontSize = 12.5.sp, color = Color(0xFFB71C1C))
                                rep.warnings.forEach { Text("• $it", fontSize = 11.5.sp, color = Color(0xFFC62828)) }
                            }
                        }
                    }

                    OutlinedTextField(
                        value = refl,
                        onValueChange = { refl = it },
                        label = { Text("Ghi chú cuối ngày (gửi kèm báo cáo)", fontSize = 11.5.sp) },
                        maxLines = 3,
                        modifier = Modifier.fillMaxWidth()
                    )

                    exportMsg?.let { Text(it, fontSize = 11.5.sp, color = Color(0xFF1565C0), fontWeight = FontWeight.Bold) }

                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Button(
                            onClick = {
                                val updated = plan.copy(reflection = refl.trim())
                                updatePlan(updated)
                                val txt = DailyDisciplineStore.buildDailyReportText(ctx, updated)
                                (ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager)
                                    .setPrimaryClip(ClipData.newPlainText("BaoCaoKyLuat", txt))
                                exportMsg = "Đã copy báo cáo! Bạn có thể dán thẳng cho Gemini phân tích."
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF00695C)),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Copy gửi AI", fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                        }
                        OutlinedButton(
                            onClick = {
                                val updated = plan.copy(reflection = refl.trim())
                                updatePlan(updated)
                                DailyDisciplineStore.exportReportFile(ctx, updated)
                                    .onSuccess { p -> exportMsg = "Đã lưu file: $p" }
                                    .onFailure { e -> exportMsg = "Lỗi xuất file: ${e.message}" }
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Xuất file .txt", fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (refl != plan.reflection) updatePlan(plan.copy(reflection = refl.trim()))
                    showSummary = false
                }) { Text("Đóng") }
            }
        )
    }

    // Hộp thoại Giải thích khoa học Giấc ngủ & 5 Chu kỳ (7.5 - 8 tiếng)
    if (showSleepInfo) {
        AlertDialog(
            onDismissRequest = { showSleepInfo = false },
            title = {
                Text("💡 Ngủ 5 chu kỳ (7.5 – 8 tiếng) là gì?", fontSize = 16.sp, fontWeight = FontWeight.ExtraBold, color = Color(0xFF1565C0))
            },
            text = {
                Column(
                    Modifier.fillMaxWidth().heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        "Giấc ngủ con người không phẳng lì mà lặp lại theo từng chu kỳ, mỗi chu kỳ kéo dài khoảng 90 phút (1.5 tiếng):",
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFFE3F2FD)), modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("1 chu kỳ 90 phút gồm 4 bước:", fontWeight = FontWeight.Bold, fontSize = 12.sp, color = Color(0xFF0D47A1))
                            Text("• Ngủ nông: Cơ thể thả lỏng, dễ tỉnh.", fontSize = 11.5.sp)
                            Text("• Ngủ sâu: Phục hồi cơ bắp, xương khớp & tăng đề kháng.", fontSize = 11.5.sp)
                            Text("• Ngủ mơ (REM): Não dọn sạch độc tố, củng cố trí nhớ & giảm stress.", fontSize = 11.5.sp)
                            Text("• Chuyển giao: Gần tỉnh nhất — đây là lúc dậy khỏe nhất!", fontSize = 11.5.sp)
                        }
                    }
                    Text("⏱️ Công thức tính giờ ngủ đẹp:", fontWeight = FontWeight.Bold, fontSize = 12.5.sp, color = Color(0xFF004D40))
                    Text("• 5 chu kỳ = 5 × 90 phút = 7.5 tiếng ngủ thật. Cộng thêm 15–30 phút nằm lim dim vào giấc = tổng khoảng 8 tiếng trên giường (chuẩn vàng cho người trưởng thành).", fontSize = 12.sp)
                    Text("• 4 chu kỳ = 6 tiếng (mức tối thiểu khi bận tăng ca 12h).", fontSize = 12.sp)
                    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFFFFF3E0)), modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("⚡ Tại sao ngủ 8 tiếng vẫn mệt, còn ngủ đúng chu kỳ lại khỏe?", fontWeight = FontWeight.Bold, fontSize = 12.sp, color = Color(0xFFE65100))
                            Text("Nếu báo thức reo ngay giữa lúc bạn đang ở giai đoạn Ngủ sâu, não bị giật mình đột ngột gây đau đầu, uể oải cả ngày. Dậy đúng cuối chu kỳ (sau 6h hoặc 7.5h) sẽ tỉnh táo ngay.", fontSize = 11.5.sp)
                        }
                    }
                    Text("🌙 Lưu ý riêng khi đi Ca đêm:", fontWeight = FontWeight.Bold, fontSize = 12.5.sp, color = Color(0xFF4A148C))
                    Text("Ánh sáng mặt trời làm não ngừng tiết hormone ngủ (Melatonin). Tan ca đêm về nên tắm ấm, ăn nhẹ, kéo rèm kín tối và ngủ ngay để đạt đủ 4–5 chu kỳ bù sức.", fontSize = 12.sp)
                }
            },
            confirmButton = {
                Button(onClick = { showSleepInfo = false }) { Text("Đã hiểu ✓") }
            }
        )
    }
}
