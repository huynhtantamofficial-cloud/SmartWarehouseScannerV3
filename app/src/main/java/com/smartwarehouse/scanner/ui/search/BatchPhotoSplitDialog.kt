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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.*

@Composable
fun BatchPhotoSplitDialog(
    photoUris: List<Uri>, defaultSourceTag: String, defaultMev: String,
    onAddItem: (code: String, mev: String, area: String, tag: String, note: String, uri: Uri?) -> Unit,
    onDismiss: () -> Unit
) {
    if (photoUris.isEmpty()) return
    val ctx = LocalContext.current
    var idx by remember { mutableIntStateOf(0) }
    var zoom by remember { mutableFloatStateOf(1f) }
    var pan by remember { mutableStateOf(Offset.Zero) }
    var code by remember { mutableStateOf("") }
    var mev by remember { mutableStateOf(defaultMev) }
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
    fun resetView() { zoom = 1f; pan = Offset.Zero }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
                Row(Modifier.fillMaxWidth().background(Color(0xFF1B5E20)).padding(horizontal = 10.dp, vertical = 6.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    Text("Ảnh ${idx + 1}/${photoUris.size} • Đã thêm: $addedCount", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Button(onClick = {
                            if (zoom < 1.5f) { zoom = 2.2f } else if (zoom < 3f) { zoom = 3.5f } else { resetView() }
                        }, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp), modifier = Modifier.height(30.dp)) {
                            Icon(Icons.Default.ZoomIn, null, Modifier.size(16.dp)); Spacer(Modifier.width(4.dp))
                            Text(if (zoom < 1.5f) "Phóng 2.2x" else if (zoom < 3f) "Phóng 3.5x" else "Thu nhỏ 1x", fontSize = 11.sp)
                        }
                        IconButton(onClick = onDismiss, modifier = Modifier.size(30.dp)) { Icon(Icons.Default.Close, "Đóng", tint = Color.White) }
                    }
                }
                BoxWithConstraints(Modifier.fillMaxWidth().weight(0.48f).background(Color.Black).clipToBounds().pointerInput(zoom) {
                    detectTransformGestures { _, panChange, zoomChange, _ ->
                        val nextZ = (zoom * zoomChange).coerceIn(1f, 4.5f)
                        val maxX = ((nextZ - 1f) * constraints.maxWidth * 0.6f)
                        val maxY = ((nextZ - 1f) * constraints.maxHeight * 0.6f)
                        zoom = nextZ
                        pan = if (nextZ <= 1f) Offset.Zero else Offset((pan.x + panChange.x * nextZ).coerceIn(-maxX, maxX), (pan.y + panChange.y * nextZ).coerceIn(-maxY, maxY))
                    }
                }, contentAlignment = Alignment.Center) {
                    if (bmp != null) Image(bitmap = bmp, contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize().graphicsLayer(scaleX = zoom, scaleY = zoom, translationX = pan.x, translationY = pan.y))
                }
                Column(Modifier.fillMaxWidth().weight(0.52f).verticalScroll(rememberScrollState()).padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(value = code, onValueChange = { code = it }, label = { Text("Mã hàng *") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedTextField(value = mev, onValueChange = { mev = it }, label = { Text("MEV / Cont") }, singleLine = true, modifier = Modifier.weight(1f))
                        OutlinedTextField(value = tag, onValueChange = { tag = it }, label = { Text("Nguồn") }, singleLine = true, modifier = Modifier.weight(1f))
                    }
                    OutlinedTextField(value = note, onValueChange = { note = it }, label = { Text("Ghi chú / Vị trí / SL") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    fun commitCurrent(clearOnlyCode: Boolean) {
                        val c = code.trim(); if (c.isNotEmpty()) { onAddItem(c, mev.trim(), "", tag.trim(), note.trim(), curUri); addedCount++ }
                        code = ""; if (!clearOnlyCode) note = ""
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { commitCurrent(true) }, enabled = code.trim().isNotEmpty(), modifier = Modifier.weight(1f).height(44.dp)) { Text("+ Thêm mã nữa", fontSize = 12.sp) }
                        Button(onClick = { commitCurrent(false); if (idx < photoUris.lastIndex) { idx++; resetView() } else onDismiss() }, modifier = Modifier.weight(1.2f).height(44.dp)) { Text(if (idx < photoUris.lastIndex) "Xong → Ảnh sau" else "Xong & Hoàn tất", fontSize = 12.sp) }
                    }
                }
            }
        }
    }
}
