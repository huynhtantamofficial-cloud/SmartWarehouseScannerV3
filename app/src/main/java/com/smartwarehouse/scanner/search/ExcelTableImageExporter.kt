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
    fun exportAndShare(ctx: Context, s: ActiveSearchSession, mode: ExportImageMode = ExportImageMode.ALL): Result<Uri> {
        val list = when (mode) { ExportImageMode.ALL -> s.items; ExportImageMode.UNFOUND -> s.items.filter { !it.found }; ExportImageMode.FOUND -> s.items.filter { it.found } }
        return exportItems(ctx, s.sessionDateLabel, list, mode)
    }
    fun exportHistoryAndShare(ctx: Context, e: DailyHistoryEntry): Result<Uri> = exportItems(ctx, e.dateLabel, e.items, ExportImageMode.ALL)
    private fun exportItems(ctx: Context, dLbl: String, items: List<SearchTargetItem>, mode: ExportImageMode): Result<Uri> = runCatching {
        val bmp = renderBmp(dLbl, items, mode); val uri = savePng(ctx, bmp, mode); bmp.recycle()
        val send = Intent(Intent.ACTION_SEND).apply { type = "image/png"; putExtra(Intent.EXTRA_STREAM, uri); addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        ctx.startActivity(Intent.createChooser(send, "Gửi ảnh bảng kiểm hàng").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); uri
    }
    private fun savePng(ctx: Context, bmp: Bitmap, mode: ExportImageMode): Uri {
        val n = "${mode.filePrefix}_${SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(Date())}.png"
        val cv = ContentValues().apply { put(MediaStore.Images.Media.DISPLAY_NAME, n); put(MediaStore.Images.Media.MIME_TYPE, "image/png"); if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) { put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/SmartWarehouse"); put(MediaStore.Images.Media.IS_PENDING, 1) } }
        val r = ctx.contentResolver; val u = r.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cv) ?: error("Lỗi lưu ảnh")
        r.openOutputStream(u)?.use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) { cv.clear(); cv.put(MediaStore.Images.Media.IS_PENDING, 0); r.update(u, cv, null, null) }
        return u
    }
    private fun renderBmp(dLbl: String, items: List<SearchTargetItem>, mode: ExportImageMode): Bitmap {
        val cols = intArrayOf(0, 70, 142, 412, 632, 872, 1152, 1520)
        val hdr = arrayOf("✓", "STT", "Mã vật tư", "MEV / Cont", "Khu vực tìm", "Trạng thái / Giờ", "Ghi chú / Vị trí / SL")
        val h = 166 + maxOf(items.size, 1) * 54 + 16; val bmp = Bitmap.createBitmap(1520, h, Bitmap.Config.ARGB_8888); val c = Canvas(bmp); c.drawColor(Color.WHITE)
        val p = Paint(Paint.ANTI_ALIAS_FLAG); val lp = Paint().apply { color = Color.parseColor("#BDBDBD"); strokeWidth = 2f }
        p.color = Color.parseColor("#1B5E20"); c.drawRect(0f, 0f, 1520f, 112f, p)
        p.color = Color.WHITE; p.textSize = 30f; p.typeface = Typeface.DEFAULT_BOLD; c.drawText(mode.titleLabel, 24f, 46f, p)
        val ts = SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault()).format(Date())
        p.color = Color.parseColor("#C8E6C9"); p.textSize = 21f; p.typeface = Typeface.DEFAULT; c.drawText("Ngày: ${dLbl.ifBlank { ts.substring(0, 10) }}  •  Số dòng: ${items.size}  •  Xuất: $ts", 24f, 86f, p)
        p.color = Color.parseColor("#2E7D32"); c.drawRect(0f, 112f, 1520f, 166f, p)
        p.color = Color.WHITE; p.textSize = 20f; p.typeface = Typeface.DEFAULT_BOLD
        for (i in hdr.indices) { c.drawText(hdr[i], cols[i] + 10f, 147f, p); c.drawLine(cols[i].toFloat(), 112f, cols[i].toFloat(), h - 16f, lp) }
        c.drawLine(1520f, 112f, 1520f, h - 16f, lp)
        if (items.isEmpty()) { p.color = Color.parseColor("#555555"); p.textSize = 22f; c.drawText("Không có mã nào thuộc nhóm này.", 24f, 202f, p); return bmp }
        val tf = SimpleDateFormat("HH:mm dd/MM", Locale.getDefault())
        items.forEachIndexed { idx, it ->
            val y0 = (166 + idx * 54).toFloat(); val y1 = y0 + 54f
            p.color = if (it.found) Color.parseColor("#212121") else if (idx % 2 == 0) Color.WHITE else Color.parseColor("#F5F5F5"); c.drawRect(0f, y0, 1520f, y1, p); c.drawLine(0f, y1, 1520f, y1, lp)
            val fg = if (it.found) Color.WHITE else Color.parseColor("#111111")
            p.color = if (it.found) Color.parseColor("#00E676") else fg; p.typeface = Typeface.DEFAULT_BOLD; p.textSize = 24f; c.drawText(if (it.found) "☑" else "☐", 20f, y0 + 36f, p)
            p.color = fg; p.typeface = Typeface.DEFAULT; p.textSize = 20f; c.drawText("${idx + 1}", cols[1] + 12f, y0 + 35f, p)
            p.typeface = Typeface.DEFAULT_BOLD; p.isStrikeThruText = it.found; c.drawText(fit(it.code, p, 248f), cols[2] + 10f, y0 + 35f, p); p.isStrikeThruText = false
            p.typeface = Typeface.DEFAULT; c.drawText(fit(it.mevCode.ifBlank { "-" }, p, 198f), cols[3] + 10f, y0 + 35f, p)
            p.color = if (it.found) Color.parseColor("#80D8FF") else Color.parseColor("#1565C0"); p.typeface = Typeface.DEFAULT_BOLD; c.drawText(fit(it.targetArea.ifBlank { "-" }, p, 218f), cols[4] + 10f, y0 + 35f, p)
            p.color = if (it.found) Color.parseColor("#69F0AE") else Color.parseColor("#D32F2F")
            val dt = if (it.found && it.foundAtMs > 0L) " • ${tf.format(Date(it.foundAtMs))}" else ""
            c.drawText(fit(if (it.found) "ĐÃ CÓ (${it.foundZoneName})$dt" else "Chưa thấy", p, 258f), cols[5] + 10f, y0 + 35f, p)
            p.color = if (it.found) Color.parseColor("#FFCC80") else fg; p.typeface = Typeface.DEFAULT; c.drawText(fit(it.note.ifBlank { "-" }, p, 344f), cols[6] + 10f, y0 + 35f, p)
        }
        return bmp
    }
    private fun fit(t: String, p: Paint, maxW: Float): String { if (p.measureText(t) <= maxW) return t; var e = t.length; while (e > 1 && p.measureText(t.substring(0, e) + "…") > maxW) e--; return t.substring(0, e) + "…" }
}
