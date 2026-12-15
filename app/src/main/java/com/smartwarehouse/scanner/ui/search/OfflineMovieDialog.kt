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
import android.os.Build
import android.view.TextureView
import android.view.WindowManager
import android.webkit.*
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.zIndex
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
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
    val dlState by MovieDownloadManager.state.collectAsState()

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

    BackHandler {
        if (activePlayerMovie != null) {
            activePlayerMovie = null
        } else {
            onDismiss()
        }
    }

    Box(Modifier.fillMaxSize().zIndex(10f)) {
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
                        if (dlState.isDownloading) {
                            Card(
                                shape = RoundedCornerShape(10.dp),
                                colors = CardDefaults.cardColors(containerColor = Color(0xFFE3F2FD)),
                                border = BorderStroke(1.dp, Color(0xFF1976D2)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                                        Text(
                                            "⬇ Đang tải nền: ${dlState.title}",
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 12.5.sp,
                                            color = Color(0xFF0D47A1),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                        TextButton(
                                            onClick = { MovieDownloadManager.cancelDownload(ctx) },
                                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                                            modifier = Modifier.height(26.dp)
                                        ) {
                                            Text("Hủy", color = Color(0xFFC62828), fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                                        }
                                    }
                                    if (dlState.percent > 0) {
                                        LinearProgressIndicator(progress = { dlState.percent / 100f }, modifier = Modifier.fillMaxWidth())
                                    } else {
                                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                                    }
                                    Text(
                                        "${dlState.detail} • Có thể thoát app, máy vẫn tự tải nền",
                                        fontSize = 11.sp,
                                        color = Color(0xFF1565C0)
                                    )
                                }
                            }
                        } else if (!dlState.error.isNullOrBlank()) {
                            Text("⚠ ${dlState.error}", color = Color(0xFFC62828), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        } else if (!dlState.completedTitle.isNullOrBlank()) {
                            Text("✓ Đã tải xong: ${dlState.completedTitle}", color = Color(0xFF2E7D32), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        }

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
    val dlState by MovieDownloadManager.state.collectAsState()
    var tab by remember { mutableIntStateOf(0) } // 0 = Tải từ link / bắt link web, 1 = Chọn từ máy
    var urlText by remember { mutableStateOf("") }
    var refererText by remember { mutableStateOf("") }
    var titleText by remember { mutableStateOf("") }
    var linkingLocal by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var showWebSniffer by remember { mutableStateOf(false) }

    val isBusy = linkingLocal || dlState.isDownloading

    val pickVideoFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            errorMsg = null
            linkingLocal = true
            scope.launch {
                val res = OfflineMovieStore.linkFromDeviceUri(ctx, uri, titleText)
                linkingLocal = false
                res.onSuccess { onAdded(it) }
                    .onFailure { e -> errorMsg = e.message ?: "Lỗi mở video" }
            }
        }
    }

    fun startBackgroundDownload(targetUrl: String, refUrl: String = refererText) {
        val clean = targetUrl.trim()
        if (clean.isEmpty()) return
        errorMsg = null
        MovieDownloadManager.startDownload(ctx, clean, titleText, refUrl)
        onDismiss()
    }

    AlertDialog(
        onDismissRequest = { if (!linkingLocal) onDismiss() },
        title = { Text("Tải phim / Thêm video", fontSize = 16.sp, fontWeight = FontWeight.Bold) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(
                        selected = tab == 0,
                        onClick = { if (!linkingLocal) tab = 0 },
                        label = { Text("Tải về Download", fontSize = 11.5.sp, fontWeight = FontWeight.Bold) },
                        modifier = Modifier.weight(1f)
                    )
                    FilterChip(
                        selected = tab == 1,
                        onClick = { if (!linkingLocal) tab = 1 },
                        label = { Text("Chọn sẵn trên máy", fontSize = 11.5.sp, fontWeight = FontWeight.Bold) },
                        modifier = Modifier.weight(1f)
                    )
                }

                OutlinedTextField(
                    value = titleText,
                    onValueChange = { titleText = it },
                    enabled = !linkingLocal,
                    label = { Text("Tên phim (tùy chọn)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                if (tab == 0) {
                    Text(
                        "Tự động nhớ trang web cũ như Chrome, lọc sạch quảng cáo và tải chạy nền vào Download/${OfflineMovieStore.PUBLIC_SUBFOLDER}.",
                        fontSize = 11.5.sp,
                        color = Color(0xFF1B5E20),
                        fontWeight = FontWeight.Medium
                    )
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedTextField(
                            value = urlText,
                            onValueChange = { urlText = it },
                            enabled = !linkingLocal,
                            label = { Text("Link trang web hoặc .mp4 / .m3u8") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        FilledTonalButton(
                            enabled = !linkingLocal,
                            onClick = {
                                val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                val clip = cm.primaryClip?.getItemAt(0)?.text?.toString()?.trim().orEmpty()
                                if (clip.isNotEmpty()) urlText = clip
                            },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 12.dp)
                        ) { Text("Dán", fontSize = 12.sp, fontWeight = FontWeight.Bold) }
                    }

                    OutlinedButton(
                        enabled = !linkingLocal,
                        onClick = { showWebSniffer = true },
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFF1B5E20)),
                        border = BorderStroke(1.dp, Color(0xFF2E7D32)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.TravelExplore, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        val hasSaved = remember { MovieDownloadManager.getLastBrowserUrl(ctx).isNotEmpty() }
                        Text(
                            if (urlText.isBlank() && hasSaved) "Mở lại trang web đang xem" else "Mở web tự bắt link phim",
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    Button(
                        enabled = !isBusy && urlText.trim().isNotEmpty(),
                        onClick = { startBackgroundDownload(urlText) },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1A237E)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.Download, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Tải nền vào Download/${OfflineMovieStore.PUBLIC_SUBFOLDER}", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                } else {
                    Text(
                        "Chọn video MP4, MKV, TS có sẵn trên điện thoại — app chỉ liên kết để phát và lưu vị trí xem dở, không copy nhân bản làm tốn bộ nhớ.",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Button(
                        enabled = !linkingLocal,
                        onClick = { pickVideoFile.launch(arrayOf("video/*")) },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1A237E)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.VideoFile, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Chọn file video trong bộ nhớ", fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
                    }
                }

                if (linkingLocal) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }

                errorMsg?.let {
                    Text(it, color = Color(0xFFC62828), fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            if (!linkingLocal) {
                TextButton(onClick = onDismiss) { Text("Đóng") }
            }
        }
    )

    if (showWebSniffer) {
        val startUrl = urlText.trim().ifBlank {
            MovieDownloadManager.getLastBrowserUrl(ctx).ifBlank { "https://www.google.com" }
        }
        WebVideoSnifferDialog(
            initialUrl = startUrl,
            onCapturedStream = { stream, pageUrl, pageTitle ->
                showWebSniffer = false
                urlText = stream.url
                val effectiveRef = stream.referer.ifBlank { pageUrl }
                refererText = effectiveRef
                if (titleText.isBlank() && pageTitle.isNotBlank()) {
                    titleText = pageTitle.take(60)
                }
                MovieDownloadManager.startDownload(
                    ctx = ctx,
                    url = stream.url,
                    title = titleText,
                    referer = effectiveRef,
                    cookie = stream.cookie,
                    origin = stream.origin,
                    userAgent = stream.userAgent,
                    inlinePlaylist = stream.inlinePlaylist
                )
                onDismiss()
            },
            onDismiss = { showWebSniffer = false }
        )
    }
}

private data class SniffedVideoStream(
    val url: String,
    val score: Int,
    val tag: String,
    val referer: String = "",
    val origin: String = "",
    val cookie: String = "",
    val userAgent: String = "",
    val inlinePlaylist: String = "",
    val detectedAtMs: Long = System.currentTimeMillis()
)

private val JS_STREAM_HOOK = """
(function(){
  if (window.__swSnifferInstalled) return;
  window.__swSnifferInstalled = true;
  function reportHls(u) {
    try { if (u && typeof AndroidSniffer !== 'undefined') AndroidSniffer.onHlsDetected(String(u)); } catch(e){}
  }
  function reportVideo(u) {
    try { if (u && typeof AndroidSniffer !== 'undefined') AndroidSniffer.onVideoSrc(String(u)); } catch(e){}
  }
  var origOpen = XMLHttpRequest.prototype.open;
  XMLHttpRequest.prototype.open = function(m, u) {
    this.__swUrl = u;
    return origOpen.apply(this, arguments);
  };
  var origSend = XMLHttpRequest.prototype.send;
  XMLHttpRequest.prototype.send = function() {
    this.addEventListener('load', function() {
      try {
        if (this.responseType === '' || this.responseType === 'text') {
          var t = this.responseText;
          if (t && t.trim().indexOf('#EXTM3U') === 0) {
            reportHls(this.responseURL || this.__swUrl);
          }
        }
      } catch(e){}
    });
    return origSend.apply(this, arguments);
  };
  if (window.fetch) {
    var origFetch = window.fetch;
    window.fetch = function(input, init) {
      var reqUrl = (typeof input === 'string') ? input : (input && input.url ? input.url : '');
      return origFetch.apply(this, arguments).then(function(res) {
        try {
          var ct = (res.headers && res.headers.get('content-type')) ? res.headers.get('content-type').toLowerCase() : '';
          if (ct.indexOf('mpegurl') >= 0 || ct.indexOf('text/') >= 0 || ct === '' || ct.indexOf('octet-stream') >= 0) {
            res.clone().text().then(function(t) {
              if (t && t.trim().indexOf('#EXTM3U') === 0) {
                reportHls(res.url || reqUrl);
              }
            }).catch(function(){});
          }
        } catch(e){}
        return res;
      });
    };
  }
  if (window.URL && window.URL.createObjectURL) {
    var origCreateObj = window.URL.createObjectURL;
    window.URL.createObjectURL = function(obj) {
      try {
        if (obj && typeof obj.text === 'function' && obj.size > 20 && obj.size < 2000000) {
          obj.text().then(function(t) {
            if (t && t.trim().indexOf('#EXTM3U') === 0) {
              if (typeof AndroidSniffer !== 'undefined') {
                AndroidSniffer.onHlsTextDetected(t, window.location.href);
              }
            }
          }).catch(function(){});
        }
      } catch(e){}
      return origCreateObj.apply(this, arguments);
    };
  }
  setInterval(function() {
    try {
      var vids = document.querySelectorAll('video');
      for (var i = 0; i < vids.length; i++) {
        var s = vids[i].currentSrc || vids[i].src;
        if (s && s.indexOf('http') === 0) reportVideo(s);
      }
    } catch(e){}
  }, 2000);
})();
""".trimIndent()

private fun scoreMovieStreamCandidate(rawUrl: String, headers: Map<String, String>? = null, forceHls: Boolean = false): SniffedVideoStream? {
    val u = rawUrl.trim()
    if (!u.startsWith("http://", true) && !u.startsWith("https://", true)) return null
    val low = u.lowercase()
    val pathOnly = low.substringBefore('?').substringBefore('#')

    // Loại bỏ triệt để banner quảng cáo, logo, ảnh động webm/gif, icon, tracking
    val blockedKeywords = listOf(
        "/images/", "/image/", "/img/", "/banner", "/logo", "/ads/", "/ad/", "/adv/",
        "jackpot", "casino", "uk88", "bom88", "fb88", "kubet", "go88", "sunwin",
        "hitclub", "b52", "789club", "tx88", "shbet", "jun88", "hi88", "f8bet", "new88",
        "doubleclick", "googlesyndication", "googleadservices", "popads", "exoclick",
        "/games/", "featured-aliases", "/promo", "/thumb", "/preview", "/avatar", "/icon",
        "analytics", "tracker", "pixel", "favicon", "gravatar"
    )
    if (blockedKeywords.any { low.contains(it) }) return null

    if (forceHls) {
        return SniffedVideoStream(url = u, score = 140, tag = "HLS (M3U8)")
    }

    // Bỏ qua các tệp tĩnh / phân đoạn không phải link phát chính
    val ignoredExts = listOf(".ts", ".m4s", ".vtt", ".srt", ".ass", ".jpg", ".jpeg", ".png", ".webp", ".gif", ".webm", ".css", ".js", ".woff", ".woff2", ".ttf", ".svg", ".ico")
    if (ignoredExts.any { pathOnly.endsWith(it) }) return null

    val isM3u8 = pathOnly.endsWith(".m3u8") || low.contains(".m3u8?") || low.contains("m3u8")
    val isDisguisedHls = pathOnly.endsWith("master.txt") || pathOnly.endsWith("playlist.txt") ||
        pathOnly.endsWith("index.txt") || low.contains("/hls/") || low.contains("chunklist") ||
        low.contains("/manifest") || low.contains("playlist")
    val isMp4 = pathOnly.endsWith(".mp4") || low.contains(".mp4?") || low.contains("videoplayback") || low.contains("mime=video")
    val isMkv = pathOnly.endsWith(".mkv") || low.contains(".mkv?")
    if (!isM3u8 && !isDisguisedHls && !isMp4 && !isMkv) return null

    var score = when {
        isM3u8 -> 110
        isDisguisedHls -> 95
        isMp4 -> 85
        isMkv -> 75
        else -> 70 // Range header video stream
    }
    if ((isM3u8 || isDisguisedHls) && (low.contains("master") || low.contains("playlist") || low.contains("index"))) {
        score += 15
    }
    if (low.contains("1080") || low.contains("720") || low.contains("hd")) {
        score += 8
    }
    val tag = when {
        isM3u8 || isDisguisedHls -> "HLS"
        isMp4 -> "MP4"
        isMkv -> "MKV"
        else -> "Video"
    }
    val hRef = headers?.entries?.firstOrNull { it.key.equals("Referer", true) }?.value.orEmpty()
    val hOrg = headers?.entries?.firstOrNull { it.key.equals("Origin", true) }?.value.orEmpty()
    val hUa = headers?.entries?.firstOrNull { it.key.equals("User-Agent", true) }?.value.orEmpty()
    return SniffedVideoStream(url = u, score = score, tag = tag, referer = hRef, origin = hOrg, userAgent = hUa)
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun WebVideoSnifferDialog(
    initialUrl: String,
    onCapturedStream: (stream: SniffedVideoStream, pageUrl: String, pageTitle: String) -> Unit,
    onDismiss: () -> Unit
) {
    val ctx = LocalContext.current
    var address by remember { mutableStateOf(initialUrl) }
    var currentPageUrl by remember { mutableStateOf(initialUrl) }
    var currentPageTitle by remember { mutableStateOf("") }
    var bestStream by remember { mutableStateOf<SniffedVideoStream?>(null) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }

    fun recordCandidate(raw: String, headers: Map<String, String>? = null, forceHls: Boolean = false) {
        val cand = scoreMovieStreamCandidate(raw, headers, forceHls) ?: return
        val cur = bestStream
        if (cur == null || cand.score >= cur.score) {
            bestStream = cand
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
                        bestStream = null
                        MovieDownloadManager.saveLastBrowserUrl(ctx, target)
                        webViewRef?.loadUrl(target)
                    }, modifier = Modifier.size(34.dp)) {
                        Icon(Icons.Default.ArrowForward, "Đi", tint = Color(0xFF69F0AE))
                    }
                    IconButton(onClick = onDismiss, modifier = Modifier.size(34.dp)) {
                        Icon(Icons.Default.Close, "Đóng", tint = Color.White)
                    }
                }

                val captured = bestStream
                if (captured == null) {
                    Surface(color = Color(0xFFFFF8E1), modifier = Modifier.fillMaxWidth()) {
                        Text(
                            "Mở tập phim rồi bấm nút Play — app tự lọc bỏ quảng cáo và chỉ hiện đúng 1 nút tải phim chính.",
                            fontSize = 11.5.sp,
                            color = Color(0xFFE65100),
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                        )
                    }
                } else {
                    Surface(color = Color(0xFFE8F5E9), modifier = Modifier.fillMaxWidth()) {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Default.CheckCircle, null, tint = Color(0xFF2E7D32), modifier = Modifier.size(20.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    "✓ Đã bắt đúng phim (${captured.tag})",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color(0xFF1B5E20)
                                )
                                Text(
                                    currentPageTitle.ifBlank { captured.url },
                                    fontSize = 11.sp,
                                    color = Color(0xFF2E7D32),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Button(
                                onClick = {
                                    val ck = runCatching {
                                        val c1 = CookieManager.getInstance().getCookie(captured.url).orEmpty()
                                        val c2 = CookieManager.getInstance().getCookie(currentPageUrl).orEmpty()
                                        listOf(c1, c2).filter { it.isNotBlank() }.distinct().joinToString("; ")
                                    }.getOrDefault("")
                                    val ua = runCatching { webViewRef?.settings?.userAgentString.orEmpty() }.getOrDefault("")
                                    onCapturedStream(
                                        captured.copy(
                                            cookie = captured.cookie.ifBlank { ck },
                                            userAgent = captured.userAgent.ifBlank { ua }
                                        ),
                                        currentPageUrl,
                                        currentPageTitle
                                    )
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF2E7D32)),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                modifier = Modifier.height(34.dp)
                            ) {
                                Icon(Icons.Default.Download, null, Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Tải nền", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }

                AndroidView(
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    factory = { context ->
                        WebView(context).apply {
                            val wv = this
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true
                            settings.databaseEnabled = true
                            settings.mediaPlaybackRequiresUserGesture = false
                            settings.mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
                            CookieManager.getInstance().setAcceptCookie(true)
                            CookieManager.getInstance().setAcceptThirdPartyCookies(wv, true)
                            addJavascriptInterface(
                                object {
                                    @JavascriptInterface
                                    fun onHlsDetected(u: String) {
                                        wv.post { recordCandidate(u, forceHls = true) }
                                    }

                                    @JavascriptInterface
                                    fun onHlsTextDetected(playlistText: String, baseUrl: String) {
                                        if (playlistText.trimStart().startsWith("#EXTM3U")) {
                                            wv.post {
                                                val effBase = baseUrl.ifBlank { currentPageUrl }
                                                bestStream = SniffedVideoStream(
                                                    url = effBase,
                                                    score = 200,
                                                    tag = "HLS Blob (Trọn tập)",
                                                    referer = currentPageUrl,
                                                    inlinePlaylist = playlistText
                                                )
                                            }
                                        }
                                    }

                                    @JavascriptInterface
                                    fun onVideoSrc(u: String) {
                                        wv.post { recordCandidate(u) }
                                    }
                                },
                                "AndroidSniffer"
                            )
                            webChromeClient = object : WebChromeClient() {
                                override fun onReceivedTitle(view: WebView?, title: String?) {
                                    if (!title.isNullOrBlank()) currentPageTitle = title
                                }
                            }
                            webViewClient = object : WebViewClient() {
                                override fun onPageStarted(view: WebView?, url: String?, favicon: android.graphics.Bitmap?) {
                                    if (!url.isNullOrBlank() && url.startsWith("http")) {
                                        val prevPath = currentPageUrl.substringBefore('?').substringBefore('#')
                                        val nextPath = url.substringBefore('?').substringBefore('#')
                                        if (prevPath != nextPath) {
                                            bestStream = null
                                        }
                                        address = url
                                        currentPageUrl = url
                                        MovieDownloadManager.saveLastBrowserUrl(context, url)
                                    }
                                }

                                override fun onPageFinished(view: WebView?, url: String?) {
                                    if (!url.isNullOrBlank() && url.startsWith("http")) {
                                        address = url
                                        currentPageUrl = url
                                        MovieDownloadManager.saveLastBrowserUrl(context, url)
                                    }
                                    view?.evaluateJavascript(JS_STREAM_HOOK, null)
                                }

                                override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?): WebResourceResponse? {
                                    val reqUrl = request?.url?.toString().orEmpty()
                                    if (reqUrl.isNotEmpty()) {
                                        val hdrs = request?.requestHeaders
                                        wv.post { recordCandidate(reqUrl, hdrs) }
                                    }
                                    return super.shouldInterceptRequest(view, request)
                                }
                            }
                            loadUrl(initialUrl)
                            webViewRef = wv
                        }
                    }
                )
            }
        }
    }
}

private enum class VideoScaleMode(val label: String) {
    FIT("Vừa khung"),
    FILL("Tràn viền"),
    STRETCH("Kéo đầy")
}

private fun applyVideoAspectMatrix(tv: TextureView, videoW: Int, videoH: Int, mode: VideoScaleMode) {
    val viewW = tv.width.toFloat()
    val viewH = tv.height.toFloat()
    if (viewW <= 0f || viewH <= 0f || videoW <= 0 || videoH <= 0) return
    val m = Matrix()
    when (mode) {
        VideoScaleMode.STRETCH -> {
            m.reset()
        }
        VideoScaleMode.FIT -> {
            val scale = minOf(viewW / videoW.toFloat(), viewH / videoH.toFloat())
            val scaledW = videoW * scale
            val scaledH = videoH * scale
            m.setScale(scaledW / viewW, scaledH / viewH)
            m.postTranslate((viewW - scaledW) / 2f, (viewH - scaledH) / 2f)
        }
        VideoScaleMode.FILL -> {
            val scale = maxOf(viewW / videoW.toFloat(), viewH / videoH.toFloat())
            val scaledW = videoW * scale
            val scaledH = videoH * scale
            m.setScale(scaledW / viewW, scaledH / viewH)
            m.postTranslate((viewW - scaledW) / 2f, (viewH - scaledH) / 2f)
        }
    }
    tv.setTransform(m)
}

private fun setImmersiveFullscreen(activity: Activity?, enabled: Boolean, prevCutoutMode: Int? = null) {
    val window = activity?.window ?: return
    runCatching {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val lp = window.attributes
            lp.layoutInDisplayCutoutMode = if (enabled) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                } else {
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                }
            } else {
                prevCutoutMode ?: WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_DEFAULT
            }
            window.attributes = lp
        }
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        if (enabled) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            controller.show(WindowInsetsCompat.Type.systemBars())
        }
    }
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
    var scaleMode by remember { mutableStateOf(VideoScaleMode.FIT) }
    var isPlaying by remember { mutableStateOf(true) }
    var showControls by remember { mutableStateOf(true) }
    var controlsTick by remember { mutableIntStateOf(0) }
    var currentPosMs by remember { mutableLongStateOf(if (movie.isCompleted()) 0L else movie.lastPositionMs) }
    var totalDurMs by remember { mutableLongStateOf(movie.durationMs) }
    var isSeeking by remember { mutableStateOf(false) }
    var seekDraftMs by remember { mutableLongStateOf(0L) }
    var playbackSpeed by remember { mutableFloatStateOf(1.0f) }
    var playerError by remember { mutableStateOf<String?>(null) }
    var resumeBanner by remember {
        mutableStateOf(
            if (movie.hasResumePoint()) "Tiếp tục đoạn xem dở: ${OfflineMovieStore.formatTimeMs(movie.lastPositionMs)}" else null
        )
    }

    val mediaPlayerHolder = remember { arrayOfNulls<MediaPlayer>(1) }
    val surfaceHolder = remember { arrayOfNulls<android.view.Surface>(1) }
    val textureViewHolder = remember { arrayOfNulls<TextureView>(1) }
    val videoSizeHolder = remember { intArrayOf(0, 0) }
    val scaleModeRef = remember { arrayOf(VideoScaleMode.FIT) }
    val isPreparedHolder = remember { booleanArrayOf(false) }

    scaleModeRef[0] = scaleMode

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

    fun exitPlayer() {
        persistNow()
        onDismiss()
    }

    BackHandler { exitPlayer() }

    // Vào chế độ toàn màn hình thực (ẩn thanh trạng thái + thanh điều hướng + tràn tai thỏ + giữ sáng màn hình)
    DisposableEffect(activity) {
        val prevOrientation = activity?.requestedOrientation ?: ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        val prevCutout = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            activity?.window?.attributes?.layoutInDisplayCutoutMode
        } else null
        setImmersiveFullscreen(activity, enabled = true)
        activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        onDispose {
            setImmersiveFullscreen(activity, enabled = false, prevCutoutMode = prevCutout)
            activity?.requestedOrientation = prevOrientation
        }
    }

    // Xoay ngang / dọc & ép ẩn lại thanh hệ thống sau khi xoay (HyperOS / MIUI)
    LaunchedEffect(isLandscape) {
        activity?.requestedOrientation = if (isLandscape) {
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        } else {
            ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        }
        setImmersiveFullscreen(activity, enabled = true)
        delay(220L)
        setImmersiveFullscreen(activity, enabled = true)
        textureViewHolder[0]?.let { tv ->
            tv.post { applyVideoAspectMatrix(tv, videoSizeHolder[0], videoSizeHolder[1], scaleModeRef[0]) }
        }
    }

    // Cập nhật tỷ lệ khung hình ngay khi đổi Vừa khung / Tràn viền / Kéo đầy
    LaunchedEffect(scaleMode) {
        textureViewHolder[0]?.let { tv ->
            tv.post { applyVideoAspectMatrix(tv, videoSizeHolder[0], videoSizeHolder[1], scaleMode) }
        }
    }

    // Tự ẩn thanh điều khiển sau 4 giây khi đang phát
    LaunchedEffect(showControls, isPlaying, isSeeking, controlsTick) {
        if (showControls && isPlaying && !isSeeking && playerError == null) {
            delay(4000L)
            showControls = false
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
            } else if (event == Lifecycle.Event.ON_RESUME) {
                setImmersiveFullscreen(activity, enabled = true)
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
            if (mp != null && isPreparedHolder[0] && !isSeeking) {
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
        controlsTick++
        OfflineMovieStore.updatePlaybackProgress(ctx, movie.id, target, totalDurMs)
    }

    Box(
        Modifier
            .fillMaxSize()
            .zIndex(20f)
            .background(Color.Black)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) {
                showControls = !showControls
                if (showControls) controlsTick++
            },
        contentAlignment = Alignment.Center
    ) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { context ->
                TextureView(context).apply {
                    val tv = this
                    textureViewHolder[0] = tv
                    addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
                        tv.post { applyVideoAspectMatrix(tv, videoSizeHolder[0], videoSizeHolder[1], scaleModeRef[0]) }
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
                                        tv.post { applyVideoAspectMatrix(tv, vw, vh, scaleModeRef[0]) }
                                    }
                                    setOnPreparedListener { readyMp ->
                                        isPreparedHolder[0] = true
                                        val dur = readyMp.duration.toLong()
                                        if (dur > 0L) totalDurMs = dur
                                        videoSizeHolder[0] = readyMp.videoWidth
                                        videoSizeHolder[1] = readyMp.videoHeight
                                        tv.post { applyVideoAspectMatrix(tv, readyMp.videoWidth, readyMp.videoHeight, scaleModeRef[0]) }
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
                                        showControls = true
                                        val endDur = totalDurMs.coerceAtLeast(currentPosMs)
                                        currentPosMs = endDur
                                        OfflineMovieStore.updatePlaybackProgress(context, movie.id, endDur, endDur)
                                    }
                                    setOnErrorListener { _, what, extra ->
                                        playerError = "Định dạng video chưa hỗ trợ phát trực tiếp (mã $what/$extra). Hãy bấm nút \"Mở ngoài\" bằng VLC/MX Player."
                                        showControls = true
                                        true
                                    }
                                    prepareAsync()
                                }
                                mediaPlayerHolder[0] = mp
                            }.onFailure { e ->
                                playerError = "Lỗi mở video: ${e.message}"
                                showControls = true
                            }
                        }

                        override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, width: Int, height: Int) {
                            tv.post { applyVideoAspectMatrix(tv, videoSizeHolder[0], videoSizeHolder[1], scaleModeRef[0]) }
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
                modifier = Modifier.align(Alignment.TopCenter).padding(top = 54.dp)
            ) {
                Text(msg, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp))
            }
        }

        if (showControls) {
            Row(
                Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color(0xCC000000), Color.Transparent)))
                    .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top))
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                IconButton(onClick = { exitPlayer() }, modifier = Modifier.size(38.dp)) {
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
                        scaleMode = when (scaleMode) {
                            VideoScaleMode.FIT -> VideoScaleMode.FILL
                            VideoScaleMode.FILL -> VideoScaleMode.STRETCH
                            VideoScaleMode.STRETCH -> VideoScaleMode.FIT
                        }
                        controlsTick++
                    },
                    shape = RoundedCornerShape(50),
                    color = Color(0xFF00695C)
                ) {
                    Row(
                        Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Icon(Icons.Default.AspectRatio, null, tint = Color.White, modifier = Modifier.size(14.dp))
                        Text(scaleMode.label, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                }
                Surface(
                    onClick = {
                        playbackSpeed = when (playbackSpeed) {
                            1.0f -> 1.25f
                            1.25f -> 1.5f
                            1.5f -> 2.0f
                            else -> 1.0f
                        }
                        controlsTick++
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
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                    )
                }
                IconButton(
                    onClick = {
                        persistNow()
                        OfflineMovieStore.openInExternalPlayer(ctx, movie)
                    },
                    modifier = Modifier.size(36.dp)
                ) {
                    Icon(Icons.Default.OpenInNew, "Mở ngoài", tint = Color.White, modifier = Modifier.size(20.dp))
                }
                IconButton(
                    onClick = { isLandscape = !isLandscape; controlsTick++ },
                    modifier = Modifier.size(36.dp)
                ) {
                    Icon(Icons.Default.ScreenRotation, "Xoay màn hình", tint = Color.White, modifier = Modifier.size(20.dp))
                }
            }

            if (playerError == null) {
                Row(
                    Modifier.align(Alignment.Center),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(18.dp)
                ) {
                    FilledTonalIconButton(
                        onClick = { seekRelative(-10_000L) },
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(Icons.Default.Replay10, "Lùi 10s", modifier = Modifier.size(26.dp))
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
                                    controlsTick++
                                }
                            }
                        },
                        shape = CircleShape,
                        color = Color(0xDD00E676),
                        modifier = Modifier.size(62.dp)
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
                        onClick = { seekRelative(10_000L) },
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(Icons.Default.Forward10, "Tới 10s", modifier = Modifier.size(26.dp))
                    }
                    FilledTonalButton(
                        onClick = { seekRelative(60_000L) },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Text("+1p", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    }
                }
            }

            val displayPos = if (isSeeking) seekDraftMs else currentPosMs
            val sliderMax = totalDurMs.coerceAtLeast(1L).toFloat()
            Column(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xCC000000))))
                    .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))
                    .padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 12.dp)
            ) {
                Slider(
                    value = displayPos.coerceIn(0L, totalDurMs.coerceAtLeast(1L)).toFloat(),
                    onValueChange = { newVal ->
                        isSeeking = true
                        seekDraftMs = newVal.toLong()
                        controlsTick++
                    },
                    onValueChangeFinished = {
                        val target = seekDraftMs.coerceIn(0L, totalDurMs.coerceAtLeast(1L))
                        currentPosMs = target
                        val mp = mediaPlayerHolder[0]
                        if (mp != null && isPreparedHolder[0]) {
                            runCatching { mp.seekTo(target.toInt()) }
                        }
                        isSeeking = false
                        controlsTick++
                        persistNow()
                    },
                    valueRange = 0f..sliderMax,
                    colors = SliderDefaults.colors(
                        thumbColor = Color(0xFF00E676),
                        activeTrackColor = Color(0xFF00E676),
                        inactiveTrackColor = Color(0x66FFFFFF)
                    ),
                    modifier = Modifier.fillMaxWidth().height(34.dp)
                )
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                    Arrangement.SpaceBetween,
                    Alignment.CenterVertically
                ) {
                    Text(
                        OfflineMovieStore.formatTimeMs(displayPos),
                        color = Color.White,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        "Chạm để ẩn nút • Tự lưu đoạn xem dở",
                        color = Color(0xFF69F0AE),
                        fontSize = 10.5.sp
                    )
                    Text(
                        OfflineMovieStore.formatTimeMs(totalDurMs),
                        color = Color.LightGray,
                        fontSize = 12.sp
                    )
                }
            }
        }
    }
}
