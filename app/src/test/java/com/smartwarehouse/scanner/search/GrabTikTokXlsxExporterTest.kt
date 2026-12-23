package com.smartwarehouse.scanner.search

import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream
import java.util.Calendar
import java.util.zip.ZipInputStream

class GrabTikTokXlsxExporterTest {

    @Test
    fun verifyGrabAndShopeeWithTipColumnsAnd8Sheets() {
        val cal = Calendar.getInstance().apply {
            set(2026, Calendar.DECEMBER, 23, 10, 15, 0) // Wednesday, Week 52
            set(Calendar.MILLISECOND, 0)
        }
        val rec1 = GrabTripRecord(
            timestampMs = cal.timeInMillis,
            dayKey = "23thg12nam2026",
            dateLabel = "23/12/2026",
            timeLabel = "10:15",
            isIncome = true,
            amountVnd = 35_000L, // 25k đơn + 10k tip
            caption = "Đơn #1 • Trà sữa",
            photoPaths = listOf("/fake/p1.jpg"),
            platform = DriverPlatform.SHOPEE.id,
            incomeReason = "Đơn đồ ăn",
            tipVnd = 10_000L
        )
        val rec2 = GrabTripRecord(
            timestampMs = cal.timeInMillis + 1_200_000L,
            dayKey = "23thg12nam2026",
            dateLabel = "23/12/2026",
            timeLabel = "10:35",
            isIncome = true,
            amountVnd = 20_000L, // Tiền tip riêng
            caption = "Tiền tip khách thưởng",
            photoPaths = emptyList(),
            platform = DriverPlatform.SHOPEE.id,
            incomeReason = "Tiền tip",
            tipVnd = 20_000L
        )
        val rec3 = GrabTripRecord(
            timestampMs = cal.timeInMillis + 2_400_000L,
            dayKey = "23thg12nam2026",
            dateLabel = "23/12/2026",
            timeLabel = "10:55",
            isIncome = false,
            amountVnd = 50_000L,
            caption = "Đổ xăng",
            photoPaths = listOf("/fake/p3.jpg"),
            platform = DriverPlatform.GRAB.id
        )

        // Standalone tip should not inflate order count, but must count toward totalTipVnd
        assertTrue(rec2.isStandaloneTip())
        assertFalse(rec1.isStandaloneTip())
        assertEquals(10_000L, rec1.effectiveTipVnd())
        assertEquals(20_000L, rec2.effectiveTipVnd())

        val bytes = GrabTikTokXlsxExporter.buildWeeklyWorkbookBytes(
            anchorMs = cal.timeInMillis,
            records = listOf(rec1, rec2, rec3),
            dayKmMap = mapOf("23thg12nam2026" to 42.5)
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
        for (i in 1..8) assertTrue("Missing sheet$i.xml", zipMap.containsKey("xl/worksheets/sheet$i.xml"))

        // Wednesday is Sheet 3
        val wedSheet = zipMap["xl/worksheets/sheet3.xml"]!!
        assertTrue(wedSheet.contains("Shopee"))
        assertTrue(wedSheet.contains("Grab"))
        assertTrue(wedSheet.contains("Tiền tip (+)"))
        // Total tip = 10k + 20k = 30k
        assertTrue(wedSheet.contains("<v>30000</v>"))
        // Running net after +35k, +20k, -50k = +5k
        assertTrue(wedSheet.contains("<v>5000</v>"))

        val sumSheet = zipMap["xl/worksheets/sheet8.xml"]!!
        assertTrue(sumSheet.contains("TỔNG KẾT CHẠY GRAB / SHOPEE TUẦN 52"))
        assertTrue(sumSheet.contains("SUM(D4:D10)"))
    }
}
