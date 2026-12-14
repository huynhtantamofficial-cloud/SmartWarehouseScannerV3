package com.smartwarehouse.scanner.salary

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.widget.Toast
import androidx.core.content.FileProvider
import java.io.File
import java.io.FileOutputStream

object SalaryExporter {

    @Suppress("DEPRECATION")
    private fun getProviderAuthority(ctx: Context): String {
        return try {
            val info = ctx.packageManager.getPackageInfo(ctx.packageName, PackageManager.GET_PROVIDERS)
            val fp = info.providers?.firstOrNull { it.name.contains("FileProvider") }
            fp?.authority ?: "${ctx.packageName}.fileprovider"
        } catch (_: Exception) {
            "${ctx.packageName}.fileprovider"
        }
    }

    fun shareAttendanceCsv(ctx: Context, result: MonthlyCalcResult, periodLabel: String) {
        try {
            val dir = File(ctx.cacheDir, "shared_salary").apply { mkdirs() }
            val file = File(dir, "BangChamCong_T${result.month}_${result.year}.csv")
            val sb = StringBuilder()
            sb.append('\uFEFF') // UTF-8 BOM cho Excel
            sb.appendLine("BẢNG CHẤM CÔNG - ${result.profile.meta.company}")
            sb.appendLine("$periodLabel | Nhân viên: ${result.profile.meta.empName} (${result.profile.meta.empId})")
            sb.appendLine("Ngày,Thứ,Trạng thái,Số công,Giờ OT,Tiền công,Tiền tăng ca,Phụ cấp,Thực nhận")
            for (d in result.days) {
                val dv = d.values
                val st = when (d.record.status) {
                    WorkStatus.NIGHT -> "Ca đêm"
                    WorkStatus.LEAVE -> "Nghỉ phép"
                    WorkStatus.OFF -> "Nghỉ"
                    else -> "Đủ công"
                }
                sb.appendLine(
                    "${String.format("%02d/%02d/%04d", d.dayOfMonth, result.month, result.year)}," +
                    "${d.dowLabel},$st,${formatNum(d.record.cong)},${formatNum(d.record.ot)}," +
                    "${formatVnd(dv["tien_cong"] ?: 0.0)},${formatVnd(dv["tien_ot"] ?: 0.0)}," +
                    "${formatVnd(dv["phu_cap"] ?: 0.0)},${formatVnd(dv["thuc_nhan"] ?: 0.0)}"
                )
            }
            val thucLinh = result.values["thuc_linh"] ?: result.sumDailyIncome
            sb.appendLine(",,,${formatNum(result.totalCong)},${formatNum(result.totalOt)},,,,${formatVnd(thucLinh)}")
            file.writeText(sb.toString(), Charsets.UTF_8)

            val uri = FileProvider.getUriForFile(ctx, getProviderAuthority(ctx), file)
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "text/csv"
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            ctx.startActivity(Intent.createChooser(intent, "Gửi bảng chấm công").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: Exception) {
            Toast.makeText(ctx, "Lỗi xuất file: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    fun sharePayslipImage(
        ctx: Context,
        result: MonthlyCalcResult,
        values: Map<String, Double>,
        periodLabel: String,
        dateStr: String
    ) {
        try {
            val w = 1080
            val pad = 44f
            val borderPaint = Paint().apply {
                color = Color.parseColor("#90A4AE")
                style = Paint.Style.STROKE
                strokeWidth = 2.5f
            }
            val headerFill = Paint().apply {
                color = Color.parseColor("#ECEFF1")
                style = Paint.Style.FILL
            }
            val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#1A1C1E")
                textSize = 32f
                typeface = Typeface.DEFAULT
            }
            val boldPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#1A1C1E")
                textSize = 32f
                typeface = Typeface.DEFAULT_BOLD
            }
            val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#546E7A")
                textSize = 26f
            }
            val greenBold = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#0F9D76")
                textSize = 36f
                typeface = Typeface.DEFAULT_BOLD
            }

            val meta = result.profile.meta
            val incomeRows = result.profile.payslipIncome
            val dedRows = result.profile.payslipDeductions
            val estimatedH = 620 + (incomeRows.size + dedRows.size) * 68 + 260
            val bmp = Bitmap.createBitmap(w, estimatedH.coerceAtLeast(1200), Bitmap.Config.ARGB_8888)
            val c = Canvas(bmp)
            c.drawColor(Color.WHITE)

            var y = pad
            val left = pad
            val right = w - pad
            val col1 = left + 100f
            val col2 = right - 260f

            fun drawBoxLine(txt: String, paint: Paint = textPaint, center: Boolean = false) {
                val h = 58f
                c.drawRect(left, y, right, y + h, borderPaint)
                if (center) {
                    val tw = paint.measureText(txt)
                    c.drawText(txt, (w - tw) / 2f, y + 40f, paint)
                } else {
                    c.drawText(txt, left + 20f, y + 40f, paint)
                }
                y += h
            }

            if (meta.company.isNotEmpty()) drawBoxLine(meta.company, boldPaint)
            if (meta.address.isNotEmpty()) drawBoxLine("Địa chỉ: ${meta.address}", textPaint)

            // Tiêu đề phiếu lương
            c.drawRect(left, y, right, y + 115f, borderPaint)
            val title = "PHIẾU LƯƠNG"
            val titleP = Paint(boldPaint).apply { textSize = 42f }
            c.drawText(title, (w - titleP.measureText(title)) / 2f, y + 54f, titleP)
            c.drawText(periodLabel, (w - subPaint.measureText(periodLabel)) / 2f, y + 94f, subPaint)
            y += 115f

            drawBoxLine(dateStr, textPaint)

            val infoPairs = buildList {
                if (meta.empId.isNotEmpty()) add("Mã nhân viên" to meta.empId)
                if (meta.empName.isNotEmpty()) add("Họ và tên" to meta.empName)
                if (meta.role.isNotEmpty()) add("Chức danh" to meta.role)
                val luongCb = values["luong_cb"] ?: 0.0
                if (luongCb > 0) add("Lương đóng BHBB" to formatVnd(luongCb))
                add("Ngày công đi làm" to formatNum(result.totalCong))
                val cc = values["cong_chuan"] ?: 0.0
                if (cc > 0) add("Ngày công chuẩn" to formatNum(cc))
            }
            val infoTop = y
            for ((k, v) in infoPairs) {
                c.drawText(k, left + 20f, y + 36f, textPaint)
                c.drawText(v, left + 420f, y + 36f, boldPaint)
                y += 50f
            }
            c.drawRect(left, infoTop, right, y, borderPaint)
            y += 22f

            fun drawTable(headerName: String, rows: List<PayslipRow>, totalLabel: String, totalVal: Double) {
                val hh = 58f
                c.drawRect(left, y, right, y + hh, headerFill)
                c.drawRect(left, y, right, y + hh, borderPaint)
                c.drawLine(col1, y, col1, y + hh, borderPaint)
                c.drawLine(col2, y, col2, y + hh, borderPaint)
                c.drawText("STT", left + 22f, y + 40f, boldPaint)
                c.drawText(headerName, col1 + 20f, y + 40f, boldPaint)
                val amtH = "Số tiền"
                c.drawText(amtH, right - 20f - boldPaint.measureText(amtH), y + 40f, boldPaint)
                y += hh

                for (r in rows) {
                    val sub = if (r.sub.isNotEmpty()) renderSubTemplate(r.sub, values) else ""
                    val rh = if (sub.isNotEmpty()) 82f else 56f
                    c.drawRect(left, y, right, y + rh, borderPaint)
                    c.drawLine(col1, y, col1, y + rh, borderPaint)
                    c.drawLine(col2, y, col2, y + rh, borderPaint)
                    c.drawText(r.stt, left + 24f, y + 38f, textPaint)
                    val p = if (r.bold) boldPaint else textPaint
                    c.drawText(r.label, col1 + 20f, y + 38f, p)
                    if (sub.isNotEmpty()) {
                        c.drawText(sub, col1 + 20f, y + 68f, subPaint)
                    }
                    val valStr = formatVnd(values[r.key] ?: 0.0)
                    c.drawText(valStr, right - 20f - p.measureText(valStr), y + 38f, p)
                    y += rh
                }

                c.drawRect(left, y, right, y + hh, borderPaint)
                c.drawText(totalLabel, left + 20f, y + 40f, boldPaint)
                val tStr = formatVnd(totalVal)
                c.drawText(tStr, right - 20f - boldPaint.measureText(tStr), y + 40f, boldPaint)
                y += hh + 22f
            }

            drawTable("Các khoản thu nhập", incomeRows, "Tổng cộng", values["tong_thu_nhap"] ?: 0.0)
            drawTable("Các khoản trừ vào lương", dedRows, "Tổng cộng", values["tong_tru"] ?: 0.0)

            val thucLinh = values["thuc_linh"] ?: 0.0
            c.drawRect(left, y, right, y + 64f, borderPaint)
            c.drawText("Tổng số tiền lương thực nhận", left + 20f, y + 43f, boldPaint)
            val tlStr = formatVnd(thucLinh)
            c.drawText(tlStr, right - 20f - greenBold.measureText(tlStr), y + 44f, greenBold)
            y += 64f

            val words = "Bằng chữ: ${VietnameseMoney.toWords(thucLinh)}"
            val italicP = Paint(textPaint).apply {
                textSize = 28f
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.ITALIC)
            }
            c.drawRect(left, y, right, y + 64f, borderPaint)
            c.drawText(words, left + 20f, y + 42f, italicP)
            y += 96f

            // Ký tên
            c.drawText("Người lập phiếu", left + 90f, y, boldPaint)
            c.drawText("Người nhận tiền", right - 310f, y, boldPaint)
            y += 34f
            c.drawText("Ký và ghi rõ họ tên", left + 80f, y, subPaint)
            c.drawText("Ký và ghi rõ họ tên", right - 320f, y, subPaint)
            y += 85f
            c.drawText(meta.empName, right - 310f, y, boldPaint)
            y += 50f

            val finalH = y.toInt().coerceIn(400, bmp.height)
            val cropped = Bitmap.createBitmap(bmp, 0, 0, w, finalH)

            val dir = File(ctx.cacheDir, "shared_salary").apply { mkdirs() }
            val imgFile = File(dir, "PhieuLuong_T${result.month}_${result.year}.png")
            FileOutputStream(imgFile).use { out ->
                cropped.compress(Bitmap.CompressFormat.PNG, 100, out)
            }

            val uri = FileProvider.getUriForFile(ctx, getProviderAuthority(ctx), imgFile)
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "image/png"
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            ctx.startActivity(Intent.createChooser(intent, "Chia sẻ phiếu lương").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: Exception) {
            Toast.makeText(ctx, "Lỗi xuất ảnh phiếu lương: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }
}
