package com.smartwarehouse.scanner.search

import android.content.Context
import org.json.JSONObject
import java.io.File

object TelegramConfig {
    private const val PREF_NAME = "telegram_sync_prefs"
    private const val KEY_TOKEN = "bot_token"
    private const val KEY_CHAT_ID = "chat_id"
    private const val KEY_AUTO_SYNC = "auto_sync"
    private const val KEY_WATERMARK = "watermark_enabled"
    private const val KEY_ASK_NOTE = "ask_note_after_capture"
    private const val KEY_MIGRATED_SALARY = "migrated_from_salary_v1"

    private const val DEFAULT_TOKEN = "9143138908:AAEWZJSJ3mAYsjW92lxSgM4MfGHBChVOeW4"
    private const val DEFAULT_CHAT_ID = "-1006057667115"

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)

    private fun ensureMigrated(ctx: Context) {
        val p = prefs(ctx)
        if (p.getBoolean(KEY_MIGRATED_SALARY, false)) return
        p.edit().putBoolean(KEY_MIGRATED_SALARY, true).apply()
        runCatching {
            val salaryCfg = File(File(ctx.filesDir, "salary_data"), "telegram_cfg.json")
            if (salaryCfg.exists()) {
                val o = JSONObject(salaryCfg.readText())
                val st = o.optString("botToken", "").trim()
                val sc = o.optString("chatId", "").trim()
                if (st.isNotEmpty() && sc.isNotEmpty() && !p.contains(KEY_TOKEN)) {
                    p.edit().putString(KEY_TOKEN, st).putString(KEY_CHAT_ID, sc).apply()
                }
            }
        }
    }

    fun getBotToken(ctx: Context): String {
        ensureMigrated(ctx)
        return prefs(ctx).getString(KEY_TOKEN, DEFAULT_TOKEN)?.trim().orEmpty()
    }

    fun getChatId(ctx: Context): String {
        ensureMigrated(ctx)
        return prefs(ctx).getString(KEY_CHAT_ID, DEFAULT_CHAT_ID)?.trim().orEmpty()
    }

    fun isConfigured(ctx: Context): Boolean = getBotToken(ctx).isNotEmpty() && getChatId(ctx).isNotEmpty()

    fun isAutoSync(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_AUTO_SYNC, true)
    fun setAutoSync(ctx: Context, v: Boolean) {
        prefs(ctx).edit().putBoolean(KEY_AUTO_SYNC, v).apply()
        mirrorToSalaryFile(ctx)
    }

    fun isWatermarkEnabled(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_WATERMARK, true)
    fun setWatermarkEnabled(ctx: Context, v: Boolean) { prefs(ctx).edit().putBoolean(KEY_WATERMARK, v).apply() }

    fun isAskNoteAfterCapture(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_ASK_NOTE, true)
    fun setAskNoteAfterCapture(ctx: Context, v: Boolean) { prefs(ctx).edit().putBoolean(KEY_ASK_NOTE, v).apply() }

    fun save(ctx: Context, token: String, chatId: String) {
        prefs(ctx).edit()
            .putString(KEY_TOKEN, token.trim())
            .putString(KEY_CHAT_ID, chatId.trim())
            .putBoolean(KEY_MIGRATED_SALARY, true)
            .apply()
        mirrorToSalaryFile(ctx)
    }

    private fun mirrorToSalaryFile(ctx: Context) {
        runCatching {
            val dir = File(ctx.filesDir, "salary_data").apply { mkdirs() }
            val f = File(dir, "telegram_cfg.json")
            val o = JSONObject().apply {
                put("botToken", getBotToken(ctx))
                put("chatId", getChatId(ctx))
                put("autoUpload", isAutoSync(ctx))
            }
            f.writeText(o.toString(2))
        }
    }
}
