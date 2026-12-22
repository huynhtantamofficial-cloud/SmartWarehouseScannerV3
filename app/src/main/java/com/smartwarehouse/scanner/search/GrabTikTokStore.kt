package com.smartwarehouse.scanner.search

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID
import kotlin.math.abs

object GrabTikTokStore {
    const val PUBLIC_EXCEL_FOLDER = "SmartWarehouseGrabTikTok"
    const val PUBLIC_PICTURES_FOLDER = "GrabTikTok"

    private val lock = Any()
    private val _version = MutableStateFlow(0)
    val version: StateFlow<Int> = _version.asStateFlow()

    private fun dbFile(ctx: Context) = File(ctx.filesDir, "grab_tiktok_db.json")

    fun dayPhotoDir(ctx: Context, dayKey: String): File =
        File(File(ctx.filesDir, "grab_tiktok_photos"), dayKey).apply {
            if (!exists()) mkdirs()
            File(this, ".nomedia").apply { if (!exists()) createNewFile() }
        }

    fun loadAll(ctx: Context): List<GrabTripRecord> = synchronized(lock) {
        runCatching {
            val f = dbFile(ctx)
            if (!f.exists()) return emptyList()
            val arr = JSONArray(f.readText())
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                val ts = o.optLong("timestampMs", System.currentTimeMillis())
                val dk = o.optString("dayKey", "").ifBlank { WeeklyExpenseXlsxExporter.formatDayKeyFromMs(ts) }
                val pArr = o.optJSONArray("photoPaths") ?: JSONArray()
                val photos = (0 until pArr.length()).mapNotNull { j -> pArr.optString(j).ifBlank { null } }
                GrabTripRecord(
                    id = o.optString("id").ifBlank { UUID.randomUUID().toString() },
                    timestampMs = ts,
                    dayKey = dk,
                    dateLabel = o.optString("dateLabel", "").ifBlank { ship32Fmt(ts, "dd/MM/yyyy") },
                    timeLabel = o.optString("timeLabel", "").ifBlank { ship32Fmt(ts, "HH:mm") },
                    isIncome = o.optBoolean("isIncome", true),
                    amountVnd = o.optLong("amountVnd", 0L).coerceAtLeast(0L),
                    caption = o.optString("caption", ""),
                    location = o.optString("location", ""),
                    photoPaths = photos
                )
            }.sortedByDescending { it.timestampMs }
        }.getOrDefault(emptyList())
    }

    fun saveAll(ctx: Context, list: List<GrabTripRecord>) {
        synchronized(lock) {
            val arr = JSONArray()
            list.forEach { r ->
                arr.put(
                    JSONObject()
                        .put("id", r.id)
                        .put("timestampMs", r.timestampMs)
                        .put("dayKey", r.dayKey.ifBlank { WeeklyExpenseXlsxExporter.formatDayKeyFromMs(r.timestampMs) })
                        .put("dateLabel", r.dateLabel)
                        .put("timeLabel", r.timeLabel)
                        .put("isIncome", r.isIncome)
                        .put("amountVnd", r.amountVnd)
                        .put("caption", r.caption)
                        .put("location", r.location)
                        .put("photoPaths", JSONArray(r.photoPaths))
                )
            }
            dbFile(ctx).writeText(arr.toString())
        }
        _version.value = _version.value + 1
    }

    fun dayTotals(ctx: Context, dayKey: String): Triple<Long, Long, Int> {
        val list = loadAll(ctx).filter { it.dayKey == dayKey }
        val inc = list.sumOf { it.incomeVnd() }
        val exp = list.sumOf { it.expenseVnd() }
        val orders = list.count { it.isIncome }
        return Triple(inc, exp, orders)
    }

    fun commitNewRecord(
        ctx: Context,
        tempPhotoPaths: List<String>,
        mainLine: String,
        runningTotalLine: String,
        dateTimeLine: String,
        addressLine: String,
        xFrac: Float,
        yFrac: Float,
        sizeScale: Float,
        fontIdx: Int,
        textColorArgb: Int,
        withDarkBg: Boolean,
        stampAllPhotos: Boolean,
        selectedPhotoIndex: Int,
        isIncome: Boolean,
        amountVnd: Long,
        caption: String,
        location: String,
        autoExportExcel: Boolean = true,
        timestampMs: Long = System.currentTimeMillis()
    ): Pair<GrabTripRecord, String?> {
        val dayKey = WeeklyExpenseXlsxExporter.formatDayKeyFromMs(timestampMs)
        val destDir = dayPhotoDir(ctx, dayKey)
        val savedPaths = mutableListOf<String>()
        val hasStamp = mainLine.isNotBlank() || runningTotalLine.isNotBlank() || dateTimeLine.isNotBlank() || addressLine.isNotBlank()

        tempPhotoPaths.forEachIndexed { idx, tmpPath ->
            val src = File(tmpPath)
            if (!src.exists() || src.length() <= 0L) return@forEachIndexed
            val fileName = "Grab_${dayKey}_${ship32Fmt(timestampMs, "HHmmss")}_${idx + 1}.jpg"
            val dst = File(destDir, fileName)
            src.copyTo(dst, overwrite = true)
            src.delete()

            val shouldStamp = hasStamp && (stampAllPhotos || idx == selectedPhotoIndex)
            if (shouldStamp) {
                DailyDiaryStore.stampDiaryPhoto(
                    filePath = dst.absolutePath,
                    mainLine = mainLine,
                    runningTotalLine = runningTotalLine,
                    dateTimeLine = dateTimeLine,
                    addressLine = addressLine,
                    xFrac = xFrac,
                    yFrac = yFrac,
                    sizeScale = sizeScale,
                    fontIdx = fontIdx,
                    textColorArgb = textColorArgb,
                    withDarkBg = withDarkBg
                )
            }
            exportPhotoToGalleryAlbum(ctx, dst, dayKey, fileName)
            savedPaths += dst.absolutePath
        }

        val rec = GrabTripRecord(
            timestampMs = timestampMs,
            dayKey = dayKey,
            dateLabel = ship32Fmt(timestampMs, "dd/MM/yyyy"),
            timeLabel = ship32Fmt(timestampMs, "HH:mm"),
            isIncome = isIncome,
            amountVnd = abs(amountVnd),
            caption = caption.trim(),
            location = location.trim(),
            photoPaths = savedPaths
        )
        saveAll(ctx, listOf(rec) + loadAll(ctx))

        val excelPath = if (autoExportExcel) {
            exportWeeklyExcel(ctx, timestampMs).getOrNull()?.first
        } else null
        return rec to excelPath
    }

    fun updateRecord(ctx: Context, updated: GrabTripRecord) {
        val next = loadAll(ctx).map { if (it.id == updated.id) updated else it }
        saveAll(ctx, next)
        runCatching { exportWeeklyExcel(ctx, updated.timestampMs) }
    }

    fun deleteRecord(ctx: Context, id: String) {
        val all = loadAll(ctx)
        val target = all.firstOrNull { it.id == id }
        target?.photoPaths?.forEach { p -> runCatching { File(p).delete() } }
        saveAll(ctx, all.filterNot { it.id == id })
        if (target != null) {
            runCatching { exportWeeklyExcel(ctx, target.timestampMs) }
        }
    }

    /**
     * Xuất ảnh vào Pictures/GrabTikTok/<ngay>/ để TikTok & CapCut thấy ngay nguyên 1 album theo ngày!
     */
    private fun exportPhotoToGalleryAlbum(ctx: Context, file: File, dayKey: String, fileName: String) {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val cv = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
                    put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                    put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/$PUBLIC_PICTURES_FOLDER/$dayKey")
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
                val r = ctx.contentResolver
                val uri = r.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cv) ?: return
                r.openOutputStream(uri)?.use { out -> file.inputStream().use { it.copyTo(out) } }
                cv.clear()
                cv.put(MediaStore.Images.Media.IS_PENDING, 0)
                r.update(uri, cv, null, null)
            } else {
                @Suppress("DEPRECATION")
                val pubDir = File(
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES),
                    "$PUBLIC_PICTURES_FOLDER/$dayKey"
                ).apply { mkdirs() }
                file.copyTo(File(pubDir, fileName), overwrite = true)
            }
        }
    }

    /**
     * Tự xuất & ghi đè sạch 1 file Excel tuần duy nhất (không tạo file trùng lặp Grab_TuanX (1).xlsx).
     */
    fun exportWeeklyExcel(ctx: Context, anchorMs: Long): Result<Pair<String, File>> = runCatching {
        val days = WeeklyExpenseXlsxExporter.weekDaysFor(anchorMs)
        val weekNum = days.first().weekNumber
        val isoYear = days.first().isoYear
        val dayKeys = days.map { it.dayKey }.toSet()
        val weekRecords = loadAll(ctx).filter { it.dayKey in dayKeys }

        val bytes = GrabTikTokXlsxExporter.buildWeeklyWorkbookBytes(anchorMs, weekRecords)
        val fileName = "Grab_Tuan${weekNum}_${isoYear}.xlsx"

        val cacheDir = File(ctx.cacheDir, "grab_excel_exports").apply { mkdirs() }
        val cacheFile = File(cacheDir, fileName)
        cacheFile.writeBytes(bytes)

        val publicPath = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val relPath = "${Environment.DIRECTORY_DOWNLOADS}/$PUBLIC_EXCEL_FOLDER/"
            val r = ctx.contentResolver
            // Xóa bản cũ cùng tên do chính app tạo để luôn giữ 1 file mới nhất sạch sẽ
            runCatching {
                val sel = "${MediaStore.Downloads.DISPLAY_NAME}=? AND ${MediaStore.Downloads.RELATIVE_PATH}=?"
                r.query(MediaStore.Downloads.EXTERNAL_CONTENT_URI, arrayOf(MediaStore.Downloads._ID), sel, arrayOf(fileName, relPath), null)?.use { c ->
                    while (c.moveToNext()) {
                        val id = c.getLong(0)
                        val oldUri = Uri.withAppendedPath(MediaStore.Downloads.EXTERNAL_CONTENT_URI, id.toString())
                        r.delete(oldUri, null, null)
                    }
                }
            }
            val cv = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                put(MediaStore.Downloads.MIME_TYPE, "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet")
                put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/$PUBLIC_EXCEL_FOLDER")
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val uri = r.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv) ?: error("Không tạo được file Excel Grab")
            r.openOutputStream(uri)?.use { it.write(bytes) }
            cv.clear()
            cv.put(MediaStore.Downloads.IS_PENDING, 0)
            r.update(uri, cv, null, null)
            "Download/$PUBLIC_EXCEL_FOLDER/$fileName"
        } else {
            @Suppress("DEPRECATION")
            val dir = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                PUBLIC_EXCEL_FOLDER
            ).apply { mkdirs() }
            val out = File(dir, fileName)
            out.writeBytes(bytes)
            out.absolutePath
        }
        publicPath to cacheFile
    }

    fun shareExcelFile(ctx: Context, file: File) {
        val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, file.name)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        ctx.startActivity(Intent.createChooser(intent, "Mở / Gửi file Excel Grab: ${file.name}"))
    }

    fun shareDayPhotosForTikTok(ctx: Context, dayKey: String): Boolean {
        val photos = loadAll(ctx)
            .filter { it.dayKey == dayKey }
            .sortedBy { it.timestampMs }
            .flatMap { it.photoPaths }
            .map { File(it) }
            .filter { it.exists() && it.length() > 0L }
        if (photos.isEmpty()) return false
        val uris = ArrayList<Uri>(photos.map { f ->
            FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", f)
        })
        val intent = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
            type = "image/jpeg"
            putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        ctx.startActivity(Intent.createChooser(intent, "Gửi ${uris.size} ảnh ngày $dayKey làm video TikTok"))
        return true
    }

    fun bumpVersion() {
        _version.value = _version.value + 1
    }
}
