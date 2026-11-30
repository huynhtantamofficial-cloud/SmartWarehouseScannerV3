package com.smartwarehouse.scanner.ocr

import android.graphics.*
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.*
import kotlinx.coroutines.tasks.await
import java.io.ByteArrayOutputStream
import java.util.concurrent.atomic.AtomicBoolean

class OcrFrameAnalyzer(
    private val isPausedProvider: () -> Boolean,
    private val onResult: (rawText: String, barcode: String, croppedBitmap: Bitmap?) -> Unit,
    private val onError: (Throwable) -> Unit
) : ImageAnalysis.Analyzer {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val busy = AtomicBoolean(false)

    private val latinRecognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    private val chineseRecognizer = TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())
    private val barcodeScanner = BarcodeScanning.getClient()

    override fun analyze(imageProxy: ImageProxy) {
        if (isPausedProvider() || !busy.compareAndSet(false, true)) {
            imageProxy.close()
            return
        }

        val croppedBmp = extractCenterRoiBitmap(imageProxy)
        imageProxy.close()

        if (croppedBmp == null) {
            busy.set(false)
            return
        }

        val inputImage = InputImage.fromBitmap(croppedBmp, 0)
        scope.launch {
            try {
                val zhText = runCatching { chineseRecognizer.process(inputImage).await().text }.getOrDefault("")
                val enText = runCatching { latinRecognizer.process(inputImage).await().text }.getOrDefault("")
                val barcode = runCatching {
                    barcodeScanner.process(inputImage).await()
                        .mapNotNull { it.rawValue?.trim() }
                        .filter { it.isNotEmpty() }
                        .distinct()
                        .joinToString(" | ")
                }.getOrDefault("")

                val mergedLines = LinkedHashSet<String>()
                zhText.lines().map { it.trim() }.filter { it.isNotEmpty() }.forEach { mergedLines.add(it) }
                enText.lines().map { it.trim() }.filter { it.isNotEmpty() }.forEach { line ->
                    if (mergedLines.none { it.equals(line, ignoreCase = true) }) {
                        mergedLines.add(line)
                    }
                }
                onResult(mergedLines.joinToString("\n"), barcode, croppedBmp)
            } catch (t: Throwable) {
                croppedBmp.recycle()
                onError(t)
            } finally {
                busy.set(false)
            }
        }
    }

    private fun extractCenterRoiBitmap(imageProxy: ImageProxy): Bitmap? {
        return runCatching {
            val width = imageProxy.width
            val height = imageProxy.height
            val yPlane = imageProxy.planes[0]
            val uPlane = imageProxy.planes[1]
            val vPlane = imageProxy.planes[2]

            val yBuffer = yPlane.buffer
            val uBuffer = uPlane.buffer
            val vBuffer = vPlane.buffer

            val nv21 = ByteArray(width * height * 3 / 2)
            var pos = 0

            val yRowStride = yPlane.rowStride
            val yPixelStride = yPlane.pixelStride
            for (row in 0 until height) {
                var colOffset = row * yRowStride
                for (col in 0 until width) {
                    nv21[pos++] = yBuffer.get(colOffset)
                    colOffset += yPixelStride
                }
            }

            val uvHeight = height / 2
            val uvWidth = width / 2
            val uRowStride = uPlane.rowStride
            val uPixelStride = uPlane.pixelStride
            val vRowStride = vPlane.rowStride
            val vPixelStride = vPlane.pixelStride

            for (row in 0 until uvHeight) {
                val uRowOffset = row * uRowStride
                val vRowOffset = row * vRowStride
                for (col in 0 until uvWidth) {
                    nv21[pos++] = vBuffer.get(vRowOffset + col * vPixelStride)
                    nv21[pos++] = uBuffer.get(uRowOffset + col * uPixelStride)
                }
            }

            val yuvImage = YuvImage(nv21, ImageFormat.NV21, width, height, null)
            val out = ByteArrayOutputStream()
            yuvImage.compressToJpeg(Rect(0, 0, width, height), 94, out)
            val bytes = out.toByteArray()
            val rawBmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return null

            val rotation = imageProxy.imageInfo.rotationDegrees
            val upright = if (rotation == 0) rawBmp else {
                val matrix = Matrix().apply { postRotate(rotation.toFloat()) }
                val rotated = Bitmap.createBitmap(rawBmp, 0, 0, rawBmp.width, rawBmp.height, matrix, true)
                if (rotated !== rawBmp) rawBmp.recycle()
                rotated
            }

            val left = (upright.width * 0.06f).toInt().coerceAtLeast(0)
            val top = (upright.height * 0.24f).toInt().coerceAtLeast(0)
            val cropW = (upright.width * 0.88f).toInt().coerceAtMost(upright.width - left).coerceAtLeast(1)
            val cropH = (upright.height * 0.34f).toInt().coerceAtMost(upright.height - top).coerceAtLeast(1)

            val cropped = Bitmap.createBitmap(upright, left, top, cropW, cropH)
            if (cropped !== upright) upright.recycle()
            cropped
        }.getOrNull()
    }

    fun close() {
        scope.cancel()
        latinRecognizer.close()
        chineseRecognizer.close()
        barcodeScanner.close()
    }
}
