package app.kilo.data

import app.kilo.data.db.BodyMeasurementEntity
import app.kilo.data.db.FoodEntryEntity
import app.kilo.data.db.KiloBackup
import app.kilo.data.db.SettingEntity
import app.kilo.data.db.WorkoutEntity
import app.kilo.data.db.WorkoutExerciseEntity
import app.kilo.data.db.WorkoutSetEntity
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals

class BackupFormatTest {
    @Test fun aBackupSurvivesTheRoundTrip() {
        val b = KiloBackup(
            schema = 6,
            exportedAt = 1_800_000_000_000,
            body = listOf(BodyMeasurementEntity(1, 1_799_000_000_000, 80.4, bodyFatPct = 18.5, source = "MANUAL")),
            food = listOf(FoodEntryEntity(2, 20500, "LUNCH", "米饭, 一碗", 150.0, "一碗", 174.0, 3.9, 38.9, 0.5, "AI_CHAT", 0.8, null, 1_799_000_000_000)),
            settings = listOf(SettingEntity("training.settings", """{"effort":"RIR"}""")),
            workouts = listOf(WorkoutEntity(3, 1, 1, "推", "", 1_799_000_000_000, 1_799_003_600_000, 300.0, "OK", null, "DONE", noProg = true)),
            workoutExercises = listOf(WorkoutExerciseEntity(4, 3, 0, "0025", 7, 150, "稳", target = """{"mode":"REPS"}""", notePin = true, supersetGroup = "s1")),
            workoutSets = listOf(WorkoutSetEntity(5, 4, 0, "DROP", 60.0, 8, null, null, 8.0, true, 1_799_000_100_000, 60.0, 8, side = "L", rir = 2.0, failure = true, extra = """{"drops":[{"w":47.5,"r":8}]}""")),
        )
        val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
        assertEquals(b, json.decodeFromString(KiloBackup.serializer(), json.encodeToString(KiloBackup.serializer(), b)))
    }
}
