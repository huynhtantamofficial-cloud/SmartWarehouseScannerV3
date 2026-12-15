package com.smartwarehouse.scanner.search

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.*
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlin.coroutines.coroutineContext

data class OfflineMovieItem(
    val id: String = UUID.randomUUID().toString(),
    val title: String = "",
    val sourceUrl: String = "",
    val localPath: String = "",
    val contentUri: String = "",
    val relativeFolder: String = "Download/SmartWarehousePhim",
    val thumbPath: String = "",
    val fileSizeBytes: Long = 0L,
    val durationMs: Long = 0L,
    val lastPositionMs: Long = 0L,
    val addedAtMs: Long = System.currentTimeMillis(),
    val lastWatchedAtMs: Long = 0L
) {
    fun resolvePlayableUri(ctx: Context): Uri? {
        if (contentUri.isNotBlank()) {
            val u = runCatching { Uri.parse(contentUri) }.getOrNull()
            if (u != null) {
                val ok = runCatching {
                    ctx.contentResolver.openAssetFileDescriptor(u, "r")?.use { it.length != 0L } ?: false
                }.getOrDefault(false)
                if (ok) return u
            }
        }
        if (localPath.isNotBlank()) {
            val f = File(localPath)
            if (f.exists() && f.length() > 0L) return Uri.fromFile(f)
        }
        return null
    }

    fun hasValidFile(ctx: Context): Boolean = resolvePlayableUri(ctx) != null

    fun progressFraction(): Float {
        if (durationMs <= 0L || lastPositionMs <= 0L) return 0f
        return (lastPositionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
    }

    fun isCompleted(): Boolean = durationMs > 10_000L && lastPositionMs >= (durationMs * 0.96).toLong()

    fun hasResumePoint(): Boolean = lastPositionMs >= 3_000L && !isCompleted()

    fun matchesQuery(q: String): Boolean {
        val toks = q.trim().lowercase().split(Regex("\\s+")).filter { it.isNotBlank() }
        if (toks.isEmpty()) return true
        val blob = "$title $sourceUrl $relativeFolder".lowercase()
        return toks.all { blob.contains(it) }
    }
}

data class MovieDownloadProgress(
    val percent: Int = 0,
    val downloadedBytes: Long = 0L,
    val detail: String = ""
)

object OfflineMovieStore {
    const val PUBLIC_SUBFOLDER = "SmartWarehousePhim"
    private val dbLock = Any()
    private val _version = MutableStateFlow(0)
    val version: StateFlow<Int> = _version.asStateFlow()

    private fun dbFile(ctx: Context) = File(ctx.filesDir, "offline_movies_db.json")

    // Chỉ lưu ảnh bìa nhỏ (~15 KB/ảnh) trong app để không làm nặng dung lượng ứng dụng
    fun thumbDir(ctx: Context): File = File(ctx.filesDir, "offline_movie_thumbs").apply {
        if (!exists()) mkdirs()
        File(this, ".nomedia").apply { if (!exists()) createNewFile() }
    }

    private fun legacyInternalDir(ctx: Context): File = File(ctx.filesDir, "offline_movies")

    fun formatTimeMs(ms: Long): String {
        val totalSec = (ms.coerceAtLeast(0L)) / 1000L
        val h = totalSec / 3600L
        val m = (totalSec % 3600L) / 60L
        val s = totalSec % 60L
        return if (h > 0L) String.format(Locale.US, "%d:%02d:%02d", h, m, s)
        else String.format(Locale.US, "%02d:%02d", m, s)
    }

    fun formatSize(bytes: Long): String = when {
        bytes >= 1024L * 1024L * 1024L -> String.format(Locale.US, "%.2f GB", bytes / 1073741824.0)
        bytes >= 1024L * 1024L -> String.format(Locale.US, "%.1f MB", bytes / 1048576.0)
        bytes >= 1024L -> "${bytes / 1024L} KB"
        else -> "$bytes B"
    }

    fun loadAll(ctx: Context): List<OfflineMovieItem> = synchronized(dbLock) {
        runCatching {
            val f = dbFile(ctx)
            if (!f.exists()) return emptyList()
            val arr = JSONArray(f.readText())
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                OfflineMovieItem(
                    id = o.optString("id").ifBlank { UUID.randomUUID().toString() },
                    title = o.optString("title", "Video chưa đặt tên"),
                    sourceUrl = o.optString("sourceUrl", ""),
                    localPath = o.optString("localPath", ""),
                    contentUri = o.optString("contentUri", ""),
                    relativeFolder = o.optString("relativeFolder", "Download/$PUBLIC_SUBFOLDER"),
                    thumbPath = o.optString("thumbPath", ""),
                    fileSizeBytes = o.optLong("fileSizeBytes", 0L),
                    durationMs = o.optLong("durationMs", 0L),
                    lastPositionMs = o.optLong("lastPositionMs", 0L),
                    addedAtMs = o.optLong("addedAtMs", System.currentTimeMillis()),
                    lastWatchedAtMs = o.optLong("lastWatchedAtMs", 0L)
                )
            }.sortedWith(compareByDescending<OfflineMovieItem> { it.lastWatchedAtMs }.thenByDescending { it.addedAtMs })
        }.getOrDefault(emptyList())
    }

    fun saveAll(ctx: Context, list: List<OfflineMovieItem>) {
        synchronized(dbLock) {
            val arr = JSONArray()
            list.forEach { m ->
                arr.put(
                    JSONObject()
                        .put("id", m.id)
                        .put("title", m.title)
                        .put("sourceUrl", m.sourceUrl)
                        .put("localPath", m.localPath)
                        .put("contentUri", m.contentUri)
                        .put("relativeFolder", m.relativeFolder)
                        .put("thumbPath", m.thumbPath)
                        .put("fileSizeBytes", m.fileSizeBytes)
                        .put("durationMs", m.durationMs)
                        .put("lastPositionMs", m.lastPositionMs)
                        .put("addedAtMs", m.addedAtMs)
                        .put("lastWatchedAtMs", m.lastWatchedAtMs)
                )
            }
            dbFile(ctx).writeText(arr.toString())
        }
        _version.value = _version.value + 1
    }

    fun updatePlaybackProgress(ctx: Context, id: String, positionMs: Long, durationMs: Long = 0L) {
        if (id.isBlank()) return
        val all = loadAll(ctx)
        val cur = all.firstOrNull { it.id == id } ?: return
        val validPos = positionMs.coerceAtLeast(0L)
        val validDur = if (durationMs > 0L) durationMs else cur.durationMs
        val clampedPos = if (validDur > 0L) validPos.coerceAtMost(validDur) else validPos
        val next = all.map {
            if (it.id == id) it.copy(
                lastPositionMs = clampedPos,
                durationMs = validDur,
                lastWatchedAtMs = System.currentTimeMillis()
            ) else it
        }
        saveAll(ctx, next)
    }

    fun renameMovie(ctx: Context, id: String, newTitle: String) {
        val clean = newTitle.trim()
        if (clean.isEmpty()) return
        val next = loadAll(ctx).map { if (it.id == id) it.copy(title = clean) else it }
        saveAll(ctx, next)
    }

    fun resetProgress(ctx: Context, id: String) {
        val next = loadAll(ctx).map { if (it.id == id) it.copy(lastPositionMs = 0L) else it }
        saveAll(ctx, next)
    }

    fun deleteMovie(ctx: Context, id: String, alsoDeleteDeviceFile: Boolean = true) {
        val all = loadAll(ctx)
        val target = all.firstOrNull { it.id == id }
        if (target != null) {
            if (target.thumbPath.isNotBlank()) runCatching { File(target.thumbPath).delete() }
            if (alsoDeleteDeviceFile) {
                if (target.localPath.isNotBlank()) runCatching { File(target.localPath).delete() }
                if (target.contentUri.isNotBlank()) {
                    runCatching { ctx.contentResolver.delete(Uri.parse(target.contentUri), null, null) }
                }
            }
        }
        saveAll(ctx, all.filterNot { it.id == id })
    }

    fun openInExternalPlayer(ctx: Context, movie: OfflineMovieItem): Result<Unit> = runCatching {
        val rawUri = movie.resolvePlayableUri(ctx) ?: error("Không tìm thấy file video")
        val shareUri = if (rawUri.scheme == "file") {
            val f = File(rawUri.path.orEmpty())
            FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", f)
        } else rawUri
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(shareUri, "video/*")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        ctx.startActivity(Intent.createChooser(intent, "Chọn trình phát video").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    private data class PublicOutputTarget(
        val contentUri: Uri?,
        val filePath: String,
        val outputStream: OutputStream,
        val markComplete: () -> Unit,
        val cleanupOnFail: () -> Unit
    )

    @Suppress("DEPRECATION")
    private fun openPublicDownloadTarget(ctx: Context, fileName: String, mimeType: String): PublicOutputTarget {
        val safeName = fileName.replace(Regex("[^A-Za-z0-9._\\- ]"), "_").trim().ifBlank { "video_${System.currentTimeMillis()}.mp4" }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val cv = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, safeName)
                put(MediaStore.Downloads.MIME_TYPE, mimeType)
                put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/$PUBLIC_SUBFOLDER")
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val resolver = ctx.contentResolver
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv)
                ?: error("Không tạo được file trong thư mục Download/$PUBLIC_SUBFOLDER")
            val os = resolver.openOutputStream(uri) ?: error("Không mở được luồng ghi vào Download")
            val expectedPublicPath = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                "$PUBLIC_SUBFOLDER/$safeName"
            ).absolutePath
            return PublicOutputTarget(
                contentUri = uri,
                filePath = expectedPublicPath,
                outputStream = os,
                markComplete = {
                    val doneCv = ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }
                    runCatching { resolver.update(uri, doneCv, null, null) }
                },
                cleanupOnFail = {
                    runCatching { resolver.delete(uri, null, null) }
                }
            )
        } else {
            @Suppress("DEPRECATION")
            val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), PUBLIC_SUBFOLDER).apply { mkdirs() }
            val outFile = File(dir, safeName)
            return PublicOutputTarget(
                contentUri = Uri.fromFile(outFile),
                filePath = outFile.absolutePath,
                outputStream = FileOutputStream(outFile),
                markComplete = {},
                cleanupOnFail = { runCatching { outFile.delete() } }
            )
        }
    }

    /**
     * Tự động dời các phim cũ đang nằm trong bộ nhớ nội bộ của app (ctx.filesDir/offline_movies)
     * ra thư mục công cộng Download/SmartWarehousePhim để giải phóng dung lượng app ngay lập tức.
     */
    suspend fun migrateInternalMoviesToPublicStorage(
        ctx: Context,
        onStatus: (String) -> Unit = {}
    ): Int = withContext(Dispatchers.IO) {
        val oldDir = legacyInternalDir(ctx)
        if (!oldDir.exists()) return@withContext 0
        val internalFiles = oldDir.listFiles()?.filter { it.isFile && it.name != ".nomedia" && it.length() > 0L }.orEmpty()
        if (internalFiles.isEmpty()) return@withContext 0

        val all = loadAll(ctx).toMutableList()
        var movedCount = 0

        for (f in internalFiles) {
            val isThumb = f.name.startsWith("thumb_")
            if (isThumb) {
                val dstThumb = File(thumbDir(ctx), f.name)
                runCatching { f.copyTo(dstThumb, overwrite = true); f.delete() }
                for (i in all.indices) {
                    if (all[i].thumbPath == f.absolutePath) {
                        all[i] = all[i].copy(thumbPath = dstThumb.absolutePath)
                    }
                }
                continue
            }

            withContext(Dispatchers.Main) { onStatus("Đang chuyển [${f.name}] ra bộ nhớ ngoài Download/$PUBLIC_SUBFOLDER...") }
            val mime = when (f.extension.lowercase()) {
                "mkv" -> "video/x-matroska"
                "webm" -> "video/webm"
                "ts" -> "video/mp2t"
                else -> "video/mp4"
            }
            val matchedIdx = all.indexOfFirst { it.localPath == f.absolutePath }
            val niceBaseName = if (matchedIdx >= 0 && all[matchedIdx].title.isNotBlank()) {
                "${all[matchedIdx].title}.${f.extension.ifBlank { "mp4" }}"
            } else f.name

            val target = runCatching { openPublicDownloadTarget(ctx, niceBaseName, mime) }.getOrNull() ?: continue
            val copyOk = runCatching {
                FileInputStream(f).use { inp ->
                    BufferedOutputStream(target.outputStream, 65536).use { out ->
                        inp.copyTo(out, 65536)
                        out.flush()
                    }
                }
                target.markComplete()
                true
            }.getOrElse {
                target.cleanupOnFail()
                false
            }

            if (copyOk) {
                val newUriStr = target.contentUri?.toString().orEmpty()
                val newPath = if (File(target.filePath).exists()) target.filePath else ""
                f.delete()
                movedCount++
                if (matchedIdx >= 0) {
                    all[matchedIdx] = all[matchedIdx].copy(
                        localPath = newPath,
                        contentUri = newUriStr,
                        relativeFolder = "Download/$PUBLIC_SUBFOLDER"
                    )
                }
            }
        }
        saveAll(ctx, all)
        movedCount
    }

    private fun extractVideoMetaAndThumb(ctx: Context, uri: Uri, id: String): Pair<Long, String> {
        var duration = 0L
        var thumbOut = ""
        val retriever = MediaMetadataRetriever()
        try {
            if (uri.scheme == "file") {
                retriever.setDataSource(uri.path)
            } else {
                retriever.setDataSource(ctx, uri)
            }
            duration = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            val frameTimeUs = if (duration > 10_000L) 5_000_000L else 1_000_000L
            val bmp = retriever.getFrameAtTime(frameTimeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                ?: retriever.getFrameAtTime(0L)
            if (bmp != null) {
                val tf = File(thumbDir(ctx), "thumb_$id.jpg")
                val scale = (420f / maxOf(bmp.width, bmp.height).coerceAtLeast(1)).coerceAtMost(1f)
                val scaled = if (scale < 1f) {
                    Bitmap.createScaledBitmap(
                        bmp,
                        (bmp.width * scale).toInt().coerceAtLeast(1),
                        (bmp.height * scale).toInt().coerceAtLeast(1),
                        true
                    ).also { bmp.recycle() }
                } else bmp
                FileOutputStream(tf).use { out -> scaled.compress(Bitmap.CompressFormat.JPEG, 75, out) }
                scaled.recycle()
                thumbOut = tf.absolutePath
            }
        } catch (_: Exception) {
        } finally {
            runCatching { retriever.release() }
        }
        return duration to thumbOut
    }

    /**
     * Liên kết trực tiếp video có sẵn trong bộ nhớ điện thoại — KHÔNG copy nhân bản làm nặng app!
     */
    suspend fun linkFromDeviceUri(
        ctx: Context,
        uri: Uri,
        customTitle: String = ""
    ): Result<OfflineMovieItem> = withContext(Dispatchers.IO) {
        runCatching {
            runCatching {
                ctx.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val id = UUID.randomUUID().toString()
            var displayName = ""
            var sizeBytes = 0L
            ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    displayName = c.getString(0).orEmpty()
                    if (!c.isNull(1)) sizeBytes = c.getLong(1)
                }
            }
            if (sizeBytes <= 0L) {
                sizeBytes = ctx.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length.coerceAtLeast(0L) } ?: 0L
            }
            val rawName = displayName.ifBlank { uri.lastPathSegment?.substringAfterLast('/').orEmpty() }
            val title = customTitle.trim().ifBlank {
                rawName.substringBeforeLast('.').ifBlank { "Video_${ship32Fmt(System.currentTimeMillis(), "ddMM_HHmm")}" }
            }
            val (dur, thumb) = extractVideoMetaAndThumb(ctx, uri, id)
            val item = OfflineMovieItem(
                id = id,
                title = title,
                localPath = if (uri.scheme == "file") uri.path.orEmpty() else "",
                contentUri = uri.toString(),
                relativeFolder = "Bộ nhớ máy (Liên kết trực tiếp)",
                thumbPath = thumb,
                fileSizeBytes = sizeBytes,
                durationMs = dur,
                addedAtMs = System.currentTimeMillis()
            )
            saveAll(ctx, listOf(item) + loadAll(ctx))
            item
        }
    }

    private fun deriveOrigin(urlStr: String): String = runCatching {
        val u = URL(urlStr)
        val portPart = if (u.port > 0 && u.port != u.defaultPort) ":${u.port}" else ""
        "${u.protocol}://${u.host}$portPart"
    }.getOrDefault("")

    private fun openStreamConn(
        urlStr: String,
        referer: String = "",
        cookie: String = "",
        origin: String = "",
        userAgent: String = ""
    ): HttpURLConnection {
        var currentUrl = urlStr
        var redirects = 0
        val effectiveUa = userAgent.ifBlank {
            "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0 Mobile Safari/537.36"
        }
        val effectiveOrigin = origin.ifBlank { if (referer.isNotBlank()) deriveOrigin(referer) else "" }
        while (redirects < 6) {
            val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = 20000
                readTimeout = 35000
                setRequestProperty("User-Agent", effectiveUa)
                setRequestProperty("Accept", "*/*")
                setRequestProperty("Accept-Language", "vi-VN,vi;q=0.9,en-US;q=0.8")
                if (referer.isNotBlank()) setRequestProperty("Referer", referer)
                if (effectiveOrigin.isNotBlank()) setRequestProperty("Origin", effectiveOrigin)
                if (cookie.isNotBlank()) setRequestProperty("Cookie", cookie)
            }
            val code = conn.responseCode
            if (code in 301..308) {
                val loc = conn.getHeaderField("Location").orEmpty()
                conn.disconnect()
                if (loc.isBlank()) error("Link chuyển hướng rỗng")
                currentUrl = URL(URL(currentUrl), loc).toString()
                redirects++
            } else {
                return conn
            }
        }
        error("Quá nhiều lượt chuyển hướng HTTP")
    }

    suspend fun downloadFromUrl(
        ctx: Context,
        rawUrl: String,
        customTitle: String = "",
        referer: String = "",
        cookie: String = "",
        origin: String = "",
        userAgent: String = "",
        inlinePlaylist: String = "",
        onProgress: (MovieDownloadProgress) -> Unit
    ): Result<OfflineMovieItem> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanUrl = rawUrl.trim()
            require(cleanUrl.startsWith("http://", true) || cleanUrl.startsWith("https://", true)) {
                "Link không hợp lệ (cần bắt đầu bằng http:// hoặc https://)"
            }
            val id = UUID.randomUUID().toString()
            val guessedName = cleanUrl.substringBefore('?').substringAfterLast('/')
                .substringBeforeLast('.').replace(Regex("[^A-Za-z0-9_\\- ]"), " ").trim()
            val title = customTitle.trim().ifBlank {
                guessedName.takeIf { it.length >= 2 } ?: "Phim_${ship32Fmt(System.currentTimeMillis(), "ddMM_HHmm")}"
            }

            val stamp = ship32Fmt(System.currentTimeMillis(), "yyyyMMdd_HHmm")
            val target: PublicOutputTarget
            var finalBytes = 0L

            if (inlinePlaylist.trimStart().startsWith("#EXTM3U")) {
                onProgress(MovieDownloadProgress(1, 0L, "Đang xử lý danh sách phát HLS từ trình phát..."))
                target = openPublicDownloadTarget(ctx, "${title}_$stamp.ts", "video/mp2t")
                try {
                    finalBytes = downloadHlsToStream(
                        basePlaylistUrl = cleanUrl,
                        rawPlaylist = inlinePlaylist,
                        referer = referer,
                        cookie = cookie,
                        origin = origin,
                        userAgent = userAgent,
                        rawOutStream = target.outputStream,
                        onProgress = onProgress
                    )
                    target.markComplete()
                } catch (e: Throwable) {
                    target.cleanupOnFail()
                    throw e
                }
            } else {
            onProgress(MovieDownloadProgress(0, 0L, "Đang kết nối máy chủ video..."))
            val conn = openStreamConn(cleanUrl, referer, cookie, origin, userAgent)
            val code = conn.responseCode
            if (code !in 200..299) {
                conn.disconnect()
                error("Máy chủ từ chối tải (HTTP $code). Hãy mở trang web rồi bấm Play để lấy phiên tải mới.")
            }
            val contentType = conn.contentType.orEmpty().lowercase()
            val finalUrl = conn.url.toString()
            val pbStream = PushbackInputStream(conn.inputStream, 512)
            val headBuf = ByteArray(512)
            val headRead = pbStream.read(headBuf)
            val headText = if (headRead > 0) String(headBuf, 0, headRead, Charsets.UTF_8).trimStart() else ""
            if (headRead > 0) pbStream.unread(headBuf, 0, headRead)

            val isM3u8 = finalUrl.substringBefore('?').endsWith(".m3u8", true) ||
                contentType.contains("mpegurl") ||
                contentType.contains("x-mpegurl") ||
                headText.startsWith("#EXTM3U")

            if (isM3u8) {
                val playlistText = pbStream.bufferedReader().use { it.readText() }
                conn.disconnect()
                target = openPublicDownloadTarget(ctx, "${title}_$stamp.ts", "video/mp2t")
                try {
                    finalBytes = downloadHlsToStream(
                        basePlaylistUrl = finalUrl,
                        rawPlaylist = playlistText,
                        referer = referer,
                        cookie = cookie,
                        origin = origin,
                        userAgent = userAgent,
                        rawOutStream = target.outputStream,
                        onProgress = onProgress
                    )
                    target.markComplete()
                } catch (e: Throwable) {
                    target.cleanupOnFail()
                    throw e
                }
            } else {
                if (contentType.contains("text/html") || headText.startsWith("<!DOCTYPE", true) || headText.startsWith("<html", true)) {
                    runCatching { pbStream.close() }
                    conn.disconnect()
                    error("Đây là link trang web HTML. Bấm \"Mở web tự bắt link phim\" rồi nhấn Play video để bắt link tải!")
                }
                val (ext, mime) = when {
                    finalUrl.substringBefore('?').endsWith(".mkv", true) -> "mkv" to "video/x-matroska"
                    finalUrl.substringBefore('?').endsWith(".webm", true) -> "webm" to "video/webm"
                    finalUrl.substringBefore('?').endsWith(".ts", true) -> "ts" to "video/mp2t"
                    else -> "mp4" to "video/mp4"
                }
                target = openPublicDownloadTarget(ctx, "${title}_$stamp.$ext", mime)
                val totalLen = conn.contentLengthLong
                try {
                    pbStream.use { inp ->
                        BufferedOutputStream(target.outputStream, 65536).use { out ->
                            val buf = ByteArray(32768)
                            var downloaded = 0L
                            var n: Int
                            while (inp.read(buf).also { n = it } > 0) {
                                coroutineContext.ensureActive()
                                out.write(buf, 0, n)
                                downloaded += n
                                val pct = if (totalLen > 0L) ((downloaded * 100L) / totalLen).toInt().coerceIn(0, 99) else 0
                                val msg = if (totalLen > 0L) "Đang lưu Download/$PUBLIC_SUBFOLDER: ${formatSize(downloaded)} / ${formatSize(totalLen)} ($pct%)"
                                else "Đang lưu Download/$PUBLIC_SUBFOLDER: ${formatSize(downloaded)}"
                                onProgress(MovieDownloadProgress(pct, downloaded, msg))
                            }
                            out.flush()
                            finalBytes = downloaded
                        }
                    }
                    target.markComplete()
                } catch (e: Throwable) {
                    target.cleanupOnFail()
                    throw e
                } finally {
                    conn.disconnect()
                }
            }

            }

            require(finalBytes > 10_240L) {
                target.cleanupOnFail()
                "File tải về trống hoặc bị chặn bởi máy chủ."
            }

            val playableUri = target.contentUri ?: Uri.fromFile(File(target.filePath))
            onProgress(MovieDownloadProgress(99, finalBytes, "Đang tạo ảnh bìa & kiểm tra thời lượng..."))
            val (dur, thumb) = extractVideoMetaAndThumb(ctx, playableUri, id)
            val resolvedLocalPath = if (File(target.filePath).exists()) target.filePath else ""

            val item = OfflineMovieItem(
                id = id,
                title = title,
                sourceUrl = cleanUrl,
                localPath = resolvedLocalPath,
                contentUri = target.contentUri?.toString().orEmpty(),
                relativeFolder = "Download/$PUBLIC_SUBFOLDER",
                thumbPath = thumb,
                fileSizeBytes = finalBytes,
                durationMs = dur,
                addedAtMs = System.currentTimeMillis()
            )
            saveAll(ctx, listOf(item) + loadAll(ctx))
            onProgress(MovieDownloadProgress(100, finalBytes, "Đã lưu vào Download/$PUBLIC_SUBFOLDER (${formatSize(finalBytes)})!"))
            item
        }
    }

    private suspend fun fetchBytesWithRetry(
        urlStr: String,
        referer: String,
        cookie: String,
        origin: String,
        userAgent: String,
        maxRetries: Int = 2
    ): ByteArray {
        var lastErr: Throwable? = null
        for (attempt in 0..maxRetries) {
            coroutineContext.ensureActive()
            try {
                val sConn = openStreamConn(urlStr, referer, cookie, origin, userAgent)
                val code = sConn.responseCode
                if (code !in 200..299) {
                    sConn.disconnect()
                    error("HTTP $code")
                }
                val bytes = sConn.inputStream.use { it.readBytes() }
                sConn.disconnect()
                if (bytes.isNotEmpty()) return bytes
                error("Đoạn rỗng")
            } catch (e: Throwable) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                lastErr = e
                if (attempt < maxRetries) delay(350L * (attempt + 1))
            }
        }
        throw lastErr ?: IllegalStateException("Lỗi tải đoạn video")
    }

    /**
     * Nhiều web phim (như animevietsub) chèn header ảnh giả (PNG/JPG/GIF) vào đầu mỗi đoạn .ts
     * để đánh lừa trình tải. Hàm này tự tìm byte đồng bộ MPEG-TS (0x47 lặp mỗi 188 byte) và cắt bỏ phần rác đầu.
     */
    private fun stripFakeImageHeaderFromTs(data: ByteArray): ByteArray {
        val len = data.size
        if (len < 377) return data
        // Nếu đã bắt đầu chuẩn bằng gói MPEG-TS (0x47 ... 0x47) thì giữ nguyên
        if (data[0] == 0x47.toByte() && data[188] == 0x47.toByte()) return data
        val searchLimit = minOf(len - 377, 4096)
        for (i in 1..searchLimit) {
            if (data[i] == 0x47.toByte() && data[i + 188] == 0x47.toByte() && data[i + 376] == 0x47.toByte()) {
                return data.copyOfRange(i, len)
            }
        }
        return data
    }

    private suspend fun downloadHlsToStream(
        basePlaylistUrl: String,
        rawPlaylist: String,
        referer: String,
        cookie: String,
        origin: String,
        userAgent: String,
        rawOutStream: OutputStream,
        onProgress: (MovieDownloadProgress) -> Unit
    ): Long {
        var currentUrl = basePlaylistUrl
        var text = rawPlaylist

        if (text.contains("#EXT-X-STREAM-INF")) {
            val lines = text.lines()
            var bestBw = -1L
            var bestUri = ""
            for (i in lines.indices) {
                val ln = lines[i].trim()
                if (ln.startsWith("#EXT-X-STREAM-INF")) {
                    val bw = Regex("BANDWIDTH=(\\d+)").find(ln)?.groupValues?.get(1)?.toLongOrNull() ?: 0L
                    val nextUri = lines.drop(i + 1).firstOrNull { it.trim().isNotEmpty() && !it.trim().startsWith("#") }?.trim().orEmpty()
                    if (nextUri.isNotEmpty() && bw >= bestBw) {
                        bestBw = bw
                        bestUri = nextUri
                    }
                }
            }
            require(bestUri.isNotEmpty()) { "Không tìm thấy luồng phát trong danh sách m3u8" }
            currentUrl = URL(URL(currentUrl), bestUri).toString()
            val subConn = openStreamConn(currentUrl, referer, cookie, origin, userAgent)
            if (subConn.responseCode !in 200..299) {
                subConn.disconnect()
                error("Lỗi mở luồng chất lượng cao (HTTP ${subConn.responseCode})")
            }
            text = subConn.inputStream.bufferedReader().use { it.readText() }
            subConn.disconnect()
        }

        val baseObj = URL(currentUrl)
        val segments = mutableListOf<String>()
        var aesKeyBytes: ByteArray? = null
        var explicitIv: ByteArray? = null
        var mediaSeq = 0L

        for (rawLine in text.lines()) {
            val line = rawLine.trim()
            if (line.isEmpty()) continue
            if (line.startsWith("#EXT-X-MAP:")) {
                val mapUri = Regex("URI=\"([^\"]+)\"").find(line)?.groupValues?.get(1).orEmpty()
                if (mapUri.isNotEmpty()) {
                    segments.add(0, URL(baseObj, mapUri).toString())
                }
            } else if (line.startsWith("#EXT-X-MEDIA-SEQUENCE:")) {
                mediaSeq = line.substringAfter(':').trim().toLongOrNull() ?: 0L
            } else if (line.startsWith("#EXT-X-KEY:")) {
                val method = Regex("METHOD=([^,]+)").find(line)?.groupValues?.get(1)?.trim().orEmpty()
                if (method.equals("SAMPLE-AES", true) || method.contains("DRM", true)) {
                    error("Video này có khóa bản quyền DRM cấp phần cứng, không thể tải offline.")
                }
                if (method.equals("AES-128", true)) {
                    val keyUri = Regex("URI=\"([^\"]+)\"").find(line)?.groupValues?.get(1).orEmpty()
                    if (keyUri.isNotEmpty()) {
                        val fullKeyUrl = URL(baseObj, keyUri).toString()
                        val kConn = openStreamConn(fullKeyUrl, referer, cookie, origin, userAgent)
                        if (kConn.responseCode in 200..299) {
                            aesKeyBytes = kConn.inputStream.use { it.readBytes() }
                        }
                        kConn.disconnect()
                    }
                    val ivHex = Regex("IV=0x([0-9A-Fa-f]+)").find(line)?.groupValues?.get(1).orEmpty()
                    if (ivHex.length == 32) {
                        explicitIv = ByteArray(16) { idx -> ivHex.substring(idx * 2, idx * 2 + 2).toInt(16).toByte() }
                    }
                }
            } else if (!line.startsWith("#")) {
                segments += URL(baseObj, line).toString()
            }
        }

        require(segments.isNotEmpty()) { "Không tìm thấy phân đoạn video nào trong link m3u8" }
        var downloadedBytes = 0L
        val totalSegs = segments.size
        val batchSize = 6 // Tải song song 6 luồng cùng lúc để vượt kịp link tự hủy theo thời gian

        BufferedOutputStream(rawOutStream, 131072).use { out ->
            var startIdx = 0
            while (startIdx < totalSegs) {
                coroutineContext.ensureActive()
                val endIdx = (startIdx + batchSize).coerceAtMost(totalSegs)
                val batchResults = coroutineScope {
                    (startIdx until endIdx).map { segIdx ->
                        async(Dispatchers.IO) {
                            var segBytes = fetchBytesWithRetry(segments[segIdx], referer, cookie, origin, userAgent)
                            val key = aesKeyBytes
                            if (key != null && key.size == 16) {
                                val iv = explicitIv ?: ByteArray(16).also { arr ->
                                    val seq = mediaSeq + segIdx
                                    for (b in 0..7) arr[15 - b] = ((seq shr (b * 8)) and 0xFF).toByte()
                                }
                                val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
                                cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv))
                                segBytes = cipher.doFinal(segBytes)
                            }
                            stripFakeImageHeaderFromTs(segBytes)
                        }
                    }.awaitAll()
                }
                for (segBytes in batchResults) {
                    out.write(segBytes)
                    downloadedBytes += segBytes.size
                }
                startIdx = endIdx
                val pct = ((startIdx * 100) / totalSegs).coerceIn(1, 99)
                onProgress(
                    MovieDownloadProgress(
                        percent = pct,
                        downloadedBytes = downloadedBytes,
                        detail = "Đang tải nhanh 6 luồng • $startIdx/$totalSegs đoạn (${formatSize(downloadedBytes)} • $pct%)"
                    )
                )
            }
            out.flush()
        }
        return downloadedBytes
    }
}
