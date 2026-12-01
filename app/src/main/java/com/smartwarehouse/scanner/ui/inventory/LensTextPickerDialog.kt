package com.smartwarehouse.scanner.ui.inventory

import android.graphics.Rect
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.smartwarehouse.scanner.database.CartonEntity
import com.smartwarehouse.scanner.inventory.LabelImageStore
import com.smartwarehouse.scanner.recognition.LabelParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

data class DetectedTextBox(val id: Int, val text: String, val rect: Rect)

@Composable
fun LensTextPickerDialog(
    carton: CartonEntity,
    onDismiss: () -> Unit,
    onSaveUpdatedCarton: (CartonEntity) -> Unit
) {
    val context = LocalContext.current
    val bmp = remember(carton.recordId) { LabelImageStore.loadBitmap(context, carton.recordId) }
    DisposableEffect(bmp) { onDispose { bmp?.recycle() } }

    var boxes by remember { mutableStateOf<List<DetectedTextBox>>(emptyList()) }
    var selectedIds by remember { mutableStateOf<Set<Int>>(emptySet()) }
    var isScanning by remember { mutableStateOf(true) }
    var draft by remember { mutableStateOf(carton) }
    var scale by remember { mutableStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }

    LaunchedEffect(bmp) {
        if (bmp != null) {
            boxes = withContext(Dispatchers.Default) {
                val img = InputImage.fromBitmap(bmp, 0)
                val zh = TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())
                val en = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
                val zhRes = runCatching { zh.process(img).await() }.getOrNull()
                val enRes = runCatching { en.process(img).await() }.getOrNull()
                zh.close(); en.close()
                val rawLines = buildList {
                    zhRes?.textBlocks?.forEach { b -> b.lines.forEach { l -> l.boundingBox?.let { add(l.text.trim() to it) } } }
                    enRes?.textBlocks?.forEach { b -> b.lines.forEach { l -> l.boundingBox?.let { add(l.text.trim() to it) } } }
                }.filter { it.first.isNotEmpty() }
                val dedup = mutableListOf<Pair<String, Rect>>()
                for (item in rawLines) {
                    if (dedup.none { it.first.equals(item.first, true) && Rect.intersects(it.second, item.second) }) dedup.add(item)
                }
                dedup.mapIndexed { idx, p -> DetectedTextBox(idx, p.first, p.second) }
            }
        }
        isScanning = false
    }

    val selectedText = remember(boxes, selectedIds) { boxes.filter { it.id in selectedIds }.joinToString(" ") { it.text }.trim() }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.fillMaxSize().background(Color(0xFF101010))) {
            Row(Modifier.fillMaxWidth().statusBarsPadding().padding(8.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                IconButton(onClick = onDismiss) { Icon(Icons.Default.Close, "Đóng", tint = Color.White) }
                Text("Chạm vào chữ trên ảnh để chọn", color = Color.White, fontWeight = FontWeight.Bold)
                TextButton(onClick = { selectedIds = if (selectedIds.size == boxes.size) emptySet() else boxes.map { it.id }.toSet() }) {
                    Text(if (selectedIds.size == boxes.size) "Bỏ chọn" else "Chọn All", color = Color(0xFF00E676), fontWeight = FontWeight.Bold)
                }
            }

            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().background(Color.Black)) {
                if (bmp != null) {
                    val viewW = constraints.maxWidth.toFloat()
                    val viewH = constraints.maxHeight.toFloat()
                    val fitScale = minOf(viewW / bmp.width.toFloat(), viewH / bmp.height.toFloat())
                    val dispW = bmp.width * fitScale
                    val dispH = bmp.height * fitScale
                    val padX = (viewW - dispW) / 2f
                    val padY = (viewH - dispH) / 2f

                    Box(
                        Modifier.fillMaxSize()
                            .pointerInput(Unit) {
                                detectTransformGestures { _, pan, zoom, _ ->
                                    val next = (scale * zoom).coerceIn(1f, 5f)
                                    scale = next
                                    offset = if (next <= 1.02f) Offset.Zero else offset + pan
                                }
                            }
                            .graphicsLayer(scaleX = scale, scaleY = scale, translationX = offset.x, translationY = offset.y)
                    ) {
                        Image(bmp.asImageBitmap(), null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
                        Canvas(Modifier.fillMaxSize()) {
                            boxes.forEach { box ->
                                val isSel = box.id in selectedIds
                                val left = padX + box.rect.left * fitScale
                                val top = padY + box.rect.top * fitScale
                                val w = box.rect.width() * fitScale
                                val h = box.rect.height() * fitScale
                                drawRect(if (isSel) Color(0x6600E676) else Color(0x33FFFFFF), Offset(left, top), Size(w, h))
                                drawRect(if (isSel) Color(0xFF00E676) else Color(0xCCFFD600), Offset(left, top), Size(w, h), style = Stroke(2.dp.toPx()))
                            }
                        }
                        boxes.forEach { box ->
                            val leftDp = with(androidx.compose.ui.platform.LocalDensity.current) { (padX + box.rect.left * fitScale).toDp() }
                            val topDp = with(androidx.compose.ui.platform.LocalDensity.current) { (padY + box.rect.top * fitScale).toDp() }
                            val wDp = with(androidx.compose.ui.platform.LocalDensity.current) { (box.rect.width() * fitScale).coerceAtLeast(24f).toDp() }
                            val hDp = with(androidx.compose.ui.platform.LocalDensity.current) { (box.rect.height() * fitScale).coerceAtLeast(20f).toDp() }
                            Box(Modifier.offset(leftDp, topDp).size(wDp, hDp).clickable {
                                selectedIds = if (box.id in selectedIds) selectedIds - box.id else selectedIds + box.id
                            })
                        }
                    }
                }
                if (isScanning) CircularProgressIndicator(Modifier.align(Alignment.Center), color = Color(0xFF00E676))
            }

            Surface(color = Color(0xFF1E1E1E), modifier = Modifier.fillMaxWidth().navigationBarsPadding()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        if (selectedText.isNotBlank()) "Đang chọn: $selectedText" else "Chạm vào khung chữ vàng trên ảnh (hoặc bấm Chọn All)",
                        color = Color(0xFF00E676), fontWeight = FontWeight.Bold, maxLines = 2
                    )
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        val fields = listOf(
                            "Mã Code" to { t: String -> draft = draft.copy(materialCode = t, code = t) },
                            "SL" to { t: String -> draft = draft.copy(quantity = t) },
                            "PO" to { t: String -> draft = draft.copy(poNumber = t) },
                            "Lot" to { t: String -> draft = draft.copy(lotNumber = t) },
                            "Tên SP" to { t: String -> draft = draft.copy(productName = t) },
                            "Quy cách" to { t: String -> draft = draft.copy(specification = t) },
                            "Ngày" to { t: String -> draft = draft.copy(date = t) }
                        )
                        fields.forEach { (label, applyFn) ->
                            FilledTonalButton(onClick = { if (selectedText.isNotBlank()) applyFn(selectedText) }, enabled = selectedText.isNotBlank()) {
                                Text("Gán $label")
                            }
                        }
                    }
                    Text("Code: ${draft.materialCode} | SL: ${draft.quantity} | PO: ${draft.poNumber} | Lot: ${draft.lotNumber}", color = Color.White, style = MaterialTheme.typography.bodySmall)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = {
                            val allTxt = boxes.joinToString("\n") { it.text }
                            val p = LabelParser.parse(allTxt, draft.barcodeValue)
                            draft = draft.copy(
                                materialCode = p.materialCode.ifBlank { draft.materialCode },
                                code = p.code.ifBlank { draft.code },
                                quantity = p.quantity.ifBlank { draft.quantity },
                                poNumber = p.poNumber.ifBlank { draft.poNumber },
                                lotNumber = p.lotNumber.ifBlank { draft.lotNumber },
                                productName = p.productName.ifBlank { draft.productName },
                                specification = p.specification.ifBlank { draft.specification },
                                rawOcrText = allTxt
                            )
                        }, modifier = Modifier.weight(1f)) { Text("Tự điền All") }
                        Button(onClick = {
                            val finalRaw = if (selectedText.isNotBlank() && draft.rawOcrText.isBlank()) selectedText else draft.rawOcrText
                            onSaveUpdatedCarton(draft.copy(rawOcrText = finalRaw))
                        }, modifier = Modifier.weight(1f)) { Text("Lưu thông tin") }
                    }
                }
            }
        }
    }
}
