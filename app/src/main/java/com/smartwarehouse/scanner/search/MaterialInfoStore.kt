package com.smartwarehouse.scanner.search

import android.content.Context
import android.net.Uri
import org.json.*
import java.io.*
import java.util.Locale
import java.util.zip.*

data class MaterialInfoItem(
    val code: String,
    val description: String = "",
    val photoPath: String? = null,
    val updatedAtMs: Long = System.currentTimeMillis(),
    val telegramFileId: String? = null,
    val telegramMessageId: Long? = null,
    val originalSizeBytes: Long = 0L,
    val isThumbnailOnly: Boolean = false
) {
    fun dateKey(): String = ship32Fmt(updatedAtMs, "yyyy-MM-dd")
    fun dateLabel(): String = ship32Fmt(updatedAtMs, "dd/MM/yyyy HH:mm")
    fun isSynced(): Boolean = !telegramFileId.isNullOrBlank()
    fun needsSync(): Boolean = !photoPath.isNullOrBlank() && File(photoPath).exists() && !isSynced()
    fun hasAnyPhoto(): Boolean = (!photoPath.isNullOrBlank() && File(photoPath).exists()) || isSynced()
    fun matchesQuery(query: String): Boolean {
        val toks = query.trim().lowercase().split(Regex("\\s+")).filter { it.isNotBlank() }
        if (toks.isEmpty()) return true
        val blob = "$code$description".lowercase()
        return toks.all { blob.contains(it) }
    }
}

data class BackupEstimate(val totalItems: Int, val totalPhotos: Int, val totalBytes: Long, val unknownCount: Int)

object MaterialInfoStore {
    private fun dbFile(ctx: Context) = File(ctx.filesDir, "material_info_db.json")
    fun photoDir(ctx: Context) = File(ctx.filesDir, "material_info_photos").apply {
        if (!exists()) mkdirs()
        File(this, ".nomedia").apply { if (!exists()) createNewFile() }
    }

    fun formatSize(bytes: Long): String = when {
        bytes >= 1024L * 1024L * 1024L -> String.format(Locale.US, "%.2f GB", bytes / (1024.0 * 1024.0 * 1024.0))
        bytes >= 1024L * 1024L -> String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
        bytes >= 1024L -> String.format(Locale.US, "%.0f KB", bytes / 1024.0)
        else -> "$bytes B"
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
                updatedAtMs = o.optLong("updatedAtMs"),
                telegramFileId = o.optString("telegramFileId").ifBlank { null },
                telegramMessageId = if (o.has("telegramMessageId") && !o.isNull("telegramMessageId")) o.optLong("telegramMessageId").takeIf { it > 0L } else null,
                originalSizeBytes = o.optLong("originalSizeBytes", 0L),
                isThumbnailOnly = o.optBoolean("isThumbnailOnly", false)
            )
        }.sortedBy { it.code.uppercase() }
    }.getOrDefault(emptyList())

    fun saveAll(ctx: Context, items: List<MaterialInfoItem>) {
        val arr = JSONArray()
        items.forEach {
            val o = JSONObject()
                .put("code", it.code)
                .put("description", it.description)
                .put("updatedAtMs", it.updatedAtMs)
                .put("isThumbnailOnly", it.isThumbnailOnly)
            if (!it.photoPath.isNullOrBlank()) o.put("photoPath", it.photoPath)
            if (!it.telegramFileId.isNullOrBlank()) o.put("telegramFileId", it.telegramFileId)
            if (it.telegramMessageId != null && it.telegramMessageId > 0L) o.put("telegramMessageId", it.telegramMessageId)
            if (it.originalSizeBytes > 0L) o.put("originalSizeBytes", it.originalSizeBytes)
            arr.put(o)
        }
        dbFile(ctx).writeText(arr.toString())
    }

    fun getByCode(ctx: Context, code: String): MaterialInfoItem? =
        loadAll(ctx).firstOrNull { it.code.equals(code.trim(), ignoreCase = true) }

    fun upsert(ctx: Context, item: MaterialInfoItem): List<MaterialInfoItem> {
        val cleanCode = item.code.trim()
        if (cleanCode.isEmpty()) return loadAll(ctx)
        val all = loadAll(ctx)
        val old = all.firstOrNull { it.code.equals(cleanCode, ignoreCase = true) }
        val photoChanged = old?.photoPath != item.photoPath
        if (photoChanged) {
            old?.photoPath?.let { File(it).delete() }
            TelegramSyncManager.deleteRemoteAsync(ctx, old?.telegramMessageId)
        }
        val saved = item.copy(
            code = cleanCode,
            description = item.description.trim(),
            telegramFileId = if (photoChanged) item.telegramFileId else (item.telegramFileId ?: old?.telegramFileId),
            telegramMessageId = if (photoChanged) item.telegramMessageId else (item.telegramMessageId ?: old?.telegramMessageId),
            originalSizeBytes = if (photoChanged) (item.photoPath?.let { File(it).length() } ?: 0L) else (old?.originalSizeBytes ?: 0L),
            isThumbnailOnly = if (photoChanged) item.isThumbnailOnly else (item.isThumbnailOnly || (old?.isThumbnailOnly == true)),
            updatedAtMs = System.currentTimeMillis()
        )
        return (all.filterNot { it.code.equals(cleanCode, ignoreCase = true) } + saved)
            .sortedBy { it.code.uppercase() }.also { saveAll(ctx, it) }
    }

    fun delete(ctx: Context, code: String): List<MaterialInfoItem> {
        val all = loadAll(ctx)
        val target = all.firstOrNull { it.code.equals(code, ignoreCase = true) }
        target?.photoPath?.let { File(it).delete() }
        TelegramSyncManager.deleteRemoteAsync(ctx, target?.telegramMessageId)
        return all.filterNot { it.code.equals(code, ignoreCase = true) }.also { saveAll(ctx, it) }
    }

    fun getOriginalPhotoForZoom(ctx: Context, item: MaterialInfoItem): Result<File> = runCatching {
        val local = item.photoPath?.let { File(it) }
        if (!item.isThumbnailOnly && local != null && local.exists() && local.length() > 0L) return@runCatching local
        val fileId = item.telegramFileId
        if (fileId.isNullOrBlank()) {
            if (local != null && local.exists()) return@runCatching local
            error("Không có ảnh gốc để xem")
        }
        val safeCode = item.code.replace(Regex("[^A-Za-z0-9_-]"), "_")
        val cacheFile = File(TelegramImageHelper.zoomCacheDir(ctx), "zoom_${safeCode}_${fileId.takeLast(8)}.jpg")
        if (cacheFile.exists() && cacheFile.length() > 0L) return@runCatching cacheFile
        TelegramBotClient.downloadImageByFileId(TelegramConfig.getBotToken(ctx), fileId, cacheFile).getOrThrow()
    }

    fun estimateBackupSize(ctx: Context): BackupEstimate {
        val items = loadAll(ctx).toMutableList()
        val token = TelegramConfig.getBotToken(ctx)
        var totalBytes = dbFile(ctx).takeIf { it.exists() }?.length() ?: 0L
        var photos = 0; var unknown = 0; var changed = false
        for (i in items.indices) {
            val it = items[i]
            if (!it.hasAnyPhoto()) continue
            photos++
            val local = it.photoPath?.let { p -> File(p) }
            if (!it.isThumbnailOnly && local != null && local.exists()) {
                totalBytes += local.length()
            } else if (it.originalSizeBytes > 0L) {
                totalBytes += it.originalSizeBytes
            } else {
                val fid = it.telegramFileId.orEmpty()
                val safe = it.code.replace(Regex("[^A-Za-z0-9_-]"), "_")
                val cached = File(TelegramImageHelper.zoomCacheDir(ctx), "zoom_${safe}_${fid.takeLast(8)}.jpg")
                val sz = when {
                    cached.exists() && cached.length() > 0L -> cached.length()
                    token.isNotEmpty() && fid.isNotEmpty() -> TelegramBotClient.getFileSize(token, fid).getOrDefault(0L)
                    else -> 0L
                }
                if (sz > 0L) { totalBytes += sz; items[i] = it.copy(originalSizeBytes = sz); changed = true }
                else { unknown++; totalBytes += local?.length() ?: 0L }
            }
        }
        if (changed) saveAll(ctx, items)
        return BackupEstimate(items.size, photos, totalBytes, unknown)
    }

    fun exportFullBackupZip(ctx: Context, outUri: Uri, onProgress: (Int, Int, String) -> Unit): Result<Int> = runCatching {
        val items = loadAll(ctx)
        val photoItems = items.filter { it.hasAnyPhoto() }
        var okPhotos = 0
        val os = ctx.contentResolver.openOutputStream(outUri) ?: error("Không mở được file để lưu")
        ZipOutputStream(BufferedOutputStream(os)).use { zos ->
            val db = dbFile(ctx)
            if (db.exists()) {
                zos.putNextEntry(ZipEntry("material_info_db.json"))
                db.inputStream().use { it.copyTo(zos, 16384) }
                zos.closeEntry()
            }
            photoItems.forEachIndexed { idx, item ->
                onProgress(idx + 1, photoItems.size, item.code)
                val f = getOriginalPhotoForZoom(ctx, item).getOrNull() ?: return@forEachIndexed
                val safe = item.code.replace(Regex("[^A-Za-z0-9_-]"), "_")
                zos.putNextEntry(ZipEntry("photos/$safe.jpg"))
                FileInputStream(f).use { it.copyTo(zos, 16384) }
                zos.closeEntry()
                okPhotos++
            }
        }
        okPhotos
    }

    fun storageSummary(ctx: Context): Pair<Int, Long> {
        val dir = photoDir(ctx)
        return TelegramImageHelper.countImageFiles(dir) to TelegramImageHelper.calcDirBytes(dir)
    }
}
