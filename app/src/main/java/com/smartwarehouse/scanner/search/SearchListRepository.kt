package com.smartwarehouse.scanner.search

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.*
import org.json.*
import java.math.BigInteger
import java.text.SimpleDateFormat
import java.util.*
import javax.inject.*

@Singleton
class SearchListRepository @Inject constructor(@ApplicationContext context: Context) {
    private val prefs = context.getSharedPreferences("smart_warehouse_search_list", Context.MODE_PRIVATE)
    private val _history = MutableStateFlow(loadHistoryFromPrefs())
    val history: StateFlow<List<DailyHistoryEntry>> = _history.asStateFlow()
    private val _session = MutableStateFlow(ActiveSearchSession())
    val session: StateFlow<ActiveSearchSession> = _session.asStateFlow()
    init { _session.value = loadSessionFromPrefs(); checkAndRolloverIfNewDay() }
    private fun todayKey() = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(Date())
    private fun todayLabel() = SimpleDateFormat("dd/MM/yyyy", Locale.getDefault()).format(Date())
    private fun numKey(c: String) = Regex("^\\d+").find(c)?.value?.toBigIntegerOrNull() ?: BigInteger.valueOf(Long.MAX_VALUE)
    private fun sortItems(l: List<SearchTargetItem>) = l.sortedWith(compareBy({ it.found }, { numKey(it.code) }, { it.code }))
    fun formatCompactReportText(items: List<SearchTargetItem>): String = items.joinToString("\n") { "${it.code}     ${if (it.found) "kiếm được" else "không kiếm được"}" }
    private fun cleanDash(s: String?) = s.orEmpty().trim().let { if (it == "-" || it.equals("N/A", true)) "" else it }

    fun parseStructuredItems(rawText: String, sourceTag: String = ""): List<SearchTargetItem> {
        val map = LinkedHashMap<String, SearchTargetItem>()
        val tag = sourceTag.trim()
        rawText.lines().forEach { line ->
            val cl = line.replace(Regex("^\\s*[-*•]?\\s*\\[[xX\\s]?]\\s*"), "").trim()
            if (cl.isEmpty()) return@forEach
            if (cl.contains("|")) {
                val p = cl.split("|").map { it.trim() }
                val code = p.getOrNull(0).orEmpty()
                if (code.length < 3 || code.startsWith("MÃ", true) || code.startsWith("STT", true)) return@forEach

                // Định dạng mới 6 cột: MÃ_HÀNG | MÃ_MEV | MÃ_CONT | MÃ_W33D | NHÀ_CUNG_CẤP | GHI_CHÚ
                val mev = cleanDash(p.getOrNull(1))
                val cont = cleanDash(p.getOrNull(2))
                val w33d = cleanDash(p.getOrNull(3))
                val supplier = cleanDash(p.getOrNull(4))
                val note = p.drop(5).map { cleanDash(it) }.filter { it.isNotBlank() }.joinToString(" • ")

                val old = map[code]
                map[code] = if (old == null) {
                    SearchTargetItem(
                        code = code,
                        mevCode = mev,
                        contCode = cont,
                        w33dCode = w33d,
                        supplier = supplier,
                        note = note,
                        sourceTag = tag
                    )
                } else {
                    old.copy(
                        mevCode = old.mevCode.ifBlank { mev },
                        contCode = old.contCode.ifBlank { cont },
                        w33dCode = old.w33dCode.ifBlank { w33d },
                        supplier = old.supplier.ifBlank { supplier },
                        sourceTag = old.sourceTag.ifBlank { tag },
                        note = listOf(old.note, note).filter { it.isNotBlank() }.distinct().joinToString(" + ")
                    )
                }
            } else {
                cl.split(',', ';', '\t', ' ').map { it.trim() }.filter { it.length >= 3 }.forEach {
                    map.putIfAbsent(it, SearchTargetItem(it, sourceTag = tag))
                }
            }
        }
        return sortItems(map.values.toList())
    }

    fun checkAndRolloverIfNewDay() {
        val cur = _session.value; val tKey = todayKey()
        if (cur.isActive && cur.sessionDateKey.isNotBlank() && cur.sessionDateKey != tKey) {
            appendHistoryEntry(DailyHistoryEntry("${cur.sessionDateKey}_${System.currentTimeMillis()}", cur.sessionDateKey, cur.sessionDateLabel.ifBlank { cur.sessionDateKey }, cur.zoneName, System.currentTimeMillis(), cur.items))
            clearSession()
        }
    }

    fun startStructuredSession(parsed: List<SearchTargetItem>, zoneId: String, zoneName: String, preExisting: Map<String, String>, batchMev: String = "") {
        checkAndRolloverIfNewDay(); val now = System.currentTimeMillis()
        val items = sortItems(parsed.map { p -> val z = preExisting[p.code]; p.copy(mevCode = p.mevCode.ifBlank { batchMev }, found = z != null, foundZoneName = z.orEmpty(), foundAtMs = if (z != null) now else 0L) })
        commit(ActiveSearchSession(zoneId, zoneName, batchMev, todayKey(), todayLabel(), items))
    }

    fun appendStructuredItems(parsed: List<SearchTargetItem>, fallbackZoneId: String, fallbackZoneName: String, preExisting: Map<String, String>, batchMev: String = "") {
        checkAndRolloverIfNewDay(); val cur = _session.value
        if (!cur.isActive) { startStructuredSession(parsed, fallbackZoneId, fallbackZoneName, preExisting, batchMev); return }
        val now = System.currentTimeMillis(); val map = cur.items.associateBy { it.code }.toMutableMap()
        parsed.forEach { p ->
            val old = map[p.code]; val z = preExisting[p.code]; val mevVal = p.mevCode.ifBlank { batchMev.ifBlank { cur.batchMev } }
            if (old == null) map[p.code] = p.copy(mevCode = mevVal, found = z != null, foundZoneName = z.orEmpty(), foundAtMs = if (z != null) now else 0L)
            else map[p.code] = old.copy(
                mevCode = old.mevCode.ifBlank { mevVal },
                contCode = old.contCode.ifBlank { p.contCode },
                w33dCode = old.w33dCode.ifBlank { p.w33dCode },
                supplier = old.supplier.ifBlank { p.supplier },
                targetArea = p.targetArea.ifBlank { old.targetArea },
                sourceTag = p.sourceTag.ifBlank { old.sourceTag },
                note = listOf(old.note, p.note).filter { it.isNotBlank() }.distinct().joinToString(" • "),
                found = old.found || z != null,
                foundZoneName = if (!old.found && z != null) z else old.foundZoneName,
                foundAtMs = if (!old.found && z != null) now else old.foundAtMs
            )
        }
        commit(cur.copy(batchMev = batchMev.ifBlank { cur.batchMev }, sessionDateKey = cur.sessionDateKey.ifBlank { todayKey() }, sessionDateLabel = cur.sessionDateLabel.ifBlank { todayLabel() }, items = sortItems(map.values.toList())))
    }

    fun toggleItemChecked(code: String) {
        val cur = _session.value; if (!cur.isActive) return; val now = System.currentTimeMillis()
        commit(cur.copy(items = sortItems(cur.items.map { if (it.code == code) { val f = !it.found; it.copy(found = f, foundZoneName = if (f && it.foundZoneName.isBlank()) it.targetArea.ifBlank { "Tích tay" } else if (!f) "" else it.foundZoneName, foundAtMs = if (f) now else 0L) } else it })))
    }

    fun updateSessionZone(zId: String, zName: String) { val c = _session.value; if (c.isActive) commit(c.copy(zoneId = zId, zoneName = zName)) }
    fun updateItemMev(code: String, mev: String) { val c = _session.value; if (c.isActive) commit(c.copy(items = c.items.map { if (it.code == code) it.copy(mevCode = mev) else it })) }
    fun updateItemCont(code: String, cont: String) { val c = _session.value; if (c.isActive) commit(c.copy(items = c.items.map { if (it.code == code) it.copy(contCode = cont) else it })) }
    fun updateItemW33d(code: String, w33d: String) { val c = _session.value; if (c.isActive) commit(c.copy(items = c.items.map { if (it.code == code) it.copy(w33dCode = w33d) else it })) }
    fun updateItemSupplier(code: String, sup: String) { val c = _session.value; if (c.isActive) commit(c.copy(items = c.items.map { if (it.code == code) it.copy(supplier = sup) else it })) }
    fun updateItemNote(code: String, note: String) { val c = _session.value; if (c.isActive) commit(c.copy(items = c.items.map { if (it.code == code) it.copy(note = note) else it })) }
    fun updateItemArea(code: String, area: String) { val c = _session.value; if (c.isActive) commit(c.copy(items = c.items.map { if (it.code == code) it.copy(targetArea = area) else it })) }
    fun updateItemSourceTag(code: String, tag: String) { val c = _session.value; if (c.isActive) commit(c.copy(items = c.items.map { if (it.code == code) it.copy(sourceTag = tag) else it })) }
    fun addItemPhotoUri(code: String, uriStr: String) {
        val c = _session.value; if (!c.isActive || uriStr.isBlank()) return
        commit(c.copy(items = c.items.map { if (it.code == code) it.copy(photoUris = (it.photoUris + uriStr).distinct().takeLast(3)) else it }))
    }
    fun removeItemPhotoUri(code: String, uriStr: String) {
        val c = _session.value; if (!c.isActive) return
        commit(c.copy(items = c.items.map { if (it.code == code) it.copy(photoUris = it.photoUris.filterNot { u -> u == uriStr }) else it }))
    }
    fun removeItem(code: String) { val c = _session.value; if (!c.isActive) return; val n = c.items.filterNot { it.code == code }; if (n.isEmpty()) clearSession() else commit(c.copy(items = n)) }
    fun markTargetsMatched(matchedCodes: Set<String>, zoneName: String) {
        checkAndRolloverIfNewDay(); val cur = _session.value; if (!cur.isActive || matchedCodes.isEmpty()) return; val now = System.currentTimeMillis()
        commit(cur.copy(items = sortItems(cur.items.map { if (it.code in matchedCodes) it.copy(found = true, foundZoneName = zoneName, foundAtMs = if (it.found && it.foundAtMs > 0L) it.foundAtMs else now) else it })))
    }
    fun archiveCurrentSnapshot() { val c = _session.value; if (!c.isActive) return; appendHistoryEntry(DailyHistoryEntry("${c.sessionDateKey.ifBlank { todayKey() }}_${System.currentTimeMillis()}", c.sessionDateKey.ifBlank { todayKey() }, c.sessionDateLabel.ifBlank { todayLabel() }, c.zoneName, System.currentTimeMillis(), c.items)) }
    fun deleteHistoryEntry(id: String) { val n = _history.value.filterNot { it.id == id }; saveHistoryToPrefs(n); _history.value = n }
    fun clearSession() { prefs.edit().remove("zoneId").remove("zoneName").remove("mev").remove("dateKey").remove("dateLabel").remove("items").apply(); _session.value = ActiveSearchSession() }
    private fun urisToJson(l: List<String>) = JSONArray().apply { l.forEach { put(it) } }
    private fun jsonToUris(a: JSONArray?) = if (a == null) emptyList() else (0 until a.length()).mapNotNull { a.optString(it).takeIf { s -> s.isNotBlank() } }

    private fun itemsToJson(items: List<SearchTargetItem>) = JSONArray().apply {
        items.forEach { i ->
            put(JSONObject().apply {
                put("code", i.code)
                put("mev", i.mevCode)
                put("cont", i.contCode)
                put("w33d", i.w33dCode)
                put("supplier", i.supplier)
                put("note", i.note)
                put("found", i.found)
                put("zone", i.foundZoneName)
                put("at", i.foundAtMs)
                put("area", i.targetArea)
                put("tag", i.sourceTag)
                put("photos", urisToJson(i.photoUris))
            })
        }
    }

    private fun jsonToItems(arr: JSONArray) = (0 until arr.length()).map {
        val o = arr.getJSONObject(it)
        SearchTargetItem(
            code = o.optString("code"),
            mevCode = o.optString("mev"),
            note = o.optString("note"),
            found = o.optBoolean("found"),
            foundZoneName = o.optString("zone"),
            foundAtMs = o.optLong("at"),
            targetArea = o.optString("area"),
            sourceTag = o.optString("tag"),
            photoUris = jsonToUris(o.optJSONArray("photos")),
            contCode = o.optString("cont"),
            w33dCode = o.optString("w33d"),
            supplier = o.optString("supplier")
        )
    }

    private fun commit(s: ActiveSearchSession) { prefs.edit().putString("zoneId", s.zoneId).putString("zoneName", s.zoneName).putString("mev", s.batchMev).putString("dateKey", s.sessionDateKey.ifBlank { todayKey() }).putString("dateLabel", s.sessionDateLabel.ifBlank { todayLabel() }).putString("items", itemsToJson(s.items).toString()).apply(); _session.value = s }
    private fun loadSessionFromPrefs(): ActiveSearchSession { val zId = prefs.getString("zoneId", "").orEmpty(); val raw = prefs.getString("items", "").orEmpty(); if (zId.isBlank() || raw.isBlank()) return ActiveSearchSession(); return runCatching { ActiveSearchSession(zId, prefs.getString("zoneName", "").orEmpty(), prefs.getString("mev", "").orEmpty(), prefs.getString("dateKey", "").orEmpty().ifBlank { todayKey() }, prefs.getString("dateLabel", "").orEmpty().ifBlank { todayLabel() }, sortItems(jsonToItems(JSONArray(raw)))) }.getOrDefault(ActiveSearchSession()) }
    private fun appendHistoryEntry(e: DailyHistoryEntry) { val n = (listOf(e) + _history.value).take(60); saveHistoryToPrefs(n); _history.value = n }
    private fun saveHistoryToPrefs(l: List<DailyHistoryEntry>) { val a = JSONArray(); l.forEach { e -> a.put(JSONObject().apply { put("id", e.id); put("dateKey", e.dateKey); put("dateLabel", e.dateLabel); put("zoneName", e.zoneName); put("archivedAt", e.archivedAtMs); put("items", itemsToJson(e.items)) }) }; prefs.edit().putString("history_v1", a.toString()).apply() }
    private fun loadHistoryFromPrefs(): List<DailyHistoryEntry> { val r = prefs.getString("history_v1", "").orEmpty(); if (r.isBlank()) return emptyList(); return runCatching { val a = JSONArray(r); (0 until a.length()).map { val o = a.getJSONObject(it); DailyHistoryEntry(o.optString("id"), o.optString("dateKey"), o.optString("dateLabel"), o.optString("zoneName"), o.optLong("archivedAt"), jsonToItems(o.getJSONArray("items"))) } }.getOrDefault(emptyList()) }
}
