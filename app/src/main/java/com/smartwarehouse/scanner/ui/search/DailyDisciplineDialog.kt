package com.smartwarehouse.scanner.ui.search

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.smartwarehouse.scanner.search.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Calendar

private fun loadSmallAvatarBmp(path: String?): ImageBitmap? {
    if (path.isNullOrBlank()) return null
    return runCatching {
        val f = File(path)
        if (!f.exists() || f.length() <= 0L) return null
        BitmapFactory.decodeFile(path)?.asImageBitmap()
    }.getOrNull()
}

@Composable
private fun MarvelHeroAvatar(
    avatarPath: String?,
    hero: MarvelHeroTier,
    sizeDp: Dp = 50.dp,
    onClick: (() -> Unit)? = null
) {
    val bmp = remember(avatarPath) { loadSmallAvatarBmp(avatarPath) }
    val heroColor = Color(hero.colorHex)
    Box(
        modifier = Modifier
            .size(sizeDp)
            .clip(CircleShape)
            .background(heroColor)
            .border(2.dp, Color(0xFFFFD54F), CircleShape)
            .then(if (onClick != null) Modifier.clickable { onClick() } else Modifier),
        contentAlignment = Alignment.Center
    ) {
        if (bmp != null) {
            Image(
                bitmap = bmp,
                contentDescription = hero.heroName,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Text(
                hero.shortCode,
                color = Color.White,
                fontWeight = FontWeight.ExtraBold,
                fontSize = (sizeDp.value * 0.34f).sp
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DailyDisciplineDialog(onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val storeVer by DailyDisciplineStore.version.collectAsState()
    val progVer by MinhProgressStore.version.collectAsState()
    val diaryVer by DailyDiaryStore.version.collectAsState()
    val expVer by PersonalExpenseStore.version.collectAsState()

    val todayKey = remember { DailyDiaryStore.formatDayKey(System.currentTimeMillis()) }
    var viewingDayKey by remember { mutableStateOf(todayKey) }
    val allPlans = remember(storeVer) { DailyDisciplineStore.loadAll(ctx) }
    var plan by remember(storeVer, viewingDayKey) {
        mutableStateOf(
            if (viewingDayKey == todayKey) DailyDisciplineStore.getOrCreateToday(ctx)
            else allPlans.firstOrNull { it.dayKey == viewingDayKey } ?: DailyDisciplineStore.getOrCreateToday(ctx)
        )
    }
    val isViewingPastDay = plan.dayKey != todayKey
    val prog = remember(progVer) { MinhProgressStore.load(ctx) }
    val rankStatus = remember(prog.totalXp, prog.useMarvelTheme) {
        MinhDecisionEngine.resolveLevel(prog.totalXp, prog.useMarvelTheme)
    }
    val todaySpent = remember(diaryVer, expVer, plan.dayKey) {
        DailyDisciplineStore.todayExpenseTotalVnd(ctx, plan.dayKey)
    }
    val keptToday = prog.dailyBudgetLimitVnd - todaySpent
    val curAvatarPath = remember(progVer, rankStatus.level, rankStatus.hero.key) {
        MinhProgressStore.resolveAvatarPath(ctx, rankStatus.level, rankStatus.hero.key)
    }
    val weekKey = remember { MinhProgressStore.currentWeekKey() }
    val shieldReady = prog.isShieldAvailable(weekKey)

    var showCustomShift by remember { mutableStateOf(false) }
    var showAddTask by remember { mutableStateOf(false) }
    var editingTask by remember { mutableStateOf<DisciplineTask?>(null) }
    var showSummary by remember { mutableStateOf(false) }
    var showSleepInfo by remember { mutableStateOf(false) }
    var showEventSheet by remember { mutableStateOf(false) }
    var showGoalsDialog by remember { mutableStateOf(false) }
    var showExpenseDialog by remember { mutableStateOf(false) }
    var showTitlesDialog by remember { mutableStateOf(false) }
    var showHistoryDays by remember { mutableStateOf(false) }
    var showRemindersDialog by remember { mutableStateOf(false) }
    var showSaveTemplateDialog by remember { mutableStateOf(false) }
    var quickInputTxt by remember { mutableStateOf("") }
    val recentTaskTitles = remember(storeVer) { DailyDisciplineStore.loadRecentTaskTitles(ctx) }
    val customTemplates = remember(storeVer) { DailyDisciplineStore.loadCustomTemplates(ctx) }
    val quickSuggestions = remember(quickInputTxt, recentTaskTitles) {
        MinhDecisionEngine.suggestTasksLikeExcel(quickInputTxt, recentTaskTitles, maxResults = 6)
    }
    var showAlertBanner by remember(prog.lastAlertHeadline) { mutableStateOf(prog.lastAlertHeadline.isNotBlank()) }
    var undoState by remember { mutableStateOf<Pair<DisciplineTask, Int>?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(undoState) {
        if (undoState != null) {
            delay(3500)
            undoState = null
        }
    }

    fun currentMinhState(): MinhState {
        val cal = Calendar.getInstance()
        val nowM = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
        val firstWork = plan.tasks.firstOrNull { it.category == DisciplineCategory.WORK }
        val startM = firstWork?.let { MinhDecisionEngine.parseFirstMinutes(it.timeLabel) } ?: (7 * 60 + 30)
        return MinhState(
            nowMinutes = nowM,
            shiftStartMinutes = startM,
            shiftEndMinutes = (startM + 10 * 60) % 1440,
            isNightShift = plan.shiftName.contains("Đêm", ignoreCase = true),
            hasOvertime = plan.shiftName.contains("TC", ignoreCase = true) || plan.shiftName.contains("12h", ignoreCase = true),
            spentTodayVnd = todaySpent,
            dailyBudgetLimitVnd = prog.dailyBudgetLimitVnd,
            dirtyRoomDays = prog.dirtyRoomDays,
            sleepHoursTarget = plan.sleepHoursTarget,
            useMarvelTheme = prog.useMarvelTheme
        )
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
        val nextDone = !task.isDone
        val nextTasks = plan.tasks.map {
            if (it.id == task.id) {
                it.copy(
                    isDone = nextDone,
                    signedAtLabel = if (nextDone) nowLbl else ""
                )
            } else it
        }
        val nextPlan = plan.copy(tasks = nextTasks)
        updatePlan(nextPlan)
        if (nextDone) {
            val doneNow = nextTasks.count { it.isDone }
            MinhProgressStore.recordTaskSigned(ctx, plan.dayKey, task, doneNow, nextTasks.size)
        }
    }

    fun quickLogTask(rawTitle: String, markDoneNow: Boolean) {
        val clean = rawTitle.trim()
        if (clean.isEmpty()) return
        val nowLbl = ship32Fmt(System.currentTimeMillis(), "HH:mm")
        val cat = MinhDecisionEngine.inferCategoryForTitle(clean)
        val newTask = DisciplineTask(
            timeLabel = nowLbl,
            title = clean,
            category = cat,
            isDone = markDoneNow,
            signedAtLabel = if (markDoneNow) nowLbl else "",
            isModified = true
        )
        val nextTasks = MinhDecisionEngine.sortTasksChronologically(plan.tasks + newTask)
        updatePlan(plan.copy(tasks = nextTasks))
        DailyDisciplineStore.rememberTaskTitle(ctx, clean)
        if (markDoneNow) {
            val xpVal = MinhDecisionEngine.xpForTask(newTask)
            MinhProgressStore.recordTaskSigned(ctx, plan.dayKey, newTask, nextTasks.count { it.isDone }, nextTasks.size)
            notice = "✓ Đã ký xong lúc $nowLbl: '$clean' (+$xpVal XP)"
        } else {
            notice = "+ Đã thêm dự kiến ($nowLbl): '$clean'"
        }
        quickInputTxt = ""
    }

    fun triggerEvent(ev: MinhEvent, useShield: Boolean = false) {
        val st = currentMinhState()
        val res = MinhDecisionEngine.evaluateEvent(st, ev, plan.tasks)
        if (res.updatedTasks != null || res.newSleepTarget != null) {
            updatePlan(
                plan.copy(
                    tasks = res.updatedTasks ?: plan.tasks,
                    sleepHoursTarget = res.newSleepTarget ?: plan.sleepHoursTarget
                )
            )
        }
        MinhProgressStore.applyDecisionResult(ctx, plan.dayKey, ev, res, useShieldIfAvailable = useShield)
        showAlertBanner = true
        showEventSheet = false
    }

    val doneCount = plan.tasks.count { it.isDone }
    val totalCount = plan.tasks.size
    val pct = if (totalCount == 0) 0 else (doneCount * 100) / totalCount
    val bestNowPair = remember(plan.tasks, todaySpent, prog.dailyBudgetLimitVnd) {
        MinhDecisionEngine.computeBestStepNow(currentMinhState().nowMinutes, plan.tasks, currentMinhState())
    }
    val heroAccent = Color(rankStatus.hero.colorHex)

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
            Box(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
                Column(Modifier.fillMaxSize()) {
                    // Header
                    Row(
                        Modifier.fillMaxWidth().background(heroAccent).padding(horizontal = 10.dp, vertical = 7.dp),
                        Arrangement.SpaceBetween,
                        Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                "Kỷ Luật",
                                color = Color.White,
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 16.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text("${plan.dayKey} • ${plan.shiftName}", color = Color.White.copy(alpha = 0.85f), fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        IconButton(onClick = { showHistoryDays = true }, modifier = Modifier.size(28.dp)) {
                            Icon(Icons.Default.History, "Lịch sử các ngày cũ", tint = Color.White)
                        }
                        IconButton(onClick = { showRemindersDialog = true }, modifier = Modifier.size(28.dp)) {
                            Icon(Icons.Default.Schedule, "Nhắc nhở offline", tint = Color(0xFF80CBC4))
                        }
                        IconButton(onClick = { showSleepInfo = true }, modifier = Modifier.size(28.dp)) {
                            Icon(Icons.Default.Info, "Giải thích chu kỳ ngủ", tint = Color(0xFFFFD54F))
                        }
                        Spacer(Modifier.width(2.dp))
                        Button(
                            onClick = { showSummary = true },
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFFD54F), contentColor = Color.Black),
                            contentPadding = PaddingValues(horizontal = 9.dp, vertical = 0.dp),
                            modifier = Modifier.height(30.dp)
                        ) {
                            Icon(Icons.Default.EmojiEvents, null, Modifier.size(15.dp))
                            Spacer(Modifier.width(3.dp))
                            Text("Tổng kết", fontSize = 11.sp, fontWeight = FontWeight.ExtraBold)
                        }
                        Spacer(Modifier.width(2.dp))
                        IconButton(onClick = onDismiss, modifier = Modifier.size(30.dp)) {
                            Icon(Icons.Default.Close, "Đóng", tint = Color.White)
                        }
                    }

                    // Main scrollable body (LazyColumn so top cards + checklist scroll smoothly together)
                    LazyColumn(
                        Modifier.fillMaxSize().padding(horizontal = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(7.dp),
                        contentPadding = PaddingValues(top = 8.dp, bottom = 72.dp)
                    ) {
                        if (isViewingPastDay) {
                            item(key = "past_day_banner") {
                                Card(
                                    shape = RoundedCornerShape(10.dp),
                                    colors = CardDefaults.cardColors(containerColor = Color(0xFFFFF8E1)),
                                    border = BorderStroke(1.dp, Color(0xFFFFA000)),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                                        Text("📅 Đang xem lại ngày cũ: ${plan.dateLabel}", fontWeight = FontWeight.Bold, fontSize = 12.sp, color = Color(0xFFE65100), modifier = Modifier.weight(1f))
                                        TextButton(onClick = { viewingDayKey = todayKey }) {
                                            Text("Về Hôm nay", fontWeight = FontWeight.ExtraBold, fontSize = 11.5.sp)
                                        }
                                    }
                                }
                            }
                        }

                        // 1. Thẻ Rank Marvel 100 Cấp + Avatar + Tiền tiết kiệm sống
                        item(key = "hero_rank_card") {
                            Card(
                                shape = RoundedCornerShape(12.dp),
                                colors = CardDefaults.cardColors(containerColor = heroAccent.copy(alpha = 0.10f)),
                                border = BorderStroke(1.dp, heroAccent.copy(alpha = 0.45f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                        MarvelHeroAvatar(
                                            avatarPath = curAvatarPath,
                                            hero = rankStatus.hero,
                                            sizeDp = 52.dp,
                                            onClick = { showTitlesDialog = true }
                                        )
                                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                                                Text(
                                                    "Lv.${rankStatus.level}/100 • ${rankStatus.title}",
                                                    fontWeight = FontWeight.ExtraBold,
                                                    fontSize = 13.sp,
                                                    color = heroAccent,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.weight(1f)
                                                )
                                                Text(
                                                    "Đổi ảnh ▸",
                                                    fontSize = 10.5.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    color = Color(0xFF1565C0),
                                                    modifier = Modifier.clickable { showTitlesDialog = true }.padding(start = 4.dp)
                                                )
                                            }
                                            Text(
                                                "${if (prog.useMarvelTheme) rankStatus.hero.heroName else rankStatus.hero.plainTierName} • ${prog.totalXp} XP • 🔥 ${prog.streakDays} ngày" +
                                                    if (shieldReady) " • 🛡️ Khiên sẵn" else "",
                                                fontSize = 10.5.sp,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            LinearProgressIndicator(
                                                progress = { rankStatus.progressFraction },
                                                color = heroAccent,
                                                trackColor = heroAccent.copy(alpha = 0.2f),
                                                modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp))
                                            )
                                        }
                                    }

                                    // Dòng Tiền tiết kiệm sống + Nút mở 3 Quỹ mục tiêu
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Surface(
                                            shape = RoundedCornerShape(8.dp),
                                            color = if (keptToday >= 0L) Color(0xFFE8F5E9) else Color(0xFFFFEBEE),
                                            border = BorderStroke(0.8.dp, if (keptToday >= 0L) Color(0xFF43A047) else Color(0xFFE53935)),
                                            modifier = Modifier.weight(1f).clickable { showGoalsDialog = true }
                                        ) {
                                            Column(Modifier.padding(horizontal = 8.dp, vertical = 5.dp)) {
                                                Text(
                                                    if (keptToday >= 0L) "💰 Giữ hôm nay: ${MinhDecisionEngine.formatSignedVnd(keptToday)}"
                                                    else "🚨 Vượt hạn mức: ${MinhDecisionEngine.formatSignedVnd(keptToday)}",
                                                    fontSize = 11.5.sp,
                                                    fontWeight = FontWeight.ExtraBold,
                                                    color = if (keptToday >= 0L) Color(0xFF1B5E20) else Color(0xFFB71C1C),
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Text(
                                                    "Hạn mức ${MinhDecisionEngine.formatVnd(prog.dailyBudgetLimitVnd)} • Né chi bừa: ${MinhDecisionEngine.formatVnd(prog.temptationSavedTotalVnd)}",
                                                    fontSize = 10.sp,
                                                    color = Color.DarkGray,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        }
                                        Button(
                                            onClick = { showExpenseDialog = true },
                                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1565C0)),
                                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                            modifier = Modifier.height(40.dp)
                                        ) {
                                            Text("💸 Chi", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                        }
                                        Button(
                                            onClick = { showGoalsDialog = true },
                                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF2E7D32)),
                                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                            modifier = Modifier.height(40.dp)
                                        ) {
                                            Text("🎯 Quỹ", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                        }
                                    }
                                }
                            }
                        }

                        // 2. Thẻ Doctor Strange "Đá Thời Gian" — Bước tốt nhất bây giờ + Nút Có biến!
                        item(key = "time_stone_card") {
                            Card(
                                shape = RoundedCornerShape(10.dp),
                                colors = CardDefaults.cardColors(containerColor = Color(0xFF004D40)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                                        Text(
                                            if (prog.useMarvelTheme) "💎 Đá Thời Gian — Bước tốt nhất bây giờ" else "🎯 Bước ưu tiên ngay lúc này",
                                            color = Color(0xFF80CBC4),
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Button(
                                            onClick = { showEventSheet = true },
                                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFF6F00), contentColor = Color.White),
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                                            modifier = Modifier.height(28.dp)
                                        ) {
                                            Text("⚡ Có biến!", fontSize = 11.5.sp, fontWeight = FontWeight.ExtraBold)
                                        }
                                    }
                                    Text(bestNowPair.first, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                    Text(bestNowPair.second, color = Color(0xFFE0F2F1), fontSize = 11.sp)
                                }
                            }
                        }

                        // 3. Cảnh báo tức thời (Loki / Hulk / Thanos) + Nút Nước Cứu Ván Friday (+50% XP)
                        if (showAlertBanner && prog.lastAlertHeadline.isNotBlank()) {
                            item(key = "marvel_alert") {
                                val bg = if (prog.lastAlertPositive) Color(0xFFE8F5E9) else Color(0xFFFFEBEE)
                                val bd = if (prog.lastAlertPositive) Color(0xFF2E7D32) else Color(0xFFC62828)
                                Card(
                                    shape = RoundedCornerShape(10.dp),
                                    colors = CardDefaults.cardColors(containerColor = bg),
                                    border = BorderStroke(1.dp, bd),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                                            Text(prog.lastAlertHeadline, fontWeight = FontWeight.ExtraBold, fontSize = 12.5.sp, color = bd, modifier = Modifier.weight(1f))
                                            IconButton(onClick = { showAlertBanner = false }, modifier = Modifier.size(24.dp)) {
                                                Icon(Icons.Default.Close, "Ẩn", modifier = Modifier.size(16.dp), tint = bd)
                                            }
                                        }
                                        Text(prog.lastAlertBody, fontSize = 11.5.sp, color = Color.DarkGray)
                                        if (prog.pendingRescueXp > 0) {
                                            Button(
                                                onClick = {
                                                    MinhProgressStore.claimFridayRescue(ctx, plan.dayKey)
                                                    notice = "Đã gỡ ván thành công! Cộng lại +${prog.pendingRescueXp} XP."
                                                },
                                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1565C0)),
                                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                                modifier = Modifier.fillMaxWidth().height(34.dp)
                                            ) {
                                                Text("🤖 Cứu ván Friday (+${prog.pendingRescueXp} XP): ${prog.pendingRescueDesc}", fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // 4. Dải chọn Chế độ Tự do / Mẫu riêng / Ca làm thực tế + Tự nhập giờ
                        item(key = "shift_presets") {
                            Row(
                                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                FilterChip(
                                    selected = plan.shiftName == DailyDisciplineStore.FREE_MODE_NAME,
                                    onClick = {
                                        val fresh = DailyDisciplineStore.generatePresetPlan(DailyDisciplineStore.FREE_MODE_NAME)
                                        updatePlan(fresh.copy(reflection = plan.reflection))
                                        notice = "Đã chuyển sang Chế độ Tự do — làm tới đâu ghi tới đó!"
                                    },
                                    label = { Text(DailyDisciplineStore.FREE_MODE_NAME, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold) }
                                )
                                customTemplates.forEach { tpl ->
                                    val lbl = "⭐ ${tpl.name}"
                                    FilterChip(
                                        selected = plan.shiftName == lbl,
                                        onClick = {
                                            val fresh = DailyDisciplineStore.applyCustomTemplate(tpl)
                                            updatePlan(fresh.copy(reflection = plan.reflection))
                                            notice = "Đã nạp mẫu riêng: ${tpl.name} (${tpl.tasks.size} việc)"
                                        },
                                        label = { Text(lbl, fontSize = 11.sp, fontWeight = FontWeight.Bold) }
                                    )
                                }
                                FilledTonalButton(
                                    onClick = { showCustomShift = true },
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                                    modifier = Modifier.height(32.dp)
                                ) {
                                    Icon(Icons.Default.Schedule, null, Modifier.size(15.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Tự nhập giờ", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                }
                                DailyDisciplineStore.presetNames().filter { it != DailyDisciplineStore.FREE_MODE_NAME }.forEach { preset ->
                                    FilterChip(
                                        selected = plan.shiftName == preset,
                                        onClick = {
                                            val fresh = DailyDisciplineStore.generatePresetPlan(preset)
                                            updatePlan(fresh.copy(reflection = plan.reflection))
                                            notice = "Đã sinh lịch chuẩn cho: $preset"
                                        },
                                        label = { Text(preset, fontSize = 11.sp, fontWeight = FontWeight.SemiBold) }
                                    )
                                }
                            }
                        }

                        // 4.5. THANH GHI NHANH 1 DÒNG + GỢI Ý TỰ ĐỘNG KIỂU EXCEL ("gi" -> "Giặt đồ")
                        item(key = "quick_log_excel_card") {
                            val nowLabelQuick = ship32Fmt(System.currentTimeMillis(), "HH:mm")
                            Card(
                                shape = RoundedCornerShape(12.dp),
                                colors = CardDefaults.cardColors(containerColor = Color(0xFFF1F8E9)),
                                border = BorderStroke(1.dp, Color(0xFF558B2F)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(Modifier.padding(9.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                                        Text("✍️ Làm tới đâu ghi tới đó (Gợi ý thông minh kiểu Excel)", fontSize = 11.5.sp, fontWeight = FontWeight.ExtraBold, color = Color(0xFF33691E))
                                        if (plan.tasks.isNotEmpty()) {
                                            Text(
                                                "⭐ Lưu mẫu",
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = Color(0xFFE65100),
                                                modifier = Modifier.clickable { showSaveTemplateDialog = true }.padding(horizontal = 4.dp)
                                            )
                                        }
                                    }

                                    OutlinedTextField(
                                        value = quickInputTxt,
                                        onValueChange = { quickInputTxt = it },
                                        singleLine = true,
                                        placeholder = { Text("Gõ việc làm (VD: gi → Giặt đồ, don → Dọn phòng...)", fontSize = 11.5.sp) },
                                        trailingIcon = {
                                            if (quickInputTxt.isNotEmpty()) {
                                                IconButton(onClick = { quickInputTxt = "" }, modifier = Modifier.size(28.dp)) {
                                                    Icon(Icons.Default.Clear, "Xóa chữ", modifier = Modifier.size(16.dp))
                                                }
                                            }
                                        },
                                        modifier = Modifier.fillMaxWidth()
                                    )

                                    // Danh sách gợi ý tự động thả xuống ngay khi đang gõ (giống Excel AutoComplete)
                                    if (quickInputTxt.trim().isNotEmpty() && quickSuggestions.isNotEmpty()) {
                                        Surface(
                                            shape = RoundedCornerShape(8.dp),
                                            color = Color.White,
                                            border = BorderStroke(0.8.dp, Color(0xFF81C784)),
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Column(Modifier.fillMaxWidth()) {
                                                quickSuggestions.forEachIndexed { idx, sg ->
                                                    val sgCat = MinhDecisionEngine.inferCategoryForTitle(sg)
                                                    val sgXp = MinhDecisionEngine.xpForTask(DisciplineTask(timeLabel = nowLabelQuick, title = sg, category = sgCat))
                                                    Row(
                                                        Modifier
                                                            .fillMaxWidth()
                                                            .clickable { quickInputTxt = sg }
                                                            .padding(horizontal = 9.dp, vertical = 6.dp),
                                                        Arrangement.SpaceBetween,
                                                        Alignment.CenterVertically
                                                    ) {
                                                        Column(Modifier.weight(1f)) {
                                                            Text("⚡ $sg", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Color(0xFF1B5E20), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                            Text("${sgCat.label} • +$sgXp XP", fontSize = 10.sp, color = Color.Gray)
                                                        }
                                                        FilledTonalButton(
                                                            onClick = { quickLogTask(sg, markDoneNow = true) },
                                                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                                            modifier = Modifier.height(26.dp)
                                                        ) {
                                                            Text("✓ Xong ngay", fontSize = 10.5.sp, fontWeight = FontWeight.ExtraBold)
                                                        }
                                                    }
                                                    if (idx < quickSuggestions.lastIndex) HorizontalDivider(color = Color(0xFFE8F5E9))
                                                }
                                            }
                                        }
                                    } else if (quickInputTxt.isEmpty()) {
                                        // Dải chip việc hay làm 1 chạm khi ô nhập đang trống
                                        Row(
                                            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                                        ) {
                                            quickSuggestions.forEach { sg ->
                                                AssistChip(
                                                    onClick = { quickInputTxt = sg },
                                                    label = { Text(sg, fontSize = 10.5.sp, maxLines = 1) }
                                                )
                                            }
                                        }
                                    }

                                    // 2 nút hành động liền tay: [✓ Xong ngay (HH:mm)] và [+ Dự kiến]
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Button(
                                            enabled = quickInputTxt.trim().isNotEmpty(),
                                            onClick = { quickLogTask(quickInputTxt, markDoneNow = true) },
                                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF2E7D32)),
                                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                            modifier = Modifier.weight(1.25f).height(36.dp)
                                        ) {
                                            Icon(Icons.Default.Check, null, Modifier.size(16.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text("✓ Xong ngay ($nowLabelQuick)", fontSize = 11.5.sp, fontWeight = FontWeight.ExtraBold)
                                        }
                                        FilledTonalButton(
                                            enabled = quickInputTxt.trim().isNotEmpty(),
                                            onClick = { quickLogTask(quickInputTxt, markDoneNow = false) },
                                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                            modifier = Modifier.weight(0.95f).height(36.dp)
                                        ) {
                                            Icon(Icons.Default.Add, null, Modifier.size(15.dp))
                                            Spacer(Modifier.width(3.dp))
                                            Text("+ Dự kiến", fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                                        }
                                    }
                                }
                            }
                        }

                        // 5. Thanh tiến độ ngày + Thêm giờ riêng + Chu kỳ ngủ
                        item(key = "progress_bar") {
                            Card(
                                shape = RoundedCornerShape(10.dp),
                                colors = CardDefaults.cardColors(containerColor = Color(0xFFE0F2F1)),
                                border = BorderStroke(0.8.dp, Color(0xFF00897B)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(Modifier.padding(9.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                                        Text(
                                            if (totalCount == 0) "Chưa ghi việc nào hôm nay (Tự do)"
                                            else "Hôm nay: $doneCount/$totalCount việc ($pct%)",
                                            fontWeight = FontWeight.ExtraBold,
                                            fontSize = 12.5.sp,
                                            color = Color(0xFF004D40)
                                        )
                                        FilledTonalButton(
                                            onClick = { showAddTask = true },
                                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                            modifier = Modifier.height(27.dp)
                                        ) {
                                            Icon(Icons.Default.Add, null, Modifier.size(14.dp))
                                            Spacer(Modifier.width(3.dp))
                                            Text("Đặt giờ riêng", fontSize = 10.5.sp, fontWeight = FontWeight.Bold)
                                        }
                                    }
                                    LinearProgressIndicator(
                                        progress = { if (totalCount == 0) 0f else doneCount.toFloat() / totalCount.toFloat() },
                                        color = Color(0xFF00695C),
                                        trackColor = Color(0xFFB2DFDB),
                                        modifier = Modifier.fillMaxWidth().height(6.dp)
                                    )
                                    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                                        Text("Vuốt trái/phải xóa nhanh • Chạm để sửa", fontSize = 10.sp, color = Color(0xFF00695C), modifier = Modifier.weight(1f))
                                        Text(
                                            "💡 Chu kỳ ngủ 5×90p?",
                                            fontSize = 10.5.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = Color(0xFF1565C0),
                                            modifier = Modifier.clickable { showSleepInfo = true }
                                        )
                                    }
                                }
                            }
                        }

                        notice?.let { msg ->
                            item(key = "notice_msg") {
                                Text(msg, color = Color(0xFF1565C0), fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }

                        // 6. Danh sách Checklist (Vuốt xóa 1 chạm + Ký nhận XP)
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
                                    val xpVal = MinhDecisionEngine.xpForTask(task)
                                    Card(
                                        shape = RoundedCornerShape(10.dp),
                                        colors = CardDefaults.cardColors(
                                            containerColor = if (task.isDone) Color(0xFFE8F5E9) else MaterialTheme.colorScheme.surfaceVariant
                                        ),
                                        border = BorderStroke(0.8.dp, if (task.isDone) Color(0xFF66BB6A) else catColor.copy(alpha = 0.35f)),
                                        modifier = Modifier.fillMaxWidth().clickable { editingTask = task }
                                    ) {
                                        Row(
                                            Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 6.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                                        ) {
                                            Checkbox(
                                                checked = task.isDone,
                                                onCheckedChange = { toggleSignTask(task) }
                                            )
                                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                                    Surface(shape = RoundedCornerShape(4.dp), color = catColor.copy(alpha = 0.16f)) {
                                                        Text(
                                                            task.timeLabel,
                                                            color = catColor,
                                                            fontSize = 10.sp,
                                                            fontWeight = FontWeight.ExtraBold,
                                                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                                        )
                                                    }
                                                    Text("+$xpVal XP", fontSize = 10.sp, color = Color(0xFFE65100), fontWeight = FontWeight.Bold)
                                                    if (task.isDone && task.signedAtLabel.isNotBlank()) {
                                                        Text("✓ Ký ${task.signedAtLabel}", fontSize = 10.sp, color = Color(0xFF2E7D32), fontWeight = FontWeight.Bold)
                                                    }
                                                }
                                                Text(
                                                    task.title,
                                                    fontSize = 12.5.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    textDecoration = if (task.isDone) TextDecoration.LineThrough else TextDecoration.None,
                                                    color = if (task.isDone) Color.Gray else MaterialTheme.colorScheme.onSurface
                                                )
                                                if (task.actualNote.isNotBlank()) {
                                                    Text("Thực tế: ${task.actualNote}", fontSize = 11.sp, color = Color(0xFF1565C0), fontWeight = FontWeight.Medium)
                                                }
                                            }
                                            IconButton(onClick = { editingTask = task }, modifier = Modifier.size(26.dp)) {
                                                Icon(Icons.Default.Edit, "Sửa", modifier = Modifier.size(16.dp))
                                            }
                                            IconButton(onClick = { deleteTaskImmediately(task) }, modifier = Modifier.size(26.dp)) {
                                                Icon(Icons.Default.DeleteOutline, "Xóa ngay", tint = Color(0xFFE53935), modifier = Modifier.size(17.dp))
                                            }
                                        }
                                    }
                                }
                            )
                        }
                    }
                }

                // Thanh Hoàn tác 3.5 giây ở đáy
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

    // ---- Dialog: ⚡ Có biến! (Doctor Strange Time Stone) ----
    if (showEventSheet) {
        var useShield by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { showEventSheet = false },
            title = {
                Column {
                    Text(if (prog.useMarvelTheme) "💎 Đá Thời Gian — Báo biến cố 24h" else "⚡ Báo biến cố thực tế", fontSize = 16.sp, fontWeight = FontWeight.ExtraBold, color = Color(0xFF004D40))
                    Text("Chọn đúng tình huống đang gặp — app tự chọn 1 nhánh thắng tốt nhất", fontSize = 11.5.sp, color = Color.Gray)
                }
            },
            text = {
                Column(
                    Modifier.fillMaxWidth().heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (shieldReady) {
                        Card(colors = CardDefaults.cardColors(containerColor = Color(0xFFE3F2FD)), modifier = Modifier.fillMaxWidth()) {
                            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(checked = useShield, onCheckedChange = { useShield = it })
                                Text("🛡️ Bật Khiên Vibranium (1 lần/tuần — miễn trừ điểm khi ốm/kiệt sức)", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFF0D47A1))
                            }
                        }
                    }
                    MinhEvent.values().filter { it != MinhEvent.FRIDAY_RESCUE_DONE }.forEach { ev ->
                        val cardBg = when {
                            ev == MinhEvent.RESISTED_TEMPTATION -> Color(0xFFE8F5E9)
                            ev.isNegativeTrigger -> Color(0xFFFFEBEE)
                            else -> MaterialTheme.colorScheme.surfaceVariant
                        }
                        Card(
                            onClick = { triggerEvent(ev, useShield = useShield) },
                            shape = RoundedCornerShape(9.dp),
                            colors = CardDefaults.cardColors(containerColor = cardBg),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(Modifier.padding(horizontal = 10.dp, vertical = 7.dp)) {
                                Text(ev.label, fontWeight = FontWeight.Bold, fontSize = 12.5.sp, color = if (ev.isNegativeTrigger) Color(0xFFB71C1C) else MaterialTheme.colorScheme.onSurface)
                                Text(ev.shortHint, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showEventSheet = false }) { Text("Đóng") } }
        )
    }

    // ---- Dialog: 🏆 100 Danh Hiệu & Đổi Hình Marvel (Chọn lẻ / Import ZIP) ----
    if (showTitlesDialog) {
        Marvel100TitlesAndAvatarsDialog(
            prog = prog,
            rankStatus = rankStatus,
            onDismiss = { showTitlesDialog = false }
        )
    }

    // ---- Dialog: 🎯 3 Quỹ Mục Tiêu & Hạn Mức Chi Tiêu Ngày ----
    if (showExpenseDialog) {
        PersonalExpenseDialog(onDismiss = { showExpenseDialog = false })
    }
    if (showGoalsDialog) {
        MinhGoalsAndBudgetDialog(
            prog = prog,
            todaySpent = todaySpent,
            onDismiss = { showGoalsDialog = false }
        )
    }

    // ---- Dialog: Tự nhập giờ làm (có hỗ trợ Tăng ca 30p ăn tính giờ) ----
    if (showCustomShift) {
        var sHour by remember { mutableStateOf("07") }
        var sMin by remember { mutableStateOf("30") }
        var eHour by remember { mutableStateOf("17") }
        var eMin by remember { mutableStateOf("30") }
        var hasOt by remember { mutableStateOf(false) }
        var otHour by remember { mutableStateOf("20") }
        var otMin by remember { mutableStateOf("00") }
        AlertDialog(
            onDismissRequest = { showCustomShift = false },
            title = { Text("Tự nhập giờ làm xưởng / ca", fontSize = 16.sp, fontWeight = FontWeight.Bold) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Tự tính ngược 30p xuất phát + mua sáng + 15p thể dục + 30p vệ sinh + nghỉ trưa 1h và chu kỳ ngủ 5×90p.", fontSize = 11.5.sp)
                    Text("Giờ bấm thẻ vào ca (24h):", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = sHour, onValueChange = { if (it.length <= 2) sHour = it.filter(Char::isDigit) }, label = { Text("Giờ") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f))
                        OutlinedTextField(value = sMin, onValueChange = { if (it.length <= 2) sMin = it.filter(Char::isDigit) }, label = { Text("Phút") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f))
                    }
                    Text("Giờ xuống ca hành chính (24h):", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = eHour, onValueChange = { if (it.length <= 2) eHour = it.filter(Char::isDigit) }, label = { Text("Giờ") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f))
                        OutlinedTextField(value = eMin, onValueChange = { if (it.length <= 2) eMin = it.filter(Char::isDigit) }, label = { Text("Phút") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f))
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = hasOt, onCheckedChange = { hasOt = it })
                        Text("Hôm nay có tăng ca (tự chèn 30p ăn tính giờ)", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                    if (hasOt) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(value = otHour, onValueChange = { if (it.length <= 2) otHour = it.filter(Char::isDigit) }, label = { Text("Giờ tan TC") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f))
                            OutlinedTextField(value = otMin, onValueChange = { if (it.length <= 2) otMin = it.filter(Char::isDigit) }, label = { Text("Phút") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f))
                        }
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    val sh = (sHour.toIntOrNull() ?: 7).coerceIn(0, 23)
                    val sm = (sMin.toIntOrNull() ?: 30).coerceIn(0, 59)
                    val eh = (eHour.toIntOrNull() ?: 17).coerceIn(0, 23)
                    val em = (eMin.toIntOrNull() ?: 30).coerceIn(0, 59)
                    val oh = (otHour.toIntOrNull() ?: 20).coerceIn(0, 23)
                    val om = (otMin.toIntOrNull() ?: 0).coerceIn(0, 59)
                    val fresh = DailyDisciplineStore.generateCustomShiftPlan(sh, sm, eh, em, hasOt, oh, om)
                    updatePlan(fresh.copy(reflection = plan.reflection))
                    notice = "Đã sinh lịch chuẩn cho ca ${fresh.shiftName}"
                    showCustomShift = false
                }) { Text("Sinh lịch ngay") }
            },
            dismissButton = { TextButton(onClick = { showCustomShift = false }) { Text("Hủy") } }
        )
    }

    // ---- Dialog: Đặt giờ riêng (kèm gợi ý Excel) ----
    if (showAddTask) {
        var tTime by remember { mutableStateOf(ship32Fmt(System.currentTimeMillis(), "HH:mm")) }
        var tTitle by remember { mutableStateOf("") }
        var tCat by remember { mutableStateOf(DisciplineCategory.HEALTH) }
        val dlgSuggestions = remember(tTitle, recentTaskTitles) {
            MinhDecisionEngine.suggestTasksLikeExcel(tTitle, recentTaskTitles, maxResults = 4)
        }
        AlertDialog(
            onDismissRequest = { showAddTask = false },
            title = { Text("Thêm việc có khung giờ riêng", fontSize = 16.sp, fontWeight = FontWeight.Bold) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = tTime, onValueChange = { tTime = it }, label = { Text("Khung giờ (VD: 19:00)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(
                        value = tTitle,
                        onValueChange = {
                            tTitle = it
                            if (it.trim().length >= 2) tCat = MinhDecisionEngine.inferCategoryForTitle(it)
                        },
                        label = { Text("Nội dung công việc (gõ chữ đầu để gợi ý)") },
                        maxLines = 2,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (dlgSuggestions.isNotEmpty()) {
                        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            dlgSuggestions.forEach { sg ->
                                AssistChip(
                                    onClick = {
                                        tTitle = sg
                                        tCat = MinhDecisionEngine.inferCategoryForTitle(sg)
                                    },
                                    label = { Text("⚡ $sg", fontSize = 10.5.sp) }
                                )
                            }
                        }
                    }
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
                        val sorted = MinhDecisionEngine.sortTasksChronologically(plan.tasks + added)
                        updatePlan(plan.copy(tasks = sorted))
                        DailyDisciplineStore.rememberTaskTitle(ctx, tTitle.trim())
                        showAddTask = false
                    }
                ) { Text("Thêm") }
            },
            dismissButton = { TextButton(onClick = { showAddTask = false }) { Text("Hủy") } }
        )
    }

    // ---- Dialog: ⭐ Lưu hôm nay thành Mẫu riêng & Quản lý Mẫu riêng ----
    if (showSaveTemplateDialog) {
        var tplName by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showSaveTemplateDialog = false },
            title = { Text("⭐ Lưu thành Mẫu riêng của bạn", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Color(0xFFE65100)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Lưu danh sách ${plan.tasks.size} việc hôm nay thành 1 nút mẫu để những ngày sau bấm 1 chạm là dùng lại.", fontSize = 11.5.sp)
                    OutlinedTextField(
                        value = tplName,
                        onValueChange = { tplName = it },
                        singleLine = true,
                        label = { Text("Tên mẫu (VD: Ngày dọn nhà, Ca xưởng mới...)", fontSize = 11.sp) },
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (customTemplates.isNotEmpty()) {
                        HorizontalDivider()
                        Text("Mẫu riêng đã lưu (${customTemplates.size}):", fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                        customTemplates.forEach { tpl ->
                            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                                Text("⭐ ${tpl.name} (${tpl.tasks.size} việc)", fontSize = 11.5.sp, modifier = Modifier.weight(1f))
                                IconButton(
                                    onClick = { DailyDisciplineStore.deleteCustomTemplate(ctx, tpl.name) },
                                    modifier = Modifier.size(28.dp)
                                ) {
                                    Icon(Icons.Default.DeleteOutline, "Xóa mẫu", tint = Color(0xFFE53935), modifier = Modifier.size(16.dp))
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = tplName.trim().isNotEmpty() && plan.tasks.isNotEmpty(),
                    onClick = {
                        if (DailyDisciplineStore.saveTodayAsTemplate(ctx, tplName.trim(), plan)) {
                            notice = "⭐ Đã lưu mẫu riêng: '${tplName.trim()}'!"
                        }
                        showSaveTemplateDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFE65100))
                ) { Text("Lưu mẫu") }
            },
            dismissButton = { TextButton(onClick = { showSaveTemplateDialog = false }) { Text("Đóng") } }
        )
    }

    // ---- Dialog: Sửa việc & Ký ghi chú thực tế ----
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
                    OutlinedTextField(value = tNote, onValueChange = { tNote = it }, label = { Text("Ghi chú thực tế (VD: Đổi sang phở 35k...)") }, maxLines = 3, modifier = Modifier.fillMaxWidth())
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        DisciplineCategory.values().forEach { c ->
                            FilterChip(selected = tCat == c, onClick = { tCat = c }, label = { Text(c.label, fontSize = 11.sp) })
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = markDone, onCheckedChange = { markDone = it })
                        Text("Đánh dấu hoàn thành & Ký nhận XP", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = tTitle.trim().isNotEmpty(),
                    onClick = {
                        val nowLbl = ship32Fmt(System.currentTimeMillis(), "HH:mm")
                        val updatedTask = target.copy(
                            timeLabel = tTime.trim(),
                            title = tTitle.trim(),
                            actualNote = tNote.trim(),
                            category = tCat,
                            isDone = markDone,
                            signedAtLabel = if (markDone) (target.signedAtLabel.ifBlank { nowLbl }) else "",
                            isModified = true
                        )
                        val nextTasks = MinhDecisionEngine.sortTasksChronologically(plan.tasks.map { if (it.id == target.id) updatedTask else it })
                        updatePlan(plan.copy(tasks = nextTasks))
                        DailyDisciplineStore.rememberTaskTitle(ctx, tTitle.trim())
                        if (markDone) {
                            MinhProgressStore.recordTaskSigned(ctx, plan.dayKey, updatedTask, nextTasks.count { it.isDone }, nextTasks.size)
                        }
                        editingTask = null
                    }
                ) { Text("Lưu thay đổi") }
            },
            dismissButton = { TextButton(onClick = { editingTask = null }) { Text("Hủy") } }
        )
    }

    // ---- Dialog: Bảng Vinh Danh, Sức Khỏe & Xuất Báo Cáo gửi AI ----
    if (showSummary) {
        val rep = remember(plan, showSummary, diaryVer, expVer) { DailyDisciplineStore.evaluateDay(ctx, plan) }
        var refl by remember(plan) { mutableStateOf(plan.reflection) }
        var exportMsg by remember { mutableStateOf<String?>(null) }

        AlertDialog(
            onDismissRequest = {
                if (refl != plan.reflection) updatePlan(plan.copy(reflection = refl.trim()))
                showSummary = false
            },
            title = {
                Column {
                    Text("Bảng Vinh Danh & Sức Khỏe", fontSize = 16.sp, fontWeight = FontWeight.ExtraBold, color = heroAccent)
                    Text("Lv.${rankStatus.level}/100 • ${rankStatus.title}", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Color(0xFFE65100))
                }
            },
            text = {
                Column(
                    Modifier.fillMaxWidth().heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFFE0F2F1)), modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text("${rep.rankTitle} • ${rep.completedCount}/${rep.totalCount} việc (${rep.percent}%)", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                            val kept = rep.dailyBudgetLimit - rep.todaySpentMoney
                            Text(
                                "Chi hôm nay: ${MinhDecisionEngine.formatVnd(rep.todaySpentMoney)} / ${MinhDecisionEngine.formatVnd(rep.dailyBudgetLimit)} → Giữ: ${MinhDecisionEngine.formatSignedVnd(kept)}",
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = if (kept >= 0L) Color(0xFF2E7D32) else Color(0xFFC62828)
                            )
                            Text("Tổng XP: ${prog.totalXp} • Streak: ${prog.streakDays} ngày • Né chi bừa: ${MinhDecisionEngine.formatVnd(prog.temptationSavedTotalVnd)}", fontSize = 11.sp, color = Color.DarkGray)
                        }
                    }

                    if (rep.praises.isNotEmpty()) {
                        Card(colors = CardDefaults.cardColors(containerColor = Color(0xFFE8F5E9)), modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text("👏 Lời khen khoa học cho cơ thể:", fontWeight = FontWeight.Bold, fontSize = 12.sp, color = Color(0xFF1B5E20))
                                rep.praises.forEach { Text("• $it", fontSize = 11.5.sp, color = Color(0xFF2E7D32)) }
                            }
                        }
                    }

                    if (rep.warnings.isNotEmpty()) {
                        Card(colors = CardDefaults.cardColors(containerColor = Color(0xFFFFEBEE)), modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text("⚠️ Cảnh báo cần lưu ý:", fontWeight = FontWeight.Bold, fontSize = 12.sp, color = Color(0xFFB71C1C))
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

                    val keptForSettle = rep.dailyBudgetLimit - rep.todaySpentMoney
                    if (keptForSettle > 0L && !prog.isSavingsSettledForDay(plan.dayKey)) {
                        Card(
                            colors = CardDefaults.cardColors(containerColor = Color(0xFFFFF8E1)),
                            border = BorderStroke(0.8.dp, Color(0xFFFFB300)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                Text("💰 Chốt tiền dư (+${MinhDecisionEngine.formatVnd(keptForSettle)}) đẩy thẳng vào quỹ (+20 XP):", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Color(0xFFE65100))
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Button(
                                        onClick = {
                                            MinhProgressStore.settleDailySurplusToGoal(ctx, plan.dayKey, toGoldGoal = true, surplusVnd = keptForSettle)
                                                .onSuccess { exportMsg = it }.onFailure { exportMsg = it.message }
                                        },
                                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFF8F00)),
                                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                                        modifier = Modifier.weight(1f).height(32.dp)
                                    ) { Text("💍 Quỹ 5 cây vàng", fontSize = 10.5.sp, fontWeight = FontWeight.Bold) }
                                    Button(
                                        onClick = {
                                            MinhProgressStore.settleDailySurplusToGoal(ctx, plan.dayKey, toGoldGoal = false, surplusVnd = keptForSettle)
                                                .onSuccess { exportMsg = it }.onFailure { exportMsg = it.message }
                                        },
                                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1565C0)),
                                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                                        modifier = Modifier.weight(1f).height(32.dp)
                                    ) { Text("🚀 Vốn kinh doanh", fontSize = 10.5.sp, fontWeight = FontWeight.Bold) }
                                }
                            }
                        }
                    } else if (prog.isSavingsSettledForDay(plan.dayKey)) {
                        Text("✓ Đã chốt tiền dư ngày ${plan.dateLabel} vào quỹ mục tiêu!", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Color(0xFF2E7D32))
                    }

                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Button(
                            onClick = {
                                val updated = plan.copy(reflection = refl.trim())
                                updatePlan(updated)
                                val txt = DailyDisciplineStore.buildDailyReportText(ctx, updated)
                                (ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager)
                                    .setPrimaryClip(ClipData.newPlainText("BaoCaoKyLuat", txt))
                                exportMsg = "Đã copy báo cáo! Dán thẳng lên đây cho Gemini phân tích & nâng cấp code."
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


    // ---- Dialog: 📅 Lịch sử các ngày cũ (xem lại phong độ & xuất lại báo cáo) ----
    if (showHistoryDays) {
        AlertDialog(
            onDismissRequest = { showHistoryDays = false },
            title = {
                Column {
                    Text("📅 Lịch Sử Kỷ Luật Các Ngày", fontSize = 16.sp, fontWeight = FontWeight.ExtraBold, color = Color(0xFF004D40))
                    Text("Chạm vào ngày bất kỳ để xem lại checklist & xuất lại báo cáo", fontSize = 11.5.sp, color = Color.Gray)
                }
            },
            text = {
                Column(
                    Modifier.fillMaxWidth().heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (allPlans.isEmpty()) {
                        Text("Chưa có dữ liệu lịch sử nào.", fontSize = 12.sp)
                    } else {
                        allPlans.forEach { p ->
                            val dCnt = p.tasks.count { it.isDone }
                            val tCnt = p.tasks.size
                            val pctDay = if (tCnt == 0) 0 else (dCnt * 100) / tCnt
                            val isSelected = p.dayKey == plan.dayKey
                            Card(
                                onClick = {
                                    viewingDayKey = p.dayKey
                                    showHistoryDays = false
                                },
                                shape = RoundedCornerShape(9.dp),
                                colors = CardDefaults.cardColors(
                                    containerColor = if (isSelected) Color(0xFFE0F2F1) else MaterialTheme.colorScheme.surfaceVariant
                                ),
                                border = if (isSelected) BorderStroke(1.2.dp, Color(0xFF00695C)) else null,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            "${p.dateLabel} (${p.dayKey})" + if (p.dayKey == todayKey) " • HÔM NAY" else "",
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 12.5.sp,
                                            color = if (p.dayKey == todayKey) Color(0xFF004D40) else MaterialTheme.colorScheme.onSurface
                                        )
                                        Text("${p.shiftName} • $dCnt/$tCnt việc", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    Surface(
                                        shape = RoundedCornerShape(6.dp),
                                        color = if (pctDay >= 75) Color(0xFF2E7D32) else if (pctDay >= 50) Color(0xFFEF6C00) else Color(0xFFC62828)
                                    ) {
                                        Text(
                                            "$pctDay%",
                                            color = Color.White,
                                            fontWeight = FontWeight.ExtraBold,
                                            fontSize = 11.5.sp,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showHistoryDays = false }) { Text("Đóng") } }
        )
    }

    if (showRemindersDialog) {
        DisciplineRemindersDialog(onDismiss = { showRemindersDialog = false })
    }

    // ---- Dialog: Giải thích khoa học 5 Chu kỳ ngủ ----
    if (showSleepInfo) {
        AlertDialog(
            onDismissRequest = { showSleepInfo = false },
            title = { Text("💡 Ngủ 5 chu kỳ (7.5 – 8 tiếng) là gì?", fontSize = 16.sp, fontWeight = FontWeight.ExtraBold, color = Color(0xFF1565C0)) },
            text = {
                Column(
                    Modifier.fillMaxWidth().heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text("Giấc ngủ lặp lại theo từng chu kỳ, mỗi chu kỳ dài khoảng 90 phút (1.5 tiếng):", fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFFE3F2FD)), modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("1 chu kỳ 90 phút gồm 4 bước:", fontWeight = FontWeight.Bold, fontSize = 12.sp, color = Color(0xFF0D47A1))
                            Text("• Ngủ nông: Cơ thể thả lỏng, dễ tỉnh.", fontSize = 11.5.sp)
                            Text("• Ngủ sâu: Phục hồi cơ bắp, xương khớp & tăng đề kháng.", fontSize = 11.5.sp)
                            Text("• Ngủ mơ (REM): Não dọn sạch độc tố, củng cố trí nhớ & giảm stress.", fontSize = 11.5.sp)
                            Text("• Chuyển giao: Gần tỉnh nhất — dậy ngay lúc này sẽ khỏe nhất!", fontSize = 11.5.sp)
                        }
                    }
                    Text("• 5 chu kỳ = 7.5 tiếng ngủ thật (+ 15–30p lim dim = ~8 tiếng trên giường).", fontSize = 12.sp)
                    Text("• 4 chu kỳ = 6 tiếng (mốc tối thiểu khi bận tăng ca 12h).", fontSize = 12.sp)
                    Text("🌙 Ca đêm: Ánh sáng mặt trời làm não ngừng tiết Melatonin (hormone ngủ). Về tới nhà nên tắm ấm, ăn nhẹ, kéo rèm kín tối và ngủ ngay.", fontSize = 12.sp)
                }
            },
            confirmButton = { Button(onClick = { showSleepInfo = false }) { Text("Đã hiểu ✓") } }
        )
    }
}

@Composable
private fun Marvel100TitlesAndAvatarsDialog(
    prog: MinhProgress,
    rankStatus: MarvelRankStatus,
    onDismiss: () -> Unit
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val progVer by MinhProgressStore.version.collectAsState()
    var pickingKey by remember { mutableStateOf<String?>(null) }
    var tabIdx by remember { mutableIntStateOf(0) } // 0 = 10 Anh hùng (Đổi ảnh), 1 = 100 Danh hiệu
    var statusMsg by remember { mutableStateOf<String?>(null) }

    val pickSingleImg = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        val key = pickingKey
        if (uri != null && key != null) {
            scope.launch(Dispatchers.IO) {
                val ok = MinhProgressStore.saveAvatarFromUri(ctx, key, uri)
                withContext(Dispatchers.Main) {
                    statusMsg = if (ok) "Đã lưu ảnh đại diện [$key]!" else "Không đọc được ảnh đã chọn."
                }
            }
        }
        pickingKey = null
    }

    val pickZip = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            statusMsg = "Đang giải nén & nén gọn ảnh 320×320..."
            scope.launch(Dispatchers.IO) {
                val res = MinhProgressStore.importAvatarsFromZip(ctx, uri)
                withContext(Dispatchers.Main) {
                    res.onSuccess { n ->
                        statusMsg = if (n > 0) "Đã nạp thành công $n ảnh anh hùng/level từ file ZIP!"
                        else "Không tìm thấy tên file khớp (đặt tên kiểu antman.jpg, ironman.jpg, lv1.jpg...)."
                    }.onFailure { e ->
                        statusMsg = "Lỗi nạp ZIP: ${e.message}"
                    }
                }
            }
        }
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
                // Header
                Row(
                    Modifier.fillMaxWidth().background(Color(rankStatus.hero.colorHex)).padding(horizontal = 10.dp, vertical = 8.dp),
                    Arrangement.SpaceBetween,
                    Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("🏆 100 Danh Hiệu & Hình Marvel", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                        Text("Hiện tại: Lv.${rankStatus.level}/100 • ${rankStatus.title}", color = Color.White.copy(alpha = 0.85f), fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    IconButton(onClick = onDismiss, modifier = Modifier.size(30.dp)) {
                        Icon(Icons.Default.Close, "Đóng", tint = Color.White)
                    }
                }

                Column(Modifier.fillMaxSize().padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    // Công tắc bật/tắt nhãn Marvel + Nút nạp ZIP ảnh hàng loạt
                    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Switch(
                                checked = prog.useMarvelTheme,
                                onCheckedChange = { MinhProgressStore.save(ctx, prog.copy(useMarvelTheme = it)) }
                            )
                            Spacer(Modifier.width(6.dp))
                            Text("Hiển thị tên Marvel", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        }
                        FilledTonalButton(
                            onClick = { pickZip.launch("application/zip") },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                            modifier = Modifier.height(34.dp)
                        ) {
                            Icon(Icons.Default.Backup, null, Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Nạp ZIP ảnh", fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                        }
                    }

                    statusMsg?.let { Text(it, fontSize = 11.5.sp, color = Color(0xFF1565C0), fontWeight = FontWeight.Bold) }

                    // Tab switcher
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = tabIdx == 0,
                            onClick = { tabIdx = 0 },
                            label = { Text("🦸 10 Anh Hùng & Ảnh", fontSize = 12.sp, fontWeight = FontWeight.Bold) },
                            modifier = Modifier.weight(1f)
                        )
                        FilterChip(
                            selected = tabIdx == 1,
                            onClick = { tabIdx = 1 },
                            label = { Text("📜 100 Danh Hiệu (Lv.1–100)", fontSize = 12.sp, fontWeight = FontWeight.Bold) },
                            modifier = Modifier.weight(1f)
                        )
                    }

                    if (tabIdx == 0) {
                        Text(
                            "Mẹo nạp ZIP nhanh: đặt tên ảnh là antman.jpg, hawkeye.jpg, spiderman.jpg, blackpanther.jpg, cap.jpg, hulk.jpg, thor.jpg, strange.jpg, marvel.jpg, ironman.jpg (hoặc lv1.jpg..lv100.jpg). App tự nén gọn 320×320 siêu nhẹ.",
                            fontSize = 10.5.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                            items(MarvelHeroTier.values().toList(), key = { it.key }) { hero ->
                                val path = remember(progVer, hero.key) { MinhProgressStore.resolveExactAvatarPath(ctx, hero.key) }
                                val unlocked = rankStatus.level >= hero.minLevel
                                Card(
                                    shape = RoundedCornerShape(10.dp),
                                    colors = CardDefaults.cardColors(
                                        containerColor = if (rankStatus.hero == hero) Color(hero.colorHex).copy(alpha = 0.14f) else MaterialTheme.colorScheme.surfaceVariant
                                    ),
                                    border = if (rankStatus.hero == hero) BorderStroke(1.2.dp, Color(hero.colorHex)) else null,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(Modifier.fillMaxWidth().padding(10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                        MarvelHeroAvatar(avatarPath = path, hero = hero, sizeDp = 48.dp)
                                        Column(Modifier.weight(1f)) {
                                            Text(
                                                "Lv.${hero.minLevel}–${hero.maxLevel} • ${hero.heroName}",
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 13.sp,
                                                color = Color(hero.colorHex)
                                            )
                                            Text(hero.motto, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            Text(
                                                if (unlocked) "✓ Đã mở khóa" else "🔒 Mở ở Lv.${hero.minLevel}",
                                                fontSize = 10.5.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = if (unlocked) Color(0xFF2E7D32) else Color.Gray
                                            )
                                        }
                                        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                            OutlinedButton(
                                                onClick = {
                                                    pickingKey = hero.key
                                                    pickSingleImg.launch("image/*")
                                                },
                                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                                modifier = Modifier.height(30.dp)
                                            ) {
                                                Text(if (path != null) "Đổi ảnh" else "Chọn ảnh", fontSize = 11.sp)
                                            }
                                            if (path != null) {
                                                Text(
                                                    "Xóa ảnh",
                                                    fontSize = 10.sp,
                                                    color = Color(0xFFC62828),
                                                    modifier = Modifier.clickable { MinhProgressStore.clearAvatar(ctx, hero.key) }
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    } else {
                        LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            items(MinhDecisionEngine.MARVEL_100_TITLES, key = { it.level }) { lvInfo ->
                                val unlocked = rankStatus.level >= lvInfo.level
                                val isCur = rankStatus.level == lvInfo.level
                                val lvPath = remember(progVer, lvInfo.level, lvInfo.hero.key) {
                                    MinhProgressStore.resolveAvatarPath(ctx, lvInfo.level, lvInfo.hero.key)
                                }
                                Card(
                                    shape = RoundedCornerShape(9.dp),
                                    colors = CardDefaults.cardColors(
                                        containerColor = when {
                                            isCur -> Color(lvInfo.hero.colorHex).copy(alpha = 0.16f)
                                            unlocked -> Color(0xFFE8F5E9)
                                            else -> MaterialTheme.colorScheme.surfaceVariant
                                        }
                                    ),
                                    border = if (isCur) BorderStroke(1.2.dp, Color(lvInfo.hero.colorHex)) else null,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        MarvelHeroAvatar(avatarPath = lvPath, hero = lvInfo.hero, sizeDp = 36.dp)
                                        Column(Modifier.weight(1f)) {
                                            Text(
                                                "Lv.${lvInfo.level} • ${if (prog.useMarvelTheme) lvInfo.title else lvInfo.plainTitle}",
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 12.5.sp,
                                                color = if (unlocked) Color(lvInfo.hero.colorHex) else Color.Gray
                                            )
                                            Text(
                                                "${lvInfo.hero.heroName} • Cần ${lvInfo.requiredTotalXp} XP" + if (isCur) " • ★ ĐANG Ở ĐÂY" else "",
                                                fontSize = 10.5.sp,
                                                color = if (isCur) Color(0xFFE65100) else Color.Gray
                                            )
                                        }
                                        IconButton(
                                            onClick = {
                                                pickingKey = "lv${lvInfo.level}"
                                                pickSingleImg.launch("image/*")
                                            },
                                            modifier = Modifier.size(28.dp)
                                        ) {
                                            Icon(Icons.Default.Image, "Đặt ảnh riêng cho Lv.${lvInfo.level}", modifier = Modifier.size(16.dp))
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
}

@Composable
private fun MinhGoalsAndBudgetDialog(
    prog: MinhProgress,
    todaySpent: Long,
    onDismiss: () -> Unit
) {
    val ctx = LocalContext.current
    val monthKey = remember { MinhProgressStore.currentMonthKey() }
    var budgetTxt by remember(prog) { mutableStateOf(prog.dailyBudgetLimitVnd.toString()) }
    var goldChiTxt by remember(prog) { mutableStateOf(prog.goldSavedChi.toString()) }
    var goldCashTxt by remember(prog) { mutableStateOf(prog.goldSavedCashVnd.toString()) }
    var goldPriceTxt by remember(prog) { mutableStateOf(if (prog.goldPricePerChiVnd > 0L) prog.goldPricePerChiVnd.toString() else "") }
    var parentsGoalTxt by remember(prog) { mutableStateOf(prog.parentsMonthlyGoalVnd.toString()) }
    var parentsSent by remember(prog) { mutableStateOf(prog.isParentsSentThisMonth(monthKey)) }
    var bizGoalTxt by remember(prog) { mutableStateOf(prog.businessGoalVnd.toString()) }
    var bizSavedTxt by remember(prog) { mutableStateOf(prog.businessSavedVnd.toString()) }

    val curGoldChi = goldChiTxt.replace(",", ".").toDoubleOrNull() ?: prog.goldSavedChi
    val curGoldCash = DailyDiaryStore.parseMoneyVnd(goldCashTxt)
    val curGoldPrice = DailyDiaryStore.parseMoneyVnd(goldPriceTxt)
    val equivChiFromCash = if (curGoldPrice > 0L) curGoldCash.toDouble() / curGoldPrice.toDouble() else 0.0
    val totalGoldChi = curGoldChi + equivChiFromCash
    val goldProgress = (totalGoldChi / prog.goldGoalChi).toFloat().coerceIn(0f, 1f)

    val curBizGoal = DailyDiaryStore.parseMoneyVnd(bizGoalTxt).coerceAtLeast(1_000_000L)
    val curBizSaved = DailyDiaryStore.parseMoneyVnd(bizSavedTxt)
    val bizProgress = (curBizSaved.toFloat() / curBizGoal.toFloat()).coerceIn(0f, 1f)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("🎯 3 Quỹ Mục Tiêu & Hạn Mức Ngày", fontSize = 16.sp, fontWeight = FontWeight.ExtraBold, color = Color(0xFF1B5E20)) },
        text = {
            Column(
                Modifier.fillMaxWidth().heightIn(max = 440.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Hạn mức ngày
                Card(colors = CardDefaults.cardColors(containerColor = Color(0xFFE8F5E9)), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Text("💰 Hạn mức chi tiêu mỗi ngày", fontWeight = FontWeight.Bold, fontSize = 12.5.sp, color = Color(0xFF1B5E20))
                        Text("Đã chi hôm nay (Nhật ký): ${MinhDecisionEngine.formatVnd(todaySpent)} • Tiền né chi bừa: ${MinhDecisionEngine.formatVnd(prog.temptationSavedTotalVnd)}", fontSize = 11.sp)
                        OutlinedTextField(
                            value = budgetTxt,
                            onValueChange = { budgetTxt = it },
                            label = { Text("Hạn mức ngày (VD: 80k, 80000)", fontSize = 11.sp) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }

                // Quỹ 1: 5 cây vàng cưới bé Thương
                Card(colors = CardDefaults.cardColors(containerColor = Color(0xFFFFF8E1)), border = BorderStroke(0.8.dp, Color(0xFFFFB300)), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Text("💍 1. Quỹ 5 cây vàng cưới bé Thương (${String.format("%.2f", totalGoldChi)} / 50 chỉ)", fontWeight = FontWeight.ExtraBold, fontSize = 12.5.sp, color = Color(0xFFE65100))
                        LinearProgressIndicator(progress = { goldProgress }, color = Color(0xFFFFA000), modifier = Modifier.fillMaxWidth().height(7.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            OutlinedTextField(value = goldChiTxt, onValueChange = { goldChiTxt = it }, label = { Text("Đã có (chỉ)", fontSize = 10.5.sp) }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.weight(1f))
                            OutlinedTextField(value = goldCashTxt, onValueChange = { goldCashTxt = it }, label = { Text("Tiền mặt góp (VD: 2tr)", fontSize = 10.5.sp) }, singleLine = true, modifier = Modifier.weight(1f))
                        }
                        OutlinedTextField(
                            value = goldPriceTxt,
                            onValueChange = { goldPriceTxt = it },
                            label = { Text("Giá 1 chỉ vàng thực tế bạn nhập (tùy chọn)", fontSize = 10.5.sp) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }

                // Quỹ 2: Báo hiếu cha mẹ hàng tháng
                Card(colors = CardDefaults.cardColors(containerColor = Color(0xFFF3E5F5)), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Text("❤️ 2. Quỹ Báo hiếu Cha Mẹ ($monthKey)", fontWeight = FontWeight.ExtraBold, fontSize = 12.5.sp, color = Color(0xFF4A148C))
                        OutlinedTextField(value = parentsGoalTxt, onValueChange = { parentsGoalTxt = it }, label = { Text("Mốc hàng tháng (VD: 2tr, 3tr)", fontSize = 10.5.sp) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = parentsSent, onCheckedChange = { parentsSent = it })
                            Text(if (parentsSent) "✓ Đã gửi báo hiếu tháng $monthKey!" else "Chưa gửi tháng $monthKey", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = if (parentsSent) Color(0xFF2E7D32) else Color(0xFFC62828))
                        }
                    }
                }

                // Quỹ 3: Vốn kinh doanh
                Card(colors = CardDefaults.cardColors(containerColor = Color(0xFFE3F2FD)), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Text("🚀 3. Quỹ Vốn Kinh Doanh (${(bizProgress * 100).toInt()}%)", fontWeight = FontWeight.ExtraBold, fontSize = 12.5.sp, color = Color(0xFF0D47A1))
                        LinearProgressIndicator(progress = { bizProgress }, color = Color(0xFF1565C0), modifier = Modifier.fillMaxWidth().height(7.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            OutlinedTextField(value = bizSavedTxt, onValueChange = { bizSavedTxt = it }, label = { Text("Đã góp (VD: 5tr)", fontSize = 10.5.sp) }, singleLine = true, modifier = Modifier.weight(1f))
                            OutlinedTextField(value = bizGoalTxt, onValueChange = { bizGoalTxt = it }, label = { Text("Mục tiêu (VD: 50tr)", fontSize = 10.5.sp) }, singleLine = true, modifier = Modifier.weight(1f))
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = {
                val parsedBudget = DailyDiaryStore.parseMoneyVnd(budgetTxt).coerceAtLeast(10_000L)
                val parsedParents = DailyDiaryStore.parseMoneyVnd(parentsGoalTxt)
                MinhProgressStore.save(
                    ctx,
                    prog.copy(
                        dailyBudgetLimitVnd = parsedBudget,
                        goldSavedChi = curGoldChi.coerceAtLeast(0.0),
                        goldSavedCashVnd = curGoldCash,
                        goldPricePerChiVnd = curGoldPrice,
                        parentsMonthlyGoalVnd = parsedParents,
                        parentsSentMonthKey = if (parentsSent) monthKey else "",
                        businessGoalVnd = curBizGoal,
                        businessSavedVnd = curBizSaved
                    )
                )
                onDismiss()
            }) { Text("Lưu mục tiêu") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Hủy") } }
    )
}
