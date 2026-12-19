package com.smartwarehouse.scanner.ui.search

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.smartwarehouse.scanner.search.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Vuốt trái/phải xóa siêu nhanh kiểu Gmail:
 * - Kéo trực tiếp 1:1 theo ngón tay, không bị khựng đợi animation như SwipeToDismissBox.
 * - Vượt ngưỡng 76.dp thả tay (hoặc kéo mạnh quá 155.dp) là xóa NGAY LẬP TỨC -> gạt liên tiếp 5-10 dòng trong 2 giây cực mượt.
 */
@Composable
private fun FastSwipeDeleteRow(
    itemKey: String,
    onDeleteInstant: () -> Unit,
    content: @Composable () -> Unit
) {
    val density = LocalDensity.current
    val releaseThresholdPx = remember(density) { with(density) { 74.dp.toPx() } }
    val instantThresholdPx = remember(density) { with(density) { 155.dp.toPx() } }
    val scope = rememberCoroutineScope()
    val offsetX = remember(itemKey) { Animatable(0f) }
    var dismissed by remember(itemKey) { mutableStateOf(false) }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
    ) {
        // Nền đỏ thùng rác hiện ra ngay khi ngón tay kéo
        if (abs(offsetX.value) > 6f) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(Color(0xFFE53935))
                    .padding(horizontal = 18.dp),
                contentAlignment = if (offsetX.value > 0f) Alignment.CenterStart else Alignment.CenterEnd
            ) {
                Icon(Icons.Default.DeleteOutline, contentDescription = "Xóa", tint = Color.White, modifier = Modifier.size(22.dp))
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .offset { IntOffset(offsetX.value.roundToInt(), 0) }
                .pointerInput(itemKey) {
                    detectHorizontalDragGestures(
                        onDragEnd = {
                            if (!dismissed) {
                                if (abs(offsetX.value) >= releaseThresholdPx) {
                                    dismissed = true
                                    onDeleteInstant()
                                } else {
                                    scope.launch { offsetX.animateTo(0f, tween(120)) }
                                }
                            }
                        },
                        onDragCancel = {
                            if (!dismissed) {
                                scope.launch { offsetX.animateTo(0f, tween(120)) }
                            }
                        },
                        onHorizontalDrag = { change, dragAmount ->
                            if (dismissed) return@detectHorizontalDragGestures
                            change.consume()
                            val next = offsetX.value + dragAmount
                            scope.launch { offsetX.snapTo(next) }
                            // Kéo dứt khoát quá 155dp -> xóa ngay lập tức không cần đợi nhấc tay
                            if (abs(next) >= instantThresholdPx) {
                                dismissed = true
                                onDeleteInstant()
                            }
                        }
                    )
                }
        ) {
            content()
        }
    }
}

@Composable
fun CleanTaskPlannerDialog(onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val storeVer by CleanTaskPlannerStore.version.collectAsState()
    val todayIso = remember { CleanTaskPlannerLogic.dateIsoFromMs(System.currentTimeMillis()) }
    var selectedDateIso by remember { mutableStateOf(todayIso) }

    var plannerState by remember(storeVer, selectedDateIso) {
        mutableStateOf(CleanTaskPlannerStore.getOrInitDay(ctx, selectedDateIso).first)
    }
    val currentDay = remember(plannerState, selectedDateIso) {
        plannerState.days[selectedDateIso] ?: CleanTaskDay(dateIso = selectedDateIso)
    }
    val (dateTitle, dateTag) = remember(selectedDateIso, todayIso) {
        CleanTaskPlannerLogic.formatDisplayDate(selectedDateIso, todayIso)
    }

    // Input bar sạch (giống Google Tasks)
    var inputTime by remember { mutableStateOf("") }
    var inputTitle by remember { mutableStateOf("") }
    var showTimeInput by remember { mutableStateOf(false) }

    // Stack hoàn tác cho phép gạt xóa liên tục nhiều dòng mà vẫn lấy lại từng dòng được
    var undoStack by remember { mutableStateOf<List<Pair<CleanTaskItem, Int>>>(emptyList()) }
    var showCompletedSection by remember { mutableStateOf(true) }
    var editingItem by remember { mutableStateOf<CleanTaskItem?>(null) }
    var showCopyDialog by remember { mutableStateOf(false) }
    var showOptionsDialog by remember { mutableStateOf(false) }
    var snackMsg by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(undoStack.size) {
        if (undoStack.isNotEmpty()) {
            delay(5000)
            undoStack = emptyList()
        }
    }
    LaunchedEffect(snackMsg) {
        if (snackMsg != null) {
            delay(2500)
            snackMsg = null
        }
    }

    fun commit(next: CleanPlannerState) {
        plannerState = next
        CleanTaskPlannerStore.save(ctx, next)
    }

    fun addQuickItem() {
        val clean = inputTitle.trim()
        if (clean.isEmpty()) return
        commit(CleanTaskPlannerLogic.addTask(plannerState, selectedDateIso, inputTime, clean))
        inputTitle = ""
        inputTime = ""
    }

    fun deleteFast(taskId: String) {
        val (next, removed) = CleanTaskPlannerLogic.deleteTask(plannerState, selectedDateIso, taskId)
        commit(next)
        if (removed != null) {
            undoStack = (undoStack + removed).takeLast(15)
        }
    }

    val activeTasks = remember(currentDay.tasks) { currentDay.tasks.filter { !it.isDone } }
    val doneTasks = remember(currentDay.tasks) { currentDay.tasks.filter { it.isDone } }
    val suggestions = remember(inputTitle, plannerState.recentTitles) {
        CleanTaskPlannerLogic.suggestTitles(inputTitle, plannerState.recentTitles, limit = 5)
    }

    val accentBlue = Color(0xFF1A73E8)

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding()) {
                // 1. Thanh tiêu đề tối giản
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                    Arrangement.SpaceBetween,
                    Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Kế hoạch", fontWeight = FontWeight.Bold, fontSize = 19.sp, color = MaterialTheme.colorScheme.onSurface)
                        Text(
                            if (currentDay.tasks.isEmpty()) "Chưa có việc • Thêm bên dưới"
                            else "Xong ${doneTasks.size}/${currentDay.tasks.size} việc" +
                                if (plannerState.autoCopyToNextDay) " • Tự lặp ngày mới" else "",
                            fontSize = 11.5.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(onClick = { showCopyDialog = true }, modifier = Modifier.size(36.dp)) {
                        Icon(Icons.Default.History, "Copy ngày cũ", tint = accentBlue)
                    }
                    IconButton(onClick = { showOptionsDialog = true }, modifier = Modifier.size(36.dp)) {
                        Icon(Icons.Default.Settings, "Tùy chọn", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    IconButton(onClick = onDismiss, modifier = Modifier.size(36.dp)) {
                        Icon(Icons.Default.Close, "Đóng")
                    }
                }

                // 2. Thanh chuyển ngày gọn (Hôm qua ◀ Hôm nay ▶ Ngày mai / Thứ 2)
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp)
                ) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp),
                        Arrangement.SpaceBetween,
                        Alignment.CenterVertically
                    ) {
                        TextButton(
                            onClick = {
                                undoStack = emptyList()
                                selectedDateIso = CleanTaskPlannerLogic.shiftDateIso(selectedDateIso, -1)
                            },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp)
                        ) {
                            Text("‹ Trước", fontWeight = FontWeight.Bold, fontSize = 13.sp, color = accentBlue)
                        }
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.clickable {
                                undoStack = emptyList()
                                selectedDateIso = todayIso
                            }
                        ) {
                            Text(dateTitle, fontWeight = FontWeight.Bold, fontSize = 13.5.sp)
                            Text(
                                if (dateTag.isNotEmpty()) dateTag else "Chạm để về Hôm nay",
                                fontSize = 10.5.sp,
                                color = if (dateTag == "Hôm nay") accentBlue else MaterialTheme.colorScheme.onSurfaceVariant,
                                fontWeight = if (dateTag == "Hôm nay") FontWeight.Bold else FontWeight.Normal
                            )
                        }
                        TextButton(
                            onClick = {
                                undoStack = emptyList()
                                selectedDateIso = CleanTaskPlannerLogic.shiftDateIso(selectedDateIso, 1)
                            },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp)
                        ) {
                            Text("Sau ›", fontWeight = FontWeight.Bold, fontSize = 13.sp, color = accentBlue)
                        }
                    }
                }

                // Dòng thông báo siêu nhẹ nếu ngày này vừa được tự chép từ ngày cũ
                if (currentDay.autoCopiedFrom.isNotBlank() && currentDay.tasks.isNotEmpty()) {
                    val (srcLabel, _) = remember(currentDay.autoCopiedFrom) {
                        CleanTaskPlannerLogic.formatDisplayDate(currentDay.autoCopiedFrom, todayIso)
                    }
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp),
                        Arrangement.SpaceBetween,
                        Alignment.CenterVertically
                    ) {
                        Text(
                            "Tự chép từ $srcLabel • Chạm để sửa, vuốt để xóa",
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                snackMsg?.let { m ->
                    Text(
                        m,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = accentBlue,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 2.dp)
                    )
                }

                // 3. Danh sách công việc sạch sẽ (trống hoàn toàn lúc ban đầu)
                Box(Modifier.fillMaxWidth().weight(1f)) {
                    if (currentDay.tasks.isEmpty()) {
                        Column(
                            Modifier.fillMaxSize().padding(28.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Icon(
                                Icons.Default.CheckCircle,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.outlineVariant,
                                modifier = Modifier.size(48.dp)
                            )
                            Spacer(Modifier.height(10.dp))
                            Text("Chưa có công việc nào", fontWeight = FontWeight.SemiBold, fontSize = 15.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Spacer(Modifier.height(4.dp))
                            Text(
                                "Gõ công việc ở ô phía dưới (kèm giờ nếu muốn).\nQua ngày mới hệ thống tự chép sang để bạn chỉ việc nhìn lại và sửa.",
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f)
                            )
                            if (plannerState.days.values.any { it.dateIso != selectedDateIso && it.tasks.isNotEmpty() }) {
                                Spacer(Modifier.height(14.dp))
                                OutlinedButton(onClick = { showCopyDialog = true }) {
                                    Text("Copy lịch từ ngày cũ", fontSize = 12.5.sp)
                                }
                            }
                        }
                    } else {
                        LazyColumn(
                            Modifier.fillMaxSize().padding(horizontal = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                            contentPadding = PaddingValues(top = 8.dp, bottom = 60.dp)
                        ) {
                            items(activeTasks, key = { it.id }) { task ->
                                FastSwipeDeleteRow(
                                    itemKey = task.id,
                                    onDeleteInstant = { deleteFast(task.id) }
                                ) {
                                    CleanTaskRowContent(
                                        task = task,
                                        accentColor = accentBlue,
                                        onToggle = { commit(CleanTaskPlannerLogic.toggleTaskDone(plannerState, selectedDateIso, task.id)) },
                                        onEdit = { editingItem = task },
                                        onDeleteTap = { deleteFast(task.id) }
                                    )
                                }
                            }

                            if (doneTasks.isNotEmpty()) {
                                item(key = "completed_header") {
                                    Row(
                                        Modifier
                                            .fillMaxWidth()
                                            .clickable { showCompletedSection = !showCompletedSection }
                                            .padding(horizontal = 6.dp, vertical = 10.dp),
                                        Arrangement.SpaceBetween,
                                        Alignment.CenterVertically
                                    ) {
                                        Text(
                                            "Đã hoàn thành (${doneTasks.size})",
                                            fontSize = 12.5.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        Icon(
                                            if (showCompletedSection) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }

                                if (showCompletedSection) {
                                    items(doneTasks, key = { it.id }) { task ->
                                        FastSwipeDeleteRow(
                                            itemKey = task.id,
                                            onDeleteInstant = { deleteFast(task.id) }
                                        ) {
                                            CleanTaskRowContent(
                                                task = task,
                                                accentColor = accentBlue,
                                                onToggle = { commit(CleanTaskPlannerLogic.toggleTaskDone(plannerState, selectedDateIso, task.id)) },
                                                onEdit = { editingItem = task },
                                                onDeleteTap = { deleteFast(task.id) }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Thanh Hoàn tác gọn ở góc đáy (không cản trở thao tác vuốt tiếp các dòng trên)
                    if (undoStack.isNotEmpty()) {
                        Surface(
                            shape = RoundedCornerShape(24.dp),
                            color = Color(0xFF202124),
                            shadowElevation = 4.dp,
                            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 8.dp, start = 16.dp, end = 16.dp)
                        ) {
                            Row(
                                Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Text(
                                    if (undoStack.size == 1) "Đã xóa 1 việc" else "Đã xóa ${undoStack.size} việc",
                                    color = Color.White,
                                    fontSize = 12.sp
                                )
                                Text(
                                    "HOÀN TÁC",
                                    color = Color(0xFF8AB4F8),
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 12.sp,
                                    modifier = Modifier.clickable {
                                        val last = undoStack.lastOrNull() ?: return@clickable
                                        commit(CleanTaskPlannerLogic.restoreTask(plannerState, selectedDateIso, last.first, last.second))
                                        undoStack = undoStack.dropLast(1)
                                    }
                                )
                            }
                        }
                    }
                }

                // 4. Ô thêm công việc tối giản cố định ở đáy (giống Google Tasks)
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                Column(
                    Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surface)
                        .padding(start = 10.dp, end = 10.dp, top = 8.dp, bottom = 48.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    // Gợi ý nhanh 1 dòng siêu gọn chỉ hiện khi đang gõ chữ khớp việc cũ
                    if (suggestions.isNotEmpty()) {
                        Row(
                            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            suggestions.forEach { sg ->
                                AssistChip(
                                    onClick = { inputTitle = sg },
                                    label = { Text(sg, fontSize = 11.5.sp, maxLines = 1) }
                                )
                            }
                        }
                    }

                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        // Nút bật/tắt ô nhập giờ (hoặc hiện ô giờ gọn 72dp)
                        if (showTimeInput || inputTime.isNotEmpty()) {
                            OutlinedTextField(
                                value = inputTime,
                                onValueChange = { if (it.length <= 5) inputTime = it },
                                placeholder = { Text("05:30", fontSize = 12.sp) },
                                textStyle = LocalTextStyle.current.copy(fontSize = 13.sp),
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.width(92.dp)
                            )
                        } else {
                            FilledTonalIconButton(
                                onClick = { showTimeInput = true },
                                modifier = Modifier.size(44.dp)
                            ) {
                                Icon(Icons.Default.Schedule, "Thêm giờ", tint = accentBlue, modifier = Modifier.size(20.dp))
                            }
                        }

                        OutlinedTextField(
                            value = inputTitle,
                            onValueChange = { inputTitle = it },
                            placeholder = { Text("Thêm công việc...", fontSize = 13.5.sp) },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                            keyboardActions = KeyboardActions(onDone = { addQuickItem() }),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f)
                        )

                        FilledIconButton(
                            enabled = inputTitle.trim().isNotEmpty(),
                            onClick = { addQuickItem() },
                            colors = IconButtonDefaults.filledIconButtonColors(containerColor = accentBlue, contentColor = Color.White),
                            modifier = Modifier.size(44.dp)
                        ) {
                            Icon(Icons.Default.Add, "Thêm")
                        }
                    }
                }
            }
        }
    }

    // ---- Dialog: Chạm dòng để sửa nhanh (Giờ, Tên việc, Ghi chú) ----
    editingItem?.let { target ->
        var eTime by remember(target) { mutableStateOf(target.timeText) }
        var eTitle by remember(target) { mutableStateOf(target.title) }
        var eNote by remember(target) { mutableStateOf(target.note) }
        AlertDialog(
            onDismissRequest = { editingItem = null },
            title = { Text("Sửa công việc", fontSize = 16.sp, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = eTime,
                        onValueChange = { if (it.length <= 12) eTime = it },
                        label = { Text("Giờ (VD: 05:30, bỏ trống nếu không cần)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = eTitle,
                        onValueChange = { eTitle = it },
                        label = { Text("Tên công việc") },
                        maxLines = 2,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = eNote,
                        onValueChange = { eNote = it },
                        label = { Text("Ghi chú thêm (tùy chọn)") },
                        maxLines = 3,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    enabled = eTitle.trim().isNotEmpty(),
                    onClick = {
                        commit(CleanTaskPlannerLogic.updateTask(plannerState, selectedDateIso, target.copy(timeText = eTime, title = eTitle, note = eNote)))
                        editingItem = null
                    }
                ) { Text("Lưu") }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = {
                        deleteFast(target.id)
                        editingItem = null
                    }) { Text("Xóa", color = Color(0xFFD32F2F)) }
                    TextButton(onClick = { editingItem = null }) { Text("Hủy") }
                }
            }
        )
    }

    // ---- Dialog: Copy lịch từ ngày cũ sang ngày đang chọn ----
    if (showCopyDialog) {
        val otherDays = remember(plannerState, selectedDateIso) {
            plannerState.days.values
                .filter { it.dateIso != selectedDateIso && it.tasks.isNotEmpty() }
                .sortedByDescending { it.dateIso }
        }
        var replaceMode by remember { mutableStateOf(true) }
        AlertDialog(
            onDismissRequest = { showCopyDialog = false },
            title = { Text("Copy lịch từ ngày cũ", fontSize = 16.sp, fontWeight = FontWeight.Bold) },
            text = {
                Column(
                    Modifier.fillMaxWidth().heightIn(max = 380.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = replaceMode, onCheckedChange = { replaceMode = it })
                        Text("Thay thế toàn bộ lịch ngày đang chọn", fontSize = 12.sp)
                    }
                    if (otherDays.isEmpty()) {
                        Text("Chưa có ngày cũ nào có công việc để copy.", fontSize = 12.5.sp, color = Color.Gray)
                    } else {
                        otherDays.forEach { d ->
                            val (lbl, tag) = CleanTaskPlannerLogic.formatDisplayDate(d.dateIso, todayIso)
                            Card(
                                onClick = {
                                    commit(CleanTaskPlannerLogic.copyDayTasks(plannerState, d.dateIso, selectedDateIso, replaceExisting = replaceMode))
                                    snackMsg = "Đã copy ${d.tasks.size} việc từ $lbl"
                                    showCopyDialog = false
                                },
                                shape = RoundedCornerShape(10.dp),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        lbl + if (tag.isNotEmpty()) " ($tag)" else "",
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 13.sp
                                    )
                                    Text(
                                        "${d.tasks.size} việc: ${d.tasks.take(3).joinToString(", ") { it.title }}",
                                        fontSize = 11.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showCopyDialog = false }) { Text("Đóng") } }
        )
    }

    // ---- Dialog: Tùy chọn Kế hoạch gọn nhẹ ----
    if (showOptionsDialog) {
        AlertDialog(
            onDismissRequest = { showOptionsDialog = false },
            title = { Text("Tùy chọn Kế hoạch", fontSize = 16.sp, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Tự chép lịch sang ngày mới", fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp)
                            Text("Khi sang ngày mới, tự động giữ lại danh sách của ngày gần nhất (bỏ dấu tick) để bạn chỉ cần nhìn lại và sửa.", fontSize = 11.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Spacer(Modifier.width(8.dp))
                        Switch(
                            checked = plannerState.autoCopyToNextDay,
                            onCheckedChange = { on -> commit(plannerState.copy(autoCopyToNextDay = on)) }
                        )
                    }
                    if (currentDay.tasks.isNotEmpty()) {
                        HorizontalDivider()
                        OutlinedButton(
                            onClick = {
                                commit(plannerState.copy(days = plannerState.days + (selectedDateIso to CleanTaskDay(selectedDateIso, emptyList()))))
                                undoStack = emptyList()
                                snackMsg = "Đã làm trống ngày đang chọn"
                                showOptionsDialog = false
                            },
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFFD32F2F)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.DeleteOutline, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Xóa hết công việc ngày này")
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showOptionsDialog = false }) { Text("Xong") } }
        )
    }
}

@Composable
private fun CleanTaskRowContent(
    task: CleanTaskItem,
    accentColor: Color,
    onToggle: () -> Unit,
    onEdit: () -> Unit,
    onDeleteTap: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = if (task.isDone) 0.dp else 1.dp,
        border = BorderStroke(0.6.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
        modifier = Modifier.fillMaxWidth().clickable { onEdit() }
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Nút tick tròn kiểu Google Tasks
            Box(
                modifier = Modifier
                    .size(24.dp)
                    .clip(CircleShape)
                    .background(if (task.isDone) accentColor else Color.Transparent)
                    .border(
                        width = 1.8.dp,
                        color = if (task.isDone) accentColor else MaterialTheme.colorScheme.outline,
                        shape = CircleShape
                    )
                    .clickable { onToggle() },
                contentAlignment = Alignment.Center
            ) {
                if (task.isDone) {
                    Icon(Icons.Default.Check, contentDescription = "Xong", tint = Color.White, modifier = Modifier.size(15.dp))
                }
            }

            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (task.timeText.isNotBlank()) {
                        Text(
                            task.timeText,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (task.isDone) Color.Gray else accentColor
                        )
                    }
                    Text(
                        task.title,
                        fontSize = 14.sp,
                        fontWeight = if (task.isDone) FontWeight.Normal else FontWeight.Medium,
                        textDecoration = if (task.isDone) TextDecoration.LineThrough else TextDecoration.None,
                        color = if (task.isDone) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f)
                    )
                }
                if (task.note.isNotBlank()) {
                    Text(
                        task.note,
                        fontSize = 11.5.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            IconButton(onClick = onDeleteTap, modifier = Modifier.size(28.dp)) {
                Icon(
                    Icons.Default.Close,
                    contentDescription = "Xóa nhanh",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f),
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}
