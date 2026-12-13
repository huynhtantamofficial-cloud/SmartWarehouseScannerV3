package com.smartwarehouse.scanner.ui.search

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.smartwarehouse.scanner.search.*
import kotlinx.coroutines.*
import java.io.File
import kotlin.math.max

private fun loadOcrBmp(path: String?, maxDim: Int = 1800): Bitmap? {
    if (path.isNullOrBlank() || !File(path).exists()) return null
    return runCatching {
        val bd = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bd)
        var s = 1
        while (max(bd.outWidth, bd.outHeight) / s > maxDim) s *= 2
        BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = s })
    }.getOrNull()
}

@Composable
fun Ship32BatchOcrDialog(
    items: List<Ship32Item>,
    initialIndex: Int = 0,
    onUpdateItem: (Ship32Item) -> Unit,
    onPhotoModified: () -> Unit = {},
    onDismiss: () -> Unit
) {
    if (items.isEmpty()) { onDismiss(); return }
    val scope = rememberCoroutineScope()
    var idx by remember { mutableIntStateOf(initialIndex.coerceIn(0, items.lastIndex)) }
    val cur = items[idx.coerceIn(0, items.lastIndex)]

    var code by remember(cur.id) { mutableStateOf(cur.code) }
    var qty by remember(cur.id) { mutableStateOf(cur.qty) }
    var activeField by remember(cur.id) { mutableIntStateOf(0) } // 0 = Mã hàng, 1 = Số lượng
    var zoom by remember(cur.id) { mutableFloatStateOf(1f) }
    var pan by remember(cur.id) { mutableStateOf(Offset.Zero) }
    var boxSize by remember { mutableStateOf(IntSize.Zero) }
    var imgVer by remember { mutableIntStateOf(0) }
    var scanning by remember { mutableStateOf(false) }
    var chips by remember(cur.id) { mutableStateOf<List<String>>(emptyList()) }
    var showStamp by remember { mutableStateOf(false) }

    val bmp = remember(cur.photoPath, imgVer) { loadOcrBmp(cur.photoPath, 1800) }
    val imgBmp = remember(bmp) { bmp?.asImageBitmap() }

    fun saveCurrent() {
        val nc = code.trim()
        val nq = qty.trim()
        if (nc != cur.code || nq != cur.qty) {
            onUpdateItem(cur.copy(code = nc, qty = nq))
        }
    }

    fun runOcr() {
        val b = bmp ?: return
        if (boxSize.width <= 0 || boxSize.height <= 0 || scanning) return
        val crop = CropOcrHelper.cropVisibleRegion(b, boxSize.width.toFloat(), boxSize.height.toFloat(), zoom, pan) ?: return
        scanning = true
        CropOcrHelper.scanBoxes(crop) { boxes ->
            scanning = false
            chips = boxes.flatMap { it.text.split(Regex("[\\s,;:]+")) }
                .map { it.trim() }
                .filter { it.length >= 2 }
                .distinct()
        }
    }

    Dialog(
        onDismissRequest = {},
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnBackPress = false, dismissOnClickOutside = false)
    ) {
        Surface(Modifier.fillMaxSize(), color = Color.Black) {
            Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
                Row(
                    Modifier.fillMaxWidth().background(Color(0xFF1B5E20)).padding(horizontal = 8.dp, vertical = 4.dp),
                    Arrangement.SpaceBetween, Alignment.CenterVertically
                ) {
                    Text("OCR Tem (${idx + 1}/${items.size})", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.5.sp)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (!cur.photoPath.isNullOrBlank()) {
                            IconButton(onClick = {
                                scope.launch(Dispatchers.IO) {
                                    if (Ship32Store.rotateSavedPhoto90(cur.photoPath)) {
                                        withContext(Dispatchers.Main) { zoom = 1f; pan = Offset.Zero; chips = emptyList(); imgVer++; onPhotoModified() }
                                    }
                                }
                            }, modifier = Modifier.size(34.dp)) { Icon(Icons.Default.RotateRight, "Xoay", tint = Color.White, modifier = Modifier.size(20.dp)) }
                            IconButton(onClick = { saveCurrent(); showStamp = true }, modifier = Modifier.size(34.dp)) {
                                Icon(Icons.Default.Edit, "Chèn chữ lên ảnh", tint = Color(0xFF69F0AE), modifier = Modifier.size(20.dp))
                            }
                        }
                        IconButton(onClick = { saveCurrent(); onDismiss() }, modifier = Modifier.size(34.dp)) {
                            Icon(Icons.Default.Close, "Đóng", tint = Color.White)
                        }
                    }
                }

                Box(
                    Modifier.fillMaxWidth().weight(1f).clipToBounds().onSizeChanged { boxSize = it }
                        .pointerInput(cur.id) {
                            detectTransformGestures { _, pc, zc, _ ->
                                val nz = (zoom * zc).coerceIn(1f, 5f)
                                val mx = (nz - 1f) * boxSize.width * 0.6f
                                val my = (nz - 1f) * boxSize.height * 0.6f
                                zoom = nz
                                pan = if (nz <= 1f) Offset.Zero else Offset((pan.x + pc.x).coerceIn(-mx, mx), (pan.y + pc.y).coerceIn(-my, my))
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    if (imgBmp != null) {
                        Image(
                            bitmap = imgBmp, contentDescription = null, contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize().graphicsLayer(scaleX = zoom, scaleY = zoom, translationX = pan.x, translationY = pan.y)
                        )
                        Button(
                            onClick = { runOcr() },
                            enabled = !scanning,
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xCC00E676), contentColor = Color.Black),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                            modifier = Modifier.align(Alignment.BottomEnd).padding(8.dp).height(34.dp)
                        ) {
                            if (scanning) CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp, color = Color.Black)
                            else Icon(Icons.Default.DocumentScanner, null, Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(if (scanning) "Đang quét..." else "Quét OCR", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    } else {
                        Text("Mục này không có ảnh", color = Color.LightGray, fontSize = 13.sp)
                    }
                }

                Column(
                    Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface).padding(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (chips.isNotEmpty()) {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(chips) { tok ->
                                SuggestionChip(
                                    onClick = {
                                        if (activeField == 0) { code = tok; activeField = 1 }
                                        else { qty = tok }
                                    },
                                    label = { Text(tok, fontSize = 12.sp, fontWeight = FontWeight.Medium) }
                                )
                            }
                        }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedTextField(
                            value = code, onValueChange = { code = it }, singleLine = true,
                            label = { Text(if (activeField == 0) "Mã hàng ●" else "Mã hàng", fontSize = 11.5.sp) },
                            modifier = Modifier.weight(1.4f).onFocusChanged { if (it.isFocused) activeField = 0 }
                        )
                        OutlinedTextField(
                            value = qty, onValueChange = { qty = it }, singleLine = true,
                            label = { Text(if (activeField == 1) "Số lượng ●" else "Số lượng", fontSize = 11.5.sp) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f).onFocusChanged { if (it.isFocused) activeField = 1 }
                        )
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = { saveCurrent(); if (idx > 0) idx-- },
                            enabled = idx > 0, modifier = Modifier.weight(1f).height(38.dp)
                        ) { Icon(Icons.Default.ChevronLeft, null, Modifier.size(18.dp)); Text("Trước", fontSize = 12.5.sp) }
                        if (idx < items.lastIndex) {
                            Button(
                                onClick = { saveCurrent(); idx++ },
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1B5E20)),
                                modifier = Modifier.weight(1.3f).height(38.dp)
                            ) { Text("Lưu & Tiếp", fontSize = 12.5.sp, fontWeight = FontWeight.Bold); Icon(Icons.Default.ChevronRight, null, Modifier.size(18.dp)) }
                        } else {
                            Button(
                                onClick = { saveCurrent(); onDismiss() },
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1565C0)),
                                modifier = Modifier.weight(1.3f).height(38.dp)
                            ) { Icon(Icons.Default.Check, null, Modifier.size(16.dp)); Spacer(Modifier.width(4.dp)); Text("Xong", fontSize = 12.5.sp, fontWeight = FontWeight.Bold) }
                        }
                    }
                }
            }
        }
    }

    if (showStamp && !cur.photoPath.isNullOrBlank()) {
        val label = if (qty.isNotBlank()) "${code.trim()} • SL: ${qty.trim()}" else code.trim()
        PhotoStampPreviewDialog(
            path = cur.photoPath, code = label, initialNote = "", skipLabel = "Hủy",
            onConfirm = { lines, xf, yf, note ->
                showStamp = false
                scope.launch(Dispatchers.IO) {
                    PhotoStampHelper.stampPhoto(cur.photoPath, lines, xf, yf)
                    withContext(Dispatchers.Main) {
                        if (note.isNotBlank()) {
                            val newNote = if (cur.note.isBlank()) note.trim() else "${cur.note}\n${note.trim()}"
                            onUpdateItem(cur.copy(code = code.trim(), qty = qty.trim(), note = newNote))
                        }
                        imgVer++; onPhotoModified()
                    }
                }
            },
            onSkipStamp = { showStamp = false }
        )
    }
}
