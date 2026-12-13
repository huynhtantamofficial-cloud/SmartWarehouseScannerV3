package com.smartwarehouse.scanner.search

import android.content.Context
import android.net.Uri
import org.json.*
import java.io.File

data class MaterialInfoItem(
    val code: String,
    val description: String = "",
    val photoPath: String? = null,
    val updatedAtMs: Long = System.currentTimeMillis(),
    val telegramFileId: String? = null,
    val isThumbnailOnly: Boolean = false
) {
    fun dateKey(): String = ship32Fmt(updatedAtMs, "yyyy-MM-dd")
    fun dateLabel(): String = ship32Fmt(updatedAtMs, "dd/MM/yyyy HH:mm")
    fun isSynced(): Boolean = !telegramFileId.isNullOrBlank()
    fun needsSync(): Boolean = !photoPath.isNullOrBlank() && File(photoPath).exists() && !isSynced()
    fun matchesQuery(query: String): Boolean {
        val toks = query.trim().lowercase().split(Regex("\\s+")).filter { it.isNotBlank() }
        if (toks.isEmpty()) return true
        val blob = "$code $description".lowercase()
        return toks.all { blob.contains(it) }
    }
}

object MaterialInfoStore {
    private fun dbFile(ctx: Context) = File(ctx.filesDir, "material_info_db.json")
    fun photoDir(ctx: Context) = File(ctx.filesDir, "material_info_photos").apply {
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
                updatedAtMs = o.optLong("updatedAtMs"),
                telegramFileId = o.optString("telegramFileId").ifBlank { null },
                isThumbnailOnly = o.optBoolean("isThumbnailOnly", false)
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
                .put("isThumbnailOnly", it.isThumbnailOnly)
            if (!it.photoPath.isNullOrBlank()) o.put("photoPath", it.photoPath)
            if (!it.telegramFileId.isNullOrBlank()) o.put("telegramFileId", it.telegramFileId)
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
        val photoChanged = old?.photoPath != item.photoPath
        if (photoChanged && old?.photoPath != null) {
            File(old.photoPath).delete()
        }
        val keepFileId = if (photoChanged) item.telegramFileId else (item.telegramFileId ?: old?.telegramFileId)
        val keepThumbFlag = if (photoChanged) item.isThumbnailOnly else (item.isThumbnailOnly || (old?.isThumbnailOnly == true))
        val saved = item.copy(
            code = cleanCode,
            description = item.description.trim(),
            telegramFileId = keepFileId,
            isThumbnailOnly = keepThumbFlag,
            updatedAtMs = System.currentTimeMillis()
        )
        val updated = (all.filterNot { it.code.equals(cleanCode, ignoreCase = true) } + saved)
            .sortedBy { it.code.uppercase() }
        saveAll(ctx, updated)
        return updated
    }

    fun delete(ctx: Context, code: String): List<MaterialInfoItem> {
        val all = loadAll(ctx)
        all.firstOrNull { it.code.equals(code, ignoreCase = true) }?.photoPath?.let { File(it).delete() }
        return all.filterNot { it.code.equals(code, ignoreCase = true) }.also { saveAll(ctx, it) }
    }

    fun syncItemToTelegram(ctx: Context, code: String): Result<MaterialInfoItem> = runCatching {
        require(TelegramConfig.isConfigured(ctx)) { "Chưa cấu hình Bot Token hoặc Chat ID" }
        val item = getByCode(ctx, code) ?: error("Không tìm thấy mã $code")
        if (item.isSynced() && item.isThumbnailOnly) return@runCatching item

        val srcPath = item.photoPath ?: error("Mã $code chưa có ảnh")
        val srcFile = File(srcPath)
        require(srcFile.exists() && srcFile.length() > 0L) { "File ảnh gốc không tồn tại" }

        val caption = buildString {
            append(item.code)
            if (item.description.isNotBlank()) append("\n").append(item.description)
        }
        val upload = TelegramBotClient.sendOriginalImage(
            botToken = TelegramConfig.getBotToken(ctx),
            chatId = TelegramConfig.getChatId(ctx),
            imageFile = srcFile,
            caption = caption
        ).getOrThrow()

        val thumbFile = File(photoDir(ctx), "thumb_${System.currentTimeMillis()}_${(100..999).random()}.jpg")
        val thumbOk = TelegramImageHelper.createThumbnail(srcFile, thumbFile).isSuccess
        val finalPath = if (thumbOk) {
            if (srcFile.absolutePath != thumbFile.absolutePath) srcFile.delete()
            thumbFile.absolutePath
        } else {
            if (thumbFile.exists()) thumbFile.delete()
            srcFile.absolutePath
        }

        val all = loadAll(ctx)
        val updatedItem = item.copy(
            photoPath = finalPath,
            telegramFileId = upload.fileId,
            isThumbnailOnly = thumbOk
        )
        val updatedList = (all.filterNot { it.code.equals(item.code, ignoreCase = true) } + updatedItem)
            .sortedBy { it.code.uppercase() }
        saveAll(ctx, updatedList)
        updatedItem
    }

    fun syncAllPending(
        ctx: Context,
        onProgress: (done: Int, total: Int, code: String) -> Unit = { _, _, _ -> }
    ): Pair<Int, Int> {
        val pending = loadAll(ctx).filter { it.needsSync() }
        var ok = 0
        var fail = 0
        pending.forEachIndexed { idx, item ->
            onProgress(idx + 1, pending.size, item.code)
            if (syncItemToTelegram(ctx, item.code).isSuccess) ok++ else fail++
        }
        return ok to fail
    }

    fun getOriginalPhotoForZoom(ctx: Context, item: MaterialInfoItem): Result<File> = runCatching {
        val local = item.photoPath?.let { File(it) }
        if (!item.isThumbnailOnly && local != null && local.exists() && local.length() > 0L) {
            return@runCatching local
        }
        val fileId = item.telegramFileId
        if (fileId.isNullOrBlank()) {
            if (local != null && local.exists()) return@runCatching local
            error("Không có ảnh gốc để xem")
        }
        val safeCode = item.code.replace(Regex("[^A-Za-z0-9_-]"), "_")
        val cacheFile = File(TelegramImageHelper.zoomCacheDir(ctx), "zoom_${safeCode}_${fileId.takeLast(8)}.jpg")
        if (cacheFile.exists() && cacheFile.length() > 0L) return@runCatching cacheFile

        TelegramBotClient.downloadImageByFileId(
            botToken = TelegramConfig.getBotToken(ctx),
            fileId = fileId,
            targetFile = cacheFile
        ).getOrThrow()
    }

    fun pendingSyncCount(ctx: Context): Int = loadAll(ctx).count { it.needsSync() }

    fun storageSummary(ctx: Context): Pair<Int, Long> {
        val dir = photoDir(ctx)
        return TelegramImageHelper.countImageFiles(dir) to TelegramImageHelper.calcDirBytes(dir)
    }
}
