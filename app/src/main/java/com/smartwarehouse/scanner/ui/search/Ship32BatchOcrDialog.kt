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
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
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
    items: List<Ship32Item>,
    initialIndex: Int = 0,
    onUpdateItem: (Ship32Item) -> Unit,
    onAddExtraItem: ((Ship32Item) -> Unit)? = null,
    onPhotoModified: () -> Unit = {},
    onDismiss: () -> Unit
) {
    val pendingIds = remember { items.filter { !it.isDone() }.map { it.id } }
    if (pendingIds.isEmpty()) { LaunchedEffect(Unit) { onDismiss() }; return }
    val scope = rememberCoroutineScope()
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val keyboardCtrl = LocalSoftwareKeyboardController.current
    LaunchedEffect(Unit) { AppAiMonitor.logScreen("Gui32_OCR") }
    val imeOpen = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    var idx by remember { mutableIntStateOf(initialIndex.coerceIn(0, pendingIds.lastIndex)) }
    val cur = items.firstOrNull { it.id == pendingIds[idx.coerceIn(0, pendingIds.lastIndex)] } ?: run { LaunchedEffect(idx) { onDismiss() }; return }
    LaunchedEffect(cur.id) { AppAiObserver.onStartItem(cur.id) }

    var ocrEnabled by remember { mutableStateOf(cur.packType != PackType.MISC_HANDWRITTEN) }
    val values = remember(cur.id) { mutableStateListOf(cur.code, cur.qty, cur.note) }
    var packType by remember(cur.id) { mutableStateOf(cur.packType) }
    var boxNo by remember(cur.id) { mutableStateOf(cur.boxNo) }
    var freeTextQty by remember(cur.id) { mutableStateOf(cur.packType.isCustomDoc) }
    var extraAddedCount by remember(cur.id) { mutableIntStateOf(0) }
    var activeStep by remember(cur.id) { mutableIntStateOf(if (cur.code.isNotBlank() && cur.qty.isBlank() && !cur.packType.isCustomDoc) 1 else 0) }
    var zoom by remember(cur.id) { mutableFloatStateOf(1f) }
    var pan by remember(cur.id) { mutableStateOf(Offset.Zero) }
    var boxSize by remember(cur.id) { mutableStateOf(IntSize.Zero) }
    var imgVer by remember(cur.id) { mutableIntStateOf(0) }
    var manualRotated by remember(cur.id) { mutableStateOf(false) }
    var isScanning by remember(cur.id) { mutableStateOf(false) }
    var lastScanSignature by remember(cur.id) { mutableStateOf("") }
    var warnMsg by remember(cur.id) { mutableStateOf<String?>(null) }
    var showStamp by remember { mutableStateOf(false) }
    val boxCache = remember { mutableStateMapOf<String, List<OcrBox>>() }
    var ocrBoxes by remember(cur.id) { mutableStateOf(if (ocrEnabled) boxCache[cur.id].orEmpty() else emptyList()) }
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
    val isCustomDoc = packType.isCustomDoc
    val hasTitleOrCode = values[0].trim().isNotBlank()
    val hasQty = values[1].trim().isNotBlank()
    val canProceed = hasTitleOrCode && (isCustomDoc || hasQty || values[2].trim().isNotBlank())
    val doneTotal = items.count { it.isDone() } + extraAddedCount

    val stepLabels = remember(isCustomDoc) {
        if (isCustomDoc) listOf("1.Tên / Mã*", "2.SL / Trống", "3.Ghi chú")
        else listOf("1.Mã hàng*", "2.Số lượng", "3.Ghi chú")
    }
    val fieldHints = remember(isCustomDoc, packType) {
        if (isCustomDoc) listOf(
            when (packType) {
                PackType.BOM_SHEET -> "Tên đơn / Tờ BOM *"
                PackType.STATIONERY -> "Tên văn kiện / VPP *"
                else -> "Viết tay nội dung / Mã *"
            },
            "Số lượng (để trống hoặc ghi chú)",
            "Ghi chú thêm (số tờ 1..9, thùng...)"
        ) else listOf("Mã hàng *", "Số lượng (pcs) hoặc để trống", "Ghi chú thêm")
    }

    fun toggleOcr(enable: Boolean) {
        ocrEnabled = enable
        if (!enable) {
            ocrBoxes = emptyList()
            isScanning = false
        } else {
            val cached = boxCache[cur.id]
            if (cached != null) ocrBoxes = cached
        }
    }

    fun selectPackType(next: PackType) {
        packType = next
        freeTextQty = next.isCustomDoc
        warnMsg = null
        val curTitle = values[0].trim()
        val autoDefaults = setOf("Tờ BOM", "Văn kiện - Văn phòng phẩm", "Hàng tạp / Viết tay")
        when (next) {
            PackType.BOM_SHEET -> if (curTitle.isEmpty() || curTitle in autoDefaults) values[0] = "Tờ BOM"
            PackType.STATIONERY -> if (curTitle.isEmpty() || curTitle in autoDefaults) values[0] = "Văn kiện - Văn phòng phẩm"
            PackType.MISC_HANDWRITTEN -> {
                if (curTitle in autoDefaults) values[0] = ""
                toggleOcr(false)
            }
            else -> if (curTitle in autoDefaults) values[0] = ""
        }
    }

    fun buildCurrentSnapshot(markCompleted: Boolean): Ship32Item {
        val nc = values[0].trim()
        val nq = values[1].trim()
        val nn = values[2].trim()
        return cur.copy(
            code = nc,
            packType = packType,
            boxNo = boxNo.trim(),
            qty = nq,
            note = nn,
            completed = markCompleted || cur.completed
        )
    }

    fun saveCurrent(markCompleted: Boolean = false) {
        val snap = buildCurrentSnapshot(markCompleted)
        if (snap != cur) {
            onUpdateItem(snap)
        }
        if (snap.code.isNotBlank() && !snap.packType.isCustomDoc) {
            MasterCatalog.queueIfUnknown(ctx, snap.code, "Mã lạ gặp ở Gửi 32")
        }
    }

    fun completeAndNext() {
        if (!hasTitleOrCode) {
            activeStep = 0
            warnMsg = "Nhập Tên mục hoặc Mã hàng!"
            return
        }
        warnMsg = null
        AppAiObserver.onFinishItem(ctx, cur.id, values[1].trim())
        saveCurrent(markCompleted = true)
        if (idx < pendingIds.lastIndex) idx++ else onDismiss()
    }

    fun skipAndNext() {
        warnMsg = null
        saveCurrent(markCompleted = true)
        if (idx < pendingIds.lastIndex) idx++ else onDismiss()
    }

    fun commitExtraFromSamePhoto() {
        if (!hasTitleOrCode || onAddExtraItem == null) return
        val extra = Ship32Item(
            code = values[0].trim(),
            packType = packType,
            boxNo = boxNo.trim(),
            qty = values[1].trim(),
            note = values[2].trim(),
            photoPath = cur.photoPath,
            completed = true
        )
        onAddExtraItem(extra)
        if (extra.code.isNotBlank() && !extra.packType.isCustomDoc) {
            MasterCatalog.queueIfUnknown(ctx, extra.code, "Mã lạ gặp ở Gửi 32")
        }
        extraAddedCount++
        values[0] = ""
        values[1] = ""
        values[2] = ""
        activeStep = 0
        warnMsg = null
    }

    fun runOcr(targetId: String = cur.id, b: Bitmap? = rawBmp, forceRun: Boolean = false) {
        if (!forceRun && !ocrEnabled) return
        if (forceRun && !ocrEnabled) ocrEnabled = true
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
                if (cur.id == targetId) {
                    ocrBoxes = if (ocrEnabled) boxes else emptyList()
                    isScanning = false
                }
            }.addOnFailureListener { if (inBmp !== bmp) inBmp.recycle(); if (cur.id == targetId) isScanning = false }
        }
    }

    LaunchedEffect(cur.id, rawBmp, boxSize, ocrEnabled) {
        if (ocrEnabled && rawBmp != null && boxSize.width > 0 && boxSize.height > 0 && !boxCache.containsKey(cur.id) && !isScanning) {
            lastScanSignature = "1.00_0_0"
            runOcr(cur.id, rawBmp)
        }
    }
    LaunchedEffect(cur.id, zoom, pan, rawBmp, boxSize, ocrEnabled) {
        if (!ocrEnabled || rawBmp == null || boxSize.width <= 0 || boxSize.height <= 0) return@LaunchedEffect
        if (zoom <= 1.05f && pan == Offset.Zero) return@LaunchedEffect
        val sig = String.format(Locale.US, "%.2f_%d_%d", zoom, pan.x.toInt(), pan.y.toInt())
        if (sig == lastScanSignature) return@LaunchedEffect
        delay(420L)
        if (!isScanning && ocrEnabled) {
            lastScanSignature = sig
            runOcr(cur.id, rawBmp)
        }
    }

    Dialog(onDismissRequest = {}, properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnBackPress = false, dismissOnClickOutside = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding()) {
                // Thanh tiêu đề trên cùng
                Row(Modifier.fillMaxWidth().background(Color(0xFF1B5E20)).padding(horizontal = 8.dp, vertical = 4.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    Text("Ảnh ${idx + 1}/${pendingIds.size} • Xong: $doneTotal", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 12.5.sp, modifier = Modifier.weight(1f))
                    Surface(
                        onClick = { skipAndNext() },
                        shape = RoundedCornerShape(50),
                        color = Color(0xFFFF8F00)
                    ) {
                        Row(Modifier.padding(horizontal = 8.dp, vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("Bỏ qua ›", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold)
                        }
                    }
                    Spacer(Modifier.width(4.dp))
                    Surface(
                        onClick = { toggleOcr(!ocrEnabled) },
                        shape = RoundedCornerShape(50),
                        color = if (ocrEnabled) Color(0xFF2E7D32) else Color(0xFFD32F2F)
                    ) {
                        Row(Modifier.padding(horizontal = 8.dp, vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(if (ocrEnabled) Icons.Default.DocumentScanner else Icons.Default.VisibilityOff, null, tint = Color.White, modifier = Modifier.size(13.dp))
                            Spacer(Modifier.width(3.dp))
                            Text(if (ocrEnabled) "OCR: BẬT" else "OCR: TẮT", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                    Spacer(Modifier.width(4.dp))
                    Surface(onClick = { zoom = 1f; pan = Offset.Zero }, shape = RoundedCornerShape(50), color = Color(0xFF1565C0)) {
                        Row(Modifier.padding(horizontal = 7.dp, vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Search, null, tint = Color.White, modifier = Modifier.size(13.dp))
                            Spacer(Modifier.width(2.dp))
                            Text(String.format(Locale.US, "%.1fx", zoom), color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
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
                        }, modifier = Modifier.size(32.dp)) { Icon(Icons.Default.RotateRight, "Xoay", tint = Color.White, modifier = Modifier.size(19.dp)) }
                        IconButton(onClick = { saveCurrent(false); showStamp = true }, modifier = Modifier.size(32.dp)) { Icon(Icons.Default.Edit, "Nốt lên ảnh", tint = Color(0xFF69F0AE), modifier = Modifier.size(18.dp)) }
                    }
                    IconButton(onClick = { saveCurrent(false); onDismiss() }, modifier = Modifier.size(32.dp)) { Icon(Icons.Default.Close, "Đóng", tint = Color.White) }
                }

                // Khung ảnh: ưu tiên tỷ lệ lớn hơn (0.58f) ngay cả khi mở bàn phím để nhìn rõ chữ viết tay
                Box(Modifier.fillMaxWidth().weight(if (imeOpen) 0.58f else 0.50f).background(Color.Black).clipToBounds().onSizeChanged { boxSize = it }
                    .pointerInput(cur.id) {
                        detectTransformGestures { _, pc, zc, _ ->
                            val nz = (zoom * zc).coerceIn(1f, 5f); val mx = (nz - 1f) * boxSize.width * 0.6f; val my = (nz - 1f) * boxSize.height * 0.6f
                            zoom = nz; pan = if (nz <= 1f) Offset.Zero else Offset((pan.x + pc.x).coerceIn(-mx, mx), (pan.y + pc.y).coerceIn(-my, my))
                        }
                    }.pointerInput(cur.id, ocrBoxes, rawBmp, activeStep, zoom, pan, boxSize, isCustomDoc, ocrEnabled) {
                        detectTapGestures { tap ->
                            if (!ocrEnabled) return@detectTapGestures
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
                                        values[0] = if (isCustomDoc) rawTxt else MasterCatalog.normalizeCode(rawTxt)
                                        warnMsg = null
                                        if (!isCustomDoc && values[1].isNotBlank()) completeAndNext() else activeStep = 1
                                    } else if (activeStep == 1) {
                                        if (freeTextQty) {
                                            values[1] = if (values[1].isBlank()) rawTxt else "${values[1].trim()} $rawTxt"
                                        } else {
                                            val digitsOnly = rawTxt.replace(",", "").replace(".", "").filter { ch -> ch.isDigit() }
                                            values[1] = digitsOnly.ifBlank { rawTxt }
                                            if (values[0].isNotBlank() && values[1].isNotBlank()) {
                                                completeAndNext()
                                                return@detectTapGestures
                                            }
                                        }
                                        warnMsg = null
                                        if (values[0].isBlank()) activeStep = 0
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
                        if (ocrEnabled && ocrBoxes.isNotEmpty() && b != null) Canvas(Modifier.fillMaxSize()) {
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
                    // Nút nổi góc ảnh khi bật bàn phím để ẩn phím / soi ảnh to 1 chạm
                    if (imeOpen) {
                        Surface(
                            onClick = { keyboardCtrl?.hide() },
                            shape = RoundedCornerShape(50),
                            color = Color(0xCC000000),
                            border = BorderStroke(1.dp, Color(0x88FFFFFF)),
                            modifier = Modifier.align(Alignment.BottomEnd).padding(6.dp)
                        ) {
                            Row(Modifier.padding(horizontal = 9.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.KeyboardHide, null, tint = Color(0xFF69F0AE), modifier = Modifier.size(15.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Ẩn phím", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }

                // Khu vực nhập liệu phía dưới (tự thu gọn khi mở bàn phím để chừa tối đa diện tích cho ảnh)
                Column(
                    Modifier.fillMaxWidth()
                        .weight(if (imeOpen) 0.42f else 0.50f)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 10.dp, vertical = if (imeOpen) 3.dp else 6.dp),
                    verticalArrangement = Arrangement.spacedBy(if (imeOpen) 4.dp else 6.dp)
                ) {
                    if (!imeOpen) {
                        // Thanh công cụ OCR: Quét lại + Nút Tắt/Bật OCR + Nốt lên ảnh
                        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Button(
                                onClick = { AppAiObserver.onRescan(ctx, cur.id); runOcr(forceRun = true) },
                                enabled = !isScanning && rawBmp != null,
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1565C0), contentColor = Color.White),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 5.dp)
                            ) {
                                if (isScanning) CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp, color = Color.White) else Icon(Icons.Default.DocumentScanner, null, Modifier.size(15.dp))
                                Spacer(Modifier.width(4.dp)); Text(if (isScanning) "Đang quét..." else "Quét lại", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                            }
                            OutlinedButton(
                                onClick = { toggleOcr(!ocrEnabled) },
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = if (ocrEnabled) Color(0xFFC62828) else Color(0xFF2E7D32)),
                                border = BorderStroke(1.dp, if (ocrEnabled) Color(0xFFC62828) else Color(0xFF2E7D32)),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 5.dp)
                            ) {
                                Icon(if (ocrEnabled) Icons.Default.VisibilityOff else Icons.Default.Visibility, null, Modifier.size(15.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(if (ocrEnabled) "Tắt OCR" else "Bật OCR", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                            }
                            if (!cur.photoPath.isNullOrBlank()) {
                                FilledTonalButton(
                                    onClick = { saveCurrent(false); showStamp = true },
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 5.dp)
                                ) {
                                    Icon(Icons.Default.Edit, null, Modifier.size(15.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Nốt ảnh (1..9)", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                }
                            }
                        }
                    }

                    // Phân loại nhanh: chạm Viết tay / Tạp tự động tắt OCR để nhập tay mượt
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        listOf(
                            PackType.FULL_BOX to "Hàng 32",
                            PackType.LOOSE to "Liệu lẻ",
                            PackType.BOM_SHEET to "Tờ BOM",
                            PackType.STATIONERY to "Văn kiện - VPP",
                            PackType.MISC_HANDWRITTEN to "Viết tay / Tạp"
                        ).forEach { (pt, lbl) ->
                            FilterChip(
                                selected = packType == pt,
                                onClick = { selectPackType(pt) },
                                label = { Text(lbl, fontSize = 11.sp, fontWeight = if (packType == pt) FontWeight.Bold else FontWeight.Normal) }
                            )
                        }
                    }

                    // 3 bước nhập liệu
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        stepLabels.forEachIndexed { sIdx, label ->
                            val filled = values[sIdx].isNotBlank()
                            FilterChip(
                                selected = activeStep == sIdx,
                                onClick = { activeStep = sIdx; warnMsg = null },
                                label = { Text(if (filled) "$label ✓" else label, fontSize = 11.sp, maxLines = 1) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }

                    // Ô nhập liệu chính + nút chuyển ô / lưu nhanh ngay trên hàng
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedTextField(
                            value = values[activeStep],
                            onValueChange = { values[activeStep] = it; warnMsg = null },
                            label = { Text(fieldHints[activeStep], fontSize = 11.5.sp) },
                            singleLine = activeStep != 2,
                            maxLines = if (activeStep == 2) 2 else 1,
                            keyboardOptions = KeyboardOptions(
                                keyboardType = if (activeStep == 1 && !freeTextQty) KeyboardType.Number else KeyboardType.Text,
                                imeAction = if (activeStep == 1 && hasTitleOrCode) ImeAction.Done else ImeAction.Next
                            ),
                            keyboardActions = KeyboardActions(
                                onDone = { if (activeStep == 1 && hasTitleOrCode) completeAndNext() },
                                onNext = { activeStep = (activeStep + 1) % 3 }
                            ),
                            trailingIcon = {
                                if (values[activeStep].isNotEmpty()) {
                                    IconButton(onClick = { AppAiObserver.onClearField(ctx, cur.id); values[activeStep] = "" }) {
                                        Icon(Icons.Default.Clear, "Xóa", modifier = Modifier.size(18.dp))
                                    }
                                }
                            },
                            modifier = Modifier.weight(1f)
                        )
                        if (activeStep == 1) {
                            OutlinedButton(
                                onClick = { freeTextQty = !freeTextQty },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 12.dp)
                            ) {
                                Text(if (freeTextQty) "ABC" else "123", fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                        FilledTonalButton(
                            onClick = { activeStep = (activeStep + 1) % 3; warnMsg = null },
                            contentPadding = PaddingValues(horizontal = 9.dp, vertical = 12.dp)
                        ) { Text("Đổi ô ›", fontSize = 11.5.sp, fontWeight = FontWeight.Bold) }
                        if (imeOpen && canProceed) {
                            Button(
                                onClick = { completeAndNext() },
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1565C0), contentColor = Color.White),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 12.dp)
                            ) { Text("Xong ›", fontSize = 11.5.sp, fontWeight = FontWeight.Bold) }
                        }
                    }

                    if (!imeOpen && packType == PackType.LOOSE) {
                        OutlinedTextField(
                            value = boxNo,
                            onValueChange = { boxNo = it },
                            label = { Text("Số thùng ghi bên ngoài (tùy chọn)", fontSize = 11.5.sp) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    if (activeStep == 1) {
                        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            AssistChip(
                                onClick = {
                                    values[1] = ""
                                    warnMsg = null
                                    if (hasTitleOrCode) completeAndNext() else activeStep = 0
                                },
                                label = { Text("Để trống SL ›", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Color(0xFF1565C0)) }
                            )
                            listOf("100", "200", "250", "500", "1000", "2000", "3000", "4000", "5000", "10000").forEach { qChip ->
                                AssistChip(
                                    onClick = {
                                        values[1] = qChip
                                        warnMsg = null
                                        if (hasTitleOrCode) completeAndNext() else activeStep = 0
                                    },
                                    label = { Text(qChip, fontSize = 11.sp, fontWeight = FontWeight.Bold) }
                                )
                            }
                        }
                    }

                    if (activeStep == 2) {
                        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            listOf("Tờ 1→9", "Liệu bù", "Thùng viết tay", "Hàng tạp gửi 32", "Văn kiện Đồng Nai").forEach { noteChip ->
                                AssistChip(
                                    onClick = {
                                        values[2] = if (values[2].isBlank()) noteChip else "${values[2].trim()} • $noteChip"
                                        warnMsg = null
                                    },
                                    label = { Text(noteChip, fontSize = 11.sp) }
                                )
                            }
                        }
                    }

                    if (activeStep == 0 && !isCustomDoc && values[0].length >= 2) {
                        CatalogStatusBanner(rawCode = values[0])
                        val exact = MasterCatalog.find(ctx, values[0])
                        if (exact == null) {
                            val sugs = MasterCatalog.suggest(ctx, values[0], 4)
                            if (sugs.isNotEmpty()) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                sugs.forEach { sg ->
                                    AssistChip(
                                        onClick = { values[0] = sg.code; warnMsg = null; if (values[1].isNotBlank()) completeAndNext() else activeStep = 1 },
                                        label = { Text("${sg.code} (${if (sg.status == "DONG_AN") "ĐA" else if (sg.status == "HANG_32") "32" else "?"})", fontSize = 10.5.sp) }
                                    )
                                }
                            }
                        }
                    }

                    warnMsg?.let { Text(it, fontSize = 12.sp, color = Color(0xFFD32F2F), fontWeight = FontWeight.Bold) }

                    if (!imeOpen) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            OutlinedButton(
                                onClick = { saveCurrent(false); if (idx > 0) idx-- },
                                enabled = idx > 0,
                                contentPadding = PaddingValues(horizontal = 8.dp),
                                modifier = Modifier.weight(0.75f).height(42.dp)
                            ) {
                                Icon(Icons.Default.ChevronLeft, null, Modifier.size(18.dp))
                                Text("Trước", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                            if (hasTitleOrCode && onAddExtraItem != null) {
                                OutlinedButton(
                                    onClick = { commitExtraFromSamePhoto() },
                                    contentPadding = PaddingValues(horizontal = 8.dp),
                                    modifier = Modifier.weight(0.95f).height(42.dp)
                                ) {
                                    Text("+ Thêm mã", fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                                }
                            } else {
                                OutlinedButton(
                                    onClick = { skipAndNext() },
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFFE65100)),
                                    border = BorderStroke(1.dp, Color(0xFFE65100)),
                                    contentPadding = PaddingValues(horizontal = 8.dp),
                                    modifier = Modifier.weight(0.95f).height(42.dp)
                                ) {
                                    Text("Bỏ qua ›", fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                                }
                            }
                            Button(
                                onClick = { completeAndNext() },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (canProceed) Color(0xFF1565C0) else Color(0xFF616161),
                                    contentColor = Color.White
                                ),
                                contentPadding = PaddingValues(horizontal = 10.dp),
                                modifier = Modifier.weight(1.25f).height(42.dp)
                            ) {
                                Text(
                                    when {
                                        !hasTitleOrCode -> "Nhập Tên/Mã *"
                                        idx < pendingIds.lastIndex -> "Xong → Ảnh sau"
                                        else -> "Lưu & Hoàn tất"
                                    },
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    cur.photoPath?.takeIf { showStamp && it.isNotBlank() }?.let { sp ->
        val stampHeader = buildList {
            if (values[0].isNotBlank()) add(values[0].trim())
            if (values[1].isNotBlank()) add("SL: ${values[1].trim()}")
        }.joinToString(" • ").ifBlank { packType.label }
        PhotoStampPreviewDialog(
            path = sp,
            code = stampHeader,
            initialNote = values[2],
            skipLabel = "Hủy",
            onConfirm = { lines, xf, yf, stampedNote ->
                showStamp = false
                scope.launch(Dispatchers.IO) {
                    PhotoStampHelper.ensurePortrait(sp)
                    PhotoStampHelper.stampPhoto(sp, lines, xf, yf)
                    withContext(Dispatchers.Main) {
                        if (stampedNote.isNotBlank()) {
                            values[2] = stampedNote.trim()
                        }
                        saveCurrent(false)
                        boxCache.remove(cur.id)
                        ocrBoxes = emptyList()
                        imgVer++
                        onPhotoModified()
                    }
                }
            },
            onSkipStamp = { showStamp = false }
        )
    }
}
