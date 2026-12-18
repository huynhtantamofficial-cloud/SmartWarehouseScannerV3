package com.smartwarehouse.scanner.search

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import org.json.JSONObject
import java.util.Calendar

data class ReminderSlotConfig(
    val id: Int,
    val key: String,
    val label: String,
    val title: String,
    val body: String,
    val enabled: Boolean,
    val hour: Int,
    val minute: Int
)

data class DisciplineReminderSettings(
    val slots: List<ReminderSlotConfig>
)

object DisciplineReminderManager {
    const val PREF_NAME = "discipline_reminder_prefs"
    private const val KEY_JSON = "reminder_slots_v1"
    const val CHANNEL_ID = "discipline_offline_reminders"
    const val EXTRA_SLOT_ID = "slot_id"
    const val EXTRA_TITLE = "title"
    const val EXTRA_BODY = "body"
    const val EXTRA_HOUR = "hour"
    const val EXTRA_MIN = "minute"

    fun defaultSlots(): List<ReminderSlotConfig> = listOf(
        ReminderSlotConfig(
            id = 9101,
            key = "tidy_after_work",
            label = "1. Dọn phòng 3 phút sau tan làm",
            title = "⚡ Nhắc kỷ luật 3 phút (Chống Loki)",
            body = "Về tới nhà: cất dép lên kệ, bỏ đồ bẩn vào sọt, dọn bàn 3 phút là thắng hôm nay!",
            enabled = false,
            hour = 18,
            minute = 0
        ),
        ReminderSlotConfig(
            id = 9102,
            key = "daily_summary",
            label = "2. Tổng kết ngày & Chốt tiền dư",
            title = "🏆 Tới giờ Tổng kết ngày & Chốt quỹ",
            body = "Kiểm tra lại checklist, chốt tiền dư dưới hạn mức vào Quỹ 5 cây vàng & xuất báo cáo ngày!",
            enabled = false,
            hour = 21,
            minute = 30
        ),
        ReminderSlotConfig(
            id = 9103,
            key = "sleep_5_cycles",
            label = "3. Chuẩn bị ngủ đúng 5 chu kỳ (90p)",
            title = "🌙 Tắt màn hình — Bảo vệ 5 chu kỳ ngủ",
            body = "Bỏ điện thoại xuống để ngủ đủ 7.5 tiếng (5×90p), sáng mai dậy tỉnh táo không mệt mỏi!",
            enabled = false,
            hour = 22,
            minute = 0
        )
    )

    fun load(ctx: Context): DisciplineReminderSettings {
        val defs = defaultSlots()
        return runCatching {
            val raw = ctx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).getString(KEY_JSON, "").orEmpty()
            if (raw.isBlank()) return DisciplineReminderSettings(defs)
            val root = JSONObject(raw)
            val merged = defs.map { d ->
                val o = root.optJSONObject(d.key)
                if (o != null) {
                    d.copy(
                        enabled = o.optBoolean("enabled", d.enabled),
                        hour = o.optInt("hour", d.hour).coerceIn(0, 23),
                        minute = o.optInt("minute", d.minute).coerceIn(0, 59)
                    )
                } else d
            }
            DisciplineReminderSettings(merged)
        }.getOrDefault(DisciplineReminderSettings(defs))
    }

    fun saveAndScheduleAll(ctx: Context, settings: DisciplineReminderSettings) {
        val root = JSONObject()
        settings.slots.forEach { s ->
            root.put(
                s.key,
                JSONObject()
                    .put("enabled", s.enabled)
                    .put("hour", s.hour)
                    .put("minute", s.minute)
            )
        }
        ctx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_JSON, root.toString())
            .apply()
        rescheduleAll(ctx)
    }

    fun rescheduleAll(ctx: Context) {
        val cfg = load(ctx)
        cfg.slots.forEach { slot ->
            if (slot.enabled) scheduleSlot(ctx, slot) else cancelSlot(ctx, slot.id)
        }
    }

    fun scheduleSlot(ctx: Context, slot: ReminderSlotConfig, forceTomorrow: Boolean = false) {
        runCatching {
            val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            val intent = Intent(ctx, DisciplineReminderReceiver::class.java).apply {
                putExtra(EXTRA_SLOT_ID, slot.id)
                putExtra(EXTRA_TITLE, slot.title)
                putExtra(EXTRA_BODY, slot.body)
                putExtra(EXTRA_HOUR, slot.hour)
                putExtra(EXTRA_MIN, slot.minute)
            }
            val pi = PendingIntent.getBroadcast(
                ctx,
                slot.id,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val cal = Calendar.getInstance().apply {
                set(Calendar.HOUR_OF_DAY, slot.hour)
                set(Calendar.MINUTE, slot.minute)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
                if (forceTomorrow || timeInMillis <= System.currentTimeMillis() + 5_000L) {
                    add(Calendar.DAY_OF_MONTH, 1)
                }
            }
            // Dùng setAndAllowWhileIdle để tuyệt đối không văng SecurityException trên Android 14/15/HyperOS
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, cal.timeInMillis, pi)
            } else {
                am.set(AlarmManager.RTC_WAKEUP, cal.timeInMillis, pi)
            }
        }
    }

    fun cancelSlot(ctx: Context, slotId: Int) {
        runCatching {
            val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            val intent = Intent(ctx, DisciplineReminderReceiver::class.java)
            val pi = PendingIntent.getBroadcast(
                ctx,
                slotId,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            am.cancel(pi)
        }
    }

    fun hasNotificationPermission(ctx: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= 33) {
            ContextCompat.checkSelfPermission(ctx, "android.permission.POST_NOTIFICATIONS") == PackageManager.PERMISSION_GRANTED
        } else true
    }

    fun ensureChannel(ctx: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                val ch = NotificationChannel(
                    CHANNEL_ID,
                    "Nhắc nhở Kỷ luật Offline",
                    NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    description = "Nhắc dọn phòng 3 phút, tổng kết ngày và ngủ đủ 5 chu kỳ"
                }
                nm.createNotificationChannel(ch)
            }
        }
    }

    fun showNotificationNow(ctx: Context, notifId: Int, title: String, body: String): Boolean {
        if (!hasNotificationPermission(ctx)) return false
        return runCatching {
            ensureChannel(ctx)
            val launchIntent = ctx.packageManager.getLaunchIntentForPackage(ctx.packageName)?.apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val contentPi = if (launchIntent != null) {
                PendingIntent.getActivity(
                    ctx,
                    notifId,
                    launchIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
            } else null

            val smallIcon = if (ctx.applicationInfo.icon != 0) ctx.applicationInfo.icon else android.R.drawable.ic_popup_reminder
            val notif = NotificationCompat.Builder(ctx, CHANNEL_ID)
                .setSmallIcon(smallIcon)
                .setContentTitle(title)
                .setContentText(body)
                .setStyle(NotificationCompat.BigTextStyle().bigText(body))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true)
                .apply { if (contentPi != null) setContentIntent(contentPi) }
                .build()

            val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.notify(notifId, notif)
            true
        }.getOrDefault(false)
    }
}

class DisciplineReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val slotId = intent.getIntExtra(DisciplineReminderManager.EXTRA_SLOT_ID, 9101)
        val title = intent.getStringExtra(DisciplineReminderManager.EXTRA_TITLE) ?: "⚡ Nhắc nhở Kỷ luật"
        val body = intent.getStringExtra(DisciplineReminderManager.EXTRA_BODY) ?: "Mở app kiểm tra bước tốt nhất ngay lúc này!"
        DisciplineReminderManager.showNotificationNow(context, slotId, title, body)

        // Tự động hẹn lại đúng khung giờ này cho ngày hôm sau
        val cfg = DisciplineReminderManager.load(context)
        cfg.slots.firstOrNull { it.id == slotId && it.enabled }?.let { slot ->
            DisciplineReminderManager.scheduleSlot(context, slot, forceTomorrow = true)
        }
    }
}
