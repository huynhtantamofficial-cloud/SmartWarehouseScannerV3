package com.smartwarehouse.scanner.ui.inventory

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.smartwarehouse.scanner.database.CartonEntity
import com.smartwarehouse.scanner.database.CartonStatus
import com.smartwarehouse.scanner.inventory.CartonRepository
import com.smartwarehouse.scanner.recognition.ParsedLabel
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import javax.inject.Inject

enum class StatusFilter { ALL, IN_STOCK, EXPORTED }
enum class SortOption { NEWEST, OLDEST, MATERIAL_ASC }

@HiltViewModel
class CartonListViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val repo: CartonRepository
) : ViewModel() {

    val zoneId: String = checkNotNull(savedStateHandle["zoneId"])

    private val _zoneName = MutableStateFlow("Danh sách thùng")
    val zoneName: StateFlow<String> = _zoneName.asStateFlow()

    val searchQuery = MutableStateFlow("")
    val statusFilter = MutableStateFlow(StatusFilter.ALL)
    val sortOption = MutableStateFlow(SortOption.NEWEST)
    val selectedIds = MutableStateFlow<Set<String>>(emptySet())

    init {
        viewModelScope.launch {
            _zoneName.value = repo.getZoneName(zoneId)
        }
    }

    val cartons: StateFlow<List<CartonEntity>> = combine(
        repo.observeCartonsByZone(zoneId),
        searchQuery,
        statusFilter,
        sortOption
    ) { list, q, filter, sort ->
        val clean = q.trim().lowercase()
        val filtered = list.filter { c ->
            val okStatus = when (filter) {
                StatusFilter.ALL -> true
                StatusFilter.IN_STOCK -> c.status == CartonStatus.IN_STOCK
                StatusFilter.EXPORTED -> c.status == CartonStatus.EXPORTED
            }
            val okQuery = clean.isEmpty() || listOf(
                c.materialCode, c.code, c.productName, c.specification,
                c.quantity, c.poNumber, c.lotNumber, c.date, c.supplier, c.barcodeValue, c.rawOcrText
            ).any { it.lowercase().contains(clean) }
            okStatus && okQuery
        }
        when (sort) {
            SortOption.NEWEST -> filtered.sortedByDescending { it.importedAt }
            SortOption.OLDEST -> filtered.sortedBy { it.importedAt }
            SortOption.MATERIAL_ASC -> filtered.sortedBy {
                it.materialCode.ifBlank { it.code }.lowercase()
            }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun addManualCarton(
        code: String,
        productName: String,
        specification: String,
        quantity: String,
        poNumber: String,
        lotNumber: String,
        date: String,
        supplier: String,
        onResult: (Boolean, String) -> Unit
    ) {
        val cleanCode = code.trim()
        val label = ParsedLabel(
            materialCode = cleanCode,
            code = cleanCode,
            productName = productName.trim(),
            specification = specification.trim(),
            quantity = quantity.trim(),
            poNumber = poNumber.trim(),
            lotNumber = lotNumber.trim(),
            date = date.trim(),
            supplier = supplier.trim(),
            rawOcrText = buildString {
                if (cleanCode.isNotBlank()) appendLine("Code: $cleanCode")
                if (productName.isNotBlank()) appendLine("Name: ${productName.trim()}")
                if (specification.isNotBlank()) appendLine("Spec: ${specification.trim()}")
                if (quantity.isNotBlank()) appendLine("QTY: ${quantity.trim()}")
                if (poNumber.isNotBlank()) appendLine("PO: ${poNumber.trim()}")
                if (lotNumber.isNotBlank()) appendLine("Lot: ${lotNumber.trim()}")
                if (date.isNotBlank()) appendLine("Date: ${date.trim()}")
                if (supplier.isNotBlank()) appendLine("Supplier: ${supplier.trim()}")
            }.trim()
        )
        if (!label.hasValidContent()) {
            onResult(false, "Vui lòng nhập ít nhất mã Code hoặc thông tin thùng")
            return
        }
        viewModelScope.launch {
            repo.saveScannedCarton(zoneId, label)
                .onSuccess { onResult(true, "Đã thêm thùng thủ công vào kho") }
                .onFailure { onResult(false, it.message ?: "Lỗi lưu thùng") }
        }
    }

    fun toggleSelect(id: String) {
        selectedIds.update { if (id in it) it - id else it + id }
    }

    fun clearSelection() { selectedIds.value = emptySet() }

    fun deleteSelected() {
        val ids = selectedIds.value.toList()
        if (ids.isEmpty()) return
        viewModelScope.launch {
            repo.deleteMultiple(ids, zoneId)
            selectedIds.value = emptySet()
        }
    }

    fun updateCarton(c: CartonEntity) { viewModelScope.launch { repo.updateCarton(c) } }
    fun exportCarton(id: String) { viewModelScope.launch { repo.markExported(id) } }
    fun restoreCarton(id: String) { viewModelScope.launch { repo.restoreToStock(id) } }
    fun deleteOne(id: String) { viewModelScope.launch { repo.deleteCarton(id, zoneId) } }
}
