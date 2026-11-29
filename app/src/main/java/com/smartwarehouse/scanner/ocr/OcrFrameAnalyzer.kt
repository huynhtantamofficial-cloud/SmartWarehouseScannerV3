package com.smartwarehouse.scanner.ocr

import androidx.annotation.OptIn
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import java.util.concurrent.atomic.AtomicBoolean

class OcrFrameAnalyzer(
    private val isPausedProvider: () -> Boolean,
    private val onResult: (rawText: String, barcode: String) -> Unit,
    private val onError: (Throwable) -> Unit
) : ImageAnalysis.Analyzer {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val busy = AtomicBoolean(false)

    private val latinRecognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    private val chineseRecognizer = TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())
    private val barcodeScanner = BarcodeScanning.getClient()

    @OptIn(ExperimentalGetImage::class)
    override fun analyze(imageProxy: ImageProxy) {
        if (isPausedProvider() || !busy.compareAndSet(false, true)) {
            imageProxy.close()
            return
        }
        val mediaImage = imageProxy.image
        if (mediaImage == null) {
            busy.set(false)
            imageProxy.close()
            return
        }

        val inputImage = InputImage.fromMediaImage(mediaImage, imageProxy.imageInfo.rotationDegrees)
        scope.launch {
            try {
                val zhText = runCatching { chineseRecognizer.process(inputImage).await().text }.getOrDefault("")
                val enText = if (zhText.isBlank()) runCatching { latinRecognizer.process(inputImage).await().text }.getOrDefault("") else ""
                val barcode = runCatching { barcodeScanner.process(inputImage).await().firstOrNull()?.rawValue.orEmpty() }.getOrDefault("")
                val mergedText = if (zhText.isNotBlank()) zhText else enText
                onResult(mergedText, barcode)
            } catch (t: Throwable) {
                onError(t)
            } finally {
                imageProxy.close()
                busy.set(false)
            }
        }
    }

    fun close() {
        scope.cancel()
        latinRecognizer.close()
        chineseRecognizer.close()
        barcodeScanner.close()
    }
}
