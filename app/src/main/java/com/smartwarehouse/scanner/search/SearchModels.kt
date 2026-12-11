package com.smartwarehouse.scanner.search

data class SearchTargetItem(
    val code: String,
    val mevCode: String = "",
    val note: String = "",
    val found: Boolean = false,
    val foundZoneName: String = "",
    val foundAtMs: Long = 0L,
    val targetArea: String = "",
    val sourceTag: String = "",
    val photoUris: List<String> = emptyList(),
    val contCode: String = "",
    val w33dCode: String = "",
    val supplier: String = ""
) {
    fun matchesExcelQuery(rawQuery: String): Boolean {
        val q = rawQuery.trim()
        if (q.isEmpty()) return true
        val tokens = q.split(Regex("\\s+")).filter { it.isNotBlank() }
        val hay = listOf(code, mevCode, contCode, w33dCode, supplier, note, targetArea, sourceTag, foundZoneName)
            .joinToString(" ").lowercase()
        return tokens.all { hay.contains(it.lowercase()) }
    }
}
