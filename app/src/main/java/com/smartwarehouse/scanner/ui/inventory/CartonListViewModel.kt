package com.smartwarehouse.scanner.ui.inventory

import android.content.Context
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.smartwarehouse.scanner.database.CartonEntity
import com.smartwarehouse.scanner.database.CartonStatus
import com.smartwarehouse.scanner.inventory.CartonRepository
import com.smartwarehouse.scanner.inventory.LabelImageStore
import com.smartwarehouse.scanner.recognition.ParsedLabel
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

enum class StatusFilter { ALL, IN_STOCK, EXPORTED }
enum class SortOption { NEWEST, OLDEST, MATERIAL_ASC }

data class DuplicateSummary(
    val duplicateCount: Int,
    val groupCount: Int,
    val idsToDelete: List<String>,
    val mergedWinners: List<CartonEntity>
)

@HiltViewModel
class CartonListViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    @ApplicationContext private val appContext: Context,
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
        viewModelScope.launch { _zoneName.value = repo.getZoneName(zoneId) }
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
            SortOption.MATERIAL_ASC -> filtered.sortedBy { it.materialCode.ifBlank { it.code }.lowercase() }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun analyzeDuplicates(): DuplicateSummary {
        val list = cartons.value
        if (list.size < 2) return DuplicateSummary(0, 0, emptyList(), emptyList())

        val visited = BooleanArray(list.size)
        val idsToDelete = mutableListOf<String>()
        val mergedWinners = mutableListOf<CartonEntity>()
        var groupCount = 0

        for (i in list.indices) {
            if (visited[i]) continue
            val group = mutableListOf(list[i])
            visited[i] = true

            for (j in i + 1 until list.size) {
                if (visited[j]) continue
                if (isSameLabel(list[i], list[j])) {
                    visited[j] = true
                    group.add(list[j])
                }
            }

            if (group.size >= 2) {
                groupCount++
                val best = group.maxByOrNull { scoreCartonQuality(it) }!!
                mergedWinners.add(mergeGroupIntoBest(best, group))
                group.filter { it.recordId != best.recordId }.forEach { idsToDelete.add(it.recordId) }
            }
        }
        return DuplicateSummary(idsToDelete.size, groupCount, idsToDelete, mergedWinners)
    }

    fun executeDeduplicate(summary: DuplicateSummary, onDone: (String) -> Unit) {
        if (summary.duplicateCount == 0) return
        viewModelScope.launch {
            summary.mergedWinners.forEach { repo.updateCarton(it) }
            repo.deleteMultiple(summary.idsToDelete, zoneId)
            withContext(Dispatchers.IO) {
                summary.idsToDelete.forEach { LabelImageStore.imageFile(appContext, it).delete() }
            }
            onDone("Đã dọn sạch ${summary.duplicateCount} bản trùng, giữ lại ${summary.groupCount} bản nét & đủ chữ nhất.")
        }
    }

    private fun codeKey(c: CartonEntity): String =
        (c.materialCode.ifBlank { c.code }).uppercase().replace(Regex("[^A-Z0-9]"), "")

    private fun tokensOf(c: CartonEntity): Set<String> =
        "${c.materialCode} ${c.code} ${c.productName} ${c.specification} ${c.quantity} ${c.poNumber} ${c.lotNumber} ${c.barcodeValue} ${c.rawOcrText}"
            .uppercase().split(Regex("[^A-Z0-9]+")).filter { it.length >= 2 }.toSet()

    private fun isSameLabel(a: CartonEntity, b: CartonEntity): Boolean {
        val keyA = codeKey(a)
        val keyB = codeKey(b)
        val tokA = tokensOf(a)
        val tokB = tokensOf(b)
        val jaccard = if (tokA.isEmpty() || tokB.isEmpty()) 0.0 else {
            val inter = tokA.intersect(tokB).size.toDouble()
            val union = tokA.union(tokB).size.toDouble()
            if (union == 0.0) 0.0 else inter / union
        }
        return if (keyA.length >= 4 && keyA == keyB) jaccard >= 0.45 else jaccard >= 0.65
    }

    private fun scoreCartonQuality(c: CartonEntity): Long {
        val imgFile = LabelImageStore.imageFile(appContext, c.recordId)
        val imgScore = if (imgFile.exists()) 1000L + (imgFile.length() / 100L) else 0L
        val fieldsCount = listOf(
            c.materialCode, c.code, c.productName, c.specification,
            c.quantity, c.poNumber, c.lotNumber, c.date, c.supplier, c.barcodeValue
        ).count { it.isNotBlank() }
        return imgScore + (fieldsCount * 60L) + c.rawOcrText.length
    }

    private fun mergeGroupIntoBest(best: CartonEntity, group: List<CartonEntity>): CartonEntity {
        fun pick(selector: (CartonEntity) -> String): String =
            selector(best).ifBlank {
                group.map(selector).filter { it.isNotBlank() }.maxByOrNull { it.length }.orEmpty()
            }

        val mergedLines = LinkedHashSet<String>()
        best.rawOcrText.lines().map { it.trim() }.filter { it.isNotEmpty() }.forEach { mergedLines.add(it) }
        group.sortedByDescending { it.rawOcrText.length }.forEach { item ->
            item.rawOcrText.lines().map { it.trim() }.filter { it.isNotEmpty() }.forEach { line ->
                if (mergedLines.none { it.equals(line, ignoreCase = true) }) mergedLines.add(line)
            }
        }

        val mat = pick { it.materialCode }
        val cd = pick { it.code }
        return best.copy(
            materialCode = mat.ifBlank { cd },
            code = cd.ifBlank { mat },
            productName = pick { it.productName },
            specification = pick { it.specification },
            quantity = pick { it.quantity },
            poNumber = pick { it.poNumber },
            lotNumber = pick { it.lotNumber },
            date = pick { it.date },
            supplier = pick { it.supplier },
            barcodeValue = pick { it.barcodeValue },
            rawOcrText = mergedLines.joinToString("\n")
        )
    }

    fun addManualCarton(
        code: String, productName: String, specification: String, quantity: String,
        poNumber: String, lotNumber: String, date: String, supplier: String,
        onResult: (Boolean, String) -> Unit
    ) {
        val cleanCode = code.trim()
        val label = ParsedLabel(
            materialCode = cleanCode, code = cleanCode, productName = productName.trim(),
            specification = specification.trim(), quantity = quantity.trim(), poNumber = poNumber.trim(),
            lotNumber = lotNumber.trim(), date = date.trim(), supplier = supplier.trim(),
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

    fun toggleSelect(id: String) { selectedIds.update { if (id in it) it - id else it + id } }
    fun clearSelection() { selectedIds.value = emptySet() }

    fun deleteSelected() {
        val ids = selectedIds.value.toList()
        if (ids.isEmpty()) return
        viewModelScope.launch {
            repo.deleteMultiple(ids, zoneId)
            withContext(Dispatchers.IO) { ids.forEach { LabelImageStore.imageFile(appContext, it).delete() } }
            selectedIds.value = emptySet()
        }
    }

    fun updateCarton(c: CartonEntity) { viewModelScope.launch { repo.updateCarton(c) } }
    fun exportCarton(id: String) { viewModelScope.launch { repo.markExported(id) } }
    fun restoreCarton(id: String) { viewModelScope.launch { repo.restoreToStock(id) } }
    fun deleteOne(id: String) {
        viewModelScope.launch {
            repo.deleteCarton(id, zoneId)
            withContext(Dispatchers.IO) { LabelImageStore.imageFile(appContext, id).delete() }
        }
    }
}
