package com.smartwarehouse.scanner.ui.camera

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.smartwarehouse.scanner.database.CartonEntity
import com.smartwarehouse.scanner.inventory.CartonRepository
import com.smartwarehouse.scanner.recognition.ContinuousScanEngine
import com.smartwarehouse.scanner.recognition.LabelParser
import com.smartwarehouse.scanner.recognition.ScanDecision
import com.smartwarehouse.scanner.settings.ScanSettings
import com.smartwarehouse.scanner.settings.ScanSettingsRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

enum class ScanStatus { SCANNING, RECOGNIZED, SAVING, SAVED, DUPLICATE_HOLD, PAUSED, ERROR }

data class CameraUiState(
    val status: ScanStatus = ScanStatus.SCANNING,
    val statusMessage: String = "Đang quét... Đưa tem vào khung hình",
    val isPaused: Boolean = false,
    val sessionCount: Int = 0,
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

    fun togglePause() {
        val nextPaused = !_uiState.value.isPaused
        if (!nextPaused) engine.reset()
        _uiState.update {
            it.copy(
                isPaused = nextPaused,
                status = if (nextPaused) ScanStatus.PAUSED else ScanStatus.SCANNING,
                statusMessage = if (nextPaused) "Đã tạm dừng quét" else "Đang quét... Đưa tem vào khung hình"
            )
        }
    }

    fun onOcrFrame(rawText: String, barcode: String) {
        if (_uiState.value.isPaused) return
        val parsed = LabelParser.parse(rawText, barcode)
        when (val decision = engine.processFrame(parsed, settings.value)) {
            is ScanDecision.Scanning -> {
                if (_uiState.value.status != ScanStatus.SAVING) {
                    _uiState.update { it.copy(status = ScanStatus.SCANNING, statusMessage = "Đang quét...") }
                }
            }
            is ScanDecision.Stabilizing -> {
                _uiState.update { it.copy(status = ScanStatus.RECOGNIZED, statusMessage = "Đã nhận diện (${decision.hits}/${decision.required})...") }
            }
            is ScanDecision.DuplicateBlocked -> {
                _uiState.update { it.copy(status = ScanStatus.DUPLICATE_HOLD, statusMessage = "Tem đã lưu - Đưa tem mới vào") }
            }
            is ScanDecision.ConfirmedNew -> {
                saveCarton(decision.label)
            }
        }
    }

    private fun saveCarton(label: com.smartwarehouse.scanner.recognition.ParsedLabel) {
        viewModelScope.launch {
            _uiState.update { it.copy(status = ScanStatus.SAVING, statusMessage = "Đang lưu vào kho...") }
            cartonRepository.saveScannedCarton(zoneId, label)
                .onSuccess { saved ->
                    _uiState.update {
                        it.copy(
                            status = ScanStatus.SAVED,
                            statusMessage = "Lưu thành công: ${saved.materialCode.ifBlank { saved.code.ifBlank { saved.barcodeValue } }}",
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
        _uiState.update { it.copy(status = ScanStatus.ERROR, statusMessage = "Lỗi nhận diện: ${t.localizedMessage}") }
    }
}
