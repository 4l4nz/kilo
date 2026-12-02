package app.kilo.data

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ReminderCheckTest {
    private val day = ReminderDay(
        weighed = false, meals = setOf(Meal.BREAKFAST), waterMl = 800, waterGoalMl = 2000,
        trainedToday = false, trainingActive = false, dueRoutine = "推", dueExercises = 6, scaleBound = true,
    )

    @Test fun speaksOnlyWhenSomethingIsLeftToDo() {
        assertEquals("晨起称重" to "站上体重秤即可自动记录", ReminderCheck.message(ReminderKind.WEIGH, day))
        assertNull(ReminderCheck.message(ReminderKind.WEIGH, day.copy(weighed = true)))
        assertNull(ReminderCheck.message(ReminderKind.BREAKFAST, day))
        assertEquals("记录午餐" to "还没有记录午餐", ReminderCheck.message(ReminderKind.LUNCH, day))
        assertEquals("喝点水" to "今天 800 / 2000 ml", ReminderCheck.message(ReminderKind.WATER, day))
        assertNull(ReminderCheck.message(ReminderKind.WATER, day.copy(waterMl = 2000)))
    }

    @Test fun trainingReminderOnlyOnADueDayNotYetTrained() {
        assertEquals("今天练推" to "6 个动作，准备好了就开始", ReminderCheck.message(ReminderKind.TRAINING, day))
        assertNull(ReminderCheck.message(ReminderKind.TRAINING, day.copy(trainedToday = true)))
        assertNull(ReminderCheck.message(ReminderKind.TRAINING, day.copy(trainingActive = true)))
        assertNull(ReminderCheck.message(ReminderKind.TRAINING, day.copy(dueRoutine = null)))
    }
}
