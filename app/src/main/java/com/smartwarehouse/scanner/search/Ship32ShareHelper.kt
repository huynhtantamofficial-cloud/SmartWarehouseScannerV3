package com.smartwarehouse.scanner.search

import android.content.*
import android.net.Uri
import androidx.core.content.FileProvider
import java.io.File

object Ship32ShareHelper {
    const val MIME_XLSX = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"

    private fun toShareUri(ctx: Context, file: File): Uri {
        val auth = "${ctx.packageName}.fileprovider"
        return runCatching { FileProvider.getUriForFile(ctx, auth, file) }.getOrElse {
            val tmpDir = File(ctx.cacheDir, "cam_tmp").apply { mkdirs() }
            val copy = File(tmpDir, file.name)
            if (!copy.exists() || copy.length() != file.length()) file.copyTo(copy, overwrite = true)
            FileProvider.getUriForFile(ctx, auth, copy)
        }
    }

    fun sharePhotos(
        ctx: Context,
        paths: List<String>,
        chooserTitle: String = "Gửi ảnh qua Zalo / Messenger"
    ): Result<Int> = runCatching {
        val files = paths.distinct().map { File(it) }.filter { it.exists() }
        if (files.isEmpty()) error("Chưa có ảnh nào để chia sẻ")
        val uris = ArrayList(files.map { toShareUri(ctx, it) })
        val intent = if (uris.size == 1) {
            Intent(Intent.ACTION_SEND).apply {
                type = "image/jpeg"
                putExtra(Intent.EXTRA_STREAM, uris.first())
                clipData = ClipData.newRawUri("photo", uris.first())
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        } else {
            Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                type = "image/jpeg"
                putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
                val clip = ClipData.newRawUri("photos", uris.first())
                for (i in 1 until uris.size) clip.addItem(ClipData.Item(uris[i]))
                clipData = clip
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        }
        ctx.startActivity(Intent.createChooser(intent, chooserTitle).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        uris.size
    }

    fun shareSingleFile(
        ctx: Context,
        file: File,
        mimeType: String = MIME_XLSX,
        chooserTitle: String = "Gửi file Excel (.xlsx)"
    ): Result<Boolean> = runCatching {
        require(file.exists() && file.length() > 0L) { "Không tìm thấy file để gửi" }
        val uri = toShareUri(ctx, file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            clipData = ClipData.newRawUri("file", uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        ctx.startActivity(Intent.createChooser(intent, chooserTitle).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    }

    fun sharePhotosWithExcel(
        ctx: Context,
        paths: List<String>,
        excelFile: File?,
        chooserTitle: String = "Gửi ảnh & file Excel"
    ): Result<Int> = runCatching {
        val files = paths.distinct().map { File(it) }.filter { it.exists() }.toMutableList()
        if (excelFile != null && excelFile.exists() && excelFile.length() > 0L) {
            if (files.isEmpty()) {
                shareSingleFile(ctx, excelFile, MIME_XLSX, chooserTitle).getOrThrow()
                return@runCatching 1
            }
            files.add(excelFile)
        } else {
            return sharePhotos(ctx, paths, chooserTitle)
        }
        val uris = ArrayList(files.map { toShareUri(ctx, it) })
        val intent = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
            type = "*/*"
            putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("image/jpeg", MIME_XLSX))
            putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
            val clip = ClipData.newRawUri("photos_and_excel", uris.first())
            for (i in 1 until uris.size) clip.addItem(ClipData.Item(uris[i]))
            clipData = clip
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        ctx.startActivity(Intent.createChooser(intent, chooserTitle).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        uris.size
    }
}
