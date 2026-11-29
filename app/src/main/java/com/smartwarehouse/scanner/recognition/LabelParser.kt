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
        materialCode.isNotBlank() || code.isNotBlank() || barcodeValue.isNotBlank() || poNumber.isNotBlank() || lotNumber.isNotBlank()

    fun fingerprint(): String = listOf(
        materialCode, code, poNumber, lotNumber, quantity, barcodeValue
    ).joinToString("|").uppercase().trim()
}

object LabelParser {
    private val materialRegex = Regex("(?i)(?:material\\s*code|mat\\.?\\s*code|part\\s*no\\.?|p/n|料号|物料编码|物料号)\\s*[:：#]?\\s*([A-Za-z0-9._\\-/]{3,})")
    private val codeRegex = Regex("(?i)(?:^|\\s)(?:code|item\\s*no\\.?|编码|编号|代码)\\s*[:：#]?\\s*([A-Za-z0-9._\\-/]{3,})")
    private val productRegex = Regex("(?i)(?:product\\s*name|item\\s*name|desc(?:ription)?|品名|物料名称|产品名称)\\s*[:：]?\\s*(.+)")
    private val specRegex = Regex("(?i)(?:spec(?:ification)?|model|size|规格|型号)\\s*[:：]?\\s*(.+)")
    private val qtyRegex = Regex("(?i)(?:qty|quantity|数量|數量)\\s*[:：]?\\s*([0-9]+(?:[.,][0-9]+)?\\s*[A-Za-z个件箱PCSKgG]*)")
    private val poRegex = Regex("(?i)(?:p\\.?o\\.?\\s*(?:no\\.?|number)?|order\\s*no\\.?|订单号|采购单号)\\s*[:：#]?\\s*([A-Za-z0-9._\\-/]{3,})")
    private val lotRegex = Regex("(?i)(?:lot\\s*(?:no\\.?|number)?|batch\\s*(?:no\\.?)?|批号|批次)\\s*[:：#]?\\s*([A-Za-z0-9._\\-/]{2,})")
    private val dateRegex = Regex("(?i)(?:date|mfg\\.?\\s*date|prod\\.?\\s*date|日期|生产日期)\\s*[:：]?\\s*([0-9]{2,4}[./\\-][0-9]{1,2}[./\\-][0-9]{1,4})")
    private val supplierRegex = Regex("(?i)(?:supplier|vendor|maker|供应商|厂商)\\s*[:：]?\\s*(.+)")

    fun parse(rawText: String, barcode: String = ""): ParsedLabel {
        val lines = rawText.lines().map { it.trim() }.filter { it.isNotEmpty() }
        var materialCode = ""
        var code = ""
        var productName = ""
        var specification = ""
        var quantity = ""
        var poNumber = ""
        var lotNumber = ""
        var date = ""
        var supplier = ""

        for (line in lines) {
            if (materialCode.isEmpty()) materialRegex.find(line)?.groupValues?.getOrNull(1)?.let { materialCode = it.trim() }
            if (code.isEmpty()) codeRegex.find(line)?.groupValues?.getOrNull(1)?.let { code = it.trim() }
            if (productName.isEmpty()) productRegex.find(line)?.groupValues?.getOrNull(1)?.let { productName = it.trim() }
            if (specification.isEmpty()) specRegex.find(line)?.groupValues?.getOrNull(1)?.let { specification = it.trim() }
            if (quantity.isEmpty()) qtyRegex.find(line)?.groupValues?.getOrNull(1)?.let { quantity = it.trim() }
            if (poNumber.isEmpty()) poRegex.find(line)?.groupValues?.getOrNull(1)?.let { poNumber = it.trim() }
            if (lotNumber.isEmpty()) lotRegex.find(line)?.groupValues?.getOrNull(1)?.let { lotNumber = it.trim() }
            if (date.isEmpty()) dateRegex.find(line)?.groupValues?.getOrNull(1)?.let { date = it.trim() }
            if (supplier.isEmpty()) supplierRegex.find(line)?.groupValues?.getOrNull(1)?.let { supplier = it.trim() }
        }

        // Nếu không bắt được Material Code từ nhãn nhưng có Barcode hợp lệ, giữ nguyên vào barcodeValue (không tự đoán bừa)
        return ParsedLabel(
            materialCode = materialCode,
            code = code,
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
