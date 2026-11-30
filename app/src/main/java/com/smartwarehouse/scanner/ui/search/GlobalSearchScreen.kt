package com.smartwarehouse.scanner.ui.search

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.smartwarehouse.scanner.database.CartonEntity
import com.smartwarehouse.scanner.database.CartonStatus
import com.smartwarehouse.scanner.inventory.LabelImageStore
import com.smartwarehouse.scanner.ui.inventory.ZoomableImageViewerDialog
import java.text.SimpleDateFormat
import java.util.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GlobalSearchScreen(
    onBack: () -> Unit,
    viewModel: GlobalSearchViewModel = hiltViewModel()
) {
    val context = LocalContext.current
    val query by viewModel.query.collectAsStateWithLifecycle()
    val results by viewModel.results.collectAsStateWithLifecycle()
    val fmt = remember { SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault()) }
    var zoomingCarton by remember { mutableStateOf<CartonEntity?>(null) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Tìm toàn kho (${results.size})") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Quay lại") } }
            )
        }
    ) { p ->
        Column(Modifier.fillMaxSize().padding(p)) {
            OutlinedTextField(
                value = query,
                onValueChange = { viewModel.query.value = it },
                placeholder = { Text("Tìm bất kỳ chữ/số trên tem, vị trí...") },
                leadingIcon = { Icon(Icons.Default.Search, null) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)
            )

            if (query.isNotBlank() && results.isNotEmpty()) {
                val zones = results.map { it.zoneName }.distinct().joinToString(", ")
                Text(
                    "Tìm thấy ${results.size} thùng tại: $zones",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp)
                )
            }

            LazyColumn(contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(results, key = { it.carton.recordId }) { item ->
                    val c = item.carton
                    val hasImage = remember(c.recordId) { LabelImageStore.imageFile(context, c.recordId).exists() }

                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                                Text(
                                    c.materialCode.ifBlank { c.code.ifBlank { c.barcodeValue.ifBlank { "Không rõ mã" } } },
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.weight(1f)
                                )
                                Badge { Text("Vị trí: ${item.zoneName}") }
                            }
                            if (c.productName.isNotBlank()) Text("SP: ${c.productName}", style = MaterialTheme.typography.bodySmall)
                            if (c.specification.isNotBlank()) Text("Spec: ${c.specification}", style = MaterialTheme.typography.bodySmall)
                            Text("SL: ${c.quantity.ifBlank { "-" }} | PO: ${c.poNumber.ifBlank { "-" }} | Lot: ${c.lotNumber.ifBlank { "-" }}", style = MaterialTheme.typography.bodySmall)
                            if (c.date.isNotBlank()) Text("Ngày: ${c.date}", style = MaterialTheme.typography.bodySmall)
                            if (c.supplier.isNotBlank()) Text("NCC: ${c.supplier}", style = MaterialTheme.typography.bodySmall)
                            if (c.barcodeValue.isNotBlank()) Text("Barcode: ${c.barcodeValue}", style = MaterialTheme.typography.bodySmall)
                            Text("Nhập: ${fmt.format(Date(c.importedAt))} | Trạng thái: ${c.status}", style = MaterialTheme.typography.labelSmall)

                            if (c.rawOcrText.isNotBlank()) {
                                HorizontalDivider(Modifier.padding(vertical = 4.dp))
                                Text("Toàn bộ nội dung tem:", fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.labelMedium)
                                Text(c.rawOcrText, style = MaterialTheme.typography.bodySmall)
                            }

                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (hasImage) {
                                    OutlinedButton(onClick = { zoomingCarton = c }) {
                                        Icon(Icons.Default.Image, null, Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("Ảnh tem")
                                    }
                                }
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

    zoomingCarton?.let { zc ->
        ZoomableImageViewerDialog(carton = zc, onDismiss = { zoomingCarton = null })
    }
}
