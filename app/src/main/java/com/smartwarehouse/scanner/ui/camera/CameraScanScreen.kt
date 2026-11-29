package com.smartwarehouse.scanner.ui.camera

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.smartwarehouse.scanner.ocr.OcrFrameAnalyzer
import java.util.concurrent.Executors

@Composable
fun CameraScanScreen(
    onBack: () -> Unit,
    viewModel: CameraViewModel = hiltViewModel()
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    var hasPermission by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        hasPermission = granted
    }
    LaunchedEffect(Unit) { if (!hasPermission) permissionLauncher.launch(Manifest.permission.CAMERA) }

    if (!hasPermission) {
        Box(Modifier.fillMaxSize(), Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Cần quyền Camera để quét tem tự động")
                Spacer(Modifier.height(12.dp))
                Button(onClick = { permissionLauncher.launch(Manifest.permission.CAMERA) }) { Text("Cấp quyền Camera") }
            }
        }
        return
    }

    val analyzer = remember {
        OcrFrameAnalyzer(
            isPausedProvider = { viewModel.uiState.value.isPaused },
            onResult = viewModel::onOcrFrame,
            onError = viewModel::onAnalyzerError
        )
    }
    val cameraExecutor = remember { Executors.newSingleThreadExecutor() }
    var torchOn by remember { mutableStateOf(false) }
    var boundCamera by remember { mutableStateOf<androidx.camera.core.Camera?>(null) }

    DisposableEffect(Unit) {
        onDispose {
            analyzer.close()
            cameraExecutor.shutdown()
        }
    }

    Box(Modifier.fillMaxSize()) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                val previewView = PreviewView(ctx)
                val providerFuture = ProcessCameraProvider.getInstance(ctx)
                providerFuture.addListener({
                    val provider = providerFuture.get()
                    val preview = Preview.Builder().build().also { it.surfaceProvider = previewView.surfaceProvider }
                    val analysis = ImageAnalysis.Builder()
                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                        .build()
                        .also { it.setAnalyzer(cameraExecutor, analyzer) }
                    provider.unbindAll()
                    boundCamera = provider.bindToLifecycle(lifecycleOwner, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis)
                }, ContextCompat.getMainExecutor(ctx))
                previewView
            }
        )

        // Thanh trên: Quay lại + Đếm phiên + Đèn flash
        Row(
            Modifier.fillMaxWidth().statusBarsPadding().padding(12.dp),
            Arrangement.SpaceBetween, Alignment.CenterVertically
        ) {
            FilledTonalIconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Quay lại") }
            Surface(shape = RoundedCornerShape(20.dp), color = Color.Black.copy(alpha = 0.65f)) {
                Text(
                    "Đã quét: ${uiState.sessionCount} thùng",
                    color = Color.White, fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                )
            }
            FilledTonalIconButton(onClick = {
                torchOn = !torchOn
                boundCamera?.cameraControl?.enableTorch(torchOn)
            }) { Icon(if (torchOn) Icons.Default.FlashOn else Icons.Default.FlashOff, "Flash") }
        }

        // Bảng trạng thái + Kết quả vừa lưu + Nút Tạm dừng/Tiếp tục ở cạnh dưới (dễ bấm 1 tay)
        Column(
            Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(16.dp).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            val badgeColor = when (uiState.status) {
                ScanStatus.SAVED -> Color(0xFF2E7D32)
                ScanStatus.ERROR -> Color(0xFFC62828)
                ScanStatus.PAUSED -> Color(0xFF616161)
                ScanStatus.DUPLICATE_HOLD -> Color(0xFFEF6C00)
                else -> Color(0xFF1565C0)
            }
            Surface(shape = RoundedCornerShape(12.dp), color = badgeColor.copy(alpha = 0.9f)) {
                Text(
                    uiState.statusMessage, color = Color.White, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.fillMaxWidth().padding(12.dp)
                )
            }

            uiState.lastSavedCarton?.let { c ->
                Card(Modifier.fillMaxWidth()) {
                    Row(Modifier.padding(12.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Mã: ${c.materialCode.ifBlank { c.code.ifBlank { c.barcodeValue } }}", fontWeight = FontWeight.Bold)
                            if (c.productName.isNotBlank()) Text("SP: ${c.productName}", style = MaterialTheme.typography.bodySmall)
                            if (c.quantity.isNotBlank() || c.lotNumber.isNotBlank()) {
                                Text("SL: ${c.quantity} | Lot: ${c.lotNumber}", style = MaterialTheme.typography.bodySmall)
                            }
                        }
                        TextButton(onClick = viewModel::undoLastCarton) {
                            Text("Xóa nhầm", color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }

            Button(
                onClick = viewModel::togglePause,
                modifier = Modifier.fillMaxWidth().height(52.dp)
            ) {
                Icon(if (uiState.isPaused) Icons.Default.PlayArrow else Icons.Default.Pause, null)
                Spacer(Modifier.width(8.dp))
                Text(if (uiState.isPaused) "Tiếp tục quét" else "Tạm dừng quét")
            }
        }
    }
}
