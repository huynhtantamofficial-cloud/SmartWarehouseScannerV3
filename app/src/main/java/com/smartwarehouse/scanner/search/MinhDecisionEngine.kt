package com.smartwarehouse.scanner.search

import java.text.Normalizer
import java.util.UUID
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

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

enum class MarvelHeroTier(
    val key: String,
    val heroName: String,
    val shortCode: String,
    val plainTierName: String,
    val minLevel: Int,
    val maxLevel: Int,
    val colorHex: Long,
    val motto: String
) {
    ANT_MAN("antman", "Ant-Man (Scott Lang)", "AM", "Khởi Động Nhỏ", 1, 10, 0xFFB71C1C, "Thắng sự lười từ việc nhỏ 2–5 phút"),
    HAWKEYE("hawkeye", "Hawkeye (Clint Barton)", "HE", "Chuẩn Giờ Giấc", 11, 20, 0xFF4A148C, "Bấm thẻ chuẩn phút, không trễ nhịp"),
    SPIDER_MAN("spiderman", "Spider-Man (Peter Parker)", "SM", "Bắt Nhịp Linh Hoạt", 21, 30, 0xFFC62828, "Nhanh nhẹn giữ cữ sáng tối gọn gàng"),
    BLACK_PANTHER("blackpanther", "Black Panther (T'Challa)", "BP", "Nề Nếp Trầm Ổn", 31, 40, 0xFF283593, "Phòng gọn, đồ sạch, đầu óc nhẹ tênh"),
    CAPTAIN_AMERICA("cap", "Captain America (Steve Rogers)", "CA", "Kỷ Luật Thép", 41, 50, 0xFF1565C0, "Giữ vững hạn mức chi tiêu & thói quen tốt"),
    HULK("hulk", "Hulk (Bruce Banner)", "HK", "Làm Chủ Cảm Xúc", 51, 60, 0xFF2E7D32, "Chế ngự cơn bốc đồng, không mua đồ vô tội vạ"),
    THOR("thor", "Thor Odinson", "TH", "Sức Bền Ca Kíp", 61, 70, 0xFF00695C, "Cân cả ca 12h lẫn ca đêm không gãy chu kỳ ngủ"),
    DOCTOR_STRANGE("strange", "Doctor Strange", "DS", "Bậc Thầy 24 Giờ", 71, 80, 0xFF004D40, "Soi trước biến cố, xoay chuyển mọi tình huống"),
    CAPTAIN_MARVEL("marvel", "Captain Marvel", "CM", "Bứt Tốc Tích Lũy", 81, 90, 0xFFE65100, "Sức khỏe vững, tiền tích lũy tăng đều mỗi tháng"),
    IRON_MAN("ironman", "Iron Man (Tony Stark)", "IM", "Đỉnh Cao Tự Chủ", 91, 100, 0xFFBF360C, "Kỷ luật thành phản xạ, tiến thẳng tới đích đến");

    companion object {
        fun forLevel(level: Int): MarvelHeroTier {
            val lv = level.coerceIn(1, 100)
            return values().firstOrNull { lv in it.minLevel..it.maxLevel } ?: ANT_MAN
        }

        fun matchZipKey(rawName: String): String? {
            val clean = rawName.lowercase()
                .substringAfterLast('/')
                .substringBeforeLast('.')
                .replace(Regex("[^a-z0-9]"), "")
            val lvMatch = Regex("^(?:lv|level)?([1-9][0-9]?|100)$").matchEntire(clean)
            if (lvMatch != null) {
                return "lv${lvMatch.groupValues[1]}"
            }
            return when {
                clean.contains("antman") || clean.contains("scottlang") -> ANT_MAN.key
                clean.contains("hawkeye") || clean.contains("clint") -> HAWKEYE.key
                clean.contains("spider") || clean.contains("peter") -> SPIDER_MAN.key
                clean.contains("panther") || clean.contains("tchalla") -> BLACK_PANTHER.key
                clean.contains("captainamerica") || clean == "cap" || clean.contains("steverogers") -> CAPTAIN_AMERICA.key
                clean.contains("hulk") || clean.contains("banner") -> HULK.key
                clean.contains("thor") || clean.contains("odinson") -> THOR.key
                clean.contains("strange") || clean.contains("doctor") -> DOCTOR_STRANGE.key
                clean.contains("captainmarvel") || clean.contains("caroldanvers") || clean == "marvel" -> CAPTAIN_MARVEL.key
                clean.contains("ironman") || clean.contains("tonystark") || clean == "tony" -> IRON_MAN.key
                else -> null
            }
        }
    }
}

data class MarvelLevelInfo(
    val level: Int,
    val title: String,
    val plainTitle: String,
    val hero: MarvelHeroTier,
    val requiredTotalXp: Int
)

data class MarvelRankStatus(
    val level: Int,
    val title: String,
    val hero: MarvelHeroTier,
    val totalXp: Int,
    val currentLevelFloorXp: Int,
    val nextLevelXp: Int,
    val xpIntoLevel: Int,
    val xpSpanForLevel: Int,
    val progressFraction: Float
)

enum class MinhEvent(val label: String, val shortHint: String, val isNegativeTrigger: Boolean = false) {
    WAKE_LATE("Dậy trễ 15–30p", "Cắt gọn thể dục/đệm để không trễ bấm thẻ"),
    RAIN_OR_TRAFFIC("Mưa / Kẹt xe / Hư xe", "Đẩy giờ đi sớm, đổi sang ăn nhanh gần cổng"),
    SUDDEN_OVERTIME("Đột ngột gọi Tăng ca", "Chèn 30p ăn tính giờ, dời việc nặng sang mai"),
    CANCELLED_OVERTIME("Hủy Tăng ca bất ngờ", "Lấp khoảng trống 2.5h bằng giặt đồ/dọn phòng"),
    TIRED_OR_LAZY("Mệt / Lười (Loki)", "Chia nhỏ việc nhà còn đúng 3 phút chống nản"),
    CRAVING_ALCOHOL_OR_SNACK("Buồn / Thèm bia, snack (Hulk)", "Kích hoạt luật trì hoãn 15p bảo vệ ví & gan"),
    INSOMNIA_LATE_SLEEP("Khó ngủ / Lố giờ ngủ (Thanos)", "Khóa lại mốc 4 chu kỳ (6h) để mai dậy không nhức đầu"),
    SHIFT_SWITCH_NIGHT_TO_DAY("Đổi ca Đêm → Ngày", "Ngủ neo 3.5h sáng + đón nắng để kéo nhịp sinh học"),
    RESISTED_TEMPTATION("Thắng cám dỗ (+35 XP, +55k)", "Kìm được cơn thèm bia/snack buổi tối!"),
    GAVE_IN_ALCOHOL("Lỡ uống bia/cồn (−40 XP)", "Báo trung thực 1664/Strongbow/Chill để mở nước cứu ván", true),
    GAVE_IN_JUNK_FOOD("Lỡ ăn snack/trà sữa (−15 XP)", "Báo trung thực để app cân đối lại bữa sau", true),
    FRIDAY_RESCUE_DONE("Nước Cứu Ván Friday (+50% XP)", "Dừng sớm + uống nước lọc ấm + ngủ đúng giờ")
}

data class FactoryShiftConfig(
    val startHour: Int = 7,
    val startMin: Int = 30,
    val lunchStartHour: Int = 11,
    val lunchStartMin: Int = 0,
    val lunchDurationMin: Int = 60,
    val normalEndHour: Int = 17,
    val normalEndMin: Int = 30,
    val hasOvertime: Boolean = false,
    val overtimeEndHour: Int = 20,
    val overtimeEndMin: Int = 0,
    val overtimeMealPaidMin: Int = 30,
    val commuteMin: Int = 15,
    val prePunchEatMin: Int = 15,
    val buyBreakfastMin: Int = 10,
    val exerciseMin: Int = 15,
    val hygieneMin: Int = 30
)

data class MinhState(
    val nowMinutes: Int = 7 * 60,
    val shiftStartMinutes: Int = 7 * 60 + 30,
    val shiftEndMinutes: Int = 17 * 60 + 30,
    val isNightShift: Boolean = false,
    val hasOvertime: Boolean = false,
    val energyLevel: Int = 75,
    val spentTodayVnd: Long = 0L,
    val dailyBudgetLimitVnd: Long = 80_000L,
    val dirtyRoomDays: Int = 0,
    val sleepHoursTarget: Float = 7.5f,
    val useMarvelTheme: Boolean = true
)

data class MinhDecisionResult(
    val headline: String,
    val bestNextStep: String,
    val reason: String,
    val villainName: String? = null,
    val isPositive: Boolean = true,
    val xpDelta: Int = 0,
    val savedMoneyBonusVnd: Long = 0L,
    val rescueAvailableXp: Int = 0,
    val rescueDesc: String = "",
    val updatedTasks: List<DisciplineTask>? = null,
    val newSleepTarget: Float? = null
)

private data class CandidateBranch(
    val id: String,
    val headline: String,
    val step: String,
    val reason: String,
    val isLateForWork: Boolean,
    val isSafe: Boolean,
    val sleepProtectionScore: Int,
    val budgetProtectionScore: Int,
    val disciplineScore: Int,
    val tasks: List<DisciplineTask>
)


data class ExpenseReasonAnalysis(
    val isAlcohol: Boolean = false,
    val isJunkFood: Boolean = false,
    val isParentsSupport: Boolean = false,
    val matchedKeyword: String = ""
)

object MinhDecisionEngine {

    const val XP_TASK_SMALL = 10
    const val XP_TASK_EXERCISE = 15
    const val XP_TASK_LAUNDRY = 20
    const val XP_TASK_SLEEP = 25
    const val XP_BUDGET_WIN = 30
    const val XP_RESIST_TEMPTATION = 35
    const val XP_STREAK_7 = 100

    const val PENALTY_SKIP_TASK = -10
    const val PENALTY_DIRTY_ROOM = -15
    const val PENALTY_JUNK_FOOD = -15
    const val PENALTY_LATE_SLEEP = -25
    const val PENALTY_ALCOHOL = -40
    const val DEFAULT_TEMPTATION_SAVED_VND = 55_000L

    private val RAW_100_TITLES: List<String> = listOf(
        // Lv.1–10: Ant-Man
        "Tân Binh Lượng Tử", "Kẻ Dậy Đúng Chuông", "Người Nhấc Đôi Dép", "Thợ Gom Áo Bẩn", "Người Mang Nước Lọc",
        "Tay Đua Không Trễ Thẻ", "Kẻ Né Trà Đường", "Người Ngủ Đủ Chu Kỳ", "Hạt Cơ Bản Bền Bỉ", "Chiến Binh Thu Nhỏ",
        // Lv.11–20: Hawkeye
        "Xạ Thủ Đúng Giờ", "Mũi Tên Sáng Sớm", "Kẻ Bắn Hạ Cơn Lười", "Mắt Ưng Quét Rác", "Thợ Bấm Thẻ Chuẩn Phút",
        "Người Giữ Cữ Trưa", "Cung Thủ Hạn Mức", "Tâm Điểm Ổn Định", "Vệ Binh Góc Phòng", "Thiện Xạ Kỷ Luật",
        // Lv.21–30: Spider-Man
        "Nhện Nhỏ Bắt Nhịp", "Tơ Nhện Gọn Gàng", "Giác Quan Né Chi Bừa", "Nhảy Qua Cơn Thèm", "Người Hùng Tan Ca",
        "Nhịp Sống Linh Hoạt", "Kẻ Khóa Vòi Nước Ngọt", "Thợ Dọn Phòng Thần Tốc", "Chiến Binh Khu Trọ", "Người Nhện Thân Thiện",
        // Lv.31–40: Black Panther
        "Chiến Binh Wakanda", "Bước Chân Trầm Ổn", "Áo Giáp Nề Nếp", "Trái Tim Kiên Định", "Kẻ Giữ Lời Hứa",
        "Thợ Giặt Đều Tay", "Báo Đen Sống Khỏe", "Vệ Sĩ Ví Tiền", "Lãnh Chúa Phòng Sạch", "Quốc Vương Tự Giác",
        // Lv.41–50: Captain America
        "Tân Binh Siêu Chiến Binh", "Khiên Nhỏ Chặn Lười", "Kỷ Luật Đúng 5h30", "Người Không Bỏ Cuộc", "Đội Trưởng Hạn Mức",
        "Thủ Lĩnh Quỹ Báo Hiếu", "Tấm Khiên Vibranium", "Sức Bền Không Lùi Bước", "Biểu Tượng Gương Mẫu", "Đội Trưởng Kỷ Luật Thép",
        // Lv.51–60: Hulk
        "Tiến Sĩ Tự Chủ", "Kẻ Trói Cơn Bốc Đồng", "Người Dập Tắt Cơn Nhậu", "Bức Tường Chắn Bia Cồn", "Nắm Đấm Đập Tan Lười",
        "Bình Tĩnh Sau Giờ Tăng Ca", "Cơn Giận Đã Thuần Hóa", "Sức Mạnh Kháng Cám Dỗ", "Trí Tuệ Bruce Banner", "Khổng Lồ Xanh Kiểm Soát",
        // Lv.61–70: Thor
        "Người Xứng Đáng Búa Mjolnir", "Sấm Sét Ca Sáng", "Lôi Thần Ca Đêm", "Chiến Binh Tăng Ca 12h", "Bão Tố Chống Buồn Ngủ",
        "Giấc Ngủ Sâu Asgard", "Ánh Chớp Dọn Phòng", "Cầu Vồng Chuyển Ca", "Vệ Thần Sức Khỏe", "Thần Sấm Bất Khuất",
        // Lv.71–80: Doctor Strange
        "Học Đồ Kamar-Taj", "Người Mở Cổng Kế Hoạch", "Áo Choàng Ứng Biến", "Con Mắt Agamotto", "Thầy Phù Thủy 24 Giờ",
        "Người Soi Trước Biến Cố", "Kẻ Xoay Chuyển Thế Cờ", "Bậc Thầy Đá Thời Gian", "Người Gác Nhịp Sinh Học", "Phù Thủy Tối Thượng",
        // Lv.81–90: Captain Marvel
        "Phi Công Đúng Lộ Trình", "Tia Sáng Bứt Tốc", "Năng Lượng Sạch Toàn Phần", "Ngôi Sao Tiết Kiệm", "Kẻ Chạm Mốc Quỹ Vàng",
        "Vận Tốc Ánh Sáng Kỷ Luật", "Lá Chắn Chống Ung Thư", "Nữ Hoàng Tích Lũy", "Siêu Tân Tinh Kiên Trì", "Chiến Binh Ngân Hà",
        // Lv.91–100: Iron Man
        "Bộ Giáp Mark I", "Trí Tuệ Friday Nội Bộ", "Lò Phản Ứng Kỷ Luật", "Kỹ Sư Cuộc Đời", "Hệ Thống Tự Vận Hành",
        "Triệu Phú Thói Quen Tốt", "Chủ Nhân 5 Cây Vàng", "Huyền Thoại Endgame", "Người Sắt Bất Bại", "Tony Stark — Đích Đến Tối Thượng"
    )

    val MARVEL_100_TITLES: List<MarvelLevelInfo> = run {
        var accXp = 0
        (1..100).map { lv ->
            val hero = MarvelHeroTier.forLevel(lv)
            val info = MarvelLevelInfo(
                level = lv,
                title = RAW_100_TITLES[lv - 1],
                plainTitle = "Cấp $lv • ${hero.plainTierName}",
                hero = hero,
                requiredTotalXp = accXp
            )
            accXp += 100 + (lv - 1) * 5
            info
        }
    }

    fun formatVnd(amount: Long): String {
        val sign = if (amount < 0L) "-" else ""
        val digits = abs(amount).toString()
        val sb = StringBuilder()
        var count = 0
        for (i in digits.length - 1 downTo 0) {
            sb.append(digits[i])
            count++
            if (count % 3 == 0 && i > 0) sb.append('.')
        }
        return "$sign${sb.reverse()}đ"
    }

    fun formatSignedVnd(amount: Long): String {
        return when {
            amount > 0L -> "+${formatVnd(amount)}"
            amount < 0L -> formatVnd(amount)
            else -> "0đ"
        }
    }

    fun resolveLevel(totalXp: Int, useMarvelTheme: Boolean = true): MarvelRankStatus {
        val safeXp = totalXp.coerceAtLeast(0)
        var current = MARVEL_100_TITLES.first()
        for (info in MARVEL_100_TITLES) {
            if (safeXp >= info.requiredTotalXp) current = info else break
        }
        val nextInfo = MARVEL_100_TITLES.getOrNull(current.level)
        val nextXp = nextInfo?.requiredTotalXp ?: current.requiredTotalXp
        val span = max(1, nextXp - current.requiredTotalXp)
        val into = if (nextInfo == null) span else (safeXp - current.requiredTotalXp).coerceIn(0, span)
        val progress = if (nextInfo == null) 1f else (into.toFloat() / span.toFloat()).coerceIn(0f, 1f)
        return MarvelRankStatus(
            level = current.level,
            title = if (useMarvelTheme) current.title else current.plainTitle,
            hero = current.hero,
            totalXp = safeXp,
            currentLevelFloorXp = current.requiredTotalXp,
            nextLevelXp = nextXp,
            xpIntoLevel = into,
            xpSpanForLevel = span,
            progressFraction = progress
        )
    }

    fun applyXpWithFloor(currentXp: Int, delta: Int, useShield: Boolean = false): Pair<Int, Int> {
        val safeCur = currentXp.coerceAtLeast(0)
        if (delta >= 0) return (safeCur + delta) to delta
        if (useShield) return safeCur to 0
        val rank = resolveLevel(safeCur)
        val floored = max(rank.currentLevelFloorXp, safeCur + delta)
        return floored to (floored - safeCur)
    }

    fun fmtMin(totalMin: Int): String {
        val m = ((totalMin % 1440) + 1440) % 1440
        val hh = m / 60
        val mm = m % 60
        return "${hh.toString().padStart(2, '0')}:${mm.toString().padStart(2, '0')}"
    }

    fun parseFirstMinutes(timeLabel: String): Int? {
        val m = Regex("(\\d{1,2})[:;](\\d{2})").find(timeLabel) ?: return null
        val h = m.groupValues[1].toIntOrNull() ?: return null
        val minVal = m.groupValues[2].toIntOrNull() ?: return null
        if (h !in 0..23 || minVal !in 0..59) return null
        return h * 60 + minVal
    }

    fun xpForTask(task: DisciplineTask): Int {
        val low = task.title.lowercase()
        return when {
            task.category == DisciplineCategory.SLEEP -> XP_TASK_SLEEP
            low.contains("giặt") -> XP_TASK_LAUNDRY
            low.contains("thể dục") || low.contains("vận động") || low.contains("đi bộ") -> XP_TASK_EXERCISE
            else -> XP_TASK_SMALL
        }
    }

    fun buildFactoryTasks(cfg: FactoryShiftConfig): List<DisciplineTask> {
        val start = cfg.startHour * 60 + cfg.startMin
        val depart = start - (cfg.commuteMin + cfg.prePunchEatMin)
        val buyBreakfast = depart - 35 - cfg.buyBreakfastMin
        val exercise = buyBreakfast - cfg.exerciseMin
        val wake = exercise - cfg.hygieneMin
        val lunchStart = cfg.lunchStartHour * 60 + cfg.lunchStartMin
        val lunchEnd = lunchStart + cfg.lunchDurationMin
        val normalEnd = cfg.normalEndHour * 60 + cfg.normalEndMin
        val otEnd = cfg.overtimeEndHour * 60 + cfg.overtimeEndMin
        val sleepStart = wake - 450

        val list = mutableListOf(
            DisciplineTask(
                timeLabel = "${fmtMin(wake)} - ${fmtMin(exercise)}",
                title = "Thức dậy, đánh răng rửa mặt, uống 1 ly nước lọc (${cfg.hygieneMin}p)",
                category = DisciplineCategory.HEALTH
            ),
            DisciplineTask(
                timeLabel = "${fmtMin(exercise)} - ${fmtMin(buyBreakfast)}",
                title = "Tập thể dục giãn cơ khởi động (${cfg.exerciseMin}p)",
                category = DisciplineCategory.HEALTH
            ),
            DisciplineTask(
                timeLabel = "${fmtMin(buyBreakfast)} - ${fmtMin(buyBreakfast + cfg.buyBreakfastMin)}",
                title = "Mua đồ ăn sáng mang đi (≤35k) + chuẩn bị bình nước lọc",
                category = DisciplineCategory.HEALTH
            ),
            DisciplineTask(
                timeLabel = "${fmtMin(depart)} - ${fmtMin(start)}",
                title = "Chạy xe tới cty (${cfg.commuteMin}p), ăn sáng tại cty & bấm thẻ đúng ${fmtMin(start)}",
                category = DisciplineCategory.WORK
            ),
            DisciplineTask(
                timeLabel = "${fmtMin(start)} - ${fmtMin(lunchStart)}",
                title = "Làm ca sáng (tập trung, uống đủ nước lọc)",
                category = DisciplineCategory.WORK
            ),
            DisciplineTask(
                timeLabel = "${fmtMin(lunchStart)} - ${fmtMin(lunchEnd)}",
                title = "Nghỉ trưa & ăn cơm công ty (${cfg.lunchDurationMin}p)",
                category = DisciplineCategory.HEALTH
            )
        )

        if (!cfg.hasOvertime) {
            val homeAt = normalEnd + cfg.commuteMin
            val bathEnd = homeAt + 30
            val dinnerEnd = bathEnd + 30
            list += DisciplineTask(
                timeLabel = "${fmtMin(lunchEnd)} - ${fmtMin(normalEnd)}",
                title = "Làm ca chiều — xuống ca đúng ${fmtMin(normalEnd)}",
                category = DisciplineCategory.WORK
            )
            list += DisciplineTask(
                timeLabel = "${fmtMin(homeAt)} - ${fmtMin(bathEnd)}",
                title = "Về nhà: cất dép, bỏ đồ bẩn vào sọt, dọn bàn 5p & tắm rửa",
                category = DisciplineCategory.HEALTH
            )
            list += DisciplineTask(
                timeLabel = "${fmtMin(bathEnd)} - ${fmtMin(dinnerEnd)}",
                title = "Ăn tối lành mạnh (≤35k, hạn chế đồ chiên/nước ngọt)",
                category = DisciplineCategory.HEALTH
            )
            list += DisciplineTask(
                timeLabel = "${fmtMin(dinnerEnd)} - ${fmtMin(sleepStart - 15)}",
                title = "Giải trí / Việc cá nhân / Giặt đồ (chơi thoải mái không áy náy)",
                category = DisciplineCategory.FUN
            )
            list += DisciplineTask(
                timeLabel = fmtMin(sleepStart),
                title = "Tắt điện thoại & đi ngủ đủ 5 chu kỳ (7.5 tiếng tới ${fmtMin(wake)})",
                category = DisciplineCategory.SLEEP
            )
        } else {
            val otMealEnd = normalEnd + cfg.overtimeMealPaidMin
            val homeAt = otEnd + cfg.commuteMin
            val bathEnd = homeAt + 30
            list += DisciplineTask(
                timeLabel = "${fmtMin(lunchEnd)} - ${fmtMin(normalEnd)}",
                title = "Làm ca chiều tới ${fmtMin(normalEnd)}",
                category = DisciplineCategory.WORK
            )
            list += DisciplineTask(
                timeLabel = "${fmtMin(normalEnd)} - ${fmtMin(otMealEnd)}",
                title = "Ăn chiều tăng ca tại cty (${cfg.overtimeMealPaidMin}p tính giờ công)",
                category = DisciplineCategory.HEALTH
            )
            list += DisciplineTask(
                timeLabel = "${fmtMin(otMealEnd)} - ${fmtMin(otEnd)}",
                title = "Làm tăng ca tới ${fmtMin(otEnd)} (giữ sức, uống nước lọc)",
                category = DisciplineCategory.WORK
            )
            list += DisciplineTask(
                timeLabel = "${fmtMin(homeAt)} - ${fmtMin(bathEnd)}",
                title = "Về nhà: cất đồ gọn 3p + tắm ấm xả mệt (ăn nhẹ nếu đói)",
                category = DisciplineCategory.HEALTH
            )
            list += DisciplineTask(
                timeLabel = "${fmtMin(bathEnd)} - ${fmtMin(sleepStart - 15)}",
                title = "Nghỉ ngơi / Giải trí nhẹ (tuyệt đối né bia cồn & snack khuya)",
                category = DisciplineCategory.FUN
            )
            list += DisciplineTask(
                timeLabel = fmtMin(sleepStart),
                title = "Đi ngủ đúng ${fmtMin(sleepStart)} để giữ trọn 5 chu kỳ (7.5h)",
                category = DisciplineCategory.SLEEP
            )
        }
        return list
    }

    fun evaluateEvent(
        state: MinhState,
        event: MinhEvent,
        currentTasks: List<DisciplineTask>
    ): MinhDecisionResult {
        val m = state.useMarvelTheme
        val remainingBudget = state.dailyBudgetLimitVnd - state.spentTodayVnd

        return when (event) {
            MinhEvent.WAKE_LATE -> {
                val trimmed = currentTasks.filterNot {
                    !it.isDone && it.title.lowercase().contains("thể dục")
                }.map { t ->
                    if (!t.isDone && t.title.lowercase().contains("mua đồ ăn sáng")) {
                        t.copy(title = "Mua siêu nhanh (bánh mì/xôi ≤25k) trên đường, mang nước lọc", isModified = true)
                    } else t
                }
                val branches = listOf(
                    CandidateBranch(
                        id = "keep_all",
                        headline = "Cố làm đủ mọi thứ",
                        step = "Vẫn tập thể dục 15p rồi đi",
                        reason = "Dễ trễ bấm thẻ và phóng xe nguy hiểm.",
                        isLateForWork = true,
                        isSafe = false,
                        sleepProtectionScore = 50,
                        budgetProtectionScore = 70,
                        disciplineScore = 60,
                        tasks = currentTasks
                    ),
                    CandidateBranch(
                        id = "cut_exercise_save_punch",
                        headline = if (m) "Đá Thời Gian: Đã cắt nhánh trễ giờ!" else "Đã tối ưu lịch dậy trễ",
                        step = "Bỏ bài thể dục 15p sáng nay → vệ sinh nhanh 10p → xuất phát ngay, mua ổ bánh mì trên đường.",
                        reason = "Ưu tiên #1 là an toàn chạy xe và bấm thẻ đúng giờ. Mất 15p thể dục không sao, chiều về giãn cơ bù 5p.",
                        isLateForWork = false,
                        isSafe = true,
                        sleepProtectionScore = 80,
                        budgetProtectionScore = 85,
                        disciplineScore = 85,
                        tasks = trimmed
                    )
                )
                val best = pickBestBranch(branches)
                MinhDecisionResult(
                    headline = best.headline,
                    bestNextStep = best.step,
                    reason = best.reason,
                    isPositive = true,
                    xpDelta = 5,
                    updatedTasks = best.tasks
                )
            }

            MinhEvent.RAIN_OR_TRAFFIC -> {
                val adjusted = currentTasks.map { t ->
                    if (!t.isDone && t.title.lowercase().contains("chạy xe")) {
                        t.copy(title = "Đi sớm thêm 15p, mặc áo mưa chạy chậm an toàn (ăn nhanh gần cổng cty)", isModified = true)
                    } else t
                }
                MinhDecisionResult(
                    headline = if (m) "Đá Thời Gian: Chế độ Mưa / Kẹt xe" else "Lộ trình Mưa / Kẹt xe",
                    bestNextStep = "Xuất phát sớm hơn 15 phút, bỏ ghé quán đông — mua đồ gọn gần cổng công ty.",
                    reason = "Trời mưa đường trơn dễ kẹt. Đi sớm giúp giữ đầu óc bình tĩnh, không cần phóng nhanh vượt ẩu.",
                    isPositive = true,
                    xpDelta = 5,
                    updatedTasks = adjusted
                )
            }

            MinhEvent.SUDDEN_OVERTIME -> {
                val cfg = FactoryShiftConfig(
                    startHour = (state.shiftStartMinutes / 60).coerceIn(0, 23),
                    startMin = (state.shiftStartMinutes % 60).coerceIn(0, 59),
                    hasOvertime = true
                )
                val otTasks = buildFactoryTasks(cfg).map { newT ->
                    val oldDone = currentTasks.firstOrNull { it.isDone && it.category == newT.category && it.timeLabel == newT.timeLabel }
                    oldDone ?: newT
                }
                val simplified = otTasks.map { t ->
                    if (!t.isDone && t.title.lowercase().contains("giặt")) {
                        t.copy(title = "Dời giặt đồ sang mai — tối nay chỉ cất dép + bỏ đồ bẩn vào sọt (2p)", isModified = true)
                    } else t
                }
                MinhDecisionResult(
                    headline = if (m) "Đá Thời Gian: Kích hoạt nhánh Tăng Ca" else "Đã chuyển sang lịch Tăng ca",
                    bestNextStep = "Ăn đủ 30p tăng ca tại cty; tối về cắt mọi việc nặng, chỉ dọn 3p → tắm ấm → ngủ đúng giờ.",
                    reason = "Tăng ca về rất đuối. Cố ôm việc nhà lớn sẽ làm não bỏ cuộc; giữ đúng 3 phút gọn gàng + bảo vệ giấc ngủ là thắng.",
                    isPositive = true,
                    xpDelta = 10,
                    updatedTasks = simplified
                )
            }

            MinhEvent.CANCELLED_OVERTIME -> {
                val extraTask = DisciplineTask(
                    timeLabel = fmtMin(state.shiftEndMinutes + 30),
                    title = if (state.dirtyRoomDays >= 2) "ƯU TIÊN: Gom đồ giặt & dọn sạch phòng (15p) — tận dụng hủy TC!"
                    else "Tận dụng dư 2.5h: Giặt đồ / dọn góc giường 15p rồi hãy ngồi chơi",
                    category = DisciplineCategory.HEALTH,
                    isModified = true
                )
                val updated = currentTasks.filterNot { !it.isDone && it.title.lowercase().contains("tăng ca") } + extraTask
                MinhDecisionResult(
                    headline = if (m) "Đá Thời Gian: Đã lấp khoảng trống Hủy TC!" else "Lấp khoảng trống Hủy Tăng ca",
                    bestNextStep = "Khoảng dư 2.5h là vùng dễ lướt TikTok & tiêu bừa nhất → về nhà làm liền 15p giặt đồ/dọn phòng rồi chơi thả ga.",
                    reason = "Xong việc nhà trước khi ngồi xuống ghế giúp bạn giải trí tối nay không chút áy náy.",
                    isPositive = true,
                    xpDelta = 10,
                    updatedTasks = updated
                )
            }

            MinhEvent.TIRED_OR_LAZY -> {
                val micro = DisciplineTask(
                    timeLabel = fmtMin(state.nowMinutes),
                    title = "Nhiệm vụ 3 phút (chống Loki): Chỉ cất dép + bỏ đồ bẩn vào sọt là thắng!",
                    category = DisciplineCategory.HEALTH,
                    isModified = true
                )
                val updated = listOf(micro) + currentTasks
                MinhDecisionResult(
                    headline = if (m) "⚡ Cảnh báo Loki: Cơn lười đang rủ 'để mai làm'!" else "Cảnh báo cơn lười",
                    bestNextStep = "Không cần dọn cả phòng! Chỉ đứng dậy làm đúng 1 việc mất 2–3 phút (cất dép + gom đồ vào sọt) rồi nghỉ.",
                    reason = "Bộ não chỉ sợ việc lớn. Chia nhỏ còn 3 phút giúp phá vỡ sức ỳ mà vẫn giữ chuỗi kỷ luật.",
                    villainName = if (m) "Loki" else null,
                    isPositive = true,
                    xpDelta = 5,
                    updatedTasks = updated
                )
            }

            MinhEvent.CRAVING_ALCOHOL_OR_SNACK -> {
                val budgetMsg = if (remainingBudget < 55_000L) {
                    "Ví hôm nay chỉ còn ${formatVnd(remainingBudget.coerceAtLeast(0L))} — mua thêm là thủng hạn mức ngay!"
                } else {
                    "Một lần uống tốn ~55.000đ (gần bằng 1 ngày ăn) và làm vỡ giấc ngủ sâu (REM)."
                }
                MinhDecisionResult(
                    headline = if (m) "🚨 Cảnh báo Hulk: Cơn thèm cảm xúc đang lên!" else "Cảnh báo chi tiêu cảm xúc",
                    bestNextStep = "Áp dụng luật trì hoãn 15 phút: Uống 1 ly nước lọc ấm + đi tắm trước. Kìm được thì bấm 'Thắng cám dỗ' nhận +35 XP & +55.000đ!",
                    reason = budgetMsg,
                    villainName = if (m) "Hulk" else null,
                    isPositive = false,
                    xpDelta = 0
                )
            }

            MinhEvent.INSOMNIA_LATE_SLEEP -> {
                val wakeMin = (state.shiftStartMinutes - 120 + 1440) % 1440
                val availMin = ((wakeMin - state.nowMinutes) + 1440) % 1440
                val cycles = when {
                    availMin >= 450 -> 5
                    availMin >= 360 -> 4
                    availMin >= 270 -> 3
                    else -> 2
                }
                val targetHours = cycles * 1.5f
                val adjusted = currentTasks.map { t ->
                    if (!t.isDone && t.category == DisciplineCategory.SLEEP) {
                        t.copy(title = "Khóa giấc ngủ gấp: $cycles chu kỳ (${targetHours}h) — tắt màn hình ngay!", isModified = true)
                    } else t
                }
                MinhDecisionResult(
                    headline = if (m) "🚨 Cảnh báo Thanos: Nguy cơ gãy chu kỳ ngủ!" else "Cảnh báo thiếu ngủ",
                    bestNextStep = "Bỏ điện thoại xuống ngay! Mục tiêu mới: ngủ trọn $cycles chu kỳ (${targetHours}h) để sáng dậy đúng cuối chu kỳ, không bị nhức đầu.",
                    reason = "Thức thêm 30p nữa sẽ cắt ngang giai đoạn ngủ sâu, khiến ngày mai mệt rã rời và dễ tiêu bừa.",
                    villainName = if (m) "Thanos" else null,
                    isPositive = false,
                    xpDelta = if (cycles < 4) PENALTY_LATE_SLEEP else -10,
                    rescueAvailableXp = 12,
                    rescueDesc = "Tắt máy ngủ ngay trong 10p để gỡ +12 XP",
                    updatedTasks = adjusted,
                    newSleepTarget = targetHours
                )
            }

            MinhEvent.SHIFT_SWITCH_NIGHT_TO_DAY -> {
                val switchTasks = listOf(
                    DisciplineTask(timeLabel = "08:00 - 11:30", title = "Ngủ neo ngắn 3.5h (KHÔNG ngủ tới chiều để tối dễ ngủ)", category = DisciplineCategory.SLEEP, isModified = true),
                    DisciplineTask(timeLabel = "12:00", title = "Dậy ăn trưa đủ chất + ra ngoài đón nắng nhẹ 15p", category = DisciplineCategory.HEALTH, isModified = true),
                    DisciplineTask(timeLabel = "14:00", title = "Dọn phòng, giặt sạch toàn bộ đồ tuần qua (bỏ cafe sau 13h)", category = DisciplineCategory.HEALTH, isModified = true),
                    DisciplineTask(timeLabel = "16:30 - 20:30", title = "Giải trí thoải mái, ăn tối nhẹ sớm", category = DisciplineCategory.FUN, isModified = true),
                    DisciplineTask(timeLabel = "22:30", title = "Ngủ sớm đủ 5 chu kỳ kéo nhịp sinh học về ban ngày", category = DisciplineCategory.SLEEP, isModified = true)
                )
                MinhDecisionResult(
                    headline = if (m) "Đá Thời Gian: Lộ trình Đổi Ca Đêm → Ngày" else "Lịch chuyển ca Đêm → Ngày",
                    bestNextStep = "Sáng về chỉ ngủ neo đúng 3.5 tiếng rồi dậy đón nắng nhẹ — cắt hẳn cà phê sau 13h để 22:30 tối nay ngủ được ngay.",
                    reason = "Ngủ bù quá sâu tới chiều tối sẽ làm đêm mất ngủ trắng, gãy luôn tuần làm việc mới.",
                    isPositive = true,
                    xpDelta = 15,
                    updatedTasks = switchTasks,
                    newSleepTarget = 7.5f
                )
            }

            MinhEvent.RESISTED_TEMPTATION -> {
                MinhDecisionResult(
                    headline = if (m) "🏆 Nước cờ chuẩn (+$XP_RESIST_TEMPTATION XP): Đánh bại Hulk!" else "🏆 Thắng cám dỗ (+$XP_RESIST_TEMPTATION XP)",
                    bestNextStep = "Đã cộng thẳng +55.000đ vào bộ đếm 'Tiền né chi bừa' và +$XP_RESIST_TEMPTATION XP kỷ luật!",
                    reason = "Gan tối nay được nghỉ ngơi, giấc ngủ sâu được bảo toàn và quỹ 5 cây vàng lại gần thêm một bước.",
                    isPositive = true,
                    xpDelta = XP_RESIST_TEMPTATION,
                    savedMoneyBonusVnd = DEFAULT_TEMPTATION_SAVED_VND
                )
            }

            MinhEvent.GAVE_IN_ALCOHOL -> {
                MinhDecisionResult(
                    headline = if (m) "🚨 Nước đi sai ($PENALTY_ALCOHOL XP): Hulk chiếm quyền (Bia/Cồn)" else "Nước đi sai ($PENALTY_ALCOHOL XP): Uống cồn",
                    bestNextStep = "Đừng buông luôn cả tối! Kích hoạt Nước Cứu Ván Friday (+20 XP): dừng ở 1 lon, uống thêm 1 ly nước lọc ấm và vào giường đúng giờ.",
                    reason = "Cồn làm vỡ giấc ngủ sâu (REM), tăng gánh nặng cho gan và hao ~55k–60k quỹ tiết kiệm.",
                    villainName = if (m) "Hulk" else null,
                    isPositive = false,
                    xpDelta = PENALTY_ALCOHOL,
                    rescueAvailableXp = 20,
                    rescueDesc = "Dừng ở 1 lon + uống nước ấm + ngủ đúng giờ → gỡ +20 XP"
                )
            }

            MinhEvent.GAVE_IN_JUNK_FOOD -> {
                MinhDecisionResult(
                    headline = if (m) "⚠️ Nước đi lỗi ($PENALTY_JUNK_FOOD XP): Snack / Đồ ngọt" else "Cảnh báo ($PENALTY_JUNK_FOOD XP): Đồ ăn kém lành mạnh",
                    bestNextStep = "Uống 1 ly nước lọc, dừng ăn thêm đồ ngọt/mặn và đánh răng sớm để gỡ lại +8 XP.",
                    reason = "Đường và chất bảo quản sát giờ ngủ dễ gây mệt mỏi và tích mỡ.",
                    villainName = if (m) "Loki" else null,
                    isPositive = false,
                    xpDelta = PENALTY_JUNK_FOOD,
                    rescueAvailableXp = 8,
                    rescueDesc = "Uống nước lọc + đánh răng sớm → gỡ +8 XP"
                )
            }

            MinhEvent.FRIDAY_RESCUE_DONE -> {
                MinhDecisionResult(
                    headline = if (m) "🤖 Nước Cứu Ván (Friday) Thành Công!" else "Gỡ ván thành công!",
                    bestNextStep = "Đã giữ lại kỷ luật, không để một lỗi nhỏ phá hỏng cả ngày. Giữ vững tinh thần cho ngày mai!",
                    reason = "Người kỷ luật thật sự không phải người không bao giờ sai, mà là người dừng sai kịp lúc.",
                    isPositive = true,
                    xpDelta = 20
                )
            }
        }
    }

    private fun pickBestBranch(branches: List<CandidateBranch>): CandidateBranch {
        val safe = branches.filter { !it.isLateForWork && it.isSafe }
        val pool = if (safe.isNotEmpty()) safe else branches
        return pool.maxBy { b ->
            b.sleepProtectionScore * 3 + b.budgetProtectionScore * 2 + b.disciplineScore
        }
    }

    fun computeBestStepNow(nowMinutes: Int, tasks: List<DisciplineTask>, state: MinhState): Pair<String, String> {
        val remaining = state.dailyBudgetLimitVnd - state.spentTodayVnd
        val pending = tasks.filter { !it.isDone }

        if (tasks.isEmpty()) {
            if (remaining < 0L) {
                return "Khóa ví ngay (vượt ${formatVnd(-remaining)}) • Ghi việc đang làm ở dưới" to
                    "Hôm nay đã vượt hạn mức ${formatVnd(state.dailyBudgetLimitVnd)} — tránh mua thêm đồ ăn vặt hay đồ uống."
            }
            return when {
                nowMinutes < 11 * 60 -> "✍️ Chế độ Tự do: Làm tới đâu ghi tới đó!" to
                    "Gõ việc vừa làm vào ô bên dưới (VD: gõ 'gi' → Giặt đồ) rồi bấm '✓ Xong ngay' để nhận XP."
                nowMinutes < 18 * 60 -> "✍️ Ghi nhanh việc buổi chiều để giữ nhịp" to
                    "Gõ việc đang làm hoặc chọn 1 nút gợi ý nhanh — làm tới đâu tích XP tới đó, không bị gò bó."
                nowMinutes < 21 * 60 + 30 -> "🌆 Buổi tối: Ghi nốt việc hôm nay & giữ phòng gọn 3 phút" to
                    "Còn ${formatVnd(remaining)} trong hạn mức ngày — chuẩn bị bấm Tổng kết chốt tiền dư vào quỹ!"
                else -> "🌙 Sắp tới giờ ngủ chuẩn 5 chu kỳ (7.5 tiếng)" to
                    "Bấm Tổng kết chốt điểm hôm nay rồi tắt màn hình đi ngủ sớm để mai dậy khỏe!"
            }
        }

        if (pending.isEmpty()) {
            if (remaining < 0L) {
                return "✓ Đã ký ${tasks.size} việc • Khóa ví ngay (vượt ${formatVnd(-remaining)})" to
                    "Không mua thêm gì từ giờ tới tối; bấm Tổng kết để lưu báo cáo ngày."
            }
            val lastSigned = tasks.lastOrNull { it.isDone }
            val lastInfo = if (lastSigned != null && lastSigned.signedAtLabel.isNotBlank()) {
                "Việc gần nhất lúc ${lastSigned.signedAtLabel}: ${lastSigned.title}."
            } else {
                "Tiếp tục gõ việc mới khi bạn làm xong hoặc bấm Tổng kết cuối ngày."
            }
            return if (nowMinutes >= 21 * 60 + 30) {
                "🌙 Đã ký ${tasks.size} việc — Tới giờ Tổng kết & Ngủ 5 chu kỳ" to lastInfo
            } else {
                "✓ Đã ký xong ${tasks.size} việc hôm nay — Làm tiếp ghi tiếp!" to lastInfo
            }
        }

        if (remaining < 0L) {
            val over = -remaining
            return "Khóa ví ngay (vượt ${formatVnd(over)}) • Làm tiếp: ${pending.first().title}" to
                "Hôm nay đã vượt hạn mức ${formatVnd(state.dailyBudgetLimitVnd)} — không mua thêm đồ uống/ăn vặt tối nay."
        }

        val timed = pending.mapNotNull { t -> parseFirstMinutes(t.timeLabel)?.let { it to t } }
        // Ưu tiên việc gần giờ hiện tại nhất (trong vùng [now-45p .. now+90p]), tránh bị kẹt ở việc quá khứ xa (VD 06:00 khi đang 08:30)
        val activeWindow = timed
            .filter { it.first in (nowMinutes - 45)..(nowMinutes + 90) }
            .minByOrNull { kotlin.math.abs(it.first - nowMinutes) }
            ?.second
        val nextUpcoming = timed
            .filter { it.first > nowMinutes + 90 }
            .minByOrNull { it.first }
            ?.second
        val recentOverdue = timed
            .filter { it.first < nowMinutes - 45 }
            .maxByOrNull { it.first }
            ?.second
        val chosen = activeWindow ?: nextUpcoming ?: recentOverdue ?: pending.first()

        val reason = when (chosen.category) {
            DisciplineCategory.SLEEP -> "Bảo vệ đủ chu kỳ 90p giúp sáng mai dậy tỉnh táo, không thèm đồ ngọt/bia."
            DisciplineCategory.WORK -> "Giữ đúng giờ giấc công ty là ưu tiên số 1."
            DisciplineCategory.FUN -> "Tới giờ giải trí có kế hoạch — chơi thoải mái, đúng giờ nghỉ."
            DisciplineCategory.HEALTH -> "Xong việc nhỏ này nhận ngay +${xpForTask(chosen)} XP kỷ luật."
        }
        return "${chosen.timeLabel} • ${chosen.title}" to reason
    }

    fun analyzeExpenseReason(reason: String, isIncome: Boolean): ExpenseReasonAnalysis {
        if (isIncome) return ExpenseReasonAnalysis()
        val low = reason.trim().lowercase()
        if (low.isBlank()) return ExpenseReasonAnalysis()

        val parentsKeys = listOf("cha mẹ", "ba mẹ", "bố mẹ", "báo hiếu", "gửi mẹ", "gửi ba", "gửi bố", "gửi nhà", "cho mẹ", "cho ba")
        parentsKeys.firstOrNull { low.contains(it) }?.let { kw ->
            return ExpenseReasonAnalysis(isParentsSupport = true, matchedKeyword = kw)
        }

        val alcoholKeys = listOf("bia", "1664", "strongbow", "chill", "rượu", "nhậu", "heineken", "tiger", "saigon")
        alcoholKeys.firstOrNull { low.contains(it) }?.let { kw ->
            return ExpenseReasonAnalysis(isAlcohol = true, matchedKeyword = kw)
        }

        val junkKeys = listOf("bim bim", "snack", "trà sữa", "nước ngọt", "sting", "mì gói", "coca", "pepsi", "trà đường")
        junkKeys.firstOrNull { low.contains(it) }?.let { kw ->
            return ExpenseReasonAnalysis(isJunkFood = true, matchedKeyword = kw)
        }

        return ExpenseReasonAnalysis()
    }

    val DEFAULT_TASK_SUGGESTIONS: List<String> = listOf(
        "Giặt đồ",
        "Phơi đồ",
        "Gấp quần áo",
        "Dọn phòng gọn gàng",
        "Cất dép & bỏ đồ bẩn vào sọt",
        "Đổ rác sạch sẽ",
        "Đánh răng, rửa mặt, uống nước ấm",
        "Tập thể dục giãn cơ 15p",
        "Đi bộ / vận động 20p",
        "Chuẩn bị bình nước lọc mang theo",
        "Mua đồ ăn sáng (≤35k)",
        "Ăn sáng",
        "Ăn trưa đủ chất",
        "Ăn tối lành mạnh (≤35k)",
        "Tắm rửa thư giãn",
        "Đi làm / Bấm thẻ đúng giờ",
        "Tăng ca",
        "Tìm việc / Nộp hồ sơ",
        "Đi phỏng vấn",
        "Đổ xăng / Kiểm tra xe",
        "Chợp mắt 20p phục hồi",
        "Giải trí (Game / TikTok / Phim)",
        "Học thêm kỹ năng / Đọc sách",
        "Gửi tiền báo hiếu cha mẹ",
        "Ghi chép chi tiêu trong ngày",
        "Tắt điện thoại & đi ngủ đủ 5 chu kỳ (7.5h)"
    )

    fun stripVietnameseDiacritics(raw: String): String {
        val replaced = raw.lowercase()
            .replace('đ', 'd')
            .replace('Đ', 'd')
        val normalized = Normalizer.normalize(replaced, Normalizer.Form.NFD)
        return normalized.replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    private fun normalizeTypoVariants(asciiLower: String): String {
        // Hỗ trợ các lỗi gõ quen tay phổ biến tiếng Việt (VD: "giac" -> "giat", "dọn" -> "don")
        return asciiLower
            .replace("giac", "giat")
            .replace("giak", "giat")
    }

    fun inferCategoryForTitle(title: String): DisciplineCategory {
        val norm = stripVietnameseDiacritics(title)
        return when {
            listOf("ngu", "chop mat", "chu ky", "tat dien thoai").any { norm.contains(it) } -> DisciplineCategory.SLEEP
            listOf("di lam", "bam the", "tang ca", "lam viec", "ca sang", "ca chieu", "ca dem", "tim viec", "phong van", "nop ho so").any { norm.contains(it) } -> DisciplineCategory.WORK
            listOf("game", "tiktok", "xem phim", "giai tri", "choi", "cafe ban be").any { norm.contains(it) } -> DisciplineCategory.FUN
            else -> DisciplineCategory.HEALTH
        }
    }

    /**
     * Gợi ý tự động giống Excel: ưu tiên các việc người dùng đã từng nhập + kho mặc định,
     * tìm khớp cả có dấu, không dấu và lỗi gõ nhanh (VD: gõ "gi" hoặc "giac" -> "Giặt đồ").
     */
    fun suggestTasksLikeExcel(
        query: String,
        userHistory: List<String>,
        maxResults: Int = 6
    ): List<String> {
        val seen = LinkedHashSet<String>()
        val pool = mutableListOf<Pair<String, Boolean>>() // title to isFromHistory
        userHistory.forEach { raw ->
            val t = raw.trim()
            if (t.isNotEmpty() && seen.add(t.lowercase())) pool += (t to true)
        }
        DEFAULT_TASK_SUGGESTIONS.forEach { raw ->
            val t = raw.trim()
            if (t.isNotEmpty() && seen.add(t.lowercase())) pool += (t to false)
        }

        val qClean = stripVietnameseDiacritics(query)
        if (qClean.isEmpty()) {
            return pool.take(maxResults).map { it.first }
        }
        val qFuzzy = normalizeTypoVariants(qClean)

        data class Scored(val title: String, val score: Int, val orderIdx: Int)
        val scored = pool.mapIndexedNotNull { idx, (title, isHist) ->
            val normTitle = stripVietnameseDiacritics(title)
            val fuzzyTitle = normalizeTypoVariants(normTitle)
            val words = normTitle.split(" ")
            val fuzzyWords = fuzzyTitle.split(" ")

            val baseScore = when {
                normTitle == qClean || fuzzyTitle == qFuzzy -> 100
                normTitle.startsWith(qClean) || fuzzyTitle.startsWith(qFuzzy) -> 90
                words.any { it.startsWith(qClean) } || fuzzyWords.any { it.startsWith(qFuzzy) } -> 75
                normTitle.contains(qClean) || fuzzyTitle.contains(qFuzzy) -> 60
                else -> 0
            }
            if (baseScore == 0) null
            else Scored(title, baseScore + if (isHist) 12 else 0, idx)
        }

        return scored
            .sortedWith(compareByDescending<Scored> { it.score }.thenBy { it.orderIdx })
            .take(maxResults)
            .map { it.title }
    }

    fun sortTasksChronologically(tasks: List<DisciplineTask>): List<DisciplineTask> {
        return tasks.withIndex()
            .sortedWith(compareBy<IndexedValue<DisciplineTask>> { parseFirstMinutes(it.value.timeLabel) ?: Int.MAX_VALUE }.thenBy { it.index })
            .map { it.value }
    }
}
