package com.smartwarehouse.scanner.search

import android.content.Context

object TelegramConfig {
    private const val PREF_NAME = "telegram_sync_prefs"
    private const val KEY_TOKEN = "bot_token"
    private const val KEY_CHAT_ID = "chat_id"

    private const val DEFAULT_TOKEN = "9143138908:AAEWZJSJ3mAYsjW92lxSgM4MfGHBChVOeW4"
    private const val DEFAULT_CHAT_ID = "-1006057667115"

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)

    fun getBotToken(ctx: Context): String =
        prefs(ctx).getString(KEY_TOKEN, DEFAULT_TOKEN)?.trim().orEmpty()

    fun getChatId(ctx: Context): String =
        prefs(ctx).getString(KEY_CHAT_ID, DEFAULT_CHAT_ID)?.trim().orEmpty()

    fun save(ctx: Context, token: String, chatId: String) {
        prefs(ctx).edit()
            .putString(KEY_TOKEN, token.trim())
            .putString(KEY_CHAT_ID, chatId.trim())
            .apply()
    }

    fun isConfigured(ctx: Context): Boolean =
        getBotToken(ctx).isNotEmpty() && getChatId(ctx).isNotEmpty()
}
