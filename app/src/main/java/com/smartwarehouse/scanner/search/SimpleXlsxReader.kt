package com.smartwarehouse.scanner.search

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Xml
import org.json.*
import org.xmlpull.v1.XmlPullParser
import java.io.*
import java.util.zip.ZipInputStream

data class ExcelSheetData(val name: String, val headers: List<String>, val rows: List<List<String>>)
data class ExcelCache(val fileName: String, val sheets: List<ExcelSheetData>)

object SimpleXlsxReader {
    private fun cacheFile(ctx: Context) = File(ctx.filesDir, "excel_lookup_cache.json")

    fun getFileName(ctx: Context, uri: Uri): String {
        ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) return c.getString(0) ?: "excel.xlsx"
        }
        return uri.lastPathSegment?.substringAfterLast('/') ?: "excel.xlsx"
    }

    fun importAndCache(ctx: Context, uri: Uri): Result<ExcelCache> = runCatching {
        val name = getFileName(ctx, uri)
        val entries = LinkedHashMap<String, ByteArray>()
        ctx.contentResolver.openInputStream(uri)?.use { raw ->
            ZipInputStream(raw).use { zis ->
                var e = zis.nextEntry
                while (e != null) {
                    if (!e.isDirectory && (e.name == "xl/sharedStrings.xml" || (e.name.startsWith("xl/worksheets/sheet") && e.name.endsWith(".xml")))) {
                        entries[e.name] = zis.readBytes()
                    }
                    zis.closeEntry(); e = zis.nextEntry
                }
            }
        } ?: error("Không mở được file")
        val shared = entries["xl/sharedStrings.xml"]?.let { parseSharedStrings(it) } ?: emptyList()
        val sheetKeys = entries.keys.filter { it.startsWith("xl/worksheets/sheet") }
            .sortedBy { Regex("\\d+").find(it)?.value?.toIntOrNull() ?: 99 }
        val sheets = sheetKeys.mapIndexedNotNull { idx, key ->
            val allRows = parseSheet(entries[key]!!, shared).filter { r -> r.any { it.isNotBlank() } }
            if (allRows.isEmpty()) null else ExcelSheetData("Sheet ${idx + 1}", allRows.first(), allRows.drop(1))
        }
        if (sheets.isEmpty()) error("File không có dữ liệu")
        ExcelCache(name, sheets).also { saveCache(ctx, it) }
    }

    private fun parseSharedStrings(bytes: ByteArray): List<String> {
        val out = mutableListOf<String>()
        val p = Xml.newPullParser().apply { setInput(ByteArrayInputStream(bytes), "UTF-8") }
        var inSi = false; val sb = StringBuilder()
        while (p.eventType != XmlPullParser.END_DOCUMENT) {
            when (p.eventType) {
                XmlPullParser.START_TAG -> if (p.name == "si") { inSi = true; sb.setLength(0) } else if (inSi && p.name == "t") sb.append(p.nextText())
                XmlPullParser.END_TAG -> if (p.name == "si") { out.add(sb.toString().trim()); inSi = false }
            }
            p.next()
        }
        return out
    }

    private fun colIdx(ref: String?): Int {
        if (ref.isNullOrEmpty()) return -1
        var n = 0
        for (ch in ref) { if (!ch.isLetter()) break; n = n * 26 + (ch.uppercaseChar() - 'A' + 1) }
        return (n - 1).coerceAtLeast(0)
    }

    private fun parseSheet(bytes: ByteArray, shared: List<String>): List<List<String>> {
        val rows = mutableListOf<List<String>>()
        val p = Xml.newPullParser().apply { setInput(ByteArrayInputStream(bytes), "UTF-8") }
        var cur: MutableList<String>? = null; var cType = ""; var cCol = -1
        while (p.eventType != XmlPullParser.END_DOCUMENT) {
            when (p.eventType) {
                XmlPullParser.START_TAG -> when (p.name) {
                    "row" -> cur = mutableListOf()
                    "c" -> { cType = p.getAttributeValue(null, "t").orEmpty(); cCol = colIdx(p.getAttributeValue(null, "r")) }
                    "v", "t" -> if (cur != null && (p.name == "v" || cType == "inlineStr")) {
                        val raw = p.nextText().trim()
                        val v = when (cType) {
                            "s" -> shared.getOrNull(raw.toIntOrNull() ?: -1).orEmpty()
                            "b" -> if (raw == "1") "TRUE" else "FALSE"
                            else -> if (raw.endsWith(".0")) raw.dropLast(2) else raw
                        }
                        val target = if (cCol >= 0) cCol else cur.size
                        while (cur.size <= target) cur.add("")
                        cur[target] = v
                    }
                }
                XmlPullParser.END_TAG -> if (p.name == "row" && cur != null) { rows.add(cur); cur = null }
            }
            p.next()
        }
        return rows
    }

    private fun saveCache(ctx: Context, cache: ExcelCache) {
        val root = JSONObject().put("fileName", cache.fileName)
        val sArr = JSONArray()
        cache.sheets.forEach { s ->
            val o = JSONObject().put("name", s.name).put("headers", JSONArray(s.headers))
            val rArr = JSONArray(); s.rows.forEach { rArr.put(JSONArray(it)) }
            sArr.put(o.put("rows", rArr))
        }
        cacheFile(ctx).writeText(root.put("sheets", sArr).toString())
    }

    fun loadCache(ctx: Context): ExcelCache? = runCatching {
        val f = cacheFile(ctx); if (!f.exists()) return null
        val root = JSONObject(f.readText())
        val sArr = root.getJSONArray("sheets")
        val sheets = (0 until sArr.length()).map { i ->
            val o = sArr.getJSONObject(i)
            val hArr = o.getJSONArray("headers")
            val headers = (0 until hArr.length()).map { hArr.optString(it) }
            val rArr = o.getJSONArray("rows")
            val rows = (0 until rArr.length()).map { r -> val ca = rArr.getJSONArray(r); (0 until ca.length()).map { ca.optString(it) } }
            ExcelSheetData(o.optString("name"), headers, rows)
        }
        ExcelCache(root.optString("fileName"), sheets)
    }.getOrNull()
}
