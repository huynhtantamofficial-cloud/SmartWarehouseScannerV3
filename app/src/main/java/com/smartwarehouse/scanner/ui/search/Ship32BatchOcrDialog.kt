package com.smartwarehouse.scanner.ui.search

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.smartwarehouse.scanner.search.*
import kotlinx.coroutines.*
import java.io.File
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

private val fastOcrClient by lazy { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) }

private fun loadOcrBmp(path: String?, maxDim: Int = 2400): Bitmap? {
    if (path.isNullOrBlank() || !File(path).exists()) return null
    return runCatching {
        val bd = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bd)
        var s = 1; while (max(bd.outWidth, bd.outHeight) / s > maxDim) s *= 2
        BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = s })
    }.getOrNull()
}

private fun prepareCropForOcr(bmp: Bitmap, boxW: Float, boxH: Float, zoom: Float, pan: Offset): Triple<Bitmap, Float, Pair<Int, Int>>? {
    val bw = bmp.width.toFloat(); val bh = bmp.height.toFloat()
    if (bw <= 0f || bh <= 0f || boxW <= 0f || boxH <= 0f) return null
    val base = min(boxW / bw, boxH / bh)
    val cx = boxW / 2f; val cy = boxH / 2f
    val ox = (boxW - bw * base) / 2f; val oy = (boxH - bh * base) / 2f
    fun toBx(sx: Float) = (((sx - cx - pan.x) / zoom + cx - ox) / base).toInt().coerceIn(0, bmp.width)
    fun toBy(sy: Float) = (((sy - cy - pan.y) / zoom + cy - oy) / base).toInt().coerceIn(0, bmp.height)
    val l = toBx(0f); val t = toBy(0f); val cw = toBx(boxW) - l; val ch = toBy(boxH) - t
    if (cw < 16 || ch < 16) return null
    val crop = Bitmap.createBitmap(bmp, l, t, cw, ch)
    val mx = max(cw, ch)
    val sc = when {
        mx > 1600 -> 1600f / mx
        mx < 1000 -> (1000f / mx).coerceAtMost(2.5f)
        else -> 1f
    }
    val scaled = if (sc != 1f) {
        Bitmap.createScaledBitmap(crop, (cw * sc).toInt().coerceAtLeast(1), (ch * sc).toInt().coerceAtLeast(1), true).also { if (crop !== bmp) crop.recycle() }
    } else crop

    val enhanced = runCatching {
        val out = Bitmap.createBitmap(scaled.width, scaled.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val contrast = 1.32f
        val translate = (-0.5f * contrast + 0.5f) * 255f
        val cm = ColorMatrix(
            floatArrayOf(
                contrast, 0f, 0f, 0f, translate,
                0f, contrast, 0f, 0f, translate,
                0f, 0f, contrast, 0f, translate,
                0f, 0f, 0f, 1f, 0f
            )
        )
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            colorFilter = ColorMatrixColorFilter(cm)
        }
        canvas.drawBitmap(scaled, 0f, 0f, paint)
        if (scaled !== bmp) scaled.recycle()
        out
    }.getOrElse { scaled }

    return Triple(enhanced, sc, l to t)
}

@Composable
fun Ship32BatchOcrDialog(
    items: List<Ship32Item>, initialIndex: Int = 0,
    onUpdateItem: (Ship32Item) -> Unit, onPhotoModified: () -> Unit = {}, onDismiss: () -> Unit
) {
    val pendingIds = remember { items.filter { it.code.isBlank() || it.qty.isBlank() }.map { it.id } }
    if (pendingIds.isEmpty()) { LaunchedEffect(Unit) { onDismiss() }; return }
    val scope = rememberCoroutineScope()
    val ctx = androidx.compose.ui.platform.LocalContext.current
    LaunchedEffect(Unit) { AppAiMonitor.logScreen("Gui32_OCR") }
    val imeOpen = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    val stepLabels = remember { listOf("1.Mã*", "2.Số lượng*", "3.Ghi chú") }
    val fieldHints = remember { listOf("Mã hàng *", "Số lượng (pcs) *", "Ghi chú thêm") }
    var idx by remember { mutableIntStateOf(initialIndex.coerceIn(0, pendingIds.lastIndex)) }
    val cur = items.firstOrNull { it.id == pendingIds[idx.coerceIn(0, pendingIds.lastIndex)] } ?: run { LaunchedEffect(idx) { onDismiss() }; return }
    LaunchedEffect(cur.id) { AppAiObserver.onStartItem(cur.id) }
    val values = remember(cur.id) { mutableStateListOf(cur.code, cur.qty, cur.note) }
    var activeStep by remember(cur.id) { mutableIntStateOf(if (cur.code.isNotBlank() && cur.qty.isBlank()) 1 else 0) }
    var zoom by remember(cur.id) { mutableFloatStateOf(1f) }
    var pan by remember(cur.id) { mutableStateOf(Offset.Zero) }
    var boxSize by remember { mutableStateOf(IntSize.Zero) }
    var imgVer by remember(cur.id) { mutableIntStateOf(0) }
    var manualRotated by remember(cur.id) { mutableStateOf(false) }
    var isScanning by remember(cur.id) { mutableStateOf(false) }
    var lastScanSignature by remember(cur.id) { mutableStateOf("") }
    var warnMsg by remember(cur.id) { mutableStateOf<String?>(null) }
    var showStamp by remember { mutableStateOf(false) }
    val boxCache = remember { mutableStateMapOf<String, List<OcrBox>>() }
    var ocrBoxes by remember(cur.id) { mutableStateOf(boxCache[cur.id].orEmpty()) }
    var rawBmp by remember(cur.id, imgVer) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(cur.id, cur.photoPath, imgVer) {
        rawBmp = withContext(Dispatchers.IO) {
            val path = cur.photoPath
            if (!path.isNullOrBlank() && File(path).exists() && !manualRotated) {
                val bd = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(path, bd)
                if (bd.outWidth > bd.outHeight && bd.outHeight > 0) {
                    if (Ship32Store.rotateSavedPhoto90(path)) {
                        withContext(Dispatchers.Main) { onPhotoModified() }
                    }
                }
            }
            loadOcrBmp(path, 2400)
        }
    }
    val imgBmp = remember(rawBmp) { rawBmp?.asImageBitmap() }
    val hasCode = values[0].isNotBlank(); val hasQty = values[1].isNotBlank(); val canProceed = hasCode && hasQty
    val doneTotal = items.count { it.code.isNotBlank() && it.qty.isNotBlank() }

    fun saveCurrent() {
        val nc = values[0].trim(); val nq = values[1].trim(); val nn = values[2].trim()
        if (nc != cur.code || nq != cur.qty || nn != cur.note) onUpdateItem(cur.copy(code = nc, qty = nq, note = nn)); if (nc.isNotBlank()) MasterCatalog.queueIfUnknown(ctx, nc, "Mã lạ gặp ở Gửi 32")
    }
    fun completeAndNext() {
        val codeClean = values[0].trim()
        val qtyClean = values[1].trim()
        if (codeClean.isBlank() || qtyClean.isBlank()) return
        warnMsg = null
        AppAiObserver.onFinishItem(ctx, cur.id, qtyClean)
        saveCurrent()
        if (idx < pendingIds.lastIndex) idx++ else onDismiss()
    }
    fun runOcr(targetId: String = cur.id, b: Bitmap? = rawBmp) {
        val bmp = b ?: return
        if (boxSize.width <= 0 || boxSize.height <= 0 || isScanning) return
        val bw = bmp.width.toFloat(); val bh = bmp.height.toFloat()
        val cz = zoom; val cp = pan; val cw = boxSize.width.toFloat(); val ch = boxSize.height.toFloat()
        val t0 = System.currentTimeMillis()
        isScanning = true
        scope.launch(Dispatchers.Default) {
            val prep = prepareCropForOcr(bmp, cw, ch, cz, cp) ?: run { withContext(Dispatchers.Main) { isScanning = false }; return@launch }
            val (inBmp, sc, off) = prep
            fastOcrClient.process(InputImage.fromBitmap(inBmp, 0)).addOnSuccessListener { vt ->
                val boxes = ArrayList<OcrBox>(32)
                for (bl in vt.textBlocks) for (ln in bl.lines) for (el in ln.elements) {
                    val r = el.boundingBox ?: continue; val t = el.text.trim(); if (t.isEmpty()) continue
                    boxes += OcrBox(t, ((off.first + r.left / sc) / bw).coerceIn(0f, 1f), ((off.second + r.top / sc) / bh).coerceIn(0f, 1f), ((off.first + r.right / sc) / bw).coerceIn(0f, 1f), ((off.second + r.bottom / sc) / bh).coerceIn(0f, 1f))
                }
                AppAiMonitor.logSlowOcr(ctx, System.currentTimeMillis() - t0)
                if (inBmp !== bmp) inBmp.recycle(); boxCache[targetId] = boxes
                if (cur.id == targetId) { ocrBoxes = boxes; isScanning = false }
            }.addOnFailureListener { if (inBmp !== bmp) inBmp.recycle(); if (cur.id == targetId) isScanning = false }
        }
    }
    LaunchedEffect(cur.id, rawBmp, boxSize) {
        if (rawBmp != null && boxSize.width > 0 && boxSize.height > 0 && !boxCache.containsKey(cur.id) && !isScanning) {
            lastScanSignature = "1.00_0_0"
            runOcr(cur.id, rawBmp)
        }
    }
    LaunchedEffect(cur.id, zoom, pan, rawBmp, boxSize) {
        if (rawBmp == null || boxSize.width <= 0 || boxSize.height <= 0) return@LaunchedEffect
        if (zoom <= 1.05f && pan == Offset.Zero) return@LaunchedEffect
        val sig = String.format(Locale.US, "%.2f_%d_%d", zoom, pan.x.toInt(), pan.y.toInt())
        if (sig == lastScanSignature) return@LaunchedEffect
        delay(420L)
        if (!isScanning) {
            lastScanSignature = sig
            runOcr(cur.id, rawBmp)
        }
    }

    Dialog(onDismissRequest = {}, properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnBackPress = false, dismissOnClickOutside = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding()) {
                Row(Modifier.fillMaxWidth().background(Color(0xFF1B5E20)).padding(horizontal = 8.dp, vertical = 4.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    Text("Chưa xong ${idx + 1}/${pendingIds.size} • Đủ: $doneTotal/${items.size}", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp, modifier = Modifier.weight(1f))
                    Surface(onClick = { zoom = 1f; pan = Offset.Zero }, shape = RoundedCornerShape(50), color = Color(0xFF1565C0)) {
                        Row(Modifier.padding(horizontal = 8.dp, vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Search, null, tint = Color.White, modifier = Modifier.size(13.dp))
                            Spacer(Modifier.width(2.dp))
                            Text(String.format(Locale.US, "%.1fx", zoom), color = Color.White, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                    cur.photoPath?.takeIf { it.isNotBlank() }?.let { pp ->
                        IconButton(onClick = {
                            manualRotated = true
                            scope.launch(Dispatchers.IO) {
                                if (Ship32Store.rotateSavedPhoto90(pp)) {
                                    AppAiObserver.onRotate(ctx)
                                    withContext(Dispatchers.Main) { zoom = 1f; pan = Offset.Zero; lastScanSignature = ""; boxCache.remove(cur.id); ocrBoxes = emptyList(); imgVer++; onPhotoModified() }
                                }
                            }
                        }, modifier = Modifier.size(34.dp)) { Icon(Icons.Default.RotateRight, "Xoay", tint = Color.White, modifier = Modifier.size(20.dp)) }
                        IconButton(onClick = { saveCurrent(); showStamp = true }, modifier = Modifier.size(34.dp)) { Icon(Icons.Default.Edit, "Chèn chữ", tint = Color(0xFF69F0AE), modifier = Modifier.size(19.dp)) }
                    }
                    IconButton(onClick = { saveCurrent(); onDismiss() }, modifier = Modifier.size(34.dp)) { Icon(Icons.Default.Close, "Đóng", tint = Color.White) }
                }
                Box(Modifier.fillMaxWidth().weight(if (imeOpen) 0.48f else 0.56f).background(Color.Black).clipToBounds().onSizeChanged { boxSize = it }
                    .pointerInput(cur.id) {
                        detectTransformGestures { _, pc, zc, _ ->
                            val nz = (zoom * zc).coerceIn(1f, 5f); val mx = (nz - 1f) * boxSize.width * 0.6f; val my = (nz - 1f) * boxSize.height * 0.6f
                            zoom = nz; pan = if (nz <= 1f) Offset.Zero else Offset((pan.x + pc.x).coerceIn(-mx, mx), (pan.y + pc.y).coerceIn(-my, my))
                        }
                    }.pointerInput(cur.id, ocrBoxes, rawBmp, activeStep, zoom, pan, boxSize) {
                        detectTapGestures { tap ->
                            val b = rawBmp ?: return@detectTapGestures
                            if (ocrBoxes.isEmpty() || boxSize.width <= 0 || boxSize.height <= 0) return@detectTapGestures
                            val cx = boxSize.width / 2f; val cy = boxSize.height / 2f
                            val lx = (tap.x - cx - pan.x) / zoom + cx; val ly = (tap.y - cy - pan.y) / zoom + cy
                            val base = min(boxSize.width / b.width.toFloat(), boxSize.height / b.height.toFloat())
                            val dw = b.width * base; val dh = b.height * base
                            val nx = (lx - (boxSize.width - dw) / 2f) / dw; val ny = (ly - (boxSize.height - dh) / 2f) / dh
                            val pad = 0.012f / zoom
                            ocrBoxes.filter { nx in (it.left - pad)..(it.right + pad) && ny in (it.top - pad)..(it.bottom + pad) }
                                .minByOrNull { (it.right - it.left) * (it.bottom - it.top) }?.let { box ->
                                    val rawTxt = box.text.trim()
                                    if (activeStep == 0) {
                                        values[0] = MasterCatalog.normalizeCode(rawTxt)
                                        warnMsg = null
                                        if (values[1].isNotBlank()) completeAndNext() else activeStep = 1
                                    } else if (activeStep == 1) {
                                        val digitsOnly = rawTxt.replace(",", "").replace(".", "").filter { ch -> ch.isDigit() }
                                        values[1] = digitsOnly.ifBlank { rawTxt }
                                        warnMsg = null
                                        if (values[0].isNotBlank() && values[1].isNotBlank()) completeAndNext()
                                        else if (values[0].isBlank()) activeStep = 0
                                    } else {
                                        values[2] = if (values[2].isBlank()) rawTxt else "${values[2].trim()} $rawTxt"
                                        warnMsg = null
                                    }
                                }
                        }
                    }, contentAlignment = Alignment.Center) {
                    Box(Modifier.fillMaxSize().graphicsLayer(scaleX = zoom, scaleY = zoom, translationX = pan.x, translationY = pan.y)) {
                        when {
                            imgBmp != null && rawBmp?.isRecycled == false -> Image(bitmap = imgBmp, contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
                            !cur.photoPath.isNullOrBlank() -> CircularProgressIndicator(color = Color(0xFF00E676), modifier = Modifier.align(Alignment.Center))
                            else -> Text("Mục này không có ảnh", color = Color.LightGray, fontSize = 13.sp, modifier = Modifier.align(Alignment.Center))
                        }
                        val b = rawBmp
                        if (ocrBoxes.isNotEmpty() && b != null) Canvas(Modifier.fillMaxSize()) {
                            val base = min(size.width / b.width.toFloat(), size.height / b.height.toFloat())
                            val dw = b.width * base; val dh = b.height * base
                            val ox = (size.width - dw) / 2f; val oy = (size.height - dh) / 2f
                            val sw = (2.5f / zoom).coerceAtLeast(0.8f)
                            ocrBoxes.forEach { box ->
                                val picked = values.any { it.isNotBlank() && it == box.text }
                                val tl = Offset(ox + box.left * dw, oy + box.top * dh); val sz = Size((box.right - box.left) * dw, (box.bottom - box.top) * dh)
                                drawRect(if (picked) Color(0x6600E676) else Color(0x55FFEB3B), tl, sz)
                                drawRect(if (picked) Color(0xFF00E676) else Color(0xFFFFD600), tl, sz, style = Stroke(sw))
                            }
                        }
                    }
                }
                Column(Modifier.fillMaxWidth().weight(if (imeOpen) 0.52f else 0.44f).verticalScroll(rememberScrollState()).padding(horizontal = 10.dp, vertical = if (imeOpen) 2.dp else 6.dp), verticalArrangement = Arrangement.spacedBy(if (imeOpen) 3.dp else 7.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { AppAiObserver.onRescan(ctx, cur.id); runOcr() }, enabled = !isScanning && rawBmp != null, colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1565C0), contentColor = Color.White), contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)) {
                            if (isScanning) CircularProgressIndicator(Modifier.size(15.dp), strokeWidth = 2.dp, color = Color.White) else Icon(Icons.Default.DocumentScanner, null, Modifier.size(17.dp))
                            Spacer(Modifier.width(6.dp)); Text(if (isScanning) "Đang quét..." else "Quét lại", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        }
                        Text("Đang nhập: ${fieldHints[activeStep]}", color = Color(0xFF1565C0), fontWeight = FontWeight.SemiBold, fontSize = 12.5.sp)
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("Liệu bù", "Tờ BOM", "Dụng cụ - VPP").forEach { tag ->
                            AssistChip(onClick = {
                                if (values[2].isBlank()) values[2] = tag else if (!values[2].contains(tag)) values[2] = "${values[2].trim()} • $tag"
                                if (activeStep == 0 && values[0].isBlank()) values[0] = if (tag == "Tờ BOM") "BOM" else if (tag == "Dụng cụ - VPP") "VPP" else values[0]
                                warnMsg = null
                            }, label = { Text(tag, fontSize = 10.5.sp, maxLines = 1) })
                        }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        stepLabels.forEachIndexed { sIdx, label ->
                            FilterChip(selected = activeStep == sIdx, onClick = { activeStep = sIdx; warnMsg = null }, label = { Text(if (values[sIdx].isNotBlank()) "$label ✓" else label, fontSize = 11.5.sp, maxLines = 1) }, modifier = Modifier.weight(1f))
                        }
                    }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = values[activeStep],
                            onValueChange = { values[activeStep] = it; warnMsg = null },
                            label = { Text(fieldHints[activeStep]) },
                            singleLine = activeStep != 2,
                            maxLines = if (activeStep == 2) 2 else 1,
                            keyboardOptions = KeyboardOptions(
                                keyboardType = if (activeStep == 1) KeyboardType.Number else KeyboardType.Text,
                                imeAction = if (activeStep == 1 && hasCode) ImeAction.Done else ImeAction.Next
                            ),
                            keyboardActions = KeyboardActions(
                                onDone = { if (activeStep == 1 && hasCode && hasQty) completeAndNext() },
                                onNext = { activeStep = (activeStep + 1) % 3 }
                            ),
                            trailingIcon = { if (values[activeStep].isNotEmpty()) IconButton(onClick = { AppAiObserver.onClearField(ctx, cur.id); values[activeStep] = "" }) { Icon(Icons.Default.Clear, "Xóa", modifier = Modifier.size(18.dp)) } },
                            modifier = Modifier.weight(1f)
                        )
                        FilledTonalButton(onClick = { activeStep = (activeStep + 1) % 3; warnMsg = null }, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 14.dp)) { Text("Đổi ô ›", fontSize = 12.sp, fontWeight = FontWeight.Bold) }
                    }
                    if (activeStep == 1) {
                        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf("100", "200", "250", "500", "1000", "2000", "3000", "4000", "5000", "10000").forEach { qChip ->
                                AssistChip(
                                    onClick = {
                                        values[1] = qChip
                                        warnMsg = null
                                        if (values[0].isNotBlank()) completeAndNext() else activeStep = 0
                                    },
                                    label = { Text(qChip, fontSize = 11.sp, fontWeight = FontWeight.Bold) }
                                )
                            }
                        }
                    }
                    if (activeStep == 0 && values[0].length >= 2) {
                        val exact = MasterCatalog.find(ctx, values[0])
                        if (exact != null) Text(when (exact.status) { "HANG_32" -> "✓ Đúng Hàng 32" + (if (exact.group.isNotBlank()) " (${exact.group})" else ""); "DONG_AN" -> "⚠ CẢNH BÁO: Mã thuộc Kho Đồng An!"; else -> "? Mã đang chờ duyệt (AI Hỏi)" }, fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = when (exact.status) { "HANG_32" -> Color(0xFF2E7D32); "DONG_AN" -> Color(0xFFC62828); else -> Color(0xFFE65100) })
                        else { val sugs = MasterCatalog.suggest(ctx, values[0], 4); if (sugs.isNotEmpty()) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) { sugs.forEach { sg -> AssistChip(onClick = { values[0] = sg.code; warnMsg = null; if (values[1].isNotBlank()) completeAndNext() else activeStep = 1 }, label = { Text("${sg.code} (${if (sg.status == "DONG_AN") "ĐA" else if (sg.status == "HANG_32") "32" else "?"})", fontSize = 10.5.sp) }) } } }
                    }
                    warnMsg?.let { Text(it, fontSize = 12.sp, color = Color(0xFFD32F2F), fontWeight = FontWeight.Bold) }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { saveCurrent(); if (idx > 0) idx-- }, enabled = idx > 0, modifier = Modifier.weight(0.9f).height(42.dp)) { Icon(Icons.Default.ChevronLeft, null, Modifier.size(18.dp)); Text("Trước", fontSize = 12.5.sp, fontWeight = FontWeight.Bold) }
                        Button(onClick = {
                            when {
                                !hasCode -> { activeStep = 0; warnMsg = "Thiếu Mã hàng!" }
                                !hasQty -> { activeStep = 1; warnMsg = "Thiếu Số lượng!" }
                                else -> completeAndNext()
                            }
                        }, colors = ButtonDefaults.buttonColors(containerColor = if (canProceed) Color(0xFF1565C0) else Color(0xFF616161), contentColor = Color.White), modifier = Modifier.weight(1.3f).height(42.dp)) {
                            Text(when { !hasCode -> "Nhập Mã hàng *"; !hasQty -> "Nhập Số lượng *"; idx < pendingIds.lastIndex -> "Xong → Ảnh sau"; else -> "Lưu & Hoàn tất" }, fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }
    cur.photoPath?.takeIf { showStamp && it.isNotBlank() }?.let { sp ->
        PhotoStampPreviewDialog(path = sp, code = if (values[1].isNotBlank()) "${values[0].trim()} • SL: ${values[1].trim()}" else values[0].trim(), initialNote = "", skipLabel = "Hủy", onConfirm = { lines, xf, yf, note ->
            showStamp = false
            scope.launch(Dispatchers.IO) {
                PhotoStampHelper.ensurePortrait(sp); PhotoStampHelper.stampPhoto(sp, lines, xf, yf)
                withContext(Dispatchers.Main) { if (note.isNotBlank()) { values[2] = if (values[2].isBlank()) note.trim() else "${values[2].trim()}\n${note.trim()}"; saveCurrent() }; boxCache.remove(cur.id); ocrBoxes = emptyList(); imgVer++; onPhotoModified() }
            }
        }, onSkipStamp = { showStamp = false })
    }
}
