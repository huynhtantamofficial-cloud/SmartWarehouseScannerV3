package com.smartwarehouse.scanner.search

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.*

data class DisciplineDayPlan(
    val dayKey: String,
    val dateLabel: String,
    val shiftName: String,
    val sleepHoursTarget: Float = 7.5f,
    val tasks: List<DisciplineTask> = emptyList(),
    val deletedTitles: List<String> = emptyList(),
    val reflection: String = ""
)

data class DisciplineHealthReport(
    val completedCount: Int,
    val totalCount: Int,
    val percent: Int,
    val rankTitle: String,
    val praises: List<String>,
    val warnings: List<String>,
    val todayNetMoney: Long,
    val todaySpentMoney: Long,
    val dailyBudgetLimit: Long,
    val modifiedCount: Int,
    val deletedCount: Int
)


data class SavedDisciplineTemplate(
    val name: String,
    val tasks: List<DisciplineTask>
)

object DailyDisciplineStore {
    private val dbLock = Any()
    private val _version = MutableStateFlow(0)
    val version: StateFlow<Int> = _version.asStateFlow()

    private fun dbFile(ctx: Context) = File(ctx.filesDir, "daily_discipline_db.json")

    fun fmtMin(totalMin: Int): String = MinhDecisionEngine.fmtMin(totalMin)

    const val FREE_MODE_NAME = "✍️ Tự do (Trống)"

    private fun customTasksFile(ctx: Context) = File(ctx.filesDir, "discipline_custom_tasks.json")
    private fun customTemplatesFile(ctx: Context) = File(ctx.filesDir, "discipline_custom_templates.json")

    fun presetNames(): List<String> = listOf(
        FREE_MODE_NAME,
        "Xưởng 07:30–17:30",
        "Xưởng TC 07:30–20:00",
        "Ca 1 (06-14h)",
        "Ca 2 (14-22h)",
        "Ca 3 Đêm 8h (22-06h)",
        "Ca Đêm 12h (20-08h)",
        "Đổi ca Đêm→Ngày",
        "Ngày nghỉ"
    )

    fun generatePresetPlan(presetName: String, nowMs: Long = System.currentTimeMillis()): DisciplineDayPlan {
        val dk = DailyDiaryStore.formatDayKey(nowMs)
        val dl = ship32Fmt(nowMs, "dd/MM/yyyy")
        val tasks = when (presetName) {
            FREE_MODE_NAME -> emptyList()
            "Xưởng 07:30–17:30" -> MinhDecisionEngine.buildFactoryTasks(
                FactoryShiftConfig(startHour = 7, startMin = 30, normalEndHour = 17, normalEndMin = 30, hasOvertime = false)
            )
            "Xưởng TC 07:30–20:00" -> MinhDecisionEngine.buildFactoryTasks(
                FactoryShiftConfig(startHour = 7, startMin = 30, normalEndHour = 17, normalEndMin = 30, hasOvertime = true, overtimeEndHour = 20, overtimeEndMin = 0)
            )
            "Ca 1 (06-14h)" -> listOf(
                DisciplineTask(timeLabel = "04:45 - 05:15", title = "Thức dậy, đánh răng rửa mặt, uống nước ấm (30p)", category = DisciplineCategory.HEALTH),
                DisciplineTask(timeLabel = "05:15 - 05:25", title = "Mua đồ ăn sáng mang đi (≤35k) + mang bình nước lọc", category = DisciplineCategory.HEALTH),
                DisciplineTask(timeLabel = "05:30 - 06:00", title = "Chạy xe tới cty, ăn sáng & bấm thẻ đúng 06:00", category = DisciplineCategory.WORK),
                DisciplineTask(timeLabel = "06:00 - 14:00", title = "Làm việc Ca 1 (6h sáng - 14h chiều)", category = DisciplineCategory.WORK),
                DisciplineTask(timeLabel = "14:20 - 14:50", title = "Về nhà: cất dép, dọn phòng 5p, giặt đồ nếu đầy sọt & tắm", category = DisciplineCategory.HEALTH),
                DisciplineTask(timeLabel = "15:15 - 15:35", title = "Chợp mắt 20p phục hồi năng lượng", category = DisciplineCategory.SLEEP),
                DisciplineTask(timeLabel = "18:00 - 18:30", title = "Ăn tối lành mạnh (≤35k) + vận động nhẹ 15p", category = DisciplineCategory.HEALTH),
                DisciplineTask(timeLabel = "19:00 - 21:00", title = "Giải trí thoải mái (Game / TikTok / Phim)", category = DisciplineCategory.FUN),
                DisciplineTask(timeLabel = "21:15", title = "Đi ngủ sớm đủ 5 chu kỳ (7.5h cho Ca 1 ngày mai)", category = DisciplineCategory.SLEEP)
            )
            "Ca 2 (14-22h)" -> listOf(
                DisciplineTask(timeLabel = "08:00 - 08:30", title = "Thức dậy, vệ sinh cá nhân, uống nước lọc & đón nắng sáng", category = DisciplineCategory.HEALTH),
                DisciplineTask(timeLabel = "09:00 - 09:30", title = "Dọn phòng gọn gàng, giặt/phơi đồ (không để dồn tuần)", category = DisciplineCategory.HEALTH),
                DisciplineTask(timeLabel = "10:00 - 12:00", title = "Giải trí / Việc cá nhân buổi sáng", category = DisciplineCategory.FUN),
                DisciplineTask(timeLabel = "12:15 - 13:15", title = "Ăn trưa đủ chất + chuẩn bị bình nước lọc", category = DisciplineCategory.HEALTH),
                DisciplineTask(timeLabel = "13:30 - 14:00", title = "Chạy xe tới cty & bấm thẻ đúng 14:00", category = DisciplineCategory.WORK),
                DisciplineTask(timeLabel = "14:00 - 22:00", title = "Làm việc Ca 2 (14h chiều - 22h đêm)", category = DisciplineCategory.WORK),
                DisciplineTask(timeLabel = "22:20 - 22:50", title = "Về nhà: cất đồ gọn 3p, tắm ấm, ăn nhẹ (né bia/snack)", category = DisciplineCategory.HEALTH),
                DisciplineTask(timeLabel = "23:30", title = "Ngủ sâu phục hồi (đến 07:30 - 08:00 sáng)", category = DisciplineCategory.SLEEP)
            )
            "Ca 3 Đêm 8h (22-06h)" -> listOf(
                DisciplineTask(timeLabel = "06:30 - 07:15", title = "Tan ca về: tắm ấm, ăn cực nhẹ (sữa/chuối), kéo rèm kín tối", category = DisciplineCategory.HEALTH),
                DisciplineTask(timeLabel = "07:30 - 14:30", title = "Ngủ bù khoa học 7 tiếng trong phòng tối yên tĩnh", category = DisciplineCategory.SLEEP),
                DisciplineTask(timeLabel = "15:00 - 15:30", title = "Thức dậy, vệ sinh, dọn phòng 5p / giặt đồ", category = DisciplineCategory.HEALTH),
                DisciplineTask(timeLabel = "17:30 - 18:15", title = "Ăn bữa chính đủ đạm & rau + chuẩn bị bình nước lọc", category = DisciplineCategory.HEALTH),
                DisciplineTask(timeLabel = "18:30 - 20:30", title = "Giải trí (Game / TikTok) + chợp mắt 20p nếu mệt", category = DisciplineCategory.FUN),
                DisciplineTask(timeLabel = "21:30 - 22:00", title = "Chạy xe tới cty & bấm thẻ đúng 22:00", category = DisciplineCategory.WORK),
                DisciplineTask(timeLabel = "22:00 - 06:00", title = "Làm việc Ca 3 (sau 01:00 sáng chỉ uống nước lọc, bỏ cafe)", category = DisciplineCategory.WORK)
            )
            "Ca Đêm 12h (20-08h)" -> listOf(
                DisciplineTask(timeLabel = "08:30 - 09:15", title = "Tan ca về: tắm ấm, ăn nhẹ, tuyệt đối tránh nắng gắt", category = DisciplineCategory.HEALTH),
                DisciplineTask(timeLabel = "09:30 - 16:00", title = "Ngủ bù bắt buộc 6.5 tiếng (che kín ánh sáng)", category = DisciplineCategory.SLEEP),
                DisciplineTask(timeLabel = "16:30 - 17:30", title = "Thức dậy, ăn bữa chính đủ chất, cất đồ gọn 3p", category = DisciplineCategory.HEALTH),
                DisciplineTask(timeLabel = "17:30 - 19:00", title = "Giải trí thư giãn 1.5h trước khi đi làm", category = DisciplineCategory.FUN),
                DisciplineTask(timeLabel = "19:30 - 20:00", title = "Chạy xe tới cty & bấm thẻ đúng 20:00", category = DisciplineCategory.WORK),
                DisciplineTask(timeLabel = "20:00 - 08:00", title = "Làm việc Ca Đêm 12h (sau 03:00 sáng chỉ uống nước lọc)", category = DisciplineCategory.WORK)
            )
            "Đổi ca Đêm→Ngày" -> listOf(
                DisciplineTask(timeLabel = "08:00 - 11:30", title = "Ngủ neo ngắn 3.5 tiếng (KHÔNG ngủ tới chiều để tối dễ ngủ)", category = DisciplineCategory.SLEEP),
                DisciplineTask(timeLabel = "12:00", title = "Thức dậy, ăn trưa đủ chất, ra ngoài đón nắng 15p", category = DisciplineCategory.HEALTH),
                DisciplineTask(timeLabel = "14:00", title = "Dọn dẹp phòng ốc, giặt sạch toàn bộ đồ tuần qua", category = DisciplineCategory.HEALTH),
                DisciplineTask(timeLabel = "16:00 - 20:00", title = "Giải trí thoải mái, đi dạo nhẹ (bỏ cafe sau 13h)", category = DisciplineCategory.FUN),
                DisciplineTask(timeLabel = "22:30", title = "Ngủ sớm để kéo đồng hồ sinh học về lại ban ngày", category = DisciplineCategory.SLEEP)
            )
            else -> listOf(
                DisciplineTask(timeLabel = "07:30", title = "Thức dậy, đánh răng, uống 1 ly nước lọc ấm", category = DisciplineCategory.HEALTH),
                DisciplineTask(timeLabel = "08:30", title = "Ăn sáng lành mạnh (≤35k)", category = DisciplineCategory.HEALTH),
                DisciplineTask(timeLabel = "09:30", title = "Dọn phòng gọn gàng, giặt đồ, bỏ rác sạch sẽ", category = DisciplineCategory.HEALTH),
                DisciplineTask(timeLabel = "14:00 - 17:00", title = "Giải trí / Học hỏi / Việc cá nhân", category = DisciplineCategory.FUN),
                DisciplineTask(timeLabel = "17:30", title = "Vận động nhẹ / Đi bộ 20p cho khỏe người", category = DisciplineCategory.HEALTH),
                DisciplineTask(timeLabel = "19:00", title = "Ăn tối gọn nhẹ (tránh bia/snack/nước ngọt)", category = DisciplineCategory.HEALTH),
                DisciplineTask(timeLabel = "22:30", title = "Đi ngủ đúng giờ đủ 5 chu kỳ (7.5 tiếng)", category = DisciplineCategory.SLEEP)
            )
        }
        val sleepTarget = when (presetName) {
            "Ca Đêm 12h (20-08h)" -> 6.5f
            "Ca 3 Đêm 8h (22-06h)" -> 7.0f
            else -> 7.5f
        }
        return DisciplineDayPlan(
            dayKey = dk,
            dateLabel = dl,
            shiftName = presetName,
            sleepHoursTarget = sleepTarget,
            tasks = tasks
        )
    }

    fun generateCustomShiftPlan(
        startHour: Int,
        startMin: Int,
        endHour: Int,
        endMin: Int,
        hasOvertime: Boolean = false,
        otEndHour: Int = 20,
        otEndMin: Int = 0,
        nowMs: Long = System.currentTimeMillis()
    ): DisciplineDayPlan {
        val dk = DailyDiaryStore.formatDayKey(nowMs)
        val dl = ship32Fmt(nowMs, "dd/MM/yyyy")
        val sMin = startHour * 60 + startMin
        val eMin = endHour * 60 + endMin
        val durMin = if (eMin > sMin) eMin - sMin else (1440 - sMin + eMin)
        val isNight = startHour >= 19 || startHour < 5 || eMin <= sMin
        val shiftLabel = if (hasOvertime && !isNight) {
            "Tự chọn (${fmtMin(sMin)}–${fmtMin(otEndHour * 60 + otEndMin)} TC)"
        } else {
            "Tự chọn (${fmtMin(sMin)}–${fmtMin(eMin)})"
        }

        val tasks = if (isNight) {
            val sleepStart = eMin + 60
            val sleepDur = if (durMin >= 660) 390 else 420
            val wakeMin = sleepStart + sleepDur
            val dinnerMin = wakeMin + 90
            val funStart = dinnerMin + 45
            val funEnd = sMin - 75
            listOf(
                DisciplineTask(timeLabel = fmtMin(eMin + 30), title = "Tan ca về: tắm ấm, ăn nhẹ, kéo rèm tối tránh nắng", category = DisciplineCategory.HEALTH),
                DisciplineTask(timeLabel = "${fmtMin(sleepStart)} - ${fmtMin(wakeMin)}", title = "Ngủ bù khoa học ${sleepDur / 60f} tiếng trong phòng tối", category = DisciplineCategory.SLEEP),
                DisciplineTask(timeLabel = fmtMin(wakeMin + 20), title = "Thức dậy, vệ sinh cá nhân, dọn phòng 5p", category = DisciplineCategory.HEALTH),
                DisciplineTask(timeLabel = fmtMin(dinnerMin), title = "Ăn bữa chính đủ chất + chuẩn bị bình nước lọc", category = DisciplineCategory.HEALTH),
                DisciplineTask(timeLabel = "${fmtMin(funStart)} - ${fmtMin(funEnd)}", title = "Giải trí thoải mái trước khi vào ca", category = DisciplineCategory.FUN),
                DisciplineTask(timeLabel = "${fmtMin(sMin - 30)} - ${fmtMin(sMin)}", title = "Chạy xe tới cty & bấm thẻ đúng ${fmtMin(sMin)}", category = DisciplineCategory.WORK),
                DisciplineTask(timeLabel = "${fmtMin(sMin)} - ${fmtMin(eMin)}", title = "Làm việc $shiftLabel (5h cuối ca bỏ cafe, chỉ uống nước lọc)", category = DisciplineCategory.WORK)
            )
        } else {
            MinhDecisionEngine.buildFactoryTasks(
                FactoryShiftConfig(
                    startHour = startHour,
                    startMin = startMin,
                    normalEndHour = endHour,
                    normalEndMin = endMin,
                    hasOvertime = hasOvertime,
                    overtimeEndHour = otEndHour,
                    overtimeEndMin = otEndMin
                )
            )
        }
        return DisciplineDayPlan(
            dayKey = dk,
            dateLabel = dl,
            shiftName = shiftLabel,
            sleepHoursTarget = if (isNight && durMin >= 660) 6.5f else 7.5f,
            tasks = tasks
        )
    }

    fun loadAll(ctx: Context): List<DisciplineDayPlan> = synchronized(dbLock) {
        runCatching {
            val f = dbFile(ctx)
            if (!f.exists()) return emptyList()
            val arr = JSONArray(f.readText())
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                val tArr = o.optJSONArray("tasks") ?: JSONArray()
                val tasks = (0 until tArr.length()).map { j ->
                    val to = tArr.getJSONObject(j)
                    val cat = runCatching { DisciplineCategory.valueOf(to.optString("category", "HEALTH")) }
                        .getOrDefault(DisciplineCategory.HEALTH)
                    DisciplineTask(
                        id = to.optString("id").ifBlank { UUID.randomUUID().toString() },
                        timeLabel = to.optString("timeLabel", ""),
                        title = to.optString("title", ""),
                        category = cat,
                        isDone = to.optBoolean("isDone", false),
                        signedAtLabel = to.optString("signedAtLabel", ""),
                        actualNote = to.optString("actualNote", ""),
                        isModified = to.optBoolean("isModified", false)
                    )
                }
                val dArr = o.optJSONArray("deletedTitles") ?: JSONArray()
                val delList = (0 until dArr.length()).mapNotNull { j -> dArr.optString(j).ifBlank { null } }
                DisciplineDayPlan(
                    dayKey = o.optString("dayKey", ""),
                    dateLabel = o.optString("dateLabel", ""),
                    shiftName = o.optString("shiftName", "Ngày nghỉ"),
                    sleepHoursTarget = o.optDouble("sleepHoursTarget", 7.5).toFloat(),
                    tasks = tasks,
                    deletedTitles = delList,
                    reflection = o.optString("reflection", "")
                )
            }
        }.getOrDefault(emptyList())
    }

    fun saveAll(ctx: Context, plans: List<DisciplineDayPlan>) {
        synchronized(dbLock) {
            val arr = JSONArray()
            plans.forEach { p ->
                val tArr = JSONArray()
                p.tasks.forEach { t ->
                    tArr.put(
                        JSONObject()
                            .put("id", t.id)
                            .put("timeLabel", t.timeLabel)
                            .put("title", t.title)
                            .put("category", t.category.name)
                            .put("isDone", t.isDone)
                            .put("signedAtLabel", t.signedAtLabel)
                            .put("actualNote", t.actualNote)
                            .put("isModified", t.isModified)
                    )
                }
                arr.put(
                    JSONObject()
                        .put("dayKey", p.dayKey)
                        .put("dateLabel", p.dateLabel)
                        .put("shiftName", p.shiftName)
                        .put("sleepHoursTarget", p.sleepHoursTarget.toDouble())
                        .put("tasks", tArr)
                        .put("deletedTitles", JSONArray(p.deletedTitles))
                        .put("reflection", p.reflection)
                )
            }
            dbFile(ctx).writeText(arr.toString())
        }
        _version.value = _version.value + 1
    }

    fun getOrCreateToday(ctx: Context): DisciplineDayPlan {
        val todayKey = DailyDiaryStore.formatDayKey(System.currentTimeMillis())
        val all = loadAll(ctx)
        val existing = all.firstOrNull { it.dayKey == todayKey }
        if (existing != null) return existing
        val created = generatePresetPlan(FREE_MODE_NAME)
        saveAll(ctx, listOf(created) + all)
        return created
    }

    fun upsertPlan(ctx: Context, plan: DisciplineDayPlan) {
        val all = loadAll(ctx).filterNot { it.dayKey == plan.dayKey }
        saveAll(ctx, listOf(plan) + all)
    }

    fun todayExpenseTotalVnd(ctx: Context, dayKey: String): Long {
        val diarySpent = DailyDiaryStore.loadAll(ctx)
            .filter { it.dayKey == dayKey && !it.isIncome }
            .sumOf { it.expenseAmount }
        val standaloneSpent = PersonalExpenseStore.dayStandaloneExpenseVnd(ctx, dayKey)
        return diarySpent + standaloneSpent
    }

    fun evaluateDay(ctx: Context, plan: DisciplineDayPlan): DisciplineHealthReport {
        val total = plan.tasks.size
        val done = plan.tasks.count { it.isDone }
        val pct = if (total == 0) 0 else (done * 100) / total
        val rank = when {
            pct >= 90 -> "Hạng S — Kim Cương 💎"
            pct >= 75 -> "Hạng A — Vàng 🏆"
            pct >= 50 -> "Hạng B — Bạc 🥈"
            else -> "Hạng C — Cần Cố Gắng 💪"
        }

        val prog = MinhProgressStore.load(ctx)
        val diaryToday = DailyDiaryStore.loadAll(ctx).filter { it.dayKey == plan.dayKey }
        val expToday = PersonalExpenseStore.loadAll(ctx).filter { it.dayKey == plan.dayKey }
        val todayNet = diaryToday.sumOf { it.signedAmount() } + expToday.sumOf { it.signedAmount() }
        val todaySpent = diaryToday.filter { !it.isIncome }.sumOf { it.expenseAmount } +
            expToday.filter { !it.isIncome }.sumOf { it.amountVnd }

        val allTextBlob = buildString {
            plan.tasks.forEach { append(" ").append(it.title).append(" ").append(it.actualNote) }
            diaryToday.forEach { append(" ").append(it.issueNote) }
            expToday.forEach { append(" ").append(it.reason) }
            append(" ").append(plan.reflection)
        }.lowercase()

        val praises = mutableListOf<String>()
        val warnings = mutableListOf<String>()

        val sleepTasks = plan.tasks.filter { it.category == DisciplineCategory.SLEEP }
        if (sleepTasks.isNotEmpty() && sleepTasks.all { it.isDone }) {
            praises += "Giấc ngủ chuẩn khoa học: Não bộ đã dọn sạch độc tố và phục hồi trí nhớ tối ưu."
        } else if (sleepTasks.isNotEmpty() && sleepTasks.none { it.isDone }) {
            warnings += "Chưa hoàn thành mục Ngủ đúng giờ: Thiếu ngủ làm tăng hormone thèm ăn, giảm đề kháng và dễ cáu gắt."
        }

        val doneHealth = plan.tasks.count { it.category == DisciplineCategory.HEALTH && it.isDone }
        if (doneHealth >= 3) {
            praises += "Sống khỏe & Gọn gàng: Bạn đã thắng được cơn lười với $doneHealth thói quen tốt hôm nay."
        }

        val alcoholHits = listOf("bia", "1664", "strongbow", "chill", "rượu", "nhậu").filter { allTextBlob.contains(it) }
        if (alcoholHits.isNotEmpty()) {
            warnings += "Phát hiện đồ uống có cồn (${alcoholHits.joinToString(", ")}): Cồn phá vỡ giấc ngủ sâu (REM), làm gan quá tải và hao hụt quỹ mục tiêu."
        }

        val junkHits = listOf("bim bim", "snack", "trà sữa", "nước ngọt", "sting", "mì gói", "thức khuya").filter { allTextBlob.contains(it) }
        if (junkHits.isNotEmpty()) {
            warnings += "Phát hiện đồ ăn/thói quen kém lành mạnh (${junkHits.joinToString(", ")}): Nhiều đường/chất bảo quản dễ gây mệt mỏi."
        }

        val budgetLimit = prog.dailyBudgetLimitVnd
        if (todaySpent > budgetLimit) {
            warnings += "Chi tiêu hôm nay (${MinhDecisionEngine.formatSignedVnd(-todaySpent)}) vượt hạn mức ${MinhDecisionEngine.formatVnd(budgetLimit)}. Mai siết lại để giữ quỹ 5 cây vàng nhé!"
        } else if (diaryToday.isNotEmpty() || expToday.isNotEmpty()) {
            val kept = budgetLimit - todaySpent
            praises += "Giữ ví xuất sắc: Tiết kiệm được ${MinhDecisionEngine.formatVnd(kept)} dưới hạn mức ngày!"
        }

        if (praises.isEmpty() && pct >= 50) {
            praises += "Bạn đã giữ được nhịp kỷ luật $pct% hôm nay — tiếp tục duy trì để tạo thành phản xạ."
        }

        return DisciplineHealthReport(
            completedCount = done,
            totalCount = total,
            percent = pct,
            rankTitle = rank,
            praises = praises,
            warnings = warnings,
            todayNetMoney = todayNet,
            todaySpentMoney = todaySpent,
            dailyBudgetLimit = budgetLimit,
            modifiedCount = plan.tasks.count { it.isModified },
            deletedCount = plan.deletedTitles.size
        )
    }

    fun buildDailyReportText(ctx: Context, plan: DisciplineDayPlan): String {
        val rep = evaluateDay(ctx, plan)
        val prog = MinhProgressStore.load(ctx)
        val rankStatus = MinhDecisionEngine.resolveLevel(prog.totalXp, prog.useMarvelTheme)
        val diaryToday = DailyDiaryStore.loadAll(ctx).filter { it.dayKey == plan.dayKey }
        val keptToday = rep.dailyBudgetLimit - rep.todaySpentMoney
        return buildString {
            appendLine("=== BÁO CÁO KỶ LUẬT & SỨC KHỎE NGÀY ${plan.dateLabel} (${plan.dayKey}) ===")
            appendLine("Rank: Lv.${rankStatus.level}/100 — ${rankStatus.title} (${rankStatus.hero.heroName}) | XP: ${prog.totalXp} | Streak: ${prog.streakDays} ngày")
            appendLine("Ca làm: ${plan.shiftName} | Mục tiêu ngủ: ${plan.sleepHoursTarget}h")
            appendLine("Kết quả: ${rep.completedCount}/${rep.totalCount} việc (${rep.percent}%) — ${rep.rankTitle}")
            appendLine("Hạn mức chi ngày: ${MinhDecisionEngine.formatVnd(rep.dailyBudgetLimit)} | Đã chi: ${MinhDecisionEngine.formatVnd(rep.todaySpentMoney)} | Giữ được: ${MinhDecisionEngine.formatSignedVnd(keptToday)}")
            appendLine("Tiền né chi bừa tích lũy: ${MinhDecisionEngine.formatVnd(prog.temptationSavedTotalVnd)}")
            appendLine("Quỹ 5 cây vàng: ${prog.goldSavedChi}/${prog.goldGoalChi} chỉ + ${MinhDecisionEngine.formatVnd(prog.goldSavedCashVnd)} | Báo hiếu tháng này: ${if (prog.isParentsSentThisMonth(MinhProgressStore.currentMonthKey())) "Đã gửi" else "Chưa gửi"} | Vốn KD: ${MinhDecisionEngine.formatVnd(prog.businessSavedVnd)}/${MinhDecisionEngine.formatVnd(prog.businessGoalVnd)}")
            appendLine()
            appendLine("1. CHI TIẾT CHECKLIST ĐÃ KÝ:")
            plan.tasks.forEachIndexed { i, t ->
                val st = if (t.isDone) "[✓ Ký lúc ${t.signedAtLabel.ifBlank { "--:--" }}]" else "[✗ Chưa làm]"
                val mod = if (t.isModified) " (Đã sửa)" else ""
                appendLine("  ${i + 1}. ${t.timeLabel} | ${t.title} $st$mod")
                if (t.actualNote.isNotBlank()) appendLine("     -> Thực tế: ${t.actualNote}")
            }
            if (plan.deletedTitles.isNotEmpty()) {
                appendLine()
                appendLine("2. CÁC VIỆC ĐÃ XÓA KHỎI LỊCH GỢI Ý (${plan.deletedTitles.size}):")
                plan.deletedTitles.forEach { appendLine("  - $it") }
            }
            val expTodayList = PersonalExpenseStore.loadAll(ctx).filter { it.dayKey == plan.dayKey }
            if (diaryToday.isNotEmpty() || expTodayList.isNotEmpty()) {
                appendLine()
                appendLine("3. CHI TIÊU & THU NHẬP TRONG NGÀY (CHI TIÊU RIÊNG + NHẬT KÝ):")
                expTodayList.forEach { e ->
                    val locTag = if (e.location.isNotBlank()) " @ ${e.location}" else ""
                    appendLine("  - ${WeeklyExpenseXlsxExporter.formatFullDateCell(e.timestampMs)}: ${e.reason}$locTag | ${MinhDecisionEngine.formatSignedVnd(e.signedAmount())}")
                }
                diaryToday.forEach { d ->
                    appendLine("  - ${d.timeLabel} (Nhật ký): ${d.issueNote.ifBlank { "(Không ghi chú)" }} | ${DailyDiaryStore.formatSignedMoneyVnd(d.signedAmount())}")
                }
            }
            if (prog.todayLogsDayKey == plan.dayKey && prog.todayLogs.isNotEmpty()) {
                appendLine()
                appendLine("4. NHẬT KÝ SỰ KIỆN & ĐIỂM XP (ĐÁ THỜI GIAN):")
                prog.todayLogs.forEach { appendLine("  - $it") }
            }
            appendLine()
            appendLine("5. ĐÁNH GIÁ SỨC KHỎE HIỆN TẠI:")
            rep.praises.forEach { appendLine("  [+] $it") }
            rep.warnings.forEach { appendLine("  [!] $it") }
            if (plan.reflection.isNotBlank()) {
                appendLine()
                appendLine("6. GHI CHÚ CUỐI NGÀY CỦA TÔI:")
                appendLine("  ${plan.reflection}")
            }
        }
    }

    fun exportReportFile(ctx: Context, plan: DisciplineDayPlan): Result<String> = runCatching {
        val text = buildDailyReportText(ctx, plan)
        val fileName = "BaoCao_${plan.dayKey}.txt"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val cv = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                put(MediaStore.Downloads.MIME_TYPE, "text/plain")
                put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/${DailyDiaryStore.PUBLIC_ROOT_FOLDER}")
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val r = ctx.contentResolver
            val uri = r.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv) ?: error("Không tạo được file báo cáo")
            r.openOutputStream(uri)?.use { it.write(text.toByteArray(Charsets.UTF_8)) }
            cv.clear()
            cv.put(MediaStore.Downloads.IS_PENDING, 0)
            r.update(uri, cv, null, null)
            "Download/${DailyDiaryStore.PUBLIC_ROOT_FOLDER}/$fileName"
        } else {
            @Suppress("DEPRECATION")
            val dir = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                DailyDiaryStore.PUBLIC_ROOT_FOLDER
            ).apply { mkdirs() }
            val out = File(dir, fileName)
            out.writeText(text, Charsets.UTF_8)
            out.absolutePath
        }
    }


    fun loadRecentTaskTitles(ctx: Context): List<String> = synchronized(dbLock) {
        runCatching {
            val f = customTasksFile(ctx)
            if (!f.exists()) return emptyList()
            val arr = JSONArray(f.readText())
            (0 until arr.length()).mapNotNull { arr.optString(it).trim().ifBlank { null } }
        }.getOrDefault(emptyList())
    }

    fun rememberTaskTitle(ctx: Context, title: String) {
        val clean = title.trim()
        if (clean.length < 2) return
        synchronized(dbLock) {
            val cur = runCatching {
                val f = customTasksFile(ctx)
                if (!f.exists()) emptyList()
                else {
                    val arr = JSONArray(f.readText())
                    (0 until arr.length()).mapNotNull { arr.optString(it).trim().ifBlank { null } }
                }
            }.getOrDefault(emptyList())
            val next = (listOf(clean) + cur.filterNot { it.equals(clean, ignoreCase = true) }).take(60)
            customTasksFile(ctx).writeText(JSONArray(next).toString())
        }
        _version.value = _version.value + 1
    }

    fun loadCustomTemplates(ctx: Context): List<SavedDisciplineTemplate> = synchronized(dbLock) {
        runCatching {
            val f = customTemplatesFile(ctx)
            if (!f.exists()) return emptyList()
            val arr = JSONArray(f.readText())
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                val name = o.optString("name", "").trim()
                if (name.isBlank()) return@mapNotNull null
                val tArr = o.optJSONArray("tasks") ?: JSONArray()
                val tasks = (0 until tArr.length()).map { j ->
                    val to = tArr.getJSONObject(j)
                    val cat = runCatching { DisciplineCategory.valueOf(to.optString("category", "HEALTH")) }
                        .getOrDefault(DisciplineCategory.HEALTH)
                    DisciplineTask(
                        timeLabel = to.optString("timeLabel", ""),
                        title = to.optString("title", ""),
                        category = cat
                    )
                }
                SavedDisciplineTemplate(name = name, tasks = tasks)
            }
        }.getOrDefault(emptyList())
    }

    fun saveTodayAsTemplate(ctx: Context, templateName: String, plan: DisciplineDayPlan): Boolean {
        val cleanName = templateName.trim()
        if (cleanName.isBlank() || plan.tasks.isEmpty()) return false
        val tpl = SavedDisciplineTemplate(
            name = cleanName,
            tasks = plan.tasks.map { t ->
                DisciplineTask(timeLabel = t.timeLabel, title = t.title, category = t.category)
            }
        )
        synchronized(dbLock) {
            val cur = runCatching {
                val f = customTemplatesFile(ctx)
                if (!f.exists()) emptyList()
                else {
                    val arr = JSONArray(f.readText())
                    (0 until arr.length()).mapNotNull { i ->
                        val o = arr.optJSONObject(i) ?: return@mapNotNull null
                        val nm = o.optString("name", "").trim()
                        if (nm.isBlank() || nm.equals(cleanName, ignoreCase = true)) return@mapNotNull null
                        val tArr = o.optJSONArray("tasks") ?: JSONArray()
                        val ts = (0 until tArr.length()).map { j ->
                            val to = tArr.getJSONObject(j)
                            val cat = runCatching { DisciplineCategory.valueOf(to.optString("category", "HEALTH")) }.getOrDefault(DisciplineCategory.HEALTH)
                            DisciplineTask(timeLabel = to.optString("timeLabel", ""), title = to.optString("title", ""), category = cat)
                        }
                        SavedDisciplineTemplate(nm, ts)
                    }
                }
            }.getOrDefault(emptyList())
            val next = (listOf(tpl) + cur).take(15)
            val arr = JSONArray()
            next.forEach { item ->
                val tArr = JSONArray()
                item.tasks.forEach { t ->
                    tArr.put(JSONObject().put("timeLabel", t.timeLabel).put("title", t.title).put("category", t.category.name))
                }
                arr.put(JSONObject().put("name", item.name).put("tasks", tArr))
            }
            customTemplatesFile(ctx).writeText(arr.toString())
        }
        _version.value = _version.value + 1
        return true
    }

    fun deleteCustomTemplate(ctx: Context, templateName: String) {
        val next = loadCustomTemplates(ctx).filterNot { it.name.equals(templateName, ignoreCase = true) }
        synchronized(dbLock) {
            val arr = JSONArray()
            next.forEach { item ->
                val tArr = JSONArray()
                item.tasks.forEach { t ->
                    tArr.put(JSONObject().put("timeLabel", t.timeLabel).put("title", t.title).put("category", t.category.name))
                }
                arr.put(JSONObject().put("name", item.name).put("tasks", tArr))
            }
            customTemplatesFile(ctx).writeText(arr.toString())
        }
        _version.value = _version.value + 1
    }

    fun applyCustomTemplate(tpl: SavedDisciplineTemplate, nowMs: Long = System.currentTimeMillis()): DisciplineDayPlan {
        val dk = DailyDiaryStore.formatDayKey(nowMs)
        val dl = ship32Fmt(nowMs, "dd/MM/yyyy")
        return DisciplineDayPlan(
            dayKey = dk,
            dateLabel = dl,
            shiftName = "⭐ ${tpl.name}",
            sleepHoursTarget = 7.5f,
            tasks = tpl.tasks.map { t ->
                DisciplineTask(timeLabel = t.timeLabel, title = t.title, category = t.category)
            }
        )
    }

    fun bumpVersion() {
        _version.value = _version.value + 1
    }
}
