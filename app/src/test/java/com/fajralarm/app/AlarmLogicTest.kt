package com.fajralarm.app

import com.fajralarm.app.data.AlarmHistoryRecord
import com.fajralarm.app.data.AlarmModel
import com.fajralarm.app.data.AppGlobalSettings
import com.fajralarm.app.data.MissionType
import com.fajralarm.app.data.SoundCatalog
import com.fajralarm.app.receiver.AlarmScheduler
import com.fajralarm.app.receiver.WakeUpCheckReceiver
import com.fajralarm.app.ui.ringing.canSnoozeAlarm
import com.fajralarm.app.ui.ringing.missions.computeTypingMatchStats
import com.fajralarm.app.ui.ringing.missions.generateMathProblem
import com.fajralarm.app.ui.ringing.missions.normalizeTypingText
import com.fajralarm.app.ui.screens.computeActiveStreakDays
import com.fajralarm.app.ui.screens.formatCompactRemainingTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class AlarmLogicTest {

    @Test
    fun computeNextTriggerMillis_oneShotFutureToday_schedulesToday() {
        val nowCal = Calendar.getInstance().apply {
            set(2026, Calendar.OCTOBER, 24, 8, 30, 45)
            set(Calendar.MILLISECOND, 123)
        }
        val trigger = AlarmScheduler.computeNextTriggerMillis(
            hour24 = 9,
            minute = 15,
            daysOfWeek = emptyList(),
            nowMillis = nowCal.timeInMillis
        )
        val resultCal = Calendar.getInstance().apply { timeInMillis = trigger }
        assertEquals(nowCal.get(Calendar.DAY_OF_YEAR), resultCal.get(Calendar.DAY_OF_YEAR))
        assertEquals(9, resultCal.get(Calendar.HOUR_OF_DAY))
        assertEquals(15, resultCal.get(Calendar.MINUTE))
        assertEquals(0, resultCal.get(Calendar.SECOND))
    }

    @Test
    fun computeNextTriggerMillis_oneShotPastToday_schedulesTomorrow() {
        val nowCal = Calendar.getInstance().apply {
            set(2026, Calendar.OCTOBER, 24, 10, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val trigger = AlarmScheduler.computeNextTriggerMillis(
            hour24 = 7,
            minute = 30,
            daysOfWeek = emptyList(),
            nowMillis = nowCal.timeInMillis
        )
        val expectedCal = (nowCal.clone() as Calendar).apply {
            add(Calendar.DAY_OF_YEAR, 1)
            set(Calendar.HOUR_OF_DAY, 7)
            set(Calendar.MINUTE, 30)
        }
        assertEquals(expectedCal.timeInMillis, trigger)
    }

    @Test
    fun computeNextTriggerMillis_sameMinuteOrWithinOneSecond_advancesToNextDay() {
        // Ensures an alarm dismissed right as it triggers never re-triggers in the same minute
        val nowCal = Calendar.getInstance().apply {
            set(2026, Calendar.OCTOBER, 24, 7, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val trigger = AlarmScheduler.computeNextTriggerMillis(
            hour24 = 7,
            minute = 0,
            daysOfWeek = listOf(
                Calendar.SUNDAY, Calendar.MONDAY, Calendar.TUESDAY,
                Calendar.WEDNESDAY, Calendar.THURSDAY, Calendar.FRIDAY, Calendar.SATURDAY
            ),
            nowMillis = nowCal.timeInMillis - 500L // 500ms before 07:00:00.000
        )
        assertTrue("Trigger must be at least 23 hours in the future", trigger - nowCal.timeInMillis >= 23 * 3600_000L)
    }

    @Test
    fun computeNextTriggerMillis_repeatingSkipsNonMatchingDays() {
        // Oct 24, 2026 is Saturday (Calendar.SATURDAY = 7). Schedule for Monday (Calendar.MONDAY = 2).
        val nowCal = Calendar.getInstance().apply {
            set(2026, Calendar.OCTOBER, 24, 12, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val trigger = AlarmScheduler.computeNextTriggerMillis(
            hour24 = 6,
            minute = 0,
            daysOfWeek = listOf(Calendar.MONDAY),
            nowMillis = nowCal.timeInMillis
        )
        val resultCal = Calendar.getInstance().apply { timeInMillis = trigger }
        assertEquals(Calendar.MONDAY, resultCal.get(Calendar.DAY_OF_WEEK))
        assertEquals(6, resultCal.get(Calendar.HOUR_OF_DAY))
        assertEquals(0, resultCal.get(Calendar.MINUTE))
    }

    @Test
    fun canSnoozeAlarm_enforcesMaxCountAndPreviewGuard() {
        val base = AlarmModel(isSnoozeEnabled = true, maxSnoozeCount = 2, currentSnoozeCount = 0)
        assertFalse(canSnoozeAlarm(base, isPreview = true))
        assertTrue(canSnoozeAlarm(base, isPreview = false))
        assertTrue(canSnoozeAlarm(base.copy(currentSnoozeCount = 1), isPreview = false))
        assertFalse(canSnoozeAlarm(base.copy(currentSnoozeCount = 2), isPreview = false))
        assertTrue(canSnoozeAlarm(base.copy(maxSnoozeCount = 999, currentSnoozeCount = 50), isPreview = false))
    }

    @Test
    fun computeActiveStreakDays_calculatesRealConsecutiveDays() {
        val nowCal = Calendar.getInstance().apply {
            set(2026, Calendar.OCTOBER, 24, 14, 0, 0)
        }
        assertEquals(0, computeActiveStreakDays(emptyList(), nowCal.timeInMillis))

        fun recordDaysAgo(daysAgo: Int, success: Boolean = true, snoozed: Boolean = false): AlarmHistoryRecord {
            val cal = (nowCal.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, -daysAgo) }
            return AlarmHistoryRecord(
                timestamp = cal.timeInMillis,
                alarmId = "a1",
                alarmLabel = "Fajr",
                missionType = MissionType.MATH,
                timeToSolveSeconds = 15,
                wasSnoozed = snoozed,
                isSuccess = success
            )
        }

        // Solved yesterday, 2 days ago, and 3 days ago (today's alarm hasn't fired yet) -> 3d streak
        val streakThree = listOf(recordDaysAgo(1), recordDaysAgo(2), recordDaysAgo(3))
        assertEquals(3, computeActiveStreakDays(streakThree, nowCal.timeInMillis))

        // Solved today as well -> 4d streak
        val streakFour = streakThree + recordDaysAgo(0)
        assertEquals(4, computeActiveStreakDays(streakFour, nowCal.timeInMillis))

        // Gap yesterday & today -> 0d streak
        val broken = listOf(recordDaysAgo(2), recordDaysAgo(3))
        assertEquals(0, computeActiveStreakDays(broken, nowCal.timeInMillis))
    }

    @Test
    fun generateMathProblem_neverProducesNegativeAnswers() {
        for (difficulty in 1..5) {
            repeat(200) {
                val problem = generateMathProblem(difficulty)
                assertTrue("Expression blank at difficulty $difficulty", problem.expression.isNotBlank())
                assertTrue("Negative answer ${problem.answer} at difficulty $difficulty", problem.answer >= 0)
            }
        }
    }

    @Test
    fun soundCatalog_sanitizesRemovedMusicalSounds() {
        for (removed in SoundCatalog.REMOVED_MUSICAL_SOUNDS) {
            assertEquals(SoundCatalog.DEFAULT_SOUND_ID, SoundCatalog.sanitizeSoundId(removed))
        }
        assertEquals(SoundCatalog.DEFAULT_SOUND_ID, SoundCatalog.sanitizeSoundId(null))
        assertEquals(SoundCatalog.DEFAULT_SOUND_ID, SoundCatalog.sanitizeSoundId("   "))
        assertEquals("rooster", SoundCatalog.sanitizeSoundId("rooster"))
        assertEquals("custom:abc-123", SoundCatalog.sanitizeSoundId("custom:abc-123"))
    }

    @Test
    fun soundCatalog_builtInSoundsExcludeAllMusicalSounds() {
        assertEquals(17, SoundCatalog.builtInSounds.size)
        val builtInIds = SoundCatalog.builtInSounds.map { it.resName }.toSet()
        for (removed in SoundCatalog.REMOVED_MUSICAL_SOUNDS) {
            assertFalse("Musical sound $removed must not remain in builtInSounds", removed in builtInIds)
        }
    }

    @Test
    fun soundCatalog_cleansCustomDisplayName() {
        assertEquals("Fajr Azan", SoundCatalog.cleanDisplayNameFromFileName("Fajr Azan.mp3"))
        assertEquals("alarm_tone", SoundCatalog.cleanDisplayNameFromFileName("alarm_tone.m4a"))
        assertEquals("morning.bell", SoundCatalog.cleanDisplayNameFromFileName("morning.bell.WAV"))
        assertEquals("ring", SoundCatalog.cleanDisplayNameFromFileName("ring.ogg"))
        assertEquals("Custom Ringtone", SoundCatalog.cleanDisplayNameFromFileName("   "))
        assertEquals("Custom Ringtone", SoundCatalog.cleanDisplayNameFromFileName(".mp3"))
    }

    @Test
    fun formatCompactRemainingTime_usesAlarmyFormat() {
        val nowCal = Calendar.getInstance().apply {
            set(2026, Calendar.OCTOBER, 24, 8, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val text = formatCompactRemainingTime(
            hour24 = 14,
            minute = 42,
            daysOfWeek = emptyList(),
            nowMillis = nowCal.timeInMillis
        )
        assertEquals("Ring in 6 hr 42 min", text)
    }

    @Test
    fun typingMission_normalizesAndTracksMatchesAccurately() {
        assertEquals("I'm awake \"now\"", normalizeTypingText("  I\u2019m   awake\n\u201Cnow\u201D  ", trimEnd = true))

        val exact = computeTypingMatchStats("I am awake!", "i am awake!")
        assertTrue(exact.isComplete)
        assertEquals(null, exact.firstMismatchIndex)
        assertEquals(1f, exact.progress, 0.001f)

        val curly = computeTypingMatchStats("I'm awake", "I\u2019m awake")
        assertTrue(curly.isComplete)
        assertEquals(null, curly.firstMismatchIndex)

        val typo = computeTypingMatchStats("Wake up", "Waxe up")
        assertFalse(typo.isComplete)
        assertEquals(2, typo.firstMismatchIndex)
        assertEquals(2, typo.correctPrefixLength)

        val extra = computeTypingMatchStats("Go", "Go!")
        assertFalse(extra.isComplete)
        assertEquals(2, extra.firstMismatchIndex)

        val arabic = computeTypingMatchStats(
            "الحمد لله الذي أحيانا بعد ما أماتنا",
            "الحمد لله الذي أحيانا بعد ما أماتنا"
        )
        assertTrue(arabic.isComplete)
        assertEquals(null, arabic.firstMismatchIndex)
    }

    @Test
    fun wakeUpCheck_shouldTriggerGuardRejectsDeletedAndDisabledAlarms() {
        assertFalse(WakeUpCheckReceiver.shouldTriggerWakeUpCheck(null))
        val disabled = AlarmModel(isWakeUpCheckEnabled = false)
        assertFalse(WakeUpCheckReceiver.shouldTriggerWakeUpCheck(disabled))
        val enabled = AlarmModel(isWakeUpCheckEnabled = true)
        assertTrue(WakeUpCheckReceiver.shouldTriggerWakeUpCheck(enabled))
    }

    @Test
    fun wakeUpCheck_computeRemainingCheckSeconds_tracksWallClockDeadline() {
        val now = 1_000_000L
        assertEquals(41, WakeUpCheckReceiver.computeRemainingCheckSeconds(now + 40_200L, now))
        assertEquals(0, WakeUpCheckReceiver.computeRemainingCheckSeconds(now, now))
        assertEquals(0, WakeUpCheckReceiver.computeRemainingCheckSeconds(now - 5_000L, now))
    }

    @Test
    fun wakeUpCheck_getNotificationId_isDeterministicAndDistinct() {
        val idA1 = WakeUpCheckReceiver.getNotificationId("alarm-alpha")
        val idA2 = WakeUpCheckReceiver.getNotificationId("alarm-alpha")
        val idB = WakeUpCheckReceiver.getNotificationId("alarm-beta")
        assertEquals(idA1, idA2)
        assertNotEquals(idA1, idB)
        assertTrue(idA1 in 8880..(8880 + 0x0FFF))
        assertTrue(idB in 8880..(8880 + 0x0FFF))
    }

    @Test
    fun formatNextAlarmDateTime_handlesYearBoundaryTomorrow() {
        val nowCal = Calendar.getInstance().apply {
            set(2026, Calendar.DECEMBER, 31, 23, 30, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val tomorrowCal = Calendar.getInstance().apply {
            set(2027, Calendar.JANUARY, 1, 6, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val formatted = formatNextAlarmDateTime(tomorrowCal.timeInMillis, nowCal.timeInMillis)
        assertTrue("Expected Tomorrow label, got: $formatted", formatted.startsWith("Tomorrow, "))
    }

    @Test
    fun appGlobalSettings_restrictedSettingsGateDefaultsTrueForUpgrades() {
        assertTrue(AppGlobalSettings().isRestrictedSettingsGateRequired())
        assertTrue(AppGlobalSettings(requireRestrictedSettingsGate = null).isRestrictedSettingsGateRequired())
        assertFalse(AppGlobalSettings(requireRestrictedSettingsGate = false).isRestrictedSettingsGateRequired())
    }
}
