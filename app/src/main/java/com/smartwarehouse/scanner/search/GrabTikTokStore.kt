package com.smartwarehouse.scanner.search

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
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
import java.io.FileOutputStream
import java.util.Calendar
import java.util.UUID
import kotlin.math.abs

data class GrabQuickPrefs(
    val xFrac: Float = 0.05f,
    val yFrac: Float = 0.70f,
    val sizeScale: Float = 1.05f,
    val fontIdx: Int = 0,
    val colorIdx: Int = 1,
    val withDarkBg: Boolean = true,
    val showRunningTotalOnPhoto: Boolean = true,
    val showDateTimeOnPhoto: Boolean = true,
    val includeLocation: Boolean = false,
    val autoExportExcel: Boolean = true,
    val singleShotCamera: Boolean = true,
    val dailyTargetVnd: Long = 300_000L,
    val summaryMotto: String = "Ghi lại từng cuốc xe • Nỗ lực mỗi ngày!"
)

data class GrabDaySummaryStats(
    val dayKey: String,
    val dateLabel: String,
    val totalIncomeVnd: Long,
    val totalExpenseVnd: Long,
    val netVnd: Long,
    val orderCount: Int,
    val expenseItems: List<GrabTripRecord>,
    val highestOrderVnd: Long,
    val firstTimeLabel: String,
    val lastTimeLabel: String,
    val photoCount: Int
)

object GrabTikTokStore {
    const val PUBLIC_EXCEL_FOLDER = "SmartWarehouseGrabTikTok"
    const val PREF_NAME = "grab_tiktok_prefs"
    private const val KEY_PREFS_JSON = "quick_prefs_v1"

    private val lock = Any()
    private val _version = MutableStateFlow(0)
    val version: StateFlow<Int> = _version.asStateFlow()

    private fun dbFile(ctx: Context) = File(ctx.filesDir, "grab_tiktok_db.json")

    /**
     * Kho ảnh ẩn riêng trong bộ nhớ ứng dụng (kèm file .nomedia ở cả thư mục cha & thư mục ngày)
     * -> Tuyệt đối KHÔNG hiện trên Thư viện tổng của điện thoại!
     */
    fun rootPhotoDir(ctx: Context): File =
        File(ctx.filesDir, "grab_tiktok_photos").apply {
            if (!exists()) mkdirs()
            runCatching { File(this, ".nomedia").apply { if (!exists()) createNewFile() } }
        }

    fun dayPhotoDir(ctx: Context, dayKey: String): File =
        File(rootPhotoDir(ctx), dayKey).apply {
            if (!exists()) mkdirs()
            runCatching { File(this, ".nomedia").apply { if (!exists()) createNewFile() } }
        }

    fun summaryPhotoFile(ctx: Context, dayKey: String): File =
        File(dayPhotoDir(ctx, dayKey), "Summary_$dayKey.jpg")

    fun loadPrefs(ctx: Context): GrabQuickPrefs = runCatching {
        val raw = ctx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).getString(KEY_PREFS_JSON, "").orEmpty()
        if (raw.isBlank()) return GrabQuickPrefs()
        val o = JSONObject(raw)
        GrabQuickPrefs(
            xFrac = o.optDouble("xFrac", 0.05).toFloat().coerceIn(0.02f, 0.75f),
            yFrac = o.optDouble("yFrac", 0.70).toFloat().coerceIn(0.02f, 0.88f),
            sizeScale = o.optDouble("sizeScale", 1.05).toFloat().coerceIn(0.7f, 1.6f),
            fontIdx = o.optInt("fontIdx", 0).coerceIn(0, 3),
            colorIdx = o.optInt("colorIdx", 1).coerceIn(0, 3),
            withDarkBg = o.optBoolean("withDarkBg", true),
            showRunningTotalOnPhoto = o.optBoolean("showRunningTotalOnPhoto", true),
            showDateTimeOnPhoto = o.optBoolean("showDateTimeOnPhoto", true),
            includeLocation = o.optBoolean("includeLocation", false),
            autoExportExcel = o.optBoolean("autoExportExcel", true),
            singleShotCamera = o.optBoolean("singleShotCamera", true),
            dailyTargetVnd = o.optLong("dailyTargetVnd", 300_000L).coerceAtLeast(0L),
            summaryMotto = o.optString("summaryMotto", "Ghi lại từng cuốc xe • Nỗ lực mỗi ngày!")
        )
    }.getOrDefault(GrabQuickPrefs())

    fun savePrefs(ctx: Context, p: GrabQuickPrefs) {
        val o = JSONObject()
            .put("xFrac", p.xFrac.toDouble())
            .put("yFrac", p.yFrac.toDouble())
            .put("sizeScale", p.sizeScale.toDouble())
            .put("fontIdx", p.fontIdx)
            .put("colorIdx", p.colorIdx)
            .put("withDarkBg", p.withDarkBg)
            .put("showRunningTotalOnPhoto", p.showRunningTotalOnPhoto)
            .put("showDateTimeOnPhoto", p.showDateTimeOnPhoto)
            .put("includeLocation", p.includeLocation)
            .put("autoExportExcel", p.autoExportExcel)
            .put("singleShotCamera", p.singleShotCamera)
            .put("dailyTargetVnd", p.dailyTargetVnd)
            .put("summaryMotto", p.summaryMotto)
        ctx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_PREFS_JSON, o.toString())
            .apply()
        _version.value = _version.value + 1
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

    fun computeDayStats(records: List<GrabTripRecord>, dayKey: String, fallbackDateLabel: String = ""): GrabDaySummaryStats {
        val sorted = records.filter { it.dayKey == dayKey }.sortedBy { it.timestampMs }
        val inc = sorted.sumOf { it.incomeVnd() }
        val exp = sorted.sumOf { it.expenseVnd() }
        val orders = sorted.filter { it.isIncome }
        val expenses = sorted.filter { !it.isIncome }
        val highest = orders.maxOfOrNull { it.amountVnd } ?: 0L
        val dateLbl = sorted.firstOrNull()?.dateLabel?.ifBlank { fallbackDateLabel } ?: fallbackDateLabel
        return GrabDaySummaryStats(
            dayKey = dayKey,
            dateLabel = dateLbl.ifBlank { dayKey },
            totalIncomeVnd = inc,
            totalExpenseVnd = exp,
            netVnd = inc - exp,
            orderCount = orders.size,
            expenseItems = expenses,
            highestOrderVnd = highest,
            firstTimeLabel = sorted.firstOrNull()?.timeLabel.orEmpty(),
            lastTimeLabel = sorted.lastOrNull()?.timeLabel.orEmpty(),
            photoCount = sorted.sumOf { it.photoPaths.size }
        )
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
            // KHÔNG xuất ra MediaStore/Pictures -> Kho ảnh ẩn hoàn toàn khỏi Thư viện tổng!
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

        // Tự động cập nhật luôn Tấm ảnh Tổng kết ngày (nằm riêng)
        runCatching { generateDailySummaryImage(ctx, dayKey) }

        val excelPath = if (autoExportExcel) {
            exportWeeklyExcel(ctx, timestampMs).getOrNull()?.first
        } else null
        return rec to excelPath
    }

    fun updateRecord(ctx: Context, updated: GrabTripRecord) {
        val next = loadAll(ctx).map { if (it.id == updated.id) updated else it }
        saveAll(ctx, next)
        runCatching { generateDailySummaryImage(ctx, updated.dayKey) }
        runCatching { exportWeeklyExcel(ctx, updated.timestampMs) }
    }

    fun deleteRecord(ctx: Context, id: String) {
        val all = loadAll(ctx)
        val target = all.firstOrNull { it.id == id }
        target?.photoPaths?.forEach { p -> runCatching { File(p).delete() } }
        saveAll(ctx, all.filterNot { it.id == id })
        if (target != null) {
            runCatching { generateDailySummaryImage(ctx, target.dayKey) }
            runCatching { exportWeeklyExcel(ctx, target.timestampMs) }
        }
    }

    /**
     * Vẽ Tấm Ảnh Tổng Kết Ngày riêng chuẩn dọc TikTok 9:16 (1080 × 1920):
     * - Thu nhập (+), Chi tiêu (-), Thực nhận (Tổng kết lớn nổi bật)
     * - Tiến độ mục tiêu ngày
     * - Liệt kê rõ từng khoản chi tiêu trong ngày (nhìn vào 1 giây là biết liền!)
     * - Lưu ẩn trong app (Summary_<dayKey>.jpg), tách biệt hoàn toàn với ảnh từng đơn.
     */
    fun generateDailySummaryImage(ctx: Context, dayKey: String, dateHint: String = ""): Result<File> = runCatching {
        val all = loadAll(ctx)
        val prefs = loadPrefs(ctx)
        val stats = computeDayStats(all, dayKey, fallbackDateLabel = dateHint)

        val w = 1080
        val h = 1920
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(bmp)

            // 1. Nền tối hiện đại pha ánh xanh Grab cực nét trên TikTok
            val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(
                    0f, 0f, 0f, h.toFloat(),
                    intArrayOf(0xFF0A1612.toInt(), 0xFF10251C.toInt(), 0xFF0B1116.toInt()),
                    floatArrayOf(0f, 0.45f, 1f),
                    Shader.TileMode.CLAMP
                )
            }
            canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), bgPaint)

            // Đường viền trang trí tinh tế
            val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 4f
                color = 0x5500B14F
            }
            canvas.drawRoundRect(RectF(36f, 36f, w - 36f, h - 36f), 42f, 42f, borderPaint)

            // 2. Nhãn tiêu đề trên cùng
            val pillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF00B14F.toInt() }
            canvas.drawRoundRect(RectF(270f, 92f, w - 270f, 162f), 35f, 35f, pillPaint)

            val pillTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                textSize = 36f
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                textAlign = Paint.Align.CENTER
            }
            canvas.drawText("TỔNG KẾT CHẠY GRAB", w / 2f, 140f, pillTextPaint)

            // Ngày tháng năm + thứ
            val dateTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = 0xFFB9F6CA.toInt()
                textSize = 44f
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                textAlign = Paint.Align.CENTER
            }
            canvas.drawText("Ngày ${stats.dateLabel}", w / 2f, 232f, dateTextPaint)

            // 3. Khung Thực Nhận (Hero Card to nhất — đập thẳng vào mắt người xem TikTok!)
            val heroCardRect = RectF(70f, 275f, w - 70f, 640f)
            val heroCardPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF152D22.toInt() }
            val heroBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 5f
                color = if (stats.netVnd >= 0L) 0xFF00E676.toInt() else 0xFFFF5252.toInt()
            }
            canvas.drawRoundRect(heroCardRect, 34f, 34f, heroCardPaint)
            canvas.drawRoundRect(heroCardRect, 34f, 34f, heroBorderPaint)

            val subLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = 0xFFCFD8DC.toInt()
                textSize = 34f
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                textAlign = Paint.Align.CENTER
            }
            canvas.drawText("THỰC NHẬN (SAU CHI TIÊU)", w / 2f, 342f, subLabelPaint)

            val bigNetPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = if (stats.netVnd >= 0L) 0xFF00E676.toInt() else 0xFFFF5252.toInt()
                textSize = 112f
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                textAlign = Paint.Align.CENTER
                setShadowLayer(12f, 0f, 4f, 0x99000000.toInt())
            }
            val netStr = MinhDecisionEngine.formatSignedVnd(stats.netVnd)
            if (bigNetPaint.measureText(netStr) > w - 190f) bigNetPaint.textSize = 86f
            canvas.drawText(netStr, w / 2f, 472f, bigNetPaint)

            val avgOrder = if (stats.orderCount > 0) stats.totalIncomeVnd / stats.orderCount else 0L
            val subStatsText = if (stats.orderCount > 0) {
                "${stats.orderCount} đơn hoàn thành  •  TB ${MinhDecisionEngine.formatVnd(avgOrder)}/đơn"
            } else {
                "Chưa có đơn thu nhập nào trong ngày"
            }
            val subStatsPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                textSize = 34f
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
                textAlign = Paint.Align.CENTER
            }
            canvas.drawText(subStatsText, w / 2f, 545f, subStatsPaint)

            // Thanh tiến độ Mục tiêu ngày bên trong Hero Card
            if (prefs.dailyTargetVnd > 0L) {
                val pct = ((stats.netVnd.coerceAtLeast(0L) * 100L) / prefs.dailyTargetVnd).toInt().coerceAtMost(999)
                val barLeft = 120f
                val barRight = w - 120f
                val barTop = 582f
                val barBot = 606f
                val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF263830.toInt() }
                val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = if (pct >= 100) 0xFFFFD54F.toInt() else 0xFF00E676.toInt()
                }
                canvas.drawRoundRect(RectF(barLeft, barTop, barRight, barBot), 12f, 12f, trackPaint)
                val fillFrac = (pct / 100f).coerceIn(0f, 1f)
                if (fillFrac > 0f) {
                    canvas.drawRoundRect(RectF(barLeft, barTop, barLeft + (barRight - barLeft) * fillFrac, barBot), 12f, 12f, fillPaint)
                }
            }

            // 4. Hai ô cạnh nhau: THU NHẬP (+) và CHI TIÊU (-)
            val boxTop = 678f
            val boxBot = 860f
            val midGap = 24f
            val leftRect = RectF(70f, boxTop, w / 2f - midGap / 2f, boxBot)
            val rightRect = RectF(w / 2f + midGap / 2f, boxTop, w - 70f, boxBot)

            val incCardPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF132A1E.toInt() }
            val incBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 3f; color = 0xFF2E7D32.toInt() }
            canvas.drawRoundRect(leftRect, 26f, 26f, incCardPaint)
            canvas.drawRoundRect(leftRect, 26f, 26f, incBorderPaint)

            val expCardPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF2A1517.toInt() }
            val expBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 3f; color = 0xFFC62828.toInt() }
            canvas.drawRoundRect(rightRect, 26f, 26f, expCardPaint)
            canvas.drawRoundRect(rightRect, 26f, 26f, expBorderPaint)

            val cardTitlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                textSize = 31f
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                textAlign = Paint.Align.CENTER
            }
            val cardValPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                textSize = 54f
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                textAlign = Paint.Align.CENTER
            }

            cardTitlePaint.color = 0xFFA5D6A7.toInt()
            canvas.drawText("THU NHẬP (+)", leftRect.centerX(), boxTop + 62f, cardTitlePaint)
            cardValPaint.color = 0xFF69F0AE.toInt()
            canvas.drawText("+${MinhDecisionEngine.formatVnd(stats.totalIncomeVnd)}", leftRect.centerX(), boxTop + 138f, cardValPaint)

            cardTitlePaint.color = 0xFFEF9A9A.toInt()
            canvas.drawText("CHI TIÊU (−)", rightRect.centerX(), boxTop + 62f, cardTitlePaint)
            cardValPaint.color = 0xFFFF8A80.toInt()
            val expDisplay = if (stats.totalExpenseVnd > 0L) "-${MinhDecisionEngine.formatVnd(stats.totalExpenseVnd)}" else "0đ"
            canvas.drawText(expDisplay, rightRect.centerX(), boxTop + 138f, cardValPaint)

            // 5. Bảng Liệt Kê Chi Tiêu Trong Ngày (Nhìn vào là biết đã xài những gì!)
            val listCardTop = 900f
            val listCardBot = 1620f
            val listCardRect = RectF(70f, listCardTop, w - 70f, listCardBot)
            val listBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF141D22.toInt() }
            val listBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 3f; color = 0xFF263842.toInt() }
            canvas.drawRoundRect(listCardRect, 28f, 28f, listBgPaint)
            canvas.drawRoundRect(listCardRect, 28f, 28f, listBorderPaint)

            val secHeadPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = 0xFFFFD54F.toInt()
                textSize = 36f
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                textAlign = Paint.Align.LEFT
            }
            canvas.drawText("📋 ĐÃ CHI TIÊU HÔM NAY (${stats.expenseItems.size} khoản)", 110f, listCardTop + 68f, secHeadPaint)

            val divPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF263842.toInt(); strokeWidth = 2f }
            canvas.drawLine(110f, listCardTop + 92f, w - 110f, listCardTop + 92f, divPaint)

            val itemNamePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                textSize = 35f
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
                textAlign = Paint.Align.LEFT
            }
            val itemAmtPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = 0xFFFF8A80.toInt()
                textSize = 36f
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                textAlign = Paint.Align.RIGHT
            }

            if (stats.expenseItems.isEmpty()) {
                val emptyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = 0xFFA5D6A7.toInt()
                    textSize = 38f
                    typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                    textAlign = Paint.Align.CENTER
                }
                canvas.drawText("Hôm nay chưa tốn khoản chi nào! 💪", w / 2f, listCardTop + 260f, emptyPaint)
            } else {
                val maxShow = 9
                val shown = stats.expenseItems.take(maxShow)
                var rowY = listCardTop + 150f
                val rowStep = 58f
                shown.forEach { item ->
                    val rawLabel = "• ${item.timeLabel}  ${item.caption.ifBlank { "Chi tiêu" }}"
                    val trimmed = if (rawLabel.length > 26) rawLabel.take(25) + "…" else rawLabel
                    canvas.drawText(trimmed, 110f, rowY, itemNamePaint)
                    canvas.drawText("-${MinhDecisionEngine.formatVnd(item.amountVnd)}", w - 110f, rowY, itemAmtPaint)
                    rowY += rowStep
                }
                if (stats.expenseItems.size > maxShow) {
                    val moreCount = stats.expenseItems.size - maxShow
                    val moreSum = stats.expenseItems.drop(maxShow).sumOf { it.amountVnd }
                    itemNamePaint.color = 0xFFB0BEC5.toInt()
                    canvas.drawText("• Và $moreCount khoản chi khác...", 110f, rowY, itemNamePaint)
                    canvas.drawText("-${MinhDecisionEngine.formatVnd(moreSum)}", w - 110f, rowY, itemAmtPaint)
                }
            }

            // 6. Dòng điểm nhấn (Mục tiêu ngày + Giờ chạy + Đơn cao nhất)
            val metaY = 1685f
            val metaPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = 0xFFCFD8DC.toInt()
                textSize = 31f
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                textAlign = Paint.Align.CENTER
            }
            val targetInfo = if (prefs.dailyTargetVnd > 0L) {
                val pct = ((stats.netVnd.coerceAtLeast(0L) * 100L) / prefs.dailyTargetVnd).toInt()
                "Mục tiêu ${MinhDecisionEngine.formatVnd(prefs.dailyTargetVnd)}: Đạt $pct%"
            } else ""
            val timeRange = if (stats.firstTimeLabel.isNotBlank() && stats.lastTimeLabel.isNotBlank()) {
                "Giờ chạy: ${stats.firstTimeLabel} – ${stats.lastTimeLabel}"
            } else ""
            val metaLine = listOf(targetInfo, timeRange).filter { it.isNotBlank() }.joinToString("  •  ")
            if (metaLine.isNotBlank()) {
                canvas.drawText(metaLine, w / 2f, metaY, metaPaint)
            }

            val gpsTrack = GrabGpsFuelStore.getDayTrack(ctx, dayKey)
            val gpsKm = gpsTrack.totalKm()
            val fuelEff = GrabGpsFuelStore.getEfficiencySummary(ctx, dayKey)
            val subLineText = when {
                gpsKm > 0.05 -> {
                    val estCost = fuelEff.totalEstimatedCostTodayVnd()
                    "🛵 GPS thực tế: ${GrabGpsFuelLogic.formatKm(gpsKm)}  •  Xăng/xe ~${MinhDecisionEngine.formatVnd(estCost)}"
                }
                stats.highestOrderVnd > 0L -> "Đơn cao nhất hôm nay: +${MinhDecisionEngine.formatVnd(stats.highestOrderVnd)}"
                else -> ""
            }
            if (subLineText.isNotBlank()) {
                val hiPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = 0xFF80CBC4.toInt()
                    textSize = 31f
                    typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                    textAlign = Paint.Align.CENTER
                }
                canvas.drawText(subLineText, w / 2f, metaY + 50f, hiPaint)
            }

            // 7. Câu chốt động lực dưới cùng
            val mottoPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = 0xFFFFD54F.toInt()
                textSize = 34f
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD_ITALIC)
                textAlign = Paint.Align.CENTER
            }
            val motto = prefs.summaryMotto.trim().ifBlank { "Ghi lại từng cuốc xe • Nỗ lực mỗi ngày!" }
            val safeMotto = if (motto.length > 48) motto.take(47) + "…" else motto
            canvas.drawText("“$safeMotto”", w / 2f, h - 100f, mottoPaint)

            val outFile = summaryPhotoFile(ctx, dayKey)
            val tmp = File(outFile.parentFile, "${outFile.name}.tmp")
            FileOutputStream(tmp).use { bmp.compress(Bitmap.CompressFormat.JPEG, 92, it) }
            if (outFile.exists()) outFile.delete()
            tmp.renameTo(outFile)
            _version.value = _version.value + 1
            outFile
        } finally {
            bmp.recycle()
        }
    }

    fun buildTikTokCaption(ctx: Context, dayKey: String): String {
        val stats = computeDayStats(loadAll(ctx), dayKey)
        val prefs = loadPrefs(ctx)
        val pct = if (prefs.dailyTargetVnd > 0L) ((stats.netVnd.coerceAtLeast(0L) * 100L) / prefs.dailyTargetVnd).toInt() else 0
        return buildString {
            appendLine("🛵 Nhật ký chạy Grab ngày ${stats.dateLabel}: ${stats.orderCount} đơn!")
            appendLine("➕ Thu nhập: +${MinhDecisionEngine.formatVnd(stats.totalIncomeVnd)}")
            appendLine("➖ Chi tiêu: -${MinhDecisionEngine.formatVnd(stats.totalExpenseVnd)}")
            appendLine("💰 Thực nhận: ${MinhDecisionEngine.formatSignedVnd(stats.netVnd)}" + if (prefs.dailyTargetVnd > 0L) " (Đạt $pct% mục tiêu ${MinhDecisionEngine.formatVnd(prefs.dailyTargetVnd)})" else "")
            val gpsKm = GrabGpsFuelStore.getDayTrack(ctx, dayKey).totalKm()
            if (gpsKm > 0.05) {
                val eff = GrabGpsFuelStore.getEfficiencySummary(ctx, dayKey)
                appendLine("🛵 Quãng đường GPS: ${GrabGpsFuelLogic.formatKm(gpsKm)} (chi phí xăng/xe ~${MinhDecisionEngine.formatVnd(eff.totalEstimatedCostTodayVnd())})")
            }
            if (stats.expenseItems.isNotEmpty()) {
                val expBrief = stats.expenseItems.joinToString(", ") { "${it.caption.ifBlank { "Chi" }} ${MinhDecisionEngine.formatVnd(it.amountVnd)}" }
                appendLine("📋 Đã chi: $expBrief")
            }
            appendLine()
            appendLine(prefs.summaryMotto.ifBlank { "Ghi lại từng cuốc xe, tự tạo động lực mỗi ngày!" })
            append("#chaygrab #nhatkychayxe #shipper #dongluc #kiemtien")
        }
    }

    /**
     * Tự xuất & ghi đè sạch 1 file Excel tuần duy nhất trong Download/SmartWarehouseGrabTikTok/.
     */
    fun exportWeeklyExcel(ctx: Context, anchorMs: Long): Result<Pair<String, File>> = runCatching {
        val days = WeeklyExpenseXlsxExporter.weekDaysFor(anchorMs)
        val weekNum = days.first().weekNumber
        val isoYear = days.first().isoYear
        val dayKeys = days.map { it.dayKey }.toSet()
        val weekRecords = loadAll(ctx).filter { it.dayKey in dayKeys }

        val kmMap = GrabGpsFuelStore.getAllDayKmMap(ctx)
        val bytes = GrabTikTokXlsxExporter.buildWeeklyWorkbookBytes(anchorMs, weekRecords, kmMap)
        val fileName = "Grab_Tuan${weekNum}_${isoYear}.xlsx"

        val cacheDir = File(ctx.cacheDir, "grab_excel_exports").apply { mkdirs() }
        val cacheFile = File(cacheDir, fileName)
        cacheFile.writeBytes(bytes)

        val publicPath = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val relPath = "${Environment.DIRECTORY_DOWNLOADS}/$PUBLIC_EXCEL_FOLDER/"
            val r = ctx.contentResolver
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

    fun shareSinglePhoto(ctx: Context, file: File, chooserTitle: String = "Chia sẻ ảnh Tổng kết"): Boolean {
        if (!file.exists() || file.length() <= 0L) return false
        val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "image/jpeg"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        ctx.startActivity(Intent.createChooser(intent, chooserTitle))
        return true
    }

    /**
     * Gửi trọn bộ ảnh trong ngày theo đúng thứ tự sáng -> tối + Tấm Ảnh Tổng Kết ở CUỐI CÙNG
     * thẳng sang CapCut / TikTok / Zalo mà không cần lưu lộ ra Thư viện máy!
     */
    fun shareDayPhotosForTikTok(ctx: Context, dayKey: String, includeSummaryAtEnd: Boolean = true): Boolean {
        val tripPhotos = loadAll(ctx)
            .filter { it.dayKey == dayKey }
            .sortedBy { it.timestampMs }
            .flatMap { it.photoPaths }
            .map { File(it) }
            .filter { it.exists() && it.length() > 0L }
            .toMutableList()

        if (includeSummaryAtEnd) {
            val sumFile = generateDailySummaryImage(ctx, dayKey).getOrNull() ?: summaryPhotoFile(ctx, dayKey)
            if (sumFile.exists() && sumFile.length() > 0L) {
                tripPhotos += sumFile
            }
        }
        if (tripPhotos.isEmpty()) return false

        val uris = ArrayList<Uri>(tripPhotos.map { f ->
            FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", f)
        })
        val intent = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
            type = "image/jpeg"
            putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        ctx.startActivity(Intent.createChooser(intent, "Gửi ${uris.size} ảnh (kèm Ảnh Tổng kết cuối) sang TikTok / CapCut"))
        return true
    }

    fun bumpVersion() {
        _version.value = _version.value + 1
    }
}
