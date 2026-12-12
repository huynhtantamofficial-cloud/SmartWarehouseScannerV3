package com.smartwarehouse.scanner.search

object CodeSortHelper {
    private val T_REGEX = Regex("(?i)^(.*?)T(\\d*)$")

    private data class SortKey(
        val found: Boolean,
        val hasT: Int,
        val tNum: Int,
        val base: String
    )

    private fun keyOf(item: SearchTargetItem): SortKey {
        val c = item.code.trim().uppercase()
        val m = T_REGEX.matchEntire(c)
        return if (m != null && m.groupValues[1].isNotEmpty()) {
            val base = m.groupValues[1]
            val numStr = m.groupValues[2]
            val tNum = if (numStr.isEmpty()) 0 else numStr.toIntOrNull() ?: Int.MAX_VALUE
            SortKey(item.found, 1, tNum, base)
        } else {
            SortKey(item.found, 0, 0, c)
        }
    }

    fun sortItems(items: List<SearchTargetItem>): List<SearchTargetItem> {
        return items.sortedWith(
            compareBy<SearchTargetItem> { keyOf(it).found }
                .thenBy { keyOf(it).hasT }
                .thenBy { keyOf(it).tNum }
                .thenBy { keyOf(it).base }
        )
    }
}
