package com.smartwarehouse.scanner.search

import android.graphics.Bitmap
import androidx.compose.ui.geometry.Offset
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlin.math.min

object CropOcrHelper {
    private val recognizer by lazy { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) }

    fun cropVisibleRegion(bmp: Bitmap, boxW: Float, boxH: Float, zoom: Float, pan: Offset): Bitmap? {
        if (boxW <= 0f || boxH <= 0f) return null
        val bw = bmp.width.toFloat(); val bh = bmp.height.toFloat()
        val base = min(boxW / bw, boxH / bh)
        fun toBx(sx: Float) = (bw / 2f + ((sx - boxW / 2f - pan.x) / zoom) / base).toInt().coerceIn(0, bmp.width)
        fun toBy(sy: Float) = (bh / 2f + ((sy - boxH / 2f - pan.y) / zoom) / base).toInt().coerceIn(0, bmp.height)
        val x0 = toBx(0f); val y0 = toBy(0f)
        val w = (toBx(boxW) - x0).coerceAtLeast(1)
        val h = (toBy(boxH) - y0).coerceAtLeast(1)
        return runCatching { Bitmap.createBitmap(bmp, x0, y0, w, h) }.getOrNull()
    }

    fun scanTokens(cropped: Bitmap, onResult: (List<String>) -> Unit) {
        recognizer.process(InputImage.fromBitmap(cropped, 0))
            .addOnSuccessListener { visionText ->
                val list = LinkedHashSet<String>()
                visionText.textBlocks.forEach { b ->
                    b.lines.forEach { l ->
                        l.elements.forEach { e ->
                            val t = e.text.trim().replace(Regex("^[^A-Za-z0-9]+|[^A-Za-z0-9]+$"), "")
                            if (t.length >= 4) list.add(t)
                        }
                    }
                }
                val sorted = list.sortedWith(compareByDescending<String> { it.any(Char::isDigit) && it.length >= 6 }.thenByDescending { it.length })
                onResult(sorted.take(18))
                cropped.recycle()
            }
            .addOnFailureListener { onResult(emptyList()); cropped.recycle() }
    }
}
