package com.smartwarehouse.scanner.recognition

data class ParsedLabel(
    val materialCode: String = "",
    val code: String = "",
    val productName: String = "",
    val specification: String = "",
    val quantity: String = "",
    val poNumber: String = "",
    val lotNumber: String = "",
    val date: String = "",
    val supplier: String = "",
    val barcodeValue: String = "",
    val rawOcrText: String = ""
) {
    fun hasValidContent(): Boolean =
        materialCode.isNotBlank() ||
            code.isNotBlank() ||
            barcodeValue.isNotBlank() ||
            poNumber.isNotBlank() ||
            lotNumber.isNotBlank() ||
            rawOcrText.trim().length >= 4

    /**
     * Lọc trùng toàn diện: so sánh tất cả chi tiết của tem.
     * Chỉ coi là trùng khi toàn bộ các trường khớp nhau.
     */
    fun fingerprint(): String {
        val norm: (String) -> String = { it.trim().uppercase().replace(Regex("\\s+"), " ") }
        val fields = listOf(
            materialCode, code, productName, specification,
            quantity, poNumber, lotNumber, date, supplier, barcodeValue
        ).map(norm)

        return if (fields.any { it.isNotEmpty() }) {
            fields.joinToString("|")
        } else {
            "RAW:" + norm(rawOcrText)
        }
    }
}

object LabelParser {

    private val headerWords = setOf(
        "code", "code no", "name", "product name", "spec", "spec.", "specification",
        "qty", "quantity", "unit", "size", "date", "date code", "lot", "lot no",
        "po", "p/n", "pn", "origin", "rohs", "made", "china", "made in china",
        "material package lable", "material package label"
    )

    private fun isHeaderWord(s: String): Boolean {
        val clean = s.trim(' ', ':', '-', '|', '.').lowercase()
        return clean.isEmpty() || headerWords.contains(clean)
    }

    private fun extractField(
        lines: List<String>,
        labelRegex: Regex,
        valueRegex: Regex? = null,
        maxLookahead: Int = 2
    ): String {
        for (i in lines.indices) {
            val line = lines[i]
            val match = labelRegex.find(line) ?: continue

            // 1. Giá trị nằm cùng dòng phía sau nhãn
            val after = line.substring(match.range.last + 1).trim(' ', ':', '：', '-', '|', '.')
            if (after.isNotBlank() && !isHeaderWord(after)) {
                if (valueRegex == null) return after
                valueRegex.find(after)?.value?.let { if (!isHeaderWord(it)) return it }
            }

            // 2. Giá trị nằm ở các dòng kế tiếp (tem dạng bảng kẻ ô)
            for (offset in 1..maxLookahead) {
                val next = lines.getOrNull(i + offset)?.trim() ?: break
                if (next.isBlank() || isHeaderWord(next)) continue
                if (valueRegex == null) return next
                valueRegex.find(next)?.value?.let { if (!isHeaderWord(it)) return it }
            }
        }
        return ""
    }

    fun parse(rawText: String, barcode: String = ""): ParsedLabel {
        val lines = rawText.lines().map { it.trim() }.filter { it.isNotEmpty() }

        // 1. ƯU TIÊN TUYỆT ĐỐI ô có chữ "Code" (Code, Code No, Material Code, 编码, 物料编码)
        var codeVal = extractField(
            lines,
            Regex("(?i)(?:^|\\b)(?:material\\s*code|mat\\.?\\s*code|code\\s*no\\.?|code|编码|物料编码|编号)\\b"),
            Regex("[A-Za-z0-9][A-Za-z0-9._\\-/]{4,}")
        )
        // Fallback cho mã dài 10-15 chữ số đặc trưng của tem KAHONG nếu nhãn "Code" bị mờ
        if (codeVal.isBlank()) {
            codeVal = Regex("\\b\\d{10,15}\\b").find(rawText)?.value.orEmpty()
        }

        // 2. Mã P/N hoặc Part No phụ (ví dụ P/N:241210010)
        val pnVal = Regex("(?i)(?:part\\s*no\\.?|p/n|料号)\\s*[:：#\\-]?\\s*([A-Za-z0-9._\\-/]{4,})")
            .find(rawText)?.groupValues?.get(1).orEmpty()

        // Ưu tiên codeVal làm mã chính (materialCode & code)
        val finalMaterialCode = codeVal.ifBlank { pnVal }
        val finalCode = codeVal.ifBlank { pnVal }

        // 3. Tên sản phẩm (Name)
        val productName = extractField(
            lines,
            Regex("(?i)(?:^|\\b)(?:product\\s*name|item\\s*name|name|品名|物料名称|产品名称)\\b")
        )

        // 4. Quy cách (Spec)
        val specification = extractField(
            lines,
            Regex("(?i)(?:^|\\b)(?:specification|spec\\.?|model|规格|型号)\\b")
        )

        // 5. Số lượng (QTY) + Đơn vị (Unit)
        val qtyNum = extractField(
            lines,
            Regex("(?i)\\b(?:qty|quantity|数量|數量)\\b"),
            Regex("\\b\\d+(?:[.,]\\d+)?\\b")
        )
        val unit = extractField(
            lines,
            Regex("(?i)\\b(?:unit|单位)\\b"),
            Regex("(?i)\\b(?:PCS|EA|BOX|SET|KG|G|M|ROLL|BAG|个|件|箱)\\b")
        )
        val quantity = if (qtyNum.isNotBlank() && unit.isNotBlank()) "$qtyNum$unit" else qtyNum

        // 6. Số PO / Packing No (ví dụ PACKV2611060490)
        var poNumber = extractField(
            lines,
            Regex("(?i)\\b(?:p\\.?o\\.?\\s*(?:no\\.?|number)?|order\\s*no\\.?|pack\\s*no\\.?|订单号|采购单号)\\b"),
            Regex("[A-Za-z0-9._\\-/]{4,}")
        )
        if (poNumber.isBlank()) {
            poNumber = Regex("\\bPACK[A-Z0-9\\-]{4,}\\b").find(rawText)?.value.orEmpty()
        }

        // 7. Số Lot (chặn nhầm tiêu đề bảng)
        var lotNumber = extractField(
            lines,
            Regex("(?i)\\b(?:lot\\s*(?:no\\.?|number)?|batch\\s*(?:no\\.?)?|批号|批次)\\b"),
            Regex("[A-Za-z0-9._\\-/]{4,}")
        )
        if (lotNumber.isBlank()) {
            lotNumber = Regex("\\bV\\d{2}[A-Z]-\\d{5,}\\b").find(rawText)?.value.orEmpty()
        }

        // 8. Ngày sản xuất / Date
        val date = Regex("\\b20\\d{2}[-/.]\\d{1,2}[-/.]\\d{1,2}\\b").find(rawText)?.value
            ?: extractField(
                lines,
                Regex("(?i)\\b(?:mfg\\.?\\s*date|prod\\.?\\s*date|date\\s*code|date|日期|生产日期)\\b"),
                Regex("[0-9]{2,4}[./\\-][0-9]{1,2}[./\\-][0-9]{1,4}|\\b\\d{4,6}\\b")
            )

        // 9. Nhà cung cấp (Supplier)
        val supplier = extractField(
            lines,
            Regex("(?i)\\b(?:supplier|vendor|maker|供应商|厂商)\\b")
        )

        return ParsedLabel(
            materialCode = finalMaterialCode,
            code = finalCode,
            productName = productName,
            specification = specification,
            quantity = quantity,
            poNumber = poNumber,
            lotNumber = lotNumber,
            date = date,
            supplier = supplier,
            barcodeValue = barcode.trim(),
            rawOcrText = rawText.trim()
        )
    }
}
