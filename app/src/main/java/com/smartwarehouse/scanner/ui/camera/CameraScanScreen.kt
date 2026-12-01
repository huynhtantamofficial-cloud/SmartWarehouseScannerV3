package com.smartwarehouse.scanner.ui.camera

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.MotionEvent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.*
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import java.text.SimpleDateFormat
import java.util.*
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

@Composable
fun CameraScanScreen(onBack: () -> Unit, viewModel: CameraViewModel = hiltViewModel()) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val searchSession by viewModel.searchSession.collectAsStateWithLifecycle()

    var hasPermission by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { hasPermission = it }
    LaunchedEffect(Unit) { if (!hasPermission) permissionLauncher.launch(Manifest.permission.CAMERA) }

    var flashGreen by remember { mutableStateOf(false) }
    var showSearchChecklist by remember { mutableStateOf(false) }
    var focusRingPoint by remember { mutableStateOf<Offset?>(null) }
    val toneGen = remember { runCatching { ToneGenerator(AudioManager.STREAM_NOTIFICATION, 100) }.getOrNull() }
    DisposableEffect(Unit) { onDispose { runCatching { toneGen?.release() } } }

    LaunchedEffect(focusRingPoint) { if (focusRingPoint != null) { delay(1100L); focusRingPoint = null } }
    LaunchedEffect(uiState.scanBeepTick) {
        if (uiState.scanBeepTick > 0) { runCatching { toneGen?.startTone(ToneGenerator.TONE_PROP_BEEP, 140) }; triggerHaptic(context, 0) }
    }
    LaunchedEffect(uiState.scanTargetHitTick) {
        if (uiState.scanTargetHitTick > 0) { delay(180L); runCatching { toneGen?.startTone(ToneGenerator.TONE_PROP_ACK, 300) }; triggerHaptic(context, 2) }
    }
    LaunchedEffect(uiState.scanSuccessTick) {
        if (uiState.scanSuccessTick > 0) { flashGreen = true; delay(700L); flashGreen = false }
    }
    LaunchedEffect(uiState.scanDuplicateTick) {
        if (uiState.scanDuplicateTick > 0) { runCatching { toneGen?.startTone(ToneGenerator.TONE_PROP_NACK, 260) }; triggerHaptic(context, 1) }
    }
    val galleryLauncher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            scope.launch(Dispatchers.Default) {
                runCatching {
                    val img = InputImage.fromFilePath(context, uri)
                    val zh = TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())
                    val en = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
                    val bc = BarcodeScanning.getClient()
                    val zhText = runCatching { zh.process(img).await().text }.getOrDefault("")
                    val enText = runCatching { en.process(img).await().text }.getOrDefault("")
                    val barcode = runCatching { bc.process(img).await().firstOrNull()?.rawValue.orEmpty() }.getOrDefault("")
                    zh.close(); en.close(); bc.close()
                    val merged = (zhText.lines() + enText.lines()).map { it.trim() }.filter { it.isNotEmpty() }.distinct().joinToString("\n")
                    viewModel.onGalleryImageScanned(merged, barcode, uri)
                }.onFailure { viewModel.onCaptureError("Lỗi đọc ảnh thư viện: ${it.localizedMessage}") }
            }
        }
    }

    if (!hasPermission) {
        Box(Modifier.fillMaxSize(), Alignment.Center) {
            Button(onClick = { permissionLauncher.launch(Manifest.permission.CAMERA) }) { Text("Cấp quyền Camera") }
        }
        return
    }

    val cameraExecutor = remember { Executors.newSingleThreadExecutor() }
    var torchOn by remember { mutableStateOf(false) }
    var boundCamera by remember { mutableStateOf<Camera?>(null) }
    var imageCaptureRef by remember { mutableStateOf<ImageCapture?>(null) }

    DisposableEffect(Unit) { onDispose { cameraExecutor.shutdown() } }

    val frameColor by animateColorAsState(
        targetValue = when {
            uiState.status == ScanStatus.TARGET_FOUND || flashGreen -> Color(0xFF00E676)
            uiState.status == ScanStatus.DUPLICATE_CONFLICT || uiState.duplicateConflict != null -> Color(0xFFFF1744)
            uiState.isBusy -> Color(0xFFFFD600)
            else -> Color.White
        },
        label = "frameColor"
    )

    Box(Modifier.fillMaxSize()) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                val previewView = PreviewView(ctx).apply {
                    scaleType = PreviewView.ScaleType.FILL_CENTER
                    setOnTouchListener { v, event ->
                        if (event.action == MotionEvent.ACTION_UP) {
                            focusRingPoint = Offset(event.x, event.y)
                            val pt = meteringPointFactory.createPoint(event.x, event.y)
                            val act = FocusMeteringAction.Builder(pt, FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE)
                                .setAutoCancelDuration(4, TimeUnit.SECONDS).build()
                            boundCamera?.cameraControl?.startFocusAndMetering(act)
                            v.performClick()
                        }
                        true
                    }
                }
                ProcessCameraProvider.getInstance(ctx).also { future ->
                    future.addListener({
                        val provider = future.get()
                        val preview = Preview.Builder().build().also { it.surfaceProvider = previewView.surfaceProvider }
                        val capture = ImageCapture.Builder().setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY).build()
                        imageCaptureRef = capture
                        provider.unbindAll()
                        val cam = provider.bindToLifecycle(lifecycleOwner, CameraSelector.DEFAULT_BACK_CAMERA, preview, capture)
                        boundCamera = cam
                        previewView.post {
                            if (previewView.width > 0 && previewView.height > 0) {
                                val pt = previewView.meteringPointFactory.createPoint(previewView.width * 0.5f, previewView.height * 0.43f)
                                val act = FocusMeteringAction.Builder(pt, FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE)
                                    .setAutoCancelDuration(3, TimeUnit.SECONDS).build()
                                cam.cameraControl.startFocusAndMetering(act)
                            }
                        }
                    }, ContextCompat.getMainExecutor(ctx))
                }
                previewView
            }
        )
        Canvas(
            modifier = Modifier.fillMaxSize().graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
        ) {
            drawRect(Color.Black.copy(alpha = 0.52f))
            val boxLeft = size.width * 0.06f
            val boxTop = size.height * 0.22f
            val boxWidth = size.width * 0.88f
            val boxHeight = size.height * 0.42f
            val corner = 18.dp.toPx()

            drawRoundRect(Color.Transparent, Offset(boxLeft, boxTop), Size(boxWidth, boxHeight), CornerRadius(corner, corner), blendMode = BlendMode.Clear)
            drawRoundRect(frameColor.copy(alpha = 0.65f), Offset(boxLeft, boxTop), Size(boxWidth, boxHeight), CornerRadius(corner, corner), style = Stroke(2.5.dp.toPx()))

            val bracketLen = 28.dp.toPx()
            val strokeW = 4.5.dp.toPx()
            val right = boxLeft + boxWidth
            val bottom = boxTop + boxHeight

            drawLine(frameColor, Offset(boxLeft, boxTop + bracketLen), Offset(boxLeft, boxTop), strokeW, StrokeCap.Round)
            drawLine(frameColor, Offset(boxLeft, boxTop), Offset(boxLeft + bracketLen, boxTop), strokeW, StrokeCap.Round)
            drawLine(frameColor, Offset(right - bracketLen, boxTop), Offset(right, boxTop), strokeW, StrokeCap.Round)
            drawLine(frameColor, Offset(right, boxTop), Offset(right, boxTop + bracketLen), strokeW, StrokeCap.Round)
            drawLine(frameColor, Offset(boxLeft, bottom - bracketLen), Offset(boxLeft, bottom), strokeW, StrokeCap.Round)
            drawLine(frameColor, Offset(boxLeft, bottom), Offset(boxLeft + bracketLen, bottom), strokeW, StrokeCap.Round)
            drawLine(frameColor, Offset(right - bracketLen, bottom), Offset(right, bottom), strokeW, StrokeCap.Round)
            drawLine(frameColor, Offset(right, bottom - bracketLen), Offset(right, bottom), strokeW, StrokeCap.Round)

            focusRingPoint?.let { pt ->
                drawCircle(Color(0xFF00E676), radius = 34.dp.toPx(), center = pt, style = Stroke(2.5.dp.toPx()))
            }
        }

        Column(
            modifier = Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                FilledTonalIconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Quay lại") }
                Surface(shape = RoundedCornerShape(20.dp), color = Color.Black.copy(alpha = 0.68f)) {
                    val zoneLabel = uiState.currentZoneName.ifBlank { "Kho" }
                    Text("$zoneLabel • Đã chụp: ${uiState.sessionCount}", color = Color.White, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilledTonalIconButton(onClick = { galleryLauncher.launch("image/*") }) { Icon(Icons.Default.PhotoLibrary, "Thư viện") }
                    FilledTonalIconButton(onClick = { torchOn = !torchOn; boundCamera?.cameraControl?.enableTorch(torchOn) }) {
                        Icon(if (torchOn) Icons.Default.FlashOn else Icons.Default.FlashOff, "Flash")
                    }
                }
            }

            if (searchSession.isActive) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = Color(0xFF1B5E20).copy(alpha = 0.9f),
                    modifier = Modifier.fillMaxWidth().clickable { showSearchChecklist = true }
                ) {
                    Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                        Text(
                            "List cần tìm: Đã có ${searchSession.foundCount}/${searchSession.totalCount} mã (Bấm xem)",
                            color = Color.White,
                            fontWeight = FontWeight.SemiBold,
                            style = MaterialTheme.typography.labelLarge
                        )
                        Icon(Icons.Default.Checklist, null, tint = Color.White, modifier = Modifier.size(18.dp))
                    }
                }
            }
        }
        Column(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(16.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (uiState.targetHitBanner.isNotBlank()) {
                Surface(shape = RoundedCornerShape(12.dp), color = Color(0xFF00C853)) {
                    Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.CheckCircle, null, tint = Color.White)
                        Spacer(Modifier.width(8.dp))
                        Text(uiState.targetHitBanner, color = Color.White, fontWeight = FontWeight.ExtraBold)
                    }
                }
            }

            val badgeColor = when {
                uiState.status == ScanStatus.DUPLICATE_CONFLICT || uiState.status == ScanStatus.ERROR -> Color(0xFFC62828)
                uiState.status == ScanStatus.TARGET_FOUND || flashGreen || uiState.status == ScanStatus.SAVED -> Color(0xFF2E7D32)
                uiState.isBusy -> Color(0xFFEF6C00)
                else -> Color(0xFF1565C0)
            }
            Surface(shape = RoundedCornerShape(12.dp), color = badgeColor.copy(alpha = 0.94f)) {
                Column(Modifier.fillMaxWidth().padding(12.dp)) {
                    Text(uiState.statusMessage, color = Color.White, fontWeight = FontWeight.Bold)
                    if (uiState.stockBadgeText.isNotBlank()) {
                        Text(uiState.stockBadgeText, color = Color.White.copy(alpha = 0.92f), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }

            uiState.lastSavedCarton?.let { c ->
                Card(Modifier.fillMaxWidth()) {
                    Row(Modifier.padding(10.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Mã: ${c.materialCode.ifBlank { c.code.ifBlank { c.barcodeValue.ifBlank { "Raw OCR" } } }}", fontWeight = FontWeight.Bold)
                            if (c.quantity.isNotBlank() || c.lotNumber.isNotBlank()) Text("SL: ${c.quantity} - Lot: ${c.lotNumber}", style = MaterialTheme.typography.bodySmall)
                        }
                        TextButton(onClick = viewModel::undoLastCarton) { Text("Xóa nhầm", color = MaterialTheme.colorScheme.error) }
                    }
                }
            }

            Button(
                onClick = {
                    val cap = imageCaptureRef ?: return@Button
                    captureCroppedPhoto(cap, cameraExecutor, viewModel::onPhotoCaptured, viewModel::onCaptureError)
                },
                enabled = !uiState.isBusy,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth().height(60.dp)
            ) {
                Icon(Icons.Default.CameraAlt, null, modifier = Modifier.size(26.dp))
                Spacer(Modifier.width(10.dp))
                Text(if (uiState.isBusy) "ĐANG XỬ LÝ TEM..." else "CHỤP & QUÉT TEM", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            }
        }
    }

    if (showSearchChecklist) {
        AlertDialog(
            onDismissRequest = { showSearchChecklist = false },
            title = { Text("Tiến độ List tìm (${searchSession.foundCount}/${searchSession.totalCount})") },
            text = {
                LazyColumn(Modifier.heightIn(max = 320.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(searchSession.items, key = { it.code }) { item ->
                        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                            Text(item.code, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                            Text(
                                if (item.found) "ĐÃ CÓ (${item.foundZoneName})" else "Chưa thấy",
                                color = if (item.found) Color(0xFF2E7D32) else MaterialTheme.colorScheme.onSurfaceVariant,
                                fontWeight = if (item.found) FontWeight.Bold else FontWeight.Normal,
                                style = MaterialTheme.typography.labelMedium
                            )
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showSearchChecklist = false }) { Text("Đóng") } }
        )
    }

    uiState.duplicateConflict?.let { conflict ->
        val ex = conflict.existingCarton
        val fmt = remember { SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault()) }
        val displayCode = ex.materialCode.ifBlank { ex.code.ifBlank { ex.barcodeValue.ifBlank { "Không rõ mã" } } }

        AlertDialog(
            onDismissRequest = viewModel::skipDuplicateCarton,
            icon = { Icon(Icons.Default.Warning, null, tint = Color(0xFFD32F2F)) },
            title = { Text("Cảnh báo: Tem đã từng quét!", color = Color(0xFFD32F2F), fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Surface(shape = RoundedCornerShape(8.dp), color = Color(0xFFFFEBEE), modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(10.dp)) {
                            Text("Tồn kho hiện tại của mã này:", fontWeight = FontWeight.Bold, color = Color(0xFFB71C1C), style = MaterialTheme.typography.labelLarge)
                            Text("• Đang lưu: ${conflict.inStockCount} thùng | Đã xuất: ${conflict.exportedCount} thùng", color = Color(0xFFB71C1C), style = MaterialTheme.typography.bodySmall)
                            if (conflict.zonesSummary.isNotBlank()) Text("• Vị trí: ${conflict.zonesSummary}", color = Color(0xFFB71C1C), style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    Text("Bản đang có trong hệ thống:", fontWeight = FontWeight.SemiBold)
                    Text("• Mã: $displayCode", style = MaterialTheme.typography.bodySmall)
                    Text("• Vị trí: ${conflict.existingZoneName} (${if (ex.status == "IN_STOCK") "Đang lưu" else "Đã xuất"})", style = MaterialTheme.typography.bodySmall)
                    if (ex.quantity.isNotBlank()) Text("• Số lượng: ${ex.quantity}", style = MaterialTheme.typography.bodySmall)
                    if (ex.poNumber.isNotBlank()) Text("• PO / Pack: ${ex.poNumber}", style = MaterialTheme.typography.bodySmall)
                    if (ex.lotNumber.isNotBlank()) Text("• Lot: ${ex.lotNumber}", style = MaterialTheme.typography.bodySmall)
                    Text("• Quét lúc: ${fmt.format(Date(ex.importedAt))}", style = MaterialTheme.typography.labelSmall)
                    HorizontalDivider(Modifier.padding(vertical = 4.dp))
                    Text("Bạn có muốn thêm thùng này vào kho nữa không?", fontWeight = FontWeight.Medium)
                }
            },
            confirmButton = {
                Button(onClick = viewModel::skipDuplicateCarton, colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFD32F2F))) { Text("Bỏ qua (Không thêm)") }
            },
            dismissButton = { OutlinedButton(onClick = viewModel::confirmAddDuplicateAnyway) { Text("Vẫn thêm vào kho") } }
        )
    }
}

private fun captureCroppedPhoto(
    imageCapture: ImageCapture, executor: Executor, onCaptured: (Bitmap) -> Unit, onError: (String) -> Unit
) {
    imageCapture.takePicture(executor, object : ImageCapture.OnImageCapturedCallback() {
        override fun onCaptureSuccess(image: ImageProxy) {
            try {
                val buffer = image.planes[0].buffer
                val bytes = ByteArray(buffer.remaining())
                buffer.get(bytes)
                val rawBmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                if (rawBmp == null) { onError("Không giải mã được ảnh"); return }
                val rot = image.imageInfo.rotationDegrees
                val upright = if (rot == 0) rawBmp else {
                    val m = Matrix().apply { postRotate(rot.toFloat()) }
                    val r = Bitmap.createBitmap(rawBmp, 0, 0, rawBmp.width, rawBmp.height, m, true)
                    if (r !== rawBmp) rawBmp.recycle()
                    r
                }
                val left = (upright.width * 0.04f).toInt().coerceAtLeast(0)
                val top = (upright.height * 0.20f).toInt().coerceAtLeast(0)
                val cropW = (upright.width * 0.92f).toInt().coerceAtMost(upright.width - left).coerceAtLeast(1)
                val cropH = (upright.height * 0.45f).toInt().coerceAtMost(upright.height - top).coerceAtLeast(1)
                val cropped = Bitmap.createBitmap(upright, left, top, cropW, cropH)
                if (cropped !== upright) upright.recycle()
                onCaptured(cropped)
            } catch (t: Throwable) {
                onError("Lỗi xử lý ảnh chụp: ${t.localizedMessage}")
            } finally {
                image.close()
            }
        }
        override fun onError(exception: ImageCaptureException) { onError("Lỗi chụp ảnh: ${exception.message}") }
    })
}

private fun triggerHaptic(context: Context, mode: Int) {
    runCatching {
        val pattern = when (mode) {
            2 -> longArrayOf(0, 100, 70, 100, 70, 220)
            1 -> longArrayOf(0, 120, 80, 160)
            else -> longArrayOf(0, 75)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val vm = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
            vm?.defaultVibrator?.vibrate(VibrationEffect.createWaveform(pattern, -1))
        } else {
            @Suppress("DEPRECATION")
            val v = context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) v?.vibrate(VibrationEffect.createWaveform(pattern, -1))
            else @Suppress("DEPRECATION") v?.vibrate(150L)
        }
    }
}
