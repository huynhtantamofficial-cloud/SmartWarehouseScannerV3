package com.smartwarehouse.scanner.search

import android.content.Context
import android.net.Uri
import org.json.*
import java.io.*
import java.util.Locale

data class MaterialPhotoEntry(
    val id: String = "mp_${System.currentTimeMillis()}_${(100..999).random()}",
    val label: String = "",
    val photoPath: String? = null,
    val telegramFileId: String? = null,
    val telegramMessageId: Long? = null,
    val originalSizeBytes: Long = 0L,
    val isThumbnailOnly: Boolean = false,
    val addedAtMs: Long = System.currentTimeMillis()
) {
    fun hasLocalFile(): Boolean = !photoPath.isNullOrBlank() && File(photoPath).exists()
    fun isSynced(): Boolean = !telegramFileId.isNullOrBlank()
    fun needsSync(): Boolean = hasLocalFile() && !isSynced()
    fun hasAnyPhoto(): Boolean = hasLocalFile() || isSynced()

    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        if (label.isNotBlank()) put("label", label)
        if (!photoPath.isNullOrBlank()) put("photoPath", photoPath)
        if (!telegramFileId.isNullOrBlank()) put("telegramFileId", telegramFileId)
        if (telegramMessageId != null && telegramMessageId > 0L) put("telegramMessageId", telegramMessageId)
        if (originalSizeBytes > 0L) put("originalSizeBytes", originalSizeBytes)
        put("isThumbnailOnly", isThumbnailOnly)
        put("addedAtMs", addedAtMs)
    }

    companion object {
        fun fromJson(o: JSONObject): MaterialPhotoEntry = MaterialPhotoEntry(
            id = o.optString("id").ifBlank { "mp_${System.nanoTime()}" },
            label = o.optString("label", ""),
            photoPath = o.optString("photoPath").ifBlank { null },
            telegramFileId = o.optString("telegramFileId").ifBlank { null },
            telegramMessageId = if (o.has("telegramMessageId") && !o.isNull("telegramMessageId")) o.optLong("telegramMessageId").takeIf { it > 0L } else null,
            originalSizeBytes = o.optLong("originalSizeBytes", 0L),
            isThumbnailOnly = o.optBoolean("isThumbnailOnly", false),
            addedAtMs = o.optLong("addedAtMs", System.currentTimeMillis())
        )
    }
}

data class MaterialInfoItem(
    val code: String,
    val description: String = "",
    val photos: List<MaterialPhotoEntry> = emptyList(),
    val updatedAtMs: Long = System.currentTimeMillis()
) {
    val photoPath: String?
        get() = photos.firstOrNull { !it.photoPath.isNullOrBlank() }?.photoPath

    val telegramFileId: String?
        get() = photos.firstOrNull { !it.telegramFileId.isNullOrBlank() }?.telegramFileId

    val telegramMessageId: Long?
        get() = photos.firstOrNull { (it.telegramMessageId ?: 0L) > 0L }?.telegramMessageId

    val isThumbnailOnly: Boolean
        get() = photos.isNotEmpty() && photos.all { it.isThumbnailOnly }

    val photoCount: Int
        get() = photos.count { it.hasAnyPhoto() }

    fun dateKey(): String = ship32Fmt(updatedAtMs, "yyyy-MM-dd")
    fun dateLabel(): String = ship32Fmt(updatedAtMs, "dd/MM/yyyy HH:mm")
    fun hasAnyPhoto(): Boolean = photos.any { it.hasAnyPhoto() }
    fun needsSync(): Boolean = photos.any { it.needsSync() }
    fun isSynced(): Boolean = photos.any { it.hasAnyPhoto() } && photos.all { !it.hasAnyPhoto() || it.isSynced() }
    fun syncedPhotoCount(): Int = photos.count { it.isSynced() }
    fun pendingPhotoCount(): Int = photos.count { it.needsSync() }

    fun matchesQuery(query: String): Boolean {
        val toks = query.trim().lowercase().split(Regex("\\s+")).filter { it.isNotBlank() }
        if (toks.isEmpty()) return true
        val labels = photos.joinToString(" ") { it.label }
        val blob = "$code $description $labels".lowercase()
        return toks.all { blob.contains(it) }
    }
}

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
            val photosArr = o.optJSONArray("photos")
            val photosList = if (photosArr != null) {
                (0 until photosArr.length()).map { j -> MaterialPhotoEntry.fromJson(photosArr.getJSONObject(j)) }
            } else {
                // Tự động chuyển đổi dữ liệu 1 ảnh cũ sang danh sách nhiều ảnh
                val legacyPath = o.optString("photoPath").ifBlank { null }
                val legacyFileId = o.optString("telegramFileId").ifBlank { null }
                val legacyMsgId = if (o.has("telegramMessageId") && !o.isNull("telegramMessageId")) o.optLong("telegramMessageId").takeIf { it > 0L } else null
                if (!legacyPath.isNullOrBlank() || !legacyFileId.isNullOrBlank()) {
                    listOf(
                        MaterialPhotoEntry(
                            id = "legacy_${o.optString("code")}",
                            label = "Ảnh 1",
                            photoPath = legacyPath,
                            telegramFileId = legacyFileId,
                            telegramMessageId = legacyMsgId,
                            originalSizeBytes = o.optLong("originalSizeBytes", 0L),
                            isThumbnailOnly = o.optBoolean("isThumbnailOnly", false),
                            addedAtMs = o.optLong("updatedAtMs", System.currentTimeMillis())
                        )
                    )
                } else emptyList()
            }
            MaterialInfoItem(
                code = o.optString("code"),
                description = o.optString("description"),
                photos = photosList,
                updatedAtMs = o.optLong("updatedAtMs", System.currentTimeMillis())
            )
        }.sortedBy { it.code.uppercase() }
    }.getOrDefault(emptyList())

    fun saveAll(ctx: Context, items: List<MaterialInfoItem>) {
        val arr = JSONArray()
        items.forEach { item ->
            val o = JSONObject()
                .put("code", item.code)
                .put("description", item.description)
                .put("updatedAtMs", item.updatedAtMs)
            val pArr = JSONArray()
            item.photos.forEach { pArr.put(it.toJson()) }
            o.put("photos", pArr)
            arr.put(o)
        }
        dbFile(ctx).writeText(arr.toString())
    }

    fun getByCode(ctx: Context, code: String): MaterialInfoItem? =
        loadAll(ctx).firstOrNull { it.code.equals(code.trim(), ignoreCase = true) }

    fun upsertWithPhotos(
        ctx: Context,
        code: String,
        description: String,
        newPhotos: List<MaterialPhotoEntry>
    ): List<MaterialInfoItem> {
        val cleanCode = code.trim()
        if (cleanCode.isEmpty()) return loadAll(ctx)
        val all = loadAll(ctx)
        val old = all.firstOrNull { it.code.equals(cleanCode, ignoreCase = true) }
        val oldById = old?.photos?.associateBy { it.id }.orEmpty()

        val keptIds = newPhotos.map { it.id }.toSet()
        // Xóa file cục bộ và thu hồi trên Telegram đối với các tấm ảnh đã bị người dùng xóa khỏi danh sách
        old?.photos?.forEach { prev ->
            if (prev.id !in keptIds) {
                prev.photoPath?.let { File(it).delete() }
                TelegramSyncManager.deleteRemoteAsync(ctx, prev.telegramMessageId)
            }
        }

        val normalizedPhotos = newPhotos.mapIndexed { index, entry ->
            val prev = oldById[entry.id]
            val pathChanged = prev == null || prev.photoPath != entry.photoPath
            if (pathChanged && prev != null) {
                prev.photoPath?.let { File(it).delete() }
                TelegramSyncManager.deleteRemoteAsync(ctx, prev.telegramMessageId)
            }
            val localLen = entry.photoPath?.let { p -> File(p).takeIf { it.exists() }?.length() } ?: 0L
            entry.copy(
                label = entry.label.trim().ifBlank { "Ảnh ${index + 1}" },
                telegramFileId = if (pathChanged) entry.telegramFileId else (entry.telegramFileId ?: prev?.telegramFileId),
                telegramMessageId = if (pathChanged) entry.telegramMessageId else (entry.telegramMessageId ?: prev?.telegramMessageId),
                originalSizeBytes = if (pathChanged) localLen else (entry.originalSizeBytes.takeIf { it > 0L } ?: prev?.originalSizeBytes ?: localLen),
                isThumbnailOnly = if (pathChanged) entry.isThumbnailOnly else (entry.isThumbnailOnly || (prev?.isThumbnailOnly == true))
            )
        }

        val saved = MaterialInfoItem(
            code = cleanCode,
            description = description.trim(),
            photos = normalizedPhotos,
            updatedAtMs = System.currentTimeMillis()
        )
        return (all.filterNot { it.code.equals(cleanCode, ignoreCase = true) } + saved)
            .sortedBy { it.code.uppercase() }.also { saveAll(ctx, it) }
    }

    fun delete(ctx: Context, code: String): List<MaterialInfoItem> {
        val all = loadAll(ctx)
        val target = all.firstOrNull { it.code.equals(code, ignoreCase = true) }
        target?.photos?.forEach { p ->
            p.photoPath?.let { File(it).delete() }
            TelegramSyncManager.deleteRemoteAsync(ctx, p.telegramMessageId)
        }
        return all.filterNot { it.code.equals(code, ignoreCase = true) }.also { saveAll(ctx, it) }
    }

    fun getOriginalPhotoForZoom(ctx: Context, code: String, photo: MaterialPhotoEntry): Result<File> = runCatching {
        val local = photo.photoPath?.let { File(it) }
        if (!photo.isThumbnailOnly && local != null && local.exists() && local.length() > 0L) return@runCatching local
        val fileId = photo.telegramFileId
        if (fileId.isNullOrBlank()) {
            if (local != null && local.exists()) return@runCatching local
            error("Không có ảnh gốc để xem")
        }
        val safeCode = code.replace(Regex("[^A-Za-z0-9_-]"), "_")
        val cacheFile = File(TelegramImageHelper.zoomCacheDir(ctx), "zoom_${safeCode}_${photo.id.takeLast(6)}_${fileId.takeLast(8)}.jpg")
        if (cacheFile.exists() && cacheFile.length() > 0L) return@runCatching cacheFile
        CloudVaultManager.downloadOriginalPhoto(ctx, fileId, cacheFile).getOrThrow()
    }

    fun getOriginalPhotoForZoom(ctx: Context, item: MaterialInfoItem): Result<File> {
        val first = item.photos.firstOrNull { it.hasAnyPhoto() } ?: return Result.failure(IllegalStateException("Không có ảnh"))
        return getOriginalPhotoForZoom(ctx, item.code, first)
    }

    fun totalPendingPhotos(ctx: Context): Int = loadAll(ctx).sumOf { it.pendingPhotoCount() }

    fun totalSyncedPhotos(ctx: Context): Int = loadAll(ctx).sumOf { it.syncedPhotoCount() }

    fun storageSummary(ctx: Context): Pair<Int, Long> {
        val dir = photoDir(ctx)
        return TelegramImageHelper.countImageFiles(dir) to TelegramImageHelper.calcDirBytes(dir)
    }
}
