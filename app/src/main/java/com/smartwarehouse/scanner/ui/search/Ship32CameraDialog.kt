package com.smartwarehouse.scanner.ui.search

import android.Manifest
import android.content.pm.PackageManager
import android.view.Surface
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.*
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.*
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.smartwarehouse.scanner.search.Ship32Store
import kotlinx.coroutines.*
import java.io.File
import java.util.concurrent.TimeUnit

@Composable
fun Ship32CameraDialog(
    title: String,
    singleShot: Boolean = false,
    onPhotoCaptured: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val ctx = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val mainExec = remember { ContextCompat.getMainExecutor(ctx) }
    var hasPerm by remember { mutableStateOf(ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) }
    val reqPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { hasPerm = it }
    var isLandscape by remember { mutableStateOf(false) }
    var torchOn by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var captured by remember { mutableIntStateOf(0) }
    var statusMsg by remember { mutableStateOf("Chạm vào màn hình để lấy nét") }
    var camera by remember { mutableStateOf<Camera?>(null) }
    var imgCapture by remember { mutableStateOf<ImageCapture?>(null) }

    LaunchedEffect(Unit) { if (!hasPerm) reqPerm.launch(Manifest.permission.CAMERA) }
    DisposableEffect(Unit) {
        onDispose {
            runCatching { camera?.cameraControl?.enableTorch(false) }
            runCatching { ProcessCameraProvider.getInstance(ctx).get().unbindAll() }
        }
    }

    fun shoot() {
        val cap = imgCapture ?: return
        if (busy) return
        busy = true; statusMsg = "Đang lưu ảnh gốc..."
        val tmp = File(ctx.cacheDir, "raw_${System.currentTimeMillis()}.jpg")
        cap.targetRotation = if (isLandscape) Surface.ROTATION_90 else Surface.ROTATION_0
        cap.takePicture(ImageCapture.OutputFileOptions.Builder(tmp).build(), mainExec, object : ImageCapture.OnImageSavedCallback {
            override fun onImageSaved(res: ImageCapture.OutputFileResults) {
                scope.launch(Dispatchers.IO) {
                    val bytes = runCatching { tmp.readBytes() }.getOrNull()
                    tmp.delete()
                    val saved = bytes?.let { Ship32Store.saveOriginalBytes(ctx, it) }
                    withContext(Dispatchers.Main) {
                        saved?.onSuccess { path ->
                            captured++
                            statusMsg = "Đã lưu tấm #$captured (ảnh gốc)"
                            onPhotoCaptured(path)
                            if (singleShot) onDismiss()
                        }?.onFailure { statusMsg = "Lỗi lưu: ${it.message}" }
                        busy = false
                    }
                }
            }
            override fun onError(exc: ImageCaptureException) {
                tmp.delete(); statusMsg = "Lỗi chụp: ${exc.message}"; busy = false
            }
        })
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = Color.Black) {
            Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
                Row(Modifier.fillMaxWidth().background(Color(0xFF1B5E20)).padding(horizontal = 8.dp, vertical = 6.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    Text(title, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp, modifier = Modifier.weight(1f))
                    TextButton(onClick = { isLandscape = !isLandscape }) {
                        Icon(if (isLandscape) Icons.Default.StayCurrentLandscape else Icons.Default.StayCurrentPortrait, null, tint = Color.Yellow, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(3.dp))
                        Text(if (isLandscape) "Khóa Ngang" else "Khóa Dọc", color = Color.Yellow, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                    }
                    IconButton(onClick = { torchOn = !torchOn; camera?.cameraControl?.enableTorch(torchOn) }, modifier = Modifier.size(34.dp)) {
                        Icon(if (torchOn) Icons.Default.FlashOn else Icons.Default.FlashOff, "Đèn", tint = if (torchOn) Color.Yellow else Color.White)
                    }
                    IconButton(onClick = onDismiss, modifier = Modifier.size(34.dp)) { Icon(Icons.Default.Close, "Đóng", tint = Color.White) }
                }
                Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                    if (!hasPerm) {
                        Button(onClick = { reqPerm.launch(Manifest.permission.CAMERA) }) { Text("Cấp quyền Camera") }
                    } else {
                        AndroidView(
                            factory = { c ->
                                PreviewView(c).apply {
                                    scaleType = PreviewView.ScaleType.FIT_CENTER
                                    val future = ProcessCameraProvider.getInstance(c)
                                    future.addListener({
                                        val provider = future.get()
                                        val prev = Preview.Builder().build().also { it.setSurfaceProvider(surfaceProvider) }
                                        val cap = ImageCapture.Builder().setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY).build()
                                        provider.unbindAll()
                                        camera = provider.bindToLifecycle(owner, CameraSelector.DEFAULT_BACK_CAMERA, prev, cap)
                                        imgCapture = cap
                                    }, mainExec)
                                }
                            },
                            modifier = Modifier.fillMaxSize().pointerInput(Unit) {
                                detectTapGestures { off ->
                                    camera?.let { cam ->
                                        val pt = SurfaceOrientedMeteringPointFactory(size.width.toFloat(), size.height.toFloat()).createPoint(off.x, off.y)
                                        cam.cameraControl.startFocusAndMetering(FocusMeteringAction.Builder(pt).setAutoCancelDuration(3, TimeUnit.SECONDS).build())
                                        statusMsg = "Đã lấy nét"
                                    }
                                }
                            }
                        )
                        Text(statusMsg, color = Color.White, fontSize = 12.sp, modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 12.dp).background(Color(0x99000000)).padding(horizontal = 10.dp, vertical = 4.dp))
                    }
                }
                Row(Modifier.fillMaxWidth().background(Color(0xFF121212)).padding(horizontal = 18.dp, vertical = 14.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    Text("Đã chụp: $captured", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp, modifier = Modifier.width(96.dp))
                    Box(Modifier.size(70.dp).background(if (busy) Color.Gray else Color.White, CircleShape).border(4.dp, Color(0xFF69F0AE), CircleShape).clickable(enabled = !busy && hasPerm) { shoot() }, contentAlignment = Alignment.Center) {
                        if (busy) CircularProgressIndicator(Modifier.size(28.dp), color = Color.White, strokeWidth = 3.dp)
                    }
                    Button(onClick = onDismiss, modifier = Modifier.width(96.dp)) { Text("Xong", fontWeight = FontWeight.Bold) }
                }
            }
        }
    }
}
