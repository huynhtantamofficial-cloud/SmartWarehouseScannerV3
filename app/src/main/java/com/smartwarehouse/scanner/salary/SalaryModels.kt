package com.smartwarehouse.scanner.salary

import org.json.JSONArray
import org.json.JSONObject
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Calendar
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.round

data class SalaryMeta(
    val company: String = "",
    val address: String = "",
    val empId: String = "",
    val empName: String = "",
    val role: String = "",
    val hoursPerDay: Double = 8.0
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("company", company)
        put("address", address)
        put("empId", empId)
        put("empName", empName)
        put("role", role)
        put("hoursPerDay", hoursPerDay)
    }

    companion object {
        fun fromJson(o: JSONObject?): SalaryMeta {
            if (o == null) return SalaryMeta()
            return SalaryMeta(
                company = o.optString("company", ""),
                address = o.optString("address", ""),
                empId = o.optString("empId", ""),
                empName = o.optString("empName", ""),
                role = o.optString("role", ""),
                hoursPerDay = o.optDouble("hoursPerDay", 8.0).takeIf { it > 0.0 } ?: 8.0
            )
        }
    }
}

data class ShiftOption(
    val id: String,
    val label: String,
    val start: String = "08:00",
    val end: String = "17:00",
    val breakHours: Double = 0.0,
    val isNight: Boolean = false,
    val shiftCode: Int = 0
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("label", label)
        put("start", start)
        put("end", end)
        put("breakHours", breakHours)
        put("isNight", isNight)
        put("shiftCode", shiftCode)
    }

    companion object {
        fun fromJson(o: JSONObject): ShiftOption = ShiftOption(
            id = o.optString("id", "shift_${System.nanoTime()}"),
            label = o.optString("label", "Ca làm"),
            start = o.optString("start", "08:00"),
            end = o.optString("end", "17:00"),
            breakHours = o.optDouble("breakHours", 0.0),
            isNight = o.optBoolean("isNight", false),
            shiftCode = o.optInt("shiftCode", 0)
        )

        fun universalDefaults(): List<ShiftOption> = listOf(
            ShiftOption("ca1", "Ca 1 (06:00 - 14:00)", "06:00", "14:00", 0.0, false, 1),
            ShiftOption("ca2", "Ca 2 (14:00 - 22:00)", "14:00", "22:00", 0.0, false, 2),
            ShiftOption("ca3", "Ca 3 Đêm (22:00 - 06:00)", "22:00", "06:00", 0.0, true, 3),
            ShiftOption("ca_ngay_12", "Ca ngày 12h (07:30 - 19:30)", "07:30", "19:30", 0.0, false, 12),
            ShiftOption("ca_dem_12", "Ca đêm 12h (19:30 - 07:30)", "19:30", "07:30", 0.0, true, 12),
            ShiftOption("hanh_chinh", "Hành chính (08:00 - 17:00)", "08:00", "17:00", 1.0, false, 0),
            ShiftOption("tu_do", "Tự chọn giờ / Chạy xe", "07:00", "17:00", 0.0, false, 99)
        )
    }
}

data class DailyInputDef(
    val key: String,
    val label: String,
    val defaultValue: Double = 0.0
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("key", key)
        put("label", label)
        put("default", defaultValue)
    }

    companion object {
        fun fromJson(o: JSONObject): DailyInputDef = DailyInputDef(
            key = o.getString("key").trim(),
            label = o.optString("label", o.getString("key")),
            defaultValue = o.optDouble("default", 0.0)
        )
    }
}

data class SalaryParam(
    val key: String,
    val label: String,
    val value: Double
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("key", key)
        put("label", label)
        put("value", value)
    }

    companion object {
        fun fromJson(o: JSONObject): SalaryParam = SalaryParam(
            key = o.getString("key").trim(),
            label = o.optString("label", o.getString("key")),
            value = o.optDouble("value", 0.0)
        )
    }
}

data class FormulaEntry(
    val key: String,
    val expr: String
)

data class PayslipRow(
    val stt: String,
    val label: String,
    val sub: String = "",
    val key: String,
    val bold: Boolean = false
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("stt", stt)
        put("label", label)
        if (sub.isNotEmpty()) put("sub", sub)
        put("key", key)
        if (bold) put("bold", true)
    }

    companion object {
        fun fromJson(o: JSONObject): PayslipRow = PayslipRow(
            stt = o.optString("stt", ""),
            label = o.optString("label", ""),
            sub = o.optString("sub", ""),
            key = o.optString("key", ""),
            bold = o.optBoolean("bold", false)
        )
    }
}

data class SalaryProfile(
    val id: String,
    val profileName: String,
    val meta: SalaryMeta,
    val shifts: List<ShiftOption>,
    val dailyInputs: List<DailyInputDef>,
    val params: List<SalaryParam>,
    val daily: List<FormulaEntry>,
    val monthly: List<FormulaEntry>,
    val payslipIncome: List<PayslipRow>,
    val payslipDeductions: List<PayslipRow>
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("profileName", profileName)
        put("meta", meta.toJson())
        if (shifts.isNotEmpty()) {
            put("shifts", JSONArray().apply { shifts.forEach { put(it.toJson()) } })
        }
        if (dailyInputs.isNotEmpty()) {
            put("dailyInputs", JSONArray().apply { dailyInputs.forEach { put(it.toJson()) } })
        }
        put("params", JSONArray().apply { params.forEach { put(it.toJson()) } })
        put("daily", JSONObject().apply { daily.forEach { put(it.key, it.expr) } })
        put("monthly", JSONObject().apply { monthly.forEach { put(it.key, it.expr) } })
        put("payslipIncome", JSONArray().apply { payslipIncome.forEach { put(it.toJson()) } })
        put("payslipDeductions", JSONArray().apply { payslipDeductions.forEach { put(it.toJson()) } })
    }

    companion object {
        fun fromJson(raw: String): SalaryProfile {
            val clean = raw.trim()
                .removePrefix("```json")
                .removePrefix("```")
                .removeSuffix("```")
                .trim()
            val o = JSONObject(clean)
            val id = o.optString("id", "").ifBlank { "pf_${System.currentTimeMillis()}" }
            val name = o.optString("profileName", "").ifBlank {
                o.optJSONObject("meta")?.optString("company", "")?.ifBlank { "Mẫu mới" } ?: "Mẫu mới"
            }
            val shiftsArr = o.optJSONArray("shifts")
            val shifts = if (shiftsArr != null && shiftsArr.length() > 0) {
                (0 until shiftsArr.length()).map { ShiftOption.fromJson(shiftsArr.getJSONObject(it)) }
            } else {
                emptyList()
            }

            val dInputsArr = o.optJSONArray("dailyInputs")
            val dInputs = if (dInputsArr != null) {
                (0 until dInputsArr.length()).map { DailyInputDef.fromJson(dInputsArr.getJSONObject(it)) }
            } else {
                emptyList()
            }

            val paramsArr = o.optJSONArray("params") ?: JSONArray()
            val params = (0 until paramsArr.length()).map { SalaryParam.fromJson(paramsArr.getJSONObject(it)) }

            fun parseFormulaObj(obj: JSONObject?): List<FormulaEntry> {
                if (obj == null) return emptyList()
                val list = mutableListOf<FormulaEntry>()
                val it = obj.keys()
                while (it.hasNext()) {
                    val k = it.next().trim()
                    list.add(FormulaEntry(k, obj.optString(k, "0")))
                }
                return list
            }

            fun parseRows(arr: JSONArray?): List<PayslipRow> {
                if (arr == null) return emptyList()
                return (0 until arr.length()).map { PayslipRow.fromJson(arr.getJSONObject(it)) }
            }

            return SalaryProfile(
                id = id,
                profileName = name,
                meta = SalaryMeta.fromJson(o.optJSONObject("meta")),
                shifts = shifts,
                dailyInputs = dInputs,
                params = params,
                daily = parseFormulaObj(o.optJSONObject("daily")),
                monthly = parseFormulaObj(o.optJSONObject("monthly")),
                payslipIncome = parseRows(o.optJSONArray("payslipIncome")),
                payslipDeductions = parseRows(o.optJSONArray("payslipDeductions"))
            )
        }
    }
}

object WorkStatus {
    const val WORK = "WORK"
    const val NIGHT = "NIGHT"
    const val LEAVE = "LEAVE"
    const val OFF = "OFF"
}

data class CardPunchEntry(
    val id: String,
    val time: String,
    val label: String = "",
    val photoPath: String = "",
    val telegramSent: Boolean = false,
    val telegramMessageId: Long = 0L
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("time", time)
        if (label.isNotEmpty()) put("label", label)
        if (photoPath.isNotEmpty()) put("photoPath", photoPath)
        if (telegramSent) put("telegramSent", true)
        if (telegramMessageId != 0L) put("telegramMessageId", telegramMessageId)
    }

    companion object {
        fun fromJson(o: JSONObject): CardPunchEntry = CardPunchEntry(
            id = o.optString("id", "p_${System.nanoTime()}"),
            time = o.optString("time", ""),
            label = o.optString("label", ""),
            photoPath = o.optString("photoPath", ""),
            telegramSent = o.optBoolean("telegramSent", false),
            telegramMessageId = o.optLong("telegramMessageId", 0L)
        )
    }
}

data class WorkDayRecord(
    val dateKey: String,
    val status: String = WorkStatus.WORK,
    val shiftId: String = "hanh_chinh",
    val shiftLabel: String = "Hành chính (08:00 - 17:00)",
    val shiftCode: Int = 0,
    val startTime: String = "08:00",
    val endTime: String = "17:00",
    val breakHours: Double = 1.0,
    val cong: Double = 1.0,
    val ot: Double = 0.0,
    val isHoliday: Boolean = false,
    val customInputs: Map<String, Double> = emptyMap(),
    val punches: List<CardPunchEntry> = emptyList(),
    val note: String = ""
) {
    val isNight: Boolean get() = status == WorkStatus.NIGHT
    val isLeave: Boolean get() = status == WorkStatus.LEAVE
    val isOff: Boolean get() = status == WorkStatus.OFF
    val hasWork: Boolean get() = status == WorkStatus.WORK || status == WorkStatus.NIGHT

    fun grossHours(): Double = TimeHelper.calcDurationHours(startTime, endTime)
    fun netWorkHours(): Double = if (!hasWork) 0.0 else max(0.0, grossHours() - breakHours)

    fun toJson(): JSONObject = JSONObject().apply {
        put("dateKey", dateKey)
        put("status", status)
        put("shiftId", shiftId)
        put("shiftLabel", shiftLabel)
        put("shiftCode", shiftCode)
        put("startTime", startTime)
        put("endTime", endTime)
        put("breakHours", breakHours)
        put("cong", cong)
        put("ot", ot)
        if (isHoliday) put("isHoliday", true)
        if (customInputs.isNotEmpty()) {
            put("customInputs", JSONObject().apply {
                customInputs.forEach { (k, v) -> put(k, v) }
            })
        }
        if (punches.isNotEmpty()) {
            put("punches", JSONArray().apply {
                punches.forEach { put(it.toJson()) }
            })
        }
        if (note.isNotEmpty()) put("note", note)
    }

    companion object {
        fun fromJson(o: JSONObject): WorkDayRecord {
            val cMap = LinkedHashMap<String, Double>()
            val cObj = o.optJSONObject("customInputs")
            if (cObj != null) {
                val it = cObj.keys()
                while (it.hasNext()) {
                    val k = it.next()
                    cMap[k] = cObj.optDouble(k, 0.0)
                }
            }
            val pArr = o.optJSONArray("punches")
            val pList = if (pArr != null) {
                (0 until pArr.length()).map { CardPunchEntry.fromJson(pArr.getJSONObject(it)) }
            } else {
                emptyList()
            }
            return WorkDayRecord(
                dateKey = o.getString("dateKey"),
                status = o.optString("status", WorkStatus.WORK),
                shiftId = o.optString("shiftId", "hanh_chinh"),
                shiftLabel = o.optString("shiftLabel", ""),
                shiftCode = o.optInt("shiftCode", 0),
                startTime = o.optString("startTime", "08:00"),
                endTime = o.optString("endTime", "17:00"),
                breakHours = o.optDouble("breakHours", 0.0),
                cong = o.optDouble("cong", 1.0),
                ot = o.optDouble("ot", 0.0),
                isHoliday = o.optBoolean("isHoliday", false),
                customInputs = cMap,
                punches = pList,
                note = o.optString("note", "")
            )
        }
    }
}

data class DailyCalcResult(
    val record: WorkDayRecord,
    val dayOfMonth: Int,
    val dowLabel: String,
    val isSunday: Boolean,
    val values: Map<String, Double>,
    val error: String? = null
)

data class MonthlyCalcResult(
    val profile: SalaryProfile,
    val year: Int,
    val month: Int,
    val daysInMonth: Int,
    val sundaysInMonth: Int,
    val days: List<DailyCalcResult>,
    val values: Map<String, Double>,
    val totalCong: Double,
    val totalCongQd: Double,
    val totalOt: Double,
    val totalHours: Double,
    val sumDailyIncome: Double,
    val errors: List<String>
)

data class TelegramConfig(
    val botToken: String = "",
    val chatId: String = "",
    val autoUpload: Boolean = true
) {
    val isConfigured: Boolean get() = botToken.isNotBlank() && chatId.isNotBlank()
}

object TimeHelper {
    fun parseMinutes(hhmm: String): Int {
        val clean = hhmm.trim().replace("h", ":").replace("H", ":")
        val parts = clean.split(":")
        val h = parts.getOrNull(0)?.trim()?.toIntOrNull()?.coerceIn(0, 23) ?: 0
        val m = parts.getOrNull(1)?.trim()?.toIntOrNull()?.coerceIn(0, 59) ?: 0
        return h * 60 + m
    }

    fun toDecimalHour(hhmm: String): Double = parseMinutes(hhmm) / 60.0

    fun calcDurationHours(start: String, end: String): Double {
        val s = parseMinutes(start)
        val e = parseMinutes(end)
        val diff = if (e > s) (e - s) else if (e < s) (24 * 60 - s + e) else 0
        return diff / 60.0
    }

    fun countSundaysInMonth(year: Int, month: Int): Int {
        val cal = Calendar.getInstance().apply { set(year, month - 1, 1) }
        val maxDay = cal.getActualMaximum(Calendar.DAY_OF_MONTH)
        var count = 0
        for (d in 1..maxDay) {
            cal.set(year, month - 1, d)
            if (cal.get(Calendar.DAY_OF_WEEK) == Calendar.SUNDAY) count++
        }
        return count
    }
}

fun makeDateKey(year: Int, month: Int, day: Int): String =
    String.format(Locale.US, "%04d-%02d-%02d", year, month, day)

fun formatVnd(value: Double): String {
    val safe = if (value.isNaN() || value.isInfinite()) 0L else round(value).toLong()
    val sym = DecimalFormatSymbols(Locale("vi", "VN")).apply {
        groupingSeparator = '.'
        decimalSeparator = ','
    }
    return DecimalFormat("#,##0", sym).format(safe)
}

fun formatNum(value: Double): String {
    if (value.isNaN() || value.isInfinite()) return "0"
    val r = round(value)
    return if (abs(value - r) < 0.001) r.toLong().toString()
    else String.format(Locale.US, "%.2f", value).trimEnd('0').trimEnd('.')
}

fun formatHoursLabel(hours: Double): String {
    if (hours <= 0.0) return "0h"
    val h = hours.toInt()
    val m = round((hours - h) * 60).toInt()
    return if (m == 0) "${h}h" else "${h}h${String.format(Locale.US, "%02d", m)}"
}

val SALARY_PROMPT_TEMPLATE: String = """
Hãy chuyển cách tính lương / thu nhập của công ty hoặc công việc tôi mô tả (hoặc từ ảnh đính kèm) thành DUY NHẤT 1 khối JSON hợp lệ, KHÔNG kèm giải thích.

Quy tắc cấu trúc JSON:
- "profileName": tên gợi nhớ (VD: "Công ty ABC - 3 Ca", "Thời vụ KCN", "Chạy GrabBike")
- "meta": { "company", "address", "empId", "empName", "role", "hoursPerDay": 8 }
- "shifts": danh sách các ca làm của công việc này (nếu có):
  [{ "id": "ca1", "label": "Ca 1 (06:00 - 14:00)", "start": "06:00", "end": "14:00", "breakHours": 0, "isNight": false, "shiftCode": 1 }]
- "dailyInputs": mảng ô nhập thêm mỗi ngày NẾU công việc cần nhập số liệu riêng theo ngày (VD chạy xe thì có doanh_thu, so_chuyen, tien_xang; làm công ty bình thường thì để mảng rỗng []):
  [{ "key": "doanh_thu", "label": "Doanh thu ngày (đ)", "default": 0 }]
- "params": mảng các thông số lương, trợ cấp, hệ số, mức đóng BHXH [{ "key", "label", "value" }] (key viết thường không dấu, dùng gạch dưới).
- "daily": object công thức tính cho từng ngày theo thứ tự từ trên xuống.
  Biến hệ thống mỗi ngày:
  + cong (số công ngày đó), gio_lam (giờ làm thực tế đã trừ giờ nghỉ), tong_gio_tai_xuong (tổng giờ từ lúc vào tới lúc ra), gio_nghi, gio_tu, gio_den, ot (giờ tăng ca)
  + ca (mã ca: 1, 2, 3, 12, 0...), is_ca1, is_ca2, is_ca3, is_ca12, is_hc, is_dem (1=Ca đêm)
  + is_cn (1=Chủ nhật), is_le (1=Lễ), is_phep (1=Nghỉ phép), is_nghi (1=Nghỉ không lương), has_work (1=Có đi làm)
  + so_ngay_thang (28..31), so_cn_thang (4 hoặc 5 Chủ nhật trong tháng — dùng công thức "so_ngay_thang - so_cn_thang" nếu công ty tính công chuẩn theo lịch tháng 23/24/26/27 ngày!)
  + so_lan_bam_the (số lần bấm thẻ trong ngày) + mọi key khai báo trong "dailyInputs".
  Nên có các key đầu ra mỗi ngày: luong_1_cong, cong_qd, tien_cong, tien_ot, phu_cap, thuc_nhan.
- "monthly": object công thức tổng tháng theo thứ tự từ trên xuống.
  Biến hệ thống: tong_cong, tong_cong_qd, tong_ot, tong_gio, so_ngay_lam, so_ngay_phep, so_ngay_nghi, so_ngay_thang, so_cn_thang.
  Hàm hỗ trợ: if(dk, dung, sai), min(a,b), max(a,b), round(x), floor(x), ceil(x), abs(x), sum(bieu_thuc), sum_if(dk, bieu_thuc), count_if(dk).
  Toán tử: + - * / ( ) == != >= <= > < && ||
  Bắt buộc có các key: tong_thu_nhap, tong_tru, thuc_linh.
- "payslipIncome": mảng dòng bảng thu nhập [{ "stt", "label", "sub", "key", "bold" }] ("sub" có thể chèn {ten_bien}).
- "payslipDeductions": mảng dòng bảng khấu trừ (BHXH, thuế, tạm ứng...) [{ "stt", "label", "sub", "key", "bold" }].

Dưới đây là thông tin lương / công việc của tôi:
[DÁN MÔ TẢ HOẶC ĐÍNH KÈM ẢNH BẢNG LƯƠNG / CHÍNH SÁCH TẠI ĐÂY]
""".trimIndent()
