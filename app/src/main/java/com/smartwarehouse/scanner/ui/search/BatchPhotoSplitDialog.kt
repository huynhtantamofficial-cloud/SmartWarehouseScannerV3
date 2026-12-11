package com.smartwarehouse.scanner.ui.search

import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.*

@Composable
fun BatchPhotoSplitDialog(
    photoUris: List<Uri>,
    defaultSourceTag: String,
    defaultMev: String,
    onAddItem: (code: String, mev: String, area: String, tag: String, note: String, uri: Uri?) -> Unit,
    onDismiss: () -> Unit
) {
    if (photoUris.isEmpty()) return
    val ctx = LocalContext.current
    var idx by remember { mutableIntStateOf(0) }
    var zoomLevel by remember { mutableFloatStateOf(1f) }
    var code by remember { mutableStateOf("") }
    var mev by remember { mutableStateOf(defaultMev) }
    var area by remember { mutableStateOf("") }
    var tag by remember { mutableStateOf(defaultSourceTag) }
    var note by remember { mutableStateOf("") }
    var addedCount by remember { mutableIntStateOf(0) }
    val curUri = photoUris.getOrNull(idx)
    val bmp = remember(curUri) {
        curUri?.let { u ->
            runCatching {
                ctx.contentResolver.openInputStream(u)?.use { s ->
                    val b = s.readBytes()
                    val opt = BitmapFactory.Options().apply { inSampleSize = 2 }
                    BitmapFactory.decodeByteArray(b, 0, b.size, opt)?.asImageBitmap()
                }
            }.getOrNull()
        }
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
                Row(Modifier.fillMaxWidth().background(Color(0xFF1B5E20)).padding(horizontal = 10.dp, vertical = 6.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    Text("Ảnh ${idx + 1}/${photoUris.size} • Đã thêm: $addedCount", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Button(onClick = { zoomLevel = when { zoomLevel < 1.5f -> 2.2f; zoomLevel < 3f -> 3.5f; else -> 1f } }, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp), modifier = Modifier.height(30.dp)) {
                            Icon(Icons.Default.ZoomIn, null, Modifier.size(16.dp)); Spacer(Modifier.width(4.dp))
                            Text(if (zoomLevel < 1.5f) "Phóng 2.2x" else if (zoomLevel < 3f) "Phóng 3.5x" else "Thu nhỏ 1x", fontSize = 11.sp)
                        }
                        IconButton(onClick = onDismiss, modifier = Modifier.size(30.dp)) { Icon(Icons.Default.Close, "Đóng", tint = Color.White) }
                    }
                }
                Box(Modifier.fillMaxWidth().weight(0.46f).background(Color.Black).horizontalScroll(rememberScrollState()).verticalScroll(rememberScrollState()), contentAlignment = Alignment.Center) {
                    if (bmp != null) Image(bitmap = bmp, contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize().graphicsLayer(scaleX = zoomLevel, scaleY = zoomLevel))
                }

                Column(Modifier.fillMaxWidth().weight(0.54f).verticalScroll(rememberScrollState()).padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(value = code, onValueChange = { code = it }, label = { Text("Mã hàng *") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedTextField(value = mev, onValueChange = { mev = it }, label = { Text("MEV / Cont") }, singleLine = true, modifier = Modifier.weight(1f))
                        OutlinedTextField(value = tag, onValueChange = { tag = it }, label = { Text("Nguồn") }, singleLine = true, modifier = Modifier.weight(1f))
                    }
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("Kho tạm", "Pallet QC", "Pallet dưới A Trung", "Dưới ép nhựa").forEach { a -> FilterChip(selected = area == a, onClick = { area = if (area == a) "" else a }, label = { Text(a, fontSize = 11.sp) }) }
                    }
                    OutlinedTextField(value = note, onValueChange = { note = it }, label = { Text("Ghi chú / Vị trí / SL") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    fun commitCurrent(clearOnlyCode: Boolean) {
                        val c = code.trim(); if (c.isNotEmpty()) { onAddItem(c, mev.trim(), area.trim(), tag.trim(), note.trim(), curUri); addedCount++ }
                        code = ""; if (!clearOnlyCode) note = ""
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { commitCurrent(true) }, enabled = code.trim().isNotEmpty(), modifier = Modifier.weight(1f).height(44.dp)) { Text("+ Thêm mã nữa", fontSize = 12.sp) }
                        Button(onClick = { commitCurrent(false); if (idx < photoUris.lastIndex) { idx++; zoomLevel = 1f } else onDismiss() }, modifier = Modifier.weight(1.2f).height(44.dp)) { Text(if (idx < photoUris.lastIndex) "Xong → Ảnh sau" else "Xong & Hoàn tất", fontSize = 12.sp) }
                    }
                }
            }
        }
    }
}
