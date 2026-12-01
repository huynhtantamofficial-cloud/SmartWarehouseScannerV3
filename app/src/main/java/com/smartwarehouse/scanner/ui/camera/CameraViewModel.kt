package com.smartwarehouse.scanner.ui.camera

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.smartwarehouse.scanner.database.CartonEntity
import com.smartwarehouse.scanner.inventory.CartonRepository
import com.smartwarehouse.scanner.inventory.LabelImageStore
import com.smartwarehouse.scanner.recognition.LabelParser
import com.smartwarehouse.scanner.recognition.ParsedLabel
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import javax.inject.Inject

enum class ScanStatus { READY, CAPTURING, SAVED, DUPLICATE_CONFLICT, ERROR }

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
    val statusMessage: String = "Canh tem vào khung, chạm lấy nét rồi bấm CHỤP",
    val stockBadgeText: String = "",
    val isBusy: Boolean = false,
    val sessionCount: Int = 0,
    val scanBeepTick: Int = 0,
    val scanSuccessTick: Int = 0,
    val scanDuplicateTick: Int = 0,
    val lastSavedCarton: CartonEntity? = null,
    val duplicateConflict: DuplicateConflictPrompt? = null
)

@HiltViewModel
class CameraViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    @ApplicationContext private val appContext: Context,
    private val cartonRepository: CartonRepository
) : ViewModel() {

    val zoneId: String = checkNotNull(savedStateHandle["zoneId"])
    private val _uiState = MutableStateFlow(CameraUiState())
    val uiState: StateFlow<CameraUiState> = _uiState.asStateFlow()

    private var pendingDuplicateBitmap: Bitmap? = null

    fun onPhotoCaptured(croppedBitmap: Bitmap) {
        if (_uiState.value.isBusy) {
            croppedBitmap.recycle()
            return
        }
        _uiState.update {
            it.copy(
                isBusy = true,
                status = ScanStatus.CAPTURING,
                statusMessage = "Đang đọc chữ sắc nét trên tem..."
            )
        }

        viewModelScope.launch(Dispatchers.Default) {
            val zh = TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())
            val en = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
            val bc = BarcodeScanning.getClient()
            try {
                val inputImage = InputImage.fromBitmap(croppedBitmap, 0)
                val zhText = runCatching { zh.process(inputImage).await().text }.getOrDefault("")
                val enText = runCatching { en.process(inputImage).await().text }.getOrDefault("")
                val barcode = runCatching {
                    bc.process(inputImage).await()
                        .mapNotNull { it.rawValue?.trim() }
                        .filter { it.isNotEmpty() }
                        .distinct()
                        .joinToString(" | ")
                }.getOrDefault("")

                val mergedLines = LinkedHashSet<String>()
                zhText.lines().map { it.trim() }.filter { it.isNotEmpty() }.forEach { mergedLines.add(it) }
                enText.lines().map { it.trim() }.filter { it.isNotEmpty() }.forEach { line ->
                    if (mergedLines.none { it.equals(line, ignoreCase = true) }) mergedLines.add(line)
                }

                val parsed = LabelParser.parse(mergedLines.joinToString("\n"), barcode)
                if (!parsed.hasValidContent()) {
                    croppedBitmap.recycle()
                    _uiState.update {
                        it.copy(
                            isBusy = false,
                            status = ScanStatus.ERROR,
                            statusMessage = "Chưa đọc được chữ/mã rõ ràng. Chạm lấy nét lại rồi chụp!",
                            scanDuplicateTick = it.scanDuplicateTick + 1
                        )
                    }
                    return@launch
                }

                _uiState.update {
                    it.copy(
                        statusMessage = "TÍT! Đang tra tồn kho & kiểm tra trùng...",
                        scanBeepTick = it.scanBeepTick + 1
                    )
                }

                val check = cartonRepository.inspectLabelInWarehouse(parsed)
                if (check.exactDuplicateCartons.isNotEmpty()) {
                    val firstDup = check.exactDuplicateCartons.first()
                    val dupZoneName = cartonRepository.getZoneName(firstDup.zoneId)
                    pendingDuplicateBitmap?.recycle()
                    pendingDuplicateBitmap = croppedBitmap
                    _uiState.update {
                        it.copy(
                            isBusy = false,
                            status = ScanStatus.DUPLICATE_CONFLICT,
                            statusMessage = "TRÙNG TEM! Đang có ${check.inStockCount} thùng trong kho",
                            stockBadgeText = "Tồn kho mã này: ${check.inStockCount} thùng (Đã xuất: ${check.exportedCount})",
                            scanDuplicateTick = it.scanDuplicateTick + 1,
                            duplicateConflict = DuplicateConflictPrompt(
                                incomingLabel = parsed,
                                existingCarton = firstDup,
                                existingZoneName = dupZoneName,
                                inStockCount = check.inStockCount,
                                exportedCount = check.exportedCount,
                                zonesSummary = check.zoneSummary
                            )
                        )
                    }
                } else {
                    saveCartonInternal(
                        label = parsed,
                        source = "Chụp nét",
                        directBitmap = croppedBitmap,
                        priorInStock = check.inStockCount,
                        priorExported = check.exportedCount
                    )
                }
            } catch (t: Throwable) {
                croppedBitmap.recycle()
                _uiState.update {
                    it.copy(
                        isBusy = false,
                        status = ScanStatus.ERROR,
                        statusMessage = "Lỗi xử lý ảnh: ${t.localizedMessage}"
                    )
                }
            } finally {
                runCatching { zh.close() }
                runCatching { en.close() }
                runCatching { bc.close() }
            }
        }
    }
    fun confirmAddDuplicateAnyway() {
        val conflict = _uiState.value.duplicateConflict ?: return
        val bmp = pendingDuplicateBitmap
        pendingDuplicateBitmap = null
        _uiState.update { it.copy(duplicateConflict = null, isBusy = true) }
        saveCartonInternal(
            label = conflict.incomingLabel,
            source = "Thêm trùng",
            directBitmap = bmp,
            priorInStock = conflict.inStockCount,
            priorExported = conflict.exportedCount
        )
    }

    fun skipDuplicateCarton() {
        pendingDuplicateBitmap?.recycle()
        pendingDuplicateBitmap = null
        _uiState.update {
            it.copy(
                duplicateConflict = null,
                isBusy = false,
                status = ScanStatus.READY,
                statusMessage = "Đã bỏ qua bản trùng. Mời chụp thùng tiếp theo..."
            )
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
            saveCartonInternal(parsed, "Thư viện", imageUri = imageUri, priorInStock = check.inStockCount, priorExported = check.exportedCount)
        }
    }

    private fun saveCartonInternal(
        label: ParsedLabel,
        source: String,
        directBitmap: Bitmap? = null,
        imageUri: Uri? = null,
        priorInStock: Int = 0,
        priorExported: Int = 0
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
                            status = ScanStatus.SAVED,
                            statusMessage = "OK! Đã lưu ($source): $code",
                            stockBadgeText = "Hệ thống hiện có: $newInStock thùng đang lưu" + if (priorExported > 0) " ($priorExported đã xuất)" else "",
                            sessionCount = it.sessionCount + 1,
                            scanSuccessTick = it.scanSuccessTick + 1,
                            lastSavedCarton = saved
                        )
                    }
                }
                .onFailure { err ->
                    directBitmap?.recycle()
                    _uiState.update {
                        it.copy(
                            isBusy = false,
                            status = ScanStatus.ERROR,
                            statusMessage = "Lỗi lưu: ${err.message}"
                        )
                    }
                }
        }
    }

    fun undoLastCarton() {
        val last = _uiState.value.lastSavedCarton ?: return
        viewModelScope.launch {
            cartonRepository.deleteCarton(last.recordId, zoneId)
            LabelImageStore.imageFile(appContext, last.recordId).delete()
            _uiState.update {
                it.copy(
                    lastSavedCarton = null,
                    sessionCount = (it.sessionCount - 1).coerceAtLeast(0),
                    status = ScanStatus.READY,
                    statusMessage = "Đã xóa thùng vừa chụp"
                )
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
