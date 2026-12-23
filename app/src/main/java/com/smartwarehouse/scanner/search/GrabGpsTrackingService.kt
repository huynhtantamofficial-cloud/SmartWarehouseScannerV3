package com.smartwarehouse.scanner.search

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat

class GrabGpsTrackingService : Service(), LocationListener {

    private var locationManager: LocationManager? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var lastNotifUpdateMs = 0L

    override fun onCreate() {
        super.onCreate()
        createChannel()
    }

    @SuppressLint("MissingPermission")
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopTrackingAndSelf()
            return START_NOT_STICKY
        }

        if (!hasLocationPermission(this)) {
            GrabGpsFuelStore.setTrackingRunning(false)
            stopSelf()
            return START_NOT_STICKY
        }

        val todayKey = WeeklyExpenseXlsxExporter.formatDayKeyFromMs(System.currentTimeMillis())
        val todayKm = GrabGpsFuelStore.getDayTrack(this, todayKey).totalKm()
        val sinceFillKm = GrabGpsFuelStore.getKmSinceLastFill(this)
        val eff = GrabGpsFuelStore.getEfficiencySummary(this, todayKey)
        val notif = buildNotification(todayKm, sinceFillKm, eff.totalEstimatedCostTodayVnd())

        val startedFg = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
            } else {
                startForeground(NOTIF_ID, notif)
            }
            true
        }.getOrDefault(false)

        if (!startedFg) {
            GrabGpsFuelStore.setTrackingRunning(false)
            stopSelf()
            return START_NOT_STICKY
        }

        acquireWakeLock()
        startLocationUpdates()
        GrabGpsFuelStore.setTrackingRunning(true)
        return START_STICKY
    }

    @SuppressLint("MissingPermission")
    private fun startLocationUpdates() {
        runCatching {
            val lm = getSystemService(Context.LOCATION_SERVICE) as LocationManager
            locationManager = lm
            lm.removeUpdates(this)
            // Ưu tiên GPS_PROVIDER độ chính xác cao bám đường thực tế mỗi 2.5 giây / 4 mét
            if (lm.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                lm.requestLocationUpdates(
                    LocationManager.GPS_PROVIDER,
                    2500L,
                    4f,
                    this,
                    Looper.getMainLooper()
                )
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && lm.allProviders.contains(LocationManager.FUSED_PROVIDER)) {
                lm.requestLocationUpdates(
                    LocationManager.FUSED_PROVIDER,
                    3000L,
                    4f,
                    this,
                    Looper.getMainLooper()
                )
            } else if (lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) {
                lm.requestLocationUpdates(
                    LocationManager.NETWORK_PROVIDER,
                    4000L,
                    8f,
                    this,
                    Looper.getMainLooper()
                )
            }
        }
    }

    override fun onLocationChanged(location: Location) {
        val fix = GpsFix(
            lat = location.latitude,
            lng = location.longitude,
            timestampMs = if (location.time > 0L) location.time else System.currentTimeMillis(),
            accuracyM = if (location.hasAccuracy()) location.accuracy else 20f,
            speedMps = if (location.hasSpeed()) location.speed else -1f
        )
        val (track, sinceFillKm) = GrabGpsFuelStore.recordGpsFix(applicationContext, fix)
        val now = System.currentTimeMillis()
        if (now - lastNotifUpdateMs >= 4000L) {
            lastNotifUpdateMs = now
            val eff = GrabGpsFuelStore.getEfficiencySummary(applicationContext, track.dayKey)
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.notify(NOTIF_ID, buildNotification(track.totalKm(), sinceFillKm, eff.totalEstimatedCostTodayVnd()))
        }
    }

    @Deprecated("Deprecated in Android API")
    override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
    override fun onProviderEnabled(provider: String) {}
    override fun onProviderDisabled(provider: String) {}

    private fun stopTrackingAndSelf() {
        runCatching { locationManager?.removeUpdates(this) }
        releaseWakeLock()
        GrabGpsFuelStore.setTrackingRunning(false)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } else {
            @Suppress("DEPRECATION")
            stopForeground(true)
        }
        stopSelf()
    }

    private fun acquireWakeLock() {
        runCatching {
            if (wakeLock == null) {
                val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
                wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "SmartWarehouse::GrabGpsWakeLock")
                wakeLock?.setReferenceCounted(false)
            }
            if (wakeLock?.isHeld != true) {
                wakeLock?.acquire(12 * 60 * 60 * 1000L) // Tối đa 12h mỗi ca bật
            }
        }
    }

    private fun releaseWakeLock() {
        runCatching {
            if (wakeLock?.isHeld == true) wakeLock?.release()
        }
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                val ch = NotificationChannel(
                    CHANNEL_ID,
                    "Đo GPS Quãng Đường Chạy Grab",
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = "Chạy ngầm đo km thực tế theo đường đi và chi phí xăng/xe"
                    setShowBadge(false)
                }
                nm.createNotificationChannel(ch)
            }
        }
    }

    private fun buildNotification(todayKm: Double, sinceFillKm: Double, estCostTodayVnd: Long): Notification {
        val launchIntent = packageManager.getLaunchIntentForPackage(packageName)?.apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPi = if (launchIntent != null) {
            PendingIntent.getActivity(this, 0, launchIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        } else null

        val stopIntent = Intent(this, GrabGpsTrackingService::class.java).apply { action = ACTION_STOP }
        val stopPi = PendingIntent.getService(this, 1, stopIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

        val smallIcon = if (applicationInfo.icon != 0) applicationInfo.icon else android.R.drawable.ic_menu_mylocation
        val platLabel = GrabTikTokStore.loadPrefs(this).resolvedActivePlatform().label
        val title = "🛵 Đang đo GPS $platLabel • ${GrabGpsFuelLogic.formatKm(todayKm)}"
        val body = "Từ lần đổ xăng: ${GrabGpsFuelLogic.formatKm(sinceFillKm)} • Xăng/xe hôm nay: ~${MinhDecisionEngine.formatVnd(estCostTodayVnd)}"

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(smallIcon)
            .setContentTitle(title)
            .setContentText(body)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .apply { if (openPi != null) setContentIntent(openPi) }
            .addAction(0, "Tắt đo GPS", stopPi)
            .build()
    }

    override fun onDestroy() {
        runCatching { locationManager?.removeUpdates(this) }
        releaseWakeLock()
        GrabGpsFuelStore.setTrackingRunning(false)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val CHANNEL_ID = "grab_gps_road_tracker"
        const val NOTIF_ID = 9301
        const val ACTION_START = "com.smartwarehouse.scanner.action.GRAB_GPS_START"
        const val ACTION_STOP = "com.smartwarehouse.scanner.action.GRAB_GPS_STOP"

        fun hasLocationPermission(ctx: Context): Boolean {
            return ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
                ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        }

        fun start(ctx: Context) {
            val i = Intent(ctx, GrabGpsTrackingService::class.java).apply { action = ACTION_START }
            ContextCompat.startForegroundService(ctx, i)
        }

        fun stop(ctx: Context) {
            val i = Intent(ctx, GrabGpsTrackingService::class.java).apply { action = ACTION_STOP }
            runCatching { ctx.startService(i) }
        }
    }
}
