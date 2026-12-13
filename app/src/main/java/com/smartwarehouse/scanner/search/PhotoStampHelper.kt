package com.smartwarehouse.scanner.search

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.*
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import androidx.core.content.ContextCompat
import java.io.File
import java.io.FileOutputStream
import java.util.Locale

object PhotoStampHelper {
    fun hasLocationPermission(ctx: Context): Boolean =
        ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    private fun getLocationLine(ctx: Context): String? {
        if (!hasLocationPermission(ctx)) return null
        return runCatching {
            val lm = ctx.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return null
            val providers = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER, LocationManager.PASSIVE_PROVIDER)
            var best: Location? = null
            for (p in providers) {
                val loc = runCatching { lm.getLastKnownLocation(p) }.getOrNull() ?: continue
                if (best == null || loc.time > best.time) best = loc
            }
            val loc = best ?: return null
            val coords = String.format(Locale.US, "%.5f, %.5f", loc.latitude, loc.longitude)
            val addr = runCatching {
                Geocoder(ctx, Locale.getDefault()).getFromLocation(loc.latitude, loc.longitude, 1)
                    ?.firstOrNull()?.getAddressLine(0)
            }.getOrNull()?.trim()
            if (!addr.isNullOrEmpty()) "$addr ($coords)" else "GPS: $coords"
        }.getOrNull()
    }

    fun stampPhoto(ctx: Context, filePath: String, code: String, note: String): Boolean = runCatching {
        val file = File(filePath)
        if (!file.exists()) return false
        val bmp = BitmapFactory.decodeFile(filePath, BitmapFactory.Options().apply { inMutable = true }) ?: return false
        try {
            val w = bmp.width.toFloat()
            val h = bmp.height.toFloat()
            val textSize = (w * 0.028f).coerceIn(22f, 96f)
            val pad = textSize * 0.7f
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                this.textSize = textSize
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                setShadowLayer(4f, 2f, 2f, Color.BLACK)
            }
            val timeStr = ship32Fmt(System.currentTimeMillis(), "dd/MM/yyyy HH:mm:ss")
            val rawLines = mutableListOf<String>()
            rawLines += if (code.isNotBlank()) "$timeStr  •  ${code.trim()}" else timeStr
            getLocationLine(ctx)?.let { rawLines += it }
            if (note.isNotBlank()) rawLines += "Ghi chú: ${note.trim()}"

            val maxW = w - pad * 2
            val lines = mutableListOf<String>()
            for (rl in rawLines) {
                var rest = rl
                while (rest.isNotEmpty() && lines.size < 6) {
                    val count = paint.breakText(rest, true, maxW, null).coerceAtLeast(1)
                    lines += rest.substring(0, count).trim()
                    rest = rest.substring(count).trim()
                }
            }
            val lineH = textSize * 1.32f
            val boxH = lines.size * lineH + pad * 1.6f
            val canvas = Canvas(bmp)
            val bg = Paint().apply { color = Color.argb(155, 0, 0, 0) }
            canvas.drawRect(0f, h - boxH, w, h, bg)

            var y = h - boxH + pad + textSize
            for (ln in lines) {
                canvas.drawText(ln, pad, y, paint)
                y += lineH
            }
            val tmp = File(file.parentFile, "${file.name}.stamp.tmp")
            FileOutputStream(tmp).use { bmp.compress(Bitmap.CompressFormat.JPEG, 92, it) }
            if (file.exists()) file.delete()
            tmp.renameTo(file)
            true
        } finally {
            bmp.recycle()
        }
    }.getOrDefault(false)
}
