package com.smartwarehouse.scanner.search

import android.content.ContentValues
import android.content.Context
import android.graphics.*
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.text.SimpleDateFormat
import java.util.*

data class DiaryEntry(
    val id: String = UUID.randomUUID().toString(),
    val dayKey: String = DailyDiaryStore.formatDayKey(System.currentTimeMillis()),
    val dateLabel: String = ship32Fmt(System.currentTimeMillis(), "dd/MM/yyyy"),
    val timeLabel: String = ship32Fmt(System.currentTimeMillis(), "HH:mm"),
    val createdAtMs: Long = System.currentTimeMillis(),
    val address: String = "",
    val issueNote: String = "",
    val expenseAmount: Long = 0L,
    val photoPaths: List<String> = emptyList()
) {
    fun validPhotos(): List<String> = photoPaths.filter { File(it).exists() && File(it).length() > 0L }

    fun matchesQuery(query: String): Boolean {
        val toks = query.trim().lowercase().split(Regex("\\s+")).filter { it.isNotBlank() }
        if (toks.isEmpty()) return true
        val blob = "$dayKey $dateLabel $timeLabel $address $issueNote $expenseAmount".lowercase()
        return toks.all { blob.contains(it) }
    }
}

data class DiaryDayFolder(
    val dayKey: String,
    val dateLabel: String,
    val entries: List<DiaryEntry>,
    val totalExpense: Long,
    val totalPhotos: Int
)

object DailyDiaryStore {
    const val PUBLIC_ROOT_FOLDER = "SmartWarehouseNhatKy"
    private val dbLock = Any()
    private val _version = MutableStateFlow(0)
    val version: StateFlow<Int> = _version.asStateFlow()

    private fun dbFile(ctx: Context) = File(ctx.filesDir, "daily_diary_db.json")

    fun dayPhotoDir(ctx: Context, dayKey: String): File =
        File(File(ctx.filesDir, "daily_diary_photos"), dayKey).apply {
            if (!exists()) mkdirs()
            File(this, ".nomedia").apply { if (!exists()) createNewFile() }
        }

    fun tempDir(ctx: Context): File = File(ctx.cacheDir, "diary_tmp").apply {
        if (!exists()) mkdirs()
    }

    fun formatDayKey(ms: Long): String {
        val cal = Calendar.getInstance().apply { timeInMillis = ms }
        val d = cal.get(Calendar.DAY_OF_MONTH)
        val m = cal.get(Calendar.MONTH) + 1
        val y = cal.get(Calendar.YEAR)
        return "${d}thg${m}nam${y}"
    }

    fun parseMoneyVnd(raw: String): Long {
        val clean = raw.trim().lowercase().replace(" ", "").replace("đ", "").replace("vnd", "")
        if (clean.isEmpty()) return 0L
        val trMatch = Regex("^(\\d+(?:[.,]\\d+)?)tr(?:ieu)?$").find(clean)
        if (trMatch != null) {
            val v = trMatch.groupValues[1].replace(",", ".").toDoubleOrNull() ?: return 0L
            return (v * 1_000_000.0).toLong()
        }
        val kMatch = Regex("^(\\d+(?:[.,]\\d+)?)k$").find(clean)
        if (kMatch != null) {
            val v = kMatch.groupValues[1].replace(",", ".").toDoubleOrNull() ?: return 0L
            return (v * 1_000.0).toLong()
        }
        val digits = clean.replace(".", "").replace(",", "")
        return digits.toLongOrNull() ?: 0L
    }

    fun formatMoneyVnd(amount: Long): String {
        if (amount <= 0L) return "0đ"
        val syms = DecimalFormatSymbols(Locale.US).apply { groupingSeparator = '.' }
        return DecimalFormat("#,###", syms).format(amount) + "đ"
    }

    fun loadAll(ctx: Context): List<DiaryEntry> = synchronized(dbLock) {
        runCatching {
            val f = dbFile(ctx)
            if (!f.exists()) return emptyList()
            val arr = JSONArray(f.readText())
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                val pArr = o.optJSONArray("photoPaths") ?: JSONArray()
                val pList = (0 until pArr.length()).mapNotNull { j -> pArr.optString(j).ifBlank { null } }
                val ts = o.optLong("createdAtMs", System.currentTimeMillis())
                DiaryEntry(
                    id = o.optString("id").ifBlank { UUID.randomUUID().toString() },
                    dayKey = o.optString("dayKey").ifBlank { formatDayKey(ts) },
                    dateLabel = o.optString("dateLabel").ifBlank { ship32Fmt(ts, "dd/MM/yyyy") },
                    timeLabel = o.optString("timeLabel").ifBlank { ship32Fmt(ts, "HH:mm") },
                    createdAtMs = ts,
                    address = o.optString("address", ""),
                    issueNote = o.optString("issueNote", ""),
                    expenseAmount = o.optLong("expenseAmount", 0L),
                    photoPaths = pList
                )
            }.sortedByDescending { it.createdAtMs }
        }.getOrDefault(emptyList())
    }

    fun saveAll(ctx: Context, list: List<DiaryEntry>) {
        synchronized(dbLock) {
            val arr = JSONArray()
            list.forEach { e ->
                arr.put(
                    JSONObject()
                        .put("id", e.id)
                        .put("dayKey", e.dayKey)
                        .put("dateLabel", e.dateLabel)
                        .put("timeLabel", e.timeLabel)
                        .put("createdAtMs", e.createdAtMs)
                        .put("address", e.address)
                        .put("issueNote", e.issueNote)
                        .put("expenseAmount", e.expenseAmount)
                        .put("photoPaths", JSONArray(e.photoPaths))
                )
            }
            dbFile(ctx).writeText(arr.toString())
        }
        _version.value = _version.value + 1
    }

    fun groupByDay(entries: List<DiaryEntry>): List<DiaryDayFolder> {
        return entries.groupBy { it.dayKey }.map { (dk, list) ->
            val sorted = list.sortedByDescending { it.createdAtMs }
            DiaryDayFolder(
                dayKey = dk,
                dateLabel = sorted.first().dateLabel,
                entries = sorted,
                totalExpense = sorted.sumOf { it.expenseAmount },
                totalPhotos = sorted.sumOf { it.validPhotos().size }
            )
        }.sortedByDescending { it.entries.maxOfOrNull { e -> e.createdAtMs } ?: 0L }
    }

    fun importTempUri(ctx: Context, uri: Uri): Result<String> = runCatching {
        val raw = Ship32Store.saveOriginalUri(ctx, uri).getOrThrow()
        val src = File(raw)
        val dst = File(tempDir(ctx), "dtmp_${System.currentTimeMillis()}_${(100..999).random()}.jpg")
        src.copyTo(dst, overwrite = true)
        src.delete()
        PhotoStampHelper.ensurePortrait(dst.absolutePath)
        dst.absolutePath
    }

    fun moveCameraToTemp(ctx: Context, camPath: String): String {
        val src = File(camPath)
        if (!src.exists()) return camPath
        val dst = File(tempDir(ctx), "dtmp_${System.currentTimeMillis()}_${(100..999).random()}.jpg")
        src.copyTo(dst, overwrite = true)
        src.delete()
        PhotoStampHelper.ensurePortrait(dst.absolutePath)
        return dst.absolutePath
    }

    fun buildStampLines(
        includeDateTime: Boolean,
        dateTimeText: String,
        includeAddress: Boolean,
        addressText: String,
        issueNote: String,
        expenseAmount: Long
    ): List<String> {
        val out = mutableListOf<String>()
        if (includeDateTime && dateTimeText.isNotBlank()) out += "🕒 ${dateTimeText.trim()}"
        if (includeAddress && addressText.isNotBlank()) out += "📍 ${addressText.trim()}"
        val cleanNote = issueNote.trim()
        val expStr = if (expenseAmount > 0L) formatMoneyVnd(expenseAmount) else ""
        if (cleanNote.isNotEmpty() && expStr.isNotEmpty()) {
            out += "📝 $cleanNote • 💰 $expStr"
        } else if (cleanNote.isNotEmpty()) {
            out += "📝 $cleanNote"
        } else if (expStr.isNotEmpty()) {
            out += "💰 Chi tiêu: $expStr"
        }
        return out
    }

    fun commitNewEntry(
        ctx: Context,
        tempPhotoPaths: List<String>,
        stampLines: List<String>,
        xFrac: Float,
        yFrac: Float,
        stampAllPhotos: Boolean,
        selectedPhotoIndex: Int,
        address: String,
        issueNote: String,
        expenseAmount: Long,
        createdAtMs: Long = System.currentTimeMillis()
    ): DiaryEntry {
        val dayKey = formatDayKey(createdAtMs)
        val destDir = dayPhotoDir(ctx, dayKey)
        val savedPaths = mutableListOf<String>()

        tempPhotoPaths.forEachIndexed { idx, tmpPath ->
            val src = File(tmpPath)
            if (!src.exists() || src.length() <= 0L) return@forEachIndexed
            val fileName = "NK_${dayKey}_${ship32Fmt(createdAtMs, "HHmmss")}_${idx + 1}.jpg"
            val dst = File(destDir, fileName)
            src.copyTo(dst, overwrite = true)
            src.delete()

            val shouldStamp = stampLines.isNotEmpty() && (stampAllPhotos || idx == selectedPhotoIndex)
            if (shouldStamp) {
                PhotoStampHelper.stampPhoto(dst.absolutePath, stampLines, xFrac, yFrac)
            }
            exportCopyToPublicFolder(ctx, dst, dayKey, fileName)
            savedPaths += dst.absolutePath
        }

        val entry = DiaryEntry(
            dayKey = dayKey,
            dateLabel = ship32Fmt(createdAtMs, "dd/MM/yyyy"),
            timeLabel = ship32Fmt(createdAtMs, "HH:mm"),
            createdAtMs = createdAtMs,
            address = address.trim(),
            issueNote = issueNote.trim(),
            expenseAmount = expenseAmount,
            photoPaths = savedPaths
        )
        saveAll(ctx, listOf(entry) + loadAll(ctx))
        return entry
    }

    private fun exportCopyToPublicFolder(ctx: Context, file: File, dayKey: String, fileName: String) {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val cv = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                    put(MediaStore.Downloads.MIME_TYPE, "image/jpeg")
                    put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/$PUBLIC_ROOT_FOLDER/$dayKey")
                    put(MediaStore.Downloads.IS_PENDING, 1)
                }
                val r = ctx.contentResolver
                val uri = r.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv) ?: return
                r.openOutputStream(uri)?.use { out -> file.inputStream().use { it.copyTo(out) } }
                cv.clear()
                cv.put(MediaStore.Downloads.IS_PENDING, 0)
                r.update(uri, cv, null, null)
            } else {
                @Suppress("DEPRECATION")
                val pubDir = File(
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                    "$PUBLIC_ROOT_FOLDER/$dayKey"
                ).apply { mkdirs() }
                file.copyTo(File(pubDir, fileName), overwrite = true)
            }
        }
    }

    fun updateEntryText(ctx: Context, id: String, address: String, issueNote: String, expenseAmount: Long) {
        val next = loadAll(ctx).map {
            if (it.id == id) it.copy(address = address.trim(), issueNote = issueNote.trim(), expenseAmount = expenseAmount)
            else it
        }
        saveAll(ctx, next)
    }

    fun deleteEntry(ctx: Context, id: String) {
        val all = loadAll(ctx)
        all.firstOrNull { it.id == id }?.photoPaths?.forEach { p -> runCatching { File(p).delete() } }
        saveAll(ctx, all.filterNot { it.id == id })
    }
}
