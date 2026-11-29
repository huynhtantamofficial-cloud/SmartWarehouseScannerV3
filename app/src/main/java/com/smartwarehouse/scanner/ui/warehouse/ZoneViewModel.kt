package com.smartwarehouse.scanner.ui.warehouse

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.smartwarehouse.scanner.database.ZoneWithStats
import com.smartwarehouse.scanner.warehouse.WarehouseRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class ZoneViewModel @Inject constructor(
    private val repository: WarehouseRepository
) : ViewModel() {
    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    @OptIn(ExperimentalCoroutinesApi::class)
    val zones: StateFlow<List<ZoneWithStats>> = _searchQuery
        .flatMapLatest { repository.observeZones(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun onSearchQueryChange(query: String) { _searchQuery.value = query }
    fun createZone(name: String, description: String) { viewModelScope.launch { repository.createZone(name, description) } }
    fun updateZone(zoneId: String, name: String, description: String) { viewModelScope.launch { repository.updateZone(zoneId, name, description) } }
    fun deleteZone(zoneId: String) { viewModelScope.launch { repository.deleteZone(zoneId) } }
}
