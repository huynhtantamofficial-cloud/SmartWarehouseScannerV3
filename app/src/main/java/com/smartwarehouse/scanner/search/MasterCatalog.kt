package com.smartwarehouse.scanner.search

import android.content.Context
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
    }

    fun getPending(ctx: Context) = load(ctx).values.filter { it.status == "CHO_DUYET" }
    fun find(ctx: Context, raw: String) = load(ctx)[normalizeCode(raw)]
    fun suggest(ctx: Context, q: String, limit: Int = 8): List<CatalogItem> {
        val k = q.trim().uppercase()
        if (k.length < 2) return emptyList()
        return load(ctx).values.filter { it.code.contains(k) }.take(limit)
    }

    @Synchronized fun confirm(ctx: Context, code: String, isHang32: Boolean, extraNote: String = "") {
        val map = (load(ctx) as? LinkedHashMap) ?: LinkedHashMap(load(ctx))
        val old = map[code] ?: CatalogItem(code, "CHO_DUYET")
        val mergedNote = if (extraNote.isBlank()) old.note else listOf(old.note, extraNote.trim()).filter { it.isNotBlank() }.joinToString(" | ")
        map[code] = old.copy(status = if (isHang32) "HANG_32" else "DONG_AN", note = mergedNote, reason = "", updatedAt = today())
        cache = map
        save(ctx)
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
}
