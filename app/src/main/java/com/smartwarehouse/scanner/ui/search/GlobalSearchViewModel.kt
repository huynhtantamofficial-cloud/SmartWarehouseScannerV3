package com.smartwarehouse.scanner.ui.search

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.smartwarehouse.scanner.database.CartonWithZone
import com.smartwarehouse.scanner.inventory.CartonRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class GlobalSearchViewModel @Inject constructor(
    private val repo: CartonRepository
) : ViewModel() {
    val query = MutableStateFlow("")

    @OptIn(ExperimentalCoroutinesApi::class)
    val results: StateFlow<List<CartonWithZone>> = query
        .flatMapLatest { repo.searchGlobal(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun exportCarton(id: String) { viewModelScope.launch { repo.markExported(id) } }
    fun restoreCarton(id: String) { viewModelScope.launch { repo.restoreToStock(id) } }
    fun deleteCarton(id: String, zoneId: String) { viewModelScope.launch { repo.deleteCarton(id, zoneId) } }
}
