package com.smartwarehouse.scanner.search

import android.content.Context
import android.graphics.*
import android.net.Uri
import kotlinx.coroutines.*
import java.io.*
import java.text.SimpleDateFormat
import java.util.*

object WarehousePhotoStore {
    private fun dayFolder(ctx: Context, dateKey: String = ""): File {
        val k = dateKey.ifBlank { SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(Date()) }
        return File(ctx.filesDir, "warehouse_photos/$k").apply { mkdirs() }
    }

    suspend fun saveCompressedPhoto(ctx: Context, sourceUri: Uri, dateKey: String = ""): Result<String> =
        withContext(Dispatchers.IO) {
            runCatching {
                val bytes = ctx.contentResolver.openInputStream(sourceUri)?.use { it.readBytes() } ?: error("Không đọc được ảnh")
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                var sample = 1
                while (bounds.outWidth / sample > 1200) sample *= 2
                val opts = BitmapFactory.Options().apply { inSampleSize = sample }
                val rawBmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts) ?: error("Lỗi giải mã ảnh")
                val scaled = if (rawBmp.width > 1200) {
                    val h = (rawBmp.height * (1200f / rawBmp.width)).toInt().coerceAtLeast(1)
                    Bitmap.createScaledBitmap(rawBmp, 1200, h, true).also { rawBmp.recycle() }
                } else rawBmp
                val outFile = File(dayFolder(ctx, dateKey), "img_${System.currentTimeMillis()}_${Random().nextInt(999)}.jpg")
                FileOutputStream(outFile).use { scaled.compress(Bitmap.CompressFormat.JPEG, 80, it) }
                scaled.recycle()
                outFile.absolutePath
            }
        }

    fun deletePhotoFile(path: String) {
        runCatching { val f = File(path); if (f.exists() && f.isFile) f.delete() }
    }
}
