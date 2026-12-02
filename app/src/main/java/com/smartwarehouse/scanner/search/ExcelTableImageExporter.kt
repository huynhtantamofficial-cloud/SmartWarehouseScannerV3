package com.smartwarehouse.scanner.search

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.*
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.text.SimpleDateFormat
import java.util.*

object ExcelTableImageExporter {
    fun exportAndShare(context: Context, session: ActiveSearchSession): Result<Uri> =
        exportItemsAndShare(context, session.sessionDateLabel, session.zoneName, session.items)

    fun exportHistoryAndShare(context: Context, entry: DailyHistoryEntry): Result<Uri> =
        exportItemsAndShare(context, entry.dateLabel, entry.zoneName, entry.items)

    private fun exportItemsAndShare(context: Context, dateLabel: String, zoneName: String, items: List<SearchTargetItem>): Result<Uri> = runCatching {
        val bmp = renderTableBitmap(dateLabel, zoneName, items)
        val uri = saveToGallery(context, bmp)
        bmp.recycle()
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(send, "Gửi ảnh bảng kiểm hàng").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        uri
    }

    private fun saveToGallery(context: Context, bmp: Bitmap): Uri {
        val name = "BangKiemHang_${SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(Date())}.png"
        val cv = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, name)
            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/SmartWarehouse")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
        }
        val resolver = context.contentResolver
        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cv) ?: error("Không lưu được ảnh")
        resolver.openOutputStream(uri)?.use { out -> bmp.compress(Bitmap.CompressFormat.PNG, 100, out) }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            cv.clear(); cv.put(MediaStore.Images.Media.IS_PENDING, 0); resolver.update(uri, cv, null, null)
        }
        return uri
    }

    private fun renderTableBitmap(dateLabel: String, zoneName: String, items: List<SearchTargetItem>): Bitmap {
        val cols = intArrayOf(0, 76, 156, 446, 686, 1016, 1360)
        val headers = arrayOf("✓", "STT", "Mã hàng (Nhỏ → Lớn)", "Mã MEV (Cont)", "Trạng thái / Giờ xong", "Ghi chú vấn đề")
        val bannerH = 112; val headH = 54; val rowH = 54
        val totalH = bannerH + headH + items.size * rowH + 16
        val bmp = Bitmap.createBitmap(1360, totalH, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp); c.drawColor(Color.WHITE)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val lineP = Paint().apply { color = Color.parseColor("#BDBDBD"); strokeWidth = 2f; style = Paint.Style.STROKE }

        p.color = Color.parseColor("#1B5E20"); c.drawRect(0f, 0f, 1360f, bannerH.toFloat(), p)
        p.color = Color.WHITE; p.textSize = 32f; p.typeface = Typeface.DEFAULT_BOLD
        c.drawText("BẢNG EXCEL TÌM & KIỂM HÀNG", 24f, 46f, p)
        val ts = SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault()).format(Date())
        val foundCnt = items.count { it.found }
        p.color = Color.parseColor("#C8E6C9"); p.textSize = 21f; p.typeface = Typeface.DEFAULT
        c.drawText("Ngày: ${dateLabel.ifBlank { ts.substring(0, 10) }}  •  Khu: $zoneName  •  Đã có: $foundCnt/${items.size}  •  Xuất: $ts", 24f, 86f, p)

        val hTop = bannerH.toFloat(); val hBot = (bannerH + headH).toFloat()
        p.color = Color.parseColor("#2E7D32"); c.drawRect(0f, hTop, 1360f, hBot, p)
        p.color = Color.WHITE; p.textSize = 20f; p.typeface = Typeface.DEFAULT_BOLD
        for (i in headers.indices) {
            c.drawText(headers[i], cols[i] + 12f, hTop + 35f, p)
            c.drawLine(cols[i].toFloat(), hTop, cols[i].toFloat(), totalH - 16f, lineP)
        }
        c.drawLine(1360f, hTop, 1360f, totalH - 16f, lineP)

        val timeFmt = SimpleDateFormat("HH:mm dd/MM", Locale.getDefault())
        items.forEachIndexed { idx, item ->
            val y0 = (bannerH + headH + idx * rowH).toFloat(); val y1 = y0 + rowH
            p.color = if (item.found) Color.parseColor("#212121") else if (idx % 2 == 0) Color.WHITE else Color.parseColor("#F5F5F5")
            c.drawRect(0f, y0, 1360f, y1, p); c.drawLine(0f, y1, 1360f, y1, lineP)
            val fg = if (item.found) Color.WHITE else Color.parseColor("#111111")
            p.color = if (item.found) Color.parseColor("#00E676") else fg; p.typeface = Typeface.DEFAULT_BOLD; p.textSize = 24f
            c.drawText(if (item.found) "☑" else "☐", 24f, y0 + 36f, p)
            p.color = fg; p.typeface = Typeface.DEFAULT; p.textSize = 20f
            c.drawText("${idx + 1}", cols[1] + 14f, y0 + 35f, p)
            p.typeface = Typeface.DEFAULT_BOLD; p.isStrikeThruText = item.found
            c.drawText(fitText(item.code, p, 266f), cols[2] + 12f, y0 + 35f, p); p.isStrikeThruText = false
            p.typeface = Typeface.DEFAULT
            c.drawText(fitText(item.mevCode.ifBlank { "-" }, p, 216f), cols[3] + 12f, y0 + 35f, p)
            p.color = if (item.found) Color.parseColor("#69F0AE") else Color.parseColor("#D32F2F"); p.typeface = Typeface.DEFAULT_BOLD
            val doneTime = if (item.found && item.foundAtMs > 0L) " • ${timeFmt.format(Date(item.foundAtMs))}" else ""
            val st = if (item.found) "ĐÃ CÓ (${item.foundZoneName})$doneTime" else "Chưa thấy"
            c.drawText(fitText(st, p, 306f), cols[4] + 12f, y0 + 35f, p)
            p.color = if (item.found) Color.parseColor("#FFCC80") else fg; p.typeface = Typeface.DEFAULT
            c.drawText(fitText(item.note.ifBlank { "-" }, p, 320f), cols[5] + 12f, y0 + 35f, p)
        }
        return bmp
    }

    private fun fitText(text: String, p: Paint, maxW: Float): String {
        if (p.measureText(text) <= maxW) return text
        var end = text.length
        while (end > 1 && p.measureText(text.substring(0, end) + "…") > maxW) end--
        return text.substring(0, end) + "…"
    }
}
