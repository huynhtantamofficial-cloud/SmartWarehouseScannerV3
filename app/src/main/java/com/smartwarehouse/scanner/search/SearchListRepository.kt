package com.smartwarehouse.scanner.search

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.*
import org.json.JSONArray
import org.json.JSONObject
import java.math.BigInteger
import java.text.SimpleDateFormat
import java.util.*
import javax.inject.Inject
import javax.inject.Singleton

data class SearchTargetItem(
    val code: String,
    val mevCode: String = "",
    val note: String = "",
    val found: Boolean = false,
    val foundZoneName: String = "",
    val foundAtMs: Long = 0L
)

data class ActiveSearchSession(
    val zoneId: String = "",
    val zoneName: String = "",
    val batchMev: String = "",
    val sessionDateKey: String = "",
    val sessionDateLabel: String = "",
    val items: List<SearchTargetItem> = emptyList()
) {
    val isActive: Boolean get() = zoneId.isNotBlank() && items.isNotEmpty()
    val foundCount: Int get() = items.count { it.found }
    val totalCount: Int get() = items.size
}

data class DailyHistoryEntry(
    val id: String,
    val dateKey: String,
    val dateLabel: String,
    val zoneName: String,
    val archivedAtMs: Long,
    val items: List<SearchTargetItem>
) {
    val foundCount: Int get() = items.count { it.found }
    val totalCount: Int get() = items.size
}

@Singleton
class SearchListRepository @Inject constructor(@ApplicationContext context: Context) {
    private val prefs = context.getSharedPreferences("smart_warehouse_search_list", Context.MODE_PRIVATE)
    private val _history = MutableStateFlow(loadHistoryFromPrefs())
    val history: StateFlow<List<DailyHistoryEntry>> = _history.asStateFlow()
    private val _session = MutableStateFlow(ActiveSearchSession())
    val session: StateFlow<ActiveSearchSession> = _session.asStateFlow()

    init {
        _session.value = loadSessionFromPrefs()
        checkAndRolloverIfNewDay()
    }

    private fun todayKey(): String = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(Date())
    private fun todayLabel(): String = SimpleDateFormat("dd/MM/yyyy", Locale.getDefault()).format(Date())

    private fun sortItems(list: List<SearchTargetItem>): List<SearchTargetItem> =
        list.sortedWith(compareBy({ it.code.toBigIntegerOrNull() ?: BigInteger.valueOf(Long.MAX_VALUE) }, { it.code }))

    fun parseRawCodes(rawText: String): List<String> {
        val set = LinkedHashSet<String>()
        rawText.lines().forEach { line ->
            val cleaned = line.replace(Regex("^\\s*[-*•]?\\s*\\[[xX\\s]?]\\s*"), "").trim()
            cleaned.split(',', ';', '\t', ' ').map { it.trim() }.filter { it.length >= 3 }.forEach { set.add(it) }
        }
        return set.sortedWith(compareBy({ it.toBigIntegerOrNull() ?: BigInteger.valueOf(Long.MAX_VALUE) }, { it }))
    }

    fun checkAndRolloverIfNewDay() {
        val cur = _session.value
        val tKey = todayKey()
        if (cur.isActive && cur.sessionDateKey.isNotBlank() && cur.sessionDateKey != tKey) {
            appendHistoryEntry(DailyHistoryEntry(
                id = "${cur.sessionDateKey}_${System.currentTimeMillis()}",
                dateKey = cur.sessionDateKey,
                dateLabel = cur.sessionDateLabel.ifBlank { cur.sessionDateKey },
                zoneName = cur.zoneName,
                archivedAtMs = System.currentTimeMillis(),
                items = cur.items
            ))
            prefs.edit().remove("zoneId").remove("zoneName").remove("mev").remove("dateKey").remove("dateLabel").remove("items").apply()
            _session.value = ActiveSearchSession()
        }
    }

    fun startSearchSession(codes: List<String>, zoneId: String, zoneName: String, preExisting: Map<String, String>, batchMev: String = "") {
        checkAndRolloverIfNewDay()
        val now = System.currentTimeMillis()
        val oldMap = _session.value.items.associateBy { it.code }
        val items = sortItems(codes.map { c ->
            val old = oldMap[c]; val z = preExisting[c]
            val isFound = (z != null) || (old?.found == true)
            SearchTargetItem(
                code = c,
                mevCode = old?.mevCode?.ifBlank { batchMev } ?: batchMev,
                note = old?.note.orEmpty(),
                found = isFound,
                foundZoneName = z ?: old?.foundZoneName.orEmpty(),
                foundAtMs = if (z != null && old?.found != true) now else (old?.foundAtMs ?: if (isFound) now else 0L)
            )
        })
        commit(ActiveSearchSession(zoneId, zoneName, batchMev, todayKey(), todayLabel(), items))
    }

    fun appendCodesToSession(newCodes: List<String>, fallbackZoneId: String, fallbackZoneName: String, preExisting: Map<String, String>, batchMev: String = "") {
        checkAndRolloverIfNewDay()
        val cur = _session.value
        if (!cur.isActive) {
            startSearchSession(newCodes, fallbackZoneId, fallbackZoneName, preExisting, batchMev)
            return
        }
        val now = System.currentTimeMillis()
        val map = cur.items.associateBy { it.code }.toMutableMap()
        newCodes.forEach { c ->
            val old = map[c]; val z = preExisting[c]
            if (old == null) {
                map[c] = SearchTargetItem(
                    code = c,
                    mevCode = batchMev.ifBlank { cur.batchMev },
                    found = z != null,
                    foundZoneName = z.orEmpty(),
                    foundAtMs = if (z != null) now else 0L
                )
            } else {
                val nextMev = if (old.mevCode.isBlank() && batchMev.isNotBlank()) batchMev else old.mevCode
                val nextFound = old.found || (z != null)
                map[c] = old.copy(
                    mevCode = nextMev,
                    found = nextFound,
                    foundZoneName = if (!old.found && z != null) z else old.foundZoneName,
                    foundAtMs = if (!old.found && z != null) now else old.foundAtMs
                )
            }
        }
        val mergedMev = batchMev.ifBlank { cur.batchMev }
        commit(cur.copy(batchMev = mergedMev, sessionDateKey = cur.sessionDateKey.ifBlank { todayKey() }, sessionDateLabel = cur.sessionDateLabel.ifBlank { todayLabel() }, items = sortItems(map.values.toList())))
    }

    fun toggleItemChecked(code: String) {
        val cur = _session.value; if (!cur.isActive) return
        val now = System.currentTimeMillis()
        val next = cur.items.map {
            if (it.code == code) {
                val nowFound = !it.found
                it.copy(
                    found = nowFound,
                    foundZoneName = if (nowFound && it.foundZoneName.isBlank()) "Tích tay" else if (!nowFound) "" else it.foundZoneName,
                    foundAtMs = if (nowFound) now else 0L
                )
            } else it
        }
        commit(cur.copy(items = next))
    }

    fun updateSessionZone(zId: String, zName: String) {
        val cur = _session.value; if (!cur.isActive) return
        commit(cur.copy(zoneId = zId, zoneName = zName))
    }

    fun updateItemMev(code: String, mev: String) {
        val cur = _session.value; if (!cur.isActive) return
        commit(cur.copy(items = cur.items.map { if (it.code == code) it.copy(mevCode = mev) else it }))
    }

    fun updateItemNote(code: String, note: String) {
        val cur = _session.value; if (!cur.isActive) return
        commit(cur.copy(items = cur.items.map { if (it.code == code) it.copy(note = note) else it }))
    }

    fun markTargetsMatched(matchedCodes: Set<String>, zoneName: String) {
        checkAndRolloverIfNewDay()
        val cur = _session.value; if (!cur.isActive || matchedCodes.isEmpty()) return
        val now = System.currentTimeMillis()
        commit(cur.copy(items = cur.items.map {
            if (it.code in matchedCodes) it.copy(found = true, foundZoneName = zoneName, foundAtMs = if (it.found && it.foundAtMs > 0L) it.foundAtMs else now) else it
        }))
    }

    fun archiveCurrentSnapshot() {
        val cur = _session.value; if (!cur.isActive) return
        appendHistoryEntry(DailyHistoryEntry(
            id = "${cur.sessionDateKey.ifBlank { todayKey() }}_${System.currentTimeMillis()}",
            dateKey = cur.sessionDateKey.ifBlank { todayKey() },
            dateLabel = cur.sessionDateLabel.ifBlank { todayLabel() },
            zoneName = cur.zoneName,
            archivedAtMs = System.currentTimeMillis(),
            items = cur.items
        ))
    }

    fun deleteHistoryEntry(id: String) {
        val next = _history.value.filterNot { it.id == id }
        saveHistoryToPrefs(next)
        _history.value = next
    }

    fun clearSession() {
        prefs.edit().remove("zoneId").remove("zoneName").remove("mev").remove("dateKey").remove("dateLabel").remove("items").apply()
        _session.value = ActiveSearchSession()
    }

    private fun itemsToJson(items: List<SearchTargetItem>): JSONArray = JSONArray().apply {
        items.forEach { i ->
            put(JSONObject().apply {
                put("code", i.code); put("mev", i.mevCode); put("note", i.note)
                put("found", i.found); put("zone", i.foundZoneName); put("at", i.foundAtMs)
            })
        }
    }

    private fun jsonToItems(arr: JSONArray): List<SearchTargetItem> = (0 until arr.length()).map { idx ->
        val o = arr.getJSONObject(idx)
        SearchTargetItem(o.optString("code"), o.optString("mev"), o.optString("note"), o.optBoolean("found"), o.optString("zone"), o.optLong("at"))
    }

    private fun commit(s: ActiveSearchSession) {
        prefs.edit()
            .putString("zoneId", s.zoneId).putString("zoneName", s.zoneName).putString("mev", s.batchMev)
            .putString("dateKey", s.sessionDateKey.ifBlank { todayKey() })
            .putString("dateLabel", s.sessionDateLabel.ifBlank { todayLabel() })
            .putString("items", itemsToJson(s.items).toString()).apply()
        _session.value = s
    }

    private fun loadSessionFromPrefs(): ActiveSearchSession {
        val zId = prefs.getString("zoneId", "").orEmpty(); val raw = prefs.getString("items", "").orEmpty()
        if (zId.isBlank() || raw.isBlank()) return ActiveSearchSession()
        return runCatching {
            val dKey = prefs.getString("dateKey", "").orEmpty().ifBlank { todayKey() }
            val dLab = prefs.getString("dateLabel", "").orEmpty().ifBlank { todayLabel() }
            ActiveSearchSession(zId, prefs.getString("zoneName", "").orEmpty(), prefs.getString("mev", "").orEmpty(), dKey, dLab, jsonToItems(JSONArray(raw)))
        }.getOrDefault(ActiveSearchSession())
    }

    private fun appendHistoryEntry(entry: DailyHistoryEntry) {
        val next = (listOf(entry) + _history.value).take(60)
        saveHistoryToPrefs(next)
        _history.value = next
    }

    private fun saveHistoryToPrefs(list: List<DailyHistoryEntry>) {
        val arr = JSONArray()
        list.forEach { e ->
            arr.put(JSONObject().apply {
                put("id", e.id); put("dateKey", e.dateKey); put("dateLabel", e.dateLabel)
                put("zoneName", e.zoneName); put("archivedAt", e.archivedAtMs); put("items", itemsToJson(e.items))
            })
        }
        prefs.edit().putString("history_v1", arr.toString()).apply()
    }

    private fun loadHistoryFromPrefs(): List<DailyHistoryEntry> {
        val raw = prefs.getString("history_v1", "").orEmpty(); if (raw.isBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { idx ->
                val o = arr.getJSONObject(idx)
                DailyHistoryEntry(o.optString("id"), o.optString("dateKey"), o.optString("dateLabel"), o.optString("zoneName"), o.optLong("archivedAt"), jsonToItems(o.getJSONArray("items")))
            }
        }.getOrDefault(emptyList())
    }
}
