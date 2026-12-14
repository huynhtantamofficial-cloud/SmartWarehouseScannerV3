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

    private data class PendingPhotoTask(
        val code: String,
        val description: String,
        val photoIndex: Int,
        val totalPhotos: Int,
        val photo: MaterialPhotoEntry
    )

    private suspend fun runBatch(ctx: Context) = coroutineScope {
        val tasks = synchronized(dbLock) {
            MaterialInfoStore.loadAll(ctx).flatMap { item ->
                item.photos.mapIndexedNotNull { idx, p ->
                    if (p.needsSync()) PendingPhotoTask(item.code, item.description, idx + 1, item.photos.size, p) else null
                }
            }
        }
        if (tasks.isEmpty()) return@coroutineScope
        val total = tasks.size
        val done = AtomicInteger(0); val ok = AtomicInteger(0); val fail = AtomicInteger(0)
        val sem = Semaphore(2)
        _state.update { it.copy(isSyncing = true, status = "Đang đẩy ảnh gốc lên Telegram (0/$total)...") }
        tasks.map { task ->
            async {
                sem.withPermit {
                    if (uploadOnePhoto(ctx, task)) ok.incrementAndGet() else fail.incrementAndGet()
                    val d = done.incrementAndGet()
                    _state.update {
                        it.copy(
                            isSyncing = true,
                            status = "Đẩy gốc ($d/$total): ${task.code} (${task.photo.label})",
                            version = it.version + 1
                        )
                    }
                }
            }
        }.awaitAll()
        val msg = "Đồng bộ xong: ${ok.get()} ảnh OK" + if (fail.get() > 0) ", ${fail.get()} lỗi" else ""
        _state.update { it.copy(isSyncing = false, status = msg, version = it.version + 1) }
    }

    private fun uploadOnePhoto(ctx: Context, task: PendingPhotoTask): Boolean = runCatching {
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

        // Nén ảnh trên app thành bản xem trước siêu nhẹ (~30-50 KB) để app nhẹ và backup gọn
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
}
