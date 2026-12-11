package com.smartwarehouse.scanner.search

import android.content.*
import android.net.Uri
import androidx.core.content.FileProvider
import java.io.File

object Ship32ShareHelper {
    private fun toShareUri(ctx: Context, file: File): Uri {
        val auth = "${ctx.packageName}.fileprovider"
        return runCatching { FileProvider.getUriForFile(ctx, auth, file) }.getOrElse {
            val tmpDir = File(ctx.cacheDir, "cam_tmp").apply { mkdirs() }
            val copy = File(tmpDir, file.name)
            if (!copy.exists() || copy.length() != file.length()) file.copyTo(copy, overwrite = true)
            FileProvider.getUriForFile(ctx, auth, copy)
        }
    }

    fun sharePhotos(ctx: Context, paths: List<String>, chooserTitle: String = "Gửi ảnh qua Zalo / Messenger"): Result<Int> = runCatching {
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
}
