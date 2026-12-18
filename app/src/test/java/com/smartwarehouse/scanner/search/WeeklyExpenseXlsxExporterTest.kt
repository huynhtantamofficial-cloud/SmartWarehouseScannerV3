package com.smartwarehouse.scanner.search

import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream
import java.util.Calendar
import java.util.zip.ZipInputStream

class WeeklyExpenseXlsxExporterTest {

    @Test
    fun verifyShortenLocationProducesConciseAddress() {
        val raw = "Đ. DK 9, Ấp 2, Thới Hòa, Bến Cát, Bình Dương 75000, Việt Nam (11.1234, 106.6543)"
        val shortLoc = WeeklyExpenseXlsxExporter.shortenLocation(raw)
        assertTrue("Short location should be <= 34 chars, got: $shortLoc", shortLoc.length <= 34)
        assertFalse("Should strip Việt Nam", shortLoc.contains("Việt Nam"))
        assertFalse("Should strip coordinates", shortLoc.contains("11.1234"))
        assertTrue("Should keep street name", shortLoc.contains("DK 9"))
    }

    @Test
    fun verifyWeekDaysAndFullDateFormat() {
        // Friday, Dec 18, 2026
        val cal = Calendar.getInstance().apply {
            set(2026, Calendar.DECEMBER, 18, 19, 30, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val days = WeeklyExpenseXlsxExporter.weekDaysFor(cal.timeInMillis)
        assertEquals(7, days.size)
        assertEquals("Thứ 2", days[0].dayOfWeekLabel)
        assertEquals("Chủ Nhật", days[6].dayOfWeekLabel)
        assertTrue(days[4].fullDatePrefix.contains("Tuần"))
        assertTrue(days[4].fullDatePrefix.contains("Thứ 6"))
        assertTrue(days[4].fullDatePrefix.contains("18/12/2026"))
        assertEquals("T6 18-12-2026", days[4].sheetName)

        val cellDate = WeeklyExpenseXlsxExporter.formatFullDateCell(cal.timeInMillis)
        assertTrue(cellDate.contains("Tuần") && cellDate.contains("Thứ 6") && cellDate.contains("18/12/2026"))
    }

    @Test
    fun verifyWeeklyWorkbookHas8SheetsAndValidFormulas() {
        val cal = Calendar.getInstance().apply {
            set(2026, Calendar.DECEMBER, 18, 8, 15, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val entries = listOf(
            ExpenseEntry(
                timestampMs = cal.timeInMillis,
                dayKey = "18thg12nam2026",
                isIncome = false,
                amountVnd = 25_000L,
                reason = "Ăn sáng bánh mì",
                location = "Đ. DK 9, Thới Hòa"
            ),
            ExpenseEntry(
                timestampMs = cal.timeInMillis + 3_600_000L,
                dayKey = "18thg12nam2026",
                isIncome = true,
                amountVnd = 500_000L,
                reason = "Tiền công phụ",
                location = "Thới Hòa"
            )
        )
        val bytes = WeeklyExpenseXlsxExporter.buildWeeklyWorkbookBytes(
            anchorMs = cal.timeInMillis,
            entries = entries,
            summary = WeeklyProgressSummary(
                rankText = "Lv.5/100 • Người Mang Nước Lọc",
                totalXp = 520,
                streakDays = 4,
                completedTasks = 18,
                totalTasks = 22,
                dailyBudgetLimitVnd = 80_000L
            )
        )
        assertTrue(bytes.size > 1000)

        val zipMap = mutableMapOf<String, String>()
        ZipInputStream(ByteArrayInputStream(bytes)).use { zis ->
            while (true) {
                val e = zis.nextEntry ?: break
                zipMap[e.name] = zis.readBytes().toString(Charsets.UTF_8)
                zis.closeEntry()
            }
        }

        // Must contain workbook, styles, and exactly 8 worksheet XMLs
        assertTrue(zipMap.containsKey("[Content_Types].xml"))
        assertTrue(zipMap.containsKey("xl/workbook.xml"))
        assertTrue(zipMap.containsKey("xl/styles.xml"))
        for (i in 1..8) {
            assertTrue("Missing sheet$i.xml", zipMap.containsKey("xl/worksheets/sheet$i.xml"))
        }

        val wb = zipMap["xl/workbook.xml"]!!
        assertTrue(wb.contains("T2 14-12-2026"))
        assertTrue(wb.contains("T6 18-12-2026"))
        assertTrue(wb.contains("CN 20-12-2026"))
        assertTrue(wb.contains("BaoCao_Tuan51"))

        val friSheet = zipMap["xl/worksheets/sheet5.xml"]!!
        assertTrue(friSheet.contains("Ăn sáng bánh mì"))
        assertTrue(friSheet.contains("-25000"))
        assertTrue(friSheet.contains("500000"))

        val reportSheet = zipMap["xl/worksheets/sheet8.xml"]!!
        assertTrue(reportSheet.contains("BÁO CÁO THỐNG KÊ CHI TIÊU"))
        assertTrue(reportSheet.contains("T6 18-12-2026"))
        assertTrue(reportSheet.contains("SUM(D5:D11)"))
    }
}
