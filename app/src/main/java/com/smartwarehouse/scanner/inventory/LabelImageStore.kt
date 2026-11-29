package com.smartwarehouse.scanner.inventory

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import java.io.File
import java.io.FileOutputStream

object LabelImageStore {
    private fun dir(context: Context): File =
        File(context.filesDir, "label_images").apply { if (!exists()) mkdirs() }

    fun imageFile(context: Context, recordId: String): File =
        File(dir(context), "$recordId.jpg")

    fun saveBitmap(context: Context, recordId: String, bitmap: Bitmap): File? = runCatching {
        val maxDim = 1280
        val scale = minOf(1f, maxDim.toFloat() / maxOf(bitmap.width, bitmap.height))
        val resized = if (scale < 1f) {
            Bitmap.createScaledBitmap(
                bitmap,
                (bitmap.width * scale).toInt().coerceAtLeast(1),
                (bitmap.height * scale).toInt().coerceAtLeast(1),
                true
            )
        } else bitmap

        val file = imageFile(context, recordId)
        FileOutputStream(file).use { out ->
            resized.compress(Bitmap.CompressFormat.JPEG, 82, out)
        }
        if (resized !== bitmap) resized.recycle()
        file
    }.getOrNull()

    fun saveFromUri(context: Context, recordId: String, uri: Uri): File? = runCatching {
        context.contentResolver.openInputStream(uri)?.use { input ->
            val bmp = BitmapFactory.decodeStream(input) ?: return@runCatching null
            val saved = saveBitmap(context, recordId, bmp)
            bmp.recycle()
            saved
        }
    }.getOrNull()

    fun loadBitmap(context: Context, recordId: String): Bitmap? = runCatching {
        val f = imageFile(context, recordId)
        if (f.exists()) BitmapFactory.decodeFile(f.absolutePath) else null
    }.getOrNull()
}
