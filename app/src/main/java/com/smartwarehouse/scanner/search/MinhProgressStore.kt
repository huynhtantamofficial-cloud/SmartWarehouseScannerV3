package com.smartwarehouse.scanner.search

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.Calendar
import java.util.zip.ZipInputStream
import kotlin.math.min

data class MinhProgress(
    val totalXp: Int = 0,
    val streakDays: Int = 0,
    val lastStreakDayKey: String = "",
    val shieldUsedWeekKey: String = "",
    val dailyBudgetLimitVnd: Long = 80_000L,
    val temptationSavedTotalVnd: Long = 0L,
    val temptationSavedTodayVnd: Long = 0L,
    val temptationSavedDayKey: String = "",
    val goldGoalChi: Double = 50.0,
    val goldSavedChi: Double = 0.0,
    val goldSavedCashVnd: Long = 0L,
    val goldPricePerChiVnd: Long = 0L,
    val parentsMonthlyGoalVnd: Long = 2_000_000L,
    val parentsSentMonthKey: String = "",
    val businessGoalVnd: Long = 50_000_000L,
    val businessSavedVnd: Long = 0L,
    val pendingRescueXp: Int = 0,
    val pendingRescueDesc: String = "",
    val lastAlertHeadline: String = "",
    val lastAlertBody: String = "",
    val lastAlertVillain: String = "",
    val lastAlertPositive: Boolean = true,
    val dirtyRoomDays: Int = 0,
    val useMarvelTheme: Boolean = true,
    val todayLogsDayKey: String = "",
    val todayLogs: List<String> = emptyList(),
    val awardedDayKey: String = "",
    val awardedTaskIds: Set<String> = emptySet()
) {
    fun isShieldAvailable(weekKey: String): Boolean = shieldUsedWeekKey != weekKey
    fun isParentsSentThisMonth(monthKey: String): Boolean = parentsSentMonthKey == monthKey
    fun temptationSavedForDay(dayKey: String): Long =
        if (temptationSavedDayKey == dayKey) temptationSavedTodayVnd else 0L
}

object MinhProgressStore {
    private val lock = Any()
    private val _version = MutableStateFlow(0)
    val version: StateFlow<Int> = _version.asStateFlow()

    private fun dbFile(ctx: Context) = File(ctx.filesDir, "minh_progress_v1.json")
    private fun avatarDir(ctx: Context) = File(ctx.filesDir, "marvel_avatars").apply { mkdirs() }

    fun currentWeekKey(): String {
        val c = Calendar.getInstance()
        return "${c.get(Calendar.YEAR)}-W${c.get(Calendar.WEEK_OF_YEAR)}"
    }

    fun currentMonthKey(): String {
        val c = Calendar.getInstance()
        val m = c.get(Calendar.MONTH) + 1
        return "${c.get(Calendar.YEAR)}-${m.toString().padStart(2, '0')}"
    }

    fun load(ctx: Context): MinhProgress = synchronized(lock) {
        runCatching {
            val f = dbFile(ctx)
            if (!f.exists()) return MinhProgress()
            val o = JSONObject(f.readText())
            val logsArr = o.optJSONArray("todayLogs") ?: JSONArray()
            val logs = (0 until logsArr.length()).mapNotNull { logsArr.optString(it).ifBlank { null } }
            val awArr = o.optJSONArray("awardedTaskIds") ?: JSONArray()
            val awarded = (0 until awArr.length()).mapNotNull { awArr.optString(it).ifBlank { null } }.toSet()
            MinhProgress(
                totalXp = o.optInt("totalXp", 0).coerceAtLeast(0),
                streakDays = o.optInt("streakDays", 0).coerceAtLeast(0),
                lastStreakDayKey = o.optString("lastStreakDayKey", ""),
                shieldUsedWeekKey = o.optString("shieldUsedWeekKey", ""),
                dailyBudgetLimitVnd = o.optLong("dailyBudgetLimitVnd", 80_000L).coerceAtLeast(10_000L),
                temptationSavedTotalVnd = o.optLong("temptationSavedTotalVnd", 0L).coerceAtLeast(0L),
                temptationSavedTodayVnd = o.optLong("temptationSavedTodayVnd", 0L).coerceAtLeast(0L),
                temptationSavedDayKey = o.optString("temptationSavedDayKey", ""),
                goldGoalChi = o.optDouble("goldGoalChi", 50.0).coerceAtLeast(1.0),
                goldSavedChi = o.optDouble("goldSavedChi", 0.0).coerceAtLeast(0.0),
                goldSavedCashVnd = o.optLong("goldSavedCashVnd", 0L).coerceAtLeast(0L),
                goldPricePerChiVnd = o.optLong("goldPricePerChiVnd", 0L).coerceAtLeast(0L),
                parentsMonthlyGoalVnd = o.optLong("parentsMonthlyGoalVnd", 2_000_000L).coerceAtLeast(0L),
                parentsSentMonthKey = o.optString("parentsSentMonthKey", ""),
                businessGoalVnd = o.optLong("businessGoalVnd", 50_000_000L).coerceAtLeast(1_000_000L),
                businessSavedVnd = o.optLong("businessSavedVnd", 0L).coerceAtLeast(0L),
                pendingRescueXp = o.optInt("pendingRescueXp", 0).coerceAtLeast(0),
                pendingRescueDesc = o.optString("pendingRescueDesc", ""),
                lastAlertHeadline = o.optString("lastAlertHeadline", ""),
                lastAlertBody = o.optString("lastAlertBody", ""),
                lastAlertVillain = o.optString("lastAlertVillain", ""),
                lastAlertPositive = o.optBoolean("lastAlertPositive", true),
                dirtyRoomDays = o.optInt("dirtyRoomDays", 0).coerceAtLeast(0),
                useMarvelTheme = o.optBoolean("useMarvelTheme", true),
                todayLogsDayKey = o.optString("todayLogsDayKey", ""),
                todayLogs = logs,
                awardedDayKey = o.optString("awardedDayKey", ""),
                awardedTaskIds = awarded
            )
        }.getOrDefault(MinhProgress())
    }

    fun save(ctx: Context, p: MinhProgress) {
        synchronized(lock) {
            val o = JSONObject()
                .put("totalXp", p.totalXp)
                .put("streakDays", p.streakDays)
                .put("lastStreakDayKey", p.lastStreakDayKey)
                .put("shieldUsedWeekKey", p.shieldUsedWeekKey)
                .put("dailyBudgetLimitVnd", p.dailyBudgetLimitVnd)
                .put("temptationSavedTotalVnd", p.temptationSavedTotalVnd)
                .put("temptationSavedTodayVnd", p.temptationSavedTodayVnd)
                .put("temptationSavedDayKey", p.temptationSavedDayKey)
                .put("goldGoalChi", p.goldGoalChi)
                .put("goldSavedChi", p.goldSavedChi)
                .put("goldSavedCashVnd", p.goldSavedCashVnd)
                .put("goldPricePerChiVnd", p.goldPricePerChiVnd)
                .put("parentsMonthlyGoalVnd", p.parentsMonthlyGoalVnd)
                .put("parentsSentMonthKey", p.parentsSentMonthKey)
                .put("businessGoalVnd", p.businessGoalVnd)
                .put("businessSavedVnd", p.businessSavedVnd)
                .put("pendingRescueXp", p.pendingRescueXp)
                .put("pendingRescueDesc", p.pendingRescueDesc)
                .put("lastAlertHeadline", p.lastAlertHeadline)
                .put("lastAlertBody", p.lastAlertBody)
                .put("lastAlertVillain", p.lastAlertVillain)
                .put("lastAlertPositive", p.lastAlertPositive)
                .put("dirtyRoomDays", p.dirtyRoomDays)
                .put("useMarvelTheme", p.useMarvelTheme)
                .put("todayLogsDayKey", p.todayLogsDayKey)
                .put("todayLogs", JSONArray(p.todayLogs))
                .put("awardedDayKey", p.awardedDayKey)
                .put("awardedTaskIds", JSONArray(p.awardedTaskIds.toList()))
            dbFile(ctx).writeText(o.toString())
        }
        _version.value = _version.value + 1
    }

    fun recordTaskSigned(ctx: Context, dayKey: String, task: DisciplineTask, totalDoneNow: Int, totalTasks: Int): MinhProgress {
        val cur = load(ctx)
        val curAwarded = if (cur.awardedDayKey == dayKey) cur.awardedTaskIds else emptySet()
        if (task.id in curAwarded) return cur

        val xpGain = MinhDecisionEngine.xpForTask(task)
        val (newXp, actualDelta) = MinhDecisionEngine.applyXpWithFloor(cur.totalXp, xpGain)
        val logsBase = if (cur.todayLogsDayKey == dayKey) cur.todayLogs else emptyList()
        val timeStr = ship32Fmt(System.currentTimeMillis(), "HH:mm")
        val nextLogs = (logsBase + "[$timeStr] +$actualDelta XP: Ký xong '${task.title}'").takeLast(40)

        var nextStreak = cur.streakDays
        var nextStreakDay = cur.lastStreakDayKey
        var bonusXp = 0
        if (totalTasks > 0 && (totalDoneNow * 100 / totalTasks) >= 70 && nextStreakDay != dayKey) {
            nextStreak += 1
            nextStreakDay = dayKey
            if (nextStreak % 7 == 0) {
                bonusXp = MinhDecisionEngine.XP_STREAK_7
            }
        }
        val finalLogs = if (bonusXp > 0) {
            (nextLogs + "[$timeStr] +$bonusXp XP: Đạt chuỗi Streak $nextStreak ngày (Avengers)!").takeLast(40)
        } else nextLogs

        val lowTitle = task.title.lowercase()
        val nextDirty = if (lowTitle.contains("dọn") || lowTitle.contains("giặt") || lowTitle.contains("cất dép")) 0 else cur.dirtyRoomDays

        val updated = cur.copy(
            totalXp = newXp + bonusXp,
            streakDays = nextStreak,
            lastStreakDayKey = nextStreakDay,
            dirtyRoomDays = nextDirty,
            todayLogsDayKey = dayKey,
            todayLogs = finalLogs,
            awardedDayKey = dayKey,
            awardedTaskIds = curAwarded + task.id
        )
        save(ctx, updated)
        return updated
    }

    fun applyDecisionResult(
        ctx: Context,
        dayKey: String,
        event: MinhEvent,
        res: MinhDecisionResult,
        useShieldIfAvailable: Boolean = false
    ): MinhProgress {
        val cur = load(ctx)
        val weekKey = currentWeekKey()
        val canUseShield = useShieldIfAvailable && res.xpDelta < 0 && cur.isShieldAvailable(weekKey)
        val (nextXp, actualDelta) = MinhDecisionEngine.applyXpWithFloor(cur.totalXp, res.xpDelta, useShield = canUseShield)
        val logsBase = if (cur.todayLogsDayKey == dayKey) cur.todayLogs else emptyList()
        val timeStr = ship32Fmt(System.currentTimeMillis(), "HH:mm")
        val deltaTag = if (canUseShield) "Khiên Vibranium đỡ 0 XP" else if (actualDelta >= 0) "+$actualDelta XP" else "$actualDelta XP"
        val logLine = "[$timeStr] ${event.label} ($deltaTag): ${res.headline}"

        val todaySavedBase = cur.temptationSavedForDay(dayKey)
        val nextTodaySaved = todaySavedBase + res.savedMoneyBonusVnd
        val nextTotalSaved = cur.temptationSavedTotalVnd + res.savedMoneyBonusVnd

        val updated = cur.copy(
            totalXp = nextXp,
            shieldUsedWeekKey = if (canUseShield) weekKey else cur.shieldUsedWeekKey,
            temptationSavedTotalVnd = nextTotalSaved,
            temptationSavedTodayVnd = nextTodaySaved,
            temptationSavedDayKey = dayKey,
            pendingRescueXp = if (res.rescueAvailableXp > 0) res.rescueAvailableXp else cur.pendingRescueXp,
            pendingRescueDesc = if (res.rescueAvailableXp > 0) res.rescueDesc else cur.pendingRescueDesc,
            lastAlertHeadline = if (canUseShield) "🛡️ Khiên Vibranium đã đỡ phạt! ${res.headline}" else res.headline,
            lastAlertBody = "${res.bestNextStep}\n${res.reason}",
            lastAlertVillain = res.villainName.orEmpty(),
            lastAlertPositive = res.isPositive || canUseShield,
            todayLogsDayKey = dayKey,
            todayLogs = (logsBase + logLine).takeLast(40)
        )
        save(ctx, updated)
        return updated
    }

    fun claimFridayRescue(ctx: Context, dayKey: String): MinhProgress {
        val cur = load(ctx)
        if (cur.pendingRescueXp <= 0) return cur
        val gain = cur.pendingRescueXp
        val logsBase = if (cur.todayLogsDayKey == dayKey) cur.todayLogs else emptyList()
        val timeStr = ship32Fmt(System.currentTimeMillis(), "HH:mm")
        val updated = cur.copy(
            totalXp = cur.totalXp + gain,
            pendingRescueXp = 0,
            pendingRescueDesc = "",
            lastAlertHeadline = "🤖 Nước Cứu Ván Friday (+$gain XP) thành công!",
            lastAlertBody = "Bạn đã dừng sai kịp lúc và kéo lại được 50% điểm kỷ luật.",
            lastAlertVillain = "",
            lastAlertPositive = true,
            todayLogsDayKey = dayKey,
            todayLogs = (logsBase + "[$timeStr] +$gain XP: Hoàn thành Nước Cứu Ván Friday").takeLast(40)
        )
        save(ctx, updated)
        return updated
    }

    fun resolveAvatarPath(ctx: Context, level: Int, heroKey: String): String? {
        val dir = avatarDir(ctx)
        val lvFile = File(dir, "lv$level.jpg")
        if (lvFile.exists() && lvFile.length() > 0L) return lvFile.absolutePath
        val heroFile = File(dir, "$heroKey.jpg")
        if (heroFile.exists() && heroFile.length() > 0L) return heroFile.absolutePath
        return null
    }

    fun resolveExactAvatarPath(ctx: Context, key: String): String? {
        val f = File(avatarDir(ctx), "$key.jpg")
        return if (f.exists() && f.length() > 0L) f.absolutePath else null
    }

    fun saveAvatarFromUri(ctx: Context, key: String, uri: Uri): Boolean = runCatching {
        val raw = ctx.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return false
        saveAvatarBytes(ctx, key, raw)
    }.getOrDefault(false)

    fun saveAvatarBytes(ctx: Context, key: String, bytes: ByteArray): Boolean = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return false
        var sample = 1
        while (bounds.outWidth / sample > 640 && bounds.outHeight / sample > 640) sample *= 2
        val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
            ?: return false
        val side = min(decoded.width, decoded.height)
        val x0 = (decoded.width - side) / 2
        val y0 = (decoded.height - side) / 2
        val square = Bitmap.createBitmap(decoded, x0, y0, side, side)
        val scaled = Bitmap.createScaledBitmap(square, 320, 320, true)
        val outFile = File(avatarDir(ctx), "$key.jpg")
        FileOutputStream(outFile).use { fos ->
            scaled.compress(Bitmap.CompressFormat.JPEG, 85, fos)
        }
        if (scaled !== square) scaled.recycle()
        if (square !== decoded) square.recycle()
        decoded.recycle()
        _version.value = _version.value + 1
        true
    }.getOrDefault(false)

    fun importAvatarsFromZip(ctx: Context, zipUri: Uri): Result<Int> = runCatching {
        var count = 0
        ctx.contentResolver.openInputStream(zipUri)?.use { ins ->
            ZipInputStream(ins).use { zis ->
                while (true) {
                    val entry = zis.nextEntry ?: break
                    if (!entry.isDirectory) {
                        val name = entry.name.lowercase()
                        if (name.endsWith(".jpg") || name.endsWith(".jpeg") || name.endsWith(".png") || name.endsWith(".webp")) {
                            val mappedKey = MarvelHeroTier.matchZipKey(entry.name)
                            if (mappedKey != null) {
                                val data = zis.readBytes()
                                if (saveAvatarBytes(ctx, mappedKey, data)) count++
                            }
                        }
                    }
                    zis.closeEntry()
                }
            }
        }
        count
    }

    fun clearAvatar(ctx: Context, key: String) {
        runCatching { File(avatarDir(ctx), "$key.jpg").delete() }
        _version.value = _version.value + 1
    }
}
