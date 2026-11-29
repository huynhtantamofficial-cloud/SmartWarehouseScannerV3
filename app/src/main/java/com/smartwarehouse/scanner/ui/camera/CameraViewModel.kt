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
import com.smartwarehouse.scanner.recognition.*
import com.smartwarehouse.scanner.settings.ScanSettings
import com.smartwarehouse.scanner.settings.ScanSettingsRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

enum class ScanStatus { SCANNING, RECOGNIZED, SAVING, SAVED, DUPLICATE_HOLD, PAUSED, ERROR }

data class CameraUiState(
    val status: ScanStatus = ScanStatus.SCANNING,
    val statusMessage: String = "Đang quét tự động...",
    val isPaused: Boolean = false,
    val isAutoScan: Boolean = true,
    val sessionCount: Int = 0,
    val previewLabel: ParsedLabel? = null,
    val lastSavedCarton: CartonEntity? = null
)

@HiltViewModel
class CameraViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    @ApplicationContext private val appContext: Context,
    private val cartonRepository: CartonRepository,
    settingsRepository: ScanSettingsRepository
) : ViewModel() {

    val zoneId: String = checkNotNull(savedStateHandle["zoneId"])
    private val engine = ContinuousScanEngine()
    private val settings = settingsRepository.settingsFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, ScanSettings())

    private val _uiState = MutableStateFlow(CameraUiState())
    val uiState: StateFlow<CameraUiState> = _uiState.asStateFlow()

    fun toggleAutoScan() {
        val nextAuto = !_uiState.value.isAutoScan
        engine.reset()
        _uiState.update {
            it.copy(
                isAutoScan = nextAuto, isPaused = false, status = ScanStatus.SCANNING,
                statusMessage = if (nextAuto) "TỰ ĐỘNG: Đưa tem vào khung" else "THỦ CÔNG: Bấm nút để lưu"
            )
        }
    }

    fun togglePause() {
        val nextPaused = !_uiState.value.isPaused
        if (!nextPaused) engine.reset()
        _uiState.update {
            it.copy(
                isPaused = nextPaused,
                status = if (nextPaused) ScanStatus.PAUSED else ScanStatus.SCANNING,
                statusMessage = if (nextPaused) "Đã tạm dừng quét" else "Đang quét tự động..."
            )
        }
    }

    fun onOcrFrame(rawText: String, barcode: String, captureBitmap: (() -> Bitmap?)? = null) {
        val state = _uiState.value
        if (state.isPaused) return
        val parsed = LabelParser.parse(rawText, barcode)

        if (!state.isAutoScan) {
            if (parsed.hasValidContent()) {
                val code = parsed.materialCode.ifBlank { parsed.code.ifBlank { parsed.barcodeValue.ifBlank { "Raw OCR" } } }
                _uiState.update { it.copy(previewLabel = parsed, status = ScanStatus.RECOGNIZED, statusMessage = "Đã thấy: $code (Bấm Lưu)") }
            } else {
                _uiState.update { it.copy(previewLabel = null, status = ScanStatus.SCANNING, statusMessage = "THỦ CÔNG: Đưa tem vào khung") }
            }
            return
        }

        when (val decision = engine.processFrame(parsed, settings.value)) {
            is ScanDecision.Scanning -> if (state.status != ScanStatus.SAVING) _uiState.update { it.copy(status = ScanStatus.SCANNING, statusMessage = "Đang quét tự động...") }
            is ScanDecision.Stabilizing -> _uiState.update { it.copy(status = ScanStatus.RECOGNIZED, statusMessage = "Đã nhận diện (${decision.hits}/${decision.required})...") }
            is ScanDecision.DuplicateBlocked -> _uiState.update { it.copy(status = ScanStatus.DUPLICATE_HOLD, statusMessage = "Trùng toàn bộ chi tiết tem - Đưa tem mới vào") }
            is ScanDecision.ConfirmedNew -> saveCarton(decision.label, "Camera", captureBitmap = captureBitmap)
        }
    }

    fun manualCapture(captureBitmap: (() -> Bitmap?)? = null) {
        val label = _uiState.value.previewLabel
        if (label == null || !label.hasValidContent()) {
            _uiState.update { it.copy(status = ScanStatus.ERROR, statusMessage = "Chưa nhận diện được nội dung tem!") }
            return
        }
        saveCarton(label, "Thủ công", captureBitmap = captureBitmap)
    }

    fun onGalleryImageScanned(rawText: String, barcode: String, imageUri: Uri? = null) {
        val parsed = LabelParser.parse(rawText, barcode)
        if (!parsed.hasValidContent() && rawText.isBlank()) {
            _uiState.update { it.copy(status = ScanStatus.ERROR, statusMessage = "Ảnh không có chữ/mã hợp lệ") }
            return
        }
        saveCarton(parsed, "Thư viện", imageUri = imageUri)
    }

    private fun saveCarton(label: ParsedLabel, source: String, captureBitmap: (() -> Bitmap?)? = null, imageUri: Uri? = null) {
        viewModelScope.launch {
            _uiState.update { it.copy(status = ScanStatus.SAVING, statusMessage = "Đang lưu ($source)...") }
            val bmp = runCatching { captureBitmap?.invoke() }.getOrNull()
            cartonRepository.saveScannedCarton(zoneId, label)
                .onSuccess { saved ->
                    withContext(Dispatchers.IO) {
                        when {
                            imageUri != null -> LabelImageStore.saveFromUri(appContext, saved.recordId, imageUri)
                            bmp != null -> LabelImageStore.saveBitmap(appContext, saved.recordId, bmp)
                        }
                    }
                    val code = saved.materialCode.ifBlank { saved.code.ifBlank { saved.barcodeValue.ifBlank { "Raw OCR" } } }
                    _uiState.update {
                        it.copy(status = ScanStatus.SAVED, statusMessage = "Lưu xong ($source + ảnh): $code", sessionCount = it.sessionCount + 1, lastSavedCarton = saved)
                    }
                }
                .onFailure { err -> _uiState.update { it.copy(status = ScanStatus.ERROR, statusMessage = "Lỗi lưu: ${err.message}") } }
        }
    }

    fun undoLastCarton() {
        val last = _uiState.value.lastSavedCarton ?: return
        viewModelScope.launch {
            cartonRepository.deleteCarton(last.recordId, zoneId)
            _uiState.update { it.copy(lastSavedCarton = null, sessionCount = (it.sessionCount - 1).coerceAtLeast(0), statusMessage = "Đã xóa thùng vừa quét") }
        }
    }

    fun onAnalyzerError(t: Throwable) {
        _uiState.update { it.copy(status = ScanStatus.ERROR, statusMessage = "Lỗi OCR: ${t.localizedMessage}") }
    }
}
