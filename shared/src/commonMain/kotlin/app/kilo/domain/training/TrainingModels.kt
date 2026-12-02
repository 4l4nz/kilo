package app.kilo.domain.training

import app.kilo.i18n.tr
import kotlinx.serialization.Serializable

/** What a catalogue exercise naturally records. DISTANCE means time plus speed (cardio). */
enum class RecordType(val label: String) {
    WEIGHT_REPS(tr("重量 × 次数", "Weight × reps")),
    REPS(tr("次数", "Reps")),
    DURATION(tr("时长", "Time")),
    DISTANCE(tr("有氧", "Cardio")),
    ;

    val mode: LogMode
        get() = when (this) {
            WEIGHT_REPS, REPS -> LogMode.REPS
            DURATION -> LogMode.TIME
            DISTANCE -> LogMode.CARDIO
        }
}

/** How a slot is logged (openGym `mode`): reps, a timed hold, or cardio by minutes and speed. */
@Serializable
enum class LogMode(val label: String) { REPS(tr("次数", "Reps")), TIME(tr("时长", "Time")), CARDIO(tr("有氧", "Cardio")) }

/**
 * A row's shape. A drop-set and a rest-pause set carry their drops / bursts on the row itself
 * (openGym workout-model.js); a set taken to failure is a separate flag, not a type.
 */
enum class SetType(val label: String, val marker: String) {
    WARMUP(tr("热身", "Warm-up"), "W"),
    WORKING(tr("正式", "Working"), ""),
    DROP(tr("递减组", "Drop set"), "D"),
    RESTPAUSE(tr("休息暂停", "Rest-pause"), "RP"),

    /** Legacy rows written before the failure flag; read as a working set taken to failure. */
    FAILURE(tr("力竭", "Failure"), "F"),
    ;

    /** Counts toward volume, records and progression. */
    val counts: Boolean get() = this != WARMUP
}

enum class Side(val label: String) { L(tr("左", "L")), R(tr("右", "R")) }

enum class ScheduleMode(val label: String) { WEEK(tr("按星期", "By weekday")), ROTATION(tr("轮换", "Rotation")) }

/** openGym lib/progression.js policies. ROUTINE (slot only) follows the training day's own rule. */
enum class ProgressionPolicy(val label: String, val desc: String) {
    ROUTINE(tr("跟随训练日", "Follow the training day"), ""),
    OFF(tr("不自动调整", "Don't adjust"), tr("目标保持你设定的样子。", "Targets stay as you set them.")),
    LINEAR(tr("线性加重", "Linear"), tr("每组都完成全部次数，重量就上调。反复未完成则触发减载。", "Finish every rep of every set and the weight goes up. Repeated misses trigger a deload.")),
    GREYSKULL("Greyskull LP", tr("两组常规组，再加最后一组做到力竭。最后一组超过目标就加重（次数翻倍则加倍）。失败一次回落 10%。", "Two regular sets plus a last set to failure. Beat the target on the last set and the weight goes up (doubled if you double the reps). One miss drops it 10%.")),
    DOUBLE(tr("双重渐进", "Double progression"), tr("在同一重量下把次数从下限做到上限。每组都做到上限就加重，次数回到下限。", "Work the reps up from the bottom of the range to the top at the same weight. Hit the top on every set and the weight goes up, reps back to the bottom.")),
    TRIPLE(tr("三重渐进", "Triple progression"), tr("次数先升到区间上限，然后加一组，直到你设定的最多组数。全部到顶后加重量，回到最初的组数和次数。", "Reps climb to the top of the range, then a set is added, up to your max sets. Once everything tops out, the weight goes up and sets and reps reset.")),
    TIME(tr("增加时间", "Add time"), tr("每组都保持满时长，目标就上调。", "Hold the full time on every set and the target goes up.")),
    ;

    companion object {
        /** Which policies can drive which mode (openGym POLICIES_FOR). */
        fun forMode(mode: LogMode): List<ProgressionPolicy> = when (mode) {
            LogMode.REPS -> listOf(OFF, LINEAR, GREYSKULL, DOUBLE, TRIPLE)
            LogMode.TIME -> listOf(OFF, TIME)
            LogMode.CARDIO -> listOf(OFF)
        }

        /** Rules that climb a rep range ("Reps from" / "Reps up to"). */
        fun climbsRange(p: ProgressionPolicy) = p == DOUBLE || p == TRIPLE
    }
}

enum class Feel(val label: String) { EASY(tr("轻松", "Easy")), OK(tr("适中", "Moderate")), HARD(tr("吃力", "Hard")) }

/** What a dumbbell weight means (openGym lib/dumbbells.js); null is "as entered". */
@Serializable
enum class DbLoad(val label: String) { EACH(tr("每只", "Each")), TOTAL(tr("两只合计", "Both combined")) }

/** How a weight is plate-loaded (openGym lib/plates.js). */
@Serializable
enum class LoadKind(val label: String) { PAIRS(tr("两侧配片", "Both sides")), SINGLE(tr("单侧挂片", "One side")), NONE(tr("不配片", "No plates")) }

enum class EffortScale(val label: String) { NONE(tr("不记录", "Off")), RIR(tr("RIR 剩余次数", "RIR (reps in reserve)")), RPE(tr("RPE 主观强度", "RPE (rate of perceived exertion)")) }

@Serializable
data class Intensifier(
    val type: Type,
    /** Drop-set: drops after the main set. */
    val count: Int = 1,
    /** Drop-set: each drop about this much lighter. */
    val pct: Int = 20,
    /** Rest-pause: reps wanted past the activation set, split into halving bursts. */
    val totalReps: Int = 8,
    val restSec: Int = 15,
) {
    @Serializable
    enum class Type(val label: String) { DROPSET(tr("递减组", "Drop set")), RESTPAUSE(tr("休息暂停", "Rest-pause")) }
}

/**
 * Everything a planned exercise can carry beyond sets × reps × weight × rest, written only when it
 * differs from the default so a plain slot stays `{}` (openGym ExConfig).
 */
@Serializable
data class ExerciseConfig(
    /** Reps / time override; null follows the exercise. */
    val mode: LogMode? = null,
    /** Triple progression: where adding sets stops. */
    val setsMax: Int? = null,
    /** Load step (kg) or, for a timed hold, seconds. */
    val inc: Double? = null,
    /** Epley deload: share of the stalled estimated 1RM to come back to (0.5–0.95). */
    val deloadFactor: Double? = null,
    /** Bodyweight override; null follows the equipment. */
    val bodyweight: Boolean? = null,
    val perSide: Boolean = false,
    val lastToFailure: Boolean = false,
    /** One rep target per set; [PYRAMID_MAX] is a Max set. */
    val pyramid: List<Int>? = null,
    val pyramidRest: List<Int>? = null,
    val pyramidWeight: List<Double>? = null,
    val intensifier: Intensifier? = null,
    /** Each set one step lighter than the one before. */
    val backoff: Boolean = false,
    /** Bodyweight top of range: past it a set is added instead of a rep. */
    val repsCeiling: Int? = null,
    val note: String? = null,
    val dbLoad: DbLoad? = null,
    /** Cardio target speed. */
    val speedKmh: Double? = null,
    /** Rest between warm-up sets; the last warm-up rests the work rest. */
    val warmupRestSec: Int? = null,
    /** Assistance machine override; null follows the catalogue. */
    val assisted: Boolean? = null,
    /** Superset group shared by adjacent slots. */
    val superset: String? = null,
    val supersetName: String? = null,
    val supersetRest: Int? = null,
) {
    val isPyramid: Boolean get() = !pyramid.isNullOrEmpty()

    companion object {
        const val PYRAMID_MAX = 0
        const val MAX_PYRAMID_SETS = 10
        val PYRAMID_PRESETS = listOf(listOf(12, 10, 8, 6), listOf(6, 8, 10, 12), listOf(12, 10, 8, 10, 12), listOf(12, 8, 6, PYRAMID_MAX, 12))
        fun pyramidLabel(list: List<Int>) = list.joinToString(" · ") { if (it == PYRAMID_MAX) tr("力竭", "Max") else it.toString() }
    }
}

data class Exercise(
    val id: String,
    val nameZh: String,
    val nameEn: String,
    val pinyin: String,
    val bodyPart: String,
    val target: String,
    val secondary: List<String>,
    val equipment: String,
    val category: String,
    val recordType: RecordType,
    val custom: Boolean,
) {
    /** The name to show: the library's English name in English (custom exercises only have the one the user typed). */
    val name: String
        get() = if (app.kilo.i18n.Lang.isEnglish && nameEn.isNotBlank()) nameEn.replaceFirstChar { it.uppercaseChar() } else nameZh
}

data class RoutineExercise(
    val id: Long,
    val routineId: Long,
    val position: Int,
    val exerciseId: String,
    val sets: Int,
    val warmups: Int,
    /** Reps: bottom of the range. Time: seconds. Cardio: minutes. */
    val repsMin: Int?,
    val repsMax: Int?,
    /** Every set as many reps as possible, no rep target. */
    val failure: Boolean,
    val weightKg: Double?,
    val restSec: Int,
    val progression: ProgressionPolicy,
    val config: ExerciseConfig = ExerciseConfig(),
) {
    /** The rep goal a set is checked against: the top of the range. */
    val targetReps: Int? get() = if (failure) null else repsMax ?: repsMin
}

data class Routine(
    val id: Long,
    val programId: Long,
    val name: String,
    val focus: String,
    val position: Int,
    val exercises: List<RoutineExercise>,
    /** The rule a slot following its training day uses. */
    val progression: ProgressionPolicy = ProgressionPolicy.LINEAR,
    /** A planned deload: trained at the routine's own weights and left out of progression. */
    val deload: Boolean = false,
) {
    /** One character for the week strip: 推 / 拉 / 腿, also for English names like Push Day. */
    val short: String get() = RoutineShort.of(name)
    val workingSets: Int get() = exercises.sumOf { it.config.pyramid?.size ?: it.sets }
}

data class Program(
    val id: Long,
    val name: String,
    val mode: ScheduleMode,
    val perWeek: Int,
    val routines: List<Routine>,
    /** Week mode: weekday (1 = Monday) → routine id. */
    val days: Map<Int, Long>,
) {
    fun routine(id: Long?): Routine? = routines.firstOrNull { it.id == id }

    /** Sessions planned in a week: assigned weekdays, or the rotation's target. */
    val sessionsPerWeek: Int get() = if (mode == ScheduleMode.WEEK) days.size else perWeek
}

/** Muscle filters for the library, over openGym's body parts. */
enum class MuscleGroup(val label: String, val bodyParts: Set<String>) {
    CHEST(tr("胸", "Chest"), setOf("chest")),
    BACK(tr("背", "Back"), setOf("back")),
    SHOULDERS(tr("肩", "Shoulders"), setOf("shoulders")),
    ARMS(tr("手臂", "Arms"), setOf("upper arms", "lower arms")),
    LEGS(tr("腿", "Legs"), setOf("upper legs", "lower legs")),
    CORE(tr("核心", "Core"), setOf("waist")),
    FULL(tr("全身", "Full body"), setOf("full body", "neck")),
    CARDIO(tr("有氧", "Cardio"), setOf("cardio")),
    ;

    companion object {
        fun of(bodyPart: String): MuscleGroup? = entries.firstOrNull { bodyPart in it.bodyParts }
    }
}

enum class EquipmentGroup(val label: String, val equipment: Set<String>) {
    BARBELL(tr("杠铃", "Barbell"), setOf("barbell", "ez barbell", "olympic barbell", "trap bar", "landmine")),
    DUMBBELL(tr("哑铃", "Dumbbell"), setOf("dumbbell")),
    CABLE(tr("绳索", "Cable"), setOf("cable", "rope")),
    MACHINE(tr("器械", "Machine"), setOf("leverage machine", "sled machine", "smith machine", "assisted")),
    BODYWEIGHT(tr("自重", "Bodyweight"), setOf("body weight", "weighted", "suspension trainer")),
    KETTLEBELL(tr("壶铃", "Kettlebell"), setOf("kettlebell")),
    BAND(tr("弹力带", "Band"), setOf("band", "resistance band")),
    OTHER(tr("其他", "Other"), emptySet()),
    ;

    fun matches(equipment: String): Boolean =
        if (this == OTHER) entries.none { it != OTHER && equipment in it.equipment } else equipment in this.equipment

    companion object {
        fun of(equipment: String): EquipmentGroup = entries.firstOrNull { it != OTHER && equipment in it.equipment } ?: OTHER
    }
}

object ExerciseKinds {
    private val CARDIO_EQUIPMENT = setOf("elliptical machine", "stationary bike", "skierg machine", "stepmill machine", "upper body ergometer")
    private val TIMED = setOf("isometric", "stretching", "yoga", "mobility")
    private val REP_ONLY = setOf("calisthenics", "plyometrics")

    /** How a catalogue exercise is logged, from its category and equipment. */
    fun recordType(bodyPart: String, equipment: String, category: String): RecordType = when {
        category == "cardio" || bodyPart == "cardio" || equipment in CARDIO_EQUIPMENT -> RecordType.DISTANCE
        category in TIMED -> RecordType.DURATION
        equipment == "body weight" && (category in REP_ONLY || category == "strength") -> RecordType.REPS
        else -> RecordType.WEIGHT_REPS
    }

    /** openGym's default load step: lower body and back take the bigger jump. */
    fun increment(bodyPart: String): Double = if (bodyPart in HEAVY) 5.0 else 2.5

    private val HEAVY = setOf("upper legs", "lower legs", "back", "hips", "glutes")

    /** Equipment with no meaningful load: your own body, or a band whose "weight" is a colour. */
    private val BODYWEIGHT_EQ = setOf("body weight", "band", "resistance band")
    fun isBodyweightEq(equipment: String) = equipment in BODYWEIGHT_EQ

    /** Equipment that is a load of its own; 0 kg there is a weight nobody typed in. */
    private val LOADED_EQ = setOf(
        "barbell", "ez barbell", "olympic barbell", "trap bar", "dumbbell", "kettlebell", "clubbell", "macebell",
        "cable", "leverage machine", "smith machine", "sled machine", "weighted",
    )
    fun isLoadedEq(equipment: String) = equipment in LOADED_EQ

    /** Assistance machines (assisted pull-up / dip): less weight is harder (openGym issue #232). */
    fun isAssisted(e: Exercise?): Boolean =
        e != null && e.equipment == "leverage machine" && Regex("\\bassist(ed)?\\b", RegexOption.IGNORE_CASE).containsMatchIn(e.nameEn)
}

/**
 * A short badge naming a training day: its first Chinese character, or the badge of a known English
 * word (推 / "Ps" for push). English badges take two letters so push and pull stay apart.
 */
object RoutineShort {
    private val WORDS = listOf(
        Triple("push", "推", "Ps"), Triple("pull", "拉", "Pl"), Triple("leg", "腿", "Lg"), // i18n: zh only
        Triple("upper", "上", "Up"), Triple("lower", "下", "Lo"), Triple("full", "全", "FB"), // i18n: zh only
        Triple("chest", "胸", "Ch"), Triple("back", "背", "Bk"), Triple("shoulder", "肩", "Sh"), // i18n: zh only
        Triple("arm", "臂", "Ar"), Triple("core", "核", "Co"), Triple("glute", "臀", "Gl"), // i18n: zh only
        Triple("cardio", "氧", "Ca"), // i18n: zh only
    )

    fun of(name: String): String {
        val t = name.trim()
        val first = t.firstOrNull() ?: return tr("练", "W")
        if (first.code >= 0x2E80) return first.toString()
        val lower = t.lowercase()
        fun badge(w: Triple<String, String, String>) = tr(w.second, w.third)
        WORDS.firstOrNull { (word, _, _) -> lower.startsWith(word) }?.let { return badge(it) }
        WORDS.firstOrNull { (word, _, _) -> Regex("\\b$word").containsMatchIn(lower) }?.let { return badge(it) }
        return first.uppercaseChar().toString()
    }
}
