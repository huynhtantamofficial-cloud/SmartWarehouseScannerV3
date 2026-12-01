package com.smartwarehouse.scanner.inventory

import com.smartwarehouse.scanner.database.CartonEntity
import com.smartwarehouse.scanner.database.CartonStatus
import com.smartwarehouse.scanner.recognition.ParsedLabel
import kotlin.math.abs
import kotlin.math.max

data class DuplicatePlan(
    val duplicateCount: Int,
    val groupCount: Int,
    val idsToDelete: List<String>,
    val mergedWinners: List<CartonEntity>
)

data class ScanInventoryCheck(
    val matchingMaterialCartons: List<CartonEntity>,
    val exactDuplicateCartons: List<CartonEntity>,
    val inStockCount: Int,
    val exportedCount: Int,
    val zoneSummary: String
)

object CartonDeduplicator {

    fun normalizeCode(raw: String): String {
        val cleaned = raw.trim().uppercase().replace(Regex("[^A-Z0-9]"), "")
        if (cleaned.isEmpty()) return ""
        val chars = cleaned.toCharArray()
        for (i in chars.indices) {
            val prevDigit = i > 0 && chars[i - 1].isDigit()
            val nextDigit = i + 1 < chars.size && chars[i + 1].isDigit()
            if (prevDigit || nextDigit) {
                chars[i] = when (chars[i]) {
                    'O', 'Q', 'D' -> '0'
                    'I', 'L' -> '1'
                    'Z' -> '2'
                    'S' -> '5'
                    'B' -> '8'
                    else -> chars[i]
                }
            }
        }
        return String(chars)
    }

    private fun primaryCodeOf(c: CartonEntity): String =
        normalizeCode(c.materialCode.ifBlank { c.code })

    private fun primaryCodeOf(p: ParsedLabel): String =
        normalizeCode(p.materialCode.ifBlank { p.code })

    private fun digitsOnly(s: String): String = s.replace(Regex("[^0-9]"), "")

    private fun tokensOf(text: String): Set<String> =
        text.uppercase()
            .split(Regex("[^A-Z0-9]+"))
            .map { normalizeCode(it) }
            .filter { it.length >= 2 }
            .toSet()

    private fun editDistance(a: String, b: String): Int {
        if (a == b) return 0
        if (a.isEmpty()) return b.length
        if (b.isEmpty()) return a.length
        val dp = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            var prev = dp[0]
            dp[0] = i
            for (j in 1..b.length) {
                val temp = dp[j]
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                dp[j] = minOf(dp[j] + 1, dp[j - 1] + 1, prev + cost)
                prev = temp
            }
        }
        return dp[b.length]
    }

    private fun isCodeEquivalent(c1: String, c2: String): Boolean {
        if (c1.length < 4 || c2.length < 4) return false
        if (c1 == c2) return true
        val maxLen = max(c1.length, c2.length)
        return maxLen >= 8 && editDistance(c1, c2) <= 1
    }

    private fun hasConflictingQuantity(q1: String, q2: String): Boolean {
        val d1 = digitsOnly(q1)
        val d2 = digitsOnly(q2)
        if (d1.isEmpty() || d2.isEmpty()) return false
        // Tránh nhầm giữa số lượng thật (VD: 2470) với mã ngày/phiếu dài >= 7 chữ số nếu 1 bên đọc nhầm cột
        if (d1.length >= 7 || d2.length >= 7) return false
        return d1 != d2
    }

    private fun isPackOrPoSameOrOcrTypo(p1: String, p2: String, withinShortWindow: Boolean): Boolean {
        val n1 = normalizeCode(p1)
        val n2 = normalizeCode(p2)
        if (n1.length < 4 || n2.length < 4) return false
        if (n1 == n2) return true
        // Nếu quét cách nhau vài giây/phút và mã phiếu dài >= 10 ký tự chỉ lệch đúng 1 ký tự OCR (VD: PACKV2611... vs PACKV2011...)
        return withinShortWindow && n1.length >= 10 && n2.length >= 10 && editDistance(n1, n2) <= 1
    }

    fun isSamePhysicalCarton(a: CartonEntity, b: CartonEntity): Boolean {
        val codeA = primaryCodeOf(a)
        val codeB = primaryCodeOf(b)
        val poA = normalizeCode(a.poNumber)
        val poB = normalizeCode(b.poNumber)
        val lotA = normalizeCode(a.lotNumber)
        val lotB = normalizeCode(b.lotNumber)
        val bcA = normalizeCode(a.barcodeValue)
        val bcB = normalizeCode(b.barcodeValue)
        val within15Min = abs(a.importedAt - b.importedAt) <= 15 * 60 * 1000L

        if (hasConflictingQuantity(a.quantity, b.quantity)) return false

        // 1. Trùng mã vạch / QR duy nhất
        if (bcA.length >= 6 && bcA == bcB) return true

        // 2. Một bản quét thiếu mất Material Code nhưng trùng khít số Pack/PO + Lot
        if ((codeA.isEmpty() || codeB.isEmpty()) && poA.length >= 6 && poA == poB && lotA.isNotEmpty() && lotA == lotB) {
            return true
        }

        if (!isCodeEquivalent(codeA, codeB)) return false

        // Nếu cả 2 đều có số Pack/PO rõ ràng mà khác nhau hẳn -> 2 thùng khác nhau, không xóa nhầm!
        if (poA.length >= 5 && poB.length >= 5 && !isPackOrPoSameOrOcrTypo(poA, poB, within15Min)) {
            return false
        }

        // Cùng mã Code + trùng Pack/PO
        if (poA.length >= 5 && poB.length >= 5 && isPackOrPoSameOrOcrTypo(poA, poB, within15Min)) {
            return true
        }

        // Cùng mã Code + trùng Lot + trong cùng phiên quét gần nhau
        if (lotA.length >= 4 && lotA == lotB && within15Min) {
            return true
        }

        // So sánh tập từ khóa OCR (hỗ trợ trường hợp 1 tấm đọc thiếu dòng so với tấm kia trong cùng phiên)
        val tokA = tokensOf("${a.productName} ${a.specification} ${a.poNumber} ${a.lotNumber} ${a.rawOcrText}")
        val tokB = tokensOf("${b.productName} ${b.specification} ${b.poNumber} ${b.lotNumber} ${b.rawOcrText}")
        if (tokA.isNotEmpty() && tokB.isNotEmpty()) {
            val inter = tokA.intersect(tokB).size.toDouble()
            val minSize = minOf(tokA.size, tokB.size).toDouble()
            val overlapRatio = inter / minSize
            if (within15Min && overlapRatio >= 0.65) return true
            if (overlapRatio >= 0.85 && lotA == lotB) return true
        }

        return false
    }

    fun isLabelDuplicateOfCarton(label: ParsedLabel, existing: CartonEntity): Boolean {
        val temp = CartonEntity(
            recordId = "temp",
            zoneId = existing.zoneId,
            materialCode = label.materialCode,
            code = label.code,
            productName = label.productName,
            specification = label.specification,
            quantity = label.quantity,
            poNumber = label.poNumber,
            lotNumber = label.lotNumber,
            date = label.date,
            supplier = label.supplier,
            barcodeValue = label.barcodeValue,
            rawOcrText = label.rawOcrText,
            status = CartonStatus.IN_STOCK,
            importedAt = System.currentTimeMillis(),
            exportedAt = null,
            schemaVersion = 1,
            createdAt = 0L,
            updatedAt = 0L,
            dataChecksum = ""
        )
        return isSamePhysicalCarton(temp, existing)
    }

    fun matchesTargetCode(targetRaw: String, label: ParsedLabel): Boolean {
        val target = normalizeCode(targetRaw)
        if (target.length < 3) return false
        val candidates = listOf(label.materialCode, label.code, label.barcodeValue, label.poNumber, label.lotNumber)
            .map { normalizeCode(it) }.filter { it.isNotEmpty() }
        if (candidates.any { it == target || it.contains(target) || (target.length >= 8 && it.length >= 8 && editDistance(it, target) <= 1) }) return true
        val normRaw = normalizeCode(label.rawOcrText)
        if (normRaw.contains(target)) return true
        return tokensOf(label.rawOcrText).any { it == target || (target.length >= 9 && it.length >= 9 && editDistance(it, target) <= 1) }
    }

    fun matchesTargetCodeInCarton(targetRaw: String, c: CartonEntity): Boolean {
        val target = normalizeCode(targetRaw)
        if (target.length < 3) return false
        val candidates = listOf(c.materialCode, c.code, c.barcodeValue, c.poNumber, c.lotNumber)
            .map { normalizeCode(it) }.filter { it.isNotEmpty() }
        if (candidates.any { it == target || it.contains(target) || (target.length >= 8 && it.length >= 8 && editDistance(it, target) <= 1) }) return true
        val normRaw = normalizeCode(c.rawOcrText)
        if (normRaw.contains(target)) return true
        return tokensOf(c.rawOcrText).any { it == target || (target.length >= 9 && it.length >= 9 && editDistance(it, target) <= 1) }
    }

    fun isSameMaterialFamily(label: ParsedLabel, existing: CartonEntity): Boolean {
        val c1 = primaryCodeOf(label)
        val c2 = primaryCodeOf(existing)
        if (isCodeEquivalent(c1, c2)) return true
        val b1 = normalizeCode(label.barcodeValue)
        val b2 = normalizeCode(existing.barcodeValue)
        return b1.length >= 6 && b1 == b2
    }

    fun buildDeduplicatePlan(list: List<CartonEntity>, imageSizeProvider: (String) -> Long): DuplicatePlan {
        if (list.size < 2) return DuplicatePlan(0, 0, emptyList(), emptyList())

        val visited = BooleanArray(list.size)
        val idsToDelete = mutableListOf<String>()
        val mergedWinners = mutableListOf<CartonEntity>()
        var groupCount = 0

        for (i in list.indices) {
            if (visited[i]) continue
            val group = mutableListOf(list[i])
            visited[i] = true

            for (j in i + 1 until list.size) {
                if (visited[j]) continue
                if (isSamePhysicalCarton(list[i], list[j])) {
                    visited[j] = true
                    group.add(list[j])
                }
            }

            if (group.size >= 2) {
                groupCount++
                val best = group.maxByOrNull { scoreQuality(it, imageSizeProvider(it.recordId)) }!!
                mergedWinners.add(mergeGroupIntoBest(best, group))
                group.filter { it.recordId != best.recordId }.forEach { idsToDelete.add(it.recordId) }
            }
        }
        return DuplicatePlan(idsToDelete.size, groupCount, idsToDelete, mergedWinners)
    }

    private fun scoreQuality(c: CartonEntity, imageBytes: Long): Long {
        val imgScore = if (imageBytes > 0L) 1200L + (imageBytes / 100L) else 0L
        val codeCleanBonus = if (c.materialCode.isNotBlank() && !c.materialCode.endsWith("o")) 200L else 0L
        val qtyCleanBonus = if (c.quantity.isNotBlank() && digitsOnly(c.quantity).length <= 6) 150L else 0L
        val fieldsCount = listOf(
            c.materialCode, c.code, c.productName, c.specification,
            c.quantity, c.poNumber, c.lotNumber, c.date, c.supplier, c.barcodeValue
        ).count { it.isNotBlank() }
        return imgScore + codeCleanBonus + qtyCleanBonus + (fieldsCount * 60L) + c.rawOcrText.length
    }

    private fun mergeGroupIntoBest(best: CartonEntity, group: List<CartonEntity>): CartonEntity {
        fun pick(selector: (CartonEntity) -> String): String =
            selector(best).ifBlank {
                group.map(selector).filter { it.isNotBlank() }.maxByOrNull { it.length }.orEmpty()
            }

        val mergedLines = LinkedHashSet<String>()
        best.rawOcrText.lines().map { it.trim() }.filter { it.isNotEmpty() }.forEach { mergedLines.add(it) }
        group.sortedByDescending { it.rawOcrText.length }.forEach { item ->
            item.rawOcrText.lines().map { it.trim() }.filter { it.isNotEmpty() }.forEach { line ->
                if (mergedLines.none { it.equals(line, ignoreCase = true) }) mergedLines.add(line)
            }
        }

        val mat = pick { it.materialCode }
        val cd = pick { it.code }
        val cleanQty = group.map { it.quantity }
            .filter { it.isNotBlank() && digitsOnly(it).length <= 6 }
            .maxByOrNull { it.length }
            ?: pick { it.quantity }

        return best.copy(
            materialCode = mat.ifBlank { cd },
            code = cd.ifBlank { mat },
            productName = pick { it.productName },
            specification = pick { it.specification },
            quantity = cleanQty,
            poNumber = pick { it.poNumber },
            lotNumber = pick { it.lotNumber },
            date = pick { it.date },
            supplier = pick { it.supplier },
            barcodeValue = pick { it.barcodeValue },
            rawOcrText = mergedLines.joinToString("\n")
        )
    }
}
