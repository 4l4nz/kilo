package app.kilo.ai

import app.kilo.data.ActionPayload
import app.kilo.data.ActionType
import app.kilo.data.PlanExercisePayload
import app.kilo.data.PlanPayload
import app.kilo.data.PlanRoutinePayload
import app.kilo.data.WorkoutExercisePayload
import app.kilo.data.WorkoutPayload
import app.kilo.data.WorkoutSetPayload
import app.kilo.data.decodePayload
import app.kilo.data.encode
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TrainingToolsTest {
    @Test fun trainingToolsAreOffered() {
        val names = ChatTools.definitions.map { it.jsonObject["function"]!!.jsonObject["name"]!!.jsonPrimitive.content }
        assertTrue(listOf("log_workout", "get_workouts", "get_training_plan", "create_training_plan").all { it in names })
        ChatTools.definitions.forEach { t ->
            val params = t.jsonObject["function"]!!.jsonObject["parameters"]!!.jsonObject
            assertEquals("object", params["type"]!!.jsonPrimitive.content)
        }
    }

    @Test fun workoutAndPlanCardsRoundTrip() {
        val workout = ActionPayload.Workout(
            WorkoutPayload("推", 20500, 18 * 60, 50, listOf(WorkoutExercisePayload("杠铃卧推", "0025", listOf(WorkoutSetPayload(kg = 60.0, reps = 8), WorkoutSetPayload(sec = 45))))),
        )
        assertEquals(workout, decodePayload(ActionType.WORKOUT, workout.encode()))
        val plan = ActionPayload.Plan(
            PlanPayload("增肌", "WEEK", 3, listOf(PlanRoutinePayload("全身", "", listOf(PlanExercisePayload("深蹲", "0043", 3, 6, 10, restSec = 120)))), mapOf(1 to 0, 3 to 0, 5 to 0)),
        )
        assertEquals(plan, decodePayload(ActionType.PLAN, plan.encode()))
    }
}
