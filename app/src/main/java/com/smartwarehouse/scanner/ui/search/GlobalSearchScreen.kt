package com.smartwarehouse.scanner.ui.search

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.smartwarehouse.scanner.database.CartonStatus
import java.text.SimpleDateFormat
import java.util.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GlobalSearchScreen(
    onBack: () -> Unit,
    viewModel: GlobalSearchViewModel = hiltViewModel()
) {
    val query by viewModel.query.collectAsStateWithLifecycle()
    val results by viewModel.results.collectAsStateWithLifecycle()
    val fmt = remember { SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault()) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Tìm kiếm & Xuất kho") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Quay lại") } }
            )
        }
    ) { p ->
        Column(Modifier.fillMaxSize().padding(p)) {
            OutlinedTextField(
                value = query, onValueChange = { viewModel.query.value = it },
                placeholder = { Text("Nhập Material Code, Code, Tên SP, PO, Lot...") },
                leadingIcon = { Icon(Icons.Default.Search, null) }, singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(12.dp)
            )
            LazyColumn(contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(results, key = { it.carton.recordId }) { item ->
                    val c = item.carton
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                                Text(c.materialCode.ifBlank { c.code.ifBlank { c.barcodeValue.ifBlank { "Không rõ mã" } } }, fontWeight = FontWeight.Bold)
                                Badge { Text(item.zoneName) }
                            }
                            if (c.productName.isNotBlank()) Text("SP: ${c.productName}", style = MaterialTheme.typography.bodySmall)
                            Text("SL: ${c.quantity.ifBlank { "-" }} | PO: ${c.poNumber.ifBlank { "-" }} | Lot: ${c.lotNumber.ifBlank { "-" }}", style = MaterialTheme.typography.bodySmall)
                            Text("Nhập: ${fmt.format(Date(c.importedAt))} | Trạng thái: ${c.status}", style = MaterialTheme.typography.labelSmall)
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (c.status == CartonStatus.IN_STOCK) {
                                    Button(onClick = { viewModel.exportCarton(c.recordId) }, Modifier.weight(1f)) { Text("ĐÃ XUẤT") }
                                } else {
                                    OutlinedButton(onClick = { viewModel.restoreCarton(c.recordId) }, Modifier.weight(1f)) { Text("KHÔI PHỤC") }
                                }
                                TextButton(onClick = { viewModel.deleteCarton(c.recordId, c.zoneId) }) {
                                    Text("XÓA", color = MaterialTheme.colorScheme.error)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
