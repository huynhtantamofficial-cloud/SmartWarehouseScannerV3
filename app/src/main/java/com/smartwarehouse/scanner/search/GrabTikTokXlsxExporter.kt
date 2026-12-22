package com.smartwarehouse.scanner.search

import java.io.ByteArrayOutputStream
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

data class GrabTripRecord(
    val id: String = UUID.randomUUID().toString(),
    val timestampMs: Long = System.currentTimeMillis(),
    val dayKey: String = "",
    val dateLabel: String = "",
    val timeLabel: String = "",
    val isIncome: Boolean = true,          // true = Thu nhập đơn Grab, false = Chi tiêu (xăng, ăn uống...)
    val amountVnd: Long = 0L,
    val caption: String = "",              // Nội dung ghi lên ảnh & Excel (VD: Đơn #1 • Trà sữa)
    val location: String = "",             // Tùy chọn (mặc định tắt không lưu vị trí)
    val photoPaths: List<String> = emptyList()
) {
    fun incomeVnd(): Long = if (isIncome) amountVnd else 0L
    fun expenseVnd(): Long = if (!isIncome) amountVnd else 0L
    fun signedVnd(): Long = if (isIncome) amountVnd else -amountVnd
}

object GrabTikTokXlsxExporter {

    private fun xmlEsc(raw: String): String {
        val sb = StringBuilder(raw.length + 16)
        for (ch in raw) {
            when (ch) {
                '&' -> sb.append("&amp;")
                '<' -> sb.append("&lt;")
                '>' -> sb.append("&gt;")
                '"' -> sb.append("&quot;")
                '\'' -> sb.append("&apos;")
                else -> if (ch == '\t' || ch == '\n' || ch == '\r' || ch.code >= 0x20) sb.append(ch)
            }
        }
        return sb.toString()
    }

    private fun cellStr(ref: String, text: String, style: Int): String =
        """<c r="$ref" t="inlineStr" s="$style"><is><t xml:space="preserve">${xmlEsc(text)}</t></is></c>"""

    private fun cellNum(ref: String, value: Number, style: Int): String =
        """<c r="$ref" s="$style"><v>$value</v></c>"""

    private fun cellFormulaNum(ref: String, formula: String, cached: Number, style: Int): String =
        """<c r="$ref" s="$style"><f>${xmlEsc(formula)}</f><v>$cached</v></c>"""

    private fun buildStylesXml(): String = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<styleSheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
  <numFmts count="2">
    <numFmt numFmtId="164" formatCode="+#,##0;-#,##0;0"/>
    <numFmt numFmtId="165" formatCode="#,##0"/>
  </numFmts>
  <fonts count="6">
    <font><sz val="11"/><name val="Arial"/></font>
    <font><b/><sz val="13"/><color rgb="FFFFFFFF"/><name val="Arial"/></font>
    <font><b/><sz val="11"/><color rgb="FFFFFFFF"/><name val="Arial"/></font>
    <font><b/><sz val="11"/><color rgb="FF1B5E20"/><name val="Arial"/></font>
    <font><b/><sz val="11"/><color rgb="FFB71C1C"/><name val="Arial"/></font>
    <font><b/><sz val="11"/><color rgb="FF0D47A1"/><name val="Arial"/></font>
  </fonts>
  <fills count="6">
    <fill><patternFill patternType="none"/></fill>
    <fill><patternFill patternType="gray125"/></fill>
    <fill><patternFill patternType="solid"><fgColor rgb="FF00893D"/></patternFill></fill>
    <fill><patternFill patternType="solid"><fgColor rgb="FF1B5E20"/></patternFill></fill>
    <fill><patternFill patternType="solid"><fgColor rgb="FFE8F5E9"/></patternFill></fill>
    <fill><patternFill patternType="solid"><fgColor rgb="FFFFF8E1"/></patternFill></fill>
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
  <cellXfs count="11">
    <xf numFmtId="0" fontId="0" fillId="0" borderId="0" xfId="0"/>
    <xf numFmtId="0" fontId="1" fillId="2" borderId="0" xfId="0" applyFont="1" applyFill="1" applyAlignment="1"><alignment vertical="center"/></xf>
    <xf numFmtId="0" fontId="2" fillId="3" borderId="1" xfId="0" applyFont="1" applyFill="1" applyBorder="1" applyAlignment="1"><alignment horizontal="center" vertical="center" wrapText="1"/></xf>
    <xf numFmtId="0" fontId="0" fillId="0" borderId="1" xfId="0" applyBorder="1" applyAlignment="1"><alignment vertical="center" wrapText="1"/></xf>
    <xf numFmtId="165" fontId="3" fillId="0" borderId="1" xfId="0" applyNumberFormat="1" applyFont="1" applyBorder="1" applyAlignment="1"><alignment horizontal="right" vertical="center"/></xf>
    <xf numFmtId="165" fontId="4" fillId="0" borderId="1" xfId="0" applyNumberFormat="1" applyFont="1" applyBorder="1" applyAlignment="1"><alignment horizontal="right" vertical="center"/></xf>
    <xf numFmtId="164" fontId="5" fillId="0" borderId="1" xfId="0" applyNumberFormat="1" applyFont="1" applyBorder="1" applyAlignment="1"><alignment horizontal="right" vertical="center"/></xf>
    <xf numFmtId="0" fontId="3" fillId="4" borderId="1" xfId="0" applyFont="1" applyFill="1" applyBorder="1" applyAlignment="1"><alignment vertical="center"/></xf>
    <xf numFmtId="165" fontId="3" fillId="5" borderId="1" xfId="0" applyNumberFormat="1" applyFont="1" applyBorder="1" applyFill="1" applyAlignment="1"><alignment horizontal="right" vertical="center"/></xf>
    <xf numFmtId="164" fontId="5" fillId="5" borderId="1" xfId="0" applyNumberFormat="1" applyFont="1" applyBorder="1" applyFill="1" applyAlignment="1"><alignment horizontal="right" vertical="center"/></xf>
    <xf numFmtId="0" fontId="0" fillId="0" borderId="1" xfId="0" applyBorder="1" applyAlignment="1"><alignment horizontal="center" vertical="center"/></xf>
  </cellXfs>
  <cellStyles count="1"><cellStyle name="Normal" xfId="0" builtinId="0"/></cellStyles>
</styleSheet>"""

    /**
     * Mỗi sheet ngày đúng chuẩn yêu cầu:
     * - Cột A: Thu nhập (+)
     * - Cột B: Chi tiêu (-)
     * - Cột C: Tổng kết (Cộng dồn = trước đó + Thu - Chi)
     * - Cột D: Ghi chú / Đơn hàng
     * - Cột E: Ngày & Giờ (Tuần - Thứ - Ngày/Tháng/Năm HH:mm)
     * - Cột F: Số ảnh TikTok
     * Bảng tóm tắt đặt ở Cột H–I để Cột A–F sạch hoàn toàn cho công thức SUM(A3:A500).
     */
    private fun buildDaySheetXml(day: ExpenseWeekDayInfo, records: List<GrabTripRecord>, dayKm: Double = 0.0): String {
        val sorted = records.sortedBy { it.timestampMs }
        val totalInc = sorted.sumOf { it.incomeVnd() }
        val totalExp = sorted.sumOf { it.expenseVnd() }
        val net = totalInc - totalExp
        val orderCount = sorted.count { it.isIncome }
        val photoCount = sorted.sumOf { it.photoPaths.size }

        val sb = StringBuilder(4096)
        sb.append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        sb.append("""<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">""")
        sb.append("<cols>")
        sb.append("""<col min="1" max="1" width="18" customWidth="1"/>""")
        sb.append("""<col min="2" max="2" width="18" customWidth="1"/>""")
        sb.append("""<col min="3" max="3" width="20" customWidth="1"/>""")
        sb.append("""<col min="4" max="4" width="30" customWidth="1"/>""")
        sb.append("""<col min="5" max="5" width="32" customWidth="1"/>""")
        sb.append("""<col min="6" max="6" width="12" customWidth="1"/>""")
        sb.append("""<col min="7" max="7" width="3" customWidth="1"/>""")
        sb.append("""<col min="8" max="8" width="22" customWidth="1"/>""")
        sb.append("""<col min="9" max="9" width="18" customWidth="1"/>""")
        sb.append("</cols>")
        sb.append("<sheetData>")

        // Row 1: Banner
        sb.append("""<row r="1" ht="26" customHeight="1">""")
        sb.append(cellStr("A1", "NHẬT KÝ CHẠY GRAB • ${day.fullDatePrefix}", 1))
        for (c in listOf("B", "C", "D", "E", "F", "G")) sb.append(cellStr("${c}1", "", 1))
        sb.append(cellStr("H1", "TỔNG KẾT NGÀY", 1))
        sb.append(cellStr("I1", "", 1))
        sb.append("</row>")

        val sideRows: Map<Int, String> = mapOf(
            2 to (cellStr("H2", "Chỉ tiêu", 2) + cellStr("I2", "Giá trị", 2)),
            3 to (cellStr("H3", "Tổng Thu nhập (+)", 7) + cellFormulaNum("I3", "SUM(A3:A500)", totalInc, 8)),
            4 to (cellStr("H4", "Tổng Chi tiêu (-)", 7) + cellFormulaNum("I4", "SUM(B3:B500)", totalExp, 8)),
            5 to (cellStr("H5", "Tổng kết ròng (A - B)", 7) + cellFormulaNum("I5", "I3-I4", net, 9)),
            6 to (cellStr("H6", "Số đơn thu nhập", 7) + cellFormulaNum("I6", "COUNTIF(A3:A500,\">0\")", orderCount, 10)),
            7 to (cellStr("H7", "Tổng số ảnh TikTok", 7) + cellFormulaNum("I7", "SUM(F3:F500)", photoCount, 10)),
            8 to (cellStr("H8", "Quãng đường GPS (km)", 7) + cellNum("I8", kotlin.math.round(dayKm * 10.0) / 10.0, 10)),
            9 to (cellStr("H9", "Thu nhập / km (VNĐ)", 7) + cellFormulaNum("I9", "IF(I8>0,I3/I8,0)", if (dayKm > 0.05) totalInc / dayKm else 0.0, 8))
        )

        // Row 2: Column Headers
        sb.append("""<row r="2" ht="24" customHeight="1">""")
        sb.append(cellStr("A2", "Thu nhập (+)", 2))
        sb.append(cellStr("B2", "Chi tiêu (-)", 2))
        sb.append(cellStr("C2", "Tổng kết (Cộng dồn)", 2))
        sb.append(cellStr("D2", "Ghi chú / Đơn hàng", 2))
        sb.append(cellStr("E2", "Ngày & Giờ", 2))
        sb.append(cellStr("F2", "Số ảnh", 2))
        sb.append(sideRows[2].orEmpty())
        sb.append("</row>")

        var runningNet = 0L
        val maxRow = maxOf(9, sorted.size + 2)
        for (r in 3..maxRow) {
            val idx = r - 3
            sb.append("""<row r="$r" ht="20" customHeight="1">""")
            if (idx < sorted.size) {
                val rec = sorted[idx]
                val inc = rec.incomeVnd()
                val exp = rec.expenseVnd()
                runningNet += (inc - exp)
                val formulaC = if (r == 3) "A3-B3" else "C${r - 1}+A$r-B$r"
                sb.append(cellNum("A$r", inc, 4))
                sb.append(cellNum("B$r", exp, 5))
                sb.append(cellFormulaNum("C$r", formulaC, runningNet, 6))
                sb.append(cellStr("D$r", rec.caption.ifBlank { if (rec.isIncome) "Đơn Grab" else "Chi tiêu" }, 3))
                sb.append(cellStr("E$r", WeeklyExpenseXlsxExporter.formatFullDateCell(rec.timestampMs), 3))
                sb.append(cellNum("F$r", rec.photoPaths.size, 10))
            }
            sideRows[r]?.let { sb.append(it) }
            sb.append("</row>")
        }

        sb.append("</sheetData>")
        sb.append("""<mergeCells count="2"><mergeCell ref="A1:F1"/><mergeCell ref="H1:I1"/></mergeCells>""")
        sb.append("</worksheet>")
        return sb.toString()
    }

    /**
     * Sheet thứ 8: Tổng kết nguyên 1 tuần chạy Grab (Cột A = Thu nhập, Cột B = Chi tiêu, Cột C = Tổng kết, Cột D = Ngày, Cột E = Số đơn, Cột F = Số ảnh).
     */
    private fun buildWeeklySummarySheetXml(
        days: List<ExpenseWeekDayInfo>,
        byDayKey: Map<String, List<GrabTripRecord>>,
        dayKmMap: Map<String, Double> = emptyMap()
    ): String {
        val first = days.first()
        val last = days.last()
        var sumInc = 0L
        var sumExp = 0L
        var sumOrders = 0
        var sumPhotos = 0
        var sumKm = 0.0
        var maxDayNet = 0L

        val sb = StringBuilder(4096)
        sb.append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        sb.append("""<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">""")
        sb.append("<cols>")
        sb.append("""<col min="1" max="1" width="20" customWidth="1"/>""")
        sb.append("""<col min="2" max="2" width="20" customWidth="1"/>""")
        sb.append("""<col min="3" max="3" width="22" customWidth="1"/>""")
        sb.append("""<col min="4" max="4" width="33" customWidth="1"/>""")
        sb.append("""<col min="5" max="5" width="14" customWidth="1"/>""")
        sb.append("""<col min="6" max="6" width="14" customWidth="1"/>""")
        sb.append("""<col min="7" max="7" width="16" customWidth="1"/>""")
        sb.append("</cols>")
        sb.append("<sheetData>")

        sb.append("""<row r="1" ht="28" customHeight="1">""")
        sb.append(cellStr("A1", "TỔNG KẾT CHẠY GRAB TUẦN ${first.weekNumber} (${first.dateStr} – ${last.dateStr})", 1))
        for (c in listOf("B", "C", "D", "E", "F")) sb.append(cellStr("${c}1", "", 1))
        sb.append("</row>")

        sb.append("""<row r="3" ht="25" customHeight="1">""")
        sb.append(cellStr("A3", "Thu nhập (+)", 2))
        sb.append(cellStr("B3", "Chi tiêu (-)", 2))
        sb.append(cellStr("C3", "Tổng kết ròng", 2))
        sb.append(cellStr("D3", "Ngày (Tuần - Thứ - Ngày/Tháng/Năm)", 2))
        sb.append(cellStr("E3", "Số đơn", 2))
        sb.append(cellStr("F3", "Ảnh TikTok", 2))
        sb.append(cellStr("G3", "Quãng đường (km)", 2))
        sb.append("</row>")

        days.forEachIndexed { idx, day ->
            val r = 4 + idx
            val list = byDayKey[day.dayKey].orEmpty()
            val inc = list.sumOf { it.incomeVnd() }
            val exp = list.sumOf { it.expenseVnd() }
            val net = inc - exp
            val orders = list.count { it.isIncome }
            val photos = list.sumOf { it.photoPaths.size }
            val km = kotlin.math.round((dayKmMap[day.dayKey] ?: 0.0) * 10.0) / 10.0

            sumInc += inc
            sumExp += exp
            sumOrders += orders
            sumPhotos += photos
            sumKm += km
            if (net > maxDayNet) maxDayNet = net

            val ref = "'${day.sheetName.replace("'", "''")}'!"
            sb.append("""<row r="$r" ht="21" customHeight="1">""")
            sb.append(cellFormulaNum("A$r", "SUM(${ref}A3:A500)", inc, 4))
            sb.append(cellFormulaNum("B$r", "SUM(${ref}B3:B500)", exp, 5))
            sb.append(cellFormulaNum("C$r", "A$r-B$r", net, 6))
            sb.append(cellStr("D$r", day.fullDatePrefix, 3))
            sb.append(cellFormulaNum("E$r", "COUNTIF(${ref}A3:A500,\">0\")", orders, 10))
            sb.append(cellFormulaNum("F$r", "SUM(${ref}F3:F500)", photos, 10))
            sb.append(cellFormulaNum("G$r", "${ref}I8", km, 10))
            sb.append("</row>")
        }

        // Row 11: Weekly Totals
        val weekNet = sumInc - sumExp
        sb.append("""<row r="11" ht="25" customHeight="1">""")
        sb.append(cellFormulaNum("A11", "SUM(A4:A10)", sumInc, 8))
        sb.append(cellFormulaNum("B11", "SUM(B4:B10)", sumExp, 8))
        sb.append(cellFormulaNum("C11", "SUM(C4:C10)", weekNet, 9))
        sb.append(cellStr("D11", "TỔNG CỘNG TUẦN ${first.weekNumber}", 7))
        sb.append(cellFormulaNum("E11", "SUM(E4:E10)", sumOrders, 10))
        sb.append(cellFormulaNum("F11", "SUM(F4:F10)", sumPhotos, 10))
        sb.append(cellFormulaNum("G11", "SUM(G4:G10)", kotlin.math.round(sumKm * 10.0) / 10.0, 10))
        sb.append("</row>")

        // Row 13..16: Quick Weekly KPIs
        sb.append("""<row r="13" ht="23" customHeight="1">""")
        sb.append(cellStr("A13", "THỐNG KÊ NHANH TUẦN ${first.weekNumber}", 2))
        sb.append(cellStr("B13", "", 2))
        sb.append(cellStr("C13", "Giá trị", 2))
        sb.append(cellStr("D13", "Ghi chú", 2))
        sb.append("</row>")

        sb.append("""<row r="14" ht="20" customHeight="1">""")
        sb.append(cellStr("A14", "Thu nhập trung bình / ngày", 7))
        sb.append(cellStr("B14", "", 7))
        sb.append(cellFormulaNum("C14", "AVERAGE(A4:A10)", sumInc.toDouble() / 7.0, 8))
        sb.append(cellStr("D14", "Trung bình 7 ngày trong tuần", 3))
        sb.append("</row>")

        sb.append("""<row r="15" ht="20" customHeight="1">""")
        sb.append(cellStr("A15", "Ngày lời ròng cao nhất", 7))
        sb.append(cellStr("B15", "", 7))
        sb.append(cellFormulaNum("C15", "MAX(C4:C10)", maxDayNet, 9))
        sb.append(cellStr("D15", "Kỷ lục tuần này", 3))
        sb.append("</row>")

        sb.append("""<row r="16" ht="20" customHeight="1">""")
        sb.append(cellStr("A16", "Lời ròng trung bình / đơn", 7))
        sb.append(cellStr("B16", "", 7))
        val avgPerOrder = if (sumOrders > 0) weekNet.toDouble() / sumOrders.toDouble() else 0.0
        sb.append(cellFormulaNum("C16", "IF(E11>0,C11/E11,0)", avgPerOrder, 9))
        sb.append(cellStr("D16", "Sau khi trừ toàn bộ xăng/ăn uống", 3))
        sb.append("</row>")

        sb.append("</sheetData>")
        sb.append("""<mergeCells count="2"><mergeCell ref="A1:G1"/><mergeCell ref="A13:B13"/></mergeCells>""")
        sb.append("</worksheet>")
        return sb.toString()
    }

    fun buildWeeklyWorkbookBytes(anchorMs: Long, records: List<GrabTripRecord>, dayKmMap: Map<String, Double> = emptyMap()): ByteArray {
        val days = WeeklyExpenseXlsxExporter.weekDaysFor(anchorMs)
        val weekNum = days.first().weekNumber
        val summarySheetName = WeeklyExpenseXlsxExporter.sanitizeSheetName("TongKet_Tuan$weekNum")
        val allNames = days.map { it.sheetName } + summarySheetName
        val byDayKey = records.groupBy { r ->
            r.dayKey.ifBlank { WeeklyExpenseXlsxExporter.formatDayKeyFromMs(r.timestampMs) }
        }

        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zos ->
            fun put(path: String, text: String) {
                zos.putNextEntry(ZipEntry(path))
                zos.write(text.toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }

            val overrides = (1..8).joinToString("") { i ->
                """<Override PartName="/xl/worksheets/sheet$i.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>"""
            }
            put(
                "[Content_Types].xml",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
  <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
  <Default Extension="xml" ContentType="application/xml"/>
  <Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>
  <Override PartName="/xl/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml"/>
  $overrides
</Types>"""
            )
            put(
                "_rels/.rels",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/>
</Relationships>"""
            )
            val sheetsXml = allNames.mapIndexed { idx, nm ->
                """<sheet name="${xmlEsc(nm)}" sheetId="${idx + 1}" r:id="rId${idx + 1}"/>"""
            }.joinToString("")
            put(
                "xl/workbook.xml",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
  <sheets>$sheetsXml</sheets>
</workbook>"""
            )
            val rels = (1..8).joinToString("") { i ->
                """<Relationship Id="rId$i" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet$i.xml"/>"""
            }
            put(
                "xl/_rels/workbook.xml.rels",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  $rels
  <Relationship Id="rId9" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/>
</Relationships>"""
            )
            put("xl/styles.xml", buildStylesXml())
            days.forEachIndexed { idx, day ->
                put("xl/worksheets/sheet${idx + 1}.xml", buildDaySheetXml(day, byDayKey[day.dayKey].orEmpty(), dayKmMap[day.dayKey] ?: 0.0))
            }
            put("xl/worksheets/sheet8.xml", buildWeeklySummarySheetXml(days, byDayKey, dayKmMap))
        }
        return baos.toByteArray()
    }
}
