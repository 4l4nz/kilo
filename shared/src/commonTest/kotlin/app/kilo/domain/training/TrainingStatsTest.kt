package app.kilo.domain.training

import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

private val BENCH = Exercise("0025", "杠铃卧推", "barbell bench press", "", "chest", "pectorals", listOf("triceps", "shoulders"), "barbell", "strength", RecordType.WEIGHT_REPS, false)
private val SQUAT = Exercise("0043", "杠铃深蹲", "barbell full squat", "", "upper legs", "glutes", listOf("quadriceps", "hamstrings"), "barbell", "strength", RecordType.WEIGHT_REPS, false)

private fun set(w: Double, r: Int, rir: Double? = null, warmup: Boolean = false) = StatSet(w, r, null, warmup, true, rir, null, false)

private fun workout(id: Long, day: LocalDate, hoursAgo: Double, vararg items: StatItem) =
    StatWorkout(id, day, NOW - (hoursAgo * 3_600_000).toLong(), 60, items.toList())

private const val NOW = 1_800_000_000_000L
private val TODAY = LocalDate(2026, 11, 25)

class TrainingStatsTest {
    private val bench = { w: Double -> StatItem("0025", BENCH, LogMode.REPS, false, listOf(set(40.0, 8, warmup = true), set(w, 5), set(w, 5), set(w, 5))) }
    private val squat = StatItem("0043", SQUAT, LogMode.REPS, false, List(4) { set(100.0, 5, rir = 2.0) })
    private val history = listOf(
        workout(1, LocalDate(2026, 10, 20), 36 * 24.0, bench(80.0)),
        workout(2, LocalDate(2026, 11, 18), 7 * 24.0, bench(85.0), squat),
        workout(3, LocalDate(2026, 11, 24), 4.0, bench(87.5)),
    )

    @Test fun weeksAndVolumeSkipWarmups() {
        val weeks = TrainingStats.weeks(history, TODAY, 3)
        assertEquals(listOf(0, 1, 1), weeks.map { it.sessions })
        assertEquals(87.5 * 15, weeks.last().volumeKg)
        assertEquals(3, weeks.last().sets)
        assertEquals(2, TrainingStats.streakWeeks(history, TODAY))
    }

    @Test fun liftsTrackTheEstimatedOneRepMax() {
        val lifts = TrainingStats.lifts(history)
        val b = lifts.first { it.exerciseId == "0025" }
        assertEquals(3, b.sessions)
        assertEquals(listOf(93.3, 99.2, 102.1), b.e1rm.map { it.value })
        assertEquals(8.8, b.change(TODAY))
        assertEquals("0025", lifts.first().exerciseId)
    }

    @Test fun recentHardSetsLeaveAMuscleFatigued() {
        val stats = TrainingStats.muscles(history, NOW, TODAY, emptyMap()).associateBy { it.muscle }
        val chest = stats.getValue(Muscle.CHEST)
        assertEquals(TrainingStats.State.RECOVERING, chest.state)
        assertEquals(1, chest.daysSince)
        assertEquals(3.0, chest.setsThisWeek)
        assertEquals(3.0, chest.setsLastWeek)
        assertEquals(TrainingStats.State.READY, stats.getValue(Muscle.GLUTES).state)
        assertEquals(1.2, stats.getValue(Muscle.TRICEPS).setsThisWeek, 1e-9)
        assertEquals(0.5, stats.getValue(Muscle.CALVES).strength)
    }

    @Test fun farFromFailureCountsLess() {
        assertEquals(1.0, TrainingStats.hardShare(set(100.0, 5, rir = 2.0)))
        assertEquals(0.3, TrainingStats.hardShare(set(100.0, 5, rir = 8.0)))
        assertTrue(TrainingStats.hardShare(set(100.0, 5, rir = 5.0)) in 0.3..1.0)
    }

    @Test fun plannedSetsFollowTheSchedule() {
        val r = Routine(1, 1, "推", "", 0, listOf(RoutineExercise(1, 1, 0, "0025", 4, 0, null, 5, false, null, 90, ProgressionPolicy.LINEAR)))
        val p = Program(1, "p", ScheduleMode.WEEK, 2, listOf(r), mapOf(1 to 1L, 4 to 1L))
        assertEquals(8.0, TrainingStats.planned(p, mapOf("0025" to BENCH))[Muscle.CHEST])
    }

    @Test fun structuralBalanceComparesToTheAnchor() {
        val rows = TrainingStats.balance(TrainingStats.BalanceTemplate.THIBAUDEAU, history, 80.0)
        val squatRow = rows.first { it.label == "深蹲" }
        val benchRow = rows.first { it.label == "卧推" }
        assertTrue(squatRow.anchor)
        val pct = assertNotNull(benchRow.actualPct)
        assertEquals(87.5, pct)
        assertEquals(TrainingStats.BalanceStatus.STRONG, benchRow.status)
        assertEquals(TrainingStats.BalanceStatus.NO_DATA, rows.first { it.label == "硬拉" }.status)
    }

    @Test fun effortHistogramBucketsRatedSets() {
        assertEquals(listOf(0, 0, 4, 0, 0), TrainingStats.effortHistogram(history))
    }
}
