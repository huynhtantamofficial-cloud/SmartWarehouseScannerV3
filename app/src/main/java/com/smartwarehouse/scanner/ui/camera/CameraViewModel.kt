package com.smartwarehouse.scanner.ui.camera

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.smartwarehouse.scanner.inventory.CartonRepository
import com.smartwarehouse.scanner.inventory.LabelImageStore
import com.smartwarehouse.scanner.ocr.BackgroundOcrQueue
import com.smartwarehouse.scanner.ocr.BackgroundOcrStatus
import com.smartwarehouse.scanner.recognition.LabelParser
import com.smartwarehouse.scanner.search.ActiveSearchSession
import com.smartwarehouse.scanner.search.SearchListRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

data class CameraUiState(
    val statusMessage: String = "Chạm lấy nét & bấm CHỤP liên tục (tự đọc ngầm)",
    val currentZoneName: String = "",
    val sessionCount: Int = 0,
    val scanBeepTick: Int = 0,
    val scanSuccessTick: Int = 0
)

@HiltViewModel
class CameraViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    @ApplicationContext private val appContext: Context,
    private val cartonRepository: CartonRepository,
    private val searchListRepository: SearchListRepository,
    private val backgroundOcrQueue: BackgroundOcrQueue
) : ViewModel() {

    val zoneId: String = checkNotNull(savedStateHandle["zoneId"])
    val searchSession: StateFlow<ActiveSearchSession> = searchListRepository.session
    val bgStatus: StateFlow<BackgroundOcrStatus> = backgroundOcrQueue.status

    private val _uiState = MutableStateFlow(CameraUiState())
    val uiState: StateFlow<CameraUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            val name = cartonRepository.getZoneName(zoneId)
            _uiState.update { it.copy(currentZoneName = name) }
        }
    }

    fun onPhotoCapturedRapid(croppedBitmap: Bitmap) {
        val nextNum = _uiState.value.sessionCount + 1
        _uiState.update {
            it.copy(
                sessionCount = nextNum,
                statusMessage = "Đã chụp tấm #$nextNum — Sẵn sàng chụp tiếp!",
                scanBeepTick = it.scanBeepTick + 1,
                scanSuccessTick = it.scanSuccessTick + 1
            )
        }
        viewModelScope.launch(Dispatchers.IO) {
            backgroundOcrQueue.enqueueBitmap(croppedBitmap, zoneId)
        }
    }

    fun toggleSearchTarget(code: String) = searchListRepository.toggleItemChecked(code)
    fun updateSearchNote(code: String, note: String) = searchListRepository.updateItemNote(code, note)

    fun onGalleryImageScanned(rawText: String, barcode: String, imageUri: Uri? = null) {
        val parsed = LabelParser.parse(rawText, barcode)
        viewModelScope.launch {
            cartonRepository.saveScannedCarton(zoneId, parsed).onSuccess { saved ->
                if (imageUri != null) withContext(Dispatchers.IO) { LabelImageStore.saveFromUri(appContext, saved.recordId, imageUri) }
                _uiState.update { it.copy(sessionCount = it.sessionCount + 1, statusMessage = "Đã lưu ảnh từ thư viện", scanSuccessTick = it.scanSuccessTick + 1) }
            }
        }
    }

    fun onCaptureError(msg: String) {
        _uiState.update { it.copy(statusMessage = msg) }
    }
}
