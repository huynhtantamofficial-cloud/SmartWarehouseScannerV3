package com.smartwarehouse.scanner.ui.search

import android.annotation.SuppressLint
import android.app.Activity
import android.content.ClipboardManager
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.media.MediaPlayer
import android.view.ViewGroup
import android.view.TextureView
import android.webkit.*
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.smartwarehouse.scanner.search.*
import kotlinx.coroutines.*
import java.io.File
import java.util.Locale

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

private fun loadMovieThumb(path: String?): ImageBitmap? {
    if (path.isNullOrBlank() || !File(path).exists()) return null
    return runCatching { BitmapFactory.decodeFile(path)?.asImageBitmap() }.getOrNull()
}

@Composable
fun OfflineMovieDialog(onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val storeVer by OfflineMovieStore.version.collectAsState()

    var query by remember { mutableStateOf("") }
    var showAddDialog by remember { mutableStateOf(false) }
    var activePlayerMovie by remember { mutableStateOf<OfflineMovieItem?>(null) }
    var renamingMovie by remember { mutableStateOf<OfflineMovieItem?>(null) }
    var deletingMovie by remember { mutableStateOf<OfflineMovieItem?>(null) }
    var deletePhysicalFile by remember { mutableStateOf(true) }
    var notice by remember { mutableStateOf<String?>(null) }

    // Tự động chuyển các video cũ từ bộ nhớ nội bộ app ra thư mục ngoài Download/SmartWarehousePhim
    LaunchedEffect(Unit) {
        val moved = OfflineMovieStore.migrateInternalMoviesToPublicStorage(ctx) { st ->
            notice = st
        }
        if (moved > 0) {
            notice = "Đã chuyển $moved video ra thư mục Download/${OfflineMovieStore.PUBLIC_SUBFOLDER} cho nhẹ app ✓"
        }
    }

    val movies = remember(storeVer) { OfflineMovieStore.loadAll(ctx) }
    val totalExternalBytes = remember(movies) { movies.sumOf { it.fileSizeBytes } }
    val resumeCandidate = remember(movies) {
        movies.firstOrNull { it.hasValidFile(ctx) && it.hasResumePoint() }
    }
    val filtered = remember(movies, query) { movies.filter { it.matchesQuery(query) } }

    Dialog(
        onDismissRequest = { if (activePlayerMovie != null) activePlayerMovie = null else onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
            Box(Modifier.fillMaxSize()) {
                // Màn hình danh sách Kho Phim Offline
                Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
                    Row(
                        Modifier.fillMaxWidth().background(Color(0xFF1A237E)).padding(horizontal = 10.dp, vertical = 7.dp),
                        Arrangement.SpaceBetween,
                        Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("Kho Phim & Video Offline", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.5.sp)
                            Text(
                                "${movies.size} video • Lưu tại Download/${OfflineMovieStore.PUBLIC_SUBFOLDER} (${OfflineMovieStore.formatSize(totalExternalBytes)})",
                                color = Color(0xFFC5CAE9),
                                fontSize = 10.5.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Button(
                            onClick = { showAddDialog = true },
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF00E676), contentColor = Color.Black),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 3.dp),
                            modifier = Modifier.height(32.dp)
                        ) {
                            Icon(Icons.Default.Download, null, Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Tải / Thêm", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                        IconButton(onClick = onDismiss, modifier = Modifier.size(32.dp)) {
                            Icon(Icons.Default.Close, "Đóng", tint = Color.White)
                        }
                    }

                    Column(Modifier.fillMaxSize().padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        notice?.let {
                            Text(it, color = Color(0xFF1565C0), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        }

                        resumeCandidate?.let { lastMov ->
                            Card(
                                shape = RoundedCornerShape(12.dp),
                                colors = CardDefaults.cardColors(containerColor = Color(0xFFE8EAF6)),
                                border = BorderStroke(1.dp, Color(0xFF3949AB)),
                                modifier = Modifier.fillMaxWidth().clickable { activePlayerMovie = lastMov }
                            ) {
                                Row(
                                    Modifier.padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Box(
                                        Modifier.size(44.dp).clip(CircleShape).background(Color(0xFF1A237E)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(Icons.Default.PlayArrow, null, tint = Color.White, modifier = Modifier.size(28.dp))
                                    }
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text("TIẾP TỤC XEM ĐOẠN DỞ", fontSize = 10.5.sp, fontWeight = FontWeight.ExtraBold, color = Color(0xFF1A237E))
                                        Text(lastMov.title, fontWeight = FontWeight.Bold, fontSize = 13.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        val durPart = if (lastMov.durationMs > 0L) " / ${OfflineMovieStore.formatTimeMs(lastMov.durationMs)}" else ""
                                        Text(
                                            "Đã lưu tại: ${OfflineMovieStore.formatTimeMs(lastMov.lastPositionMs)}$durPart",
                                            fontSize = 11.5.sp,
                                            color = Color(0xFF2E7D32),
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    }
                                    FilledTonalButton(
                                        onClick = { activePlayerMovie = lastMov },
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                                    ) {
                                        Text("Xem tiếp", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                        }

                        OutlinedTextField(
                            value = query,
                            onValueChange = { query = it },
                            singleLine = true,
                            placeholder = { Text("Tìm tên phim hoặc video...", fontSize = 12.5.sp) },
                            leadingIcon = { Icon(Icons.Default.Search, null, Modifier.size(18.dp)) },
                            trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Icons.Default.Clear, "Xóa") } },
                            modifier = Modifier.fillMaxWidth()
                        )

                        if (filtered.isEmpty()) {
                            Box(Modifier.fillMaxSize(), Alignment.Center) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Icon(Icons.Default.Movie, null, tint = Color.Gray, modifier = Modifier.size(48.dp))
                                    Text(
                                        if (movies.isEmpty()) "Chưa có phim hay video nào.\nVideo tải về sẽ lưu vào thư mục Download/${OfflineMovieStore.PUBLIC_SUBFOLDER} ngoài bộ nhớ máy để không làm nặng app."
                                        else "Không tìm thấy video phù hợp.",
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        fontSize = 13.sp
                                    )
                                    if (movies.isEmpty()) {
                                        Button(onClick = { showAddDialog = true }) {
                                            Icon(Icons.Default.Download, null, Modifier.size(18.dp))
                                            Spacer(Modifier.width(6.dp))
                                            Text("Tải phim / Chọn video ngay", fontWeight = FontWeight.Bold)
                                        }
                                    }
                                }
                            }
                        } else {
                            LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(bottom = 20.dp)) {
                                items(filtered, key = { it.id }) { mov ->
                                    val thumb = remember(mov.thumbPath) { loadMovieThumb(mov.thumbPath) }
                                    val valid = remember(mov.id, mov.localPath, mov.contentUri) { mov.hasValidFile(ctx) }
                                    Card(
                                        shape = RoundedCornerShape(10.dp),
                                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                                        modifier = Modifier.fillMaxWidth().clickable(enabled = valid) { activePlayerMovie = mov }
                                    ) {
                                        Column(Modifier.padding(9.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                                                Box(
                                                    Modifier.width(96.dp).height(62.dp).clip(RoundedCornerShape(8.dp)).background(Color.Black),
                                                    contentAlignment = Alignment.Center
                                                ) {
                                                    if (thumb != null) Image(bitmap = thumb, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                                                    else Icon(Icons.Default.VideoLibrary, null, tint = Color.LightGray, modifier = Modifier.size(26.dp))
                                                    Box(Modifier.size(30.dp).clip(CircleShape).background(Color(0xAA000000)), contentAlignment = Alignment.Center) {
                                                        Icon(Icons.Default.PlayArrow, null, tint = Color.White, modifier = Modifier.size(20.dp))
                                                    }
                                                }
                                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                                    Text(mov.title, fontWeight = FontWeight.Bold, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                                    val meta = buildList {
                                                        if (mov.fileSizeBytes > 0L) add(OfflineMovieStore.formatSize(mov.fileSizeBytes))
                                                        if (mov.durationMs > 0L) add("Dài: ${OfflineMovieStore.formatTimeMs(mov.durationMs)}")
                                                    }.joinToString(" • ")
                                                    if (meta.isNotEmpty()) {
                                                        Text(meta, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                                    }
                                                    Text("📁 ${mov.relativeFolder}", fontSize = 10.5.sp, color = Color(0xFF455A64), maxLines = 1, overflow = TextOverflow.Ellipsis)

                                                    val statusLine = when {
                                                        !valid -> "⚠ File đã bị dời hoặc xóa khỏi bộ nhớ"
                                                        mov.isCompleted() -> "✓ Đã xem xong"
                                                        mov.hasResumePoint() -> "⏸ Đang xem dở: ${OfflineMovieStore.formatTimeMs(mov.lastPositionMs)}"
                                                        else -> "Chưa xem"
                                                    }
                                                    Text(
                                                        statusLine,
                                                        fontSize = 11.5.sp,
                                                        fontWeight = FontWeight.Bold,
                                                        color = when {
                                                            !valid -> Color(0xFFC62828)
                                                            mov.isCompleted() -> Color(0xFF2E7D32)
                                                            mov.hasResumePoint() -> Color(0xFF1565C0)
                                                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                                                        }
                                                    )
                                                }
                                                Column {
                                                    IconButton(onClick = { renamingMovie = mov }, modifier = Modifier.size(28.dp)) {
                                                        Icon(Icons.Default.Edit, "Đổi tên", modifier = Modifier.size(17.dp))
                                                    }
                                                    IconButton(onClick = { deletePhysicalFile = true; deletingMovie = mov }, modifier = Modifier.size(28.dp)) {
                                                        Icon(Icons.Default.DeleteOutline, "Xóa", tint = Color(0xFFEF5350), modifier = Modifier.size(17.dp))
                                                    }
                                                }
                                            }
                                            if (mov.durationMs > 0L && mov.lastPositionMs > 0L) {
                                                LinearProgressIndicator(
                                                    progress = { mov.progressFraction() },
                                                    modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)),
                                                    color = if (mov.isCompleted()) Color(0xFF2E7D32) else Color(0xFF1A237E)
                                                )
                                            }
                                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                Button(
                                                    onClick = { activePlayerMovie = mov },
                                                    enabled = valid,
                                                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1A237E)),
                                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                                                    modifier = Modifier.weight(1.3f).height(34.dp)
                                                ) {
                                                    Icon(Icons.Default.PlayArrow, null, Modifier.size(16.dp))
                                                    Spacer(Modifier.width(4.dp))
                                                    Text(
                                                        if (mov.hasResumePoint()) "Xem tiếp (${OfflineMovieStore.formatTimeMs(mov.lastPositionMs)})" else "Phát video",
                                                        fontSize = 12.sp,
                                                        fontWeight = FontWeight.Bold
                                                    )
                                                }
                                                if (valid) {
                                                    OutlinedButton(
                                                        onClick = {
                                                            OfflineMovieStore.openInExternalPlayer(ctx, mov)
                                                                .onFailure { e -> notice = "Lỗi mở app ngoài: ${e.message}" }
                                                        },
                                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                                        modifier = Modifier.height(34.dp)
                                                    ) {
                                                        Icon(Icons.Default.OpenInNew, null, Modifier.size(14.dp))
                                                        Spacer(Modifier.width(3.dp))
                                                        Text("Mở ngoài", fontSize = 11.sp)
                                                    }
                                                }
                                                if (mov.lastPositionMs > 0L) {
                                                    OutlinedButton(
                                                        onClick = {
                                                            OfflineMovieStore.resetProgress(ctx, mov.id)
                                                            notice = "Đã đặt lại từ đầu cho [${mov.title}]"
                                                        },
                                                        contentPadding = PaddingValues(horizontal = 7.dp, vertical = 2.dp),
                                                        modifier = Modifier.height(34.dp)
                                                    ) {
                                                        Text("Từ đầu", fontSize = 11.sp)
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // Trình phát video toàn màn hình phủ trực tiếp (KHÔNG dùng nested Dialog để tránh lỗi khung vuông & màn đen trên Xiaomi)
                activePlayerMovie?.let { mov ->
                    FullScreenTextureVideoPlayer(
                        movie = mov,
                        onDismiss = { activePlayerMovie = null }
                    )
                }
            }
        }
    }

    if (showAddDialog) {
        AddOfflineMovieDialog(
            onAdded = { item ->
                showAddDialog = false
                notice = "Đã lưu [${item.title}] vào ${item.relativeFolder}"
            },
            onDismiss = { showAddDialog = false }
        )
    }

    renamingMovie?.let { target ->
        var newName by remember(target) { mutableStateOf(target.title) }
        AlertDialog(
            onDismissRequest = { renamingMovie = null },
            title = { Text("Đổi tên phim / video", fontSize = 16.sp, fontWeight = FontWeight.Bold) },
            text = {
                OutlinedTextField(
                    value = newName,
                    onValueChange = { newName = it },
                    label = { Text("Tên hiển thị") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    enabled = newName.trim().isNotEmpty(),
                    onClick = {
                        OfflineMovieStore.renameMovie(ctx, target.id, newName)
                        renamingMovie = null
                    }
                ) { Text("Lưu") }
            },
            dismissButton = { TextButton(onClick = { renamingMovie = null }) { Text("Hủy") } }
        )
    }

    deletingMovie?.let { target ->
        AlertDialog(
            onDismissRequest = { deletingMovie = null },
            title = { Text("Xóa phim khỏi danh sách?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Bạn muốn xóa [${target.title}]?")
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth().clickable { deletePhysicalFile = !deletePhysicalFile }
                    ) {
                        Checkbox(checked = deletePhysicalFile, onCheckedChange = { deletePhysicalFile = it })
                        Text("Xóa luôn file gốc trong bộ nhớ máy (${OfflineMovieStore.formatSize(target.fileSizeBytes)})", fontSize = 12.sp)
                    }
                }
            },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    onClick = {
                        OfflineMovieStore.deleteMovie(ctx, target.id, alsoDeleteDeviceFile = deletePhysicalFile)
                        deletingMovie = null
                        notice = "Đã xóa [${target.title}]"
                    }
                ) { Text("Xóa") }
            },
            dismissButton = { TextButton(onClick = { deletingMovie = null }) { Text("Hủy") } }
        )
    }
}

@Composable
private fun AddOfflineMovieDialog(
    onAdded: (OfflineMovieItem) -> Unit,
    onDismiss: () -> Unit
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var tab by remember { mutableIntStateOf(0) } // 0 = Tải từ link / bắt link web, 1 = Chọn từ máy
    var urlText by remember { mutableStateOf("") }
    var refererText by remember { mutableStateOf("") }
    var titleText by remember { mutableStateOf("") }
    var downloadJob by remember { mutableStateOf<Job?>(null) }
    var progress by remember { mutableStateOf<MovieDownloadProgress?>(null) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var showWebSniffer by remember { mutableStateOf(false) }

    val isBusy = downloadJob != null

    val pickVideoFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            errorMsg = null
            downloadJob = scope.launch {
                val res = OfflineMovieStore.linkFromDeviceUri(ctx, uri, titleText)
                downloadJob = null
                res.onSuccess { onAdded(it) }
                    .onFailure { e -> errorMsg = e.message ?: "Lỗi mở video" }
            }
        }
    }

    fun startDownload(targetUrl: String, refUrl: String = refererText) {
        if (targetUrl.isBlank() || isBusy) return
        errorMsg = null
        downloadJob = scope.launch {
            val res = OfflineMovieStore.downloadFromUrl(ctx, targetUrl, titleText, refUrl) { p ->
                progress = p
            }
            downloadJob = null
            res.onSuccess { onAdded(it) }
                .onFailure { e ->
                    if (e is CancellationException) errorMsg = "Đã hủy tải."
                    else errorMsg = e.message ?: "Lỗi tải video"
                }
        }
    }

    AlertDialog(
        onDismissRequest = { if (!isBusy) onDismiss() },
        title = { Text("Tải phim / Thêm video", fontSize = 16.sp, fontWeight = FontWeight.Bold) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(
                        selected = tab == 0,
                        onClick = { if (!isBusy) tab = 0 },
                        label = { Text("Tải về Download", fontSize = 11.5.sp, fontWeight = FontWeight.Bold) },
                        modifier = Modifier.weight(1f)
                    )
                    FilterChip(
                        selected = tab == 1,
                        onClick = { if (!isBusy) tab = 1 },
                        label = { Text("Chọn sẵn trên máy", fontSize = 11.5.sp, fontWeight = FontWeight.Bold) },
                        modifier = Modifier.weight(1f)
                    )
                }

                OutlinedTextField(
                    value = titleText,
                    onValueChange = { titleText = it },
                    enabled = !isBusy,
                    label = { Text("Tên phim (tùy chọn)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                if (tab == 0) {
                    Text(
                        "File tải về được lưu thẳng vào thư mục Download/${OfflineMovieStore.PUBLIC_SUBFOLDER} ngoài bộ nhớ máy (không làm nặng app).",
                        fontSize = 11.5.sp,
                        color = Color(0xFF1B5E20),
                        fontWeight = FontWeight.Medium
                    )
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedTextField(
                            value = urlText,
                            onValueChange = { urlText = it },
                            enabled = !isBusy,
                            label = { Text("Link trang web hoặc link .mp4 / .m3u8") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        FilledTonalButton(
                            enabled = !isBusy,
                            onClick = {
                                val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                val clip = cm.primaryClip?.getItemAt(0)?.text?.toString()?.trim().orEmpty()
                                if (clip.isNotEmpty()) urlText = clip
                            },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 12.dp)
                        ) { Text("Dán", fontSize = 12.sp, fontWeight = FontWeight.Bold) }
                    }

                    OutlinedButton(
                        enabled = !isBusy,
                        onClick = { showWebSniffer = true },
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFF1B5E20)),
                        border = BorderStroke(1.dp, Color(0xFF2E7D32)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.TravelExplore, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Mở web tự bắt link phim", fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
                    }

                    Button(
                        enabled = !isBusy && urlText.trim().isNotEmpty(),
                        onClick = { startDownload(urlText) },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1A237E)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.Download, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Tải vào Download/${OfflineMovieStore.PUBLIC_SUBFOLDER}", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                } else {
                    Text(
                        "Chọn video MP4, MKV, TS có sẵn trên điện thoại — app chỉ liên kết để phát và lưu vị trí xem dở, không copy nhân bản làm tốn bộ nhớ.",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Button(
                        enabled = !isBusy,
                        onClick = { pickVideoFile.launch(arrayOf("video/*")) },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1A237E)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.VideoFile, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Chọn file video trong bộ nhớ", fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
                    }
                }

                progress?.let { p ->
                    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFFE8EAF6)), modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            if (p.percent > 0) LinearProgressIndicator(progress = { p.percent / 100f }, modifier = Modifier.fillMaxWidth())
                            else LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                            Text(p.detail, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFF1A237E))
                        }
                    }
                }

                errorMsg?.let {
                    Text(it, color = Color(0xFFC62828), fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        },
        confirmButton = {
            if (isBusy) {
                TextButton(onClick = { downloadJob?.cancel(); downloadJob = null }) {
                    Text("Hủy tải", color = Color(0xFFC62828), fontWeight = FontWeight.Bold)
                }
            }
        },
        dismissButton = {
            if (!isBusy) {
                TextButton(onClick = onDismiss) { Text("Đóng") }
            }
        }
    )

    if (showWebSniffer) {
        WebVideoSnifferDialog(
            initialUrl = urlText.trim().ifBlank { "https://www.google.com" },
            onCapturedStream = { streamUrl, pageUrl, pageTitle ->
                showWebSniffer = false
                urlText = streamUrl
                refererText = pageUrl
                if (titleText.isBlank() && pageTitle.isNotBlank()) {
                    titleText = pageTitle.take(60)
                }
                startDownload(streamUrl, pageUrl)
            },
            onDismiss = { showWebSniffer = false }
        )
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun WebVideoSnifferDialog(
    initialUrl: String,
    onCapturedStream: (streamUrl: String, pageUrl: String, pageTitle: String) -> Unit,
    onDismiss: () -> Unit
) {
    var address by remember { mutableStateOf(initialUrl) }
    var currentPageUrl by remember { mutableStateOf(initialUrl) }
    var currentPageTitle by remember { mutableStateOf("") }
    val detectedUrls = remember { mutableStateListOf<String>() }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }

    fun recordCandidate(raw: String) {
        val u = raw.trim()
        if (!u.startsWith("http")) return
        val low = u.lowercase()
        val isVideo = low.contains(".m3u8") || low.contains(".mp4") || low.contains(".mkv") || low.contains(".webm")
        if (isVideo && !low.contains(".ts") && !low.contains(".m4s") && u !in detectedUrls) {
            detectedUrls.add(0, u)
        }
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
                Row(
                    Modifier.fillMaxWidth().background(Color(0xFF1A237E)).padding(horizontal = 6.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    IconButton(onClick = { if (webViewRef?.canGoBack() == true) webViewRef?.goBack() else onDismiss() }, modifier = Modifier.size(34.dp)) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "Lùi", tint = Color.White)
                    }
                    OutlinedTextField(
                        value = address,
                        onValueChange = { address = it },
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = Color.White,
                            unfocusedTextColor = Color.White,
                            focusedBorderColor = Color(0xFF69F0AE),
                            unfocusedBorderColor = Color(0x88FFFFFF)
                        ),
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = {
                        val target = if (address.startsWith("http")) address else "https://$address"
                        webViewRef?.loadUrl(target)
                    }, modifier = Modifier.size(34.dp)) {
                        Icon(Icons.Default.ArrowForward, "Đi", tint = Color(0xFF69F0AE))
                    }
                    IconButton(onClick = onDismiss, modifier = Modifier.size(34.dp)) {
                        Icon(Icons.Default.Close, "Đóng", tint = Color.White)
                    }
                }

                if (detectedUrls.isEmpty()) {
                    Surface(color = Color(0xFFFFF8E1), modifier = Modifier.fillMaxWidth()) {
                        Text(
                            "Hướng dẫn: Mở trang phim và nhấn nút Play phát video — app sẽ tự động bắt link tải ở ngay đây.",
                            fontSize = 11.5.sp,
                            color = Color(0xFFE65100),
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                        )
                    }
                } else {
                    Surface(color = Color(0xFFE8F5E9), modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("✓ Đã bắt được ${detectedUrls.size} luồng video:", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Color(0xFF1B5E20))
                            detectedUrls.take(3).forEach { stream ->
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(stream, fontSize = 10.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                    Button(
                                        onClick = { onCapturedStream(stream, currentPageUrl, currentPageTitle) },
                                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF2E7D32)),
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                                        modifier = Modifier.height(30.dp)
                                    ) {
                                        Text("Tải về", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                        }
                    }
                }

                AndroidView(
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    factory = { context ->
                        WebView(context).apply {
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true
                            settings.mediaPlaybackRequiresUserGesture = false
                            settings.mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
                            webChromeClient = object : WebChromeClient() {
                                override fun onReceivedTitle(view: WebView?, title: String?) {
                                    if (!title.isNullOrBlank()) currentPageTitle = title
                                }
                            }
                            webViewClient = object : WebViewClient() {
                                override fun onPageFinished(view: WebView?, url: String?) {
                                    if (!url.isNullOrBlank()) {
                                        address = url
                                        currentPageUrl = url
                                    }
                                }

                                override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?): WebResourceResponse? {
                                    val reqUrl = request?.url?.toString().orEmpty()
                                    if (reqUrl.isNotEmpty()) {
                                        post { recordCandidate(reqUrl) }
                                    }
                                    return super.shouldInterceptRequest(view, request)
                                }
                            }
                            loadUrl(initialUrl)
                            webViewRef = this
                        }
                    }
                )
            }
        }
    }
}

private fun applyVideoAspectMatrix(tv: TextureView, videoW: Int, videoH: Int) {
    val viewW = tv.width.toFloat()
    val viewH = tv.height.toFloat()
    if (viewW <= 0f || viewH <= 0f || videoW <= 0 || videoH <= 0) return
    val scaleX = viewW / videoW.toFloat()
    val scaleY = viewH / videoH.toFloat()
    val scale = minOf(scaleX, scaleY)
    val scaledW = videoW * scale
    val scaledH = videoH * scale
    val dx = (viewW - scaledW) / 2f
    val dy = (viewH - scaledH) / 2f
    val m = Matrix()
    m.setScale(scaledW / viewW, scaledH / viewH)
    m.postTranslate(dx, dy)
    tv.setTransform(m)
}

@Composable
private fun FullScreenTextureVideoPlayer(
    movie: OfflineMovieItem,
    onDismiss: () -> Unit
) {
    val ctx = LocalContext.current
    val activity = remember(ctx) { ctx.findActivity() }
    val lifecycleOwner = LocalLifecycleOwner.current

    var isLandscape by remember { mutableStateOf(true) }
    var isPlaying by remember { mutableStateOf(true) }
    var showControls by remember { mutableStateOf(true) }
    var currentPosMs by remember { mutableLongStateOf(if (movie.isCompleted()) 0L else movie.lastPositionMs) }
    var totalDurMs by remember { mutableLongStateOf(movie.durationMs) }
    var playbackSpeed by remember { mutableFloatStateOf(1.0f) }
    var playerError by remember { mutableStateOf<String?>(null) }
    var resumeBanner by remember {
        mutableStateOf(
            if (movie.hasResumePoint()) "Tiếp tục đoạn xem dở: ${OfflineMovieStore.formatTimeMs(movie.lastPositionMs)}" else null
        )
    }

    val hostView = LocalView.current
    val mediaPlayerHolder = remember { arrayOfNulls<MediaPlayer>(1) }
    val surfaceHolder = remember { arrayOfNulls<android.view.Surface>(1) }
    val textureViewHolder = remember { arrayOfNulls<TextureView>(1) }
    val videoSizeHolder = remember { intArrayOf(0, 0) }
    val isPreparedHolder = remember { booleanArrayOf(false) }

    BackHandler {
        val mp = mediaPlayerHolder[0]
        if (mp != null && isPreparedHolder[0]) {
            val p = runCatching { mp.currentPosition.toLong() }.getOrDefault(currentPosMs)
            val d = runCatching { mp.duration.toLong() }.getOrDefault(totalDurMs)
            if (p > 0L) OfflineMovieStore.updatePlaybackProgress(ctx, movie.id, p, d)
        }
        onDismiss()
    }

    DisposableEffect(activity) {
        val prevOrientation = activity?.requestedOrientation ?: ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        onDispose {
            activity?.requestedOrientation = prevOrientation
        }
    }

    LaunchedEffect(isLandscape) {
        activity?.requestedOrientation = if (isLandscape) {
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        } else {
            ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        }
        val win = (hostView.parent as? DialogWindowProvider)?.window
        win?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        delay(180L)
        win?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        textureViewHolder[0]?.let { applyVideoAspectMatrix(it, videoSizeHolder[0], videoSizeHolder[1]) }
    }

    fun persistNow() {
        val mp = mediaPlayerHolder[0]
        val pos = if (mp != null && isPreparedHolder[0]) {
            runCatching { mp.currentPosition.toLong() }.getOrNull()?.takeIf { it > 0L } ?: currentPosMs
        } else currentPosMs
        val dur = if (mp != null && isPreparedHolder[0]) {
            runCatching { mp.duration.toLong() }.getOrNull()?.takeIf { it > 0L } ?: totalDurMs
        } else totalDurMs
        if (pos > 0L) {
            currentPosMs = pos
            OfflineMovieStore.updatePlaybackProgress(ctx, movie.id, pos, dur)
        }
    }

    DisposableEffect(movie.id) {
        onDispose {
            persistNow()
            isPreparedHolder[0] = false
            runCatching { mediaPlayerHolder[0]?.stop() }
            runCatching { mediaPlayerHolder[0]?.release() }
            mediaPlayerHolder[0] = null
            runCatching { surfaceHolder[0]?.release() }
            surfaceHolder[0] = null
        }
    }

    DisposableEffect(lifecycleOwner, movie.id) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) {
                persistNow()
                val mp = mediaPlayerHolder[0]
                if (mp != null && isPreparedHolder[0] && runCatching { mp.isPlaying }.getOrDefault(false)) {
                    runCatching { mp.pause() }
                    isPlaying = false
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    LaunchedEffect(movie.id) {
        var tick = 0
        while (true) {
            delay(1000L)
            val mp = mediaPlayerHolder[0]
            if (mp != null && isPreparedHolder[0]) {
                val p = runCatching { mp.currentPosition.toLong() }.getOrDefault(currentPosMs)
                val d = runCatching { mp.duration.toLong() }.getOrDefault(totalDurMs)
                if (d > 0L) totalDurMs = d
                if (p >= 0L) currentPosMs = p
                isPlaying = runCatching { mp.isPlaying }.getOrDefault(isPlaying)
                tick++
                if (tick % 3 == 0 && p > 0L) {
                    OfflineMovieStore.updatePlaybackProgress(ctx, movie.id, p, totalDurMs)
                }
            }
            if (resumeBanner != null && tick >= 4) {
                resumeBanner = null
            }
        }
    }

    fun seekRelative(deltaMs: Long) {
        val mp = mediaPlayerHolder[0] ?: return
        if (!isPreparedHolder[0]) return
        val maxD = if (totalDurMs > 0L) totalDurMs else Long.MAX_VALUE
        val target = (currentPosMs + deltaMs).coerceIn(0L, maxD)
        runCatching { mp.seekTo(target.toInt()) }
        currentPosMs = target
        OfflineMovieStore.updatePlaybackProgress(ctx, movie.id, target, totalDurMs)
    }

    Box(
        Modifier.fillMaxSize().background(Color.Black).clickable { showControls = !showControls },
        contentAlignment = Alignment.Center
    ) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { context ->
                TextureView(context).apply {
                    val tv = this
                    textureViewHolder[0] = tv
                    addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
                        applyVideoAspectMatrix(tv, videoSizeHolder[0], videoSizeHolder[1])
                    }
                    surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                        override fun onSurfaceTextureAvailable(st: SurfaceTexture, width: Int, height: Int) {
                            val playableUri = movie.resolvePlayableUri(context)
                            if (playableUri == null) {
                                playerError = "Không tìm thấy file video trong bộ nhớ"
                                return
                            }
                            runCatching {
                                mediaPlayerHolder[0]?.release()
                                surfaceHolder[0]?.release()
                                val videoSurface = android.view.Surface(st)
                                surfaceHolder[0] = videoSurface
                                val mp = MediaPlayer().apply {
                                    setDataSource(context, playableUri)
                                    setSurface(videoSurface)
                                    setOnVideoSizeChangedListener { _, vw, vh ->
                                        videoSizeHolder[0] = vw
                                        videoSizeHolder[1] = vh
                                        applyVideoAspectMatrix(tv, vw, vh)
                                    }
                                    setOnPreparedListener { readyMp ->
                                        isPreparedHolder[0] = true
                                        val dur = readyMp.duration.toLong()
                                        if (dur > 0L) totalDurMs = dur
                                        applyVideoAspectMatrix(tv, readyMp.videoWidth, readyMp.videoHeight)
                                        val startAt = (if (movie.isCompleted()) 0L else (currentPosMs - 2000L)).coerceAtLeast(0L)
                                        if (startAt > 0L) {
                                            readyMp.seekTo(startAt.toInt())
                                        }
                                        runCatching {
                                            readyMp.playbackParams = readyMp.playbackParams.setSpeed(playbackSpeed)
                                        }
                                        readyMp.start()
                                        isPlaying = true
                                    }
                                    setOnCompletionListener {
                                        isPlaying = false
                                        val endDur = totalDurMs.coerceAtLeast(currentPosMs)
                                        currentPosMs = endDur
                                        OfflineMovieStore.updatePlaybackProgress(context, movie.id, endDur, endDur)
                                    }
                                    setOnErrorListener { _, what, extra ->
                                        playerError = "Định dạng video chưa hỗ trợ phát trực tiếp (mã $what/$extra). Hãy bấm nút \"Mở ngoài\" bằng VLC/MX Player."
                                        true
                                    }
                                    prepareAsync()
                                }
                                mediaPlayerHolder[0] = mp
                            }.onFailure { e ->
                                playerError = "Lỗi mở video: ${e.message}"
                            }
                        }

                        override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, width: Int, height: Int) {
                            applyVideoAspectMatrix(tv, videoSizeHolder[0], videoSizeHolder[1])
                        }

                        override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                            persistNow()
                            isPreparedHolder[0] = false
                            runCatching { mediaPlayerHolder[0]?.release() }
                            mediaPlayerHolder[0] = null
                            runCatching { surfaceHolder[0]?.release() }
                            surfaceHolder[0] = null
                            return true
                        }

                        override fun onSurfaceTextureUpdated(st: SurfaceTexture) {}
                    }
                }
            }
        )

        playerError?.let { err ->
            Card(
                colors = CardDefaults.cardColors(containerColor = Color(0xDD212121)),
                modifier = Modifier.padding(24.dp)
            ) {
                Column(Modifier.padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(err, color = Color.White, fontSize = 13.sp)
                    Button(onClick = { OfflineMovieStore.openInExternalPlayer(ctx, movie) }) {
                        Icon(Icons.Default.OpenInNew, null, Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Mở bằng trình phát ngoài")
                    }
                }
            }
        }

        resumeBanner?.let { msg ->
            Surface(
                shape = RoundedCornerShape(50),
                color = Color(0xCC1B5E20),
                modifier = Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 56.dp)
            ) {
                Text(msg, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp))
            }
        }

        if (showControls) {
            Row(
                Modifier.align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .background(Color(0xAA000000))
                    .statusBarsPadding()
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                IconButton(onClick = { persistNow(); onDismiss() }) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, "Thoát", tint = Color.White)
                }
                Text(
                    movie.title,
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Surface(
                    onClick = {
                        playbackSpeed = when (playbackSpeed) {
                            1.0f -> 1.25f
                            1.25f -> 1.5f
                            1.5f -> 2.0f
                            else -> 1.0f
                        }
                        val mp = mediaPlayerHolder[0]
                        if (mp != null && isPreparedHolder[0]) {
                            runCatching { mp.playbackParams = mp.playbackParams.setSpeed(playbackSpeed) }
                        }
                    },
                    shape = RoundedCornerShape(50),
                    color = Color(0xFF283593)
                ) {
                    Text(
                        String.format(Locale.US, "%.2gx", playbackSpeed),
                        color = Color.White,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                    )
                }
                IconButton(onClick = {
                    persistNow()
                    OfflineMovieStore.openInExternalPlayer(ctx, movie)
                }) {
                    Icon(Icons.Default.OpenInNew, "Mở ngoài", tint = Color.White)
                }
                IconButton(onClick = { isLandscape = !isLandscape }) {
                    Icon(Icons.Default.ScreenRotation, "Xoay màn hình", tint = Color.White)
                }
            }

            if (playerError == null) {
                Row(
                    Modifier.align(Alignment.Center),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(18.dp)
                ) {
                    FilledTonalIconButton(
                        onClick = { seekRelative(-15_000L) },
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(Icons.Default.Replay10, "Lùi 15s", modifier = Modifier.size(26.dp))
                    }
                    Surface(
                        onClick = {
                            val mp = mediaPlayerHolder[0]
                            if (mp != null && isPreparedHolder[0]) {
                                if (runCatching { mp.isPlaying }.getOrDefault(false)) {
                                    runCatching { mp.pause() }
                                    isPlaying = false
                                    persistNow()
                                } else {
                                    runCatching { mp.start() }
                                    isPlaying = true
                                }
                            }
                        },
                        shape = CircleShape,
                        color = Color(0xDD00E676),
                        modifier = Modifier.size(64.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                contentDescription = "Phát / Dừng",
                                tint = Color.Black,
                                modifier = Modifier.size(36.dp)
                            )
                        }
                    }
                    FilledTonalIconButton(
                        onClick = { seekRelative(15_000L) },
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(Icons.Default.Forward10, "Tới 15s", modifier = Modifier.size(26.dp))
                    }
                    FilledTonalButton(
                        onClick = { seekRelative(60_000L) },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Text("+1p", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    }
                }
            }

            Column(
                Modifier.align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(Color(0xAA000000))
                    .navigationBarsPadding()
                    .padding(horizontal = 14.dp, vertical = 6.dp)
            ) {
                val sliderMax = totalDurMs.coerceAtLeast(1L).toFloat()
                Slider(
                    value = currentPosMs.coerceIn(0L, totalDurMs.coerceAtLeast(1L)).toFloat(),
                    onValueChange = { newVal ->
                        val target = newVal.toLong()
                        currentPosMs = target
                        val mp = mediaPlayerHolder[0]
                        if (mp != null && isPreparedHolder[0]) {
                            runCatching { mp.seekTo(target.toInt()) }
                        }
                    },
                    onValueChangeFinished = { persistNow() },
                    valueRange = 0f..sliderMax,
                    colors = SliderDefaults.colors(
                        thumbColor = Color(0xFF00E676),
                        activeTrackColor = Color(0xFF00E676)
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                    Text(OfflineMovieStore.formatTimeMs(currentPosMs), color = Color.White, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                    Text("Tự lưu đoạn xem dở • Lưu ngoài Download", color = Color(0xFF69F0AE), fontSize = 10.5.sp)
                    Text(OfflineMovieStore.formatTimeMs(totalDurMs), color = Color.LightGray, fontSize = 11.5.sp)
                }
            }
        }
    }
}
