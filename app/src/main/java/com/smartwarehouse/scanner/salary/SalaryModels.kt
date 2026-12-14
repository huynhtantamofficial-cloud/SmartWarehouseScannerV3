package com.smartwarehouse.scanner.salary

import org.json.JSONArray
import org.json.JSONObject
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Locale
import kotlin.math.abs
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
                hoursPerDay = o.optDouble("hoursPerDay", 8.0).takeIf { it > 0 } ?: 8.0
            )
        }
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
                o.optJSONObject("meta")?.optString("company", "")?.ifBlank { "Mẫu lương mới" } ?: "Mẫu lương mới"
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
                params = params,
                daily = parseFormulaObj(o.optJSONObject("daily")),
                monthly = parseFormulaObj(o.optJSONObject("monthly")),
                payslipIncome = parseRows(o.optJSONArray("payslipIncome")),
                payslipDeductions = parseRows(o.optJSONArray("payslipDeductions"))
            )
        }

        fun defaultKahong(): SalaryProfile = SalaryProfile(
            id = "default_kahong",
            profileName = "Công ty Kahong - Đồng An 2",
            meta = SalaryMeta(
                company = "Công ty Kahong",
                address = "Đồng An 2",
                empId = "V29859",
                empName = "Huỳnh Tấn Tam",
                role = "Nhân Viên Kho SMT",
                hoursPerDay = 8.0
            ),
            params = listOf(
                SalaryParam("luong_cb", "Lương đóng BHBB", 5310000.0),
                SalaryParam("cong_chuan", "Ngày công chuẩn", 27.0),
                SalaryParam("pc_thang", "Tổng phụ cấp tháng", 1100000.0),
                SalaryParam("pc_khao_hach", "Khảo hạch / công", 85000.0),
                SalaryParam("hs_cn", "Hệ số công Chủ nhật", 2.0),
                SalaryParam("hs_ot_thuong", "Hệ số OT ngày thường", 1.5),
                SalaryParam("hs_ot_cn", "Hệ số OT Chủ nhật", 2.0)
            ),
            daily = listOf(
                FormulaEntry("luong_1_cong", "luong_cb / cong_chuan"),
                FormulaEntry("luong_1_gio", "luong_1_cong / 8"),
                FormulaEntry("cong_qd", "cong * if(is_cn == 1, hs_cn, 1)"),
                FormulaEntry("tien_cong", "cong_qd * luong_1_cong"),
                FormulaEntry("tien_ot", "ot * luong_1_gio * if(is_cn == 1, hs_ot_cn, hs_ot_thuong)"),
                FormulaEntry("phu_cap", "cong * pc_khao_hach"),
                FormulaEntry("thuc_nhan", "tien_cong + tien_ot + phu_cap")
            ),
            monthly = listOf(
                FormulaEntry("luong_1_cong", "luong_cb / cong_chuan"),
                FormulaEntry("ot_150_h", "sum_if(is_cn == 0, ot)"),
                FormulaEntry("ot_200_h", "sum_if(is_cn == 1, ot)"),
                FormulaEntry("luong_chinh", "sum(tien_cong)"),
                FormulaEntry("tien_khao_hach", "sum(phu_cap)"),
                FormulaEntry("tong_pc", "pc_thang + tien_khao_hach"),
                FormulaEntry("tien_ot_150", "ot_150_h * (luong_1_cong / 8) * hs_ot_thuong"),
                FormulaEntry("tien_ot_200", "ot_200_h * (luong_1_cong / 8) * hs_ot_cn"),
                FormulaEntry("tong_ot", "tien_ot_150 + tien_ot_200"),
                FormulaEntry("tong_thu_nhap", "luong_chinh + tong_pc + tong_ot"),
                FormulaEntry("bhbb", "0"),
                FormulaEntry("thue_tncn", "0"),
                FormulaEntry("tam_ung", "0"),
                FormulaEntry("tru_khac", "0"),
                FormulaEntry("tong_tru", "bhbb + thue_tncn + tam_ung + tru_khac"),
                FormulaEntry("thuc_linh", "tong_thu_nhap - tong_tru")
            ),
            payslipIncome = listOf(
                PayslipRow("1", "Lương chính", "{tong_cong_qd} công × {luong_1_cong}", "luong_chinh", true),
                PayslipRow("2", "Phụ cấp", "", "tong_pc", true),
                PayslipRow("2,1", "Tổng phụ cấp", "", "pc_thang", false),
                PayslipRow("2,2", "Khảo Hạch", "{tong_cong} công", "tien_khao_hach", false),
                PayslipRow("3", "Tăng ca", "", "tong_ot", true),
                PayslipRow("3,1", "Tăng ca 150%", "{ot_150_h}h", "tien_ot_150", false),
                PayslipRow("3,2", "Tăng ca 200%", "{ot_200_h}h", "tien_ot_200", false)
            ),
            payslipDeductions = listOf(
                PayslipRow("1", "Bảo hiểm bắt buộc", "", "bhbb", false),
                PayslipRow("2", "Thuế thu nhập cá nhân", "", "thue_tncn", false),
                PayslipRow("3", "Tạm ứng", "", "tam_ung", false),
                PayslipRow("4", "Khác", "", "tru_khac", false)
            )
        )
    }
}

object WorkStatus {
    const val WORK = "WORK"
    const val NIGHT = "NIGHT"
    const val LEAVE = "LEAVE"
    const val OFF = "OFF"
}

data class WorkDayRecord(
    val dateKey: String,
    val status: String = WorkStatus.WORK,
    val cong: Double = 1.0,
    val ot: Double = 0.0,
    val isHoliday: Boolean = false,
    val note: String = ""
) {
    val isNight: Boolean get() = status == WorkStatus.NIGHT
    val isLeave: Boolean get() = status == WorkStatus.LEAVE
    val isOff: Boolean get() = status == WorkStatus.OFF
    val hasWork: Boolean get() = status == WorkStatus.WORK || status == WorkStatus.NIGHT

    fun toJson(): JSONObject = JSONObject().apply {
        put("dateKey", dateKey)
        put("status", status)
        put("cong", cong)
        put("ot", ot)
        if (isHoliday) put("isHoliday", true)
        if (note.isNotEmpty()) put("note", note)
    }

    companion object {
        fun fromJson(o: JSONObject): WorkDayRecord = WorkDayRecord(
            dateKey = o.getString("dateKey"),
            status = o.optString("status", WorkStatus.WORK),
            cong = o.optDouble("cong", 1.0),
            ot = o.optDouble("ot", 0.0),
            isHoliday = o.optBoolean("isHoliday", false),
            note = o.optString("note", "")
        )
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
    val days: List<DailyCalcResult>,
    val values: Map<String, Double>,
    val totalCong: Double,
    val totalCongQd: Double,
    val totalOt: Double,
    val totalHours: Double,
    val sumDailyIncome: Double,
    val errors: List<String>
)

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
Hãy chuyển cách tính lương công ty tôi (từ mô tả hoặc ảnh phiếu lương đính kèm) thành DUY NHẤT 1 khối JSON hợp lệ, KHÔNG kèm giải thích.

Quy tắc cấu trúc JSON:
- "profileName": tên mẫu lương
- "meta": { "company", "address", "empId", "empName", "role", "hoursPerDay": 8 }
- "params": mảng các thông số dễ chỉnh [{ "key", "label", "value" }] (key viết thường không dấu, dùng gạch dưới)
- "daily": object công thức tính cho từng ngày theo thứ tự từ trên xuống.
  Biến hệ thống mỗi ngày: cong, ot, gio, is_cn (1=Chủ nhật), is_le (1=Lễ), is_dem (1=Ca đêm), is_phep (1=Nghỉ phép), is_nghi (1=Nghỉ không lương), has_work (1=Có đi làm).
  Nên có các key: luong_1_cong, cong_qd, tien_cong, tien_ot, phu_cap, thuc_nhan.
- "monthly": object công thức tổng tháng theo thứ tự từ trên xuống.
  Biến hệ thống: tong_cong, tong_cong_qd, tong_ot, tong_gio, so_ngay_lam, so_ngay_phep, so_ngay_nghi.
  Hàm hỗ trợ: if(dk, dung, sai), min(a,b), max(a,b), round(x), floor(x), ceil(x), abs(x), sum(bieu_thuc), sum_if(dk, bieu_thuc), count_if(dk).
  Toán tử: + - * / ( ) == != >= <= > < && ||
  Bắt buộc có các key: tong_thu_nhap, tong_tru, thuc_linh.
- "payslipIncome": mảng dòng bảng thu nhập [{ "stt", "label", "sub", "key", "bold" }] ("sub" có thể chèn {ten_bien}).
- "payslipDeductions": mảng dòng bảng khấu trừ [{ "stt", "label", "sub", "key", "bold" }].

Dưới đây là thông tin lương công ty tôi:
[DÁN MÔ TẢ HOẶC ĐÍNH KÈM ẢNH PHIẾU LƯƠNG TẠI ĐÂY]
""".trimIndent()
