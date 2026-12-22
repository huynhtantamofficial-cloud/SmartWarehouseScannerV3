package com.smartwarehouse.scanner.search

import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream
import java.util.Calendar
import java.util.zip.ZipInputStream

class GrabTikTokXlsxExporterTest {

    @Test
    fun verifyGrabWeeklyExcelColumnsAnd8Sheets() {
        val cal = Calendar.getInstance().apply {
            set(2026, Calendar.DECEMBER, 22, 9, 15, 0) // Tuesday, Week 52
            set(Calendar.MILLISECOND, 0)
        }
        val rec1 = GrabTripRecord(
            timestampMs = cal.timeInMillis,
            dayKey = "22thg12nam2026",
            dateLabel = "22/12/2026",
            timeLabel = "09:15",
            isIncome = true,
            amountVnd = 28_000L,
            caption = "Đơn #1 • Trà sữa",
            photoPaths = listOf("/fake/p1.jpg")
        )
        val rec2 = GrabTripRecord(
            timestampMs = cal.timeInMillis + 1_800_000L,
            dayKey = "22thg12nam2026",
            dateLabel = "22/12/2026",
            timeLabel = "09:45",
            isIncome = false,
            amountVnd = 50_000L,
            caption = "Đổ xăng",
            photoPaths = listOf("/fake/p2.jpg")
        )
        val rec3 = GrabTripRecord(
            timestampMs = cal.timeInMillis + 3_600_000L,
            dayKey = "22thg12nam2026",
            dateLabel = "22/12/2026",
            timeLabel = "10:15",
            isIncome = true,
            amountVnd = 45_000L,
            caption = "Đơn #2 • Cơm tấm",
            photoPaths = listOf("/fake/p3.jpg")
        )

        val bytes = GrabTikTokXlsxExporter.buildWeeklyWorkbookBytes(cal.timeInMillis, listOf(rec1, rec2, rec3))
        assertTrue(bytes.size > 1000)

        val zipMap = mutableMapOf<String, String>()
        ZipInputStream(ByteArrayInputStream(bytes)).use { zis ->
            while (true) {
                val e = zis.nextEntry ?: break
                zipMap[e.name] = zis.readBytes().toString(Charsets.UTF_8)
                zis.closeEntry()
            }
        }
        for (i in 1..8) assertTrue("Missing sheet$i.xml", zipMap.containsKey("xl/worksheets/sheet$i.xml"))

        val wb = zipMap["xl/workbook.xml"]!!
        assertTrue(wb.contains("T3 22-12-2026"))
        assertTrue(wb.contains("TongKet_Tuan52"))

        // Tuesday is Sheet 2 (T2=1, T3=2)
        val tueSheet = zipMap["xl/worksheets/sheet2.xml"]!!
        assertTrue(tueSheet.contains("Thu nhập (+)"))
        assertTrue(tueSheet.contains("Chi tiêu (-)"))
        assertTrue(tueSheet.contains("Tổng kết (Cộng dồn)"))
        assertTrue(tueSheet.contains("A3-B3"))
        assertTrue(tueSheet.contains("C3+A4-B4"))
        assertTrue(tueSheet.contains("C4+A5-B5"))
        // Running net after +28k, -50k, +45k = +23k
        assertTrue(tueSheet.contains("<v>23000</v>"))

        val sumSheet = zipMap["xl/worksheets/sheet8.xml"]!!
        assertTrue(sumSheet.contains("TỔNG KẾT CHẠY GRAB TUẦN 52"))
        assertTrue(sumSheet.contains("SUM(A4:A10)"))
        assertTrue(sumSheet.contains("SUM(B4:B10)"))
        assertTrue(sumSheet.contains("SUM(C4:C10)"))
    }
}
