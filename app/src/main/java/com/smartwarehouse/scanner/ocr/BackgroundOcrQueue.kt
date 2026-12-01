package com.smartwarehouse.scanner.ocr

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.smartwarehouse.scanner.inventory.CartonDeduplicator
import com.smartwarehouse.scanner.inventory.CartonRepository
import com.smartwarehouse.scanner.inventory.LabelImageStore
import com.smartwarehouse.scanner.recognition.LabelParser
import com.smartwarehouse.scanner.recognition.ParsedLabel
import com.smartwarehouse.scanner.search.SearchListRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.*
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

data class PendingOcrTask(val file: File, val zoneId: String)

data class BackgroundOcrStatus(
    val pendingCount: Int = 0,
    val processedCount: Int = 0,
    val lastTargetHit: String = "",
    val lastHitTick: Int = 0
)

@Singleton
class BackgroundOcrQueue @Inject constructor(
    @ApplicationContext private val context: Context,
    private val cartonRepo: CartonRepository,
    private val searchRepo: SearchListRepository
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val channel = Channel<PendingOcrTask>(Channel.UNLIMITED)
    private val _status = MutableStateFlow(BackgroundOcrStatus())
    val status: StateFlow<BackgroundOcrStatus> = _status.asStateFlow()

    init {
        scope.launch {
            for (task in channel) {
                processTask(task)
                _status.update { it.copy(pendingCount = (it.pendingCount - 1).coerceAtLeast(0), processedCount = it.processedCount + 1) }
            }
        }
    }

    fun enqueueBitmap(bitmap: Bitmap, zoneId: String) {
        val dir = File(context.cacheDir, "ocr_queue").apply { mkdirs() }
        val file = File(dir, "q_${UUID.randomUUID()}.jpg")
        FileOutputStream(file).use { out -> bitmap.compress(Bitmap.CompressFormat.JPEG, 92, out) }
        bitmap.recycle()
        _status.update { it.copy(pendingCount = it.pendingCount + 1) }
        channel.trySend(PendingOcrTask(file, zoneId))
    }

    private suspend fun processTask(task: PendingOcrTask) {
        try {
            val bmp = BitmapFactory.decodeFile(task.file.absolutePath) ?: return
            val oriented = SmartLabelOrientator.recognizeMultiOrientation(bmp)
            val upright = oriented.uprightBitmap
            val rawParsed = LabelParser.parse(oriented.mergedText, oriented.barcode)
            val finalLabel = if (rawParsed.hasValidContent()) rawParsed else ParsedLabel(materialCode = "Ảnh chờ chọn chữ", rawOcrText = oriented.mergedText)

            val search = searchRepo.session.value
            val matched = if (search.isActive) {
                search.items.filter { CartonDeduplicator.matchesTargetCode(it.code, finalLabel) }.map { it.code }.toSet()
            } else emptySet()

            val zName = cartonRepo.getZoneName(task.zoneId)
            if (matched.isNotEmpty()) {
                searchRepo.markTargetsMatched(matched, zName)
                _status.update { it.copy(lastTargetHit = "TRÚNG HÀNG: ${matched.joinToString(", ")} ($zName)", lastHitTick = it.lastHitTick + 1) }
            }

            cartonRepo.saveScannedCarton(task.zoneId, finalLabel).onSuccess { saved ->
                withContext(Dispatchers.IO) {
                    LabelImageStore.saveBitmap(context, saved.recordId, upright)
                    upright.recycle()
                }
            }.onFailure { upright.recycle() }
        } finally {
            task.file.delete()
        }
    }
}
