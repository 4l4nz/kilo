package app.kilo.domain.training

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Expectations ported from openGym lib/progression.test.js and progression.triple.test.js. */
private val LIFT = Exercise("0025", "杠铃卧推", "barbell bench press", "glwt", "chest", "pectorals", emptyList(), "barbell", "strength", RecordType.WEIGHT_REPS, false)
private val HEAVY = Exercise("3593", "杠铃深蹲", "barbell squat", "glsd", "upper legs", "glutes", emptyList(), "barbell", "strength", RecordType.WEIGHT_REPS, false)
private val BELL = Exercise("0289", "哑铃卧推", "dumbbell bench press", "ylwt", "chest", "pectorals", emptyList(), "dumbbell", "strength", RecordType.WEIGHT_REPS, false)

private fun slot(
    sets: Int = 3,
    reps: Int? = 5,
    repsMin: Int? = null,
    weight: Double? = 60.0,
    policy: ProgressionPolicy = ProgressionPolicy.LINEAR,
    ex: Exercise = LIFT,
    mode: LogMode = LogMode.REPS,
    sec: Int? = null,
    bodyweight: Boolean = false,
    config: ExerciseConfig = ExerciseConfig(),
    inc: Double? = null,
    routineId: Long? = null,
    warmups: Int = 0,
) = Slot(
    exerciseId = ex.id, exercise = ex, routineId = routineId, routineExerciseId = null, mode = mode, sets = sets,
    reps = reps, repsMin = repsMin, sec = sec, minutes = null, speedKmh = null, weight = weight, warmups = warmups, restSec = 90,
    failureAll = false, policy = policy, config = config, bodyweight = bodyweight, assisted = false,
    inc = inc ?: config.inc ?: if (mode == LogMode.TIME) 5.0 else ExerciseKinds.increment(ex.bodyPart),
    deloadFactor = config.deloadFactor ?: Progression.DELOAD_FACTOR,
)

/** Sessions as [weight, reps per set]; null reps means the set was never checked off. */
private fun hist(rows: List<List<Number?>>, target: EntryTarget? = null) = rows.mapIndexed { i, row ->
    val w = row[0]!!.toDouble()
    PastEntry(
        workoutId = i.toLong(), startedAt = i * 86_400_000L, routineId = null,
        target = target ?: EntryTarget(sets = 3, reps = 5, weight = w),
        sets = row.drop(1).map { r -> PastSet(SetType.WORKING, w, r?.toInt() ?: 0, null, null, null, null, false, false, r != null) },
    )
}

private fun r(vararg xs: Number?) = xs.toList()

class LinearProgressionTest {
    private val cfg = slot()

    @Test fun firstSessionHasNoOpinion() {
        val p = Progression.next(cfg, emptyList(), null)
        assertEquals(Prescription.Kind.FIRST, p.kind)
        assertNull(p.weightKg)
    }

    @Test fun addsTheIncrementAfterACleanSession() {
        val p = Progression.next(cfg, hist(listOf(r(60, 5, 5, 5))), null)
        assertEquals(Prescription.Kind.UP, p.kind)
        assertEquals(62.5, p.weightKg)
    }

    @Test fun repeatsAfterAMissOrAnUncheckedSet() {
        assertEquals(Prescription.Kind.HOLD to 60.0, Progression.next(cfg, hist(listOf(r(60, 5, 5, 3))), null).let { it.kind to it.weightKg })
        assertEquals(Prescription.Kind.HOLD to 60.0, Progression.next(cfg, hist(listOf(r(60, 5, 5, null))), null).let { it.kind to it.weightKg })
    }

    @Test fun deloadsAfterThreeMissesOntoALoadableWeight() {
        val p = Progression.next(cfg, hist(listOf(r(60, 5, 5, 3), r(60, 5, 4, 4), r(60, 5, 5, 4))), null)
        assertEquals(Prescription.Kind.DELOAD, p.kind)
        assertEquals(55.0, p.weightKg)
    }

    @Test fun deloadsFromThePrescribedTargetReps() {
        val p = Progression.next(slot(reps = 8), hist(listOf(r(60, 6, 6, 6), r(60, 6, 6, 6), r(60, 6, 6, 6)), EntryTarget(sets = 3, reps = 8, weight = 60.0)), null)
        assertEquals(Prescription.Kind.DELOAD, p.kind)
        assertEquals(8, p.reps)
    }

    @Test fun usesAConfiguredEpleyFactor() {
        val p = Progression.next(slot(config = ExerciseConfig(deloadFactor = 0.8)), hist(listOf(r(60, 4, 4, 4), r(60, 4, 4, 4), r(60, 4, 4, 4)), EntryTarget(sets = 3, reps = 5, weight = 60.0)), null)
        assertEquals(47.5, p.weightKg)
        assertEquals(56.0, Progression.deloadTarget1RM(60.0, 5, 0.8, false))
    }

    @Test fun holdsABelowStepLoadInsteadOfDeloadingUpward() {
        val p = Progression.next(slot(weight = 1.0, inc = 2.5), hist(listOf(r(1, 1, 1, 1), r(1, 1, 1, 1), r(1, 1, 1, 1))), null)
        assertEquals(Prescription.Kind.DELOAD, p.kind)
        assertEquals(1.0, p.weightKg)
        assertTrue("保持" in p.why)
    }

    @Test fun aGoodSessionInBetweenClearsTheStall() {
        assertEquals(Prescription.Kind.HOLD, Progression.next(cfg, hist(listOf(r(60, 5, 5, 3), r(60, 5, 5, 5), r(60, 5, 5, 3))), null).kind)
    }

    @Test fun aDeloadStartsANewStreak() {
        val stalled = listOf(r(60, 4, 4, 4), r(60, 4, 4, 4), r(60, 4, 4, 4))
        val deload = Progression.next(cfg, hist(stalled), null)
        assertEquals(Prescription.Kind.DELOAD, deload.kind)
        val next = Progression.next(cfg, hist(stalled + listOf(r(deload.weightKg!!, 4, 4, 4))), null)
        assertEquals(Prescription.Kind.HOLD, next.kind)
        assertEquals(deload.weightKg, next.weightKg)
    }

    @Test fun neverBelowOneIncrementAndAlwaysLighter() {
        assertEquals(2.5, Progression.next(cfg, hist(listOf(r(2.5, 1, 1, 1), r(2.5, 1, 1, 1), r(2.5, 1, 1, 1))), null).weightKg)
        assertTrue(Progression.next(cfg, hist(listOf(r(5, 1, 1, 1), r(5, 1, 1, 1), r(5, 1, 1, 1))), null).weightKg!! < 5)
    }

    @Test fun heavierStepForLowerBodyAndOverride() {
        assertEquals(105.0, Progression.next(slot(ex = HEAVY, weight = null), hist(listOf(r(100, 5, 5, 5))), null).weightKg)
        assertEquals(61.0, Progression.next(slot(inc = 1.0), hist(listOf(r(60, 5, 5, 5))), null).weightKg)
    }
}

class BodyweightProgressionTest {
    private val cfg = slot(reps = 10, weight = 0.0, bodyweight = true)
    private fun bw(rows: List<List<Number?>>, reps: Int = 10) = hist(rows, EntryTarget(sets = 3, reps = reps))

    @Test fun neverInventsAWeightToDeloadTo() {
        val p = Progression.next(cfg, bw(listOf(r(0, 10, 10, 8), r(0, 10, 10, 9), r(0, 10, 10, 8))), null)
        assertEquals(Prescription.Kind.HOLD, p.kind)
        assertEquals(0.0, p.weightKg)
        assertEquals(10, p.reps)
    }

    @Test fun progressesInRepsAndThenSets() {
        assertEquals(11, Progression.next(cfg, bw(listOf(r(0, 10, 10, 10))), null).reps)
        val ceiling = slot(reps = 10, weight = 0.0, bodyweight = true, config = ExerciseConfig(repsCeiling = 15))
        val climb = Progression.next(ceiling, bw(listOf(r(0, 10, 10, 10))), null)
        assertEquals(11, climb.reps)
        assertNull(climb.sets)
        val add = Progression.next(ceiling, bw(listOf(r(0, 15, 15, 15)), reps = 15), null)
        assertEquals(Prescription.Kind.UP, add.kind)
        assertEquals(4, add.sets)
        assertEquals(10, add.reps)
    }

    @Test fun stopsAddingSetsAtTheCap() {
        val capped = slot(sets = Progression.MAX_BW_SETS, reps = 10, weight = 0.0, bodyweight = true, config = ExerciseConfig(repsCeiling = 15))
        val p = Progression.next(capped, bw(listOf(r(0, 15, 15, 15)), reps = 15), null)
        assertEquals(Prescription.Kind.HOLD, p.kind)
        assertNull(p.sets)
        assertTrue("更难的变式" in p.why)
    }

    @Test fun aBeltedSetFollowsTheNormalPolicy() {
        val p = Progression.next(slot(reps = 10, weight = 0.0, bodyweight = true, config = ExerciseConfig(repsCeiling = 15)), bw(listOf(r(10, 10, 10, 10))), null)
        assertEquals(Prescription.Kind.UP, p.kind)
        assertTrue(p.weightKg!! > 10)
    }

    @Test fun aUnilateralTotalStepsByTwo() {
        val at16 = bw(listOf(r(0, 16, 16, 16)), reps = 16)
        assertEquals(18, Progression.next(slot(reps = 16, weight = 0.0, bodyweight = true, config = ExerciseConfig(perSide = true)), at16, null).reps)
        assertEquals(17, Progression.next(slot(reps = 16, weight = 0.0, bodyweight = true), at16, null).reps)
    }

    @Test fun aLoadedLiftLoggedAtZeroAsksForTheWeight() {
        val p = Progression.next(slot(weight = 50.0), hist(listOf(r(0, 5, 5, 5))), null)
        assertEquals(Prescription.Kind.HOLD, p.kind)
        assertEquals(50.0, p.weightKg)
    }
}

class GreyskullTest {
    private val cfg = slot(policy = ProgressionPolicy.GREYSKULL)

    @Test fun advancesAndDoubleJumps() {
        assertEquals(62.5, Progression.next(cfg, hist(listOf(r(60, 5, 5, 5))), null).weightKg)
        val p = Progression.next(cfg, hist(listOf(r(60, 5, 5, 10))), null)
        assertEquals(65.0, p.weightKg)
        assertTrue("两倍" in p.why)
    }

    @Test fun resetsOnTheFirstFailureFromTheReducedWeight() {
        assertEquals(Prescription.Kind.DELOAD to 55.0, Progression.next(cfg, hist(listOf(r(60, 5, 5, 3))), null).let { it.kind to it.weightKg })
        assertEquals(50.0, Progression.next(cfg, hist(listOf(r(60, 5, 5, 3), r(55, 5, 5, 2))), null).weightKg)
    }
}

class DoubleProgressionTest {
    private val cfg = slot(reps = 12, repsMin = 8, weight = 40.0, policy = ProgressionPolicy.DOUBLE)
    private val t = EntryTarget(sets = 3, reps = 12)

    @Test fun addsWeightAtTheTopAndDropsToTheBottom() {
        val p = Progression.next(cfg, hist(listOf(r(40, 12, 12, 12)), t), null)
        assertEquals(Prescription.Kind.UP, p.kind)
        assertEquals(42.5, p.weightKg)
        assertEquals(8, p.reps)
    }

    @Test fun matchingALowerRecordedTargetIsNotTheTop() {
        val p = Progression.next(cfg, hist(listOf(r(40, 8, 8, 8)), EntryTarget(sets = 3, reps = 8, weight = 40.0)), null)
        assertNotEquals(Prescription.Kind.UP, p.kind)
        assertEquals(40.0, p.weightKg)
    }

    @Test fun asksForOneMoreRepInsideTheRange() {
        val p = Progression.next(cfg, hist(listOf(r(40, 10, 9, 9)), t), null)
        assertEquals(Prescription.Kind.HOLD, p.kind)
        assertEquals(10, p.reps)
        assertTrue(Progression.next(cfg, hist(listOf(r(40, 12, 12, 11)), t), null).reps!! <= 12)
    }

    @Test fun deloadsAfterStallsToTheClosestEpleyCandidate() {
        val p = Progression.next(cfg, hist(listOf(r(40, 9, 9, 9), r(40, 9, 9, 9), r(40, 9, 9, 9)), t), null)
        assertEquals(Prescription.Kind.DELOAD, p.kind)
        assertEquals(8, p.reps)
        assertEquals(40.0, p.weightKg)
    }

    @Test fun climbsAWideRangeWithoutDeloading() {
        val rows = mutableListOf<List<Number?>>()
        var weight = 40.0
        var reps = 8
        var p: Prescription? = null
        repeat(5) {
            rows += r(weight, reps, reps, reps)
            p = Progression.next(cfg, hist(rows, t), null)
            assertNotEquals(Prescription.Kind.DELOAD, p!!.kind)
            weight = p!!.weightKg ?: weight
            reps = p!!.reps ?: reps
        }
        assertEquals(Prescription.Kind.UP, p!!.kind)
        assertTrue(p!!.weightKg!! > 40)
        assertEquals(8, p!!.reps)
    }

    @Test fun keepsASmallLoadAndLowersReps() {
        val small = slot(reps = 8, repsMin = 4, weight = 5.0, inc = 2.5, policy = ProgressionPolicy.DOUBLE)
        val p = Progression.next(small, hist(listOf(r(5, 6, 6, 6), r(5, 6, 6, 6), r(5, 6, 6, 6)), EntryTarget(sets = 3, reps = 8, weight = 5.0)), null)
        assertEquals(Prescription.Kind.DELOAD, p.kind)
        assertEquals(5.0, p.weightKg)
        assertEquals(4, p.reps)
    }

    @Test fun perSideEpleyReturnsAnEvenTotal() {
        val perSide = slot(reps = 8, repsMin = 8, weight = 40.0, policy = ProgressionPolicy.DOUBLE, config = ExerciseConfig(perSide = true))
        val p = Progression.next(perSide, hist(listOf(r(60, 6, 6, 6), r(60, 6, 6, 6), r(60, 6, 6, 6)), EntryTarget(sets = 3, reps = 8, weight = 60.0, perSide = true)), null)
        assertEquals(Prescription.Kind.DELOAD, p.kind)
        assertEquals(0, p.reps!! % 2)
    }

    @Test fun rangeNormalisation() {
        assertEquals(Progression.RepRange(12, 8), Progression.normalizeRepRange(12, 8))
        assertEquals(Progression.RepRange(10, 8), Progression.normalizeRepRange(10, null))
        assertEquals(Progression.RepRange(14, 8), Progression.normalizeRepRange(13, 7, 2))
        assertEquals(Progression.RepRange(9, 8), Progression.normalizeRepRange(8, 8))
    }
}

class TimedProgressionTest {
    private val cfg = slot(mode = LogMode.TIME, sets = 2, reps = null, sec = 45, weight = null, policy = ProgressionPolicy.TIME)
    private fun timed(rows: List<List<Int>>) = rows.mapIndexed { i, row ->
        PastEntry(i.toLong(), i * 86_400_000L, null, EntryTarget(mode = LogMode.TIME, sets = 2, sec = 45), row.map { PastSet(SetType.WORKING, 0.0, null, it, null, null, null, false, false, true) })
    }

    @Test fun addsHoldsAndBacksOff() {
        val up = Progression.next(cfg, timed(listOf(listOf(45, 45))), null)
        assertEquals(Prescription.Kind.UP to 50, up.kind to up.sec)
        assertNull(up.weightKg)
        assertEquals(Prescription.Kind.HOLD to 45, Progression.next(cfg, timed(listOf(listOf(45, 38))), null).let { it.kind to it.sec })
        assertEquals(Prescription.Kind.DELOAD to 40, Progression.next(cfg, timed(listOf(listOf(45, 30), listOf(45, 32), listOf(45, 31))), null).let { it.kind to it.sec })
    }

    @Test fun ignoresRepsHistoryAfterSwitchingToTime() {
        assertEquals(Prescription.Kind.FIRST, Progression.next(cfg, hist(listOf(r(60, 5, 5, 5))), null).kind)
    }
}

class StallAndPlanTest {
    private fun miss(w: Double, low: Int) = SessionRead(LogMode.REPS, null, null, null, 12, listOf(low, low, low), emptyList(), w, false)

    @Test fun progressAgainstTheBestOfTheRun() {
        assertEquals(3, Progression.stallCount(listOf(miss(40.0, 8), miss(40.0, 9), miss(40.0, 8), miss(40.0, 9), miss(40.0, 8)), ProgressionPolicy.DOUBLE))
        assertEquals(0, Progression.stallCount(listOf(miss(40.0, 9), miss(40.0, 9), miss(40.0, 9), miss(40.0, 10)), ProgressionPolicy.DOUBLE))
    }

    @Test fun anEditedPlanRestartsFromItsOwnTarget() {
        val planned = PlanStamp(sets = 3, reps = 5, weight = 100.0)
        val past = hist(listOf(r(100, 5, 5, 5))).map { it.copy(target = it.target!!.copy(planned = planned)) }
        val edited = slot(reps = 10, weight = 70.0)
        val p = Progression.next(edited, past, null)
        assertEquals(Prescription.Kind.HOLD, p.kind)
        assertEquals(70.0, p.weightKg)
        assertTrue("计划已更改" in p.why)
    }

    @Test fun excludedSessionsAreNeitherBaselineNorLastTime() {
        val past = hist(listOf(r(60, 5, 5, 5), r(40, 5, 5, 5))).let { listOf(it[0], it[1].copy(excluded = true)) }
        assertEquals(62.5, Progression.next(slot(), past, null).weightKg)
        assertEquals(60.0, SetPlan.lastEntry(past, null)!!.first().weight)
    }

    @Test fun eachRoutineProgressesFromItsOwnSessions() {
        val heavy = hist(listOf(r(100, 5, 5, 5))).map { it.copy(routineId = 1, target = it.target!!.copy(routineId = 1)) }
        val light = hist(listOf(r(70, 5, 5, 5))).map { it.copy(routineId = 2, target = it.target!!.copy(routineId = 2), startedAt = 999_999_999) }
        assertEquals(102.5, Progression.next(slot(routineId = 1, weight = null), heavy + light, null).weightKg)
        assertEquals(72.5, Progression.next(slot(routineId = 2, weight = null), heavy + light, null).weightKg)
    }
}

class OwnedDumbbellsTest {
    private val owned = listOf(10.0, 12.0, 14.0, 16.0, 20.0)

    @Test fun raisesToTheNextBellAndHoldsAtTheTop() {
        val cfg = slot(ex = BELL, weight = null, reps = 10)
        assertEquals(16.0, Progression.next(cfg, hist(listOf(r(14, 10, 10, 10)), EntryTarget(sets = 3, reps = 10)), owned).weightKg)
        val top = Progression.next(cfg, hist(listOf(r(20, 10, 10, 10)), EntryTarget(sets = 3, reps = 10)), owned)
        assertEquals(Prescription.Kind.HOLD to 20.0, top.kind to top.weightKg)
        assertTrue("最重的哑铃" in top.why)
    }

    @Test fun inventoryHelpers() {
        assertEquals(14.0, Equipment.ownedFloor(owned, 15.0))
        assertEquals(12.0, Equipment.ownedDeload(owned, 14.0, 0.9))
        assertEquals(listOf(12.0, 14.0), Equipment.ownedAround(13.0, owned, 16.0, true))
    }
}

class TripleProgressionTest {
    private val cfg = slot(sets = 3, reps = 12, repsMin = 8, weight = 60.0, inc = 2.5, policy = ProgressionPolicy.TRIPLE, config = ExerciseConfig(setsMax = 5), routineId = 7)

    /** One session the way the app runs it: built from the plan, every set lifted as asked (or by [lift]). */
    private fun train(history: List<PastEntry>, lift: (Int, Int) -> Int = { aim, _ -> aim }): Pair<List<PastEntry>, List<Int>> {
        val built = SetPlan.build(cfg, history, TrainingSettings())
        val work = built.units.filter { !it.first().warmup }.map { it.first() }
        val aims = work.map { it.reps ?: 0 }
        val entry = PastEntry(history.size.toLong(), history.size * 86_400_000L, 7, built.target,
            work.mapIndexed { k, row -> PastSet(SetType.WORKING, row.weight, lift(row.reps ?: 0, k), null, null, null, null, false, false, true) })
        return (history + entry) to aims.also { require(work.all { it.weight != null }) }
    }

    @Test fun aFullCycleRepsThenSetsThenLoad() {
        var h = emptyList<PastEntry>()
        val seen = mutableListOf<String>()
        repeat(20) {
            val built = SetPlan.build(cfg, h, TrainingSettings())
            val w = built.units.first { !it.first().warmup }.first().weight
            val (next, aims) = train(h)
            seen += "${app.kilo.domain.NumberText.oneDecimalTrim(w!!)}:${aims.joinToString(",")}"
            h = next
        }
        assertEquals(listOf("60:8,8,8", "60:9,9,9", "60:10,10,10", "60:11,11,11", "60:12,12,12"), seen.subList(0, 5))
        assertEquals(listOf("60:12,12,12,8", "60:12,12,12,9", "60:12,12,12,10", "60:12,12,12,11", "60:12,12,12,12"), seen.subList(5, 10))
        assertEquals(listOf("60:12,12,12,12,8", "60:12,12,12,12,9", "60:12,12,12,12,10", "60:12,12,12,12,11", "60:12,12,12,12,12"), seen.subList(10, 15))
        assertEquals("62.5:8,8,8", seen[15])
    }

    @Test fun repsBeyondTheAimAddTheNextSet() {
        val (h, _) = train(emptyList()) { _, _ -> 12 }
        val p = Progression.next(cfg, h, null)
        assertEquals(Prescription.Kind.UP, p.kind)
        assertEquals(listOf(12, 12, 12, 8), p.rowReps)
        assertEquals(60.0, p.weightKg)
    }
}

class SetPlanTest {
    @Test fun warmupsCloseHalfTheGapNeverUnderTheBar() {
        val built = SetPlan.build(slot(weight = 100.0, warmups = 3, policy = ProgressionPolicy.OFF), emptyList(), TrainingSettings())
        val warm = built.units.filter { it.first().warmup }.map { it.first().weight }
        assertEquals(listOf(50.0, 75.0, 87.5), warm)
        val light = SetPlan.build(slot(weight = 30.0, warmups = 2, policy = ProgressionPolicy.OFF), emptyList(), TrainingSettings())
        assertTrue(light.units.filter { it.first().warmup }.all { (it.first().weight ?: 0.0) >= 20.0 })
    }

    @Test fun backoffSetsStepDownFromTheTopSet() {
        val built = SetPlan.build(slot(sets = 3, weight = 26.0, inc = 2.0, policy = ProgressionPolicy.OFF, config = ExerciseConfig(backoff = true)), emptyList(), TrainingSettings())
        assertEquals(listOf(26.0, 24.0, 22.0), built.units.map { it.first().weight })
        assertEquals(listOf(26.0, 24.0, 22.0), Backoff.weights(26.0, 3, 2.0))
    }

    @Test fun dropSetsAndRestPause() {
        val drop = SetPlan.build(slot(weight = 100.0, policy = ProgressionPolicy.OFF, config = ExerciseConfig(intensifier = Intensifier(Intensifier.Type.DROPSET, count = 2, pct = 20))), emptyList(), TrainingSettings())
        assertEquals(listOf(80.0, 65.0), drop.units.first().first().drops.map { it.w })
        assertEquals(listOf(6, 3, 2, 1), SetPlan.splitBurstReps(12))
        val rp = SetPlan.build(slot(reps = 8, weight = 60.0, policy = ProgressionPolicy.OFF, config = ExerciseConfig(intensifier = Intensifier(Intensifier.Type.RESTPAUSE, totalReps = 12, restSec = 15))), emptyList(), TrainingSettings())
        assertEquals(2, rp.units.size)
        assertEquals(SetType.WARMUP, rp.units[0].first().type)
        assertEquals(12, rp.units[1].first().reps)
        assertEquals(listOf(6, 3, 2, 1), rp.units[1].first().clusters.map { it.r })
    }

    @Test fun perSideSetsSplitIntoLeftAndRight() {
        val built = SetPlan.build(slot(reps = 16, weight = 20.0, policy = ProgressionPolicy.OFF, config = ExerciseConfig(perSide = true)), emptyList(), TrainingSettings())
        assertTrue(built.units.all { u -> u.map { it.side } == listOf(Side.L, Side.R) && u.all { it.reps == 8 } })
    }

    @Test fun pyramidSetsOwnEachSetAndAreNotProgressed() {
        val s = Slot.of(
            RoutineExercise(1, 1, 0, "0025", 4, 0, null, 12, false, 40.0, 90, ProgressionPolicy.LINEAR, ExerciseConfig(pyramid = listOf(12, 8, 6, ExerciseConfig.PYRAMID_MAX))),
            LIFT, null,
        )
        assertEquals(ProgressionPolicy.OFF, s.policy)
        val built = SetPlan.build(s, emptyList(), TrainingSettings())
        assertEquals(listOf(12, 8, 6), built.units.take(3).map { it.first().reps })
        assertTrue(built.units[3].first().isMax)
    }

    @Test fun lastSetToFailureMarksOnlyTheLastWorkSet() {
        val built = SetPlan.build(slot(warmups = 1, policy = ProgressionPolicy.OFF, config = ExerciseConfig(lastToFailure = true)), emptyList(), TrainingSettings())
        assertEquals(listOf(false, false, false, true), built.units.map { it.first().failure })
    }
}

class PlatesTest {
    private val inv = Equipment.inventory(TrainingSettings())

    @Test fun loadsABarHeaviestFirst() {
        val load = Equipment.rowLoad(LoadKind.PAIRS, 100.0, 20.0, inv)!!
        assertEquals(40.0, load.perSide)
        assertEquals(listOf(25.0, 15.0), load.plates)
        assertEquals(0.0, load.missing)
        assertTrue(Equipment.rowLoad(LoadKind.PAIRS, 20.0, 20.0, inv)!!.barOnly)
    }

    @Test fun findsAnExactLoadGreedyMissesAndReportsWhatIsMissing() {
        val home = listOf(Equipment.Plate(10.0, 1), Equipment.Plate(5.0, 1), Equipment.Plate(2.5, 2))
        assertEquals(listOf(5.0, 2.5, 2.5), Equipment.plateStack(10.0, listOf(Equipment.Plate(5.0, 1), Equipment.Plate(2.5, 2))).plates)
        val short = Equipment.plateStack(25.0, home)
        assertEquals(5.0, short.missing)
    }
}

class EffortTest {
    @Test fun scalesAndBands() {
        assertEquals(8.0, Effort.toScale(EffortScale.RPE, 2.0))
        assertEquals(0.0, Effort.rirOf(null, null, failure = true))
        assertEquals(Effort.Band.ONE, Effort.band(1.5))
        assertEquals(Effort.Band.EASY, Effort.band(6.0))
    }
}
