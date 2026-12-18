package com.smartwarehouse.scanner.search

import java.io.ByteArrayOutputStream
import java.util.Calendar
import java.util.Locale
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

data class ExpenseEntry(
    val id: String = UUID.randomUUID().toString(),
    val timestampMs: Long = System.currentTimeMillis(),
    val dayKey: String = "",
    val isIncome: Boolean = false,
    val amountVnd: Long = 0L,
    val reason: String = "",
    val location: String = "",
    val sourceTag: String = "Chi tiêu riêng"
) {
    fun signedAmount(): Long = if (isIncome) amountVnd else -amountVnd
}

data class ExpenseWeekDayInfo(
    val dayIndexInWeek: Int,       // 0 = Thứ 2 .. 6 = Chủ Nhật
    val weekNumber: Int,           // ISO Week 1..53
    val isoYear: Int,
    val dayOfWeekLabel: String,    // "Thứ 2".."Chủ Nhật"
    val shortDow: String,          // "T2".."CN"
    val dateStr: String,           // "18/12/2026"
    val sheetName: String,         // "T6 18-12-2026"
    val fullDatePrefix: String,    // "Tuần 51 - Thứ 6, 18/12/2026"
    val dayKey: String             // "18thg12nam2026"
)

data class WeeklyProgressSummary(
    val rankText: String = "Lv.1/100",
    val totalXp: Int = 0,
    val streakDays: Int = 0,
    val completedTasks: Int = 0,
    val totalTasks: Int = 0,
    val dailyBudgetLimitVnd: Long = 80_000L,
    val temptationSavedTotalVnd: Long = 0L,
    val goldSavedChi: Double = 0.0,
    val goldGoalChi: Double = 50.0,
    val goldSavedCashVnd: Long = 0L,
    val parentsSentThisMonth: Boolean = false,
    val businessSavedVnd: Long = 0L,
    val businessGoalVnd: Long = 50_000_000L
)

object WeeklyExpenseXlsxExporter {

    private fun isoCalendar(ms: Long): Calendar {
        return Calendar.getInstance().apply {
            firstDayOfWeek = Calendar.MONDAY
            minimalDaysInFirstWeek = 4
            timeInMillis = ms
        }
    }

    fun formatDayKeyFromMs(ms: Long): String {
        val c = Calendar.getInstance().apply { timeInMillis = ms }
        val d = c.get(Calendar.DAY_OF_MONTH)
        val m = c.get(Calendar.MONTH) + 1
        val y = c.get(Calendar.YEAR)
        return "${d}thg${m}nam${y}"
    }

    fun shortenLocation(raw: String, maxLen: Int = 34): String {
        var s = raw.trim()
        if (s.isBlank()) return ""
        s = s.replace(Regex("\\s*\\(-?\\d+\\.\\d+,\\s*-?\\d+\\.\\d+\\)\\s*$"), "")
        s = s.replace(Regex("^[A-Z0-9]{4,8}\\+[A-Z0-9]{2,4},?\\s*"), "")
        s = s.replace(Regex(",?\\s*(Việt Nam|Vietnam)\\s*$", RegexOption.IGNORE_CASE), "")
        val parts = s.split(",")
            .map { it.trim() }
            .filter { it.isNotBlank() && !it.matches(Regex("^\\d{5,6}$")) }
        val picked = when {
            parts.size >= 3 -> {
                val first = parts[0]
                val ward = parts.drop(1).firstOrNull { p ->
                    p.startsWith("P.", true) || p.startsWith("Phường", true) ||
                        p.startsWith("Xã", true) || p.startsWith("Thới", true) || p.startsWith("TT.", true)
                } ?: parts[1]
                if (first.equals(ward, ignoreCase = true)) first else "$first, $ward"
            }
            parts.size == 2 -> "${parts[0]}, ${parts[1]}"
            parts.size == 1 -> parts[0]
            else -> s
        }.trim().trimEnd(',').trim()

        return if (picked.length <= maxLen) picked else picked.take(maxLen - 1).trimEnd() + "…"
    }

    fun dayOfWeekVietnamese(calDow: Int): Pair<String, String> = when (calDow) {
        Calendar.MONDAY -> "Thứ 2" to "T2"
        Calendar.TUESDAY -> "Thứ 3" to "T3"
        Calendar.WEDNESDAY -> "Thứ 4" to "T4"
        Calendar.THURSDAY -> "Thứ 5" to "T5"
        Calendar.FRIDAY -> "Thứ 6" to "T6"
        Calendar.SATURDAY -> "Thứ 7" to "T7"
        else -> "Chủ Nhật" to "CN"
    }

    fun weekMondayMs(anchorMs: Long): Long {
        val c = isoCalendar(anchorMs)
        c.set(Calendar.HOUR_OF_DAY, 0)
        c.set(Calendar.MINUTE, 0)
        c.set(Calendar.SECOND, 0)
        c.set(Calendar.MILLISECOND, 0)
        val dow = c.get(Calendar.DAY_OF_WEEK)
        val deltaToMon = when (dow) {
            Calendar.MONDAY -> 0
            Calendar.TUESDAY -> -1
            Calendar.WEDNESDAY -> -2
            Calendar.THURSDAY -> -3
            Calendar.FRIDAY -> -4
            Calendar.SATURDAY -> -5
            else -> -6
        }
        c.add(Calendar.DAY_OF_MONTH, deltaToMon)
        return c.timeInMillis
    }

    fun weekDaysFor(anchorMs: Long): List<ExpenseWeekDayInfo> {
        val monMs = weekMondayMs(anchorMs)
        val baseCal = isoCalendar(monMs)
        val weekNum = baseCal.get(Calendar.WEEK_OF_YEAR)
        val isoYear = run {
            val thu = isoCalendar(monMs).apply { add(Calendar.DAY_OF_MONTH, 3) }
            thu.get(Calendar.YEAR)
        }
        return (0 until 7).map { idx ->
            val c = isoCalendar(monMs).apply { add(Calendar.DAY_OF_MONTH, idx) }
            val d = c.get(Calendar.DAY_OF_MONTH)
            val m = c.get(Calendar.MONTH) + 1
            val y = c.get(Calendar.YEAR)
            val (dowFull, dowShort) = dayOfWeekVietnamese(c.get(Calendar.DAY_OF_WEEK))
            val dd = d.toString().padStart(2, '0')
            val mm = m.toString().padStart(2, '0')
            val dateStr = "$dd/$mm/$y"
            val sheetName = sanitizeSheetName("$dowShort $dd-$mm-$y")
            ExpenseWeekDayInfo(
                dayIndexInWeek = idx,
                weekNumber = weekNum,
                isoYear = isoYear,
                dayOfWeekLabel = dowFull,
                shortDow = dowShort,
                dateStr = dateStr,
                sheetName = sheetName,
                fullDatePrefix = "Tuần $weekNum - $dowFull, $dateStr",
                dayKey = "${d}thg${m}nam${y}"
            )
        }
    }

    fun formatFullDateCell(timestampMs: Long): String {
        val c = isoCalendar(timestampMs)
        val weekNum = c.get(Calendar.WEEK_OF_YEAR)
        val (dowFull, _) = dayOfWeekVietnamese(c.get(Calendar.DAY_OF_WEEK))
        val dd = c.get(Calendar.DAY_OF_MONTH).toString().padStart(2, '0')
        val mm = (c.get(Calendar.MONTH) + 1).toString().padStart(2, '0')
        val yyyy = c.get(Calendar.YEAR)
        val hh = c.get(Calendar.HOUR_OF_DAY).toString().padStart(2, '0')
        val min = c.get(Calendar.MINUTE).toString().padStart(2, '0')
        return "Tuần $weekNum - $dowFull, $dd/$mm/$yyyy $hh:$min"
    }

    fun sanitizeSheetName(raw: String): String {
        val cleaned = raw.replace(Regex("[\\\\/?*\\[\\]:]"), "-").trim()
        return if (cleaned.length <= 31) cleaned else cleaned.take(31)
    }

    private fun xmlEsc(raw: String): String {
        val sb = StringBuilder(raw.length + 16)
        for (ch in raw) {
            when (ch) {
                '&' -> sb.append("&amp;")
                '<' -> sb.append("&lt;")
                '>' -> sb.append("&gt;")
                '"' -> sb.append("&quot;")
                '\'' -> sb.append("&apos;")
                else -> {
                    if (ch == '\t' || ch == '\n' || ch == '\r' || ch.code >= 0x20) {
                        sb.append(ch)
                    }
                }
            }
        }
        return sb.toString()
    }

    private fun cellInlineStr(ref: String, text: String, style: Int): String {
        return """<c r="$ref" t="inlineStr" s="$style"><is><t xml:space="preserve">${xmlEsc(text)}</t></is></c>"""
    }

    private fun cellNum(ref: String, value: Number, style: Int): String {
        return """<c r="$ref" s="$style"><v>$value</v></c>"""
    }

    private fun cellFormulaNum(ref: String, formula: String, cachedValue: Number, style: Int): String {
        return """<c r="$ref" s="$style"><f>${xmlEsc(formula)}</f><v>$cachedValue</v></c>"""
    }

    private fun cellFormulaStr(ref: String, formula: String, cachedStr: String, style: Int): String {
        return """<c r="$ref" t="str" s="$style"><f>${xmlEsc(formula)}</f><v>${xmlEsc(cachedStr)}</v></c>"""
    }

    private fun buildStylesXml(): String = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<styleSheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
  <numFmts count="3">
    <numFmt numFmtId="164" formatCode="+#,##0;-#,##0;0"/>
    <numFmt numFmtId="165" formatCode="#,##0"/>
    <numFmt numFmtId="166" formatCode="0.0%"/>
  </numFmts>
  <fonts count="6">
    <font><sz val="11"/><name val="Arial"/></font>
    <font><b/><sz val="13"/><color rgb="FFFFFFFF"/><name val="Arial"/></font>
    <font><b/><sz val="11"/><color rgb="FFFFFFFF"/><name val="Arial"/></font>
    <font><b/><sz val="11"/><color rgb="FF004D40"/><name val="Arial"/></font>
    <font><b/><sz val="11"/><color rgb="FF1B5E20"/><name val="Arial"/></font>
    <font><b/><sz val="11"/><color rgb="FFB71C1C"/><name val="Arial"/></font>
  </fonts>
  <fills count="7">
    <fill><patternFill patternType="none"/></fill>
    <fill><patternFill patternType="gray125"/></fill>
    <fill><patternFill patternType="solid"><fgColor rgb="FF004D40"/></patternFill></fill>
    <fill><patternFill patternType="solid"><fgColor rgb="FF00695C"/></patternFill></fill>
    <fill><patternFill patternType="solid"><fgColor rgb="FFE0F2F1"/></patternFill></fill>
    <fill><patternFill patternType="solid"><fgColor rgb="FFFFF8E1"/></patternFill></fill>
    <fill><patternFill patternType="solid"><fgColor rgb="FFE8F5E9"/></patternFill></fill>
  </fills>
  <borders count="2">
    <border><left/><right/><top/><bottom/><diagonal/></border>
    <border>
      <left style="thin"><color rgb="FFB0BEC5"/></left>
      <right style="thin"><color rgb="FFB0BEC5"/></right>
      <top style="thin"><color rgb="FFB0BEC5"/></top>
      <bottom style="thin"><color rgb="FFB0BEC5"/></bottom>
      <diagonal/>
    </border>
  </borders>
  <cellStyleXfs count="1"><xf numFmtId="0" fontId="0" fillId="0" borderId="0"/></cellStyleXfs>
  <cellXfs count="13">
    <xf numFmtId="0" fontId="0" fillId="0" borderId="0" xfId="0"/>
    <xf numFmtId="0" fontId="1" fillId="2" borderId="0" xfId="0" applyFont="1" applyFill="1" applyAlignment="1"><alignment vertical="center"/></xf>
    <xf numFmtId="0" fontId="2" fillId="3" borderId="1" xfId="0" applyFont="1" applyFill="1" applyBorder="1" applyAlignment="1"><alignment horizontal="center" vertical="center" wrapText="1"/></xf>
    <xf numFmtId="0" fontId="0" fillId="0" borderId="1" xfId="0" applyBorder="1" applyAlignment="1"><alignment vertical="center" wrapText="1"/></xf>
    <xf numFmtId="164" fontId="0" fillId="0" borderId="1" xfId="0" applyNumberFormat="1" applyBorder="1" applyAlignment="1"><alignment horizontal="right" vertical="center"/></xf>
    <xf numFmtId="165" fontId="0" fillId="0" borderId="1" xfId="0" applyNumberFormat="1" applyBorder="1" applyAlignment="1"><alignment horizontal="right" vertical="center"/></xf>
    <xf numFmtId="0" fontId="3" fillId="4" borderId="1" xfId="0" applyFont="1" applyFill="1" applyBorder="1" applyAlignment="1"><alignment vertical="center"/></xf>
    <xf numFmtId="165" fontId="3" fillId="5" borderId="1" xfId="0" applyNumberFormat="1" applyFont="1" applyFill="1" applyBorder="1" applyAlignment="1"><alignment horizontal="right" vertical="center"/></xf>
    <xf numFmtId="0" fontId="4" fillId="6" borderId="1" xfId="0" applyFont="1" applyFill="1" applyBorder="1" applyAlignment="1"><alignment horizontal="center" vertical="center"/></xf>
    <xf numFmtId="0" fontId="5" fillId="5" borderId="1" xfId="0" applyFont="1" applyFill="1" applyBorder="1" applyAlignment="1"><alignment horizontal="center" vertical="center"/></xf>
    <xf numFmtId="0" fontId="0" fillId="0" borderId="1" xfId="0" applyBorder="1" applyAlignment="1"><alignment horizontal="center" vertical="center"/></xf>
    <xf numFmtId="166" fontId="3" fillId="5" borderId="1" xfId="0" applyNumberFormat="1" applyFont="1" applyFill="1" applyBorder="1" applyAlignment="1"><alignment horizontal="right" vertical="center"/></xf>
    <xf numFmtId="164" fontId="3" fillId="5" borderId="1" xfId="0" applyNumberFormat="1" applyFont="1" applyFill="1" applyBorder="1" applyAlignment="1"><alignment horizontal="right" vertical="center"/></xf>
  </cellXfs>
  <cellStyles count="1"><cellStyle name="Normal" xfId="0" builtinId="0"/></cellStyles>
</styleSheet>"""

    private fun buildDaySheetXml(
        day: ExpenseWeekDayInfo,
        dayEntries: List<ExpenseEntry>,
        dailyBudgetLimitVnd: Long
    ): String {
        val sorted = dayEntries.sortedBy { it.timestampMs }
        val totalIncome = sorted.filter { it.isIncome }.sumOf { it.amountVnd }
        val totalExpense = sorted.filter { !it.isIncome }.sumOf { it.amountVnd }
        val net = totalIncome - totalExpense
        val savedVsBudget = dailyBudgetLimitVnd - totalExpense
        val statusStr = if (totalExpense <= dailyBudgetLimitVnd) "Đạt" else "Vượt mức"

        val sb = StringBuilder(4096)
        sb.append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        sb.append("""<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">""")
        sb.append("<cols>")
        sb.append("""<col min="1" max="1" width="35" customWidth="1"/>""")
        sb.append("""<col min="2" max="2" width="17" customWidth="1"/>""")
        sb.append("""<col min="3" max="3" width="32" customWidth="1"/>""")
        sb.append("""<col min="4" max="4" width="26" customWidth="1"/>""")
        sb.append("""<col min="5" max="5" width="16" customWidth="1"/>""")
        sb.append("""<col min="6" max="6" width="3" customWidth="1"/>""")
        sb.append("""<col min="7" max="7" width="24" customWidth="1"/>""")
        sb.append("""<col min="8" max="8" width="18" customWidth="1"/>""")
        sb.append("</cols>")
        sb.append("<sheetData>")

        sb.append("""<row r="1" ht="26" customHeight="1">""")
        sb.append(cellInlineStr("A1", "CHI TIÊU NGÀY: ${day.fullDatePrefix}", 1))
        sb.append(cellInlineStr("B1", "", 1))
        sb.append(cellInlineStr("C1", "", 1))
        sb.append(cellInlineStr("D1", "", 1))
        sb.append(cellInlineStr("E1", "", 1))
        sb.append(cellInlineStr("G1", "TÓM TẮT NGÀY", 1))
        sb.append(cellInlineStr("H1", "", 1))
        sb.append("</row>")

        val sideRows: Map<Int, String> = mapOf(
            2 to (cellInlineStr("G2", "Chỉ tiêu", 2) + cellInlineStr("H2", "Giá trị", 2)),
            3 to (cellInlineStr("G3", "Số giao dịch", 6) + cellFormulaNum("H3", "COUNTA(C3:C500)", sorted.size, 10)),
            4 to (cellInlineStr("G4", "Tổng Thu (+)", 6) + cellFormulaNum("H4", "SUMIF(B3:B500,\">0\")", totalIncome, 7)),
            5 to (cellInlineStr("G5", "Tổng Chi (-)", 6) + cellFormulaNum("H5", "ABS(SUMIF(B3:B500,\"<0\"))", totalExpense, 7)),
            6 to (cellInlineStr("G6", "Còn lại (Thu - Chi)", 6) + cellFormulaNum("H6", "SUM(B3:B500)", net, 12)),
            7 to (cellInlineStr("G7", "Hạn mức ngày", 6) + cellNum("H7", dailyBudgetLimitVnd, 5)),
            8 to (cellInlineStr("G8", "Tiết kiệm / Vượt", 6) + cellFormulaNum("H8", "H7-H5", savedVsBudget, 12)),
            9 to (cellInlineStr("G9", "Đánh giá ngày", 6) + cellFormulaStr("H9", "IF(H5<=H7,\"Đạt\",\"Vượt mức\")", statusStr, if (totalExpense <= dailyBudgetLimitVnd) 8 else 9))
        )

        sb.append("""<row r="2" ht="24" customHeight="1">""")
        sb.append(cellInlineStr("A2", "Ngày (Tuần - Thứ - Ngày/Tháng/Năm)", 2))
        sb.append(cellInlineStr("B2", "Số tiền (VNĐ)", 2))
        sb.append(cellInlineStr("C2", "Lý do", 2))
        sb.append(cellInlineStr("D2", "Vị trí", 2))
        sb.append(cellInlineStr("E2", "Nguồn", 2))
        sb.append(sideRows[2].orEmpty())
        sb.append("</row>")

        val maxRow = maxOf(9, sorted.size + 2)
        for (r in 3..maxRow) {
            val idx = r - 3
            sb.append("""<row r="$r" ht="20" customHeight="1">""")
            if (idx < sorted.size) {
                val e = sorted[idx]
                sb.append(cellInlineStr("A$r", formatFullDateCell(e.timestampMs), 3))
                sb.append(cellNum("B$r", e.signedAmount(), 4))
                sb.append(cellInlineStr("C$r", e.reason.ifBlank { if (e.isIncome) "Thu nhập" else "Chi tiêu" }, 3))
                sb.append(cellInlineStr("D$r", shortenLocation(e.location), 3))
                sb.append(cellInlineStr("E$r", e.sourceTag, 3))
            }
            sideRows[r]?.let { sb.append(it) }
            sb.append("</row>")
        }

        sb.append("</sheetData>")
        sb.append("""<mergeCells count="2"><mergeCell ref="A1:E1"/><mergeCell ref="G1:H1"/></mergeCells>""")
        sb.append("</worksheet>")
        return sb.toString()
    }

    private fun buildWeeklyReportSheetXml(
        days: List<ExpenseWeekDayInfo>,
        entriesByDayKey: Map<String, List<ExpenseEntry>>,
        summary: WeeklyProgressSummary
    ): String {
        val first = days.first()
        val last = days.last()
        val budget = summary.dailyBudgetLimitVnd

        var sumCount = 0
        var sumIncome = 0L
        var sumExpense = 0L
        var sumNet = 0L
        var sumBudget = 0L
        var sumSaved = 0L
        var passDays = 0
        var maxDayExpense = 0L

        val sb = StringBuilder(6144)
        sb.append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        sb.append("""<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">""")
        sb.append("<cols>")
        sb.append("""<col min="1" max="1" width="33" customWidth="1"/>""")
        sb.append("""<col min="2" max="2" width="11" customWidth="1"/>""")
        sb.append("""<col min="3" max="3" width="16" customWidth="1"/>""")
        sb.append("""<col min="4" max="4" width="16" customWidth="1"/>""")
        sb.append("""<col min="5" max="5" width="16" customWidth="1"/>""")
        sb.append("""<col min="6" max="6" width="16" customWidth="1"/>""")
        sb.append("""<col min="7" max="7" width="17" customWidth="1"/>""")
        sb.append("""<col min="8" max="8" width="15" customWidth="1"/>""")
        sb.append("</cols>")
        sb.append("<sheetData>")

        sb.append("""<row r="1" ht="28" customHeight="1">""")
        sb.append(cellInlineStr("A1", "BÁO CÁO THỐNG KÊ CHI TIÊU & TIẾN ĐỘ TUẦN ${first.weekNumber} (${first.dateStr} – ${last.dateStr})", 1))
        for (col in listOf("B", "C", "D", "E", "F", "G", "H")) sb.append(cellInlineStr("${col}1", "", 1))
        sb.append("</row>")

        sb.append("""<row r="2" ht="20" customHeight="1">""")
        sb.append(cellInlineStr("A2", "Hạn mức ngày: ${MinhDecisionEngine.formatVnd(budget)} | Hạn mức tuần: ${MinhDecisionEngine.formatVnd(budget * 7)} | ${summary.rankText}", 6))
        for (col in listOf("B", "C", "D", "E", "F", "G", "H")) sb.append(cellInlineStr("${col}2", "", 6))
        sb.append("</row>")

        sb.append("""<row r="4" ht="25" customHeight="1">""")
        sb.append(cellInlineStr("A4", "Ngày (Tuần - Thứ - Ngày/Tháng/Năm)", 2))
        sb.append(cellInlineStr("B4", "Số mục", 2))
        sb.append(cellInlineStr("C4", "Tổng Thu (+)", 2))
        sb.append(cellInlineStr("D4", "Tổng Chi (-)", 2))
        sb.append(cellInlineStr("E4", "Thu - Chi ròng", 2))
        sb.append(cellInlineStr("F4", "Hạn mức ngày", 2))
        sb.append(cellInlineStr("G4", "Tiết kiệm / Vượt", 2))
        sb.append(cellInlineStr("H4", "Đánh giá", 2))
        sb.append("</row>")

        days.forEachIndexed { idx, day ->
            val r = 5 + idx
            val list = entriesByDayKey[day.dayKey].orEmpty()
            val cnt = list.size
            val inc = list.filter { it.isIncome }.sumOf { it.amountVnd }
            val exp = list.filter { !it.isIncome }.sumOf { it.amountVnd }
            val net = inc - exp
            val saved = budget - exp
            val ok = exp <= budget
            val st = if (ok) "Đạt" else "Vượt mức"

            sumCount += cnt
            sumIncome += inc
            sumExpense += exp
            sumNet += net
            sumBudget += budget
            sumSaved += saved
            if (ok) passDays++
            if (exp > maxDayExpense) maxDayExpense = exp

            val refPrefix = "'${day.sheetName.replace("'", "''")}'!"
            sb.append("""<row r="$r" ht="21" customHeight="1">""")
            sb.append(cellInlineStr("A$r", day.fullDatePrefix, 3))
            sb.append(cellFormulaNum("B$r", "COUNTA(${refPrefix}C3:C500)", cnt, 10))
            sb.append(cellFormulaNum("C$r", "SUMIF(${refPrefix}B3:B500,\">0\")", inc, 5))
            sb.append(cellFormulaNum("D$r", "ABS(SUMIF(${refPrefix}B3:B500,\"<0\"))", exp, 5))
            sb.append(cellFormulaNum("E$r", "SUM(${refPrefix}B3:B500)", net, 4))
            sb.append(cellNum("F$r", budget, 5))
            sb.append(cellFormulaNum("G$r", "F$r-D$r", saved, 4))
            sb.append(cellFormulaStr("H$r", "IF(D$r<=F$r,\"Đạt\",\"Vượt mức\")", st, if (ok) 8 else 9))
            sb.append("</row>")
        }

        sb.append("""<row r="12" ht="24" customHeight="1">""")
        sb.append(cellInlineStr("A12", "TỔNG CỘNG CẢ TUẦN ${first.weekNumber}", 6))
        sb.append(cellFormulaNum("B12", "SUM(B5:B11)", sumCount, 10))
        sb.append(cellFormulaNum("C12", "SUM(C5:C11)", sumIncome, 7))
        sb.append(cellFormulaNum("D12", "SUM(D5:D11)", sumExpense, 7))
        sb.append(cellFormulaNum("E12", "SUM(E5:E11)", sumNet, 12))
        sb.append(cellFormulaNum("F12", "SUM(F5:F11)", sumBudget, 7))
        sb.append(cellFormulaNum("G12", "SUM(G5:G11)", sumSaved, 12))
        sb.append(cellFormulaStr("H12", "COUNTIF(H5:H11,\"Đạt\")&\"/7 ngày\"", "$passDays/7 ngày", if (passDays >= 5) 8 else 9))
        sb.append("</row>")

        val avgExp = sumExpense.toDouble() / 7.0
        val ratioExp = if (sumBudget > 0L) sumExpense.toDouble() / sumBudget.toDouble() else 0.0

        sb.append("""<row r="14" ht="23" customHeight="1">""")
        sb.append(cellInlineStr("A14", "THỐNG KÊ NHANH CHI TIÊU TUẦN ${first.weekNumber}", 2))
        sb.append(cellInlineStr("B14", "", 2))
        sb.append(cellInlineStr("C14", "Giá trị", 2))
        sb.append(cellInlineStr("D14", "Nhận xét", 2))
        sb.append("</row>")

        sb.append("""<row r="15" ht="20" customHeight="1">""")
        sb.append(cellInlineStr("A15", "Chi trung bình mỗi ngày", 6))
        sb.append(cellInlineStr("B15", "", 6))
        sb.append(cellFormulaNum("C15", "AVERAGE(D5:D11)", avgExp, 7))
        sb.append(cellInlineStr("D15", if (avgExp <= budget) "Tốt — dưới hạn mức ngày" else "Cần siết chi tiêu lại", 3))
        sb.append("</row>")

        sb.append("""<row r="16" ht="20" customHeight="1">""")
        sb.append(cellInlineStr("A16", "Ngày chi cao nhất tuần", 6))
        sb.append(cellInlineStr("B16", "", 6))
        sb.append(cellFormulaNum("C16", "MAX(D5:D11)", maxDayExpense, 7))
        sb.append(cellInlineStr("D16", "Kiểm tra lại ngày có khoản đột biến", 3))
        sb.append("</row>")

        sb.append("""<row r="17" ht="20" customHeight="1">""")
        sb.append(cellInlineStr("A17", "Tỷ lệ chi / Hạn mức tuần", 6))
        sb.append(cellInlineStr("B17", "", 6))
        sb.append(cellFormulaNum("C17", "IF(F12>0,D12/F12,0)", ratioExp, 11))
        sb.append(cellInlineStr("D17", if (ratioExp <= 1.0) "Giữ vững ngân sách tuần!" else "Đã vượt hạn mức tuần", 3))
        sb.append("</row>")

        sb.append("""<row r="18" ht="20" customHeight="1">""")
        sb.append(cellInlineStr("A18", "Tiền né chi bừa tích lũy", 6))
        sb.append(cellInlineStr("B18", "", 6))
        sb.append(cellNum("C18", summary.temptationSavedTotalVnd, 7))
        sb.append(cellInlineStr("D18", "Từ các lần kìm cơn thèm bia/snack", 3))
        sb.append("</row>")

        val taskPct = if (summary.totalTasks > 0) (summary.completedTasks * 100) / summary.totalTasks else 0
        sb.append("""<row r="20" ht="23" customHeight="1">""")
        sb.append(cellInlineStr("A20", "TIẾN ĐỘ KỶ LUẬT & 3 QUỸ MỤC TIÊU", 2))
        sb.append(cellInlineStr("B20", "", 2))
        sb.append(cellInlineStr("C20", "Tiến độ hiện tại", 2))
        sb.append(cellInlineStr("D20", "Chi tiết", 2))
        sb.append("</row>")

        sb.append("""<row r="21" ht="20" customHeight="1">""")
        sb.append(cellInlineStr("A21", "Rank & Kỷ luật", 6))
        sb.append(cellInlineStr("B21", "", 6))
        sb.append(cellInlineStr("C21", summary.rankText, 3))
        sb.append(cellInlineStr("D21", "${summary.totalXp} XP • Chuỗi Streak: ${summary.streakDays} ngày", 3))
        sb.append("</row>")

        sb.append("""<row r="22" ht="20" customHeight="1">""")
        sb.append(cellInlineStr("A22", "Checklist hoàn thành trong tuần", 6))
        sb.append(cellInlineStr("B22", "", 6))
        sb.append(cellInlineStr("C22", "${summary.completedTasks}/${summary.totalTasks} việc ($taskPct%)", 3))
        sb.append(cellInlineStr("D22", if (taskPct >= 75) "Phong độ kỷ luật rất tốt!" else "Cố gắng duy trì đều tay hơn", 3))
        sb.append("</row>")

        sb.append("""<row r="23" ht="20" customHeight="1">""")
        sb.append(cellInlineStr("A23", "1. Quỹ 5 cây vàng cưới bé Thương", 6))
        sb.append(cellInlineStr("B23", "", 6))
        sb.append(cellInlineStr("C23", "${String.format(Locale.US, "%.2f", summary.goldSavedChi)} / ${summary.goldGoalChi.toInt()} chỉ", 3))
        sb.append(cellInlineStr("D23", "Tiền mặt góp thêm: ${MinhDecisionEngine.formatVnd(summary.goldSavedCashVnd)}", 3))
        sb.append("</row>")

        sb.append("""<row r="24" ht="20" customHeight="1">""")
        sb.append(cellInlineStr("A24", "2. Báo hiếu Cha Mẹ tháng này", 6))
        sb.append(cellInlineStr("B24", "", 6))
        sb.append(cellInlineStr("C24", if (summary.parentsSentThisMonth) "✓ Đã gửi" else "Chưa gửi", if (summary.parentsSentThisMonth) 8 else 9))
        sb.append(cellInlineStr("D24", "Mục tiêu đều đặn hàng tháng", 3))
        sb.append("</row>")

        sb.append("""<row r="25" ht="20" customHeight="1">""")
        sb.append(cellInlineStr("A25", "3. Quỹ Vốn Kinh Doanh", 6))
        sb.append(cellInlineStr("B25", "", 6))
        sb.append(cellInlineStr("C25", MinhDecisionEngine.formatVnd(summary.businessSavedVnd), 3))
        sb.append(cellInlineStr("D25", "Mục tiêu: ${MinhDecisionEngine.formatVnd(summary.businessGoalVnd)}", 3))
        sb.append("</row>")

        sb.append("</sheetData>")
        sb.append("""<mergeCells count="4"><mergeCell ref="A1:H1"/><mergeCell ref="A2:H2"/><mergeCell ref="A14:B14"/><mergeCell ref="A20:B20"/></mergeCells>""")
        sb.append("</worksheet>")
        return sb.toString()
    }

    fun buildWeeklyWorkbookBytes(
        anchorMs: Long,
        entries: List<ExpenseEntry>,
        summary: WeeklyProgressSummary = WeeklyProgressSummary()
    ): ByteArray {
        val days = weekDaysFor(anchorMs)
        val weekNum = days.first().weekNumber
        val reportSheetName = sanitizeSheetName("BaoCao_Tuan$weekNum")
        val allSheetNames = days.map { it.sheetName } + reportSheetName

        val entriesByDayKey = entries.groupBy { e ->
            e.dayKey.ifBlank { formatDayKeyFromMs(e.timestampMs) }
        }

        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zos ->
            fun putText(path: String, content: String) {
                zos.putNextEntry(ZipEntry(path))
                zos.write(content.toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }

            val sheetOverrides = (1..8).joinToString("") { i ->
                """<Override PartName="/xl/worksheets/sheet$i.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>"""
            }
            putText(
                "[Content_Types].xml",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
  <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
  <Default Extension="xml" ContentType="application/xml"/>
  <Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>
  <Override PartName="/xl/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml"/>
  $sheetOverrides
</Types>"""
            )

            putText(
                "_rels/.rels",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/>
</Relationships>"""
            )

            val sheetsXml = allSheetNames.mapIndexed { idx, name ->
                """<sheet name="${xmlEsc(name)}" sheetId="${idx + 1}" r:id="rId${idx + 1}"/>"""
            }.joinToString("")
            putText(
                "xl/workbook.xml",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
  <sheets>$sheetsXml</sheets>
</workbook>"""
            )

            val sheetRels = (1..8).joinToString("") { i ->
                """<Relationship Id="rId$i" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet$i.xml"/>"""
            }
            putText(
                "xl/_rels/workbook.xml.rels",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  $sheetRels
  <Relationship Id="rId9" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/>
</Relationships>"""
            )

            putText("xl/styles.xml", buildStylesXml())

            days.forEachIndexed { idx, day ->
                val list = entriesByDayKey[day.dayKey].orEmpty()
                putText("xl/worksheets/sheet${idx + 1}.xml", buildDaySheetXml(day, list, summary.dailyBudgetLimitVnd))
            }

            putText("xl/worksheets/sheet8.xml", buildWeeklyReportSheetXml(days, entriesByDayKey, summary))
        }
        return baos.toByteArray()
    }
}
