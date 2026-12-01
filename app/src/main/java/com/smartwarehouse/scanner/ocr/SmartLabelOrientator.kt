package com.smartwarehouse.scanner.ocr

import android.graphics.Bitmap
import android.graphics.Matrix
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.tasks.await

data class OrientedOcrResult(
    val uprightBitmap: Bitmap,
    val mergedText: String,
    val barcode: String,
    val appliedRotation: Int
)

object SmartLabelOrientator {

    private val keywordRegex = Regex(
        "(?i)\\b(code|lot|lotcode|po|qty|quantity|unit|uint|spec|name|date|vender|vendor|pack|material|pcs|rohs)\\b|料号|品名|数量|批号|规格|日期"
    )
    private val longCodeRegex = Regex("[A-Za-z0-9]{6,}")

    suspend fun recognizeMultiOrientation(rawCrop: Bitmap): OrientedOcrResult {
        val zh = TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())
        val en = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        val bc = BarcodeScanning.getClient()

        try {
            suspend fun runAt(deg: Int): Pair<String, Int> {
                val img = InputImage.fromBitmap(rawCrop, deg)
                val zhText = runCatching { zh.process(img).await().text }.getOrDefault("")
                val enText = runCatching { en.process(img).await().text }.getOrDefault("")
                val lines = LinkedHashSet<String>()
                zhText.lines().map { it.trim() }.filter { it.isNotEmpty() }.forEach { lines.add(it) }
                enText.lines().map { it.trim() }.filter { it.isNotEmpty() }.forEach { line ->
                    if (lines.none { it.equals(line, ignoreCase = true) }) lines.add(line)
                }
                val merged = lines.joinToString("\n")
                return merged to scoreTextQuality(merged)
            }

            var (bestText, bestScore) = runAt(0)
            var bestDeg = 0

            // Nếu ảnh ngang (0°) chưa đọc rõ chữ/từ khóa -> tự thử xoay 90°, 270°, 180°
            if (bestScore < 75) {
                for (deg in listOf(90, 270, 180)) {
                    val (t, s) = runAt(deg)
                    if (s > bestScore + 10) {
                        bestScore = s
                        bestText = t
                        bestDeg = deg
                    }
                }
            }

            val upright = if (bestDeg == 0) {
                rawCrop
            } else {
                val matrix = Matrix().apply { postRotate(bestDeg.toFloat()) }
                val rotated = Bitmap.createBitmap(rawCrop, 0, 0, rawCrop.width, rawCrop.height, matrix, true)
                if (rotated !== rawCrop) rawCrop.recycle()
                rotated
            }

            val barcode = runCatching {
                bc.process(InputImage.fromBitmap(upright, 0)).await()
                    .mapNotNull { it.rawValue?.trim() }
                    .filter { it.isNotEmpty() }
                    .distinct()
                    .joinToString(" | ")
            }.getOrDefault("")

            return OrientedOcrResult(upright, bestText, barcode, bestDeg)
        } finally {
            runCatching { zh.close() }
            runCatching { en.close() }
            runCatching { bc.close() }
        }
    }

    private fun scoreTextQuality(text: String): Int {
        if (text.isBlank()) return 0
        val alphaNum = text.count { it.isLetterOrDigit() }
        val keywords = keywordRegex.findAll(text).count()
        val tokens = longCodeRegex.findAll(text).count()
        val garbage = text.count { !it.isLetterOrDigit() && !it.isWhitespace() && it !in ":.-_/|()[]" }
        return alphaNum + (keywords * 25) + (tokens * 12) - (garbage * 4)
    }
}
