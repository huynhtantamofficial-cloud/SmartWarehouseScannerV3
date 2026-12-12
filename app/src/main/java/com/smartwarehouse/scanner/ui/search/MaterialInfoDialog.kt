package com.smartwarehouse.scanner.ui.search

import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.*
import com.smartwarehouse.scanner.search.*
import kotlinx.coroutines.*
import java.io.File
import kotlin.math.max

private fun loadMatBmp(path: String?, maxDim: Int): ImageBitmap? {
    if (path.isNullOrBlank() || !File(path).exists()) return null
    return runCatching {
        val bd = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bd)
        var s = 1; while (max(bd.outWidth, bd.outHeight) / s > maxDim) s *= 2
        BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = s })?.asImageBitmap()
    }.getOrNull()
}

@Composable
fun MaterialInfoLibraryDialog(onChanged: () -> Unit, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    var items by remember { mutableStateOf(MaterialInfoStore.loadAll(ctx)) }
    var query by remember { mutableStateOf("") }
    var editing by remember { mutableStateOf<Pair<MaterialInfoItem?, Boolean>?>(null) } // item to isCodeLocked
    var deleting by remember { mutableStateOf<MaterialInfoItem?>(null) }
    var viewingPath by remember { mutableStateOf<String?>(null) }
    var photoVer by remember { mutableIntStateOf(0) }
    val filtered = remember(items, query) { items.filter { it.matchesQuery(query) } }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
                Row(Modifier.fillMaxWidth().background(Color(0xFF1B5E20)).padding(horizontal = 10.dp, vertical = 6.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Thư Viện Thông Tin Liệu", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.5.sp)
                        Text("Đã lưu: ${items.size} mã", color = Color(0xFFC8E6C9), fontSize = 11.5.sp)
                    }
                    Button(
                        onClick = { editing = null to false },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF00E676), contentColor = Color.Black),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp), modifier = Modifier.height(32.dp)
                    ) { Icon(Icons.Default.Add, null, Modifier.size(16.dp)); Text("Thêm", fontSize = 12.sp, fontWeight = FontWeight.Bold) }
                    IconButton(onClick = onDismiss, modifier = Modifier.size(34.dp)) { Icon(Icons.Default.Close, "Đóng", tint = Color.White) }
                }
                Column(Modifier.fillMaxSize().padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = query, onValueChange = { query = it }, singleLine = true,
                        placeholder = { Text("Tìm đầu/giữa/cuối mã hoặc mô tả (ic, thùng nhỏ...)...", fontSize = 12.5.sp) },
                        leadingIcon = { Icon(Icons.Default.Search, null, Modifier.size(18.dp)) },
                        trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Icons.Default.Clear, "Xóa") } },
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (filtered.isEmpty()) {
                        Box(Modifier.fillMaxSize(), Alignment.Center) {
                            Text(if (items.isEmpty()) "Chưa có thông tin liệu nào.\nBấm \"+ Thêm\" hoặc tick tìm thấy mã để lưu." else "Không tìm thấy mã phù hợp.", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
                        }
                    } else {
                        LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(bottom = 16.dp)) {
                            items(filtered, key = { it.code }) { it ->
                                val hasPhoto = !it.photoPath.isNullOrBlank() && File(it.photoPath).exists()
                                val thumb = remember(it.photoPath, photoVer) { if (hasPhoto) loadMatBmp(it.photoPath, 240) else null }
                                Card(shape = RoundedCornerShape(10.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant), modifier = Modifier.fillMaxWidth()) {
                                    Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Box(Modifier.size(62.dp).clip(RoundedCornerShape(6.dp)).background(Color.DarkGray).clickable(enabled = hasPhoto) { viewingPath = it.photoPath }, contentAlignment = Alignment.Center) {
                                            if (thumb != null) Image(bitmap = thumb, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                                            else Icon(Icons.Default.Inventory2, null, tint = Color.LightGray, modifier = Modifier.size(24.dp))
                                        }
                                        Column(Modifier.weight(1f).clickable { editing = it to true }, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                            Text(it.code, fontWeight = FontWeight.Bold, fontSize = 14.sp, color = Color(0xFF1B5E20))
                                            Text(it.description.ifBlank { "(Chưa có mô tả)" }, fontSize = 12.5.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
                                            Text(it.dateLabel(), fontSize = 10.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                        IconButton(onClick = { editing = it to true }, modifier = Modifier.size(30.dp)) { Icon(Icons.Default.Edit, "Sửa", modifier = Modifier.size(18.dp)) }
                                        IconButton(onClick = { deleting = it }, modifier = Modifier.size(30.dp)) { Icon(Icons.Default.DeleteOutline, "Xóa", tint = Color(0xFFEF5350), modifier = Modifier.size(18.dp)) }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    editing?.let { (target, locked) ->
        EditMaterialInfoDialog(
            initialCode = target?.code.orEmpty(),
            lockCode = locked,
            existing = target,
            onSaved = { items = MaterialInfoStore.loadAll(ctx); onChanged(); editing = null },
            onDismiss = { editing = null }
        )
    }
    deleting?.let { target ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Xóa thông tin [${target.code}]?") },
            text = { Text("Xóa mô tả và ảnh thùng hàng của mã này khỏi thư viện?") },
            confirmButton = { Button(onClick = { items = MaterialInfoStore.delete(ctx, target.code); onChanged(); deleting = null }, colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)) { Text("Xóa") } },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Hủy") } }
        )
    }
    viewingPath?.let { path ->
        MaterialPhotoViewerDialog(path = path, version = photoVer, onRotate = { if (Ship32Store.rotateSavedPhoto90(path)) photoVer++ }, onDismiss = { viewingPath = null })
    }
}

@Composable
fun EditMaterialInfoDialog(
    initialCode: String,
    lockCode: Boolean = false,
    existing: MaterialInfoItem? = null,
    dismissLabel: String = "Bỏ qua",
    onSaved: () -> Unit,
    onDismiss: () -> Unit
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val loaded = remember(initialCode, existing) { existing ?: if (initialCode.isNotBlank()) MaterialInfoStore.getByCode(ctx, initialCode) else null }
    var code by remember(initialCode) { mutableStateOf(loaded?.code ?: initialCode) }
    var desc by remember(loaded) { mutableStateOf(loaded?.description.orEmpty()) }
    var photoPath by remember(loaded) { mutableStateOf(loaded?.photoPath) }
    var tempCaptured by remember { mutableStateOf<String?>(null) }
    var showCam by remember { mutableStateOf(false) }

    val pickImg = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            scope.launch(Dispatchers.IO) {
                val res = MaterialInfoStore.importFromUri(ctx, uri).getOrNull()
                withContext(Dispatchers.Main) {
                    if (res != null) { tempCaptured?.let { File(it).delete() }; tempCaptured = res; photoPath = res }
                }
            }
        }
    }
    val thumb = remember(photoPath) { loadMatBmp(photoPath, 480) }

    AlertDialog(
        onDismissRequest = { tempCaptured?.let { File(it).delete() }; onDismiss() },
        title = { Text(if (lockCode) "Đặc điểm thùng hàng" else "Thêm thông tin liệu", fontSize = 16.sp, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = code, onValueChange = { if (!lockCode) code = it }, readOnly = lockCode, label = { Text("Mã hàng *") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(
                    value = desc, onValueChange = { desc = it },
                    label = { Text("Mô tả thùng / số lượng") },
                    placeholder = { Text("VD: liệu IC - 5000 thùng to vừa", fontSize = 12.sp) },
                    minLines = 2, maxLines = 4, modifier = Modifier.fillMaxWidth()
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(onClick = { showCam = true }, modifier = Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp)) {
                        Icon(Icons.Default.CameraAlt, null, Modifier.size(16.dp)); Spacer(Modifier.width(4.dp)); Text("Chụp thùng", fontSize = 11.5.sp)
                    }
                    OutlinedButton(onClick = { pickImg.launch("image/*") }, modifier = Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp)) {
                        Icon(Icons.Default.PhotoLibrary, null, Modifier.size(16.dp)); Spacer(Modifier.width(4.dp)); Text("Thư viện", fontSize = 11.5.sp)
                    }
                }
                if (thumb != null) {
                    Box(Modifier.fillMaxWidth().height(130.dp).clip(RoundedCornerShape(8.dp)).background(Color.Black), contentAlignment = Alignment.Center) {
                        Image(bitmap = thumb, contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
                        IconButton(onClick = { tempCaptured?.let { File(it).delete() }; tempCaptured = null; photoPath = null }, modifier = Modifier.align(Alignment.TopEnd).background(Color(0x88000000), RoundedCornerShape(6.dp)).size(30.dp)) {
                            Icon(Icons.Default.Delete, "Xóa ảnh", tint = Color(0xFFFF8A80), modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { MaterialInfoStore.upsert(ctx, MaterialInfoItem(code = code, description = desc, photoPath = photoPath)); onSaved() },
                enabled = code.trim().isNotEmpty() && (desc.trim().isNotEmpty() || !photoPath.isNullOrBlank())
            ) { Text("Lưu thư viện") }
        },
        dismissButton = { TextButton(onClick = { tempCaptured?.let { File(it).delete() }; onDismiss() }) { Text(dismissLabel) } }
    )

    if (showCam) {
        Ship32CameraDialog(
            title = "Chụp thùng: ${code.trim()}",
            singleShot = true,
            onPhotoCaptured = { rawPath ->
                val moved = MaterialInfoStore.movePhotoToStore(ctx, rawPath)
                tempCaptured?.let { File(it).delete() }
                tempCaptured = moved
                photoPath = moved
            },
            onDismiss = { showCam = false }
        )
    }
}

@Composable
private fun MaterialPhotoViewerDialog(path: String, version: Int, onRotate: () -> Unit, onDismiss: () -> Unit) {
    var zoom by remember { mutableFloatStateOf(1f) }
    var pan by remember { mutableStateOf(Offset.Zero) }
    var boxSize by remember { mutableStateOf(IntSize.Zero) }
    val bmp = remember(path, version) { loadMatBmp(path, 2560) }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = Color.Black) {
            Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
                Row(Modifier.fillMaxWidth().background(Color(0xFF1B5E20)).padding(6.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    Text("Ảnh thùng hàng", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp, modifier = Modifier.padding(start = 6.dp).weight(1f))
                    IconButton(onClick = { zoom = 1f; pan = Offset.Zero; onRotate() }) { Icon(Icons.Default.RotateRight, "Xoay 90°", tint = Color.White) }
                    IconButton(onClick = onDismiss) { Icon(Icons.Default.Close, "Đóng", tint = Color.White) }
                }
                Box(Modifier.fillMaxWidth().weight(1f).clipToBounds().onSizeChanged { boxSize = it }.pointerInput(Unit) {
                    detectTransformGestures { _, panChange, zoomChange, _ ->
                        val nz = (zoom * zoomChange).coerceIn(1f, 5f)
                        val mx = (nz - 1f) * boxSize.width * 0.6f; val my = (nz - 1f) * boxSize.height * 0.6f
                        zoom = nz; pan = if (nz <= 1f) Offset.Zero else Offset((pan.x + panChange.x).coerceIn(-mx, mx), (pan.y + panChange.y).coerceIn(-my, my))
                    }
                }, contentAlignment = Alignment.Center) {
                    if (bmp != null) Image(bitmap = bmp, contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize().graphicsLayer(scaleX = zoom, scaleY = zoom, translationX = pan.x, translationY = pan.y))
                }
            }
        }
    }
}
