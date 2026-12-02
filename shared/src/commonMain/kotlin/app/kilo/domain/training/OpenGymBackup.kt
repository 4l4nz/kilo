package app.kilo.domain.training

import app.kilo.i18n.tr
import kotlinx.datetime.LocalDate
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlin.math.round
import kotlin.math.roundToInt

/** A planned exercise as openGym stores it (`routine.ex[]` or an entry's `target`), in kg. */
data class OgSlot(
    val exerciseId: String,
    /** openGym's explicit mode; null means "reps, or cardio for a cardio exercise". */
    val modeHint: LogMode?,
    val sets: Int,
    val reps: Int?,
    val repsMin: Int?,
    val sec: Int?,
    val minutes: Int?,
    val speedKmh: Double?,
    val weightKg: Double?,
    val warmups: Int,
    val restSec: Int,
    val policy: ProgressionPolicy,
    val config: ExerciseConfig,
)

data class OgRoutine(val id: String, val name: String, val policy: ProgressionPolicy, val deload: Boolean, val slots: List<OgSlot>)

data class OgSet(
    val warmup: Boolean,
    val type: SetType,
    val weightKg: Double?,
    val reps: Int?,
    val sec: Int?,
    val speedKmh: Double?,
    val incline: Double?,
    val side: Side?,
    val isMax: Boolean,
    val failure: Boolean,
    val drops: List<Drop>,
    val clusters: List<Burst>,
    val rir: Double?,
    val rpe: Double?,
    val done: Boolean,
    val doneAt: Long?,
    val note: String?,
)

data class OgEntry(
    val exerciseId: String,
    val routineId: String?,
    val superset: String?,
    val supersetName: String?,
    val supersetRest: Int?,
    val target: OgSlot?,
    val rowReps: List<Int>?,
    val backoffStep: Double?,
    val dbLoad: DbLoad?,
    val planned: PlanStamp?,
    val note: String?,
    val notePin: Boolean,
    val noProg: Boolean,
    val sets: List<OgSet>,
)

data class OgWorkout(
    /** Stable key for "already imported": openGym's id, or day|start for one saved before ids. */
    val key: String,
    val day: LocalDate?,
    val start: Long?,
    val end: Long?,
    val routineId: String?,
    val name: String?,
    val note: String?,
    val noProg: Boolean,
    val bodyweightKg: Double?,
    val entries: List<OgEntry>,
)

data class OgWeighIn(val key: String, val day: LocalDate?, val at: Long?, val kg: Double)

data class OgCustom(
    val id: String,
    val name: String,
    val bodyPart: String,
    val equipment: String,
    val target: String,
    val secondary: List<String>,
    val desc: String?,
    val modeHint: LogMode?,
)

/** Preferences and gear from the backup, in Kilo's terms. */
data class OgSettings(
    val restSec: Int?,
    val restPauseSec: Int?,
    val effort: EffortScale?,
    val startFromLast: Boolean?,
    val sound: Boolean?,
    val flash: Boolean?,
    val keepTiming: Boolean?,
    val collapseDone: Boolean?,
    val plates: Map<String, Int>,
    val dumbbells: List<Double>,
    val barWeights: Map<String, Double>,
    val loadKinds: Map<String, LoadKind>,
    val dbLoads: Map<String, DbLoad>,
    val favourites: List<String>,
    val exerciseNotes: Map<String, String>,
    val equipment: Set<EquipmentGroup>,
)

data class OgBackup(
    val poundUnit: Boolean,
    val customs: List<OgCustom>,
    val routines: List<OgRoutine>,
    /** Rotation order (routine ids) when the plan is a rotation; null for a weekly plan. */
    val rotation: List<String>?,
    val rotationLabel: String?,
    /** ISO weekday (1 = Monday) → routine id. */
    val week: Map<Int, String>,
    /** A date's routine id, or "rest". */
    val dayPlans: Map<LocalDate, String>,
    val dayNotes: Map<LocalDate, String>,
    val workouts: List<OgWorkout>,
    val weighIns: List<OgWeighIn>,
    val bodyFat: Map<LocalDate, Double>,
    val settings: OgSettings,
)

/** Reads openGym's "Export backup (JSON)" file: its whole state, every field optional and loosely typed. */
object OpenGymBackup {
    const val LB_TO_KG = 0.45359237
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    class NotABackup(message: String) : Exception(message)

    fun parse(text: String): OgBackup {
        val root = runCatching { json.parseToJsonElement(text) }.getOrNull() as? JsonObject
            ?: throw NotABackup(tr("不是 JSON 文件", "Not a JSON file"))
        if (root["workouts"] !is JsonArray && root["routines"] !is JsonArray && root["bodyweight"] !is JsonArray) {
            throw NotABackup(tr("不是 openGym 备份", "Not an openGym backup"))
        }
        val lb = root.str("unit") == "lb"
        val f = if (lb) LB_TO_KG else 1.0
        fun kg(v: Double?) = v?.let { round(it * f * 1000) / 1000 }

        val customs = root.arr("customEx").objects().mapNotNull { c ->
            val id = c.str("id") ?: return@mapNotNull null
            OgCustom(
                id = id,
                name = c.str("n")?.trim().orEmpty().ifEmpty { tr("自定义动作", "Custom exercise") },
                bodyPart = c.str("bp").orEmpty(),
                equipment = c.str("eq").orEmpty(),
                target = c.str("tg").orEmpty(),
                secondary = c.arr("sm").strings(),
                desc = c.str("desc"),
                modeHint = mode(c.str("mode")),
            )
        }

        val routines = root.arr("routines").objects().mapNotNull { r ->
            val id = r.str("id") ?: return@mapNotNull null
            OgRoutine(
                id = id,
                name = r.str("name")?.trim().orEmpty().ifEmpty { tr("训练日", "Training day") },
                policy = policy(r.str("prog")) ?: ProgressionPolicy.LINEAR,
                deload = r.bool("excludeFromProgression") == true,
                slots = r.arr("ex").objects().mapNotNull { slot(it, f) },
            )
        }

        val routineIds = routines.map { it.id }.toSet()
        val rotationSeq = root.obj("rotation")?.arr("sequence").strings().filter { it in routineIds }.distinct()
        val queueIds = root.obj("queue")?.arr("ids").strings().filter { it in routineIds }.distinct()
        val rotationMode = root.str("scheduleMode") == "rotation" || queueIds.isNotEmpty()
        val rotation = if (rotationMode) rotationSeq.ifEmpty { queueIds }.ifEmpty { routines.map { it.id } } else null

        // openGym's week is keyed by JS getDay(): 0 = Sunday … 6 = Saturday; a day may hold several routines.
        val week = root.obj("week")?.entries.orEmpty().mapNotNull { (k, v) ->
            val jsDay = k.toIntOrNull() ?: return@mapNotNull null
            val id = when (v) {
                is JsonArray -> v.strings().firstOrNull { it in routineIds }
                is JsonPrimitive -> v.contentOrNull()?.takeIf { it in routineIds }
                else -> null
            } ?: return@mapNotNull null
            (if (jsDay == 0) 7 else jsDay) to id
        }.toMap()

        val dayPlans = root.obj("dayPlan")?.entries.orEmpty().mapNotNull { (iso, v) ->
            val day = date(iso) ?: return@mapNotNull null
            val value = (v as? JsonPrimitive)?.contentOrNull() ?: return@mapNotNull null
            if (value != "rest" && value !in routineIds) return@mapNotNull null
            day to value
        }.toMap()

        val dayNotes = root.obj("dayNotes")?.entries.orEmpty().mapNotNull { (iso, v) ->
            val day = date(iso) ?: return@mapNotNull null
            val o = v as? JsonObject ?: return@mapNotNull null
            val tag = when (o.str("tag")) {
                "sick" -> tr("生病", "Sick")
                "travel" -> tr("出行", "Travel")
                "rest" -> tr("休息日", "Rest day")
                "injured" -> tr("受伤", "Injured")
                else -> null
            }
            val text = listOfNotNull(tag, o.str("text")?.trim()?.ifEmpty { null }).joinToString(" · ")
            if (text.isEmpty()) null else day to text
        }.toMap()

        val workouts = root.arr("workouts").objects().mapNotNull { w ->
            val start = w.num("start")?.toLong()
            val day = w.str("d")?.let(::date)
            if (start == null && day == null) return@mapNotNull null
            val entries = w.arr("entries").objects().mapNotNull { entry(it, f) }
            OgWorkout(
                key = w.str("id") ?: "${w.str("d")}|${start ?: ""}",
                day = day,
                start = start,
                end = w.num("end")?.toLong(),
                routineId = w.arr("routineIds").strings().firstOrNull() ?: w.str("routineId"),
                name = w.str("name")?.trim()?.ifEmpty { null },
                note = w.str("note")?.trim()?.ifEmpty { null },
                noProg = w.bool("excludeFromProgression") == true,
                bodyweightKg = kg(w.num("bw")),
                entries = entries,
            )
        }

        val weighIns = root.arr("bodyweight").objects().mapNotNull { b ->
            val w = kg(b.num("w"))?.takeIf { it in 20.0..400.0 } ?: return@mapNotNull null
            val day = b.str("d")?.let(::date)
            val at = b.num("t")?.toLong()
            if (day == null && at == null) return@mapNotNull null
            OgWeighIn("${b.str("d")}|${at ?: ""}", day, at, w)
        }

        val bodyFat = root.arr("measurements").objects().mapNotNull { m ->
            val day = m.str("d")?.let(::date) ?: return@mapNotNull null
            val fat = m.num("bodyFat")?.takeIf { it in 2.0..70.0 } ?: return@mapNotNull null
            day to fat
        }.toMap()

        return OgBackup(lb, customs, routines, rotation, root.obj("rotation")?.str("label") ?: root.obj("queue")?.str("label"), week, dayPlans, dayNotes, workouts, weighIns, bodyFat, settings(root, f))
    }

    private fun settings(root: JsonObject, f: Double): OgSettings {
        val activeEquip = root.str("activeEquipId")
        val profile = if (root.bool("equipFilterOn") == true) root.arr("equipProfiles").objects().firstOrNull { it.str("id") == activeEquip } else null
        val owned = profile?.arr("equipment").strings().map { EquipmentGroup.of(it) }.filter { it != EquipmentGroup.OTHER && it != EquipmentGroup.BODYWEIGHT }.toSet()
        return OgSettings(
            restSec = root.int("restSec")?.coerceIn(0, 900),
            restPauseSec = root.int("restPauseSec")?.coerceIn(5, 60),
            effort = when (root.str("effort")) {
                "rir" -> EffortScale.RIR
                "rpe" -> EffortScale.RPE
                "none" -> EffortScale.NONE
                else -> if (root.bool("showRir") == true) EffortScale.RIR else null
            },
            startFromLast = root.str("startFrom")?.let { it == "last" },
            sound = root.bool("sound"),
            flash = root.bool("timerFlash"),
            keepTiming = root.bool("timedSetOvertime"),
            collapseDone = root.bool("collapseCompleted"),
            plates = root.obj("plates")?.obj("kg")?.entries.orEmpty().mapNotNull { (k, v) ->
                val size = k.toDoubleOrNull()?.takeIf { it > 0 } ?: return@mapNotNull null
                val n = (v as? JsonPrimitive)?.doubleOrNull?.toInt()?.takeIf { it > 0 } ?: return@mapNotNull null
                app.kilo.domain.NumberText.oneDecimalTrim(size) to n
            }.toMap(),
            dumbbells = root.obj("dumbbells")?.obj("kg")?.arr("weights")?.mapNotNull { (it as? JsonPrimitive)?.doubleOrNull?.takeIf { w -> w > 0 } }.orEmpty().distinct().sorted(),
            barWeights = root.obj("barWeights")?.entries.orEmpty().mapNotNull { (k, v) -> (v as? JsonPrimitive)?.doubleOrNull?.takeIf { it >= 0 }?.let { k to round(it * f * 100) / 100 } }.toMap(),
            loadKinds = root.obj("loadKind")?.entries.orEmpty().mapNotNull { (k, v) ->
                val kind = ((v as? JsonObject)?.str("kind") ?: (v as? JsonPrimitive)?.contentOrNull())
                when (kind) {
                    "pairs" -> k to LoadKind.PAIRS
                    "single" -> k to LoadKind.SINGLE
                    "none" -> k to LoadKind.NONE
                    else -> null
                }
            }.toMap(),
            dbLoads = root.obj("dbLoad")?.entries.orEmpty().mapNotNull { (k, v) ->
                dbLoad((v as? JsonObject)?.str("mode") ?: (v as? JsonPrimitive)?.contentOrNull())?.let { k to it }
            }.toMap(),
            favourites = root.arr("favEx").strings(),
            exerciseNotes = root.obj("exNotes")?.entries.orEmpty().mapNotNull { (k, v) -> (v as? JsonPrimitive)?.contentOrNull()?.trim()?.ifEmpty { null }?.let { k to it.take(500) } }.toMap(),
            equipment = owned,
        )
    }

    /** A planned exercise (`routine.ex[i]` or an entry's `target`). */
    private fun slot(c: JsonObject, f: Double): OgSlot? {
        val id = c.str("id") ?: return null
        val hint = mode(c.str("mode")) ?: mode(c.str("unit"))
        val reps = c.int("reps")?.takeIf { it > 0 }
        val repsMin = c.int("repsMin")?.takeIf { it > 0 && (reps == null || it < reps) }
        val pyramid = c.arr("pyramid")?.mapNotNull { v ->
            val p = v as? JsonPrimitive ?: return@mapNotNull null
            if (p.contentOrNull() == "max") ExerciseConfig.PYRAMID_MAX else p.doubleOrNull?.roundToInt()?.takeIf { it > 0 }
        }?.takeIf { it.isNotEmpty() }
        val iz = c.obj("intensifier")?.let { i ->
            when (i.str("type")) {
                "dropset" -> Intensifier(Intensifier.Type.DROPSET, count = i.int("count") ?: 1, pct = i.int("pct") ?: 20)
                "restpause" -> Intensifier(Intensifier.Type.RESTPAUSE, totalReps = i.int("totalReps") ?: 8, restSec = i.int("restSec") ?: 15)
                else -> null
            }
        }
        val config = ExerciseConfig(
            mode = hint?.takeIf { it != LogMode.CARDIO },
            setsMax = c.int("setsMax")?.takeIf { it > 0 },
            inc = c.num("inc")?.takeIf { it > 0 }?.let { if (hint == LogMode.TIME) it else it * f },
            deloadFactor = c.num("deloadFactor")?.takeIf { it in 0.5..0.95 },
            bodyweight = c.bool("bodyweight"),
            perSide = c.bool("side") == true,
            lastToFailure = c.bool("lastToFailure") == true,
            pyramid = pyramid,
            pyramidRest = c.arr("pyramidRest")?.mapNotNull { (it as? JsonPrimitive)?.doubleOrNull?.toInt() }?.takeIf { pyramid != null && it.any { r -> r > 0 } },
            pyramidWeight = c.arr("pyramidWeight")?.mapNotNull { (it as? JsonPrimitive)?.doubleOrNull?.let { w -> w * f } }?.takeIf { pyramid != null && it.any { w -> w > 0 } },
            intensifier = iz,
            backoff = c.bool("backoff") == true,
            repsCeiling = c.int("repsMax")?.takeIf { it > 0 },
            note = c.str("note")?.trim()?.ifEmpty { null }?.take(500),
            dbLoad = dbLoad(c.str("dbLoad") ?: c.obj("dbLoad")?.str("mode")),
            speedKmh = c.num("speed")?.takeIf { it > 0 },
            warmupRestSec = c.int("warmupRestSec")?.takeIf { it > 0 },
            assisted = c.bool("assisted"),
            superset = c.str("sg"),
            supersetName = c.str("sgName")?.trim()?.ifEmpty { null },
            supersetRest = c.int("sgRest")?.takeIf { it > 0 },
        )
        return OgSlot(
            exerciseId = id,
            modeHint = hint,
            sets = (pyramid?.size ?: c.int("sets") ?: 3).coerceIn(1, 20),
            reps = reps,
            repsMin = repsMin,
            sec = c.int("sec")?.takeIf { it > 0 },
            minutes = c.int("min")?.takeIf { it > 0 },
            speedKmh = c.num("speed")?.takeIf { it > 0 },
            weightKg = c.num("weight")?.takeIf { it > 0 }?.let { it * f },
            warmups = (c.int("warmupSets") ?: 0).coerceIn(0, SetPlan.MAX_PLANNED_WARMUPS),
            restSec = (c.int("restSec") ?: 0).coerceIn(0, 900),
            policy = policy(c.str("prog")) ?: ProgressionPolicy.ROUTINE,
            config = config,
        )
    }

    private fun entry(e: JsonObject, f: Double): OgEntry? {
        val id = e.str("id") ?: return null
        val target = e.obj("target")?.let { t -> slot(JsonObject(t + ("id" to JsonPrimitive(id))), f) }
        val planned = e.obj("planned")?.let { p ->
            PlanStamp(
                sets = p.int("sets") ?: 1,
                reps = p.int("reps"),
                repsMin = p.int("repsMin"),
                sec = p.int("sec"),
                setsMax = p.int("setsMax"),
                weight = p.num("weight")?.let { it * f },
            )
        }
        val sets = e.arr("sets").objects().flatMap { set(it, f) }
        return OgEntry(
            exerciseId = id,
            routineId = e.str("rid"),
            superset = e.str("sg"),
            supersetName = e.str("sgName"),
            supersetRest = e.int("sgRest")?.takeIf { it > 0 },
            target = target,
            rowReps = e.obj("target")?.arr("rowReps")?.mapNotNull { (it as? JsonPrimitive)?.doubleOrNull?.toInt() }?.takeIf { it.isNotEmpty() },
            backoffStep = e.obj("target")?.num("backoffStep")?.takeIf { it > 0 }?.let { it * f },
            dbLoad = dbLoad(e.obj("target")?.str("dbLoad")),
            planned = planned,
            note = e.str("note")?.trim()?.ifEmpty { null }?.take(500),
            notePin = e.bool("notePin") == true,
            noProg = e.bool("noProg") == true,
            sets = sets,
        )
    }

    /** One stored row; a per-side row becomes an L row and an R row. */
    private fun set(s: JsonObject, f: Double): List<OgSet> {
        val warm = s.str("phase") == "warmup" || s.str("phase") == "warm-up" || (s["phase"] == null && s.bool("warmup") == true)
        val sides = s.obj("sides")
        if (sides != null && sides.obj("L") != null && sides.obj("R") != null) {
            return listOf(Side.L, Side.R).map { side -> row(sides.obj(side.name)!!, f, warm, side, s.str("note")) }
        }
        val side = when (s.str("side")) {
            "L" -> Side.L
            "R" -> Side.R
            else -> null
        }
        return listOf(row(s, f, warm, side, s.str("note")))
    }

    private fun row(s: JsonObject, f: Double, warm: Boolean, side: Side?, note: String?): OgSet {
        val type = when {
            warm -> SetType.WARMUP
            s.str("type") == "dropset" -> SetType.DROP
            s.str("type") == "restpause" -> SetType.RESTPAUSE
            else -> SetType.WORKING
        }
        val minutes = s.num("min")
        return OgSet(
            warmup = warm,
            type = type,
            weightKg = s.num("w")?.let { round(it * f * 1000) / 1000 },
            reps = s.num("r")?.roundToInt(),
            sec = s.int("sec") ?: minutes?.let { (it * 60).roundToInt() },
            speedKmh = s.num("speed")?.takeIf { it > 0 },
            incline = s.num("incline")?.takeIf { it > 0 },
            side = side,
            isMax = s.bool("max") == true,
            failure = !warm && s.bool("failure") == true,
            drops = s.arr("drops").objects().map { Drop(round((it.num("w") ?: 0.0) * f * 1000) / 1000, it.int("r") ?: 0, done = true) },
            clusters = s.arr("clusters").objects().map { Burst(it.int("r") ?: 0, it.int("restSec") ?: 15, done = true) },
            rir = s.num("rir"),
            rpe = s.num("rpe"),
            done = s.bool("done") == true,
            doneAt = s.num("at")?.toLong(),
            note = note?.trim()?.ifEmpty { null }?.take(500),
        )
    }

    private fun mode(s: String?): LogMode? = when (s?.trim()?.lowercase()) {
        "reps", "rep", "repetitions" -> LogMode.REPS
        "time", "sec", "secs", "seconds" -> LogMode.TIME
        "cardio", "min", "mins", "minutes" -> LogMode.CARDIO
        else -> null
    }

    private fun policy(s: String?): ProgressionPolicy? = when (s) {
        "off" -> ProgressionPolicy.OFF
        "linear" -> ProgressionPolicy.LINEAR
        "greyskull" -> ProgressionPolicy.GREYSKULL
        "double" -> ProgressionPolicy.DOUBLE
        "triple" -> ProgressionPolicy.TRIPLE
        "time" -> ProgressionPolicy.TIME
        else -> null
    }

    private fun dbLoad(s: String?): DbLoad? = when (s) {
        "each" -> DbLoad.EACH
        "total" -> DbLoad.TOTAL
        else -> null
    }

    private fun date(iso: String): LocalDate? = runCatching { LocalDate.parse(iso.take(10)) }.getOrNull()

    // ----- Loose JSON access -----

    private fun JsonObject.obj(k: String) = this[k] as? JsonObject
    private fun JsonObject.arr(k: String) = this[k] as? JsonArray
    private fun JsonObject.str(k: String): String? = (this[k] as? JsonPrimitive)?.contentOrNull()
    private fun JsonObject.num(k: String): Double? = (this[k] as? JsonPrimitive)?.let { it.doubleOrNull ?: it.contentOrNull()?.toDoubleOrNull() }?.takeIf { it.isFinite() }
    private fun JsonObject.int(k: String): Int? = num(k)?.roundToInt()
    private fun JsonObject.bool(k: String): Boolean? = (this[k] as? JsonPrimitive)?.booleanOrNull
    private fun JsonPrimitive.contentOrNull(): String? = if (this is kotlinx.serialization.json.JsonNull) null else content
    private fun JsonArray?.objects(): List<JsonObject> = this?.mapNotNull { it as? JsonObject }.orEmpty()
    private fun JsonArray?.strings(): List<String> = this?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull() }.orEmpty()
}
