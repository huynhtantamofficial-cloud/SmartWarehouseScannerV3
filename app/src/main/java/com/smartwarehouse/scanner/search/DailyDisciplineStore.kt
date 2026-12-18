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

enum class DisciplineCategory(val label: String, val colorHex: Long) {
    SLEEP("Giấc ngủ", 0xFF1565C0),
    WORK("Công việc", 0xFF455A64),
    HEALTH("Kỷ luật & Khỏe", 0xFF2E7D32),
    FUN("Giải trí", 0xFF6A1B9A)
}

data class DisciplineTask(
    val id: String = UUID.randomUUID().toString(),
    val timeLabel: String,
    val title: String,
    val category: DisciplineCategory = DisciplineCategory.HEALTH,
    val isDone: Boolean = false,
    val signedAtLabel: String = "",
    val actualNote: String = "",
    val isModified: Boolean = false
)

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
    val modifiedCount: Int,
    val deletedCount: Int
)

object DailyDisciplineStore {
    private val dbLock = Any()
    private val _version = MutableStateFlow(0)
    val version: StateFlow<Int> = _version.asStateFlow()

    private fun dbFile(ctx: Context) = File(ctx.filesDir, "daily_discipline_db.json")

    fun fmtMin(totalMin: Int): String {
        val m = ((totalMin % 1440) + 1440) % 1440
        val hh = m / 60
        val mm = m % 60
        return String.format(Locale.US, "%02d:%02d", hh, mm)
    }

    fun presetNames(): List<String> = listOf(
        "Ca ngày 8h (08-17h)",
        "Ca ngày 12h (08-20h)",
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
            "Ca ngày 8h (08-17h)" -> listOf(
                DisciplineTask(timeLabel = "06:30", title = "Thức dậy, đánh răng, uống 1 ly nước lọc ấm", category = DisciplineCategory.HEALTH),
                DisciplineTask(timeLabel = "07:00", title = "Chuẩn bị bình nước lọc mang theo + Ăn sáng (≤35k)", category = DisciplineCategory.HEALTH),
                DisciplineTask(timeLabel = "08:00 - 17:00", title = "Làm việc Ca ngày 8h (tập trung, uống đủ nước)", category = DisciplineCategory.WORK),
                DisciplineTask(timeLabel = "17:30", title = "Về nhà: cất dép, bỏ đồ bẩn vào sọt, dọn bàn 5 phút", category = DisciplineCategory.HEALTH),
                DisciplineTask(timeLabel = "18:00", title = "Tắm rửa + Ăn tối lành mạnh (≤35k, hạn chế đồ chiên/bia)", category = DisciplineCategory.HEALTH),
                DisciplineTask(timeLabel = "19:30 - 22:30", title = "Giải trí thoải mái (Game / TikTok / Phim)", category = DisciplineCategory.FUN),
                DisciplineTask(timeLabel = "23:00", title = "Tắt điện thoại & Đi ngủ đủ 7.5 tiếng (5 chu kỳ)", category = DisciplineCategory.SLEEP)
            )
            "Ca ngày 12h (08-20h)" -> listOf(
                DisciplineTask(timeLabel = "06:30", title = "Thức dậy, vệ sinh cá nhân, uống nước lọc", category = DisciplineCategory.HEALTH),
                DisciplineTask(timeLabel = "07:00", title = "Mang bình nước lọc + Ăn sáng đủ chất (≤35k)", category = DisciplineCategory.HEALTH),
                DisciplineTask(timeLabel = "08:00 - 20:00", title = "Làm việc Ca 12h (tăng ca — giữ sức, uống nước đều)", category = DisciplineCategory.WORK),
                DisciplineTask(timeLabel = "20:30", title = "Về nhà: cất đồ gọn 3 phút, tắm ấm, ăn tối nhẹ", category = DisciplineCategory.HEALTH),
                DisciplineTask(timeLabel = "21:30 - 22:45", title = "Giải trí thư giãn 1h15 (không uống bia/nước ngọt)", category = DisciplineCategory.FUN),
                DisciplineTask(timeLabel = "23:00", title = "Ngủ sâu phục hồi cơ thể (7.5 tiếng)", category = DisciplineCategory.SLEEP)
            )
            "Ca 1 (06-14h)" -> listOf(
                DisciplineTask(timeLabel = "05:00", title = "Thức dậy, đánh răng rửa mặt, uống nước ấm", category = DisciplineCategory.HEALTH),
                DisciplineTask(timeLabel = "05:20", title = "Mang bình nước lọc + Ăn sáng gọn (≤35k)", category = DisciplineCategory.HEALTH),
                DisciplineTask(timeLabel = "06:00 - 14:00", title = "Làm việc Ca 1 (6h sáng - 14h chiều)", category = DisciplineCategory.WORK),
                DisciplineTask(timeLabel = "14:30", title = "Về nhà: dọn phòng 5 phút, giặt đồ nếu đầy sọt", category = DisciplineCategory.HEALTH),
                DisciplineTask(timeLabel = "15:30", title = "Chợp mắt 20 phút phục hồi năng lượng", category = DisciplineCategory.SLEEP),
                DisciplineTask(timeLabel = "18:00", title = "Ăn tối lành mạnh (≤35k) + Đi bộ/giãn cơ 15 phút", category = DisciplineCategory.HEALTH),
                DisciplineTask(timeLabel = "19:30 - 21:15", title = "Giải trí (Game / TikTok / Xem phim)", category = DisciplineCategory.FUN),
                DisciplineTask(timeLabel = "21:30", title = "Đi ngủ sớm để đủ 7.5 tiếng cho Ca 1 ngày mai", category = DisciplineCategory.SLEEP)
            )
            "Ca 2 (14-22h)" -> listOf(
                DisciplineTask(timeLabel = "08:00", title = "Thức dậy, vệ sinh cá nhân, mở cửa đón nắng sáng", category = DisciplineCategory.HEALTH),
                DisciplineTask(timeLabel = "09:00", title = "Dọn phòng gọn gàng, giặt/phơi đồ (không để dồn tuần)", category = DisciplineCategory.HEALTH),
                DisciplineTask(timeLabel = "11:00", title = "Giải trí buổi trưa (Game / TikTok / Việc cá nhân)", category = DisciplineCategory.FUN),
                DisciplineTask(timeLabel = "12:30", title = "Ăn trưa đủ chất + Chuẩn bị bình nước lọc", category = DisciplineCategory.HEALTH),
                DisciplineTask(timeLabel = "14:00 - 22:00", title = "Làm việc Ca 2 (14h chiều - 22h đêm)", category = DisciplineCategory.WORK),
                DisciplineTask(timeLabel = "22:30", title = "Về nhà: cất đồ gọn, tắm ấm, ăn nhẹ (tránh bia/đồ dầu)", category = DisciplineCategory.HEALTH),
                DisciplineTask(timeLabel = "23:30", title = "Ngủ sâu phục hồi (đến 07:30 - 08:00 sáng)", category = DisciplineCategory.SLEEP)
            )
            "Ca 3 Đêm 8h (22-06h)" -> listOf(
                DisciplineTask(timeLabel = "07:00", title = "Tan ca về: tắm ấm, ăn cực nhẹ (sữa/chuối), kéo rèm tối", category = DisciplineCategory.HEALTH),
                DisciplineTask(timeLabel = "07:30 - 14:30", title = "Ngủ bù khoa học 7 tiếng trong phòng tối yên tĩnh", category = DisciplineCategory.SLEEP),
                DisciplineTask(timeLabel = "15:00", title = "Thức dậy, vệ sinh, dọn phòng 5 phút / giặt đồ", category = DisciplineCategory.HEALTH),
                DisciplineTask(timeLabel = "17:30", title = "Ăn bữa chính đủ đạm & rau + Chuẩn bị bình nước lọc", category = DisciplineCategory.HEALTH),
                DisciplineTask(timeLabel = "18:30 - 20:30", title = "Giải trí (Game / TikTok) + Chợp mắt 20p nếu mệt", category = DisciplineCategory.FUN),
                DisciplineTask(timeLabel = "22:00 - 06:00", title = "Làm việc Ca 3 (sau 01:00 sáng chỉ uống nước lọc, bỏ cafe)", category = DisciplineCategory.WORK)
            )
            "Ca Đêm 12h (20-08h)" -> listOf(
                DisciplineTask(timeLabel = "08:45", title = "Tan ca về: tắm ấm, ăn nhẹ, tuyệt đối tránh nắng gắt", category = DisciplineCategory.HEALTH),
                DisciplineTask(timeLabel = "09:30 - 16:00", title = "Ngủ bù bắt buộc 6.5 tiếng (che kín ánh sáng)", category = DisciplineCategory.SLEEP),
                DisciplineTask(timeLabel = "16:30", title = "Thức dậy, ăn bữa chính đủ chất, cất đồ gọn 3 phút", category = DisciplineCategory.HEALTH),
                DisciplineTask(timeLabel = "17:30 - 18:45", title = "Giải trí thư giãn 1h15 trước khi đi làm", category = DisciplineCategory.FUN),
                DisciplineTask(timeLabel = "20:00 - 08:00", title = "Làm việc Ca Đêm 12h (sau 03:00 sáng chỉ uống nước lọc)", category = DisciplineCategory.WORK)
            )
            "Đổi ca Đêm→Ngày" -> listOf(
                DisciplineTask(timeLabel = "08:00 - 11:30", title = "Ngủ ngắn 3.5 tiếng (KHÔNG ngủ tới chiều để tối dễ ngủ)", category = DisciplineCategory.SLEEP),
                DisciplineTask(timeLabel = "12:00", title = "Thức dậy, ăn trưa đủ chất, ra ngoài đón nắng 15 phút", category = DisciplineCategory.HEALTH),
                DisciplineTask(timeLabel = "14:00", title = "Dọn dẹp phòng ốc, giặt sạch toàn bộ đồ tuần qua", category = DisciplineCategory.HEALTH),
                DisciplineTask(timeLabel = "16:00 - 20:00", title = "Giải trí thoải mái, đi dạo nhẹ (không uống cafe chiều)", category = DisciplineCategory.FUN),
                DisciplineTask(timeLabel = "22:30", title = "Ngủ sớm để kéo đồng hồ sinh học về lại ban ngày", category = DisciplineCategory.SLEEP)
            )
            else -> listOf(
                DisciplineTask(timeLabel = "07:30", title = "Thức dậy, đánh răng, uống 1 ly nước lọc ấm", category = DisciplineCategory.HEALTH),
                DisciplineTask(timeLabel = "08:30", title = "Ăn sáng lành mạnh (≤35k)", category = DisciplineCategory.HEALTH),
                DisciplineTask(timeLabel = "09:30", title = "Dọn phòng gọn gàng, giặt đồ, bỏ rác sạch sẽ", category = DisciplineCategory.HEALTH),
                DisciplineTask(timeLabel = "14:00 - 17:00", title = "Giải trí / Học hỏi / Việc cá nhân", category = DisciplineCategory.FUN),
                DisciplineTask(timeLabel = "17:30", title = "Vận động nhẹ / Đi bộ 20 phút cho khỏe người", category = DisciplineCategory.HEALTH),
                DisciplineTask(timeLabel = "19:00", title = "Ăn tối gọn nhẹ (tránh bia/snack/nước ngọt)", category = DisciplineCategory.HEALTH),
                DisciplineTask(timeLabel = "23:00", title = "Đi ngủ đúng giờ (7.5 tiếng)", category = DisciplineCategory.SLEEP)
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

    fun generateCustomShiftPlan(startHour: Int, startMin: Int, endHour: Int, endMin: Int, nowMs: Long = System.currentTimeMillis()): DisciplineDayPlan {
        val dk = DailyDiaryStore.formatDayKey(nowMs)
        val dl = ship32Fmt(nowMs, "dd/MM/yyyy")
        val sMin = startHour * 60 + startMin
        val eMin = endHour * 60 + endMin
        val durMin = if (eMin > sMin) eMin - sMin else (1440 - sMin + eMin)
        val isNight = startHour >= 19 || startHour < 5 || eMin <= sMin
        val shiftLabel = "Tự chọn (${fmtMin(sMin)}–${fmtMin(eMin)})"

        val tasks = if (isNight) {
            val sleepStart = eMin + 60
            val sleepDur = if (durMin >= 660) 390 else 420 // 6.5h nếu ca >=11h, 7h nếu ca ngắn hơn
            val wakeMin = sleepStart + sleepDur
            val dinnerMin = wakeMin + 90
            val funStart = dinnerMin + 45
            val funEnd = (sMin - 75)
            listOf(
                DisciplineTask(timeLabel = fmtMin(eMin + 30), title = "Tan ca về: tắm ấm, ăn nhẹ, kéo rèm tối tránh nắng", category = DisciplineCategory.HEALTH),
                DisciplineTask(timeLabel = "${fmtMin(sleepStart)} - ${fmtMin(wakeMin)}", title = "Ngủ bù khoa học ${sleepDur / 60f} tiếng trong phòng tối", category = DisciplineCategory.SLEEP),
                DisciplineTask(timeLabel = fmtMin(wakeMin + 20), title = "Thức dậy, vệ sinh cá nhân, dọn phòng 5 phút", category = DisciplineCategory.HEALTH),
                DisciplineTask(timeLabel = fmtMin(dinnerMin), title = "Ăn bữa chính đủ chất + Chuẩn bị bình nước lọc", category = DisciplineCategory.HEALTH),
                DisciplineTask(timeLabel = "${fmtMin(funStart)} - ${fmtMin(funEnd)}", title = "Giải trí thoải mái trước khi vào ca", category = DisciplineCategory.FUN),
                DisciplineTask(timeLabel = "${fmtMin(sMin)} - ${fmtMin(eMin)}", title = "Làm việc $shiftLabel (5h cuối ca bỏ cafe, chỉ uống nước lọc)", category = DisciplineCategory.WORK)
            )
        } else {
            val wakeMin = sMin - 75
            val tidyMin = eMin + 30
            val dinnerMin = eMin + 60
            val funStart = eMin + 120
            val sleepStart = wakeMin - 450 // 7.5 tiếng trước giờ dậy
            val funEnd = sleepStart - 30
            listOf(
                DisciplineTask(timeLabel = fmtMin(wakeMin), title = "Thức dậy, đánh răng, uống 1 ly nước lọc ấm", category = DisciplineCategory.HEALTH),
                DisciplineTask(timeLabel = fmtMin(wakeMin + 25), title = "Chuẩn bị bình nước lọc + Ăn sáng (≤35k)", category = DisciplineCategory.HEALTH),
                DisciplineTask(timeLabel = "${fmtMin(sMin)} - ${fmtMin(eMin)}", title = "Làm việc $shiftLabel", category = DisciplineCategory.WORK),
                DisciplineTask(timeLabel = fmtMin(tidyMin), title = "Về nhà: cất dép, bỏ đồ bẩn vào sọt, dọn phòng 5 phút", category = DisciplineCategory.HEALTH),
                DisciplineTask(timeLabel = fmtMin(dinnerMin), title = "Tắm rửa + Ăn tối lành mạnh (≤35k, hạn chế bia/snack)", category = DisciplineCategory.HEALTH),
                DisciplineTask(timeLabel = "${fmtMin(funStart)} - ${fmtMin(funEnd)}", title = "Giải trí thư giãn (Game / TikTok / Phim)", category = DisciplineCategory.FUN),
                DisciplineTask(timeLabel = fmtMin(sleepStart), title = "Tắt điện thoại & Đi ngủ đủ 7.5 tiếng", category = DisciplineCategory.SLEEP)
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
        val created = generatePresetPlan("Ngày nghỉ")
        saveAll(ctx, listOf(created) + all)
        return created
    }

    fun upsertPlan(ctx: Context, plan: DisciplineDayPlan) {
        val all = loadAll(ctx).filterNot { it.dayKey == plan.dayKey }
        saveAll(ctx, listOf(plan) + all)
    }

    fun evaluateDay(ctx: Context, plan: DisciplineDayPlan): DisciplineHealthReport {
        val total = plan.tasks.size
        val done = plan.tasks.count { it.isDone }
        val pct = if (total == 0) 0 else (done * 100) / total
        val rank = when {
            pct >= 90 -> "Hạng Kim Cương 💎"
            pct >= 75 -> "Hạng Vàng 🏆"
            pct >= 50 -> "Hạng Bạc 🥈"
            else -> "Cần Cố Gắng 💪"
        }

        val diaryToday = DailyDiaryStore.loadAll(ctx).filter { it.dayKey == plan.dayKey }
        val todayNet = diaryToday.sumOf { it.signedAmount() }

        val allTextBlob = buildString {
            plan.tasks.forEach { append(" ").append(it.title).append(" ").append(it.actualNote) }
            diaryToday.forEach { append(" ").append(it.issueNote) }
            append(" ").append(plan.reflection)
        }.lowercase()

        val praises = mutableListOf<String>()
        val warnings = mutableListOf<String>()

        // 1. Đánh giá giấc ngủ
        val sleepTasks = plan.tasks.filter { it.category == DisciplineCategory.SLEEP }
        if (sleepTasks.isNotEmpty() && sleepTasks.all { it.isDone }) {
            praises += "Giấc ngủ chuẩn khoa học: Não bộ đã được dọn sạch độc tố và phục hồi trí nhớ tối ưu."
        } else if (sleepTasks.isNotEmpty() && sleepTasks.none { it.isDone }) {
            warnings += "Chưa hoàn thành mục Ngủ đúng giờ: Thiếu ngủ làm tăng hormone thèm ăn, giảm đề kháng và dễ cáu gắt."
        }

        // 2. Đánh giá kỷ luật & dọn dẹp
        val doneHealth = plan.tasks.count { it.category == DisciplineCategory.HEALTH && it.isDone }
        if (doneHealth >= 3) {
            praises += "Sống khỏe & Gọn gàng: Bạn đã thắng được sự lười biếng với $doneHealth thói quen tốt hôm nay."
        }

        // 3. Quét từ khóa đồ uống có cồn / đồ ăn kém lành mạnh (Rule-based AI)
        val alcoholHits = listOf("bia", "1664", "strongbow", "chill", "rượu", "nhậu").filter { allTextBlob.contains(it) }
        if (alcoholHits.isNotEmpty()) {
            warnings += "Phát hiện đồ uống có cồn (${alcoholHits.joinToString(", ")}): Cồn phá vỡ giấc ngủ sâu (REM), làm gan phải làm việc quá tải và hao hụt quỹ mục tiêu."
        }

        val junkHits = listOf("bim bim", "snack", "trà sữa", "nước ngọt", "sting", "mì gói", "thức khuya").filter { allTextBlob.contains(it) }
        if (junkHits.isNotEmpty()) {
            warnings += "Phát hiện thói quen kém lành mạnh (${junkHits.joinToString(", ")}): Nhiều đường/chất bảo quản dễ gây mệt mỏi và tăng gánh nặng cho thận/gan."
        }

        // 4. Đánh giá chi tiêu ngày (hạn mức tham chiếu 80.000đ)
        if (todayNet < -80_000L) {
            warnings += "Chi tiêu hôm nay (${DailyDiaryStore.formatSignedMoneyVnd(todayNet)}) đã vượt mốc tiết kiệm 80.000đ/ngày. Mai siết lại chút để giữ quỹ 5 cây vàng nhé!"
        } else if (todayNet <= 0L && diaryToday.isNotEmpty()) {
            praises += "Kiểm soát chi tiêu tốt (${DailyDiaryStore.formatSignedMoneyVnd(todayNet)}): Đang đi đúng hướng mục tiêu tiết kiệm!"
        }

        if (praises.isEmpty() && pct >= 50) {
            praises += "Bạn đã giữ được nhịp kỷ luật $pct% hôm nay — tiếp tục duy trì để tạo thành thói quen tự nhiên."
        }

        return DisciplineHealthReport(
            completedCount = done,
            totalCount = total,
            percent = pct,
            rankTitle = rank,
            praises = praises,
            warnings = warnings,
            todayNetMoney = todayNet,
            modifiedCount = plan.tasks.count { it.isModified },
            deletedCount = plan.deletedTitles.size
        )
    }

    fun buildDailyReportText(ctx: Context, plan: DisciplineDayPlan): String {
        val rep = evaluateDay(ctx, plan)
        val diaryToday = DailyDiaryStore.loadAll(ctx).filter { it.dayKey == plan.dayKey }
        return buildString {
            appendLine("=== BÁO CÁO KỶ LUẬT & SỨC KHỎE NGÀY ${plan.dateLabel} (${plan.dayKey}) ===")
            appendLine("Ca làm: ${plan.shiftName} | Mục tiêu ngủ: ${plan.sleepHoursTarget}h")
            appendLine("Kết quả: ${rep.completedCount}/${rep.totalCount} việc (${rep.percent}%) — ${rep.rankTitle}")
            appendLine("Tổng Thu/Chi Nhật ký hôm nay: ${DailyDiaryStore.formatSignedMoneyVnd(rep.todayNetMoney)}")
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
            if (diaryToday.isNotEmpty()) {
                appendLine()
                appendLine("3. CHI TIÊU & ĂN UỐNG TỪ NHẬT KÝ ẢNH:")
                diaryToday.forEach { d ->
                    appendLine("  - ${d.timeLabel}: ${d.issueNote.ifBlank { "(Không ghi chú)" }} | ${DailyDiaryStore.formatSignedMoneyVnd(d.signedAmount())}")
                }
            }
            appendLine()
            appendLine("4. ĐÁNH GIÁ SỨC KHỎE HIỆN TẠI:")
            rep.praises.forEach { appendLine("  [+] $it") }
            rep.warnings.forEach { appendLine("  [!] $it") }
            if (plan.reflection.isNotBlank()) {
                appendLine()
                appendLine("5. GHI CHÚ CUỐI NGÀY CỦA TÔI:")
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
}
