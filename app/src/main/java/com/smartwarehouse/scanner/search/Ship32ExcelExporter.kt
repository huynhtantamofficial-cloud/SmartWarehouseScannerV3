package com.smartwarehouse.scanner.search

import android.content.*
import android.net.Uri
import android.os.*
import android.provider.MediaStore
import androidx.core.content.FileProvider
import java.io.*
import java.util.zip.*

object Ship32ExcelExporter {
    private const val MIME_XLSX = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"

    fun exportAndShare(ctx: Context, pallets: List<Ship32Pallet>, labelPrefix: String): Result<String> = runCatching {
        if (pallets.isEmpty()) error("Không có dữ liệu để xuất")
        val safe = labelPrefix.replace(Regex("[^A-Za-z0-9_-]"), "_")
        val stamp = ship32Fmt(System.currentTimeMillis(), "yyyyMMdd_HHmm")
        val name = "GuiLieu32_${safe}_${stamp}.xlsx"
        val uri = saveXlsx(ctx, name, buildXlsxBytes(pallets.sortedBy { it.createdAtMs }))
        val send = Intent(Intent.ACTION_SEND).apply {
            type = MIME_XLSX; putExtra(Intent.EXTRA_STREAM, uri); putExtra(Intent.EXTRA_SUBJECT, name)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        ctx.startActivity(Intent.createChooser(send, "Gửi file Excel").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        name
    }

    private fun saveXlsx(ctx: Context, name: String, bytes: ByteArray): Uri {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val cv = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, name); put(MediaStore.Downloads.MIME_TYPE, MIME_XLSX)
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/SmartWarehouse32")
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val r = ctx.contentResolver
            val u = r.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv) ?: error("Không tạo được file Excel")
            r.openOutputStream(u)?.use { it.write(bytes) } ?: error("Không ghi được file")
            cv.clear(); cv.put(MediaStore.Downloads.IS_PENDING, 0); r.update(u, cv, null, null)
            return u
        }
        val f = File(File(ctx.cacheDir, "cam_tmp").apply { mkdirs() }, name)
        f.writeBytes(bytes)
        return FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", f)
    }

    private fun buildXlsxBytes(pallets: List<Ship32Pallet>): ByteArray {
        val widths = intArrayOf(6, 12, 7, 7, 7, 11, 12, 26, 18, 12, 14, 32)
        val headers = listOf("STT", "Ngày", "Giờ", "Tháng", "Năm", "Pallet", "Trạng thái", "Mã hàng / Nội dung", "Phân loại", "Số thùng", "Số lượng", "Ghi chú")
        val sb = StringBuilder()
        sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?><worksheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\"><cols>")
        widths.forEachIndexed { i, w -> sb.append("<col min=\"${i + 1}\" max=\"${i + 1}\" width=\"$w\" customWidth=\"1\"/>") }
        sb.append("</cols><sheetData>")
        fun rowXml(rNum: Int, vals: List<String>, rowStyle: Int, qtyStyle: Int = rowStyle) {
            sb.append("<row r=\"$rNum\" ht=\"22\" customHeight=\"1\">")
            vals.forEachIndexed { c, v ->
                val ref = "${('A'.code + c).toChar()}$rNum"
                val st = if (c == 10) qtyStyle else rowStyle
                val cleanNum = v.trim().replace(",", "")
                if (c == 10 && cleanNum.isNotEmpty() && cleanNum.matches(Regex("^\\d+([.]\\d+)?$"))) {
                    sb.append("<c r=\"$ref\" s=\"$st\"><v>$cleanNum</v></c>")
                } else {
                    sb.append("<c r=\"$ref\" t=\"inlineStr\" s=\"$st\"><is><t>${esc(v)}</t></is></c>")
                }
            }
            sb.append("</row>")
        }
        rowXml(1, headers, 1, 1)
        var r = 2; var stt = 1
        pallets.forEach { p ->
            val pName = "Pallet #${p.palletNumber}"
            val exportableItems = p.items.filterNot { it.isPhotoOnlySkipped() }
            if (exportableItems.isEmpty()) {
                val emptyNote = if (p.items.isNotEmpty()) "Chỉ gửi ảnh (bỏ qua nhập mã)" else "Chưa ghi mã"
                rowXml(r++, listOf("${stt++}", p.dateLabel, p.timeLabel(), p.monthStr(), p.yearStr(), pName, p.status.label, "", "", "", "", emptyNote), 0, 2)
            } else {
                exportableItems.forEach { it ->
                    val baseStyle = when (it.packType) {
                        PackType.BOM_SHEET -> 3
                        PackType.STATIONERY -> 4
                        PackType.MISC_HANDWRITTEN -> 5
                        else -> 0
                    }
                    val qtyStyle = when (it.packType) {
                        PackType.BOM_SHEET -> 6
                        PackType.STATIONERY -> 7
                        PackType.MISC_HANDWRITTEN -> 8
                        else -> 2
                    }
                    val titleVal = it.code.ifBlank {
                        when (it.packType) {
                            PackType.BOM_SHEET -> "Tờ BOM"
                            PackType.STATIONERY -> "Văn kiện - Văn phòng phẩm"
                            PackType.MISC_HANDWRITTEN -> "Hàng tạp / Viết tay"
                            else -> "(Chỉ có ảnh)"
                        }
                    }
                    rowXml(
                        r++,
                        listOf(
                            "${stt++}",
                            p.dateLabel,
                            p.timeLabel(),
                            p.monthStr(),
                            p.yearStr(),
                            pName,
                            p.status.label,
                            titleVal,
                            it.packType.label,
                            it.boxNo.trim(),
                            it.qty.trim(),
                            it.note.trim()
                        ),
                        baseStyle,
                        qtyStyle
                    )
                }
            }
        }
        sb.append("</sheetData></worksheet>")
        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { z ->
            fun put(n: String, s: String) { z.putNextEntry(ZipEntry(n)); z.write(s.toByteArray(Charsets.UTF_8)); z.closeEntry() }
            put("[Content_Types].xml", CT); put("_rels/.rels", RELS); put("xl/workbook.xml", WB)
            put("xl/_rels/workbook.xml.rels", WB_RELS); put("xl/styles.xml", STYLES); put("xl/worksheets/sheet1.xml", sb.toString())
        }
        return baos.toByteArray()
    }

    private fun esc(s: String): String = buildString(s.length) {
        for (ch in s) when (ch) {
            '&' -> append("&amp;"); '<' -> append("&lt;"); '>' -> append("&gt;")
            '"' -> append("&quot;"); '\'' -> append("&apos;")
            else -> if (ch >= ' ' || ch == '\t' || ch == '\n' || ch == '\r') append(ch)
        }
    }

    private const val CT = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?><Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\"><Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/><Default Extension=\"xml\" ContentType=\"application/xml\"/><Override PartName=\"/xl/workbook.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml\"/><Override PartName=\"/xl/worksheets/sheet1.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml\"/><Override PartName=\"/xl/styles.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml\"/></Types>"
    private const val RELS = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?><Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\"><Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument\" Target=\"xl/workbook.xml\"/></Relationships>"
    private const val WB = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?><workbook xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\" xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\"><sheets><sheet name=\"GuiLieu32\" sheetId=\"1\" r:id=\"rId1\"/></sheets></workbook>"
    private const val WB_RELS = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?><Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\"><Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet\" Target=\"worksheets/sheet1.xml\"/><Relationship Id=\"rId2\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles\" Target=\"styles.xml\"/></Relationships>"
    private const val STYLES = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<styleSheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
  <fonts count="2">
    <font><sz val="11"/><name val="Calibri"/></font>
    <font><b/><sz val="11"/><color rgb="FFFFFFFF"/><name val="Calibri"/></font>
  </fonts>
  <fills count="6">
    <fill><patternFill patternType="none"/></fill>
    <fill><patternFill patternType="gray125"/></fill>
    <fill><patternFill patternType="solid"><fgColor rgb="FF1B5E20"/><bgColor indexed="64"/></patternFill></fill>
    <fill><patternFill patternType="solid"><fgColor rgb="FFE3F2FD"/><bgColor indexed="64"/></patternFill></fill>
    <fill><patternFill patternType="solid"><fgColor rgb="FFFFF8E1"/><bgColor indexed="64"/></patternFill></fill>
    <fill><patternFill patternType="solid"><fgColor rgb="FFF3E5F5"/><bgColor indexed="64"/></patternFill></fill>
  </fills>
  <borders count="2">
    <border><left/><right/><top/><bottom/><diagonal/></border>
    <border>
      <left style="thin"><color rgb="FFBDBDBD"/></left>
      <right style="thin"><color rgb="FFBDBDBD"/></right>
      <top style="thin"><color rgb="FFBDBDBD"/></top>
      <bottom style="thin"><color rgb="FFBDBDBD"/></bottom>
      <diagonal/>
    </border>
  </borders>
  <cellStyleXfs count="1"><xf numFmtId="0" fontId="0" fillId="0" borderId="0"/></cellStyleXfs>
  <cellXfs count="9">
    <xf numFmtId="0" fontId="0" fillId="0" borderId="1" xfId="0" applyBorder="1" applyAlignment="1"><alignment vertical="center"/></xf>
    <xf numFmtId="0" fontId="1" fillId="2" borderId="1" xfId="0" applyFont="1" applyFill="1" applyBorder="1" applyAlignment="1"><alignment horizontal="center" vertical="center"/></xf>
    <xf numFmtId="0" fontId="0" fillId="0" borderId="1" xfId="0" applyBorder="1" applyAlignment="1"><alignment horizontal="center" vertical="center"/></xf>
    <xf numFmtId="0" fontId="0" fillId="3" borderId="1" xfId="0" applyFill="1" applyBorder="1" applyAlignment="1"><alignment vertical="center"/></xf>
    <xf numFmtId="0" fontId="0" fillId="4" borderId="1" xfId="0" applyFill="1" applyBorder="1" applyAlignment="1"><alignment vertical="center"/></xf>
    <xf numFmtId="0" fontId="0" fillId="5" borderId="1" xfId="0" applyFill="1" applyBorder="1" applyAlignment="1"><alignment vertical="center"/></xf>
    <xf numFmtId="0" fontId="0" fillId="3" borderId="1" xfId="0" applyFill="1" applyBorder="1" applyAlignment="1"><alignment horizontal="center" vertical="center"/></xf>
    <xf numFmtId="0" fontId="0" fillId="4" borderId="1" xfId="0" applyFill="1" applyBorder="1" applyAlignment="1"><alignment horizontal="center" vertical="center"/></xf>
    <xf numFmtId="0" fontId="0" fillId="5" borderId="1" xfId="0" applyFill="1" applyBorder="1" applyAlignment="1"><alignment horizontal="center" vertical="center"/></xf>
  </cellXfs>
</styleSheet>"""
}
