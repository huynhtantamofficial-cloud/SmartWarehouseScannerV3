package com.smartwarehouse.scanner.search

import android.content.Context

object TelegramConfig {
    private const val PREF_NAME = "telegram_sync_prefs"
    private const val KEY_TOKEN = "bot_token"
    private const val KEY_CHAT_ID = "chat_id"
    private const val KEY_AUTO_SYNC = "auto_sync"
    private const val KEY_WATERMARK = "watermark_enabled"
    private const val KEY_ASK_NOTE = "ask_note_after_capture"

    private const val DEFAULT_TOKEN = "9143138908:AAEWZJSJ3mAYsjW92lxSgM4MfGHBChVOeW4"
    private const val DEFAULT_CHAT_ID = "-1006057667115"

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)

    fun getBotToken(ctx: Context): String = prefs(ctx).getString(KEY_TOKEN, DEFAULT_TOKEN)?.trim().orEmpty()
    fun getChatId(ctx: Context): String = prefs(ctx).getString(KEY_CHAT_ID, DEFAULT_CHAT_ID)?.trim().orEmpty()
    fun isConfigured(ctx: Context): Boolean = getBotToken(ctx).isNotEmpty() && getChatId(ctx).isNotEmpty()

    fun isAutoSync(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_AUTO_SYNC, true)
    fun setAutoSync(ctx: Context, v: Boolean) { prefs(ctx).edit().putBoolean(KEY_AUTO_SYNC, v).apply() }

    fun isWatermarkEnabled(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_WATERMARK, true)
    fun setWatermarkEnabled(ctx: Context, v: Boolean) { prefs(ctx).edit().putBoolean(KEY_WATERMARK, v).apply() }

    fun isAskNoteAfterCapture(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_ASK_NOTE, true)
    fun setAskNoteAfterCapture(ctx: Context, v: Boolean) { prefs(ctx).edit().putBoolean(KEY_ASK_NOTE, v).apply() }

    fun save(ctx: Context, token: String, chatId: String) {
        prefs(ctx).edit().putString(KEY_TOKEN, token.trim()).putString(KEY_CHAT_ID, chatId.trim()).apply()
    }
}
