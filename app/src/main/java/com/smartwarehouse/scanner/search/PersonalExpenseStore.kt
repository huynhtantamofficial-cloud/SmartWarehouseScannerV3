package com.smartwarehouse.scanner.search

import android.content.ContentValues
import android.content.Context
import android.content.Intent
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

object PersonalExpenseStore {
    const val PUBLIC_EXCEL_FOLDER = "SmartWarehouseChiTieu"
    private const val PREF_NAME = "personal_expense_prefs"
    private const val KEY_RECENT_LOCS = "recent_short_locs_v1"

    private val lock = Any()
    private val _version = MutableStateFlow(0)
    val version: StateFlow<Int> = _version.asStateFlow()

    private fun dbFile(ctx: Context) = File(ctx.filesDir, "personal_expense_v1.json")

    fun loadAll(ctx: Context): List<ExpenseEntry> = synchronized(lock) {
        runCatching {
            val f = dbFile(ctx)
            if (!f.exists()) return emptyList()
            val arr = JSONArray(f.readText())
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                val ts = o.optLong("timestampMs", System.currentTimeMillis())
                val dk = o.optString("dayKey", "").ifBlank { WeeklyExpenseXlsxExporter.formatDayKeyFromMs(ts) }
                ExpenseEntry(
                    id = o.optString("id").ifBlank { UUID.randomUUID().toString() },
                    timestampMs = ts,
                    dayKey = dk,
                    isIncome = o.optBoolean("isIncome", false),
                    amountVnd = o.optLong("amountVnd", 0L).coerceAtLeast(0L),
                    reason = o.optString("reason", ""),
                    location = o.optString("location", ""),
                    sourceTag = o.optString("sourceTag", "Chi tiêu riêng").ifBlank { "Chi tiêu riêng" }
                )
            }.sortedByDescending { it.timestampMs }
        }.getOrDefault(emptyList())
    }

    fun saveAll(ctx: Context, list: List<ExpenseEntry>) {
        synchronized(lock) {
            val arr = JSONArray()
            list.forEach { e ->
                arr.put(
                    JSONObject()
                        .put("id", e.id)
                        .put("timestampMs", e.timestampMs)
                        .put("dayKey", e.dayKey.ifBlank { WeeklyExpenseXlsxExporter.formatDayKeyFromMs(e.timestampMs) })
                        .put("isIncome", e.isIncome)
                        .put("amountVnd", e.amountVnd)
                        .put("reason", e.reason)
                        .put("location", e.location)
                        .put("sourceTag", e.sourceTag)
                )
            }
            dbFile(ctx).writeText(arr.toString())
        }
        _version.value = _version.value + 1
    }

    fun addEntry(
        ctx: Context,
        isIncome: Boolean,
        amountVnd: Long,
        reason: String,
        location: String,
        timestampMs: Long = System.currentTimeMillis()
    ): ExpenseEntry {
        val shortLoc = WeeklyExpenseXlsxExporter.shortenLocation(location)
        val entry = ExpenseEntry(
            id = UUID.randomUUID().toString(),
            timestampMs = timestampMs,
            dayKey = WeeklyExpenseXlsxExporter.formatDayKeyFromMs(timestampMs),
            isIncome = isIncome,
            amountVnd = amountVnd.coerceAtLeast(0L),
            reason = reason.trim().ifBlank { if (isIncome) "Thu nhập" else "Chi tiêu" },
            location = shortLoc,
            sourceTag = "Chi tiêu riêng"
        )
        val all = loadAll(ctx)
        saveAll(ctx, listOf(entry) + all)
        if (shortLoc.isNotBlank()) saveRecentShortLocation(ctx, shortLoc)
        return entry
    }

    fun addEntryAndEvaluate(
        ctx: Context,
        isIncome: Boolean,
        amountVnd: Long,
        reason: String,
        location: String,
        timestampMs: Long = System.currentTimeMillis()
    ): Pair<ExpenseEntry, ExpenseHookFeedback?> {
        val entry = addEntry(ctx, isIncome, amountVnd, reason, location, timestampMs)
        val totalToday = DailyDisciplineStore.todayExpenseTotalVnd(ctx, entry.dayKey)
        val fb = MinhProgressStore.onExpenseRecorded(
            ctx = ctx,
            dayKey = entry.dayKey,
            reason = entry.reason,
            amountVnd = entry.amountVnd,
            isIncome = entry.isIncome,
            totalTodaySpentVnd = totalToday
        )
        return entry to fb
    }

    fun bumpVersion() {
        _version.value = _version.value + 1
    }

    fun updateEntry(ctx: Context, updated: ExpenseEntry) {
        val cleanLoc = WeeklyExpenseXlsxExporter.shortenLocation(updated.location)
        val fixed = updated.copy(
            dayKey = WeeklyExpenseXlsxExporter.formatDayKeyFromMs(updated.timestampMs),
            amountVnd = updated.amountVnd.coerceAtLeast(0L),
            reason = updated.reason.trim().ifBlank { if (updated.isIncome) "Thu nhập" else "Chi tiêu" },
            location = cleanLoc
        )
        val all = loadAll(ctx).map { if (it.id == fixed.id) fixed else it }
        saveAll(ctx, all)
        if (cleanLoc.isNotBlank()) saveRecentShortLocation(ctx, cleanLoc)
    }

    fun deleteEntry(ctx: Context, id: String) {
        val all = loadAll(ctx).filterNot { it.id == id }
        saveAll(ctx, all)
    }

    fun getRecentShortLocations(ctx: Context): List<String> = runCatching {
        val raw = ctx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).getString(KEY_RECENT_LOCS, "[]").orEmpty()
        val arr = JSONArray(raw)
        (0 until arr.length()).mapNotNull { arr.optString(it).trim().ifBlank { null } }
    }.getOrDefault(emptyList())

    fun saveRecentShortLocation(ctx: Context, loc: String) {
        val clean = WeeklyExpenseXlsxExporter.shortenLocation(loc)
        if (clean.length < 2) return
        val next = (listOf(clean) + getRecentShortLocations(ctx).filterNot { it.equals(clean, ignoreCase = true) }).take(12)
        val arr = JSONArray()
        next.forEach { arr.put(it) }
        ctx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_RECENT_LOCS, arr.toString())
            .apply()
    }

    fun fetchShortLocations(ctx: Context): List<String> {
        val rawList = DailyDiaryStore.fetchNearbyAddresses(ctx)
        val out = LinkedHashSet<String>()
        rawList.forEach { addr ->
            val short = WeeklyExpenseXlsxExporter.shortenLocation(addr)
            if (short.isNotBlank()) out += short
        }
        getRecentShortLocations(ctx).forEach { out += it }
        return out.toList()
    }

    fun dayStandaloneExpenseVnd(ctx: Context, dayKey: String): Long {
        return loadAll(ctx)
            .filter { it.dayKey == dayKey && !it.isIncome }
            .sumOf { it.amountVnd }
    }

    fun dayStandaloneNetVnd(ctx: Context, dayKey: String): Long {
        return loadAll(ctx)
            .filter { it.dayKey == dayKey }
            .sumOf { it.signedAmount() }
    }

    fun mergedEntriesForWeek(ctx: Context, anchorMs: Long, includeDiary: Boolean): List<ExpenseEntry> {
        val days = WeeklyExpenseXlsxExporter.weekDaysFor(anchorMs)
        val dayKeySet = days.map { it.dayKey }.toSet()
        val standalone = loadAll(ctx).filter { it.dayKey in dayKeySet }
        if (!includeDiary) return standalone.sortedByDescending { it.timestampMs }

        val diaryItems = DailyDiaryStore.loadAll(ctx)
            .filter { it.dayKey in dayKeySet && it.expenseAmount > 0L }
            .map { d ->
                ExpenseEntry(
                    id = "diary_${d.id}",
                    timestampMs = d.createdAtMs,
                    dayKey = d.dayKey,
                    isIncome = d.isIncome,
                    amountVnd = d.expenseAmount,
                    reason = d.issueNote.ifBlank { if (d.isIncome) "Thu (Nhật ký)" else "Chi (Nhật ký)" },
                    location = WeeklyExpenseXlsxExporter.shortenLocation(d.address),
                    sourceTag = "Nhật ký ảnh"
                )
            }
        return (standalone + diaryItems).sortedByDescending { it.timestampMs }
    }

    fun exportWeeklyExcel(
        ctx: Context,
        anchorMs: Long,
        includeDiary: Boolean = true
    ): Result<Pair<String, File>> = runCatching {
        val days = WeeklyExpenseXlsxExporter.weekDaysFor(anchorMs)
        val weekNum = days.first().weekNumber
        val isoYear = days.first().isoYear
        val dayKeySet = days.map { it.dayKey }.toSet()

        val entries = mergedEntriesForWeek(ctx, anchorMs, includeDiary)
        val prog = MinhProgressStore.load(ctx)
        val rank = MinhDecisionEngine.resolveLevel(prog.totalXp, prog.useMarvelTheme)
        val weekPlans = DailyDisciplineStore.loadAll(ctx).filter { it.dayKey in dayKeySet }
        val doneTasks = weekPlans.sumOf { p -> p.tasks.count { it.isDone } }
        val totalTasks = weekPlans.sumOf { it.tasks.size }

        val summary = WeeklyProgressSummary(
            rankText = "Lv.${rank.level}/100 • ${rank.title}",
            totalXp = prog.totalXp,
            streakDays = prog.streakDays,
            completedTasks = doneTasks,
            totalTasks = totalTasks,
            dailyBudgetLimitVnd = prog.dailyBudgetLimitVnd,
            temptationSavedTotalVnd = prog.temptationSavedTotalVnd,
            goldSavedChi = prog.goldSavedChi,
            goldGoalChi = prog.goldGoalChi,
            goldSavedCashVnd = prog.goldSavedCashVnd,
            parentsSentThisMonth = prog.isParentsSentThisMonth(MinhProgressStore.currentMonthKey()),
            businessSavedVnd = prog.businessSavedVnd,
            businessGoalVnd = prog.businessGoalVnd
        )

        val bytes = WeeklyExpenseXlsxExporter.buildWeeklyWorkbookBytes(anchorMs, entries, summary)
        val fileName = "ChiTieu_Tuan${weekNum}_${isoYear}.xlsx"

        // Lưu bản cache để mở / chia sẻ ngay qua FileProvider
        val cacheDir = File(ctx.cacheDir, "excel_exports").apply { mkdirs() }
        val cacheFile = File(cacheDir, fileName)
        cacheFile.writeBytes(bytes)

        // Lưu bản chính vào Download/SmartWarehouseChiTieu/
        val publicPath = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val cv = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                put(MediaStore.Downloads.MIME_TYPE, "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet")
                put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/$PUBLIC_EXCEL_FOLDER")
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val r = ctx.contentResolver
            val uri = r.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv) ?: error("Không tạo được file Excel trong Download")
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
        ctx.startActivity(Intent.createChooser(intent, "Mở hoặc gửi file Excel: ${file.name}"))
    }
}
