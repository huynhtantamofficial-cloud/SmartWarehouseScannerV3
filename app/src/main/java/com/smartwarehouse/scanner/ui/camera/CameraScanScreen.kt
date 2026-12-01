package com.smartwarehouse.scanner.ui.camera

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.*
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.*
import android.view.MotionEvent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.*
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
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
    val bgStatus by viewModel.bgStatus.collectAsStateWithLifecycle()

    var hasPermission by remember { mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { hasPermission = it }
    LaunchedEffect(Unit) { if (!hasPermission) permissionLauncher.launch(Manifest.permission.CAMERA) }

    var flashGreen by remember { mutableStateOf(false) }
    var showExcelModal by remember { mutableStateOf(false) }
    var focusRingPoint by remember { mutableStateOf<Offset?>(null) }
    val toneGen = remember { runCatching { ToneGenerator(AudioManager.STREAM_NOTIFICATION, 100) }.getOrNull() }
    DisposableEffect(Unit) { onDispose { runCatching { toneGen?.release() } } }

    LaunchedEffect(focusRingPoint) { if (focusRingPoint != null) { delay(1000L); focusRingPoint = null } }
    LaunchedEffect(uiState.scanBeepTick) { if (uiState.scanBeepTick > 0) { runCatching { toneGen?.startTone(ToneGenerator.TONE_PROP_BEEP, 110) }; triggerHaptic(context, 0) } }
    LaunchedEffect(bgStatus.lastHitTick) { if (bgStatus.lastHitTick > 0) { runCatching { toneGen?.startTone(ToneGenerator.TONE_PROP_ACK, 300) }; triggerHaptic(context, 2) } }
    LaunchedEffect(uiState.scanSuccessTick) { if (uiState.scanSuccessTick > 0) { flashGreen = true; delay(220L); flashGreen = false } }
    val galleryLauncher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            scope.launch(Dispatchers.Default) {
                runCatching {
                    val img = InputImage.fromFilePath(context, uri)
                    val zh = TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())
                    val en = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
                    val bc = BarcodeScanning.getClient()
                    val merged = (runCatching { zh.process(img).await().text }.getOrDefault("").lines() + runCatching { en.process(img).await().text }.getOrDefault("").lines()).map { it.trim() }.filter { it.isNotEmpty() }.distinct().joinToString("\n")
                    val barcode = runCatching { bc.process(img).await().firstOrNull()?.rawValue.orEmpty() }.getOrDefault("")
                    zh.close(); en.close(); bc.close()
                    viewModel.onGalleryImageScanned(merged, barcode, uri)
                }
            }
        }
    }

    if (!hasPermission) {
        Box(Modifier.fillMaxSize(), Alignment.Center) { Button(onClick = { permissionLauncher.launch(Manifest.permission.CAMERA) }) { Text("Cấp quyền Camera") } }
        return
    }

    val cameraExecutor = remember { Executors.newSingleThreadExecutor() }
    var torchOn by remember { mutableStateOf(false) }
            var boundCamera: androidx.camera.core.Camera? by remember { mutableStateOf(null) }
    var imageCaptureRef by remember { mutableStateOf<ImageCapture?>(null) }
    DisposableEffect(Unit) { onDispose { cameraExecutor.shutdown() } }

    val frameColor = if (flashGreen) Color(0xFF00E676) else Color.White

    Box(Modifier.fillMaxSize()) {
        AndroidView(modifier = Modifier.fillMaxSize(), factory = { ctx ->
            val previewView = PreviewView(ctx).apply {
                scaleType = PreviewView.ScaleType.FILL_CENTER
                setOnTouchListener { v, event ->
                    if (event.action == MotionEvent.ACTION_UP) {
                        focusRingPoint = Offset(event.x, event.y)
                        val pt = meteringPointFactory.createPoint(event.x, event.y)
                        val act = FocusMeteringAction.Builder(pt, FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE).setAutoCancelDuration(4, TimeUnit.SECONDS).build()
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
                    val capture = ImageCapture.Builder().setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY).build()
                    imageCaptureRef = capture
                    provider.unbindAll()
                    boundCamera = provider.bindToLifecycle(lifecycleOwner, CameraSelector.DEFAULT_BACK_CAMERA, preview, capture)
                }, ContextCompat.getMainExecutor(ctx))
            }
            previewView
        })

        Canvas(Modifier.fillMaxSize().graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }) {
            drawRect(Color.Black.copy(alpha = 0.50f))
            val l = size.width * 0.06f; val t = size.height * 0.22f; val w = size.width * 0.88f; val h = size.height * 0.42f
            drawRoundRect(Color.Transparent, Offset(l, t), Size(w, h), CornerRadius(18.dp.toPx()), blendMode = BlendMode.Clear)
            drawRoundRect(frameColor, Offset(l, t), Size(w, h), CornerRadius(18.dp.toPx()), style = Stroke(3.dp.toPx()))
            focusRingPoint?.let { drawCircle(Color(0xFF00E676), 34.dp.toPx(), it, style = Stroke(2.5.dp.toPx())) }
        }

        Column(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                FilledTonalIconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Quay lại") }
                Surface(shape = RoundedCornerShape(20.dp), color = Color.Black.copy(alpha = 0.72f)) {
                    Text("${uiState.currentZoneName.ifBlank { "Kho" }} • Chụp: ${uiState.sessionCount}", color = Color.White, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilledTonalIconButton(onClick = { galleryLauncher.launch("image/*") }) { Icon(Icons.Default.PhotoLibrary, "Thư viện") }
                    FilledTonalIconButton(onClick = { torchOn = !torchOn; boundCamera?.cameraControl?.enableTorch(torchOn) }) { Icon(if (torchOn) Icons.Default.FlashOn else Icons.Default.FlashOff, "Flash") }
                }
            }
            if (bgStatus.pendingCount > 0) {
                Surface(shape = RoundedCornerShape(10.dp), color = Color(0xFFEF6C00).copy(alpha = 0.92f)) {
                    Text("Đang chạy ngầm đọc chữ: ${bgStatus.pendingCount} ảnh...", color = Color.White, style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp))
                }
            }
            if (searchSession.isActive) {
                Surface(shape = RoundedCornerShape(12.dp), color = Color(0xFF1B5E20).copy(alpha = 0.92f), modifier = Modifier.fillMaxWidth().clickable { showExcelModal = true }) {
                    Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                        Text("Bảng Excel tìm hàng: ${searchSession.foundCount}/${searchSession.totalCount} (Bấm mở bảng)", color = Color.White, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge)
                        Icon(Icons.Default.TableChart, null, tint = Color.White, modifier = Modifier.size(18.dp))
                    }
                }
            }
        }

        Column(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(16.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (bgStatus.lastTargetHit.isNotBlank()) {
                Surface(shape = RoundedCornerShape(12.dp), color = Color(0xFF00C853)) {
                    Text(bgStatus.lastTargetHit, color = Color.White, fontWeight = FontWeight.ExtraBold, modifier = Modifier.fillMaxWidth().padding(10.dp))
                }
            }
            Surface(shape = RoundedCornerShape(12.dp), color = Color(0xFF1565C0).copy(alpha = 0.92f)) {
                Text(uiState.statusMessage, color = Color.White, fontWeight = FontWeight.Bold, modifier = Modifier.fillMaxWidth().padding(10.dp))
            }
            Button(
                onClick = { val cap = imageCaptureRef ?: return@Button; captureCroppedPhoto(cap, cameraExecutor, viewModel::onPhotoCapturedRapid, viewModel::onCaptureError) },
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth().height(62.dp)
            ) {
                Icon(Icons.Default.CameraAlt, null, modifier = Modifier.size(26.dp))
                Spacer(Modifier.width(10.dp))
                Text("CHỤP LIÊN TỤC (0s CHỜ)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            }
        }
    }

    if (showExcelModal) {
        AlertDialog(
            onDismissRequest = { showExcelModal = false },
            title = { Text("Bảng kiểm hàng (${searchSession.foundCount}/${searchSession.totalCount})") },
            text = {
                LazyColumn(Modifier.heightIn(max = 360.dp)) {
                    itemsIndexed(searchSession.items, key = { _, it -> it.code }) { idx, item ->
                        val bg = if (item.found) Color(0xFF212121) else MaterialTheme.colorScheme.surface
                        val fg = if (item.found) Color.White else MaterialTheme.colorScheme.onSurface
                        Row(
                            Modifier.fillMaxWidth().background(bg).border(0.5.dp, Color.Gray).clickable { viewModel.toggleSearchTarget(item.code) }.padding(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(checked = item.found, onCheckedChange = { viewModel.toggleSearchTarget(item.code) })
                            Column(Modifier.weight(1f)) {
                                Text("${idx + 1}. ${item.code}", color = fg, fontWeight = FontWeight.Bold, textDecoration = if (item.found) TextDecoration.LineThrough else TextDecoration.None)
                                if (item.mevCode.isNotBlank()) Text("MEV: ${item.mevCode}", color = fg.copy(alpha = 0.85f), style = MaterialTheme.typography.labelSmall)
                                if (item.note.isNotBlank()) Text("Ghi chú: ${item.note}", color = Color(0xFFFFB74D), style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showExcelModal = false }) { Text("Đóng") } }
        )
    }
}

private fun captureCroppedPhoto(imageCapture: ImageCapture, executor: Executor, onCaptured: (Bitmap) -> Unit, onError: (String) -> Unit) {
    imageCapture.takePicture(executor, object : ImageCapture.OnImageCapturedCallback() {
        override fun onCaptureSuccess(image: ImageProxy) {
            try {
                val buf = image.planes[0].buffer; val bytes = ByteArray(buf.remaining()); buf.get(bytes)
                val raw = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return
                val rot = image.imageInfo.rotationDegrees
                val up = if (rot == 0) raw else Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, android.graphics.Matrix().apply { postRotate(rot.toFloat()) }, true).also { if (it !== raw) raw.recycle() }
                val l = (up.width * 0.04f).toInt(); val t = (up.height * 0.20f).toInt()
                val w = (up.width * 0.92f).toInt().coerceAtMost(up.width - l); val h = (up.height * 0.45f).toInt().coerceAtMost(up.height - t)
                val crop = Bitmap.createBitmap(up, l, t, w, h).also { if (it !== up) up.recycle() }
                onCaptured(crop)
            } catch (e: Throwable) { onError("Lỗi chụp: ${e.message}") } finally { image.close() }
        }
        override fun onError(e: ImageCaptureException) { onError("Lỗi camera: ${e.message}") }
    })
}

private fun triggerHaptic(context: Context, mode: Int) {
    runCatching {
        val pat = if (mode == 2) longArrayOf(0, 100, 60, 180) else longArrayOf(0, 55)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator?.vibrate(VibrationEffect.createWaveform(pat, -1))
        else @Suppress("DEPRECATION") (context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator)?.vibrate(60L)
    }
}
