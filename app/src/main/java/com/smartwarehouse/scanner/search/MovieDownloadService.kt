package com.smartwarehouse.scanner.search

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.smartwarehouse.scanner.MainActivity
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class MovieDownloadState(
    val isDownloading: Boolean = false,
    val title: String = "",
    val percent: Int = 0,
    val detail: String = "",
    val error: String? = null,
    val completedTitle: String? = null
)

object MovieDownloadManager {
    private const val PREF_NAME = "offline_movie_browser_prefs"
    private const val KEY_LAST_URL = "last_browser_url"

    private val _state = MutableStateFlow(MovieDownloadState())
    val state: StateFlow<MovieDownloadState> = _state.asStateFlow()

    internal fun updateState(next: MovieDownloadState) {
        _state.value = next
    }

    fun clearMessage() {
        val cur = _state.value
        if (!cur.isDownloading) {
            _state.value = cur.copy(error = null, completedTitle = null)
        }
    }

    fun getLastBrowserUrl(ctx: Context): String =
        ctx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .getString(KEY_LAST_URL, "")
            ?.trim()
            .orEmpty()

    fun saveLastBrowserUrl(ctx: Context, url: String) {
        val clean = url.trim()
        if (clean.startsWith("http://", true) || clean.startsWith("https://", true)) {
            ctx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_LAST_URL, clean)
                .apply()
        }
    }

    fun startDownload(
        ctx: Context,
        url: String,
        title: String,
        referer: String,
        cookie: String = "",
        origin: String = "",
        userAgent: String = "",
        inlinePlaylist: String = ""
    ) {
        val appCtx = ctx.applicationContext
        var playlistPath = ""
        if (inlinePlaylist.trimStart().startsWith("#EXTM3U")) {
            runCatching {
                val f = java.io.File(appCtx.cacheDir, "inline_hls_${System.currentTimeMillis()}.m3u8")
                f.writeText(inlinePlaylist, Charsets.UTF_8)
                playlistPath = f.absolutePath
            }
        }
        val intent = Intent(appCtx, MovieDownloadService::class.java).apply {
            action = MovieDownloadService.ACTION_START
            putExtra(MovieDownloadService.EXTRA_URL, url.trim())
            putExtra(MovieDownloadService.EXTRA_TITLE, title.trim())
            putExtra(MovieDownloadService.EXTRA_REFERER, referer.trim())
            putExtra(MovieDownloadService.EXTRA_COOKIE, cookie.trim())
            putExtra(MovieDownloadService.EXTRA_ORIGIN, origin.trim())
            putExtra(MovieDownloadService.EXTRA_UA, userAgent.trim())
            putExtra(MovieDownloadService.EXTRA_INLINE_PLAYLIST_PATH, playlistPath)
        }
        runCatching {
            ContextCompat.startForegroundService(appCtx, intent)
        }.onFailure {
            runCatching { appCtx.startService(intent) }
        }
    }

    fun cancelDownload(ctx: Context) {
        val appCtx = ctx.applicationContext
        val intent = Intent(appCtx, MovieDownloadService::class.java).apply {
            action = MovieDownloadService.ACTION_CANCEL
        }
        runCatching { appCtx.startService(intent) }
    }
}

class MovieDownloadService : Service() {
    companion object {
        const val ACTION_START = "com.smartwarehouse.scanner.action.MOVIE_DL_START"
        const val ACTION_CANCEL = "com.smartwarehouse.scanner.action.MOVIE_DL_CANCEL"
        const val EXTRA_URL = "extra_url"
        const val EXTRA_TITLE = "extra_title"
        const val EXTRA_REFERER = "extra_referer"
        const val EXTRA_COOKIE = "extra_cookie"
        const val EXTRA_ORIGIN = "extra_origin"
        const val EXTRA_UA = "extra_ua"
        const val EXTRA_INLINE_PLAYLIST_PATH = "extra_inline_playlist_path"

        private const val CHANNEL_ID = "movie_download_channel"
        private const val NOTIF_ID = 32091
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var activeJob: Job? = null
    private var lastNotifyMs = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_CANCEL -> {
                activeJob?.cancel()
                activeJob = null
                MovieDownloadManager.updateState(
                    MovieDownloadState(isDownloading = false, error = "Đã hủy tải phim.")
                )
                stopForegroundCompat()
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_START -> {
                val url = intent.getStringExtra(EXTRA_URL).orEmpty()
                val title = intent.getStringExtra(EXTRA_TITLE).orEmpty()
                val referer = intent.getStringExtra(EXTRA_REFERER).orEmpty()
                val cookie = intent.getStringExtra(EXTRA_COOKIE).orEmpty()
                val origin = intent.getStringExtra(EXTRA_ORIGIN).orEmpty()
                val ua = intent.getStringExtra(EXTRA_UA).orEmpty()
                val plPath = intent.getStringExtra(EXTRA_INLINE_PLAYLIST_PATH).orEmpty()
                val inlinePl = if (plPath.isNotBlank()) {
                    runCatching {
                        val f = java.io.File(plPath)
                        val txt = if (f.exists()) f.readText(Charsets.UTF_8) else ""
                        runCatching { f.delete() }
                        txt
                    }.getOrDefault("")
                } else ""
                if (url.isBlank()) {
                    stopSelf()
                    return START_NOT_STICKY
                }
                startDownloadJob(url, title, referer, cookie, origin, ua, inlinePl)
            }
        }
        return START_NOT_STICKY
    }

    private fun startDownloadJob(url: String, title: String, referer: String, cookie: String, origin: String, userAgent: String, inlinePlaylist: String) {
        activeJob?.cancel()
        val displayTitle = title.ifBlank { "Đang tải phim..." }
        MovieDownloadManager.updateState(
            MovieDownloadState(
                isDownloading = true,
                title = displayTitle,
                percent = 0,
                detail = "Đang kết nối máy chủ..."
            )
        )
        startForegroundCompat(buildNotification(displayTitle, "Đang kết nối máy chủ...", 0, ongoing = true))

        activeJob = scope.launch {
            val res = OfflineMovieStore.downloadFromUrl(
                ctx = applicationContext,
                rawUrl = url,
                customTitle = title,
                referer = referer,
                cookie = cookie,
                origin = origin,
                userAgent = userAgent,
                inlinePlaylist = inlinePlaylist
            ) { prog ->
                MovieDownloadManager.updateState(
                    MovieDownloadState(
                        isDownloading = true,
                        title = displayTitle,
                        percent = prog.percent,
                        detail = prog.detail
                    )
                )
                val now = System.currentTimeMillis()
                if (now - lastNotifyMs >= 800L || prog.percent >= 99) {
                    lastNotifyMs = now
                    notifyUpdate(buildNotification(displayTitle, prog.detail, prog.percent, ongoing = true))
                }
            }

            res.onSuccess { item ->
                MovieDownloadManager.updateState(
                    MovieDownloadState(
                        isDownloading = false,
                        title = item.title,
                        percent = 100,
                        detail = "Đã lưu vào Download/${OfflineMovieStore.PUBLIC_SUBFOLDER}",
                        completedTitle = item.title
                    )
                )
                stopForegroundCompat()
                notifyUpdate(
                    buildNotification(
                        "Tải xong: ${item.title}",
                        "Đã lưu vào Download/${OfflineMovieStore.PUBLIC_SUBFOLDER} (${OfflineMovieStore.formatSize(item.fileSizeBytes)})",
                        100,
                        ongoing = false
                    )
                )
            }.onFailure { e ->
                if (e is CancellationException) {
                    MovieDownloadManager.updateState(
                        MovieDownloadState(isDownloading = false, error = "Đã hủy tải phim.")
                    )
                } else {
                    val msg = e.message ?: "Lỗi tải video"
                    MovieDownloadManager.updateState(
                        MovieDownloadState(isDownloading = false, error = msg)
                    )
                    notifyUpdate(buildNotification("Lỗi tải phim", msg, 0, ongoing = false))
                }
                stopForegroundCompat()
            }
            activeJob = null
            stopSelf()
        }
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val ch = NotificationChannel(
                CHANNEL_ID,
                "Tải phim nền",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Hiển thị tiến trình tải phim offline chạy nền"
                setShowBadge(false)
            }
            nm.createNotificationChannel(ch)
        }
    }

    private fun buildNotification(title: String, text: String, percent: Int, ongoing: Boolean): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val piFlags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        val openPi = PendingIntent.getActivity(this, 1, openIntent, piFlags)

        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(openPi)
            .setOnlyAlertOnce(true)
            .setOngoing(ongoing)
            .setAutoCancel(!ongoing)

        if (ongoing) {
            if (percent in 1..99) {
                builder.setProgress(100, percent, false)
            } else {
                builder.setProgress(100, 0, true)
            }
            val cancelIntent = Intent(this, MovieDownloadService::class.java).apply {
                action = ACTION_CANCEL
            }
            val cancelPi = PendingIntent.getService(this, 2, cancelIntent, piFlags)
            builder.addAction(android.R.drawable.ic_menu_close_clear_cancel, "Hủy tải", cancelPi)
        } else {
            builder.setSmallIcon(android.R.drawable.stat_sys_download_done)
            builder.setProgress(0, 0, false)
        }
        return builder.build()
    }

    private fun startForegroundCompat(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIF_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(NOTIF_ID, notification)
        }
    }

    private fun stopForegroundCompat() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } else {
            @Suppress("DEPRECATION")
            stopForeground(true)
        }
    }

    private fun notifyUpdate(notification: Notification) {
        runCatching {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.notify(NOTIF_ID, notification)
        }
    }

    override fun onDestroy() {
        activeJob?.cancel()
        scope.cancel()
        super.onDestroy()
    }
}
