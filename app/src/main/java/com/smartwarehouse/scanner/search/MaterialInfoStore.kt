package com.smartwarehouse.scanner.search

import android.content.Context
import android.net.Uri
import org.json.*
import java.io.File

data class MaterialInfoItem(
    val code: String,
    val description: String = "",
    val photoPath: String? = null,
    val updatedAtMs: Long = System.currentTimeMillis()
) {
    fun dateLabel(): String = ship32Fmt(updatedAtMs, "dd/MM/yyyy HH:mm")
    fun matchesQuery(query: String): Boolean {
        val toks = query.trim().lowercase().split(Regex("\\s+")).filter { it.isNotBlank() }
        if (toks.isEmpty()) return true
        val blob = "$code $description".lowercase()
        return toks.all { blob.contains(it) }
    }
}

object MaterialInfoStore {
    private fun dbFile(ctx: Context) = File(ctx.filesDir, "material_info_db.json")
    private fun photoDir(ctx: Context) = File(ctx.filesDir, "material_info_photos").apply {
        if (!exists()) mkdirs()
        File(this, ".nomedia").apply { if (!exists()) createNewFile() }
    }

    fun movePhotoToStore(ctx: Context, srcPath: String): String {
        val src = File(srcPath)
        val dir = photoDir(ctx)
        if (!src.exists() || src.parentFile?.absolutePath == dir.absolutePath) return srcPath
        val dst = File(dir, "mi_${System.currentTimeMillis()}_${(100..999).random()}.jpg")
        src.copyTo(dst, overwrite = true)
        src.delete()
        return dst.absolutePath
    }

    fun importFromUri(ctx: Context, uri: Uri): Result<String> =
        Ship32Store.saveOriginalUri(ctx, uri).map { movePhotoToStore(ctx, it) }

    fun loadAll(ctx: Context): List<MaterialInfoItem> = runCatching {
        val f = dbFile(ctx); if (!f.exists()) return emptyList()
        val arr = JSONArray(f.readText())
        (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            MaterialInfoItem(
                code = o.optString("code"),
                description = o.optString("description"),
                photoPath = o.optString("photoPath").ifBlank { null },
                updatedAtMs = o.optLong("updatedAtMs")
            )
        }.sortedBy { it.code.uppercase() }
    }.getOrDefault(emptyList())

    fun saveAll(ctx: Context, items: List<MaterialInfoItem>) {
        val arr = JSONArray()
        items.forEach { it ->
            val o = JSONObject()
                .put("code", it.code)
                .put("description", it.description)
                .put("updatedAtMs", it.updatedAtMs)
            if (!it.photoPath.isNullOrBlank()) o.put("photoPath", it.photoPath)
            arr.put(o)
        }
        dbFile(ctx).writeText(arr.toString())
    }

    fun getByCode(ctx: Context, code: String): MaterialInfoItem? {
        val k = code.trim()
        return loadAll(ctx).firstOrNull { it.code.equals(k, ignoreCase = true) }
    }

    fun upsert(ctx: Context, item: MaterialInfoItem): List<MaterialInfoItem> {
        val cleanCode = item.code.trim()
        if (cleanCode.isEmpty()) return loadAll(ctx)
        val all = loadAll(ctx)
        val old = all.firstOrNull { it.code.equals(cleanCode, ignoreCase = true) }
        if (old?.photoPath != null && old.photoPath != item.photoPath) {
            File(old.photoPath).delete()
        }
        val saved = item.copy(code = cleanCode, description = item.description.trim(), updatedAtMs = System.currentTimeMillis())
        val updated = (all.filterNot { it.code.equals(cleanCode, ignoreCase = true) } + saved).sortedBy { it.code.uppercase() }
        saveAll(ctx, updated)
        return updated
    }

    fun delete(ctx: Context, code: String): List<MaterialInfoItem> {
        val all = loadAll(ctx)
        all.firstOrNull { it.code.equals(code, ignoreCase = true) }?.photoPath?.let { File(it).delete() }
        return all.filterNot { it.code.equals(code, ignoreCase = true) }.also { saveAll(ctx, it) }
    }
}
