package com.smartwarehouse.scanner.ui.search

import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.*
import androidx.compose.ui.platform.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.*
import com.smartwarehouse.scanner.search.*
import kotlin.math.min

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
    var ocrBoxes by remember { mutableStateOf<List<OcrBox>>(emptyList()) }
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
        if (crop != null) CropOcrHelper.scanBoxes(crop) { ocrBoxes = it; isScanning = false } else isScanning = false
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding()) {
                Row(Modifier.fillMaxWidth().background(Color(0xFF1B5E20)).padding(horizontal = 10.dp, vertical = 5.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    Text("Ảnh ${idx + 1}/${photoUris.size} • Đã thêm: $addedCount", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.5.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Button(onClick = { if (zoom < 1.5f) zoom = 2.2f else if (zoom < 3f) zoom = 3.5f else resetView() }, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp), modifier = Modifier.height(30.dp)) {
                            Icon(Icons.Default.ZoomIn, null, Modifier.size(15.dp)); Spacer(Modifier.width(3.dp))
                            Text(if (zoom < 1.5f) "2.2x" else if (zoom < 3f) "3.5x" else "1x", fontSize = 11.sp)
                        }
                        IconButton(onClick = onDismiss, modifier = Modifier.size(30.dp)) { Icon(Icons.Default.Close, "Đóng", tint = Color.White) }
                    }
                }
                Box(
                    Modifier.fillMaxWidth().weight(if (imeOpen) 0.30f else 0.56f).background(Color.Black).clipToBounds()
                        .onSizeChanged { boxSize = it }
                        .pointerInput(rawBmp) {
                            detectTapGestures { pos ->
                                val b = rawBmp ?: return@detectTapGestures
                                if (ocrBoxes.isEmpty() || boxSize.width <= 0 || boxSize.height <= 0) return@detectTapGestures
                                val boxW = boxSize.width.toFloat(); val boxH = boxSize.height.toFloat()
                                val bmpW = b.width.toFloat(); val bmpH = b.height.toFloat()
                                val base = min(boxW / bmpW, boxH / bmpH)
                                val dispW = bmpW * base; val dispH = bmpH * base
                                val ux = (pos.x - boxW / 2f - pan.x) / zoom + boxW / 2f
                                val uy = (pos.y - boxH / 2f - pan.y) / zoom + boxH / 2f
                                val nx = (ux - (boxW - dispW) / 2f) / dispW; val ny = (uy - (boxH - dispH) / 2f) / dispH
                                val pad = 0.008f
                                ocrBoxes.firstOrNull { nx in (it.left - pad)..(it.right + pad) && ny in (it.top - pad)..(it.bottom + pad) }?.let { code = it.text }
                            }
                        }
                        .pointerInput(Unit) {
                            detectTransformGestures { _, panChange, zoomChange, _ ->
                                val nz = (zoom * zoomChange).coerceIn(1f, 5f)
                                val mx = (nz - 1f) * boxSize.width * 0.6f; val my = (nz - 1f) * boxSize.height * 0.6f
                                zoom = nz
                                pan = if (nz <= 1f) Offset.Zero else Offset((pan.x + panChange.x).coerceIn(-mx, mx), (pan.y + panChange.y).coerceIn(-my, my))
                            }
                        }
                ) {
                    Box(Modifier.fillMaxSize().graphicsLayer(scaleX = zoom, scaleY = zoom, translationX = pan.x, translationY = pan.y)) {
                        if (imgBmp != null) Image(bitmap = imgBmp, contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
                        if (ocrBoxes.isNotEmpty() && rawBmp != null) {
                            Canvas(Modifier.fillMaxSize()) {
                                val bmpW = rawBmp.width.toFloat(); val bmpH = rawBmp.height.toFloat()
                                val base = min(size.width / bmpW, size.height / bmpH)
                                val dispW = bmpW * base; val dispH = bmpH * base
                                val ox = (size.width - dispW) / 2f; val oy = (size.height - dispH) / 2f
                                val sw = (2.5f / zoom).coerceAtLeast(0.8f)
                                ocrBoxes.forEach { box ->
                                    val picked = box.text == code
                                    val tl = Offset(ox + box.left * dispW, oy + box.top * dispH)
                                    val sz = Size((box.right - box.left) * dispW, (box.bottom - box.top) * dispH)
                                    drawRect(if (picked) Color(0x6600E676) else Color(0x55FFEB3B), tl, sz)
                                    drawRect(if (picked) Color(0xFF00E676) else Color(0xFFFFD600), tl, sz, style = Stroke(sw))
                                }
                            }
                        }
                    }
                }
                Column(Modifier.fillMaxWidth().weight(if (imeOpen) 0.70f else 0.44f).verticalScroll(rememberScrollState()).padding(horizontal = 10.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { runOcr() }, enabled = !isScanning, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp), modifier = Modifier.height(34.dp)) {
                            Icon(Icons.Default.DocumentScanner, null, Modifier.size(16.dp)); Spacer(Modifier.width(4.dp))
                            Text(if (isScanning) "Đang quét..." else "Quét OCR", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                        Text(
                            if (ocrBoxes.isNotEmpty()) "Đã quét ${ocrBoxes.size} mã — chạm khung vàng" else "Zoom vào mã rồi bấm Quét OCR",
                            fontSize = 11.5.sp, color = Color(0xFF1565C0), fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f)
                        )
                        if (ocrBoxes.isNotEmpty()) {
                            IconButton(onClick = { ocrBoxes = emptyList() }, modifier = Modifier.size(28.dp)) { Icon(Icons.Default.Clear, "Ẩn khung", modifier = Modifier.size(16.dp)) }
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
                        Button(onClick = { commit(false); if (idx < photoUris.lastIndex) { idx++; resetView(); ocrBoxes = emptyList() } else onDismiss() }, modifier = Modifier.weight(1.2f).height(44.dp)) { Text(if (idx < photoUris.lastIndex) "Xong → Ảnh sau" else "Xong & Hoàn tất", fontSize = 12.sp) }
                    }
                }
            }
        }
    }
}
