package com.smartwarehouse.scanner.search

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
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
    val thumbPath: String = "",
    val fileSizeBytes: Long = 0L,
    val durationMs: Long = 0L,
    val lastPositionMs: Long = 0L,
    val addedAtMs: Long = System.currentTimeMillis(),
    val lastWatchedAtMs: Long = 0L
) {
    fun hasValidFile(): Boolean = localPath.isNotBlank() && File(localPath).exists() && File(localPath).length() > 0L

    fun progressFraction(): Float {
        if (durationMs <= 0L || lastPositionMs <= 0L) return 0f
        return (lastPositionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
    }

    fun isCompleted(): Boolean = durationMs > 10_000L && lastPositionMs >= (durationMs * 0.96).toLong()

    fun hasResumePoint(): Boolean = lastPositionMs >= 3_000L && !isCompleted()

    fun matchesQuery(q: String): Boolean {
        val toks = q.trim().lowercase().split(Regex("\\s+")).filter { it.isNotBlank() }
        if (toks.isEmpty()) return true
        val blob = "$title $sourceUrl".lowercase()
        return toks.all { blob.contains(it) }
    }
}

data class MovieDownloadProgress(
    val percent: Int = 0,
    val downloadedBytes: Long = 0L,
    val detail: String = ""
)

object OfflineMovieStore {
    private val dbLock = Any()
    private val _version = MutableStateFlow(0)
    val version: StateFlow<Int> = _version.asStateFlow()

    private fun dbFile(ctx: Context) = File(ctx.filesDir, "offline_movies_db.json")

    fun movieDir(ctx: Context): File = File(ctx.filesDir, "offline_movies").apply {
        if (!exists()) mkdirs()
        File(this, ".nomedia").apply { if (!exists()) createNewFile() }
    }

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

    fun deleteMovie(ctx: Context, id: String) {
        val all = loadAll(ctx)
        val target = all.firstOrNull { it.id == id }
        if (target != null) {
            if (target.localPath.isNotBlank()) runCatching { File(target.localPath).delete() }
            if (target.thumbPath.isNotBlank()) runCatching { File(target.thumbPath).delete() }
        }
        saveAll(ctx, all.filterNot { it.id == id })
    }

    fun totalStorageBytes(ctx: Context): Long {
        val dir = movieDir(ctx)
        return dir.listFiles()?.filter { it.isFile && it.name != ".nomedia" }?.sumOf { it.length() } ?: 0L
    }

    private fun extractVideoMetaAndThumb(ctx: Context, videoFile: File, id: String): Pair<Long, String> {
        var duration = 0L
        var thumbOut = ""
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(videoFile.absolutePath)
            duration = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            val frameTimeUs = if (duration > 10_000L) 5_000_000L else 1_000_000L
            val bmp = retriever.getFrameAtTime(frameTimeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                ?: retriever.getFrameAtTime(0L)
            if (bmp != null) {
                val tf = File(movieDir(ctx), "thumb_$id.jpg")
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

    suspend fun importFromUri(
        ctx: Context,
        uri: Uri,
        customTitle: String = "",
        onProgress: (MovieDownloadProgress) -> Unit = {}
    ): Result<OfflineMovieItem> = withContext(Dispatchers.IO) {
        runCatching {
            val id = UUID.randomUUID().toString()
            var displayName = ""
            ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) displayName = c.getString(0).orEmpty()
            }
            val rawName = displayName.ifBlank { uri.lastPathSegment?.substringAfterLast('/').orEmpty() }
            val ext = rawName.substringAfterLast('.', "mp4").lowercase().takeIf { it in setOf("mp4", "mkv", "ts", "webm", "mov", "avi") } ?: "mp4"
            val title = customTitle.trim().ifBlank {
                rawName.substringBeforeLast('.').ifBlank { "Video_${ship32Fmt(System.currentTimeMillis(), "ddMM_HHmm")}" }
            }
            val outFile = File(movieDir(ctx), "mov_${System.currentTimeMillis()}_$id.$ext")
            val totalLen = ctx.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: -1L
            onProgress(MovieDownloadProgress(0, 0L, "Đang chép video vào kho offline..."))
            ctx.contentResolver.openInputStream(uri)?.use { inp ->
                FileOutputStream(outFile).use { out ->
                    val buf = ByteArray(32768)
                    var copied = 0L
                    var n: Int
                    while (inp.read(buf).also { n = it } > 0) {
                        coroutineContext.ensureActive()
                        out.write(buf, 0, n)
                        copied += n
                        val pct = if (totalLen > 0L) ((copied * 100L) / totalLen).toInt().coerceIn(0, 99) else 0
                        onProgress(MovieDownloadProgress(pct, copied, "Đã chép ${formatSize(copied)}"))
                    }
                }
            } ?: error("Không đọc được file video đã chọn")

            val (dur, thumb) = extractVideoMetaAndThumb(ctx, outFile, id)
            val item = OfflineMovieItem(
                id = id,
                title = title,
                localPath = outFile.absolutePath,
                thumbPath = thumb,
                fileSizeBytes = outFile.length(),
                durationMs = dur,
                addedAtMs = System.currentTimeMillis()
            )
            saveAll(ctx, listOf(item) + loadAll(ctx))
            onProgress(MovieDownloadProgress(100, item.fileSizeBytes, "Hoàn tất!"))
            item
        }
    }

    private fun openStreamConn(urlStr: String, referer: String): HttpURLConnection {
        var currentUrl = urlStr
        var redirects = 0
        while (redirects < 6) {
            val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = 20000
                readTimeout = 35000
                setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0 Mobile Safari/537.36")
                setRequestProperty("Accept", "*/*")
                if (referer.isNotBlank()) setRequestProperty("Referer", referer)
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

            onProgress(MovieDownloadProgress(0, 0L, "Đang kết nối máy chủ video..."))
            val conn = openStreamConn(cleanUrl, referer)
            val code = conn.responseCode
            if (code !in 200..299) {
                conn.disconnect()
                error("Máy chủ từ chối tải (HTTP $code). Hãy thử mở trang web bằng nút bên dưới để bắt link trực tiếp.")
            }
            val contentType = conn.contentType.orEmpty().lowercase()
            val finalUrl = conn.url.toString()
            val isM3u8 = finalUrl.substringBefore('?').endsWith(".m3u8", true) ||
                contentType.contains("mpegurl") || contentType.contains("x-mpegurl")

            val outFile: File
            if (isM3u8) {
                val playlistText = conn.inputStream.bufferedReader().use { it.readText() }
                conn.disconnect()
                outFile = File(movieDir(ctx), "mov_${System.currentTimeMillis()}_$id.ts")
                try {
                    downloadHlsToTs(finalUrl, playlistText, referer, outFile, onProgress)
                } catch (e: Throwable) {
                    if (outFile.exists()) outFile.delete()
                    throw e
                }
            } else {
                if (contentType.contains("text/html")) {
                    conn.disconnect()
                    error("Đây là link trang web HTML, chưa phải link file video. Bấm \"Mở web tự bắt link phim\" rồi bấm Play video trên trang để app tự bắt link tải!")
                }
                val ext = when {
                    finalUrl.substringBefore('?').endsWith(".mkv", true) -> "mkv"
                    finalUrl.substringBefore('?').endsWith(".webm", true) -> "webm"
                    finalUrl.substringBefore('?').endsWith(".ts", true) -> "ts"
                    else -> "mp4"
                }
                outFile = File(movieDir(ctx), "mov_${System.currentTimeMillis()}_$id.$ext")
                val totalLen = conn.contentLengthLong
                try {
                    conn.inputStream.use { inp ->
                        FileOutputStream(outFile).use { out ->
                            val buf = ByteArray(32768)
                            var downloaded = 0L
                            var n: Int
                            while (inp.read(buf).also { n = it } > 0) {
                                coroutineContext.ensureActive()
                                out.write(buf, 0, n)
                                downloaded += n
                                val pct = if (totalLen > 0L) ((downloaded * 100L) / totalLen).toInt().coerceIn(0, 99) else 0
                                val msg = if (totalLen > 0L) "Đang tải: ${formatSize(downloaded)} / ${formatSize(totalLen)} ($pct%)"
                                else "Đang tải: ${formatSize(downloaded)}"
                                onProgress(MovieDownloadProgress(pct, downloaded, msg))
                            }
                        }
                    }
                } catch (e: Throwable) {
                    if (outFile.exists()) outFile.delete()
                    throw e
                } finally {
                    conn.disconnect()
                }
            }

            require(outFile.exists() && outFile.length() > 10_240L) { "File tải về trống hoặc bị chặn bởi máy chủ." }
            onProgress(MovieDownloadProgress(99, outFile.length(), "Đang tạo ảnh bìa & kiểm tra thời lượng..."))
            val (dur, thumb) = extractVideoMetaAndThumb(ctx, outFile, id)
            val item = OfflineMovieItem(
                id = id,
                title = title,
                sourceUrl = cleanUrl,
                localPath = outFile.absolutePath,
                thumbPath = thumb,
                fileSizeBytes = outFile.length(),
                durationMs = dur,
                addedAtMs = System.currentTimeMillis()
            )
            saveAll(ctx, listOf(item) + loadAll(ctx))
            onProgress(MovieDownloadProgress(100, item.fileSizeBytes, "Tải xong (${formatSize(item.fileSizeBytes)})!"))
            item
        }
    }

    private suspend fun downloadHlsToTs(
        basePlaylistUrl: String,
        rawPlaylist: String,
        referer: String,
        outFile: File,
        onProgress: (MovieDownloadProgress) -> Unit
    ) {
        var currentUrl = basePlaylistUrl
        var text = rawPlaylist

        // Nếu là Master Playlist (#EXT-X-STREAM-INF), tự chọn luồng độ phân giải cao nhất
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
            val subConn = openStreamConn(currentUrl, referer)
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
            if (line.startsWith("#EXT-X-MEDIA-SEQUENCE:")) {
                mediaSeq = line.substringAfter(':').trim().toLongOrNull() ?: 0L
            } else if (line.startsWith("#EXT-X-KEY:")) {
                val method = Regex("METHOD=([^,]+)").find(line)?.groupValues?.get(1)?.trim().orEmpty()
                if (method.equals("SAMPLE-AES", true) || method.contains("DRM", true)) {
                    error("Video này có khóa bản quyền DRM, không thể tải offline.")
                }
                if (method.equals("AES-128", true)) {
                    val keyUri = Regex("URI=\"([^\"]+)\"").find(line)?.groupValues?.get(1).orEmpty()
                    if (keyUri.isNotEmpty()) {
                        val fullKeyUrl = URL(baseObj, keyUri).toString()
                        val kConn = openStreamConn(fullKeyUrl, referer)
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
        BufferedOutputStream(FileOutputStream(outFile), 65536).use { out ->
            segments.forEachIndexed { idx, segUrl ->
                coroutineContext.ensureActive()
                val sConn = openStreamConn(segUrl, referer)
                if (sConn.responseCode !in 200..299) {
                    sConn.disconnect()
                    error("Lỗi tải đoạn ${idx + 1}/${segments.size} (HTTP ${sConn.responseCode})")
                }
                var segBytes = sConn.inputStream.use { it.readBytes() }
                sConn.disconnect()

                val key = aesKeyBytes
                if (key != null && key.size == 16) {
                    val iv = explicitIv ?: ByteArray(16).also { arr ->
                        val seq = mediaSeq + idx
                        for (b in 0..7) arr[15 - b] = ((seq shr (b * 8)) and 0xFF).toByte()
                    }
                    val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
                    cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv))
                    segBytes = cipher.doFinal(segBytes)
                }

                out.write(segBytes)
                downloadedBytes += segBytes.size
                val pct = (((idx + 1) * 100) / segments.size).coerceIn(1, 99)
                onProgress(
                    MovieDownloadProgress(
                        percent = pct,
                        downloadedBytes = downloadedBytes,
                        detail = "Đang tải đoạn ${idx + 1}/${segments.size} • ${formatSize(downloadedBytes)} ($pct%)"
                    )
                )
            }
            out.flush()
        }
    }
}
