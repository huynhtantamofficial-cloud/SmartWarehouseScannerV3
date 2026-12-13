package com.smartwarehouse.scanner.search

import android.content.*
import android.graphics.*
import android.net.Uri
import android.os.*
import android.provider.MediaStore
import java.text.SimpleDateFormat
import java.util.*

enum class ExportImageMode(val titleLabel: String, val filePrefix: String) {
    ALL("BẢNG TỔNG KẾT TÌM LIỆU KHO SMT", "TongKet"),
    UNFOUND("BẢNG CHƯA TÌM THẤY (CÒN THIẾU)", "ChuaTimThay"),
    FOUND("BẢNG ĐÃ TÌM THẤY (ĐÃ XONG)", "DaTimThay")
}

object ExcelTableImageExporter {
    private val tRegex = Regex("^(.*?)T(\\d*)$", RegexOption.IGNORE_CASE)

    private fun sortClean(items: List<SearchTargetItem>): List<SearchTargetItem> =
        items.sortedWith(compareBy(
            { tRegex.matches(it.code.trim()) },
            {
                val m = tRegex.matchEntire(it.code.trim())
                if (m == null) -1 else (m.groupValues[2].toIntOrNull() ?: 0)
            },
            {
                val m = tRegex.matchEntire(it.code.trim())
                (m?.groupValues?.get(1) ?: it.code).trim().uppercase()
            },
            { it.code.trim().uppercase() }
        ))

    fun exportAndShare(ctx: Context, s: ActiveSearchSession, mode: ExportImageMode = ExportImageMode.ALL): Result<Uri> {
        val list = when (mode) {
            ExportImageMode.ALL -> s.items
            ExportImageMode.UNFOUND -> s.items.filter { !it.found }
            ExportImageMode.FOUND -> s.items.filter { it.found }
        }
        return exportItems(ctx, s.sessionDateLabel, sortClean(list), mode)
    }

    fun exportHistoryAndShare(ctx: Context, e: DailyHistoryEntry): Result<Uri> =
        exportItems(ctx, e.dateLabel, sortClean(e.items), ExportImageMode.ALL)

    private fun exportItems(ctx: Context, dLbl: String, items: List<SearchTargetItem>, mode: ExportImageMode): Result<Uri> = runCatching {
        val bmp = renderBmp(dLbl, items, mode)
        val uri = savePng(ctx, bmp, mode)
        bmp.recycle()
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        ctx.startActivity(Intent.createChooser(send, "Gửi ảnh bảng kiểm hàng").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        uri
    }

    private fun savePng(ctx: Context, bmp: Bitmap, mode: ExportImageMode): Uri {
        val n = "${mode.filePrefix}_${SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(Date())}.png"
        val cv = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, n)
            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/SmartWarehouse")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
        }
        val r = ctx.contentResolver
        val u = r.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cv) ?: error("Lỗi lưu ảnh")
        r.openOutputStream(u)?.use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            cv.clear()
            cv.put(MediaStore.Images.Media.IS_PENDING, 0)
            r.update(u, cv, null, null)
        }
        return u
    }

    private fun renderBmp(dLbl: String, items: List<SearchTargetItem>, mode: ExportImageMode): Bitmap {
        val w = 1120
        val cols = intArrayOf(0, 70, 140, 440, 760, w)
        val hdr = arrayOf("✓", "STT", "Mã vật tư", "Trạng thái / Giờ", "Ghi chú")
        val h = 166 + maxOf(items.size, 1) * 54 + 16
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(Color.WHITE)

        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val lp = Paint().apply { color = Color.parseColor("#BDBDBD"); strokeWidth = 2f }

        p.color = Color.parseColor("#1B5E20")
        c.drawRect(0f, 0f, w.toFloat(), 112f, p)
        p.color = Color.WHITE; p.textSize = 28f; p.typeface = Typeface.DEFAULT_BOLD
        c.drawText(mode.titleLabel, 24f, 46f, p)

        val ts = SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault()).format(Date())
        val okCnt = items.count { it.found }
        val missCnt = items.size - okCnt
        p.color = Color.parseColor("#C8E6C9"); p.textSize = 20f; p.typeface = Typeface.DEFAULT
        c.drawText("Ngày: ${dLbl.ifBlank { ts.substring(0, 10) }}  •  OK: $okCnt  •  Chưa thấy: $missCnt  •  Xuất: $ts", 24f, 86f, p)

        p.color = Color.parseColor("#2E7D32")
        c.drawRect(0f, 112f, w.toFloat(), 166f, p)
        p.color = Color.WHITE; p.textSize = 20f; p.typeface = Typeface.DEFAULT_BOLD
        for (i in hdr.indices) {
            c.drawText(hdr[i], cols[i] + 10f, 147f, p)
            c.drawLine(cols[i].toFloat(), 112f, cols[i].toFloat(), h - 16f, lp)
        }
        c.drawLine(w.toFloat(), 112f, w.toFloat(), h - 16f, lp)

        if (items.isEmpty()) {
            p.color = Color.parseColor("#555555"); p.textSize = 22f
            c.drawText("Không có mã nào thuộc nhóm này.", 24f, 202f, p)
            return bmp
        }

        val tf = SimpleDateFormat("HH:mm dd/MM", Locale.getDefault())
        val green = Color.parseColor("#2E7D32")
        val red = Color.parseColor("#D32F2F")
        val dark = Color.parseColor("#111111")

        items.forEachIndexed { idx, it ->
            val y0 = (166 + idx * 54).toFloat()
            val y1 = y0 + 54f
            p.color = if (!it.found) Color.parseColor("#FFF5F5") else if (idx % 2 == 0) Color.WHITE else Color.parseColor("#F5F5F5")
            c.drawRect(0f, y0, w.toFloat(), y1, p)
            c.drawLine(0f, y1, w.toFloat(), y1, lp)

            p.color = if (it.found) green else red
            p.typeface = Typeface.DEFAULT_BOLD; p.textSize = 24f
            c.drawText(if (it.found) "☑" else "☐", 20f, y0 + 36f, p)

            p.color = dark; p.typeface = Typeface.DEFAULT; p.textSize = 20f
            c.drawText("${idx + 1}", cols[1] + 12f, y0 + 35f, p)

            p.color = if (it.found) dark else red
            p.typeface = Typeface.DEFAULT_BOLD
            c.drawText(fit(it.code, p, 280f), cols[2] + 10f, y0 + 35f, p)

            p.color = if (it.found) green else red
            val dt = if (it.found && it.foundAtMs > 0L) " • ${tf.format(Date(it.foundAtMs))}" else ""
            c.drawText(fit(if (it.found) "OK$dt" else "Chưa thấy", p, 300f), cols[3] + 10f, y0 + 35f, p)

            p.color = if (it.found) Color.parseColor("#333333") else red
            p.typeface = Typeface.DEFAULT
            c.drawText(fit(it.note.ifBlank { "-" }, p, 340f), cols[4] + 10f, y0 + 35f, p)
        }
        return bmp
    }

    private fun fit(t: String, p: Paint, maxW: Float): String {
        if (p.measureText(t) <= maxW) return t
        var e = t.length
        while (e > 1 && p.measureText(t.substring(0, e) + "…") > maxW) e--
        return t.substring(0, e) + "…"
    }
}
