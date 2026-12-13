package com.smartwarehouse.scanner.search

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.File
import java.io.FileOutputStream
import java.util.Locale

object TelegramImageHelper {
    fun zoomCacheDir(ctx: Context): File =
        File(ctx.cacheDir, "tg_zoom_cache").apply { if (!exists()) mkdirs() }

    fun clearZoomCache(ctx: Context) {
        zoomCacheDir(ctx).listFiles()?.forEach { it.delete() }
    }

    fun createThumbnail(
        srcFile: File,
        dstFile: File,
        maxSizePx: Int = 360,
        quality: Int = 70
    ): Result<File> = runCatching {
        require(srcFile.exists()) { "Không tìm thấy ảnh gốc" }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(srcFile.absolutePath, bounds)
        require(bounds.outWidth > 0 && bounds.outHeight > 0) { "Ảnh không hợp lệ" }

        var sample = 1
        while (bounds.outWidth / sample > maxSizePx * 2 || bounds.outHeight / sample > maxSizePx * 2) {
            sample *= 2
        }
        val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sample }
        val raw = BitmapFactory.decodeFile(srcFile.absolutePath, decodeOpts)
            ?: error("Không đọc được file ảnh")

        val maxSide = Math.max(raw.width, raw.height)
        val scaled = if (maxSide > maxSizePx) {
            val ratio = maxSizePx.toFloat() / maxSide.toFloat()
            val w = Math.max(1, (raw.width * ratio).toInt())
            val h = Math.max(1, (raw.height * ratio).toInt())
            Bitmap.createScaledBitmap(raw, w, h, true)
        } else {
            raw
        }

        try {
            dstFile.parentFile?.mkdirs()
            val tmp = File(dstFile.parentFile, "${dstFile.name}.tmp")
            FileOutputStream(tmp).use { out ->
                scaled.compress(Bitmap.CompressFormat.JPEG, quality, out)
            }
            if (dstFile.exists()) dstFile.delete()
            tmp.renameTo(dstFile)
            dstFile
        } finally {
            if (scaled !== raw) scaled.recycle()
            raw.recycle()
        }
    }

    fun calcDirBytes(dir: File): Long {
        if (!dir.exists()) return 0L
        return dir.listFiles()
            ?.filter { it.isFile && it.name != ".nomedia" }
            ?.sumOf { it.length() } ?: 0L
    }

    fun countImageFiles(dir: File): Int {
        if (!dir.exists()) return 0
        return dir.listFiles()?.count { it.isFile && it.name != ".nomedia" } ?: 0
    }

    fun formatBytes(bytes: Long): String = when {
        bytes >= 1024L * 1024L * 1024L -> String.format(Locale.US, "%.2f GB", bytes / 1073741824.0)
        bytes >= 1024L * 1024L -> String.format(Locale.US, "%.1f MB", bytes / 1048576.0)
        bytes >= 1024L -> "${bytes / 1024L} KB"
        else -> "$bytes B"
    }
}
