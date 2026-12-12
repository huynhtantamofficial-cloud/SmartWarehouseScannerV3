package com.smartwarehouse.scanner.search

import android.graphics.Bitmap
import androidx.compose.ui.geometry.Offset
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlin.math.min

data class OcrBox(val text: String, val left: Float, val top: Float, val right: Float, val bottom: Float)
data class CropResult(val bitmap: Bitmap, val offsetX: Int, val offsetY: Int, val fullW: Int, val fullH: Int)

object CropOcrHelper {
    private val recognizer by lazy { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) }

    fun cropVisibleRegion(bmp: Bitmap, boxW: Float, boxH: Float, zoom: Float, pan: Offset): CropResult? {
        if (boxW <= 0f || boxH <= 0f || bmp.width <= 0 || bmp.height <= 0) return null
        val bw = bmp.width.toFloat(); val bh = bmp.height.toFloat()
        val base = min(boxW / bw, boxH / bh)
        fun toBx(sx: Float) = (bw / 2f + ((sx - boxW / 2f - pan.x) / zoom) / base).toInt().coerceIn(0, bmp.width)
        fun toBy(sy: Float) = (bh / 2f + ((sy - boxH / 2f - pan.y) / zoom) / base).toInt().coerceIn(0, bmp.height)
        val x0 = toBx(0f); val y0 = toBy(0f)
        val w = (toBx(boxW) - x0).coerceAtLeast(1)
        val h = (toBy(boxH) - y0).coerceAtLeast(1)
        val cropped = runCatching { Bitmap.createBitmap(bmp, x0, y0, w, h) }.getOrNull() ?: return null
        return CropResult(cropped, x0, y0, bmp.width, bmp.height)
    }

    fun scanBoxes(crop: CropResult, onResult: (List<OcrBox>) -> Unit) {
        recognizer.process(InputImage.fromBitmap(crop.bitmap, 0))
            .addOnSuccessListener { visionText ->
                val out = mutableListOf<OcrBox>()
                val fw = crop.fullW.toFloat(); val fh = crop.fullH.toFloat()
                visionText.textBlocks.forEach { b ->
                    b.lines.forEach { l ->
                        l.elements.forEach { e ->
                            val r = e.boundingBox ?: return@forEach
                            val t = e.text.trim()
                                .replace(Regex("^[^A-Za-z0-9]+|[^A-Za-z0-9]+$"), "")
                                .replace(Regex("(?<=\\d)[tT][oO](?=\\d)"), "T0")
                                .replace(Regex("(?<=\\d)t$"), "T")
                            if (t.length >= 4) {
                                out.add(OcrBox(t, (r.left + crop.offsetX) / fw, (r.top + crop.offsetY) / fh, (r.right + crop.offsetX) / fw, (r.bottom + crop.offsetY) / fh))
                            }
                        }
                    }
                }
                onResult(out)
                crop.bitmap.recycle()
            }
            .addOnFailureListener { onResult(emptyList()); crop.bitmap.recycle() }
    }
}
