package com.smartwarehouse.scanner.search

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class CatalogItem(
    val code: String,
    val status: String, // HANG_32 | DONG_AN | CHO_DUYET
    val group: String = "",
    val note: String = "",
    val reason: String = "",
    val updatedAt: String = ""
)

object MasterCatalog {
    private var cache: LinkedHashMap<String, CatalogItem>? = null
    private val _version = MutableStateFlow(0)
    val version: StateFlow<Int> = _version.asStateFlow()

    private fun file(ctx: Context) = File(ctx.filesDir, "master_catalog.tsv")
    private fun today() = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(Date())
    private fun cleanCell(s: String) = s.replace('\t', ' ').replace('\n', ' ').replace('\r', ' ').trim()

    private fun fixDigits(s: String) = s
        .replace('O', '0').replace('Q', '0')
        .replace('I', '1').replace('L', '1').replace('|', '1')
        .replace('Z', '2').replace('S', '5').replace('G', '6').replace('B', '8')

    fun normalizeCode(raw: String): String {
        val s = raw.trim().uppercase().replace(Regex("[^A-Z0-9|]"), "")
        if (s.length in 15..17 && s[s.length - 3] == 'T') return fixDigits(s.dropLast(3)) + "T" + fixDigits(s.takeLast(2))
        if (s.length in 13..14 && (s.endsWith('H') || s.endsWith('A'))) return fixDigits(s.dropLast(1)) + s.last()
        return fixDigits(s)
    }

    fun cleanKey(raw: String): String {
        val trimmed = raw.trim().uppercase()
        if (trimmed.isEmpty()) return ""
        val norm = normalizeCode(trimmed)
        return if (norm.isNotEmpty()) norm else trimmed
    }

    @Synchronized fun load(ctx: Context): Map<String, CatalogItem> {
        cache?.let { return it }
        val f = file(ctx)
        if (!f.exists()) runCatching {
            ctx.assets.open("master_catalog.tsv").use { inp -> f.outputStream().use { inp.copyTo(it) } }
        }
        val map = LinkedHashMap<String, CatalogItem>()
        if (f.exists()) f.readLines(Charsets.UTF_8).drop(1).forEach { line ->
            val p = line.split('\t')
            val c = p.getOrNull(0)?.trim()?.uppercase().orEmpty()
            if (c.isNotEmpty()) map[c] = CatalogItem(
                code = c,
                status = p.getOrElse(1) { "CHO_DUYET" },
                group = p.getOrElse(2) { "" },
                note = p.getOrElse(3) { "" },
                reason = p.getOrElse(4) { "" },
                updatedAt = p.getOrElse(5) { "" }
            )
        }
        cache = map
        return map
    }

    @Synchronized private fun save(ctx: Context) {
        val map = cache ?: return
        val sb = StringBuilder("MA_LIEU\tTRANG_THAI\tNHOM\tGHI_CHU\tLY_DO_HOI\tNGAY_CAP_NHAT\n")
        map.values.forEach { i ->
            sb.append("${i.code}\t${i.status}\t${cleanCell(i.group)}\t${cleanCell(i.note)}\t${cleanCell(i.reason)}\t${i.updatedAt}\n")
        }
        file(ctx).writeText(sb.toString(), Charsets.UTF_8)
        _version.value = _version.value + 1
    }

    fun getPending(ctx: Context) = load(ctx).values.filter { it.status == "CHO_DUYET" }

    fun find(ctx: Context, raw: String): CatalogItem? {
        val trimmed = raw.trim().uppercase()
        if (trimmed.isEmpty()) return null
        val map = load(ctx)
        return map[trimmed] ?: map[normalizeCode(trimmed)]
    }

    fun suggest(ctx: Context, q: String, limit: Int = 8): List<CatalogItem> {
        val k = q.trim().uppercase()
        if (k.length < 2) return emptyList()
        return load(ctx).values.filter { it.code.contains(k) || it.group.uppercase().contains(k) || it.note.uppercase().contains(k) }.take(limit)
    }

    @Synchronized fun confirm(ctx: Context, code: String, isHang32: Boolean, extraNote: String = "") {
        val key = cleanKey(code)
        if (key.isEmpty()) return
        val map = (load(ctx) as? LinkedHashMap) ?: LinkedHashMap(load(ctx))
        val old = map[code.trim().uppercase()] ?: map[key] ?: CatalogItem(key, "CHO_DUYET")
        val mergedNote = if (extraNote.isBlank()) old.note else listOf(old.note, extraNote.trim()).filter { it.isNotBlank() }.distinct().joinToString(" | ")
        map[old.code] = old.copy(status = if (isHang32) "HANG_32" else "DONG_AN", note = mergedNote, reason = "", updatedAt = today())
        cache = map
        save(ctx)
    }

    @Synchronized fun upsert(ctx: Context, rawCode: String, status: String, group: String = "", note: String = "", oldCodeToReplace: String? = null) {
        val key = cleanKey(rawCode)
        if (key.isEmpty()) return
        val map = (load(ctx) as? LinkedHashMap) ?: LinkedHashMap(load(ctx))
        if (!oldCodeToReplace.isNullOrBlank()) {
            val oldKey = oldCodeToReplace.trim().uppercase()
            if (oldKey != key) map.remove(oldKey)
        }
        val prev = map[key]
        map[key] = CatalogItem(
            code = key,
            status = status,
            group = group.trim(),
            note = note.trim(),
            reason = if (status == "CHO_DUYET") (prev?.reason.orEmpty()) else "",
            updatedAt = today()
        )
        cache = map
        save(ctx)
    }

    @Synchronized fun toggleWarehouse(ctx: Context, rawCode: String): String? {
        val existing = find(ctx, rawCode) ?: return null
        val nextStatus = if (existing.status == "HANG_32") "DONG_AN" else "HANG_32"
        val map = (load(ctx) as? LinkedHashMap) ?: LinkedHashMap(load(ctx))
        map[existing.code] = existing.copy(status = nextStatus, reason = "", updatedAt = today())
        cache = map
        save(ctx)
        return nextStatus
    }

    @Synchronized fun delete(ctx: Context, rawCode: String): Boolean {
        val existing = find(ctx, rawCode) ?: return false
        val map = (load(ctx) as? LinkedHashMap) ?: LinkedHashMap(load(ctx))
        val removed = map.remove(existing.code) != null
        if (removed) {
            cache = map
            save(ctx)
        }
        return removed
    }

    @Synchronized fun queueIfUnknown(ctx: Context, raw: String, reason: String) {
        val c = normalizeCode(raw)
        if (!Regex("^10\\d{10,13}(T\\d{2}|[HA])?$").matches(c)) return
        val map = (load(ctx) as? LinkedHashMap) ?: LinkedHashMap(load(ctx))
        if (!map.containsKey(c)) {
            map[c] = CatalogItem(c, "CHO_DUYET", reason = reason, updatedAt = today())
            cache = map
            save(ctx)
        }
    }

    @Synchronized fun importFromExcelCache(ctx: Context, excelCache: ExcelCache): Pair<Int, Int> {
        val map = (load(ctx) as? LinkedHashMap) ?: LinkedHashMap(load(ctx))
        var updated = 0
        var skipped = 0
        val headerWords = setOf("MA_LIEU", "MA_HANG", "MÃ HÀNG", "MÃ LIỆU", "CODE", "STT", "TRANG_THAI", "TRẠNG THÁI")

        fun parseStatusToken(raw: String): String? {
            val u = raw.trim().uppercase()
            if (u.isEmpty()) return null
            return when {
                u.contains("DONG_AN") || u.contains("ĐỒNG AN") || u.contains("DONG AN") || u == "DA" || u == "ĐA" -> "DONG_AN"
                u.contains("HANG_32") || u.contains("HÀNG 32") || u.contains("HANG 32") || u == "32" || u.contains("VSIP") -> "HANG_32"
                u.contains("CHO_DUYET") || u.contains("CHỜ DUYỆT") -> "CHO_DUYET"
                else -> null
            }
        }

        for (sheet in excelCache.sheets) {
            val sheetDefault = parseStatusToken(sheet.name)
            for (row in sheet.rows) {
                val rawFirst = row.getOrNull(0)?.trim().orEmpty()
                if (rawFirst.isEmpty() || rawFirst.uppercase() in headerWords) {
                    skipped++
                    continue
                }
                val codeKey = cleanKey(rawFirst)
                if (codeKey.length < 3) {
                    skipped++
                    continue
                }
                var detectedStatus: String? = null
                val extraCols = mutableListOf<String>()
                for (cIdx in 1 until row.size) {
                    val cell = row[cIdx].trim()
                    if (cell.isEmpty()) continue
                    val st = parseStatusToken(cell)
                    if (st != null && detectedStatus == null) {
                        detectedStatus = st
                    } else {
                        extraCols += cell
                    }
                }
                val finalStatus = detectedStatus ?: sheetDefault ?: "HANG_32"
                val prev = map[codeKey]
                val grp = extraCols.getOrNull(0)?.takeIf { it.length <= 40 } ?: prev?.group.orEmpty()
                val noteTxt = extraCols.drop(1).filter { !it.matches(Regex("^\\d{4}-\\d{2}-\\d{2}$")) }.joinToString(" | ").ifBlank { prev?.note.orEmpty() }
                map[codeKey] = CatalogItem(
                    code = codeKey,
                    status = finalStatus,
                    group = grp,
                    note = noteTxt,
                    reason = "",
                    updatedAt = today()
                )
                updated++
            }
        }
        if (updated > 0) {
            cache = map
            save(ctx)
        }
        return updated to skipped
    }

    fun inspectTextCodes(ctx: Context, rawText: String): Triple<List<CatalogItem>, List<CatalogItem>, List<String>> {
        val h32 = LinkedHashMap<String, CatalogItem>()
        val da = LinkedHashMap<String, CatalogItem>()
        val unk = LinkedHashSet<String>()
        rawText.lines().forEach { line ->
            val cl = line.replace(Regex("^\\s*[-*•]?\\s*\\[[xX\\s]?]\\s*"), "").trim()
            if (cl.isEmpty()) return@forEach
            val tokens = if (cl.contains("|")) listOf(cl.substringBefore("|").trim())
            else cl.split(',', ';', '\t', ' ').map { it.trim() }
            for (tok in tokens) {
                if (tok.length < 3 || tok.startsWith("MÃ", true) || tok.startsWith("STT", true)) continue
                val found = find(ctx, tok)
                when (found?.status) {
                    "HANG_32" -> h32[found.code] = found
                    "DONG_AN" -> da[found.code] = found
                    "CHO_DUYET" -> unk.add(found.code)
                    else -> unk.add(tok.uppercase())
                }
            }
        }
        return Triple(h32.values.toList(), da.values.toList(), unk.toList())
    }
}
