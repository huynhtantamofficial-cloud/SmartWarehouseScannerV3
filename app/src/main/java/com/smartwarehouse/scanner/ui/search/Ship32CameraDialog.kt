package com.smartwarehouse.scanner.ui.search

import android.graphics.*
import android.media.ExifInterface
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.*
import androidx.core.content.FileProvider
import com.smartwarehouse.scanner.search.Ship32Store
import kotlinx.coroutines.*
import java.io.*

private fun saveNativePhoto(ctx: android.content.Context, tmp: File, forcePortrait: Boolean): Result<String> = runCatching {
    val bytes = tmp.readBytes()
    val exifDeg = runCatching {
        val exif = runCatching { ExifInterface(tmp.absolutePath) }.getOrElse { ExifInterface(ByteArrayInputStream(bytes)) }
        when (exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
            ExifInterface.ORIENTATION_ROTATE_90, ExifInterface.ORIENTATION_TRANSPOSE -> 90
            ExifInterface.ORIENTATION_ROTATE_180 -> 180
            ExifInterface.ORIENTATION_ROTATE_270, ExifInterface.ORIENTATION_TRANSVERSE -> 270
            else -> 0
        }
    }.getOrDefault(0)
    val bd = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bd)
    val swapped = exifDeg == 90 || exifDeg == 270
    val effW = if (swapped) bd.outHeight else bd.outWidth
    val effH = if (swapped) bd.outWidth else bd.outHeight
    val totalDeg = (exifDeg + if (forcePortrait && effW > effH) 90 else 0) % 360
    val out = File(Ship32Store.photoDir(ctx), "s32_${System.currentTimeMillis()}_${(100..999).random()}.jpg")
    if (totalDeg == 0) {
        out.writeBytes(bytes)
    } else {
        val src = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: error("Lỗi giải mã ảnh")
        val m = Matrix().apply { postRotate(totalDeg.toFloat()) }
        val rot = Bitmap.createBitmap(src, 0, 0, src.width, src.height, m, true)
        if (rot !== src) src.recycle()
        out.outputStream().use { rot.compress(Bitmap.CompressFormat.JPEG, 96, it) }
        rot.recycle()
    }
    out.absolutePath
}

@Composable
fun Ship32CameraDialog(
    title: String,
    singleShot: Boolean = false,
    onPhotoCaptured: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var lockPortrait by remember { mutableStateOf(true) }
    var pendingFile by remember { mutableStateOf<File?>(null) }
    var captured by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    var statusMsg by remember { mutableStateOf("Đang mở camera điện thoại...") }

    val takePic = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val f = pendingFile
        pendingFile = null
        if (!ok || f == null || !f.exists()) {
            f?.delete()
            if (captured == 0) onDismiss() else statusMsg = "Đã chụp $captured tấm"
            return@rememberLauncherForActivityResult
        }
        busy = true; statusMsg = "Đang lưu ảnh gốc..."
        scope.launch(Dispatchers.IO) {
            val saved = saveNativePhoto(ctx, f, lockPortrait)
            f.delete()
            withContext(Dispatchers.Main) {
                saved.onSuccess { path ->
                    captured++
                    statusMsg = "Đã lưu tấm #$captured (ảnh gốc)"
                    onPhotoCaptured(path)
                    if (singleShot) onDismiss()
                }.onFailure { statusMsg = "Lỗi lưu: ${it.message}" }
                busy = false
            }
        }
    }

    fun launchCam() {
        runCatching {
            val dir = File(ctx.cacheDir, "cam_tmp").apply { mkdirs() }
            val f = File(dir, "raw_${System.currentTimeMillis()}.jpg")
            val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", f)
            pendingFile = f
            takePic.launch(uri)
        }.onFailure { statusMsg = "Lỗi mở camera: ${it.message}" }
    }

    LaunchedEffect(Unit) { launchCam() }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = Color(0xFF121212)) {
            Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding(), verticalArrangement = Arrangement.SpaceBetween) {
                Row(Modifier.fillMaxWidth().background(Color(0xFF1B5E20)).padding(horizontal = 12.dp, vertical = 8.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    Text(title, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp, modifier = Modifier.weight(1f))
                    IconButton(onClick = onDismiss, modifier = Modifier.size(32.dp)) { Icon(Icons.Default.Close, "Đóng", tint = Color.White) }
                }
                Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    if (busy) CircularProgressIndicator(color = Color(0xFF00E676))
                    Text(statusMsg, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    FilterChip(
                        selected = lockPortrait,
                        onClick = { lockPortrait = !lockPortrait },
                        label = { Text(if (lockPortrait) "Khóa dọc: BẬT (tự xoay đứng)" else "Khóa dọc: TẮT (theo máy)", fontSize = 13.sp) },
                        leadingIcon = { Icon(if (lockPortrait) Icons.Default.StayCurrentPortrait else Icons.Default.ScreenRotation, null, Modifier.size(18.dp)) }
                    )
                    Button(
                        onClick = { launchCam() }, enabled = !busy,
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF00E676), contentColor = Color.Black),
                        modifier = Modifier.fillMaxWidth().height(54.dp)
                    ) { Icon(Icons.Default.CameraAlt, null); Spacer(Modifier.width(8.dp)); Text(if (captured == 0) "Mở Camera" else "Chụp tiếp tấm #${captured + 1}", fontWeight = FontWeight.Bold, fontSize = 15.sp) }
                    OutlinedButton(onClick = onDismiss, enabled = !busy, modifier = Modifier.fillMaxWidth().height(48.dp)) {
                        Text("Xong ($captured ảnh)", color = Color.White, fontSize = 14.sp)
                    }
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }
}
