package com.smartwarehouse.scanner.search

data class ActiveSearchSession(
    val zoneId: String = "", val zoneName: String = "", val batchMev: String = "",
    val sessionDateKey: String = "", val sessionDateLabel: String = "",
    val items: List<SearchTargetItem> = emptyList()
) {
    val isActive: Boolean get() = zoneId.isNotBlank() && items.isNotEmpty()
    val foundCount: Int get() = items.count { it.found }
    val totalCount: Int get() = items.size
}

data class DailyHistoryEntry(
    val id: String, val dateKey: String, val dateLabel: String,
    val zoneName: String, val archivedAtMs: Long, val items: List<SearchTargetItem>
) {
    val foundCount: Int get() = items.count { it.found }
    val totalCount: Int get() = items.size
}
