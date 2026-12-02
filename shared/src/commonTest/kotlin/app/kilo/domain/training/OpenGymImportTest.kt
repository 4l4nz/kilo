package app.kilo.domain.training

import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val BACKUP = """
{
  "unit": "kg", "restSec": 120, "restPauseSec": 20, "effort": "rpe", "startFrom": "last", "timerFlash": true,
  "customEx": [{ "id": "c_abc", "n": "Landmine row", "bp": "back", "eq": "barbell", "tg": "lats", "sm": ["biceps"], "custom": true }],
  "routines": [
    { "id": "r1", "name": "Push Day", "prog": "double", "ex": [
      { "id": "0025", "sets": 3, "reps": 12, "repsMin": 8, "weight": 60, "prog": "double", "warmupSets": 2, "restSec": 150, "inc": 2.5 },
      { "id": "0251", "sets": 3, "reps": 10, "weight": 0, "bodyweight": true, "repsMax": 15 },
      { "id": "0334", "sets": 4, "reps": 12, "pyramid": [12, 10, 8, "max"], "pyramidRest": [60, 60, 90, 0] },
      { "id": "0047", "sets": 3, "reps": 10, "intensifier": { "type": "dropset", "count": 2, "pct": 20 }, "sg": "g1", "sgName": "Chest pair", "sgRest": 120 },
      { "id": "0463", "mode": "time", "sets": 3, "sec": 45, "prog": "time" }
    ]},
    { "id": "r2", "name": "Legs", "ex": [
      { "id": "0043", "sets": 3, "reps": 8, "repsMin": 6, "setsMax": 5, "prog": "triple", "side": false },
      { "id": "0685", "sets": 1, "min": 20, "speed": 9.5 },
      { "id": "c_abc", "sets": 3, "reps": 10, "side": true }
    ]}
  ],
  "week": { "1": "r1", "0": ["r2"] },
  "dayPlan": { "2026-11-25": "rest", "2026-11-26": "r2" },
  "dayNotes": { "2026-11-24": { "tag": "sick", "text": "flu" } },
  "workouts": [
    { "id": "w1", "d": "2026-11-16", "start": 1795320000000, "end": 1795323600000, "routineId": "r1", "name": "Push Day", "bw": 80,
      "entries": [
        { "id": "0025", "rid": "r1", "target": { "sets": 3, "reps": 12, "repsMin": 8, "weight": 60, "prog": "double" },
          "planned": { "sets": 3, "reps": 12, "repsMin": 8, "weight": 60 },
          "sets": [
            { "w": 30, "r": 12, "done": true, "phase": "warmup" },
            { "w": 45, "r": 8, "done": true, "warmup": true },
            { "w": 60, "r": 12, "done": true, "rpe": 8 },
            { "w": 60, "r": 12, "done": true, "rir": 1 },
            { "w": 60, "r": 12, "done": true, "failure": true, "type": "dropset", "drops": [{ "w": 47.5, "r": 8 }] }
          ] },
        { "id": "c_abc", "sets": [
            { "sides": { "L": { "w": 20, "r": 10, "done": true }, "R": { "w": 22.5, "r": 9, "done": true } } }
          ] },
        { "id": "0463", "target": { "mode": "time", "sets": 2, "sec": 45 }, "sets": [
            { "sec": 45, "w": 0, "done": true }, { "sec": 40, "w": 0, "done": true }
          ] },
        { "id": "0685", "sets": [{ "min": 20, "speed": 9.5, "incline": 2, "done": true }] },
        { "id": "0004", "sets": [{ "w": 10, "r": 10, "done": true, "type": "restpause", "clusters": [{ "r": 5, "restSec": 15 }, { "r": 3, "restSec": 15 }] }] }
      ] },
    { "d": "2026-11-18", "routineId": "r2", "excludeFromProgression": true, "entries": [] }
  ],
  "bodyweight": [{ "d": "2026-11-16", "w": 80.4, "t": 1795300000000 }, { "d": "2026-11-18", "w": 80.1 }],
  "measurements": [{ "d": "2026-11-16", "bodyFat": 18.5, "waist": 84 }],
  "plates": { "kg": { "20": 2, "10": 2, "5": 2, "_ts": 1 } },
  "dumbbells": { "kg": { "weights": [10, 12, 14], "_ts": 1 } },
  "barWeights": { "0025": 15 },
  "loadKind": { "0739": { "kind": "single", "_ts": 1 } },
  "dbLoad": { "0289": { "mode": "each", "_ts": 1 } },
  "favEx": ["0025", "c_abc"],
  "exNotes": { "0025": "seat 4" },
  "equipFilterOn": true, "activeEquipId": "home",
  "equipProfiles": [{ "id": "home", "name": "Home", "equipment": ["dumbbell", "barbell", "body weight"] }]
}
"""

class OpenGymParseTest {
    private val b = OpenGymBackup.parse(BACKUP)

    @Test fun readsTheWholeBackup() {
        assertEquals(1, b.customs.size)
        assertEquals(2, b.routines.size)
        assertEquals(2, b.workouts.size)
        assertEquals(2, b.weighIns.size)
        assertEquals(mapOf(1 to "r1", 7 to "r2"), b.week)
        assertNull(b.rotation)
        assertEquals("rest", b.dayPlans[LocalDate(2026, 11, 25)])
        assertEquals("生病 · flu", b.dayNotes[LocalDate(2026, 11, 24)])
        assertEquals(18.5, b.bodyFat[LocalDate(2026, 11, 16)])
        assertEquals("w1", b.workouts[0].key)
        assertEquals("2026-11-18|", b.workouts[1].key)
        assertTrue(b.workouts[1].noProg)
    }

    @Test fun readsSlotSettings() {
        val push = b.routines[0]
        assertEquals(ProgressionPolicy.DOUBLE, push.policy)
        val bench = push.slots[0]
        assertEquals(12 to 8, bench.reps to bench.repsMin)
        assertEquals(2, bench.warmups)
        assertEquals(150, bench.restSec)
        assertEquals(15, push.slots[1].config.repsCeiling)
        assertEquals(true, push.slots[1].config.bodyweight)
        assertEquals(listOf(12, 10, 8, ExerciseConfig.PYRAMID_MAX), push.slots[2].config.pyramid)
        assertEquals(4, push.slots[2].sets)
        assertEquals(Intensifier.Type.DROPSET, push.slots[3].config.intensifier?.type)
        assertEquals("g1", push.slots[3].config.superset)
        assertEquals(LogMode.TIME, push.slots[4].modeHint)
        assertEquals(ProgressionPolicy.TIME, push.slots[4].policy)
        val legs = b.routines[1]
        assertEquals(5, legs.slots[0].config.setsMax)
        assertEquals(9.5, legs.slots[1].speedKmh)
        assertTrue(legs.slots[2].config.perSide)
        assertEquals(ProgressionPolicy.ROUTINE, legs.slots[2].policy)
    }

    @Test fun readsLoggedSets() {
        val sets = b.workouts[0].entries[0].sets
        assertEquals(listOf(true, true, false, false, false), sets.map { it.warmup })
        assertEquals(8.0, sets[2].rpe)
        assertEquals(1.0, sets[3].rir)
        assertTrue(sets[4].failure)
        assertEquals(SetType.DROP, sets[4].type)
        assertEquals(listOf(47.5), sets[4].drops.map { it.w })
        val sides = b.workouts[0].entries[1].sets
        assertEquals(listOf(Side.L, Side.R), sides.map { it.side })
        assertEquals(listOf(20.0, 22.5), sides.map { it.weightKg })
        val plank = b.workouts[0].entries[2].sets
        assertEquals(listOf(45, 40), plank.map { it.sec })
        val run = b.workouts[0].entries[3].sets.single()
        assertEquals(1200, run.sec)
        assertEquals(9.5, run.speedKmh)
        assertEquals(2.0, run.incline)
        val rp = b.workouts[0].entries[4].sets.single()
        assertEquals(SetType.RESTPAUSE, rp.type)
        assertEquals(listOf(5, 3), rp.clusters.map { it.r })
    }

    @Test fun readsSettingsAndGear() {
        val s = b.settings
        assertEquals(120, s.restSec)
        assertEquals(EffortScale.RPE, s.effort)
        assertEquals(true, s.startFromLast)
        assertEquals(true, s.flash)
        assertEquals(mapOf("20" to 2, "10" to 2, "5" to 2), s.plates)
        assertEquals(listOf(10.0, 12.0, 14.0), s.dumbbells)
        assertEquals(15.0, s.barWeights["0025"])
        assertEquals(LoadKind.SINGLE, s.loadKinds["0739"])
        assertEquals(DbLoad.EACH, s.dbLoads["0289"])
        assertEquals(listOf("0025", "c_abc"), s.favourites)
        assertEquals(setOf(EquipmentGroup.DUMBBELL, EquipmentGroup.BARBELL), s.equipment)
    }

    @Test fun convertsPoundsToKilograms() {
        val lb = OpenGymBackup.parse("""{"unit":"lb","workouts":[{"id":"x","d":"2026-01-01","entries":[{"id":"0025","sets":[{"w":135,"r":5,"done":true,"sides":null}]}]}],"bodyweight":[{"d":"2026-01-01","w":180}]}""")
        assertEquals(61.235, lb.workouts[0].entries[0].sets[0].weightKg)
        assertEquals(81.647, lb.weighIns[0].kg)
    }

    @Test fun readsARotationAndRejectsOtherFiles() {
        val rot = OpenGymBackup.parse("""{"routines":[{"id":"a","name":"A","ex":[]},{"id":"b","name":"B","ex":[]}],"scheduleMode":"rotation","rotation":{"id":"x","sequence":["b","a"],"label":"AB"}}""")
        assertEquals(listOf("b", "a"), rot.rotation)
        assertEquals("AB", rot.rotationLabel)
        assertFailsWith<OpenGymBackup.NotABackup> { OpenGymBackup.parse("""{"hello":1}""") }
        assertFailsWith<OpenGymBackup.NotABackup> { OpenGymBackup.parse("not json") }
    }
}

class OpenGymMappingTest {
    private val b = OpenGymBackup.parse(BACKUP)

    @Test fun slotsBecomeRoutineExercises() {
        val bench = OpenGymMapping.routineExercise(b.routines[0].slots[0], "0025", LogMode.REPS, LogMode.REPS)
        assertEquals(8 to 12, bench.repsMin to bench.repsMax)
        assertEquals(60.0, bench.weightKg)
        assertEquals(ProgressionPolicy.DOUBLE, bench.progression)
        assertNull(bench.config.mode)
        val plank = OpenGymMapping.routineExercise(b.routines[0].slots[4], "0463", LogMode.TIME, LogMode.TIME)
        assertEquals(45, plank.repsMin)
        val run = OpenGymMapping.routineExercise(b.routines[1].slots[1], "0685", LogMode.CARDIO, LogMode.CARDIO)
        assertEquals(20, run.repsMin)
        assertEquals(9.5, run.config.speedKmh)
        // A hold logged as reps in openGym stays reps in Kilo, said explicitly.
        val repsPlank = OpenGymMapping.routineExercise(b.routines[0].slots[0].copy(modeHint = null), "0463", LogMode.REPS, LogMode.TIME)
        assertEquals(LogMode.REPS, repsPlank.config.mode)
    }

    @Test fun modesFollowOpenGymsRule() {
        assertEquals(LogMode.CARDIO, OpenGymMapping.mode(null, "cardio"))
        assertEquals(LogMode.REPS, OpenGymMapping.mode(null, "waist"))
        assertEquals(LogMode.TIME, OpenGymMapping.mode(LogMode.TIME, "waist"))
    }

    @Test fun importedHistoryContinuesTheProgression() {
        val entry = b.workouts[0].entries[0]
        val target = OpenGymMapping.entryTarget(entry, LogMode.REPS, false, 1)!!
        assertEquals(PlanStamp(3, 12, 8, null, null, 60.0), target.planned)
        val past = PastEntry(1, 0, 1, target, entry.sets.map { PastSet(it.type, it.weightKg, it.reps, it.sec, it.speedKmh, it.incline, it.side, it.isMax, it.failure, it.done) })
        val slot = Slot.of(OpenGymMapping.routineExercise(b.routines[0].slots[0], "0025", LogMode.REPS, LogMode.REPS, routineId = 1), null, null)
        val p = Progression.next(slot, listOf(past), null)
        // Every work set at the top of 8–12: the weight goes up and the reps start again at the bottom.
        assertEquals(Prescription.Kind.UP, p.kind)
        assertEquals(62.5, p.weightKg)
        assertEquals(8, p.reps)
    }

    @Test fun customExercisesKeepHowTheyAreLogged() {
        assertEquals(RecordType.WEIGHT_REPS, OpenGymMapping.customType(b.customs[0]))
        assertEquals(RecordType.DISTANCE, OpenGymMapping.customType(b.customs[0].copy(bodyPart = "cardio")))
        assertEquals(RecordType.REPS, OpenGymMapping.customType(b.customs[0].copy(equipment = "body weight")))
    }
}
