package com.smartwarehouse.scanner.ui.camera

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.smartwarehouse.scanner.database.CartonEntity
import com.smartwarehouse.scanner.inventory.CartonRepository
import com.smartwarehouse.scanner.recognition.ContinuousScanEngine
import com.smartwarehouse.scanner.recognition.LabelParser
import com.smartwarehouse.scanner.recognition.ParsedLabel
import com.smartwarehouse.scanner.recognition.ScanDecision
import com.smartwarehouse.scanner.settings.ScanSettings
import com.smartwarehouse.scanner.settings.ScanSettingsRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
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
    private val cartonRepository: CartonRepository,
    settingsRepository: ScanSettingsRepository
) : ViewModel() {

    val zoneId: String = checkNotNull(savedStateHandle["zoneId"])
    private val engine = ContinuousScanEngine()

    private val settings: StateFlow<ScanSettings> = settingsRepository.settingsFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, ScanSettings())

    private val _uiState = MutableStateFlow(CameraUiState())
    val uiState: StateFlow<CameraUiState> = _uiState.asStateFlow()

    fun toggleAutoScan() {
        val nextAuto = !_uiState.value.isAutoScan
        engine.reset()
        _uiState.update {
            it.copy(
                isAutoScan = nextAuto,
                isPaused = false,
                status = ScanStatus.SCANNING,
                statusMessage = if (nextAuto) "Chế độ TỰ ĐỘNG: Đưa tem vào khung" else "Chế độ THỦ CÔNG: Bấm nút để lưu"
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

    fun onOcrFrame(rawText: String, barcode: String) {
        val state = _uiState.value
        if (state.isPaused) return
        val parsed = LabelParser.parse(rawText, barcode)

        if (!state.isAutoScan) {
            // Chế độ thủ công: chỉ đọc trước để người dùng bấm lưu
            if (parsed.hasValidContent()) {
                val code = parsed.materialCode.ifBlank { parsed.code.ifBlank { parsed.barcodeValue } }
                _uiState.update {
                    it.copy(
                        previewLabel = parsed,
                        status = ScanStatus.RECOGNIZED,
                        statusMessage = "Thủ công - Đã thấy: $code (Bấm Lưu)"
                    )
                }
            } else {
                _uiState.update { it.copy(previewLabel = null, status = ScanStatus.SCANNING, statusMessage = "Chế độ THỦ CÔNG: Đưa tem vào khung") }
            }
            return
        }

        // Chế độ tự động liên tục
        when (val decision = engine.processFrame(parsed, settings.value)) {
            is ScanDecision.Scanning -> {
                if (state.status != ScanStatus.SAVING) {
                    _uiState.update { it.copy(status = ScanStatus.SCANNING, statusMessage = "Đang quét tự động...") }
                }
            }
            is ScanDecision.Stabilizing -> {
                _uiState.update { it.copy(status = ScanStatus.RECOGNIZED, statusMessage = "Đã nhận diện (${decision.hits}/${decision.required})...") }
            }
            is ScanDecision.DuplicateBlocked -> {
                _uiState.update { it.copy(status = ScanStatus.DUPLICATE_HOLD, statusMessage = "Tem đã lưu - Đưa tem mới vào") }
            }
            is ScanDecision.ConfirmedNew -> saveCarton(decision.label, "Camera")
        }
    }

    fun manualCapture() {
        val label = _uiState.value.previewLabel
        if (label == null || !label.hasValidContent()) {
            _uiState.update { it.copy(status = ScanStatus.ERROR, statusMessage = "Chưa nhận diện được mã tem nào!") }
            return
        }
        saveCarton(label, "Thủ công")
    }

    fun onGalleryImageScanned(rawText: String, barcode: String) {
        val parsed = LabelParser.parse(rawText, barcode)
        if (!parsed.hasValidContent() && rawText.isBlank()) {
            _uiState.update { it.copy(status = ScanStatus.ERROR, statusMessage = "Ảnh thư viện không có chữ/mã hợp lệ") }
            return
        }
        saveCarton(parsed, "Thư viện")
    }

    private fun saveCarton(label: ParsedLabel, source: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(status = ScanStatus.SAVING, statusMessage = "Đang lưu ($source)...") }
            cartonRepository.saveScannedCarton(zoneId, label)
                .onSuccess { saved ->
                    val code = saved.materialCode.ifBlank { saved.code.ifBlank { saved.barcodeValue.ifBlank { "Raw OCR" } } }
                    _uiState.update {
                        it.copy(
                            status = ScanStatus.SAVED,
                            statusMessage = "Lưu thành công ($source):$code",
                            sessionCount = it.sessionCount + 1,
                            lastSavedCarton = saved
                        )
                    }
                }
                .onFailure { err ->
                    _uiState.update { it.copy(status = ScanStatus.ERROR, statusMessage = "Lỗi lưu: ${err.message}") }
                }
        }
    }

    fun undoLastCarton() {
        val last = _uiState.value.lastSavedCarton ?: return
        viewModelScope.launch {
            cartonRepository.deleteCarton(last.recordId, zoneId)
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
        _uiState.update { it.copy(status = ScanStatus.ERROR, statusMessage = "Lỗi OCR: ${t.localizedMessage}") }
    }
}
