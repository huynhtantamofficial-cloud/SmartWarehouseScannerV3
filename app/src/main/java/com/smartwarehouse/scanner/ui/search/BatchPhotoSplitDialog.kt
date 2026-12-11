package com.smartwarehouse.scanner.ui.search

import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.*
import androidx.compose.ui.platform.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.*
import com.smartwarehouse.scanner.search.CropOcrHelper

@Composable
fun BatchPhotoSplitDialog(
    photoUris: List<Uri>,
    onAddItem: (code: String, note: String, uri: Uri?) -> Unit,
    onDismiss: () -> Unit
) {
    if (photoUris.isEmpty()) return
    val ctx = LocalContext.current
    val imeOpen = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    var idx by remember { mutableIntStateOf(0) }
    var zoom by remember { mutableFloatStateOf(1f) }
    var pan by remember { mutableStateOf(Offset.Zero) }
    var boxSize by remember { mutableStateOf(IntSize.Zero) }
    var tokens by remember { mutableStateOf<List<String>>(emptyList()) }
    var isScanning by remember { mutableStateOf(false) }
    var code by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    var addedCount by remember { mutableIntStateOf(0) }
    val curUri = photoUris.getOrNull(idx)
    val rawBmp = remember(curUri) {
        curUri?.let { u ->
            runCatching {
                val b = ctx.contentResolver.openInputStream(u)?.use { it.readBytes() } ?: return@runCatching null
                val bd = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(b, 0, b.size, bd)
                var s = 1; while (bd.outWidth / s > 2000) s *= 2
                BitmapFactory.decodeByteArray(b, 0, b.size, BitmapFactory.Options().apply { inSampleSize = s })
            }.getOrNull()
        }
    }
    val imgBmp = remember(rawBmp) { rawBmp?.asImageBitmap() }
    fun resetView() { zoom = 1f; pan = Offset.Zero }
    fun runOcr() {
        val bmp = rawBmp ?: return
        if (boxSize.width <= 0 || boxSize.height <= 0 || isScanning) return
        isScanning = true
        val crop = CropOcrHelper.cropVisibleRegion(bmp, boxSize.width.toFloat(), boxSize.height.toFloat(), zoom, pan)
        if (crop != null) CropOcrHelper.scanTokens(crop) { tokens = it; isScanning = false } else isScanning = false
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding()) {
                Row(Modifier.fillMaxWidth().background(Color(0xFF1B5E20)).padding(horizontal = 10.dp, vertical = 5.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    Text("Ảnh ${idx + 1}/${photoUris.size} • Đã thêm: $addedCount", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.5.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Button(onClick = {
                            if (zoom < 1.5f) zoom = 2.2f else if (zoom < 3f) zoom = 3.5f else resetView()
                        }, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp), modifier = Modifier.height(30.dp)) {
                            Icon(Icons.Default.ZoomIn, null, Modifier.size(15.dp)); Spacer(Modifier.width(3.dp))
                            Text(if (zoom < 1.5f) "2.2x" else if (zoom < 3f) "3.5x" else "1x", fontSize = 11.sp)
                        }
                        IconButton(onClick = onDismiss, modifier = Modifier.size(30.dp)) { Icon(Icons.Default.Close, "Đóng", tint = Color.White) }
                    }
                }
                Box(
                    Modifier.fillMaxWidth().weight(if (imeOpen) 0.28f else 0.50f).background(Color.Black).clipToBounds()
                        .onSizeChanged { boxSize = it }
                        .pointerInput(Unit) {
                            detectTransformGestures { _, panChange, zoomChange, _ ->
                                val nz = (zoom * zoomChange).coerceIn(1f, 5f)
                                val mx = (nz - 1f) * boxSize.width * 0.6f
                                val my = (nz - 1f) * boxSize.height * 0.6f
                                zoom = nz
                                pan = if (nz <= 1f) Offset.Zero else Offset((pan.x + panChange.x).coerceIn(-mx, mx), (pan.y + panChange.y).coerceIn(-my, my))
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    if (imgBmp != null) Image(bitmap = imgBmp, contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize().graphicsLayer(scaleX = zoom, scaleY = zoom, translationX = pan.x, translationY = pan.y))
                }

                Column(Modifier.fillMaxWidth().weight(if (imeOpen) 0.72f else 0.50f).verticalScroll(rememberScrollState()).padding(horizontal = 10.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Button(onClick = { runOcr() }, enabled = !isScanning, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp), modifier = Modifier.height(34.dp)) {
                            Icon(Icons.Default.DocumentScanner, null, Modifier.size(16.dp)); Spacer(Modifier.width(4.dp))
                            Text(if (isScanning) "Đang quét..." else "Quét OCR", fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                        }
                        Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (tokens.isEmpty() && !isScanning) {
                                Text("Zoom vào mã rồi bấm Quét OCR", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            } else {
                                tokens.forEach { t -> SuggestionChip(onClick = { code = t }, label = { Text(t, fontSize = 12.sp, fontWeight = FontWeight.Bold) }) }
                            }
                        }
                    }
                    OutlinedTextField(value = code, onValueChange = { code = it }, label = { Text("Mã hàng *") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = note, onValueChange = { note = it }, label = { Text("Ghi chú (tùy chọn)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    fun commit(keepNote: Boolean) {
                        val c = code.trim()
                        if (c.isNotEmpty()) { onAddItem(c, note.trim(), curUri); addedCount++ }
                        code = ""; if (!keepNote) note = ""
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { commit(true) }, enabled = code.trim().isNotEmpty(), modifier = Modifier.weight(1f).height(44.dp)) { Text("+ Thêm mã nữa", fontSize = 12.sp) }
                        Button(onClick = { commit(false); if (idx < photoUris.lastIndex) { idx++; resetView(); tokens = emptyList() } else onDismiss() }, modifier = Modifier.weight(1.2f).height(44.dp)) { Text(if (idx < photoUris.lastIndex) "Xong → Ảnh sau" else "Xong & Hoàn tất", fontSize = 12.sp) }
                    }
                }
            }
        }
    }
}
