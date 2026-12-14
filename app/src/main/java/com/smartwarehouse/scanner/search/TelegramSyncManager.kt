package com.smartwarehouse.scanner.search

import android.content.Context
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

data class TgSyncState(val isSyncing: Boolean = false, val status: String? = null, val version: Int = 0)

object TelegramSyncManager {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val running = AtomicBoolean(false)
    private val rerun = AtomicBoolean(false)
    private val dbLock = Any()
    private val _state = MutableStateFlow(TgSyncState())
    val state: StateFlow<TgSyncState> = _state.asStateFlow()

    fun deleteRemoteAsync(ctx: Context, messageId: Long?) {
        val appCtx = ctx.applicationContext
        if (messageId == null || messageId <= 0L || !CloudVaultManager.isConfigured(appCtx)) return
        scope.launch {
            CloudVaultManager.deleteRemote(appCtx, messageId)
        }
    }

    fun triggerSync(ctx: Context, force: Boolean = false) {
        val appCtx = ctx.applicationContext
        if (!CloudVaultManager.isConfigured(appCtx)) return
        if (!force && !TelegramConfig.isAutoSync(appCtx)) return
        if (!running.compareAndSet(false, true)) { rerun.set(true); return }
        scope.launch {
            try { do { rerun.set(false); runBatch(appCtx) } while (rerun.get()) }
            finally { running.set(false) }
        }
    }

    private sealed interface SyncTask {
        val displayTitle: String
        data class MaterialTask(
            val code: String,
            val description: String,
            val photoIndex: Int,
            val totalPhotos: Int,
            val photo: MaterialPhotoEntry
        ) : SyncTask {
            override val displayTitle: String get() = "$code (${photo.label})"
        }

        data class ContainerSignTask(
            val entry: ContainerSignEntry,
            val photoIndex: Int,
            val totalPhotos: Int,
            val photo: ContainerSignPhoto
        ) : SyncTask {
            override val displayTitle: String get() = "Công ${entry.containerNo.ifBlank { "?" }} (${photoIndex}/${totalPhotos})"
        }
    }

    private suspend fun runBatch(ctx: Context) = coroutineScope {
        val tasks = synchronized(dbLock) {
            val matTasks = MaterialInfoStore.loadAll(ctx).flatMap { item ->
                item.photos.mapIndexedNotNull { idx, p ->
                    if (p.needsSync()) SyncTask.MaterialTask(item.code, item.description, idx + 1, item.photos.size, p) else null
                }
            }
            val signTasks = ContainerSignStore.loadAll(ctx).flatMap { entry ->
                entry.photos.mapIndexedNotNull { idx, p ->
                    if (p.needsSync()) SyncTask.ContainerSignTask(entry, idx + 1, entry.photos.size, p) else null
                }
            }
            matTasks + signTasks
        }
        if (tasks.isEmpty()) return@coroutineScope
        val total = tasks.size
        val done = AtomicInteger(0); val ok = AtomicInteger(0); val fail = AtomicInteger(0)
        val sem = Semaphore(2)
        _state.update { it.copy(isSyncing = true, status = "Đang đẩy ảnh lên Telegram (0/$total)...") }
        tasks.map { task ->
            async {
                sem.withPermit {
                    val success = when (task) {
                        is SyncTask.MaterialTask -> uploadMaterialPhoto(ctx, task)
                        is SyncTask.ContainerSignTask -> uploadContainerSignPhoto(ctx, task)
                    }
                    if (success) ok.incrementAndGet() else fail.incrementAndGet()
                    val d = done.incrementAndGet()
                    _state.update {
                        it.copy(
                            isSyncing = true,
                            status = "Đẩy Telegram ($d/$total): ${task.displayTitle}",
                            version = it.version + 1
                        )
                    }
                }
            }
        }.awaitAll()
        val msg = "Đồng bộ xong: ${ok.get()} ảnh OK" + if (fail.get() > 0) ", ${fail.get()} lỗi" else ""
        _state.update { it.copy(isSyncing = false, status = msg, version = it.version + 1) }
    }

    private fun uploadMaterialPhoto(ctx: Context, task: SyncTask.MaterialTask): Boolean = runCatching {
        val srcPath = task.photo.photoPath ?: return false
        val srcFile = File(srcPath)
        if (!srcFile.exists() || srcFile.length() <= 0L) return false
        val origBytes = srcFile.length()
        val labelPart = if (task.photo.label.isNotBlank()) " (${task.photo.label})" else ""
        val caption = buildString {
            append("📦 ${task.code} • Ảnh ${task.photoIndex}/${task.totalPhotos}$labelPart")
            if (task.description.isNotBlank()) append("\n${task.description}")
        }
        val upload = CloudVaultManager.uploadOriginalPhoto(ctx, srcFile, caption).getOrThrow()

        val thumbFile = File(MaterialInfoStore.photoDir(ctx), "thumb_${System.currentTimeMillis()}_${(100..999).random()}.jpg")
        val thumbOk = TelegramImageHelper.createThumbnail(srcFile, thumbFile, maxSizePx = 420, quality = 68).isSuccess
        val finalPath = if (thumbOk) {
            if (srcFile.absolutePath != thumbFile.absolutePath) srcFile.delete()
            thumbFile.absolutePath
        } else {
            if (thumbFile.exists()) thumbFile.delete()
            srcFile.absolutePath
        }

        synchronized(dbLock) {
            val all = MaterialInfoStore.loadAll(ctx)
            val cur = all.firstOrNull { it.code.equals(task.code, ignoreCase = true) } ?: return true
            val updatedPhotos = cur.photos.map { p ->
                if (p.id == task.photo.id && p.photoPath == srcPath) {
                    p.copy(
                        photoPath = finalPath,
                        telegramFileId = upload.fileId,
                        telegramMessageId = upload.messageId,
                        originalSizeBytes = origBytes,
                        isThumbnailOnly = thumbOk
                    )
                } else p
            }
            val updatedItem = cur.copy(photos = updatedPhotos)
            MaterialInfoStore.saveAll(ctx, (all.filterNot { it.code.equals(task.code, ignoreCase = true) } + updatedItem).sortedBy { it.code.uppercase() })
        }
        true
    }.getOrDefault(false)

    private fun uploadContainerSignPhoto(ctx: Context, task: SyncTask.ContainerSignTask): Boolean = runCatching {
        val srcPath = task.photo.photoPath ?: return false
        val srcFile = File(srcPath)
        if (!srcFile.exists() || srcFile.length() <= 0L) return false
        val origBytes = srcFile.length()
        val e = task.entry
        val statusTag = if (e.isSigned) "ĐÃ KÝ ✓" else "CHƯA KÝ (Lấy trước)"
        val caption = buildString {
            append("✍️ KÝ LIST CÔNG • Công: ${e.containerNo.ifBlank { "Chưa ghi" }}\n")
            append("📌 Trạng thái: $statusTag • Ảnh ${task.photoIndex}/${task.totalPhotos}")
            if (e.materialCode.isNotBlank()) append("\n📦 Mã hàng: ${e.materialCode}")
            if (e.note.isNotBlank()) append("\n📝 Ghi chú: ${e.note}")
        }
        val upload = CloudVaultManager.uploadOriginalPhoto(ctx, srcFile, caption).getOrThrow()

        // Giữ bản xem trước nét cao (1280px, ~120 KB) để chia sẻ hàng loạt qua Zalo cực nhanh và rõ chữ tem
        val previewFile = File(ContainerSignStore.photoDir(ctx), "cs_prev_${System.currentTimeMillis()}_${(100..999).random()}.jpg")
        val prevOk = TelegramImageHelper.createThumbnail(srcFile, previewFile, maxSizePx = 1280, quality = 78).isSuccess
        val finalPath = if (prevOk) {
            if (srcFile.absolutePath != previewFile.absolutePath) srcFile.delete()
            previewFile.absolutePath
        } else {
            if (previewFile.exists()) previewFile.delete()
            srcFile.absolutePath
        }

        val all = ContainerSignStore.loadAll(ctx)
        val cur = all.firstOrNull { it.id == e.id } ?: return true
        val updatedPhotos = cur.photos.map { p ->
            if (p.id == task.photo.id && p.photoPath == srcPath) {
                p.copy(
                    photoPath = finalPath,
                    telegramFileId = upload.fileId,
                    telegramMessageId = upload.messageId,
                    originalSizeBytes = origBytes,
                    isThumbnailOnly = false
                )
            } else p
        }
        val next = all.map { if (it.id == cur.id) cur.copy(photos = updatedPhotos) else it }
        ContainerSignStore.saveAll(ctx, next)
        true
    }.getOrDefault(false)
}
