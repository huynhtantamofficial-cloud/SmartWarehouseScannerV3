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
        val clean = s.trim(' ', ':', '：', '-', '|', '.').lowercase()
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

            val after = line.substring(match.range.last + 1).trim(' ', ':', '：', '-', '|', '.')
            if (after.isNotBlank() && !isHeaderWord(after)) {
                if (valueRegex == null) return after
                valueRegex.find(after)?.value?.trim()?.let { if (!isHeaderWord(it)) return it }
            }

            for (offset in 1..maxLookahead) {
                val next = lines.getOrNull(i + offset)?.trim() ?: break
                if (next.isBlank() || isHeaderWord(next)) continue
                if (valueRegex == null) return next
                valueRegex.find(next)?.value?.trim()?.let { if (!isHeaderWord(it)) return it }
            }
        }
        return ""
    }

    fun parse(rawText: String, barcode: String = ""): ParsedLabel {
        val lines = rawText.lines().map { it.trim() }.filter { it.isNotEmpty() }

        // 1. Ưu tiên tuyệt đối ô có chữ "Code"
        var codeVal = extractField(
            lines,
            Regex("(?i)(?:(?:^|\\b)(?:material\\s*code|mat\\.?\\s*code|code\\s*no\\.?|code)\\b|编码|物料编码|编号)"),
            Regex("[A-Za-z0-9][A-Za-z0-9._/-]{2,}")
        )
        if (codeVal.isBlank()) {
            codeVal = Regex("\\b\\d{10,15}\\b").find(rawText)?.value.orEmpty()
        }

        // 2. Nhãn 料号 / 物料号 / Part No / P/N
        val matByLabel = extractField(
            lines,
            Regex("(?i)(?:料号|物料号|\\bpart\\s*no\\.?|\\bp/n\\b)"),
            Regex("[A-Za-z0-9][A-Za-z0-9._/-]{2,}")
        )

        val finalMaterialCode = if (codeVal.isNotBlank()) codeVal else matByLabel
        val finalCode = if (codeVal.isNotBlank()) codeVal else matByLabel

        // 3. Tên sản phẩm (Name / 品名)
        val productName = extractField(
            lines,
            Regex("(?i)(?:(?:^|\\b)(?:product\\s*name|item\\s*name|name)\\b|品名|物料名称|产品名称)")
        )

        // 4. Quy cách (Spec)
        val specification = extractField(
            lines,
            Regex("(?i)(?:(?:^|\\b)(?:specification|spec\\.?|model)\\b|规格|型号)")
        )

        // 5. Số lượng (QTY / Quantity / 数量) + Đơn vị (Unit)
        val qtyRaw = extractField(
            lines,
            Regex("(?i)(?:\\b(?:qty|quantity)\\b|数量|數量)"),
            Regex("(?i)\\b\\d+(?:[.,]\\d+)?(?:\\s*(?:PCS|EA|BOX|SET|KG|G|M|ROLL|BAG|个|件|箱))?")
        )
        val unit = extractField(
            lines,
            Regex("(?i)(?:\\bunit\\b|单位)"),
            Regex("(?i)\\b(?:PCS|EA|BOX|SET|KG|G|M|ROLL|BAG|个|件|箱)\\b")
        )
        val quantity = when {
            qtyRaw.isBlank() -> ""
            Regex("(?i)[A-Za-z个件箱]").containsMatchIn(qtyRaw) -> qtyRaw
            unit.isNotBlank() -> "$qtyRaw $unit"
            else -> qtyRaw
        }

        // 6. Số PO / Packing No
        var poNumber = extractField(
            lines,
            Regex("(?i)(?:\\b(?:p\\.?o\\.?\\s*(?:no\\.?|number)?|order\\s*no\\.?|pack\\s*no\\.?)\\b|订单号|采购单号)"),
            Regex("[A-Za-z0-9][A-Za-z0-9._/-]{2,}")
        )
        if (poNumber.isBlank()) {
            poNumber = Regex("\\bPACK[A-Z0-9-]{4,}\\b").find(rawText)?.value.orEmpty()
        }

        // 7. Số Lot / 批号
        var lotNumber = extractField(
            lines,
            Regex("(?i)(?:\\b(?:lot\\s*(?:no\\.?|number)?|batch\\s*(?:no\\.?)?)\\b|批号|批次)"),
            Regex("[A-Za-z0-9][A-Za-z0-9._/-]{2,}")
        )
        if (lotNumber.isBlank()) {
            lotNumber = Regex("\\bV\\d{2}[A-Z]-\\d{5,}\\b").find(rawText)?.value.orEmpty()
        }

        // 8. Ngày sản xuất / Date
        val date = Regex("\\b20\\d{2}[-/.]\\d{1,2}[-/.]\\d{1,2}\\b").find(rawText)?.value
            ?: extractField(
                lines,
                Regex("(?i)(?:\\b(?:mfg\\.?\\s*date|prod\\.?\\s*date|date\\s*code|date)\\b|日期|生产日期)"),
                Regex("[0-9]{2,4}[./-][0-9]{1,2}[./-][0-9]{1,4}|\\b\\d{4,6}\\b")
            )

        // 9. Nhà cung cấp (Supplier)
        val supplier = extractField(
            lines,
            Regex("(?i)(?:(?:^|\\b)(?:supplier|vendor|maker)\\b|供应商|厂商)")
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
