package com.smartwarehouse.scanner

import com.smartwarehouse.scanner.database.DataIntegrityManager
import com.smartwarehouse.scanner.recognition.ContinuousScanEngine
import com.smartwarehouse.scanner.recognition.LabelParser
import com.smartwarehouse.scanner.recognition.ScanDecision
import com.smartwarehouse.scanner.settings.ScanSettings
import org.junit.Assert.*
import org.junit.Test

class WarehouseCoreTest {

    @Test
    fun testLabelParserEnglishAndChinese() {
        val sample = """
            料号: MAT-2026-00987654
            品名: Capacitor SMD 100uF
            Quantity: 500 PCS
            PO No: PO-889911
            批号: LOT2611A
            Date: 2026-11-29
            Supplier: Shenzhen Tech Co.
        """.trimIndent()

        val parsed = LabelParser.parse(sample, "QR-998877")
        assertEquals("MAT-2026-00987654", parsed.materialCode)
        assertEquals("Capacitor SMD 100uF", parsed.productName)
        assertEquals("500 PCS", parsed.quantity)
        assertEquals("PO-889911", parsed.poNumber)
        assertEquals("LOT2611A", parsed.lotNumber)
        assertEquals("2026-11-29", parsed.date)
        assertEquals("QR-998877", parsed.barcodeValue)
    }

    @Test
    fun testContinuousScanAntiDuplicate() {
        val engine = ContinuousScanEngine()
        val settings = ScanSettings(antiDuplicateEnabled = true, cooldownSeconds = 4, stabilityFrames = 2)
        val labelA = LabelParser.parse("Material Code: MC-10001\nQty: 10")
        val labelB = LabelParser.parse("Material Code: MC-20002\nQty: 20")

        // Khung hình 1 -> Đang ổn định
        assertTrue(engine.processFrame(labelA, settings, 1000L) is ScanDecision.Stabilizing)
        // Khung hình 2 -> Xác nhận lưu mới
        assertTrue(engine.processFrame(labelA, settings, 1200L) is ScanDecision.ConfirmedNew)
        // Cùng tem A vẫn trước camera -> Chặn lưu lặp
        assertTrue(engine.processFrame(labelA, settings, 1500L) is ScanDecision.Stabilizing)
        assertTrue(engine.processFrame(labelA, settings, 1800L) is ScanDecision.DuplicateBlocked)

        // Đưa tem B mới vào -> Xác nhận lưu mới
        assertTrue(engine.processFrame(labelB, settings, 2000L) is ScanDecision.Stabilizing)
        assertTrue(engine.processFrame(labelB, settings, 2200L) is ScanDecision.ConfirmedNew)
    }

    @Test
    fun testChecksumIntegrity() {
        val c1 = DataIntegrityManager.computeZoneChecksum("id1", "Day 1", "", 1, 100L, 100L)
        val c2 = DataIntegrityManager.computeZoneChecksum("id1", "Day 1", "", 1, 100L, 100L)
        val c3 = DataIntegrityManager.computeZoneChecksum("id1", "Day 2", "", 1, 100L, 100L)
        assertEquals(c1, c2)
        assertNotEquals(c1, c3)
    }
}
