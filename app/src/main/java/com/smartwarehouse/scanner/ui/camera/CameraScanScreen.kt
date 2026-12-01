package com.smartwarehouse.scanner.ui.camera

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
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
import androidx.compose.foundation.layout.*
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
import com.smartwarehouse.scanner.ocr.OcrFrameAnalyzer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import java.text.SimpleDateFormat
import java.util.*
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

@Composable
fun CameraScanScreen(onBack: () -> Unit, viewModel: CameraViewModel = hiltViewModel()) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    var hasPermission by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { hasPermission = it }
    LaunchedEffect(Unit) { if (!hasPermission) permissionLauncher.launch(Manifest.permission.CAMERA) }

    var flashGreen by remember { mutableStateOf(false) }
    val toneGen = remember { runCatching { ToneGenerator(AudioManager.STREAM_NOTIFICATION, 100) }.getOrNull() }
    DisposableEffect(Unit) { onDispose { runCatching { toneGen?.release() } } }

    LaunchedEffect(uiState.scanBeepTick) {
        if (uiState.scanBeepTick > 0) {
            runCatching { toneGen?.startTone(ToneGenerator.TONE_PROP_BEEP, 140) }
            triggerHaptic(context, isError = false)
        }
    }

    LaunchedEffect(uiState.scanSuccessTick) {
        if (uiState.scanSuccessTick > 0) {
            flashGreen = true
            delay(600L)
            flashGreen = false
        }
    }

    LaunchedEffect(uiState.scanDuplicateTick) {
        if (uiState.scanDuplicateTick > 0) {
            runCatching { toneGen?.startTone(ToneGenerator.TONE_PROP_NACK, 260) }
            triggerHaptic(context, isError = true)
        }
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
                }.onFailure { viewModel.onAnalyzerError(it) }
            }
        }
    }

    if (!hasPermission) {
        Box(Modifier.fillMaxSize(), Alignment.Center) {
            Button(onClick = { permissionLauncher.launch(Manifest.permission.CAMERA) }) { Text("Cấp quyền Camera") }
        }
        return
    }

    var previewViewRef by remember { mutableStateOf<PreviewView?>(null) }
    val analyzer = remember {
        OcrFrameAnalyzer(
            isPausedProvider = { viewModel.uiState.value.isPaused || viewModel.uiState.value.duplicateConflict != null },
            onResult = { raw, bc, croppedBmp -> viewModel.onOcrFrame(raw, bc, croppedBmp) },
            onError = viewModel::onAnalyzerError
        )
    }
    val cameraExecutor = remember { Executors.newSingleThreadExecutor() }
    var torchOn by remember { mutableStateOf(false) }
    var boundCamera by remember { mutableStateOf<Camera?>(null) }

    LaunchedEffect(boundCamera, previewViewRef, uiState.isPaused, uiState.duplicateConflict) {
        while (true) {
            delay(1600L)
            val cam = boundCamera
            val pv = previewViewRef
            if (cam != null && pv != null && !uiState.isPaused && uiState.duplicateConflict == null && pv.width > 0 && pv.height > 0) {
                runCatching {
                    val point = pv.meteringPointFactory.createPoint(pv.width * 0.5f, pv.height * 0.41f)
                    val action = FocusMeteringAction.Builder(point, FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE)
                        .setAutoCancelDuration(2, TimeUnit.SECONDS)
                        .build()
                    cam.cameraControl.startFocusAndMetering(action)
                }
            }
        }
    }

    DisposableEffect(Unit) { onDispose { analyzer.close(); cameraExecutor.shutdown() } }

    val frameColor by animateColorAsState(
        targetValue = when {
            uiState.status == ScanStatus.DUPLICATE_CONFLICT || uiState.duplicateConflict != null -> Color(0xFFFF1744)
            flashGreen -> Color(0xFF00E676)
            uiState.status == ScanStatus.RECOGNIZED -> Color(0xFFFFD600)
            uiState.status == ScanStatus.DUPLICATE_HOLD -> Color(0xFFFF9100)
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
                            val pt = meteringPointFactory.createPoint(event.x, event.y)
                            val act = FocusMeteringAction.Builder(pt, FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE)
                                .setAutoCancelDuration(3, TimeUnit.SECONDS)
                                .build()
                            boundCamera?.cameraControl?.startFocusAndMetering(act)
                            v.performClick()
                        }
                        true
                    }
                }.also { previewViewRef = it }

                ProcessCameraProvider.getInstance(ctx).also { future ->
                    future.addListener({
                        val provider = future.get()
                        val preview = Preview.Builder().build().also { it.surfaceProvider = previewView.surfaceProvider }
                        val analysis = ImageAnalysis.Builder()
                            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                            .build()
                            .also { it.setAnalyzer(cameraExecutor, analyzer) }
                        provider.unbindAll()
                        val cam = provider.bindToLifecycle(lifecycleOwner, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis)
                        boundCamera = cam
                        previewView.post {
                            if (previewView.width > 0 && previewView.height > 0) {
                                val pt = previewView.meteringPointFactory.createPoint(previewView.width * 0.5f, previewView.height * 0.41f)
                                val act = FocusMeteringAction.Builder(pt, FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE)
                                    .setAutoCancelDuration(2, TimeUnit.SECONDS)
                                    .build()
                                cam.cameraControl.startFocusAndMetering(act)
                            }
                        }
                    }, ContextCompat.getMainExecutor(ctx))
                }
                previewView
            }
        )
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
        ) {
            drawRect(Color.Black.copy(alpha = 0.58f))

            val boxLeft = size.width * 0.06f
            val boxTop = size.height * 0.24f
            val boxWidth = size.width * 0.88f
            val boxHeight = size.height * 0.34f
            val corner = 18.dp.toPx()

            drawRoundRect(
                color = Color.Transparent,
                topLeft = Offset(boxLeft, boxTop),
                size = Size(boxWidth, boxHeight),
                cornerRadius = CornerRadius(corner, corner),
                blendMode = BlendMode.Clear
            )

            drawRoundRect(
                color = frameColor.copy(alpha = 0.65f),
                topLeft = Offset(boxLeft, boxTop),
                size = Size(boxWidth, boxHeight),
                cornerRadius = CornerRadius(corner, corner),
                style = Stroke(width = 2.5.dp.toPx())
            )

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
        }

        Surface(
            shape = RoundedCornerShape(16.dp),
            color = Color.Black.copy(alpha = 0.6f),
            modifier = Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 68.dp)
        ) {
            Text(
                "Canh tem vào khung • Tự lấy nét & tra tồn kho",
                color = Color.White,
                style = MaterialTheme.typography.labelMedium,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
            )
        }

        Row(Modifier.fillMaxWidth().statusBarsPadding().padding(12.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            FilledTonalIconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Quay lại") }
            Surface(shape = RoundedCornerShape(20.dp), color = Color.Black.copy(alpha = 0.65f)) {
                Text("Đã quét: ${uiState.sessionCount}", color = Color.White, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilledTonalIconButton(onClick = { galleryLauncher.launch("image/*") }) { Icon(Icons.Default.PhotoLibrary, "Thư viện") }
                FilledTonalIconButton(onClick = { torchOn = !torchOn; boundCamera?.cameraControl?.enableTorch(torchOn) }) {
                    Icon(if (torchOn) Icons.Default.FlashOn else Icons.Default.FlashOff, "Flash")
                }
            }
        }
        Column(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(16.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val badgeColor = when {
                uiState.status == ScanStatus.DUPLICATE_CONFLICT || uiState.status == ScanStatus.ERROR -> Color(0xFFC62828)
                flashGreen || uiState.status == ScanStatus.SAVED -> Color(0xFF2E7D32)
                uiState.status == ScanStatus.PAUSED -> Color(0xFF616161)
                uiState.status == ScanStatus.DUPLICATE_HOLD -> Color(0xFFEF6C00)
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
                    Row(Modifier.padding(12.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Mã: ${c.materialCode.ifBlank { c.code.ifBlank { c.barcodeValue.ifBlank { "Raw OCR" } } }}", fontWeight = FontWeight.Bold)
                            if (c.quantity.isNotBlank() || c.lotNumber.isNotBlank()) {
                                Text("SL: ${c.quantity} - Lot: ${c.lotNumber}", style = MaterialTheme.typography.bodySmall)
                            }
                        }
                        TextButton(onClick = viewModel::undoLastCarton) { Text("Xóa nhầm", color = MaterialTheme.colorScheme.error) }
                    }
                }
            }

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(onClick = viewModel::toggleAutoScan, modifier = Modifier.weight(1f).height(52.dp)) {
                    Icon(if (uiState.isAutoScan) Icons.Default.AutoMode else Icons.Default.TouchApp, null)
                    Spacer(Modifier.width(6.dp))
                    Text(if (uiState.isAutoScan) "Tự động" else "Thủ công")
                }
                if (uiState.isAutoScan) {
                    Button(onClick = viewModel::togglePause, modifier = Modifier.weight(1f).height(52.dp)) {
                        Icon(if (uiState.isPaused) Icons.Default.PlayArrow else Icons.Default.Pause, null)
                        Spacer(Modifier.width(6.dp))
                        Text(if (uiState.isPaused) "Tiếp tục" else "Tạm dừng")
                    }
                } else {
                    Button(onClick = { viewModel.manualCapture { previewViewRef?.bitmap } }, modifier = Modifier.weight(1f).height(52.dp)) {
                        Icon(Icons.Default.Camera, null)
                        Spacer(Modifier.width(6.dp))
                        Text("Quét & Lưu")
                    }
                }
            }
        }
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
                            if (conflict.zonesSummary.isNotBlank()) {
                                Text("• Vị trí: ${conflict.zonesSummary}", color = Color(0xFFB71C1C), style = MaterialTheme.typography.bodySmall)
                            }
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
                Button(onClick = viewModel::skipDuplicateCarton, colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFD32F2F))) {
                    Text("Bỏ qua (Không thêm)")
                }
            },
            dismissButton = {
                OutlinedButton(onClick = viewModel::confirmAddDuplicateAnyway) { Text("Vẫn thêm vào kho") }
            }
        )
    }
}

private fun triggerHaptic(context: Context, isError: Boolean) {
    runCatching {
        val pattern = if (isError) longArrayOf(0, 120, 80, 160) else longArrayOf(0, 75)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val vm = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
            vm?.defaultVibrator?.vibrate(VibrationEffect.createWaveform(pattern, -1))
        } else {
            @Suppress("DEPRECATION")
            val v = context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) v?.vibrate(VibrationEffect.createWaveform(pattern, -1))
            else @Suppress("DEPRECATION") v?.vibrate(if (isError) 250L else 75L)
        }
    }
}
