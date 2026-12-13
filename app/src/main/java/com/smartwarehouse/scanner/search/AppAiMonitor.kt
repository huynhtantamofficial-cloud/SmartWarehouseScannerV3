package com.smartwarehouse.scanner.search

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class AiIssue(val time: String, val type: String, val screen: String, val title: String, val detail: String)

object AppAiMonitor {
    private var lastScreen = "App"
    private val recent = ArrayDeque<String>()
    private var installed = false
    private fun now() = SimpleDateFormat("HH:mm:ss dd/MM", Locale.getDefault()).format(Date())
    private fun file(ctx: Context) = File(ctx.filesDir, "ai_issues_today.json")

    @Synchronized fun logScreen(name: String) { lastScreen = name; logAction("Mở: $name") }
    @Synchronized fun logAction(action: String) {
        recent.addLast("[${now().take(8)}] $action")
        while (recent.size > 15) recent.removeFirst()
    }

    fun installCrashHandler(ctx: Context) {
        if (installed) return
        installed = true
        val appCtx = ctx.applicationContext
        val prev = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            runCatching {
                val trace = e.stackTraceToString().lines().take(18).joinToString("\n")
                val trail = synchronized(this) { recent.joinToString(" -> ") }
                addIssue(appCtx, "CRASH", "${e.javaClass.simpleName}: ${e.message ?: ""}", "Thao tác: $trail\n$trace")
            }
            prev?.uncaughtException(t, e)
        }
    }

    fun logSlowOcr(ctx: Context, ms: Long) {
        if (ms >= 1500L) addIssue(ctx, "CHAM", "OCR chậm ${ms}ms", "Màn hình: $lastScreen")
    }

    fun addNote(ctx: Context, text: String) {
        val clean = text.trim(); if (clean.isEmpty()) return
        val trail = synchronized(this) { recent.takeLast(5).joinToString(" -> ") }
        addIssue(ctx, "GOP_Y", clean, "Vừa làm: $trail")
    }

    @Synchronized fun addIssue(ctx: Context, type: String, title: String, detail: String) {
        runCatching {
            val f = file(ctx)
            val arr = if (f.exists()) JSONArray(f.readText()) else JSONArray()
            arr.put(JSONObject().put("time", now()).put("type", type).put("screen", lastScreen).put("title", title).put("detail", detail))
            while (arr.length() > 30) arr.remove(0)
            f.writeText(arr.toString())
        }
    }

    @Synchronized fun getIssues(ctx: Context): List<AiIssue> = runCatching {
        val f = file(ctx); if (!f.exists()) return emptyList()
        val arr = JSONArray(f.readText())
        (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            AiIssue(o.optString("time"), o.optString("type"), o.optString("screen"), o.optString("title"), o.optString("detail"))
        }.reversed()
    }.getOrDefault(emptyList())

    fun hasCrash(ctx: Context) = getIssues(ctx).any { it.type == "CRASH" }
    @Synchronized fun clearAll(ctx: Context) { runCatching { file(ctx).delete() } }

    fun buildFixPrompt(ctx: Context): String {
        val list = getIssues(ctx)
        if (list.isEmpty()) return "App hôm nay chạy ổn, chưa có lỗi nào."
        return buildString {
            appendLine("Fix giúp mình các lỗi/điểm chậm vừa gặp trên SmartWarehouseScannerV3:")
            list.forEachIndexed { i, it ->
                appendLine("\n${i + 1}. [${it.type}] ${it.time} (${it.screen}) - ${it.title}")
                if (it.detail.isNotBlank()) appendLine(it.detail)
            }
        }.trim()
    }
}
