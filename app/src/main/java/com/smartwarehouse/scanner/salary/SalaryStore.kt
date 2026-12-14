package com.smartwarehouse.scanner.salary

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Locale

object SalaryStore {
    private fun baseDir(ctx: Context): File = File(ctx.filesDir, "salary_data").apply { mkdirs() }
    private fun profilesFile(ctx: Context): File = File(baseDir(ctx), "profiles.json")
    private fun recordsFile(ctx: Context, year: Int, month: Int): File =
        File(baseDir(ctx), String.format(Locale.US, "records_%04d_%02d.json", year, month))
    private fun paidFile(ctx: Context): File = File(baseDir(ctx), "paid_months.json")
    private fun telegramFile(ctx: Context): File = File(baseDir(ctx), "telegram_cfg.json")

    fun punchPhotosDir(ctx: Context, year: Int, month: Int): File =
        File(baseDir(ctx), String.format(Locale.US, "punches_%04d_%02d", year, month)).apply { mkdirs() }

    /**
     * Không cài cứng mẫu mặc định nào trong app — trả về danh sách rỗng nếu người dùng chưa dán JSON.
     */
    fun loadProfiles(ctx: Context): Pair<List<SalaryProfile>, String> {
        val f = profilesFile(ctx)
        if (!f.exists()) return emptyList<SalaryProfile>() to ""
        return try {
            val o = JSONObject(f.readText())
            val arr = o.optJSONArray("profiles") ?: JSONArray()
            val list = (0 until arr.length()).map { SalaryProfile.fromJson(arr.getJSONObject(it).toString()) }
            if (list.isEmpty()) {
                emptyList<SalaryProfile>() to ""
            } else {
                val active = o.optString("activeId", list.first().id)
                val validActive = if (list.any { it.id == active }) active else list.first().id
                list to validActive
            }
        } catch (_: Exception) {
            emptyList<SalaryProfile>() to ""
        }
    }

    fun saveProfiles(ctx: Context, profiles: List<SalaryProfile>, activeId: String) {
        val o = JSONObject().apply {
            put("activeId", activeId)
            put("profiles", JSONArray().apply { profiles.forEach { put(it.toJson()) } })
        }
        profilesFile(ctx).writeText(o.toString(2))
    }

    fun loadMonthRecords(ctx: Context, year: Int, month: Int): Map<String, WorkDayRecord> {
        val f = recordsFile(ctx, year, month)
        if (!f.exists()) return emptyMap()
        return try {
            val arr = JSONArray(f.readText())
            val map = LinkedHashMap<String, WorkDayRecord>()
            for (i in 0 until arr.length()) {
                val r = WorkDayRecord.fromJson(arr.getJSONObject(i))
                map[r.dateKey] = r
            }
            map
        } catch (_: Exception) {
            emptyMap()
        }
    }

    fun saveMonthRecords(ctx: Context, year: Int, month: Int, records: Map<String, WorkDayRecord>) {
        val arr = JSONArray().apply {
            records.values.sortedBy { it.dateKey }.forEach { put(it.toJson()) }
        }
        recordsFile(ctx, year, month).writeText(arr.toString())
    }

    fun isMonthPaid(ctx: Context, profileId: String, year: Int, month: Int): Boolean {
        val f = paidFile(ctx)
        if (!f.exists() || profileId.isBlank()) return false
        return try {
            val key = String.format(Locale.US, "%s_%04d_%02d", profileId, year, month)
            val arr = JSONArray(f.readText())
            (0 until arr.length()).any { arr.optString(it) == key }
        } catch (_: Exception) {
            false
        }
    }

    fun toggleMonthPaid(ctx: Context, profileId: String, year: Int, month: Int): Boolean {
        val key = String.format(Locale.US, "%s_%04d_%02d", profileId, year, month)
        val set = mutableSetOf<String>()
        val f = paidFile(ctx)
        if (f.exists()) {
            runCatching {
                val arr = JSONArray(f.readText())
                for (i in 0 until arr.length()) set.add(arr.optString(i))
            }
        }
        val nowPaid = if (set.contains(key)) { set.remove(key); false } else { set.add(key); true }
        f.writeText(JSONArray(set.toList()).toString())
        return nowPaid
    }

    fun loadTelegramConfig(ctx: Context): TelegramConfig {
        val f = telegramFile(ctx)
        if (!f.exists()) return TelegramConfig()
        return try {
            val o = JSONObject(f.readText())
            TelegramConfig(
                botToken = o.optString("botToken", ""),
                chatId = o.optString("chatId", ""),
                autoUpload = o.optBoolean("autoUpload", true)
            )
        } catch (_: Exception) {
            TelegramConfig()
        }
    }

    fun saveTelegramConfig(ctx: Context, cfg: TelegramConfig) {
        val o = JSONObject().apply {
            put("botToken", cfg.botToken.trim())
            put("chatId", cfg.chatId.trim())
            put("autoUpload", cfg.autoUpload)
        }
        telegramFile(ctx).writeText(o.toString(2))
    }

    fun countMonthPhotos(ctx: Context, year: Int, month: Int): Int {
        val dir = punchPhotosDir(ctx, year, month)
        return dir.listFiles()?.count { it.isFile } ?: 0
    }

    fun clearMonthPhotos(ctx: Context, year: Int, month: Int, records: Map<String, WorkDayRecord>): Map<String, WorkDayRecord> {
        val dir = punchPhotosDir(ctx, year, month)
        dir.listFiles()?.forEach { runCatching { it.delete() } }
        val updated = LinkedHashMap<String, WorkDayRecord>()
        records.forEach { (k, rec) ->
            val cleanPunches = rec.punches.map { it.copy(photoPath = "") }
            updated[k] = rec.copy(punches = cleanPunches)
        }
        saveMonthRecords(ctx, year, month, updated)
        return updated
    }
}
