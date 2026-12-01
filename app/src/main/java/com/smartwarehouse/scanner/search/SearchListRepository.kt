package com.smartwarehouse.scanner.search

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.*
import org.json.JSONArray
import org.json.JSONObject
import java.math.BigInteger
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
    val items: List<SearchTargetItem> = emptyList()
) {
    val isActive: Boolean get() = zoneId.isNotBlank() && items.isNotEmpty()
    val foundCount: Int get() = items.count { it.found }
    val totalCount: Int get() = items.size
}
@Singleton
class SearchListRepository @Inject constructor(@ApplicationContext context: Context) {
    private val prefs = context.getSharedPreferences("smart_warehouse_search_list", Context.MODE_PRIVATE)
    private val _session = MutableStateFlow(loadFromPrefs())
    val session: StateFlow<ActiveSearchSession> = _session.asStateFlow()

    fun parseRawCodes(rawText: String): List<String> {
        val set = LinkedHashSet<String>()
        rawText.lines().forEach { line ->
            val cleaned = line.replace(Regex("^\\s*[-*•]?\\s*\\[[xX\\s]?]\\s*"), "").trim()
            cleaned.split(',', ';', '\t', ' ').map { it.trim() }.filter { it.length >= 3 }.forEach { set.add(it) }
        }
        return set.sortedWith(compareBy({ it.toBigIntegerOrNull() ?: BigInteger.valueOf(Long.MAX_VALUE) }, { it }))
    }

    fun startSearchSession(codes: List<String>, zoneId: String, zoneName: String, preExisting: Map<String, String>, batchMev: String = "") {
        val now = System.currentTimeMillis()
        val oldMap = _session.value.items.associateBy { it.code }
        val items = codes.map { c ->
            val old = oldMap[c]
            val z = preExisting[c]
            SearchTargetItem(
                code = c,
                mevCode = old?.mevCode?.ifBlank { batchMev } ?: batchMev,
                note = old?.note.orEmpty(),
                found = (z != null) || (old?.found == true),
                foundZoneName = z ?: old?.foundZoneName.orEmpty(),
                foundAtMs = if (z != null) now else (old?.foundAtMs ?: 0L)
            )
        }
        commit(ActiveSearchSession(zoneId, zoneName, batchMev, items))
    }

    fun toggleItemChecked(code: String) {
        val cur = _session.value; if (!cur.isActive) return
        val next = cur.items.map { if (it.code == code) it.copy(found = !it.found, foundZoneName = if (!it.found && it.foundZoneName.isBlank()) "Tích tay" else it.foundZoneName) else it }
        commit(cur.copy(items = next))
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
        val cur = _session.value; if (!cur.isActive || matchedCodes.isEmpty()) return
        val now = System.currentTimeMillis()
        commit(cur.copy(items = cur.items.map { if (it.code in matchedCodes) it.copy(found = true, foundZoneName = zoneName, foundAtMs = now) else it }))
    }

    fun clearSession() { prefs.edit().clear().apply(); _session.value = ActiveSearchSession() }

    private fun commit(s: ActiveSearchSession) {
        val arr = JSONArray()
        s.items.forEach { i ->
            arr.put(JSONObject().apply {
                put("code", i.code); put("mev", i.mevCode); put("note", i.note)
                put("found", i.found); put("zone", i.foundZoneName); put("at", i.foundAtMs)
            })
        }
        prefs.edit().putString("zoneId", s.zoneId).putString("zoneName", s.zoneName).putString("mev", s.batchMev).putString("items", arr.toString()).apply()
        _session.value = s
    }

    private fun loadFromPrefs(): ActiveSearchSession {
        val zId = prefs.getString("zoneId", "").orEmpty(); val raw = prefs.getString("items", "").orEmpty()
        if (zId.isBlank() || raw.isBlank()) return ActiveSearchSession()
        return runCatching {
            val arr = JSONArray(raw)
            val list = (0 until arr.length()).map { idx ->
                val o = arr.getJSONObject(idx)
                SearchTargetItem(o.optString("code"), o.optString("mev"), o.optString("note"), o.optBoolean("found"), o.optString("zone"), o.optLong("at"))
            }
            ActiveSearchSession(zId, prefs.getString("zoneName", "").orEmpty(), prefs.getString("mev", "").orEmpty(), list)
        }.getOrDefault(ActiveSearchSession())
    }
}
