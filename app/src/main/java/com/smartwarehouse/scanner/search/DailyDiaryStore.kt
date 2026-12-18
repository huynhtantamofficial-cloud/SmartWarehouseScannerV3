package com.smartwarehouse.scanner.search

import android.Manifest
import android.annotation.SuppressLint
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.*
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.*
import kotlin.math.abs

data class DiaryEntry(
    val id: String = UUID.randomUUID().toString(),
    val dayKey: String = DailyDiaryStore.formatDayKey(System.currentTimeMillis()),
    val dateLabel: String = ship32Fmt(System.currentTimeMillis(), "dd/MM/yyyy"),
    val timeLabel: String = ship32Fmt(System.currentTimeMillis(), "HH:mm"),
    val createdAtMs: Long = System.currentTimeMillis(),
    val address: String = "",
    val issueNote: String = "",
    val expenseAmount: Long = 0L,
    val isIncome: Boolean = false,
    val photoPaths: List<String> = emptyList()
) {
    fun validPhotos(): List<String> = photoPaths.filter { File(it).exists() && File(it).length() > 0L }

    fun signedAmount(): Long {
        val mag = abs(expenseAmount)
        if (mag == 0L) return 0L
        return if (isIncome) mag else -mag
    }

    fun matchesQuery(query: String): Boolean {
        val toks = query.trim().lowercase().split(Regex("\\s+")).filter { it.isNotBlank() }
        if (toks.isEmpty()) return true
        val blob = "$dayKey $dateLabel $timeLabel $address $issueNote $expenseAmount ${if (isIncome) "thu" else "chi"}".lowercase()
        return toks.all { blob.contains(it) }
    }
}

data class DiaryDayFolder(
    val dayKey: String,
    val dateLabel: String,
    val entries: List<DiaryEntry>,
    val totalExpense: Long, // Tổng cộng dồn có dấu (+/-) trong ngày
    val totalPhotos: Int
)

object DailyDiaryStore {
    const val PUBLIC_ROOT_FOLDER = "SmartWarehouseNhatKy"
    private const val PREF_NAME = "daily_diary_prefs"
    private const val KEY_RECENT_ADDRESSES = "recent_addresses_json"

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
        val clean = raw.trim().lowercase()
            .replace(" ", "")
            .replace("đ", "")
            .replace("vnd", "")
            .removePrefix("+")
            .removePrefix("-")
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
        val mag = abs(amount)
        if (mag == 0L) return "0đ"
        val syms = DecimalFormatSymbols(Locale.US).apply { groupingSeparator = '.' }
        return DecimalFormat("#,###", syms).format(mag) + "đ"
    }

    fun formatSignedMoneyVnd(signedAmount: Long): String {
        if (signedAmount == 0L) return "0đ"
        val prefix = if (signedAmount > 0L) "+" else "-"
        return prefix + formatMoneyVnd(abs(signedAmount))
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
                    expenseAmount = abs(o.optLong("expenseAmount", 0L)),
                    isIncome = o.optBoolean("isIncome", false),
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
                        .put("expenseAmount", abs(e.expenseAmount))
                        .put("isIncome", e.isIncome)
                        .put("photoPaths", JSONArray(e.photoPaths))
                )
            }
            dbFile(ctx).writeText(arr.toString())
        }
        _version.value = _version.value + 1
    }

    fun getDayNetTotal(ctx: Context, dayKey: String): Long {
        return loadAll(ctx).filter { it.dayKey == dayKey }.sumOf { it.signedAmount() }
    }

    fun groupByDay(entries: List<DiaryEntry>): List<DiaryDayFolder> {
        return entries.groupBy { it.dayKey }.map { (dk, list) ->
            val sorted = list.sortedByDescending { it.createdAtMs }
            DiaryDayFolder(
                dayKey = dk,
                dateLabel = sorted.first().dateLabel,
                entries = sorted,
                totalExpense = sorted.sumOf { it.signedAmount() },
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

    fun cleanAddress(raw: String): String {
        var s = raw.trim()
        s = s.replace(Regex("\\s*\\(-?\\d+\\.\\d+,\\s*-?\\d+\\.\\d+\\)\\s*$"), "")
        s = s.replace(Regex("^[A-Z0-9]{4,8}\\+[A-Z0-9]{2,4},?\\s*"), "")
        s = s.replace(Regex(",?\\s*(Việt Nam|Vietnam)\\s*$", RegexOption.IGNORE_CASE), "")
        return s.trim().trimEnd(',').trim()
    }

    fun getRecentAddresses(ctx: Context): List<String> = runCatching {
        val raw = ctx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .getString(KEY_RECENT_ADDRESSES, "[]").orEmpty()
        val arr = JSONArray(raw)
        (0 until arr.length()).mapNotNull { arr.optString(it).trim().ifBlank { null } }
    }.getOrDefault(emptyList())

    fun saveRecentAddress(ctx: Context, address: String) {
        val clean = address.trim()
        if (clean.length < 3) return
        val next = (listOf(clean) + getRecentAddresses(ctx).filterNot { it.equals(clean, ignoreCase = true) }).take(10)
        val arr = JSONArray()
        next.forEach { arr.put(it) }
        ctx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_RECENT_ADDRESSES, arr.toString())
            .apply()
    }

    @SuppressLint("MissingPermission")
    fun fetchNearbyAddresses(ctx: Context): List<String> {
        val results = LinkedHashSet<String>()
        val hasFine = ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val hasCoarse = ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (hasFine || hasCoarse) {
            runCatching {
                val lm = ctx.getSystemService(Context.LOCATION_SERVICE) as LocationManager
                val providers = listOf(
                    LocationManager.GPS_PROVIDER,
                    LocationManager.NETWORK_PROVIDER,
                    LocationManager.PASSIVE_PROVIDER
                )
                var bestLoc: Location? = null
                for (p in providers) {
                    val l = runCatching { lm.getLastKnownLocation(p) }.getOrNull() ?: continue
                    if (bestLoc == null || l.time > bestLoc.time) {
                        bestLoc = l
                    }
                }
                if (bestLoc != null && Geocoder.isPresent()) {
                    val geo = Geocoder(ctx, Locale("vi", "VN"))
                    @Suppress("DEPRECATION")
                    val list = runCatching { geo.getFromLocation(bestLoc.latitude, bestLoc.longitude, 8) }.getOrNull().orEmpty()
                    for (a in list) {
                        val full = cleanAddress(a.getAddressLine(0).orEmpty())
                        if (full.isNotBlank()) results += full

                        // Phiên bản rút gọn: Tên đường / Khu phố / Phường / Quận
                        val parts = listOfNotNull(
                            a.thoroughfare?.trim()?.takeIf { it.isNotBlank() },
                            a.subLocality?.trim()?.takeIf { it.isNotBlank() },
                            a.locality?.trim()?.takeIf { it.isNotBlank() },
                            a.subAdminArea?.trim()?.takeIf { it.isNotBlank() },
                            a.adminArea?.trim()?.takeIf { it.isNotBlank() }
                        ).distinct()
                        if (parts.size >= 2) {
                            val shortAddr = cleanAddress(parts.joinToString(", "))
                            if (shortAddr.isNotBlank()) results += shortAddr
                        }

                        // Phiên bản ngắn gọn 2 cấp (Phường/Xã, Quận/TP)
                        val miniParts = listOfNotNull(
                            a.subLocality?.trim()?.takeIf { it.isNotBlank() } ?: a.locality?.trim()?.takeIf { it.isNotBlank() },
                            a.subAdminArea?.trim()?.takeIf { it.isNotBlank() } ?: a.adminArea?.trim()?.takeIf { it.isNotBlank() }
                        ).distinct()
                        if (miniParts.size >= 2) {
                            val miniAddr = cleanAddress(miniParts.joinToString(", "))
                            if (miniAddr.isNotBlank()) results += miniAddr
                        }
                    }
                }
            }
        }
        if (results.isEmpty()) {
            val fallback = runCatching { PhotoStampHelper.getLocationLine(ctx) }.getOrNull().orEmpty()
            val cleaned = cleanAddress(fallback)
            if (cleaned.isNotBlank()) results += cleaned
        }
        return results.toList()
    }

    fun buildMainLine(issueNote: String, signedAmount: Long): String {
        val cleanNote = issueNote.trim()
        val moneyStr = if (signedAmount != 0L) formatSignedMoneyVnd(signedAmount) else ""
        return when {
            cleanNote.isNotEmpty() && moneyStr.isNotEmpty() -> "$cleanNote  •  $moneyStr"
            cleanNote.isNotEmpty() -> cleanNote
            moneyStr.isNotEmpty() -> moneyStr
            else -> ""
        }
    }

    fun buildRunningTotalLine(showRunningTotal: Boolean, signedAmount: Long, runningNet: Long): String {
        if (!showRunningTotal || signedAmount == 0L) return ""
        return "Tổng ngày: ${formatSignedMoneyVnd(runningNet)}"
    }

    private fun resolveTypeface(fontIdx: Int, isBold: Boolean): Typeface {
        return when (fontIdx) {
            1 -> Typeface.create(Typeface.SERIF, if (isBold) Typeface.BOLD else Typeface.NORMAL)
            2 -> Typeface.create(Typeface.MONOSPACE, if (isBold) Typeface.BOLD else Typeface.NORMAL)
            3 -> Typeface.create(Typeface.SERIF, if (isBold) Typeface.BOLD_ITALIC else Typeface.ITALIC)
            else -> Typeface.create(Typeface.SANS_SERIF, if (isBold) Typeface.BOLD else Typeface.NORMAL)
        }
    }

    fun stampDiaryPhoto(
        filePath: String,
        mainLine: String,
        runningTotalLine: String,
        dateTimeLine: String,
        addressLine: String,
        xFrac: Float,
        yFrac: Float,
        sizeScale: Float = 0.95f,
        fontIdx: Int = 0,
        textColorArgb: Int = Color.WHITE,
        withDarkBg: Boolean = false
    ): Boolean = runCatching {
        if (mainLine.isBlank() && runningTotalLine.isBlank() && dateTimeLine.isBlank() && addressLine.isBlank()) return false
        val file = File(filePath)
        if (!file.exists()) return false
        val bmp = BitmapFactory.decodeFile(filePath, BitmapFactory.Options().apply { inMutable = true }) ?: return false
        try {
            val w = bmp.width.toFloat()
            val h = bmp.height.toFloat()
            val baseSize = (w * 0.032f * sizeScale).coerceIn(22f, 110f)
            val mainSize = baseSize * 1.18f
            val totalSize = baseSize * 0.92f
            val subSize = baseSize * 0.80f
            val pad = baseSize * 0.45f
            val maxTextW = w * 0.88f

            val shadowColor = if (textColorArgb == Color.BLACK) Color.argb(180, 255, 255, 255) else Color.argb(220, 0, 0, 0)
            val mainPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = textColorArgb
                textSize = mainSize
                typeface = resolveTypeface(fontIdx, isBold = true)
                setShadowLayer(6f, 2.5f, 2.5f, shadowColor)
            }
            val totalPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = textColorArgb
                textSize = totalSize
                typeface = resolveTypeface(fontIdx, isBold = true)
                setShadowLayer(5.5f, 2f, 2f, shadowColor)
            }
            val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = if (textColorArgb == Color.BLACK) Color.argb(230, 30, 30, 30) else Color.argb(235, 245, 245, 245)
                textSize = subSize
                typeface = resolveTypeface(fontIdx, isBold = false)
                setShadowLayer(5f, 2f, 2f, shadowColor)
            }

            fun wrapText(raw: String, paint: Paint, maxLines: Int): List<String> {
                val res = mutableListOf<String>()
                var rest = raw.trim()
                while (rest.isNotEmpty() && res.size < maxLines) {
                    val count = paint.breakText(rest, true, maxTextW, null).coerceAtLeast(1)
                    if (count >= rest.length) {
                        res += rest
                        break
                    }
                    val cut = rest.lastIndexOf(' ', count).takeIf { it > count / 2 } ?: count
                    res += rest.substring(0, cut).trim()
                    rest = rest.substring(cut).trim()
                }
                return res
            }

            // Triple(text, paint, textSize)
            val styledLines = mutableListOf<Triple<String, Paint, Float>>()
            if (mainLine.isNotBlank()) wrapText(mainLine, mainPaint, 2).forEach { styledLines += Triple(it, mainPaint, mainSize) }
            if (runningTotalLine.isNotBlank()) wrapText(runningTotalLine, totalPaint, 1).forEach { styledLines += Triple(it, totalPaint, totalSize) }
            if (dateTimeLine.isNotBlank()) wrapText(dateTimeLine, subPaint, 1).forEach { styledLines += Triple(it, subPaint, subSize) }
            if (addressLine.isNotBlank()) wrapText(addressLine, subPaint, 2).forEach { styledLines += Triple(it, subPaint, subSize) }
            if (styledLines.isEmpty()) return false

            val widest = styledLines.maxOf { (txt, p, _) -> p.measureText(txt) }
            val totalTextH = styledLines.sumOf { (_, _, sz) -> (sz * 1.28f).toDouble() }.toFloat()
            val boxW = (widest + pad * 2f).coerceAtMost(w * 0.94f)
            val boxH = (totalTextH + pad * 1.4f).coerceAtMost(h * 0.65f)

            val bx = (xFrac * w).coerceIn(w * 0.02f, (w - boxW - w * 0.02f).coerceAtLeast(0f))
            val by = (yFrac * h).coerceIn(h * 0.02f, (h - boxH - h * 0.02f).coerceAtLeast(0f))

            val canvas = Canvas(bmp)
            if (withDarkBg) {
                val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = if (textColorArgb == Color.BLACK) Color.argb(170, 255, 255, 255) else Color.argb(145, 0, 0, 0)
                }
                canvas.drawRoundRect(RectF(bx, by, bx + boxW, by + boxH), pad * 0.55f, pad * 0.55f, bgPaint)
            }

            var y = by + pad * 0.7f
            for ((txt, p, sz) in styledLines) {
                y += sz
                canvas.drawText(txt, bx + pad, y, p)
                y += sz * 0.28f
            }

            val tmp = File(file.parentFile, "${file.name}.stamp.tmp")
            FileOutputStream(tmp).use { bmp.compress(Bitmap.CompressFormat.JPEG, 93, it) }
            if (file.exists()) file.delete()
            tmp.renameTo(file)
            true
        } finally {
            bmp.recycle()
        }
    }.getOrDefault(false)

    fun commitNewEntry(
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
        address: String,
        issueNote: String,
        expenseAmount: Long,
        isIncome: Boolean,
        createdAtMs: Long = System.currentTimeMillis()
    ): DiaryEntry {
        val dayKey = formatDayKey(createdAtMs)
        val destDir = dayPhotoDir(ctx, dayKey)
        val savedPaths = mutableListOf<String>()
        val hasStamp = mainLine.isNotBlank() || runningTotalLine.isNotBlank() || dateTimeLine.isNotBlank() || addressLine.isNotBlank()

        tempPhotoPaths.forEachIndexed { idx, tmpPath ->
            val src = File(tmpPath)
            if (!src.exists() || src.length() <= 0L) return@forEachIndexed
            val fileName = "NK_${dayKey}_${ship32Fmt(createdAtMs, "HHmmss")}_${idx + 1}.jpg"
            val dst = File(destDir, fileName)
            src.copyTo(dst, overwrite = true)
            src.delete()

            val shouldStamp = hasStamp && (stampAllPhotos || idx == selectedPhotoIndex)
            if (shouldStamp) {
                stampDiaryPhoto(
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
            exportCopyToPublicFolder(ctx, dst, dayKey, fileName)
            savedPaths += dst.absolutePath
        }

        val cleanAddr = address.trim()
        if (cleanAddr.isNotBlank()) saveRecentAddress(ctx, cleanAddr)

        val entry = DiaryEntry(
            dayKey = dayKey,
            dateLabel = ship32Fmt(createdAtMs, "dd/MM/yyyy"),
            timeLabel = ship32Fmt(createdAtMs, "HH:mm"),
            createdAtMs = createdAtMs,
            address = cleanAddr,
            issueNote = issueNote.trim(),
            expenseAmount = abs(expenseAmount),
            isIncome = isIncome,
            photoPaths = savedPaths
        )
        saveAll(ctx, listOf(entry) + loadAll(ctx))
        if (abs(expenseAmount) > 0L && !isIncome) {
            runCatching {
                val totalToday = DailyDisciplineStore.todayExpenseTotalVnd(ctx, dayKey)
                MinhProgressStore.onExpenseRecorded(ctx, dayKey, issueNote, abs(expenseAmount), isIncome = false, totalTodaySpentVnd = totalToday)
            }
        }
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

    fun updateEntryText(ctx: Context, id: String, address: String, issueNote: String, expenseAmount: Long, isIncome: Boolean) {
        val cleanAddr = address.trim()
        if (cleanAddr.isNotBlank()) saveRecentAddress(ctx, cleanAddr)
        val next = loadAll(ctx).map {
            if (it.id == id) it.copy(
                address = cleanAddr,
                issueNote = issueNote.trim(),
                expenseAmount = abs(expenseAmount),
                isIncome = isIncome
            ) else it
        }
        saveAll(ctx, next)
    }

    fun deleteEntry(ctx: Context, id: String) {
        val all = loadAll(ctx)
        all.firstOrNull { it.id == id }?.photoPaths?.forEach { p -> runCatching { File(p).delete() } }
        saveAll(ctx, all.filterNot { it.id == id })
    }

    fun bumpVersion() {
        _version.value = _version.value + 1
    }
}
