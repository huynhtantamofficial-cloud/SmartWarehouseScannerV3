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
        if (messageId == null || messageId <= 0L || !TelegramConfig.isConfigured(appCtx)) return
        scope.launch {
            TelegramBotClient.deleteMessage(TelegramConfig.getBotToken(appCtx), TelegramConfig.getChatId(appCtx), messageId)
        }
    }

    fun triggerSync(ctx: Context, force: Boolean = false) {
        val appCtx = ctx.applicationContext
        if (!TelegramConfig.isConfigured(appCtx)) return
        if (!force && !TelegramConfig.isAutoSync(appCtx)) return
        if (!running.compareAndSet(false, true)) { rerun.set(true); return }
        scope.launch {
            try { do { rerun.set(false); runBatch(appCtx) } while (rerun.get()) }
            finally { running.set(false) }
        }
    }

    private suspend fun runBatch(ctx: Context) = coroutineScope {
        val pending = synchronized(dbLock) { MaterialInfoStore.loadAll(ctx).filter { it.needsSync() } }
        if (pending.isEmpty()) return@coroutineScope
        val total = pending.size
        val done = AtomicInteger(0); val ok = AtomicInteger(0); val fail = AtomicInteger(0)
        val sem = Semaphore(2)
        val token = TelegramConfig.getBotToken(ctx); val chatId = TelegramConfig.getChatId(ctx)
        _state.update { it.copy(isSyncing = true, status = "Đang đẩy ngầm (0/$total)...") }
        pending.map { item ->
            async {
                sem.withPermit {
                    if (uploadOne(ctx, token, chatId, item)) ok.incrementAndGet() else fail.incrementAndGet()
                    val d = done.incrementAndGet()
                    _state.update { it.copy(isSyncing = true, status = "Đẩy ngầm ($d/$total):${item.code}", version = it.version + 1) }
                }
            }
        }.awaitAll()
        val msg = "Xong: ${ok.get()} OK" + if (fail.get() > 0) ", ${fail.get()} lỗi" else ""
        _state.update { it.copy(isSyncing = false, status = msg, version = it.version + 1) }
    }

    private fun uploadOne(ctx: Context, token: String, chatId: String, item: MaterialInfoItem): Boolean = runCatching {
        val srcPath = item.photoPath ?: return false
        val srcFile = File(srcPath)
        if (!srcFile.exists() || srcFile.length() <= 0L) return false
        val origBytes = srcFile.length()
        val caption = if (item.description.isNotBlank()) "${item.code}\n${item.description}" else item.code
        val upload = TelegramBotClient.sendOriginalImage(token, chatId, srcFile, caption).getOrThrow()
        val thumbFile = File(MaterialInfoStore.photoDir(ctx), "thumb_${System.currentTimeMillis()}_${(100..999).random()}.jpg")
        val thumbOk = TelegramImageHelper.createThumbnail(srcFile, thumbFile).isSuccess
        val finalPath = if (thumbOk) {
            if (srcFile.absolutePath != thumbFile.absolutePath) srcFile.delete()
            thumbFile.absolutePath
        } else {
            if (thumbFile.exists()) thumbFile.delete()
            srcFile.absolutePath
        }
        synchronized(dbLock) {
            val all = MaterialInfoStore.loadAll(ctx)
            val cur = all.firstOrNull { it.code.equals(item.code, ignoreCase = true) } ?: return true
            if (cur.photoPath != srcPath) return true
            val updated = cur.copy(
                photoPath = finalPath,
                telegramFileId = upload.fileId,
                telegramMessageId = upload.messageId,
                originalSizeBytes = origBytes,
                isThumbnailOnly = thumbOk
            )
            MaterialInfoStore.saveAll(ctx, (all.filterNot { it.code.equals(item.code, ignoreCase = true) } + updated).sortedBy { it.code.uppercase() })
        }
        true
    }.getOrDefault(false)
}
