package com.smartwarehouse.scanner.ui.inventory

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.smartwarehouse.scanner.database.CartonEntity
import com.smartwarehouse.scanner.database.CartonStatus
import com.smartwarehouse.scanner.inventory.CartonRepository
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

    init { viewModelScope.launch { _zoneName.value = repo.getZoneName(zoneId) } }

    val cartons: StateFlow<List<CartonEntity>> = combine(
        repo.observeCartonsByZone(zoneId), searchQuery, statusFilter, sortOption
    ) { list, q, filter, sort ->
        val clean = q.trim().lowercase()
        list.filter { c ->
            val okStatus = when (filter) {
                StatusFilter.ALL -> true
                StatusFilter.IN_STOCK -> c.status == CartonStatus.IN_STOCK
                StatusFilter.EXPORTED -> c.status == CartonStatus.EXPORTED
            }
            val okQuery = clean.isEmpty() || listOf(
                c.materialCode, c.code, c.productName, c.poNumber, c.lotNumber, c.date, c.supplier
            ).any { it.lowercase().contains(clean) }
            okStatus && okQuery
        }.let { filtered ->
            when (sort) {
                SortOption.NEWEST -> filtered.sortedByDescending { it.importedAt }
                SortOption.OLDEST -> filtered.sortedBy { it.importedAt }
                SortOption.MATERIAL_ASC -> filtered.sortedBy { it.materialCode.ifBlank { it.code } }
            }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun toggleSelect(id: String) {
        selectedIds.update { if (id in it) it - id else it + id }
    }
    fun clearSelection() { selectedIds.value = emptySet() }
    fun deleteSelected() {
        val ids = selectedIds.value.toList()
        viewModelScope.launch { repo.deleteMultiple(ids, zoneId); clearSelection() }
    }
    fun updateCarton(c: CartonEntity) { viewModelScope.launch { repo.updateCarton(c) } }
    fun exportCarton(id: String) { viewModelScope.launch { repo.markExported(id) } }
    fun restoreCarton(id: String) { viewModelScope.launch { repo.restoreToStock(id) } }
    fun deleteOne(id: String) { viewModelScope.launch { repo.deleteCarton(id, zoneId) } }
}
