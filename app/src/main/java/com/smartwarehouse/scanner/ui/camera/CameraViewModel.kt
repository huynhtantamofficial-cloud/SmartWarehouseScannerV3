package com.smartwarehouse.scanner.ui.camera

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.smartwarehouse.scanner.database.CartonEntity
import com.smartwarehouse.scanner.inventory.CartonRepository
import com.smartwarehouse.scanner.inventory.LabelImageStore
import com.smartwarehouse.scanner.recognition.LabelParser
import com.smartwarehouse.scanner.recognition.ParsedLabel
import com.smartwarehouse.scanner.settings.ScanSettings
import com.smartwarehouse.scanner.settings.ScanSettingsRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject
import kotlin.math.abs

enum class ScanStatus { SCANNING, RECOGNIZED, SAVING, SAVED, DUPLICATE_HOLD, PAUSED, ERROR }

data class CameraUiState(
    val status: ScanStatus = ScanStatus.SCANNING,
    val statusMessage: String = "Đưa tem vào ô khung giữa...",
    val isPaused: Boolean = false,
    val isAutoScan: Boolean = true,
    val sessionCount: Int = 0,
    val scanSuccessTick: Int = 0,
    val previewLabel: ParsedLabel? = null,
    val lastSavedCarton: CartonEntity? = null
)

private data class BurstSample(
    val label: ParsedLabel,
    val bitmap: Bitmap?,
    val sharpness: Long
)

@HiltViewModel
class CameraViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    @ApplicationContext private val appContext: Context,
    private val cartonRepository: CartonRepository,
    settingsRepository: ScanSettingsRepository
) : ViewModel() {

    val zoneId: String = checkNotNull(savedStateHandle["zoneId"])
    private val settings = settingsRepository.settingsFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, ScanSettings())

    private val _uiState = MutableStateFlow(CameraUiState())
    val uiState: StateFlow<CameraUiState> = _uiState.asStateFlow()

    private val burstSamples = mutableListOf<BurstSample>()
    private var burstStartMs: Long = 0L
    private var emptyFramesCount: Int = 0
    private var lastSavedKey: String = ""
    private var lastSavedAtMs: Long = 0L
    private var isCommittingBurst: Boolean = false

    @Synchronized
    private fun clearBurst() {
        burstSamples.forEach { it.bitmap?.recycle() }
        burstSamples.clear()
        burstStartMs = 0L
    }

    fun toggleAutoScan() {
        val nextAuto = !_uiState.value.isAutoScan
        clearBurst()
        lastSavedKey = ""
        _uiState.update {
            it.copy(
                isAutoScan = nextAuto,
                isPaused = false,
                status = ScanStatus.SCANNING,
                statusMessage = if (nextAuto) "TỰ ĐỘNG: Đưa tem vào ô khung giữa" else "THỦ CÔNG: Bấm nút để chụp & lưu"
            )
        }
    }

    fun togglePause() {
        val nextPaused = !_uiState.value.isPaused
        if (!nextPaused) {
            clearBurst()
            lastSavedKey = ""
        }
        _uiState.update {
            it.copy(
                isPaused = nextPaused,
                status = if (nextPaused) ScanStatus.PAUSED else ScanStatus.SCANNING,
                statusMessage = if (nextPaused) "Đã tạm dừng quét" else "Đưa tem vào ô khung giữa..."
            )
        }
    }

    @Synchronized
    fun onOcrFrame(rawText: String, barcode: String, frameBitmap: Bitmap? = null) {
        val state = _uiState.value
        if (state.isPaused || isCommittingBurst) {
            frameBitmap?.recycle()
            return
        }

        val parsed = LabelParser.parse(rawText, barcode)
        val now = System.currentTimeMillis()

        if (!state.isAutoScan) {
            frameBitmap?.recycle()
            if (parsed.hasValidContent()) {
                val code = parsed.materialCode.ifBlank { parsed.code.ifBlank { parsed.barcodeValue.ifBlank { "Văn bản OCR" } } }
                _uiState.update { it.copy(previewLabel = parsed, status = ScanStatus.RECOGNIZED, statusMessage = "Đã thấy: $code (Bấm Lưu)") }
            } else {
                _uiState.update { it.copy(previewLabel = null, status = ScanStatus.SCANNING, statusMessage = "THỦ CÔNG: Đưa tem vào ô khung") }
            }
            return
        }

        if (!parsed.hasValidContent()) {
            frameBitmap?.recycle()
            emptyFramesCount++
            if (burstSamples.isNotEmpty() && (now - burstStartMs) >= 500L) {
                commitBurstLocked()
                return
            }
            if (emptyFramesCount >= 3) lastSavedKey = ""
            if (burstSamples.isEmpty() && state.status != ScanStatus.SAVING) {
                _uiState.update { it.copy(status = ScanStatus.SCANNING, statusMessage = "Đưa tem vào ô khung giữa...") }
            }
            return
        }

        emptyFramesCount = 0
        val currentKey = buildQuickKey(parsed)

        if (currentKey.isNotEmpty() && currentKey == lastSavedKey && (now - lastSavedAtMs) < 2500L) {
            frameBitmap?.recycle()
            _uiState.update {
                it.copy(
                    status = ScanStatus.DUPLICATE_HOLD,
                    statusMessage = "Đã ăn tem này! Lia sang tem khác..."
                )
            }
            return
        }

        if (burstSamples.isEmpty()) burstStartMs = now

        val sharpness = frameBitmap?.let { computeSharpness(it) } ?: 0L
        burstSamples.add(BurstSample(parsed, frameBitmap, sharpness))

        val count = burstSamples.size
        _uiState.update {
            it.copy(
                status = ScanStatus.RECOGNIZED,
                statusMessage = "Đang quét liên thanh ($count/5)..."
            )
        }

        if (count >= 5 || (count >= 2 && (now - burstStartMs) >= 850L)) {
            commitBurstLocked()
        }
    }

    private fun commitBurstLocked() {
        if (burstSamples.isEmpty() || isCommittingBurst) return
        isCommittingBurst = true

        val samples = burstSamples.toList()
        burstSamples.clear()
        burstStartMs = 0L

        val bestSample = samples.maxByOrNull { it.sharpness * 10L + it.label.rawOcrText.length }!!
        val bestBitmap = bestSample.bitmap
        samples.forEach { if (it.bitmap !== bestBitmap) it.bitmap?.recycle() }

        val mergedLabel = mergeBurstLabels(samples.map { it.label })
        lastSavedKey = buildQuickKey(mergedLabel)
        lastSavedAtMs = System.currentTimeMillis()

        saveCarton(mergedLabel, "Quét 5x", directBitmap = bestBitmap)
    }

    private fun mergeBurstLabels(labels: List<ParsedLabel>): ParsedLabel {
        fun bestOf(selector: (ParsedLabel) -> String): String =
            labels.map(selector).filter { it.isNotBlank() }.maxByOrNull { it.length }.orEmpty()

        val allLines = LinkedHashSet<String>()
        labels.sortedByDescending { it.rawOcrText.length }.forEach { lbl ->
            lbl.rawOcrText.lines().map { it.trim() }.filter { it.isNotEmpty() }.forEach { line ->
                if (allLines.none { it.equals(line, ignoreCase = true) }) allLines.add(line)
            }
        }

        val mat = bestOf { it.materialCode }
        val cd = bestOf { it.code }
        return ParsedLabel(
            materialCode = mat.ifBlank { cd },
            code = cd.ifBlank { mat },
            productName = bestOf { it.productName },
            specification = bestOf { it.specification },
            quantity = bestOf { it.quantity },
            poNumber = bestOf { it.poNumber },
            lotNumber = bestOf { it.lotNumber },
            date = bestOf { it.date },
            supplier = bestOf { it.supplier },
            barcodeValue = bestOf { it.barcodeValue },
            rawOcrText = allLines.joinToString("\n")
        )
    }

    private fun buildQuickKey(p: ParsedLabel): String {
        val code = (p.materialCode.ifBlank { p.code }).uppercase().replace(Regex("[^A-Z0-9]"), "")
        if (code.length >= 4) return "C:$code"
        val bc = p.barcodeValue.uppercase().replace(Regex("[^A-Z0-9]"), "")
        if (bc.length >= 4) return "B:$bc"
        return p.rawOcrText.uppercase().replace(Regex("\\s+"), "").take(24)
    }

    private fun computeSharpness(bmp: Bitmap): Long {
        return runCatching {
            val w = 160
            val h = 80
            val small = Bitmap.createScaledBitmap(bmp, w, h, true)
            val pixels = IntArray(w * h)
            small.getPixels(pixels, 0, w, 0, 0, w, h)
            if (small !== bmp) small.recycle()

            var score = 0L
            for (y in 0 until h - 1) {
                val row = y * w
                for (x in 0 until w - 1) {
                    val c = pixels[row + x] and 0xFF
                    val r = pixels[row + x + 1] and 0xFF
                    val d = pixels[row + w + x] and 0xFF
                    score += abs(c - r) + abs(c - d)
                }
            }
            score
        }.getOrDefault(0L)
    }

    fun manualCapture(captureBitmap: (() -> Bitmap?)? = null) {
        val label = _uiState.value.previewLabel
        if (label == null || !label.hasValidContent()) {
            _uiState.update { it.copy(status = ScanStatus.ERROR, statusMessage = "Chưa nhận diện được nội dung tem!") }
            return
        }
        val bmp = runCatching { captureBitmap?.invoke() }.getOrNull()
        saveCarton(label, "Thủ công", directBitmap = bmp)
    }

    fun onGalleryImageScanned(rawText: String, barcode: String, imageUri: Uri? = null) {
        val parsed = LabelParser.parse(rawText, barcode)
        if (!parsed.hasValidContent() && rawText.isBlank()) {
            _uiState.update { it.copy(status = ScanStatus.ERROR, statusMessage = "Ảnh không có chữ/mã hợp lệ") }
            return
        }
        saveCarton(parsed, "Thư viện", imageUri = imageUri)
    }

    private fun saveCarton(
        label: ParsedLabel,
        source: String,
        directBitmap: Bitmap? = null,
        imageUri: Uri? = null
    ) {
        viewModelScope.launch {
            _uiState.update { it.copy(status = ScanStatus.SAVING, statusMessage = "Đang lưu bản nét nhất...") }
            cartonRepository.saveScannedCarton(zoneId, label)
                .onSuccess { saved ->
                    withContext(Dispatchers.IO) {
                        when {
                            imageUri != null -> LabelImageStore.saveFromUri(appContext, saved.recordId, imageUri)
                            directBitmap != null -> {
                                LabelImageStore.saveBitmap(appContext, saved.recordId, directBitmap)
                                directBitmap.recycle()
                            }
                        }
                    }
                    isCommittingBurst = false
                    val code = saved.materialCode.ifBlank { saved.code.ifBlank { saved.barcodeValue.ifBlank { "Đã lưu tem" } } }
                    _uiState.update {
                        it.copy(
                            status = ScanStatus.SAVED,
                            statusMessage = "TÍT! Đã lưu ($source):$code",
                            sessionCount = it.sessionCount + 1,
                            scanSuccessTick = it.scanSuccessTick + 1,
                            lastSavedCarton = saved
                        )
                    }
                }
                .onFailure { err ->
                    directBitmap?.recycle()
                    isCommittingBurst = false
                    _uiState.update { it.copy(status = ScanStatus.ERROR, statusMessage = "Lỗi lưu: ${err.message}") }
                }
        }
    }

    fun undoLastCarton() {
        val last = _uiState.value.lastSavedCarton ?: return
        viewModelScope.launch {
            cartonRepository.deleteCarton(last.recordId, zoneId)
            LabelImageStore.imageFile(appContext, last.recordId).delete()
            lastSavedKey = ""
            _uiState.update {
                it.copy(
                    lastSavedCarton = null,
                    sessionCount = (it.sessionCount - 1).coerceAtLeast(0),
                    statusMessage = "Đã xóa thùng vừa quét"
                )
            }
        }
    }

    fun onAnalyzerError(t: Throwable) {
        isCommittingBurst = false
        _uiState.update { it.copy(status = ScanStatus.ERROR, statusMessage = "Lỗi OCR: ${t.localizedMessage}") }
    }

    override fun onCleared() {
        clearBurst()
        super.onCleared()
    }
}
