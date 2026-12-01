package com.smartwarehouse.scanner.ui.warehouse

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.smartwarehouse.scanner.database.CartonWithZone
import com.smartwarehouse.scanner.database.ZoneWithStats
import com.smartwarehouse.scanner.inventory.CartonRepository
import com.smartwarehouse.scanner.warehouse.WarehouseRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class ZoneViewModel @Inject constructor(
    private val repository: WarehouseRepository,
    private val cartonRepository: CartonRepository
) : ViewModel() {
    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    @OptIn(ExperimentalCoroutinesApi::class)
    val zones: StateFlow<List<ZoneWithStats>> = _searchQuery
        .flatMapLatest { repository.observeZones(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    @OptIn(ExperimentalCoroutinesApi::class)
    val matchedCartons: StateFlow<List<CartonWithZone>> = _searchQuery
        .flatMapLatest { q ->
            if (q.trim().isEmpty()) flowOf(emptyList())
            else cartonRepository.searchGlobal(q.trim())
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun onSearchQueryChange(query: String) { _searchQuery.value = query }
    fun createZone(name: String, description: String) { viewModelScope.launch { repository.createZone(name, description) } }
    fun updateZone(zoneId: String, name: String, description: String) { viewModelScope.launch { repository.updateZone(zoneId, name, description) } }
    fun deleteZone(zoneId: String) { viewModelScope.launch { repository.deleteZone(zoneId) } }
    fun exportCarton(id: String) { viewModelScope.launch { cartonRepository.markExported(id) } }
    fun restoreCarton(id: String) { viewModelScope.launch { cartonRepository.restoreToStock(id) } }
}
