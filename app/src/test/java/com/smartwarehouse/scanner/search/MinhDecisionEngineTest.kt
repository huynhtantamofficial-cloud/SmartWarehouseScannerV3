package com.smartwarehouse.scanner.search

import org.junit.Assert.*
import org.junit.Test
import java.util.Random

class MinhDecisionEngineTest {

    @Test
    fun verify100MarvelLevelsAndTitles() {
        assertEquals(100, MinhDecisionEngine.MARVEL_100_TITLES.size)
        val uniqueTitles = MinhDecisionEngine.MARVEL_100_TITLES.map { it.title }.toSet()
        assertEquals(100, uniqueTitles.size)

        // Level 1 starts at 0 XP (Ant-Man), Level 100 is Iron Man
        val lv1 = MinhDecisionEngine.resolveLevel(0)
        assertEquals(1, lv1.level)
        assertEquals(MarvelHeroTier.ANT_MAN, lv1.hero)

        val lv100 = MinhDecisionEngine.resolveLevel(999_999)
        assertEquals(100, lv100.level)
        assertEquals(MarvelHeroTier.IRON_MAN, lv100.hero)
        assertEquals(1f, lv100.progressFraction, 0.001f)

        // Monotonic XP thresholds
        for (i in 1 until MinhDecisionEngine.MARVEL_100_TITLES.size) {
            assertTrue(
                MinhDecisionEngine.MARVEL_100_TITLES[i].requiredTotalXp >
                    MinhDecisionEngine.MARVEL_100_TITLES[i - 1].requiredTotalXp
            )
        }
    }

    @Test
    fun verifyZipKeyMatchingForHeroesAndLevels() {
        assertEquals("antman", MarvelHeroTier.matchZipKey("folder/Ant-Man.jpg"))
        assertEquals("ironman", MarvelHeroTier.matchZipKey("Tony_Stark.png"))
        assertEquals("cap", MarvelHeroTier.matchZipKey("cap.webp"))
        assertEquals("lv1", MarvelHeroTier.matchZipKey("lv1.jpg"))
        assertEquals("lv100", MarvelHeroTier.matchZipKey("level_100.png"))
        assertEquals("lv42", MarvelHeroTier.matchZipKey("42.jpg"))
        assertNull(MarvelHeroTier.matchZipKey("random_photo.jpg"))
    }

    @Test
    fun verifyFactoryScheduleMatchesRealPunchCardTimes() {
        val normalTasks = MinhDecisionEngine.buildFactoryTasks(FactoryShiftConfig(hasOvertime = false))
        assertTrue(normalTasks.any { it.timeLabel.startsWith("05:30") })
        assertTrue(normalTasks.any { it.timeLabel.contains("07:00 - 07:30") })
        assertTrue(normalTasks.any { it.timeLabel.contains("11:00 - 12:00") })
        assertTrue(normalTasks.any { it.timeLabel.contains("17:30") })

        val otTasks = MinhDecisionEngine.buildFactoryTasks(FactoryShiftConfig(hasOvertime = true, overtimeEndHour = 20, overtimeEndMin = 0))
        assertTrue(otTasks.any { it.title.contains("30p tính giờ công") })
        assertTrue(otTasks.any { it.timeLabel.contains("18:00 - 20:00") })
    }

    @Test
    fun verifyXpFloorAndVibraniumShield() {
        val lv2Floor = MinhDecisionEngine.MARVEL_100_TITLES[1].requiredTotalXp // 100
        // At lv2Floor + 10, a -40 alcohol penalty must stop at lv2Floor (never demote to Lv.1)
        val (afterPenalty, delta) = MinhDecisionEngine.applyXpWithFloor(lv2Floor + 10, MinhDecisionEngine.PENALTY_ALCOHOL, useShield = false)
        assertEquals(lv2Floor, afterPenalty)
        assertEquals(-10, delta)

        // With Vibranium Shield active, 0 XP lost
        val (afterShield, shieldDelta) = MinhDecisionEngine.applyXpWithFloor(lv2Floor + 10, MinhDecisionEngine.PENALTY_ALCOHOL, useShield = true)
        assertEquals(lv2Floor + 10, afterShield)
        assertEquals(0, shieldDelta)
    }

    @Test
    fun simulate100RandomDaysOfAnhMinhFactoryWorker() {
        val rnd = Random(20261218L)
        var xp = 0
        var savedFromTemptations = 0L
        val allEvents = MinhEvent.values()

        for (day in 1..100) {
            val isOt = rnd.nextBoolean()
            var tasks = MinhDecisionEngine.buildFactoryTasks(FactoryShiftConfig(hasOvertime = isOt))
            val state = MinhState(
                nowMinutes = 6 * 60 + rnd.nextInt(16 * 60),
                shiftStartMinutes = 7 * 60 + 30,
                shiftEndMinutes = if (isOt) 20 * 60 else 17 * 60 + 30,
                hasOvertime = isOt,
                spentTodayVnd = (20_000L + rnd.nextInt(100) * 1_000L),
                dailyBudgetLimitVnd = 80_000L,
                dirtyRoomDays = rnd.nextInt(4),
                useMarvelTheme = true
            )

            // Trigger 2 random disruptions per day
            repeat(2) {
                val ev = allEvents[rnd.nextInt(allEvents.size)]
                val res = MinhDecisionEngine.evaluateEvent(state, ev, tasks)
                assertTrue("Headline should not be blank for $ev", res.headline.isNotBlank())
                assertTrue("Best step should not be blank for $ev", res.bestNextStep.isNotBlank())
                if (res.updatedTasks != null) {
                    tasks = res.updatedTasks
                }
                val (nx, _) = MinhDecisionEngine.applyXpWithFloor(xp, res.xpDelta)
                xp = nx
                savedFromTemptations += res.savedMoneyBonusVnd
            }

            // Complete ~75% of tasks
            tasks.forEach { t ->
                if (rnd.nextInt(100) < 75) {
                    xp += MinhDecisionEngine.xpForTask(t)
                }
            }

            val (bestTitle, bestReason) = MinhDecisionEngine.computeBestStepNow(state.nowMinutes, tasks, state)
            assertTrue(bestTitle.isNotBlank())
            assertTrue(bestReason.isNotBlank())
        }

        val finalRank = MinhDecisionEngine.resolveLevel(xp)
        assertTrue("After 100 disciplined days Anh Minh should level up well past Lv.10", finalRank.level >= 15)
        assertTrue("Should accumulate saved money from resisted temptations", savedFromTemptations > 0L)
    }

    @Test
    fun verifyAutoExpenseReasonAnalysis() {
        val alc = MinhDecisionEngine.analyzeExpenseReason("Mua 2 lon bia 1664 uống buồn", isIncome = false)
        assertTrue(alc.isAlcohol)
        assertFalse(alc.isJunkFood)
        assertFalse(alc.isParentsSupport)

        val junk = MinhDecisionEngine.analyzeExpenseReason("Trà sữa full topping", isIncome = false)
        assertTrue(junk.isJunkFood)
        assertFalse(junk.isAlcohol)

        val par = MinhDecisionEngine.analyzeExpenseReason("Gửi cha mẹ tiền tháng 12", isIncome = false)
        assertTrue(par.isParentsSupport)
        assertFalse(par.isAlcohol)

        val ok = MinhDecisionEngine.analyzeExpenseReason("Ăn sáng bánh mì trứng", isIncome = false)
        assertFalse(ok.isAlcohol)
        assertFalse(ok.isJunkFood)
        assertFalse(ok.isParentsSupport)

        // Income never triggers negative penalty
        val inc = MinhDecisionEngine.analyzeExpenseReason("Bán bia thừa", isIncome = true)
        assertFalse(inc.isAlcohol)
    }

    @Test
    fun verifyExcelStyleTaskAutocompleteAndVietnameseTypoTolerance() {
        val history = listOf("Mua cà phê sữa ít đường", "Gọi điện cho mẹ")

        // Typing "gi" should suggest "Giặt đồ" immediately
        val resGi = MinhDecisionEngine.suggestTasksLikeExcel("gi", history)
        assertTrue("Expected 'Giặt đồ' for query 'gi', got: $resGi", resGi.any { it.contains("Giặt đồ") })
        assertEquals("Giặt đồ", resGi.first())

        // Typo "giac" (user typed "giăc đồ") should still suggest "Giặt đồ"!
        val resTypo = MinhDecisionEngine.suggestTasksLikeExcel("giac", history)
        assertTrue("Expected 'Giặt đồ' for typo 'giac', got: $resTypo", resTypo.contains("Giặt đồ"))

        // History item should rank higher than default when matching
        val resHist = MinhDecisionEngine.suggestTasksLikeExcel("goi", history)
        assertEquals("Gọi điện cho mẹ", resHist.first())

        // Diacritic-insensitive matching ("don" -> "Dọn phòng gọn gàng")
        val resDon = MinhDecisionEngine.suggestTasksLikeExcel("don", history)
        assertTrue(resDon.any { it.contains("Dọn phòng") })
    }

    @Test
    fun verifyFreeModeGuidanceAndActiveTimeWindowSelection() {
        // Empty task list in Free mode should give constructive prompt, not "all done"
        val st = MinhState(nowMinutes = 8 * 60 + 30, spentTodayVnd = 38_000L, dailyBudgetLimitVnd = 80_000L)
        val (freeTitle, _) = MinhDecisionEngine.computeBestStepNow(8 * 60 + 30, emptyList(), st)
        assertTrue(freeTitle.contains("Tự do"))

        // At 08:30, a task at 08:45 should be chosen over an old missed 06:00 task
        val tasks = listOf(
            DisciplineTask(timeLabel = "06:00 - 06:15", title = "Tập thể dục"),
            DisciplineTask(timeLabel = "08:45", title = "Giặt đồ")
        )
        val (bestTitle, _) = MinhDecisionEngine.computeBestStepNow(8 * 60 + 30, tasks, st)
        assertTrue("Expected 08:45 task at 08:30, got: $bestTitle", bestTitle.contains("Giặt đồ"))

        // Typo semicolon in timeLabel like "8;09" should still parse cleanly
        assertEquals(8 * 60 + 9, MinhDecisionEngine.parseFirstMinutes("8;09"))
    }
}
