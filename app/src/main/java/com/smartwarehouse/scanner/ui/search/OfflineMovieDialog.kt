package com.smartwarehouse.scanner.ui.search

import android.annotation.SuppressLint
import android.app.Activity
import android.content.ClipboardManager
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.graphics.BitmapFactory
import android.net.Uri
import android.webkit.*
import android.widget.VideoView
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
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
    val scope = rememberCoroutineScope()
    val storeVer by OfflineMovieStore.version.collectAsState()

    var query by remember { mutableStateOf("") }
    var showAddDialog by remember { mutableStateOf(false) }
    var activePlayerMovie by remember { mutableStateOf<OfflineMovieItem?>(null) }
    var renamingMovie by remember { mutableStateOf<OfflineMovieItem?>(null) }
    var deletingMovie by remember { mutableStateOf<OfflineMovieItem?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }

    val movies = remember(storeVer) { OfflineMovieStore.loadAll(ctx) }
    val totalBytes = remember(movies) { OfflineMovieStore.totalStorageBytes(ctx) }
    val resumeCandidate = remember(movies) {
        movies.firstOrNull { it.hasValidFile() && it.hasResumePoint() }
    }
    val filtered = remember(movies, query) { movies.filter { it.matchesQuery(query) } }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
                // Header
                Row(
                    Modifier.fillMaxWidth().background(Color(0xFF1A237E)).padding(horizontal = 10.dp, vertical = 7.dp),
                    Arrangement.SpaceBetween,
                    Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Kho Phim & Video Offline", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.5.sp)
                        Text("${movies.size} video • Dung lượng: ${OfflineMovieStore.formatSize(totalBytes)}", color = Color(0xFFC5CAE9), fontSize = 11.sp)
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

                    // Thẻ "Xem tiếp đoạn dở" nổi bật ở trên cùng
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
                        placeholder = { Text("Tìm tên phim hoặc video đã tải...", fontSize = 12.5.sp) },
                        leadingIcon = { Icon(Icons.Default.Search, null, Modifier.size(18.dp)) },
                        trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Icons.Default.Clear, "Xóa") } },
                        modifier = Modifier.fillMaxWidth()
                    )

                    if (filtered.isEmpty()) {
                        Box(Modifier.fillMaxSize(), Alignment.Center) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Icon(Icons.Default.Movie, null, tint = Color.Gray, modifier = Modifier.size(48.dp))
                                Text(
                                    if (movies.isEmpty()) "Chưa có phim hay video nào.\nBấm \"Tải / Thêm\" để tải từ link web hoặc chọn video từ máy."
                                    else "Không tìm thấy video phù hợp.",
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    fontSize = 13.sp
                                )
                                if (movies.isEmpty()) {
                                    Button(onClick = { showAddDialog = true }) {
                                        Icon(Icons.Default.Download, null, Modifier.size(18.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Tải phim / Thêm video ngay", fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                        }
                    } else {
                        LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(bottom = 20.dp)) {
                            items(filtered, key = { it.id }) { mov ->
                                val thumb = remember(mov.thumbPath) { loadMovieThumb(mov.thumbPath) }
                                val valid = mov.hasValidFile()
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
                                                    add(OfflineMovieStore.formatSize(mov.fileSizeBytes))
                                                    if (mov.durationMs > 0L) add("Dài: ${OfflineMovieStore.formatTimeMs(mov.durationMs)}")
                                                }.joinToString(" • ")
                                                Text(meta, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)

                                                val statusLine = when {
                                                    !valid -> "⚠ File video không còn trên máy"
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
                                                IconButton(onClick = { deletingMovie = mov }, modifier = Modifier.size(28.dp)) {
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
                                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            Button(
                                                onClick = { activePlayerMovie = mov },
                                                enabled = valid,
                                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1A237E)),
                                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 2.dp),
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
                                            if (mov.lastPositionMs > 0L) {
                                                OutlinedButton(
                                                    onClick = {
                                                        OfflineMovieStore.resetProgress(ctx, mov.id)
                                                        notice = "Đã đặt lại từ đầu cho [${mov.title}]"
                                                    },
                                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                                    modifier = Modifier.height(34.dp)
                                                ) {
                                                    Text("Xem từ đầu", fontSize = 11.sp)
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
        }
    }

    if (showAddDialog) {
        AddOfflineMovieDialog(
            onAdded = { item ->
                showAddDialog = false
                notice = "Đã lưu [${item.title}] (${OfflineMovieStore.formatSize(item.fileSizeBytes)})"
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
            title = { Text("Xóa phim khỏi máy?") },
            text = { Text("Xóa [${target.title}] để giải phóng ${OfflineMovieStore.formatSize(target.fileSizeBytes)} bộ nhớ?") },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    onClick = {
                        OfflineMovieStore.deleteMovie(ctx, target.id)
                        deletingMovie = null
                        notice = "Đã xóa [${target.title}]"
                    }
                ) { Text("Xóa") }
            },
            dismissButton = { TextButton(onClick = { deletingMovie = null }) { Text("Hủy") } }
        )
    }

    activePlayerMovie?.let { mov ->
        OfflineVideoPlayerDialog(
            movie = mov,
            onDismiss = { activePlayerMovie = null }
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

    val pickVideoFile = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            errorMsg = null
            downloadJob = scope.launch {
                val res = OfflineMovieStore.importFromUri(ctx, uri, titleText) { p -> progress = p }
                downloadJob = null
                res.onSuccess { onAdded(it) }
                    .onFailure { e -> errorMsg = e.message ?: "Lỗi nhập video" }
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
        title = { Text("Tải phim / Thêm video offline", fontSize = 16.sp, fontWeight = FontWeight.Bold) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(
                        selected = tab == 0,
                        onClick = { if (!isBusy) tab = 0 },
                        label = { Text("Tải từ Link / Web", fontSize = 11.5.sp, fontWeight = FontWeight.Bold) },
                        modifier = Modifier.weight(1f)
                    )
                    FilterChip(
                        selected = tab == 1,
                        onClick = { if (!isBusy) tab = 1 },
                        label = { Text("Chọn từ máy", fontSize = 11.5.sp, fontWeight = FontWeight.Bold) },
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
                        "Dán link trang web phim rồi bấm \"Mở web tự bắt link\" và nhấn Play video — app sẽ tự bắt luồng MP4 / M3U8 để tải về.",
                        fontSize = 11.5.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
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
                        Text("Tải trực tiếp từ link này", fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
                    }
                } else {
                    Text(
                        "Chọn video MP4, MKV, TS đã tải sẵn trong thư mục Download hoặc Telegram của điện thoại để đưa vào trình phát tự lưu đoạn xem dở.",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Button(
                        enabled = !isBusy,
                        onClick = { pickVideoFile.launch("video/*") },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1A237E)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.VideoFile, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Chọn file video trong máy", fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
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

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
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

@Composable
private fun OfflineVideoPlayerDialog(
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
    var resumeBanner by remember {
        mutableStateOf(
            if (movie.hasResumePoint()) "Tiếp tục đoạn xem dở: ${OfflineMovieStore.formatTimeMs(movie.lastPositionMs)}" else null
        )
    }
    var videoViewRef by remember { mutableStateOf<VideoView?>(null) }

    // Tự xoay ngang toàn màn hình khi xem phim, trả về dọc khi thoát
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
    }

    fun persistNow() {
        val vv = videoViewRef
        val pos = runCatching { vv?.currentPosition?.toLong() }.getOrNull()?.takeIf { it > 0L } ?: currentPosMs
        val dur = runCatching { vv?.duration?.toLong() }.getOrNull()?.takeIf { it > 0L } ?: totalDurMs
        if (pos > 0L) {
            currentPosMs = pos
            OfflineMovieStore.updatePlaybackProgress(ctx, movie.id, pos, dur)
        }
    }

    // Tự động lưu vị trí xem khi thoát app / nhấn Home / khóa màn hình
    DisposableEffect(lifecycleOwner, movie.id) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) {
                persistNow()
                runCatching { videoViewRef?.pause() }
                isPlaying = false
            } else if (event == Lifecycle.Event.ON_RESUME) {
                if (currentPosMs > 0L) {
                    runCatching { videoViewRef?.seekTo(currentPosMs.toInt()) }
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            persistNow()
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    // Cập nhật thanh thời gian & tự lưu định kỳ mỗi 3 giây
    LaunchedEffect(movie.id, isPlaying) {
        var tick = 0
        while (true) {
            kotlinx.coroutines.delay(1000L)
            val vv = videoViewRef ?: continue
            val p = runCatching { vv.currentPosition.toLong() }.getOrDefault(currentPosMs)
            val d = runCatching { vv.duration.toLong() }.getOrDefault(totalDurMs)
            if (d > 0L) totalDurMs = d
            if (p >= 0L) currentPosMs = p
            tick++
            if (tick % 3 == 0 && p > 0L) {
                OfflineMovieStore.updatePlaybackProgress(ctx, movie.id, p, totalDurMs)
            }
            if (resumeBanner != null && tick >= 4) {
                resumeBanner = null
            }
        }
    }

    fun seekRelative(deltaMs: Long) {
        val vv = videoViewRef ?: return
        val maxD = if (totalDurMs > 0L) totalDurMs else Long.MAX_VALUE
        val target = (currentPosMs + deltaMs).coerceIn(0L, maxD)
        vv.seekTo(target.toInt())
        currentPosMs = target
        OfflineMovieStore.updatePlaybackProgress(ctx, movie.id, target, totalDurMs)
    }

    Dialog(
        onDismissRequest = { persistNow(); onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(Modifier.fillMaxSize(), color = Color.Black) {
            Box(
                Modifier.fillMaxSize().clickable { showControls = !showControls },
                contentAlignment = Alignment.Center
            ) {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { context ->
                        VideoView(context).apply {
                            setVideoURI(Uri.fromFile(File(movie.localPath)))
                            setOnPreparedListener { mp ->
                                val dur = mp.duration.toLong()
                                if (dur > 0L) totalDurMs = dur
                                val startAt = (if (movie.isCompleted()) 0L else (currentPosMs - 2000L)).coerceAtLeast(0L)
                                if (startAt > 0L) {
                                    seekTo(startAt.toInt())
                                }
                                runCatching {
                                    mp.playbackParams = mp.playbackParams.setSpeed(playbackSpeed)
                                }
                                start()
                                isPlaying = true
                            }
                            setOnCompletionListener {
                                isPlaying = false
                                val endDur = totalDurMs.coerceAtLeast(currentPosMs)
                                currentPosMs = endDur
                                OfflineMovieStore.updatePlaybackProgress(ctx, movie.id, endDur, endDur)
                            }
                            videoViewRef = this
                        }
                    }
                )

                resumeBanner?.let { msg ->
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = Color(0xCC1B5E20),
                        modifier = Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 54.dp)
                    ) {
                        Text(msg, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp))
                    }
                }

                if (showControls) {
                    // Thanh điều khiển trên cùng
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
                                val vv = videoViewRef
                                if (vv != null && vv.isPlaying) {
                                    // Restart with new speed cleanly if supported
                                    val p = vv.currentPosition
                                    vv.pause()
                                    vv.seekTo(p)
                                    vv.start()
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
                        IconButton(onClick = { isLandscape = !isLandscape }) {
                            Icon(Icons.Default.ScreenRotation, "Xoay màn hình", tint = Color.White)
                        }
                    }

                    // Cụm nút giữa màn hình: -15s | Play/Pause | +15s | +1 phút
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
                                val vv = videoViewRef
                                if (vv != null) {
                                    if (vv.isPlaying) {
                                        vv.pause()
                                        isPlaying = false
                                        persistNow()
                                    } else {
                                        vv.start()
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

                    // Thanh tua thời gian phía dưới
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
                                videoViewRef?.seekTo(target.toInt())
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
                            Text("Tự động lưu vị trí khi thoát", color = Color(0xFF69F0AE), fontSize = 10.5.sp)
                            Text(OfflineMovieStore.formatTimeMs(totalDurMs), color = Color.LightGray, fontSize = 11.5.sp)
                        }
                    }
                }
            }
        }
    }
}
