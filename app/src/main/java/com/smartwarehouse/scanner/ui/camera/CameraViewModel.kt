package com.smartwarehouse.scanner.ui.camera

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.smartwarehouse.scanner.database.CartonEntity
import com.smartwarehouse.scanner.inventory.CartonDeduplicator
import com.smartwarehouse.scanner.inventory.CartonRepository
import com.smartwarehouse.scanner.inventory.LabelImageStore
import com.smartwarehouse.scanner.ocr.SmartLabelOrientator
import com.smartwarehouse.scanner.recognition.LabelParser
import com.smartwarehouse.scanner.recognition.ParsedLabel
import com.smartwarehouse.scanner.search.ActiveSearchSession
import com.smartwarehouse.scanner.search.SearchListRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

enum class ScanStatus { READY, CAPTURING, SAVED, TARGET_FOUND, DUPLICATE_CONFLICT, ERROR }

data class DuplicateConflictPrompt(
    val incomingLabel: ParsedLabel,
    val existingCarton: CartonEntity,
    val existingZoneName: String,
    val inStockCount: Int,
    val exportedCount: Int,
    val zonesSummary: String
)

data class CameraUiState(
    val status: ScanStatus = ScanStatus.READY,
    val statusMessage: String = "Canh tem vào khung (ngang/dọc đều được), bấm CHỤP",
    val stockBadgeText: String = "",
    val targetHitBanner: String = "",
    val currentZoneName: String = "",
    val isBusy: Boolean = false,
    val sessionCount: Int = 0,
    val scanBeepTick: Int = 0,
    val scanSuccessTick: Int = 0,
    val scanTargetHitTick: Int = 0,
    val scanDuplicateTick: Int = 0,
    val lastSavedCarton: CartonEntity? = null,
    val duplicateConflict: DuplicateConflictPrompt? = null
)

@HiltViewModel
class CameraViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    @ApplicationContext private val appContext: Context,
    private val cartonRepository: CartonRepository,
    private val searchListRepository: SearchListRepository
) : ViewModel() {

    val zoneId: String = checkNotNull(savedStateHandle["zoneId"])
    val searchSession: StateFlow<ActiveSearchSession> = searchListRepository.session

    private val _uiState = MutableStateFlow(CameraUiState())
    val uiState: StateFlow<CameraUiState> = _uiState.asStateFlow()
    private var pendingDuplicateBitmap: Bitmap? = null

    init {
        viewModelScope.launch {
            val name = cartonRepository.getZoneName(zoneId)
            _uiState.update { it.copy(currentZoneName = name) }
        }
    }
    fun onPhotoCaptured(croppedBitmap: Bitmap) {
        if (_uiState.value.isBusy) { croppedBitmap.recycle(); return }
        _uiState.update {
            it.copy(isBusy = true, targetHitBanner = "", status = ScanStatus.CAPTURING, statusMessage = "Đang tự xoay thẳng tem & đọc chữ...")
        }

        viewModelScope.launch(Dispatchers.Default) {
            try {
                val oriented = SmartLabelOrientator.recognizeMultiOrientation(croppedBitmap)
                val uprightBmp = oriented.uprightBitmap
                val parsed = LabelParser.parse(oriented.mergedText, oriented.barcode)

                if (!parsed.hasValidContent()) {
                    uprightBmp.recycle()
                    _uiState.update {
                        it.copy(isBusy = false, status = ScanStatus.ERROR, statusMessage = "Chưa đọc được chữ/mã rõ ràng. Chạm lấy nét lại rồi chụp!", scanDuplicateTick = it.scanDuplicateTick + 1)
                    }
                    return@launch
                }

                val currentSearch = searchListRepository.session.value
                val matchedTargets = if (currentSearch.isActive) {
                    currentSearch.items.filter { CartonDeduplicator.matchesTargetCode(it.code, parsed) }.map { it.code }.toSet()
                } else emptySet()

                val zoneName = _uiState.value.currentZoneName.ifBlank { cartonRepository.getZoneName(zoneId) }
                if (matchedTargets.isNotEmpty()) {
                    searchListRepository.markTargetsMatched(matchedTargets, zoneName)
                }

                val hitText = if (matchedTargets.isNotEmpty()) "TRÚNG HÀNG CẦN TÌM: ${matchedTargets.joinToString(", ")} (Đã có tại $zoneName)" else ""

                _uiState.update {
                    it.copy(
                        statusMessage = "TÍT! Đang tra tồn kho & lưu vào $zoneName...",
                        targetHitBanner = hitText,
                        scanBeepTick = it.scanBeepTick + 1,
                        scanTargetHitTick = if (matchedTargets.isNotEmpty()) it.scanTargetHitTick + 1 else it.scanTargetHitTick
                    )
                }

                val check = cartonRepository.inspectLabelInWarehouse(parsed)
                if (check.exactDuplicateCartons.isNotEmpty()) {
                    val firstDup = check.exactDuplicateCartons.first()
                    val dupZoneName = cartonRepository.getZoneName(firstDup.zoneId)
                    pendingDuplicateBitmap?.recycle()
                    pendingDuplicateBitmap = uprightBmp
                    _uiState.update {
                        it.copy(
                            isBusy = false,
                            status = if (matchedTargets.isNotEmpty()) ScanStatus.TARGET_FOUND else ScanStatus.DUPLICATE_CONFLICT,
                            statusMessage = if (matchedTargets.isNotEmpty()) "ĐÃ CÓ TRONG LIST! (Thùng này đã từng lưu kho trước đó)" else "TRÙNG TEM! Đang có ${check.inStockCount} thùng trong kho",
                            stockBadgeText = "Tồn kho mã này: ${check.inStockCount} thùng (Đã xuất: ${check.exportedCount})",
                            scanDuplicateTick = if (matchedTargets.isEmpty()) it.scanDuplicateTick + 1 else it.scanDuplicateTick,
                            duplicateConflict = DuplicateConflictPrompt(parsed, firstDup, dupZoneName, check.inStockCount, check.exportedCount, check.zoneSummary)
                        )
                    }
                } else {
                    val rotNote = if (oriented.appliedRotation != 0) "Xoay ${oriented.appliedRotation}°" else "Chụp nét"
                    saveCartonInternal(parsed, rotNote, uprightBmp, null, check.inStockCount, check.exportedCount, matchedTargets.isNotEmpty())
                }
            } catch (t: Throwable) {
                _uiState.update { it.copy(isBusy = false, status = ScanStatus.ERROR, statusMessage = "Lỗi xử lý ảnh: ${t.localizedMessage}") }
            }
        }
    }
    fun confirmAddDuplicateAnyway() {
        val conflict = _uiState.value.duplicateConflict ?: return
        val bmp = pendingDuplicateBitmap
        pendingDuplicateBitmap = null
        _uiState.update { it.copy(duplicateConflict = null, isBusy = true) }
        saveCartonInternal(conflict.incomingLabel, "Thêm trùng", bmp, null, conflict.inStockCount, conflict.exportedCount, false)
    }

    fun skipDuplicateCarton() {
        pendingDuplicateBitmap?.recycle()
        pendingDuplicateBitmap = null
        _uiState.update {
            it.copy(duplicateConflict = null, isBusy = false, status = ScanStatus.READY, statusMessage = "Đã bỏ qua bản trùng. Mời chụp thùng tiếp theo...")
        }
    }

    fun onGalleryImageScanned(rawText: String, barcode: String, imageUri: Uri? = null) {
        val parsed = LabelParser.parse(rawText, barcode)
        if (!parsed.hasValidContent() && rawText.isBlank()) {
            _uiState.update { it.copy(status = ScanStatus.ERROR, statusMessage = "Ảnh không có chữ/mã hợp lệ") }
            return
        }
        viewModelScope.launch {
            val check = cartonRepository.inspectLabelInWarehouse(parsed)
            saveCartonInternal(parsed, "Thư viện", null, imageUri, check.inStockCount, check.exportedCount, false)
        }
    }

    private fun saveCartonInternal(
        label: ParsedLabel, source: String, directBitmap: Bitmap? = null,
        imageUri: Uri? = null, priorInStock: Int = 0, priorExported: Int = 0, isTargetHit: Boolean = false
    ) {
        viewModelScope.launch {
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
                    val newInStock = priorInStock + 1
                    val code = saved.materialCode.ifBlank { saved.code.ifBlank { saved.barcodeValue.ifBlank { "Đã lưu tem" } } }
                    _uiState.update {
                        it.copy(
                            isBusy = false,
                            status = if (isTargetHit) ScanStatus.TARGET_FOUND else ScanStatus.SAVED,
                            statusMessage = if (isTargetHit) "ĐÃ CÓ! Trúng list & đã lưu: $code" else "OK! Đã lưu ($source): $code",
                            stockBadgeText = "Hệ thống hiện có: $newInStock thùng đang lưu" + if (priorExported > 0) " ($priorExported đã xuất)" else "",
                            sessionCount = it.sessionCount + 1,
                            scanSuccessTick = it.scanSuccessTick + 1,
                            lastSavedCarton = saved
                        )
                    }
                }
                .onFailure { err ->
                    directBitmap?.recycle()
                    _uiState.update { it.copy(isBusy = false, status = ScanStatus.ERROR, statusMessage = "Lỗi lưu: ${err.message}") }
                }
        }
    }

    fun undoLastCarton() {
        val last = _uiState.value.lastSavedCarton ?: return
        viewModelScope.launch {
            cartonRepository.deleteCarton(last.recordId, zoneId)
            LabelImageStore.imageFile(appContext, last.recordId).delete()
            _uiState.update {
                it.copy(lastSavedCarton = null, sessionCount = (it.sessionCount - 1).coerceAtLeast(0), status = ScanStatus.READY, statusMessage = "Đã xóa thùng vừa chụp")
            }
        }
    }

    fun onCaptureError(msg: String) {
        _uiState.update { it.copy(isBusy = false, status = ScanStatus.ERROR, statusMessage = msg) }
    }

    override fun onCleared() {
        pendingDuplicateBitmap?.recycle()
        super.onCleared()
    }
}
