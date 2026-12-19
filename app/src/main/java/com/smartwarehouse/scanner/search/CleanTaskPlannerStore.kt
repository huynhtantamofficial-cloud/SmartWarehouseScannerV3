package com.smartwarehouse.scanner.search

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

object CleanTaskPlannerStore {
    private val lock = Any()
    private val _version = MutableStateFlow(0)
    val version: StateFlow<Int> = _version.asStateFlow()

    private fun dbFile(ctx: Context) = File(ctx.filesDir, "clean_planner_db.json")

    fun load(ctx: Context): CleanPlannerState = synchronized(lock) {
        runCatching {
            val f = dbFile(ctx)
            if (!f.exists()) return CleanPlannerState()
            val root = JSONObject(f.readText())
            val autoCopy = root.optBoolean("autoCopyToNextDay", true)
            val recArr = root.optJSONArray("recentTitles") ?: JSONArray()
            val recents = (0 until recArr.length()).mapNotNull { recArr.optString(it).trim().ifBlank { null } }
            val daysObj = root.optJSONObject("days") ?: JSONObject()
            val daysMap = mutableMapOf<String, CleanTaskDay>()
            val keys = daysObj.keys()
            while (keys.hasNext()) {
                val dateIso = keys.next()
                val dayO = daysObj.optJSONObject(dateIso) ?: continue
                val tArr = dayO.optJSONArray("tasks") ?: JSONArray()
                val tasks = (0 until tArr.length()).mapNotNull { i ->
                    val to = tArr.optJSONObject(i) ?: return@mapNotNull null
                    CleanTaskItem(
                        id = to.optString("id").ifBlank { UUID.randomUUID().toString() },
                        timeText = to.optString("timeText", ""),
                        title = to.optString("title", ""),
                        note = to.optString("note", ""),
                        isDone = to.optBoolean("isDone", false)
                    )
                }
                daysMap[dateIso] = CleanTaskDay(
                    dateIso = dateIso,
                    tasks = tasks,
                    autoCopiedFrom = dayO.optString("autoCopiedFrom", "")
                )
            }
            CleanPlannerState(
                autoCopyToNextDay = autoCopy,
                days = daysMap,
                recentTitles = recents
            )
        }.getOrDefault(CleanPlannerState())
    }

    fun save(ctx: Context, state: CleanPlannerState) {
        synchronized(lock) {
            val daysObj = JSONObject()
            // Giữ tối đa 180 ngày gần nhất cho nhẹ máy
            state.days.entries.sortedByDescending { it.key }.take(180).forEach { (iso, day) ->
                val tArr = JSONArray()
                day.tasks.forEach { t ->
                    tArr.put(
                        JSONObject()
                            .put("id", t.id)
                            .put("timeText", t.timeText)
                            .put("title", t.title)
                            .put("note", t.note)
                            .put("isDone", t.isDone)
                    )
                }
                daysObj.put(
                    iso,
                    JSONObject()
                        .put("autoCopiedFrom", day.autoCopiedFrom)
                        .put("tasks", tArr)
                )
            }
            val root = JSONObject()
                .put("autoCopyToNextDay", state.autoCopyToNextDay)
                .put("recentTitles", JSONArray(state.recentTitles))
                .put("days", daysObj)
            dbFile(ctx).writeText(root.toString())
        }
        _version.value = _version.value + 1
    }

    fun getOrInitDay(ctx: Context, dateIso: String): Pair<CleanPlannerState, CleanTaskDay> {
        val cur = load(ctx)
        val (next, day) = CleanTaskPlannerLogic.ensureDay(cur, dateIso)
        if (next !== cur) {
            save(ctx, next)
        }
        return next to day
    }

    fun todaySummary(ctx: Context): Pair<Int, Int> {
        val todayIso = CleanTaskPlannerLogic.dateIsoFromMs(System.currentTimeMillis())
        val (_, day) = CleanTaskPlannerLogic.ensureDay(load(ctx), todayIso)
        return day.tasks.count { it.isDone } to day.tasks.size
    }

    fun bumpVersion() {
        _version.value = _version.value + 1
    }
}
