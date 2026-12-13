package com.smartwarehouse.scanner.search

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.*
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import android.media.ExifInterface
import androidx.core.content.ContextCompat
import java.io.File
import java.io.FileOutputStream
import java.util.Locale

object PhotoStampHelper {
    fun hasLocationPermission(ctx: Context): Boolean =
        ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    fun ensurePortrait(filePath: String): Boolean = runCatching {
        val file = File(filePath)
        if (!file.exists() || file.length() <= 0L) return false
        val exifDeg = runCatching {
            when (ExifInterface(filePath).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                else -> 0f
            }
        }.getOrDefault(0f)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(filePath, bounds)
        val rawW = bounds.outWidth
        val rawH = bounds.outHeight
        if (rawW <= 0 || rawH <= 0) return false
        val effW = if (exifDeg == 90f || exifDeg == 270f) rawH else rawW
        val effH = if (exifDeg == 90f || exifDeg == 270f) rawW else rawH
        val totalDeg = (exifDeg + if (effW > effH) 90f else 0f) % 360f
        if (totalDeg == 0f) return true
        val src = BitmapFactory.decodeFile(filePath) ?: return false
        val m = Matrix().apply { postRotate(totalDeg) }
        val rot = Bitmap.createBitmap(src, 0, 0, src.width, src.height, m, true)
        if (rot !== src) src.recycle()
        try {
            val tmp = File(file.parentFile, "${file.name}.rot.tmp")
            FileOutputStream(tmp).use { rot.compress(Bitmap.CompressFormat.JPEG, 92, it) }
            if (file.exists()) file.delete()
            tmp.renameTo(file)
        } finally {
            rot.recycle()
        }
    }.getOrDefault(false)

    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    fun getLocationLine(ctx: Context): String? {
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

    fun buildLines(code: String, location: String?, note: String, timeMs: Long = System.currentTimeMillis()): List<String> {
        val out = mutableListOf<String>()
        val timeStr = ship32Fmt(timeMs, "dd/MM/yyyy HH:mm:ss")
        out += if (code.isNotBlank()) "$timeStr • ${code.trim()}" else timeStr
        if (!location.isNullOrBlank()) out += location.trim()
        note.trim().lines().map { it.trim() }.filter { it.isNotEmpty() }.forEach { out += it }
        return out
    }

    fun stampPhoto(filePath: String, rawLines: List<String>, xFrac: Float = 0.03f, yFrac: Float = 0.78f): Boolean = runCatching {
        val file = File(filePath)
        if (!file.exists() || rawLines.isEmpty()) return false
        val bmp = BitmapFactory.decodeFile(filePath, BitmapFactory.Options().apply { inMutable = true }) ?: return false
        try {
            val w = bmp.width.toFloat()
            val h = bmp.height.toFloat()
            val textSize = (w * 0.028f).coerceIn(22f, 96f)
            val pad = textSize * 0.55f
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                this.textSize = textSize
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                setShadowLayer(4f, 2f, 2f, Color.BLACK)
            }
            val maxTextW = w * 0.88f
            val lines = mutableListOf<String>()
            for (rl in rawLines) {
                var rest = rl
                while (rest.isNotEmpty() && lines.size < 8) {
                    val count = paint.breakText(rest, true, maxTextW, null).coerceAtLeast(1)
                    lines += rest.substring(0, count).trim()
                    rest = rest.substring(count).trim()
                }
            }
            val widest = lines.maxOfOrNull { paint.measureText(it) } ?: 0f
            val lineH = textSize * 1.32f
            val boxW = (widest + pad * 2).coerceAtMost(w)
            val boxH = (lines.size * lineH + pad * 1.4f).coerceAtMost(h)
            val bx = (xFrac * w).coerceIn(0f, (w - boxW).coerceAtLeast(0f))
            val by = (yFrac * h).coerceIn(0f, (h - boxH).coerceAtLeast(0f))

            val canvas = Canvas(bmp)
            val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(155, 0, 0, 0) }
            canvas.drawRoundRect(RectF(bx, by, bx + boxW, by + boxH), pad * 0.6f, pad * 0.6f, bg)

            var y = by + pad * 0.7f + textSize
            for (ln in lines) {
                canvas.drawText(ln, bx + pad, y, paint)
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
