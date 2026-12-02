package app.kilo.ui.onboarding

import app.kilo.domain.GoalType
import kotlin.test.Test
import kotlin.test.assertEquals

class GoalStartWeightTest {
    private val editing = OnboardingState(
        editing = true,
        originalGoal = GoalType.LOSE,
        originalStartKg = 88.0,
        originalTargetKg = 75.0,
    )

    @Test
    fun sameGoalKeepsItsStartingWeight() {
        assertEquals(88.0, editing.startWeight(weight = 83.0, goal = GoalType.LOSE, target = 75.0))
    }

    @Test
    fun aNewTargetStartsFromTodaysWeight() {
        assertEquals(83.0, editing.startWeight(weight = 83.0, goal = GoalType.LOSE, target = 72.0))
    }

    @Test
    fun aNewGoalTypeStartsFromTodaysWeight() {
        assertEquals(83.0, editing.startWeight(weight = 83.0, goal = GoalType.GAIN, target = 75.0))
    }

    @Test
    fun firstRunStartsFromTodaysWeight() {
        assertEquals(83.0, OnboardingState().startWeight(weight = 83.0, goal = GoalType.LOSE, target = 75.0))
    }
}
