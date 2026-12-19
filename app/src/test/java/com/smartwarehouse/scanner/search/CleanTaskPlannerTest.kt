package com.smartwarehouse.scanner.search

import org.junit.Assert.*
import org.junit.Test

class CleanTaskPlannerTest {

    @Test
    fun startsCompletelyEmptyWithNoPreloadedClutter() {
        val init = CleanPlannerState()
        val (_, day) = CleanTaskPlannerLogic.ensureDay(init, "2026-12-21")
        assertTrue(day.tasks.isEmpty())
        assertEquals("", day.autoCopiedFrom)
    }

    @Test
    fun autoCopiesPreviousDayTasksToNextDayWithUncheckedState() {
        var st = CleanPlannerState(autoCopyToNextDay = true)
        st = CleanTaskPlannerLogic.addTask(st, "2026-12-21", "05:30", "Vệ sinh cá nhân, tắm rửa")
        st = CleanTaskPlannerLogic.addTask(st, "2026-12-21", "06:00", "Tập thể dục nhẹ 15-20p")
        st = CleanTaskPlannerLogic.addTask(st, "2026-12-21", "07:00", "Chạy xe đi làm")
        val firstId = st.days["2026-12-21"]!!.tasks.first().id
        st = CleanTaskPlannerLogic.toggleTaskDone(st, "2026-12-21", firstId)
        assertTrue(st.days["2026-12-21"]!!.tasks.first().isDone)

        // Opening next day (Tuesday 2026-12-22) auto-clones Monday's schedule with isDone = false
        val (stNext, tue) = CleanTaskPlannerLogic.ensureDay(st, "2026-12-22")
        assertEquals(3, tue.tasks.size)
        assertEquals("2026-12-21", tue.autoCopiedFrom)
        assertTrue(tue.tasks.none { it.isDone })
        assertNotEquals(firstId, tue.tasks.first().id)

        // Rapid consecutive deletion + undo
        val id1 = tue.tasks[0].id
        val id2 = tue.tasks[1].id
        val (afterDel1, rem1) = CleanTaskPlannerLogic.deleteTask(stNext, "2026-12-22", id1)
        val (afterDel2, rem2) = CleanTaskPlannerLogic.deleteTask(afterDel1, "2026-12-22", id2)
        assertEquals(1, afterDel2.days["2026-12-22"]!!.tasks.size)
        assertNotNull(rem1)
        assertNotNull(rem2)

        // Restore in reverse order
        val restored = CleanTaskPlannerLogic.restoreTask(afterDel2, "2026-12-22", rem2!!.first, rem2.second)
        assertEquals(2, restored.days["2026-12-22"]!!.tasks.size)
    }

    @Test
    fun keepsDayEmptyIfUserDeletedAllTasks() {
        var st = CleanPlannerState(autoCopyToNextDay = true)
        st = CleanTaskPlannerLogic.addTask(st, "2026-12-21", "07:30", "Đi làm")
        val (st2, tue) = CleanTaskPlannerLogic.ensureDay(st, "2026-12-22")
        val (stEmptied, _) = CleanTaskPlannerLogic.deleteTask(st2, "2026-12-22", tue.tasks.first().id)
        // Re-opening 2026-12-22 must stay empty, not re-copy Monday
        val (_, reopened) = CleanTaskPlannerLogic.ensureDay(stEmptied, "2026-12-22")
        assertTrue(reopened.tasks.isEmpty())
    }

    @Test
    fun sortsChronologicallyAndNormalizesTime() {
        var st = CleanPlannerState()
        st = CleanTaskPlannerLogic.addTask(st, "2026-12-21", "17h30", "Về nhà")
        st = CleanTaskPlannerLogic.addTask(st, "2026-12-21", "", "Việc không giờ")
        st = CleanTaskPlannerLogic.addTask(st, "2026-12-21", "5;30", "Thức dậy")
        st = CleanTaskPlannerLogic.addTask(st, "2026-12-21", "07.00", "Chạy xe")

        val list = st.days["2026-12-21"]!!.tasks
        assertEquals(listOf("05:30", "07:00", "17:30", ""), list.map { it.timeText })
    }
}
