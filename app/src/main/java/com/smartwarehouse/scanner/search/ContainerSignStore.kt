package com.smartwarehouse.scanner.search

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

data class ContainerSignPhoto(
    val id: String = "csp_${System.currentTimeMillis()}_${(100..999).random()}",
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
        if (!photoPath.isNullOrBlank()) put("photoPath", photoPath)
        if (!telegramFileId.isNullOrBlank()) put("telegramFileId", telegramFileId)
        if (telegramMessageId != null && telegramMessageId > 0L) put("telegramMessageId", telegramMessageId)
        if (originalSizeBytes > 0L) put("originalSizeBytes", originalSizeBytes)
        put("isThumbnailOnly", isThumbnailOnly)
        put("addedAtMs", addedAtMs)
    }

    companion object {
        fun fromJson(o: JSONObject): ContainerSignPhoto = ContainerSignPhoto(
            id = o.optString("id").ifBlank { "csp_${System.nanoTime()}" },
            photoPath = o.optString("photoPath").ifBlank { null },
            telegramFileId = o.optString("telegramFileId").ifBlank { null },
            telegramMessageId = if (o.has("telegramMessageId") && !o.isNull("telegramMessageId")) o.optLong("telegramMessageId").takeIf { it > 0L } else null,
            originalSizeBytes = o.optLong("originalSizeBytes", 0L),
            isThumbnailOnly = o.optBoolean("isThumbnailOnly", false),
            addedAtMs = o.optLong("addedAtMs", System.currentTimeMillis())
        )
    }
}

data class ContainerSignEntry(
    val id: String = UUID.randomUUID().toString(),
    val containerNo: String = "",
    val materialCode: String = "",
    val note: String = "",
    val photos: List<ContainerSignPhoto> = emptyList(),
    val isSigned: Boolean = false,
    val createdAtMs: Long = System.currentTimeMillis(),
    val signedAtMs: Long? = null
) {
    val photoCount: Int get() = photos.count { it.hasAnyPhoto() }
    fun createdLabel(): String = ship32Fmt(createdAtMs, "dd/MM/yyyy HH:mm")
    fun signedLabel(): String = signedAtMs?.let { ship32Fmt(it, "dd/MM HH:mm") }.orEmpty()
    fun hasAnyPhoto(): Boolean = photos.any { it.hasAnyPhoto() }
    fun needsSync(): Boolean = photos.any { it.needsSync() }
    fun isAllSynced(): Boolean = photos.any { it.hasAnyPhoto() } && photos.all { !it.hasAnyPhoto() || it.isSynced() }
    fun syncedPhotoCount(): Int = photos.count { it.isSynced() }
    fun pendingPhotoCount(): Int = photos.count { it.needsSync() }

    fun matchesQuery(query: String): Boolean {
        val toks = query.trim().lowercase().split(Regex("\\s+")).filter { it.isNotBlank() }
        if (toks.isEmpty()) return true
        val statusTxt = if (isSigned) "da ky đã ký" else "chua ky chưa ký"
        val blob = "cong công $containerNo $materialCode $note ${createdLabel()} $statusTxt".lowercase()
        return toks.all { blob.contains(it) }
    }
}

object ContainerSignStore {
    private val dbLock = Any()
    private val _version = MutableStateFlow(0)
    val version: StateFlow<Int> = _version.asStateFlow()

    private fun dbFile(ctx: Context) = File(ctx.filesDir, "container_sign_db.json")
    fun photoDir(ctx: Context) = File(ctx.filesDir, "container_sign_photos").apply {
        if (!exists()) mkdirs()
        File(this, ".nomedia").apply { if (!exists()) createNewFile() }
    }

    fun movePhotoToStore(ctx: Context, srcPath: String): String {
        val src = File(srcPath)
        val dir = photoDir(ctx)
        if (!src.exists() || src.parentFile?.absolutePath == dir.absolutePath) return srcPath
        val dst = File(dir, "cs_${System.currentTimeMillis()}_${(100..999).random()}.jpg")
        src.copyTo(dst, overwrite = true)
        src.delete()
        return dst.absolutePath
    }

    fun importFromUri(ctx: Context, uri: Uri): Result<String> =
        Ship32Store.saveOriginalUri(ctx, uri).map { movePhotoToStore(ctx, it) }

    fun loadAll(ctx: Context): List<ContainerSignEntry> = synchronized(dbLock) {
        runCatching {
            val f = dbFile(ctx)
            if (!f.exists()) return emptyList()
            val arr = JSONArray(f.readText())
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                val pArr = o.optJSONArray("photos") ?: JSONArray()
                val pList = (0 until pArr.length()).map { j -> ContainerSignPhoto.fromJson(pArr.getJSONObject(j)) }
                val signedAt = if (o.has("signedAtMs") && !o.isNull("signedAtMs")) o.optLong("signedAtMs").takeIf { it > 0L } else null
                ContainerSignEntry(
                    id = o.optString("id").ifBlank { UUID.randomUUID().toString() },
                    containerNo = o.optString("containerNo", ""),
                    materialCode = o.optString("materialCode", ""),
                    note = o.optString("note", ""),
                    photos = pList,
                    isSigned = o.optBoolean("isSigned", false),
                    createdAtMs = o.optLong("createdAtMs", System.currentTimeMillis()),
                    signedAtMs = signedAt
                )
            }.sortedWith(compareBy<ContainerSignEntry> { it.isSigned }.thenByDescending { it.createdAtMs })
        }.getOrDefault(emptyList())
    }

    fun saveAll(ctx: Context, list: List<ContainerSignEntry>) {
        synchronized(dbLock) {
            val arr = JSONArray()
            list.forEach { e ->
                val o = JSONObject()
                    .put("id", e.id)
                    .put("containerNo", e.containerNo)
                    .put("materialCode", e.materialCode)
                    .put("note", e.note)
                    .put("isSigned", e.isSigned)
                    .put("createdAtMs", e.createdAtMs)
                if (e.signedAtMs != null && e.signedAtMs > 0L) o.put("signedAtMs", e.signedAtMs)
                val pArr = JSONArray()
                e.photos.forEach { pArr.put(it.toJson()) }
                o.put("photos", pArr)
                arr.put(o)
            }
            dbFile(ctx).writeText(arr.toString())
        }
        _version.value = _version.value + 1
    }

    fun upsert(ctx: Context, entry: ContainerSignEntry): List<ContainerSignEntry> {
        val all = loadAll(ctx)
        val old = all.firstOrNull { it.id == entry.id }
        val keptIds = entry.photos.map { it.id }.toSet()
        old?.photos?.forEach { prev ->
            if (prev.id !in keptIds) {
                prev.photoPath?.let { runCatching { File(it).delete() } }
                TelegramSyncManager.deleteRemoteAsync(ctx, prev.telegramMessageId)
            }
        }
        val cleanContainer = entry.containerNo.trim().uppercase()
        val cleanCode = entry.materialCode.trim().uppercase()
        val normalizedPhotos = entry.photos.map { p ->
            val localLen = p.photoPath?.let { path -> File(path).takeIf { it.exists() }?.length() } ?: 0L
            p.copy(originalSizeBytes = p.originalSizeBytes.takeIf { it > 0L } ?: localLen)
        }
        val saved = entry.copy(
            containerNo = cleanContainer,
            materialCode = cleanCode,
            note = entry.note.trim(),
            photos = normalizedPhotos,
            signedAtMs = if (entry.isSigned) (entry.signedAtMs ?: System.currentTimeMillis()) else null
        )
        val next = (all.filterNot { it.id == saved.id } + saved)
            .sortedWith(compareBy<ContainerSignEntry> { it.isSigned }.thenByDescending { it.createdAtMs })
        saveAll(ctx, next)
        if (saved.needsSync()) {
            TelegramSyncManager.triggerSync(ctx)
        }
        return next
    }

    fun appendPhotos(ctx: Context, entryId: String, newPaths: List<String>): List<ContainerSignEntry> {
        val all = loadAll(ctx)
        val target = all.firstOrNull { it.id == entryId } ?: return all
        val added = newPaths.map { p -> ContainerSignPhoto(photoPath = p, isThumbnailOnly = false) }
        return upsert(ctx, target.copy(photos = target.photos + added))
    }

    fun toggleSigned(ctx: Context, entryId: String): List<ContainerSignEntry> {
        val all = loadAll(ctx)
        val target = all.firstOrNull { it.id == entryId } ?: return all
        val nextSigned = !target.isSigned
        return upsert(
            ctx,
            target.copy(
                isSigned = nextSigned,
                signedAtMs = if (nextSigned) System.currentTimeMillis() else null
            )
        )
    }

    fun markContainerSigned(ctx: Context, containerNo: String): Int {
        val targetKey = containerNo.trim().uppercase()
        if (targetKey.isEmpty()) return 0
        val all = loadAll(ctx)
        var changed = 0
        val now = System.currentTimeMillis()
        val updated = all.map { e ->
            if (!e.isSigned && e.containerNo.equals(targetKey, ignoreCase = true)) {
                changed++
                e.copy(isSigned = true, signedAtMs = now)
            } else e
        }
        if (changed > 0) {
            saveAll(ctx, updated.sortedWith(compareBy<ContainerSignEntry> { it.isSigned }.thenByDescending { it.createdAtMs }))
        }
        return changed
    }

    fun delete(ctx: Context, entryId: String): List<ContainerSignEntry> {
        val all = loadAll(ctx)
        val target = all.firstOrNull { it.id == entryId }
        target?.photos?.forEach { p ->
            p.photoPath?.let { runCatching { File(it).delete() } }
            TelegramSyncManager.deleteRemoteAsync(ctx, p.telegramMessageId)
        }
        return all.filterNot { it.id == entryId }.also { saveAll(ctx, it) }
    }

    fun recentContainerNumbers(ctx: Context, limit: Int = 8): List<String> {
        return loadAll(ctx)
            .sortedByDescending { it.createdAtMs }
            .map { it.containerNo.trim().uppercase() }
            .filter { it.isNotEmpty() }
            .distinct()
            .take(limit)
    }

    fun getOriginalPhoto(ctx: Context, entry: ContainerSignEntry, photo: ContainerSignPhoto): Result<File> = runCatching {
        val local = photo.photoPath?.let { File(it) }
        if (!photo.isThumbnailOnly && local != null && local.exists() && local.length() > 0L) return@runCatching local
        val fileId = photo.telegramFileId
        if (fileId.isNullOrBlank()) {
            if (local != null && local.exists() && local.length() > 0L) return@runCatching local
            error("Không có ảnh để xem")
        }
        val safeCont = entry.containerNo.ifBlank { "cong" }.replace(Regex("[^A-Za-z0-9_-]"), "_")
        val cacheFile = File(TelegramImageHelper.zoomCacheDir(ctx), "cs_${safeCont}_${photo.id.takeLast(6)}_${fileId.takeLast(8)}.jpg")
        if (cacheFile.exists() && cacheFile.length() > 0L) return@runCatching cacheFile
        CloudVaultManager.downloadOriginalPhoto(ctx, fileId, cacheFile).getOrThrow()
    }

    fun prepareShareablePaths(ctx: Context, entries: List<ContainerSignEntry>): List<String> {
        val out = mutableListOf<String>()
        for (entry in entries) {
            for (p in entry.photos) {
                if (!p.hasAnyPhoto()) continue
                val hd = getOriginalPhoto(ctx, entry, p).getOrNull()
                if (hd != null && hd.exists() && hd.length() > 0L) {
                    out.add(hd.absolutePath)
                } else if (!p.photoPath.isNullOrBlank() && File(p.photoPath).exists()) {
                    out.add(p.photoPath)
                }
            }
        }
        return out.distinct()
    }

    fun clearSignedLocalPhotos(ctx: Context): Int {
        val all = loadAll(ctx)
        var freed = 0
        val updated = all.map { e ->
            if (!e.isSigned) e
            else {
                val newPhotos = e.photos.map { p ->
                    if (p.isSynced() && !p.photoPath.isNullOrBlank()) {
                        val f = File(p.photoPath)
                        if (f.exists() && f.delete()) freed++
                        p.copy(photoPath = null, isThumbnailOnly = true)
                    } else p
                }
                e.copy(photos = newPhotos)
            }
        }
        if (freed > 0) saveAll(ctx, updated)
        return freed
    }

    fun storageSummary(ctx: Context): Pair<Int, Long> {
        val dir = photoDir(ctx)
        return TelegramImageHelper.countImageFiles(dir) to TelegramImageHelper.calcDirBytes(dir)
    }
}
