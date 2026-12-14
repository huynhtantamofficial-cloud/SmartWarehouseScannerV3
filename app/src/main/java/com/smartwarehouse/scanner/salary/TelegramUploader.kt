package com.smartwarehouse.scanner.salary

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.DataOutputStream
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class TelegramUploadResult(
    val ok: Boolean,
    val messageId: Long = 0L,
    val error: String = ""
)

object TelegramUploader {

    /**
     * Nén ảnh chụp thẻ và đóng dấu thời gian thực tế lên góc ảnh để đối chiếu rõ ràng.
     */
    fun stampAndSavePunchPhoto(rawFile: File, punchTime: String, dateLabel: String, captionHint: String): File {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(rawFile.absolutePath, opts)
        var sample = 1
        while (opts.outWidth / sample > 1280 || opts.outHeight / sample > 1280) {
            sample *= 2
        }
        val decOpts = BitmapFactory.Options().apply { inSampleSize = sample }
        val src = BitmapFactory.decodeFile(rawFile.absolutePath, decOpts) ?: return rawFile
        val mutable = src.copy(Bitmap.Config.ARGB_8888, true)
        val c = Canvas(mutable)

        val barH = (mutable.height * 0.085f).coerceIn(56f, 110f)
        val bgPaint = Paint().apply {
            color = Color.argb(175, 15, 23, 42)
            style = Paint.Style.FILL
        }
        c.drawRect(0f, mutable.height - barH, mutable.width.toFloat(), mutable.height.toFloat(), bgPaint)

        val txtPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = (barH * 0.42f).coerceIn(22f, 42f)
            typeface = Typeface.DEFAULT_BOLD
        }
        val stamp = "Bấm thẻ: $punchTime • $dateLabel" + if (captionHint.isNotBlank()) " ($captionHint)" else ""
        c.drawText(stamp, 24f, mutable.height - barH * 0.34f, txtPaint)

        FileOutputStream(rawFile).use { out ->
            mutable.compress(Bitmap.CompressFormat.JPEG, 85, out)
        }
        if (src != mutable) src.recycle()
        return rawFile
    }

    suspend fun uploadPhoto(
        cfg: TelegramConfig,
        photoFile: File,
        caption: String
    ): TelegramUploadResult = withContext(Dispatchers.IO) {
        if (!cfg.isConfigured || !photoFile.exists()) {
            return@withContext TelegramUploadResult(false, error = "Chưa cấu hình Telegram")
        }
        try {
            val boundary = "----SmartWarehouseBoundary${System.currentTimeMillis()}"
            val url = URL("https://api.telegram.org/bot${cfg.botToken.trim()}/sendPhoto")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                doInput = true
                useCaches = false
                connectTimeout = 15000
                readTimeout = 25000
                setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
            }

            DataOutputStream(conn.outputStream).use { out ->
                // chat_id
                out.writeBytes("--$boundary\r\n")
                out.writeBytes("Content-Disposition: form-data; name=\"chat_id\"\r\n\r\n")
                out.write(cfg.chatId.trim().toByteArray(Charsets.UTF_8))
                out.writeBytes("\r\n")

                // caption
                out.writeBytes("--$boundary\r\n")
                out.writeBytes("Content-Disposition: form-data; name=\"caption\"\r\n\r\n")
                out.write(caption.toByteArray(Charsets.UTF_8))
                out.writeBytes("\r\n")

                // photo file
                out.writeBytes("--$boundary\r\n")
                out.writeBytes("Content-Disposition: form-data; name=\"photo\"; filename=\"${photoFile.name}\"\r\n")
                out.writeBytes("Content-Type: image/jpeg\r\n\r\n")
                photoFile.inputStream().use { input -> input.copyTo(out) }
                out.writeBytes("\r\n--$boundary--\r\n")
                out.flush()
            }

            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.bufferedReader()?.readText().orEmpty()
            val json = JSONObject(body)
            if (json.optBoolean("ok", false)) {
                val msgId = json.optJSONObject("result")?.optLong("message_id", 0L) ?: 0L
                TelegramUploadResult(true, messageId = msgId)
            } else {
                TelegramUploadResult(false, error = json.optString("description", "Lỗi HTTP $code"))
            }
        } catch (e: Exception) {
            TelegramUploadResult(false, error = e.message ?: "Lỗi kết nối Telegram")
        }
    }

    suspend fun deleteMessages(cfg: TelegramConfig, messageIds: List<Long>): Int = withContext(Dispatchers.IO) {
        if (!cfg.isConfigured || messageIds.isEmpty()) return@withContext 0
        var deleted = 0
        for (id in messageIds) {
            if (id <= 0L) continue
            try {
                val url = URL("https://api.telegram.org/bot${cfg.botToken.trim()}/deleteMessage?chat_id=${cfg.chatId.trim()}&message_id=$id")
                val conn = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 8000
                    readTimeout = 8000
                }
                val body = conn.inputStream.bufferedReader().readText()
                if (JSONObject(body).optBoolean("ok", false)) deleted++
            } catch (_: Exception) {
            }
        }
        deleted
    }

    fun openTelegramApp(ctx: Context) {
        try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse("tg://resolve")).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            ctx.startActivity(intent)
        } catch (_: Exception) {
            runCatching {
                val web = Intent(Intent.ACTION_VIEW, Uri.parse("https://web.telegram.org")).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                ctx.startActivity(web)
            }
        }
    }

    fun nowTimeHHmm(): String = SimpleDateFormat("HH:mm", Locale.US).format(Date())
}
