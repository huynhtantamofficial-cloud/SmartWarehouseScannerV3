package com.smartwarehouse.scanner.search

import org.json.JSONObject
import java.io.*
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

data class TelegramUploadResult(val fileId: String, val messageId: Long?)

object TelegramBotClient {
    fun sendDocumentFile(
        botToken: String,
        chatId: String,
        file: File,
        caption: String,
        mimeType: String = "application/octet-stream"
    ): Result<TelegramUploadResult> = runCatching {
        val token = botToken.trim()
        val cid = chatId.trim()
        require(token.isNotEmpty() && cid.isNotEmpty()) { "Thiếu Bot Token hoặc Chat ID" }
        require(file.exists() && file.length() > 0L) { "Không tìm thấy tệp để gửi" }

        val boundary = "----TeleBoundary${System.currentTimeMillis()}"
        val url = URL("https://api.telegram.org/bot$token/sendDocument")
        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = 25000
            readTimeout = 60000
            setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
        }

        val crlf = "\r\n"
        DataOutputStream(BufferedOutputStream(conn.outputStream)).use { out ->
            out.writeBytes("--$boundary$crlf")
            out.writeBytes("Content-Disposition: form-data; name=\"chat_id\"$crlf$crlf$cid$crlf")

            out.writeBytes("--$boundary$crlf")
            out.writeBytes("Content-Disposition: form-data; name=\"caption\"$crlf$crlf")
            out.write(caption.toByteArray(Charsets.UTF_8))
            out.writeBytes(crlf)

            out.writeBytes("--$boundary$crlf")
            out.writeBytes("Content-Disposition: form-data; name=\"document\"; filename=\"${file.name}\"$crlf")
            out.writeBytes("Content-Type: $mimeType$crlf$crlf")

            FileInputStream(file).use { fis ->
                val buf = ByteArray(16384)
                var n: Int
                while (fis.read(buf).also { n = it } > 0) out.write(buf, 0, n)
            }
            out.writeBytes("$crlf--$boundary--$crlf")
            out.flush()
        }

        val code = conn.responseCode
        val body = (if (code in 200..299) conn.inputStream else conn.errorStream)
            ?.bufferedReader()?.use { it.readText() }.orEmpty()
        conn.disconnect()

        val json = JSONObject(body)
        if (!json.optBoolean("ok", false)) {
            error(json.optString("description", "Telegram lỗi HTTP $code"))
        }
        val resultObj = json.optJSONObject("result")
        val fileId = resultObj?.optJSONObject("document")?.optString("file_id").orEmpty()
        require(fileId.isNotEmpty()) { "Không nhận được file_id từ Telegram" }
        val msgId = if (resultObj?.has("message_id") == true) resultObj.optLong("message_id") else null
        TelegramUploadResult(fileId = fileId, messageId = msgId)
    }

    fun sendOriginalImage(
        botToken: String,
        chatId: String,
        imageFile: File,
        caption: String
    ): Result<TelegramUploadResult> = sendDocumentFile(botToken, chatId, imageFile, caption, "image/jpeg")

    fun downloadImageByFileId(
        botToken: String,
        fileId: String,
        targetFile: File
    ): Result<File> = runCatching {
        val token = botToken.trim()
        require(token.isNotEmpty() && fileId.isNotBlank()) { "Thiếu Bot Token hoặc file_id" }

        val encodedId = URLEncoder.encode(fileId.trim(), "UTF-8")
        val metaConn = (URL("https://api.telegram.org/bot$token/getFile?file_id=$encodedId").openConnection() as HttpURLConnection).apply {
            connectTimeout = 15000
            readTimeout = 20000
        }
        val metaCode = metaConn.responseCode
        val metaBody = (if (metaCode in 200..299) metaConn.inputStream else metaConn.errorStream)
            ?.bufferedReader()?.use { it.readText() }.orEmpty()
        metaConn.disconnect()

        val metaJson = JSONObject(metaBody)
        if (!metaJson.optBoolean("ok", false)) {
            error(metaJson.optString("description", "getFile lỗi HTTP $metaCode"))
        }
        val filePath = metaJson.optJSONObject("result")?.optString("file_path").orEmpty()
        require(filePath.isNotEmpty()) { "Telegram không trả về file_path" }

        val dlConn = (URL("https://api.telegram.org/file/bot$token/$filePath").openConnection() as HttpURLConnection).apply {
            connectTimeout = 20000
            readTimeout = 45000
        }
        val dlCode = dlConn.responseCode
        if (dlCode !in 200..299) {
            dlConn.disconnect()
            error("Tải file Telegram lỗi HTTP $dlCode")
        }
        targetFile.parentFile?.mkdirs()
        val tmpFile = File(targetFile.parentFile, "${targetFile.name}.tmp")
        try {
            dlConn.inputStream.use { inp ->
                FileOutputStream(tmpFile).use { out -> inp.copyTo(out, 16384) }
            }
            if (targetFile.exists()) targetFile.delete()
            tmpFile.renameTo(targetFile)
            targetFile
        } finally {
            dlConn.disconnect()
            if (tmpFile.exists()) tmpFile.delete()
        }
    }

    fun deleteMessage(botToken: String, chatId: String, messageId: Long): Result<Boolean> = runCatching {
        val token = botToken.trim()
        val cid = URLEncoder.encode(chatId.trim(), "UTF-8")
        require(token.isNotEmpty() && cid.isNotEmpty()) { "Thiếu Bot Token hoặc Chat ID" }
        val conn = (URL("https://api.telegram.org/bot$token/deleteMessage?chat_id=$cid&message_id=$messageId").openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 15000
            readTimeout = 20000
        }
        val code = conn.responseCode
        val body = (if (code in 200..299) conn.inputStream else conn.errorStream)
            ?.bufferedReader()?.use { it.readText() }.orEmpty()
        conn.disconnect()
        JSONObject(body).optBoolean("ok", false)
    }

    fun getFileSize(botToken: String, fileId: String): Result<Long> = runCatching {
        val token = botToken.trim()
        val enc = URLEncoder.encode(fileId.trim(), "UTF-8")
        val conn = (URL("https://api.telegram.org/bot$token/getFile?file_id=$enc").openConnection() as HttpURLConnection).apply {
            connectTimeout = 15000
            readTimeout = 20000
        }
        val code = conn.responseCode
        val body = (if (code in 200..299) conn.inputStream else conn.errorStream)
            ?.bufferedReader()?.use { it.readText() }.orEmpty()
        conn.disconnect()
        val json = JSONObject(body)
        if (!json.optBoolean("ok", false)) error(json.optString("description", "getFile lỗi HTTP $code"))
        json.optJSONObject("result")?.optLong("file_size", 0L) ?: 0L
    }
}
