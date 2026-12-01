package com.smartwarehouse.scanner.search

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import javax.inject.Inject
import javax.inject.Singleton

data class SearchTargetItem(
    val code: String,
    val found: Boolean = false,
    val foundZoneName: String = "",
    val foundAtMs: Long = 0L
)

data class ActiveSearchSession(
    val zoneId: String = "",
    val zoneName: String = "",
    val items: List<SearchTargetItem> = emptyList()
) {
    val isActive: Boolean get() = zoneId.isNotBlank() && items.isNotEmpty()
    val foundCount: Int get() = items.count { it.found }
    val totalCount: Int get() = items.size
}

@Singleton
class SearchListRepository @Inject constructor(
    @ApplicationContext context: Context
) {
    private val prefs = context.getSharedPreferences("smart_warehouse_search_list", Context.MODE_PRIVATE)
    private val _session = MutableStateFlow(loadFromPrefs())
    val session: StateFlow<ActiveSearchSession> = _session.asStateFlow()

    fun parseRawCodes(rawText: String): List<String> {
        val result = LinkedHashSet<String>()
        rawText.lines().forEach { line ->
            line.split(',', ';', '\t', ' ')
                .map { it.trim() }
                .filter { it.length >= 3 }
                .forEach { result.add(it) }
        }
        return result.toList()
    }
    fun startSearchSession(
        codes: List<String>,
        zoneId: String,
        zoneName: String,
        preExistingInWarehouse: Map<String, String>
    ) {
        val now = System.currentTimeMillis()
        val items = codes.map { code ->
            val existingZone = preExistingInWarehouse[code]
            if (existingZone != null) {
                SearchTargetItem(code = code, found = true, foundZoneName = existingZone, foundAtMs = now)
            } else {
                SearchTargetItem(code = code, found = false)
            }
        }
        val next = ActiveSearchSession(zoneId = zoneId, zoneName = zoneName, items = items)
        saveToPrefs(next)
        _session.value = next
    }

    fun markTargetsMatched(matchedCodes: Set<String>, zoneName: String) {
        val current = _session.value
        if (!current.isActive || matchedCodes.isEmpty()) return
        val now = System.currentTimeMillis()
        val updatedItems = current.items.map { item ->
            if (item.code in matchedCodes) item.copy(found = true, foundZoneName = zoneName, foundAtMs = now)
            else item
        }
        val next = current.copy(items = updatedItems)
        saveToPrefs(next)
        _session.value = next
    }

    fun clearSession() {
        prefs.edit().clear().apply()
        _session.value = ActiveSearchSession()
    }

    private fun saveToPrefs(s: ActiveSearchSession) {
        val arr = JSONArray()
        s.items.forEach { item ->
            arr.put(JSONObject().apply {
                put("code", item.code); put("found", item.found)
                put("zone", item.foundZoneName); put("at", item.foundAtMs)
            })
        }
        prefs.edit().putString("zoneId", s.zoneId).putString("zoneName", s.zoneName).putString("items", arr.toString()).apply()
    }

    private fun loadFromPrefs(): ActiveSearchSession {
        val zoneId = prefs.getString("zoneId", "").orEmpty()
        val zoneName = prefs.getString("zoneName", "").orEmpty()
        val rawArr = prefs.getString("items", "").orEmpty()
        if (zoneId.isBlank() || rawArr.isBlank()) return ActiveSearchSession()
        return runCatching {
            val arr = JSONArray(rawArr)
            val list = buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    add(SearchTargetItem(o.optString("code"), o.optBoolean("found"), o.optString("zone"), o.optLong("at")))
                }
            }
            ActiveSearchSession(zoneId, zoneName, list)
        }.getOrDefault(ActiveSearchSession())
    }
}
