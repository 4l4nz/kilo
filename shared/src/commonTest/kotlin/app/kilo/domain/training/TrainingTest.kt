package app.kilo.domain.training

import app.kilo.data.ExerciseSearch
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class OneRmTest {
    // Expectations from openGym lib/onerm.test.js (Epley).
    @Test
    fun epleyMatchesOpenGym() {
        assertEquals(100.0, OneRm.estimate(100.0, 1))
        assertEquals(62.5, OneRm.estimate(62.5, 1))
        assertEquals(116.7, OneRm.estimate(100.0, 5))
        assertEquals(133.3, OneRm.estimate(100.0, 10))
        assertEquals(101.3, OneRm.estimate(80.0, 8))
        assertEquals(66.0, OneRm.estimate(60.0, 3))
        assertEquals(124.9, OneRm.estimate(101.25, 7))
    }

    @Test
    fun rejectsWhatCannotBeEstimated() {
        assertNotNull(OneRm.estimate(100.0, OneRm.REP_CAP))
        assertNull(OneRm.estimate(100.0, OneRm.REP_CAP + 1))
        assertNull(OneRm.estimate(0.0, 5))
        assertNull(OneRm.estimate(-100.0, 5))
        assertNull(OneRm.estimate(100.0, 0))
        assertNull(OneRm.estimate(Double.NaN, 5))
        assertNull(OneRm.estimate(null, 5))
    }
}

class ScheduleTest {
    private fun routine(id: Long, name: String, position: Int) =
        Routine(id, 1, name, "", position, listOf(RoutineExercise(id * 10, id, 0, "0025", 3, 0, null, 8, false, null, 90, ProgressionPolicy.LINEAR)))
    private val ppl = Program(1, "推拉腿", ScheduleMode.ROTATION, 4, listOf(routine(10, "推", 0), routine(11, "拉", 1), routine(12, "腿", 2)), emptyMap())

    @Test
    fun rotationGoesToTheNextRoutine() {
        assertEquals("推", Schedule.nextInRotation(ppl, null)?.name)
        assertEquals("拉", Schedule.nextInRotation(ppl, 10)?.name)
        assertEquals("推", Schedule.nextInRotation(ppl, 12)?.name)
    }

    @Test
    fun weekModeHasRestDays() {
        val week = ppl.copy(mode = ScheduleMode.WEEK, days = mapOf(1 to 10L, 4 to 11L))
        val monday = LocalDate(2026, 11, 23)
        assertEquals("推", Schedule.dueOn(week, monday, null)?.name)
        assertNull(Schedule.dueOn(week, LocalDate(2026, 11, 24), null))
        val (date, r) = assertNotNull(Schedule.upcoming(week, monday, null))
        assertEquals(LocalDate(2026, 11, 26), date)
        assertEquals("拉", r.name)
    }
}

class RecordsTest {
    @Test
    fun firstTimeIsNotARecord() {
        assertNull(Records.newRecord(RecordType.WEIGHT_REPS, emptyList(), listOf(SetValue(80.0, 8))))
    }

    @Test
    fun heavierSingleSetIsAnEstimated1RmRecord() {
        val r = assertNotNull(Records.newRecord(RecordType.WEIGHT_REPS, listOf(SetValue(80.0, 8)), listOf(SetValue(82.5, 8))))
        assertEquals(Record.Kind.E1RM, r.kind)
        assertEquals(104.5, r.value)
        assertEquals(3.2, r.delta)
    }

    @Test
    fun moreRepsOnABodyweightExercise() {
        val r = assertNotNull(Records.newRecord(RecordType.REPS, listOf(SetValue(null, 10)), listOf(SetValue(null, 12))))
        assertEquals(Record.Kind.MAX_REPS, r.kind)
        assertEquals(12, r.reps)
        assertNull(Records.newRecord(RecordType.REPS, listOf(SetValue(null, 12)), listOf(SetValue(null, 12))))
    }

    @Test
    fun volumeCountsCheckedSetsWithLoad() {
        assertEquals(1300.0, WorkoutMath.volume(listOf(SetValue(80.0, 10), SetValue(50.0, 10), SetValue(null, 12))))
    }

    @Test
    fun routineLengthCountsWorkAndRest() {
        val r = Routine(1, 1, "推", "", 0, listOf(RoutineExercise(1, 1, 0, "0025", 4, 2, 6, 8, false, null, 150, ProgressionPolicy.DOUBLE)))
        assertEquals(15, WorkoutMath.estimatedMinutes(r))
    }

    @Test
    fun zeroRestMeansTheDefaultRest() {
        // 20 sets with "default" rest: 20 × (40 s + 120 s) ≈ 55 min, not 15.
        val r = Routine(1, 1, "腿", "", 0, (1..5).map { RoutineExercise(it.toLong(), 1, it, "0043", 4, 0, 8, 8, false, null, 0, ProgressionPolicy.DOUBLE) })
        assertEquals(55, WorkoutMath.estimatedMinutes(r, defaultRestSec = 120))
    }
}

class ExerciseSearchTest {
    private fun ex(id: String, zh: String, py: String, en: String, bp: String = "chest", eq: String = "barbell", c: String = "strength") =
        Exercise(id, zh, en, py, bp, "", emptyList(), eq, c, RecordType.WEIGHT_REPS, false)

    private val all = listOf(
        ex("0025", "杠铃卧推", "glwt", "barbell bench press"),
        ex("0289", "哑铃卧推", "ylwt", "dumbbell bench press", eq = "dumbbell"),
        ex("3593", "杠铃深蹲", "glsd", "barbell squat", bp = "upper legs"),
        ex("9999", "卧推拉伸", "wtls", "bench stretch", c = "stretching", eq = "body weight"),
    )

    @Test
    fun findsByChinesePinyinAndEnglish() {
        assertEquals(listOf("0025", "0289", "9999"), ExerciseSearch.filter(all, "卧推", null, null).map { it.id })
        assertEquals("0025", ExerciseSearch.filter(all, "glwt", null, null).first().id)
        assertEquals("3593", ExerciseSearch.filter(all, "squat", null, null).single().id)
    }

    @Test
    fun filtersByMuscleAndEquipment() {
        assertEquals(listOf("3593"), ExerciseSearch.filter(all, "", MuscleGroup.LEGS, null).map { it.id })
        assertEquals(listOf("0289"), ExerciseSearch.filter(all, "", null, EquipmentGroup.DUMBBELL).map { it.id })
    }

    @Test
    fun recentlyUsedComeFirstWhenEqual() {
        assertEquals("0289", ExerciseSearch.filter(all, "卧推", null, null, recent = listOf("0289")).first().id)
        assertTrue(ExerciseSearch.filter(all, "", null, null).first().category == "strength")
    }
}
