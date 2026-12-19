package com.smartwarehouse.scanner.search

import java.util.Calendar
import java.util.UUID

data class CleanTaskItem(
    val id: String = UUID.randomUUID().toString(),
    val timeText: String = "",
    val title: String = "",
    val note: String = "",
    val isDone: Boolean = false
)

data class CleanTaskDay(
    val dateIso: String,
    val tasks: List<CleanTaskItem> = emptyList(),
    val autoCopiedFrom: String = ""
)

data class CleanPlannerState(
    val autoCopyToNextDay: Boolean = true,
    val days: Map<String, CleanTaskDay> = emptyMap(),
    val recentTitles: List<String> = emptyList()
)

object CleanTaskPlannerLogic {

    fun toDateIso(year: Int, month1Based: Int, day: Int): String {
        return "${year.toString().padStart(4, '0')}-${month1Based.toString().padStart(2, '0')}-${day.toString().padStart(2, '0')}"
    }

    fun dateIsoFromMs(ms: Long): String {
        val c = Calendar.getInstance().apply { timeInMillis = ms }
        return toDateIso(c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH))
    }

    fun shiftDateIso(dateIso: String, deltaDays: Int): String {
        val parts = dateIso.split("-")
        if (parts.size != 3) return dateIsoFromMs(System.currentTimeMillis())
        val y = parts[0].toIntOrNull() ?: 2026
        val m = (parts[1].toIntOrNull() ?: 1) - 1
        val d = parts[2].toIntOrNull() ?: 1
        val c = Calendar.getInstance().apply {
            set(y, m, d, 12, 0, 0)
            set(Calendar.MILLISECOND, 0)
            add(Calendar.DAY_OF_MONTH, deltaDays)
        }
        return toDateIso(c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH))
    }

    fun formatDisplayDate(dateIso: String, todayIso: String): Pair<String, String> {
        val parts = dateIso.split("-")
        if (parts.size != 3) return dateIso to ""
        val y = parts[0].toIntOrNull() ?: 2026
        val m = parts[1].toIntOrNull() ?: 1
        val d = parts[2].toIntOrNull() ?: 1
        val c = Calendar.getInstance().apply {
            set(y, m - 1, d, 12, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val dow = when (c.get(Calendar.DAY_OF_WEEK)) {
            Calendar.MONDAY -> "Thứ 2"
            Calendar.TUESDAY -> "Thứ 3"
            Calendar.WEDNESDAY -> "Thứ 4"
            Calendar.THURSDAY -> "Thứ 5"
            Calendar.FRIDAY -> "Thứ 6"
            Calendar.SATURDAY -> "Thứ 7"
            else -> "Chủ Nhật"
        }
        val shortDate = "${d.toString().padStart(2, '0')}/${m.toString().padStart(2, '0')}/$y"
        val tag = when (dateIso) {
            todayIso -> "Hôm nay"
            shiftDateIso(todayIso, -1) -> "Hôm qua"
            shiftDateIso(todayIso, 1) -> "Ngày mai"
            else -> ""
        }
        return "$dow, $shortDate" to tag
    }

    fun normalizeTimeInput(raw: String): String {
        val clean = raw.trim().replace(";", ":").replace(".", ":").replace("h", ":").replace("H", ":")
        if (clean.isBlank()) return ""
        val m = Regex("^(\\d{1,2})(?::(\\d{1,2}))?$").matchEntire(clean) ?: return raw.trim()
        val h = m.groupValues[1].toIntOrNull() ?: return raw.trim()
        val min = if (m.groupValues[2].isBlank()) 0 else (m.groupValues[2].toIntOrNull() ?: return raw.trim())
        if (h !in 0..23 || min !in 0..59) return raw.trim()
        return "${h.toString().padStart(2, '0')}:${min.toString().padStart(2, '0')}"
    }

    fun parseTimeMinutes(timeText: String): Int? {
        val m = Regex("(\\d{1,2})[:;hH.](\\d{2})").find(timeText)
        if (m != null) {
            val h = m.groupValues[1].toIntOrNull() ?: return null
            val min = m.groupValues[2].toIntOrNull() ?: return null
            if (h in 0..23 && min in 0..59) return h * 60 + min
        }
        return null
    }

    fun sortTasks(tasks: List<CleanTaskItem>): List<CleanTaskItem> {
        return tasks.withIndex()
            .sortedWith(
                compareBy<IndexedValue<CleanTaskItem>> { parseTimeMinutes(it.value.timeText) ?: Int.MAX_VALUE }
                    .thenBy { it.index }
            )
            .map { it.value }
    }

    /**
     * Resolves a day from state:
     * - If the day already exists in `state.days` (even if emptied by user), returns it directly without overwriting.
     * - If the day does NOT exist yet and `autoCopyToNextDay == true`, clones tasks from the most recent earlier day
     *   that has at least 1 task (resetting `isDone = false` and giving fresh IDs).
     * - Otherwise creates a brand new empty day (zero default clutter).
     */
    fun ensureDay(state: CleanPlannerState, targetDateIso: String): Pair<CleanPlannerState, CleanTaskDay> {
        val existing = state.days[targetDateIso]
        if (existing != null) return state to existing

        if (state.autoCopyToNextDay) {
            val sourceDay = state.days.values
                .filter { it.dateIso < targetDateIso && it.tasks.isNotEmpty() }
                .maxByOrNull { it.dateIso }
            if (sourceDay != null) {
                val cloned = CleanTaskDay(
                    dateIso = targetDateIso,
                    tasks = sourceDay.tasks.map { t ->
                        t.copy(id = UUID.randomUUID().toString(), isDone = false)
                    },
                    autoCopiedFrom = sourceDay.dateIso
                )
                val nextDays = state.days + (targetDateIso to cloned)
                return state.copy(days = nextDays) to cloned
            }
        }

        val emptyDay = CleanTaskDay(dateIso = targetDateIso, tasks = emptyList())
        return state to emptyDay
    }

    fun copyDayTasks(
        state: CleanPlannerState,
        fromDateIso: String,
        toDateIso: String,
        replaceExisting: Boolean = true
    ): CleanPlannerState {
        val src = state.days[fromDateIso] ?: return state
        val clonedItems = src.tasks.map { it.copy(id = UUID.randomUUID().toString(), isDone = false) }
        val targetCur = state.days[toDateIso]?.tasks.orEmpty()
        val merged = if (replaceExisting) clonedItems else sortTasks(targetCur + clonedItems)
        val updatedDay = CleanTaskDay(
            dateIso = toDateIso,
            tasks = merged,
            autoCopiedFrom = fromDateIso
        )
        return state.copy(days = state.days + (toDateIso to updatedDay))
    }

    fun addTask(
        state: CleanPlannerState,
        dateIso: String,
        timeText: String,
        title: String,
        note: String = ""
    ): CleanPlannerState {
        val cleanTitle = title.trim()
        if (cleanTitle.isEmpty()) return state
        val (baseState, curDay) = ensureDay(state, dateIso)
        val normTime = normalizeTimeInput(timeText)
        val item = CleanTaskItem(
            timeText = normTime,
            title = cleanTitle,
            note = note.trim(),
            isDone = false
        )
        val nextTasks = sortTasks(curDay.tasks + item)
        val nextRecent = (listOf(cleanTitle) + baseState.recentTitles.filterNot { it.equals(cleanTitle, ignoreCase = true) }).take(40)
        return baseState.copy(
            days = baseState.days + (dateIso to curDay.copy(tasks = nextTasks)),
            recentTitles = nextRecent
        )
    }

    fun updateTask(state: CleanPlannerState, dateIso: String, updated: CleanTaskItem): CleanPlannerState {
        val (baseState, curDay) = ensureDay(state, dateIso)
        val cleanTitle = updated.title.trim()
        if (cleanTitle.isEmpty()) return baseState
        val fixed = updated.copy(
            timeText = normalizeTimeInput(updated.timeText),
            title = cleanTitle,
            note = updated.note.trim()
        )
        val nextTasks = sortTasks(curDay.tasks.map { if (it.id == fixed.id) fixed else it })
        val nextRecent = (listOf(cleanTitle) + baseState.recentTitles.filterNot { it.equals(cleanTitle, ignoreCase = true) }).take(40)
        return baseState.copy(
            days = baseState.days + (dateIso to curDay.copy(tasks = nextTasks)),
            recentTitles = nextRecent
        )
    }

    fun toggleTaskDone(state: CleanPlannerState, dateIso: String, taskId: String): CleanPlannerState {
        val (baseState, curDay) = ensureDay(state, dateIso)
        val nextTasks = curDay.tasks.map { if (it.id == taskId) it.copy(isDone = !it.isDone) else it }
        return baseState.copy(days = baseState.days + (dateIso to curDay.copy(tasks = nextTasks)))
    }

    fun deleteTask(state: CleanPlannerState, dateIso: String, taskId: String): Pair<CleanPlannerState, Pair<CleanTaskItem, Int>?> {
        val (baseState, curDay) = ensureDay(state, dateIso)
        val idx = curDay.tasks.indexOfFirst { it.id == taskId }
        if (idx < 0) return baseState to null
        val removed = curDay.tasks[idx]
        val nextTasks = curDay.tasks.filterNot { it.id == taskId }
        return baseState.copy(days = baseState.days + (dateIso to curDay.copy(tasks = nextTasks))) to (removed to idx)
    }

    fun restoreTask(state: CleanPlannerState, dateIso: String, task: CleanTaskItem, index: Int): CleanPlannerState {
        val (baseState, curDay) = ensureDay(state, dateIso)
        if (curDay.tasks.any { it.id == task.id }) return baseState
        val mutable = curDay.tasks.toMutableList()
        mutable.add(index.coerceIn(0, mutable.size), task)
        return baseState.copy(days = baseState.days + (dateIso to curDay.copy(tasks = mutable)))
    }

    fun suggestTitles(query: String, recentTitles: List<String>, limit: Int = 5): List<String> {
        val q = MinhDecisionEngine.stripVietnameseDiacritics(query)
        if (q.isEmpty()) return emptyList()
        return recentTitles
            .filter { MinhDecisionEngine.stripVietnameseDiacritics(it).contains(q) }
            .take(limit)
    }
}
