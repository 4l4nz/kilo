package app.kilo.data

import app.kilo.i18n.Lang
import app.kilo.data.db.ExerciseDao
import app.kilo.data.db.ExerciseEntity
import app.kilo.data.db.ExerciseRow
import app.kilo.data.db.SettingDao
import app.kilo.data.db.SettingEntity
import app.kilo.data.db.WorkoutDao
import app.kilo.domain.training.EquipmentGroup
import app.kilo.domain.training.Exercise
import app.kilo.domain.training.ExerciseKinds
import app.kilo.domain.training.MuscleGroup
import app.kilo.domain.training.RecordType
import app.kilo.resources.Res
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.jetbrains.compose.resources.ExperimentalResourceApi

@Serializable
private data class CatalogFile(val version: Int, val labels: Map<String, String>, val exercises: List<CatalogExercise>)

@Serializable
private data class AliasFile(val aliases: Map<String, String> = emptyMap())

@Serializable
private data class CatalogExercise(
    val id: String,
    val zh: String,
    val en: String,
    val py: String,
    val bp: String,
    val t: String,
    val s: List<String>,
    val eq: String,
    val c: String,
    val i: List<String>,
    /** English steps (catalogue v3). */
    val ie: List<String> = emptyList(),
)

/** The exercise library: openGym's catalogue, seeded once from the bundled asset, plus custom exercises. */
class ExerciseRepository(
    private val dao: ExerciseDao,
    private val settings: SettingDao,
    private val workouts: WorkoutDao,
    private val clock: AppClock,
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val seedLock = Mutex()
    private val _labels = MutableStateFlow<Map<String, String>>(emptyMap())

    /** English catalogue term → Chinese (body parts, muscles, equipment, categories). */
    val labels: StateFlow<Map<String, String>> = _labels.asStateFlow()

    val all: Flow<List<Exercise>> = dao.observeRows().map { rows -> rows.map { it.toModel() } }

    fun label(term: String): String = _labels.value[term] ?: if (Lang.isEnglish) term.replaceFirstChar { it.uppercaseChar() } else term

    /** Imports the bundled catalogue when it is missing or older than the app's copy. */
    @OptIn(ExperimentalResourceApi::class)
    suspend fun ensureSeeded() = seedLock.withLock {
        val stored = settings.get(KEY_VERSION)?.toIntOrNull()
        val cachedLabels = settings.get(KEY_LABELS)
        if (stored != null && cachedLabels != null && dao.presetCount() > 0) {
            if (_labels.value.isEmpty()) _labels.value = shown(runCatching { json.decodeFromString<Map<String, String>>(cachedLabels) }.getOrDefault(emptyMap()))
            if (stored >= CATALOG_VERSION) return@withLock
        }
        val file = json.decodeFromString<CatalogFile>(Res.readBytes(ASSET).decodeToString())
        val now = clock.now().toEpochMilliseconds()
        file.exercises.chunked(500).forEach { chunk ->
            dao.upsertAll(
                chunk.map { e ->
                    ExerciseEntity(
                        id = e.id,
                        nameZh = e.zh,
                        nameEn = e.en,
                        pinyin = e.py,
                        bodyPart = e.bp,
                        target = e.t,
                        secondary = e.s.joinToString(","),
                        equipment = e.eq,
                        category = e.c,
                        instructions = e.i.joinToString("\n"),
                        recordType = ExerciseKinds.recordType(e.bp, e.eq, e.c).name,
                        custom = false,
                        createdAt = now,
                        instructionsEn = e.ie.joinToString("\n"),
                    )
                },
            )
        }
        _labels.value = shown(file.labels)
        settings.put(SettingEntity(KEY_LABELS, json.encodeToString(file.labels)))
        settings.put(SettingEntity(KEY_VERSION, file.version.toString()))
    }

    suspend fun get(id: String): Exercise? = dao.get(id)?.let { e ->
        Exercise(e.id, e.nameZh, e.nameEn, e.pinyin, e.bodyPart, e.target, e.secondary.split(',').filter { it.isNotBlank() }, e.equipment, e.category, RecordType.valueOf(e.recordType), e.custom)
    }

    suspend fun instructions(id: String): List<String> {
        val e = dao.get(id) ?: return emptyList()
        val text = if (Lang.isEnglish && e.instructionsEn.isNotBlank()) e.instructionsEn else e.instructions
        return text.split('\n').filter { it.isNotBlank() }
    }

    /** The catalogue terms are English; in Chinese they show through the bundled labels, in English as themselves. */
    private fun shown(labels: Map<String, String>): Map<String, String> =
        if (Lang.isEnglish) labels.mapValues { (term, _) -> term.replaceFirstChar { it.uppercaseChar() } } else labels

    suspend fun byIds(ids: Collection<String>): Map<String, Exercise> {
        if (ids.isEmpty()) return emptyMap()
        val wanted = ids.toSet()
        return dao.rows().filter { it.id in wanted }.associate { it.id to it.toModel() }
    }

    /** Distinct exercise ids from finished workouts, most recent first. */
    suspend fun recentIds(): List<String> = workouts.recentExerciseIds().distinct()

    suspend fun createCustom(name: String, bodyPart: String, equipment: String, type: RecordType): Exercise {
        val id = "c-" + clock.now().toEpochMilliseconds().toString(36)
        val entity = ExerciseEntity(
            id = id,
            nameZh = name.trim(),
            nameEn = "",
            pinyin = "",
            bodyPart = bodyPart,
            target = "",
            secondary = "",
            equipment = equipment,
            category = "custom",
            instructions = "",
            recordType = type.name,
            custom = true,
            createdAt = clock.now().toEpochMilliseconds(),
        )
        dao.upsert(entity)
        return get(id)!!
    }

    suspend fun updateCustom(id: String, name: String, bodyPart: String, equipment: String, type: RecordType) {
        val e = dao.get(id)?.takeIf { it.custom } ?: return
        dao.upsert(e.copy(nameZh = name.trim().ifEmpty { e.nameZh }, bodyPart = bodyPart, equipment = equipment, recordType = type.name))
    }

    suspend fun deleteCustom(id: String) = dao.deleteCustom(id)

    /** Ids of every exercise in the library, catalogue and custom. */
    suspend fun allIds(): Set<String> = dao.rows().map { it.id }.toSet()

    /** openGym's female-variant media ids → the exercise they show. */
    @OptIn(ExperimentalResourceApi::class)
    suspend fun aliases(): Map<String, String> =
        runCatching { json.decodeFromString<AliasFile>(Res.readBytes(ASSET).decodeToString()).aliases }.getOrDefault(emptyMap())

    /** A custom exercise with a known id (an import), created or updated in place. */
    suspend fun upsertCustom(id: String, name: String, bodyPart: String, equipment: String, target: String, secondary: List<String>, instructions: String?, type: RecordType) {
        val existing = dao.get(id)
        dao.upsert(
            ExerciseEntity(
                id = id,
                nameZh = name.trim(),
                nameEn = existing?.nameEn.orEmpty(),
                pinyin = existing?.pinyin.orEmpty(),
                bodyPart = bodyPart,
                target = target,
                secondary = secondary.joinToString(","),
                equipment = equipment,
                category = "custom",
                instructions = instructions.orEmpty(),
                recordType = type.name,
                custom = true,
                createdAt = existing?.createdAt ?: clock.now().toEpochMilliseconds(),
            ),
        )
    }

    companion object {
        /** Bump with the bundled file's version to re-import it (2: equipment label fix, 3: English steps). */
        const val CATALOG_VERSION = 3
        private const val ASSET = "files/exercises.json"
        private const val KEY_VERSION = "exercise.catalogVersion"
        private const val KEY_LABELS = "exercise.labels"
    }
}

private fun ExerciseRow.toModel() = Exercise(
    id = id,
    nameZh = nameZh,
    nameEn = nameEn,
    pinyin = pinyin,
    bodyPart = bodyPart,
    target = target,
    secondary = secondary.split(',').filter { it.isNotBlank() },
    equipment = equipment,
    category = category,
    recordType = runCatching { RecordType.valueOf(recordType) }.getOrDefault(RecordType.WEIGHT_REPS),
    custom = custom,
)

/** Library search: Chinese, English and pinyin initials, ranked by how well the name matches. */
object ExerciseSearch {
    /** Everyday moves outside the starter plans: push-ups, pull-ups, planks, lunges, deadlifts, cardio. */
    private val POPULAR = listOf(
        "0662", "0652", "1326", "0463", "0715", "0735", "0267", "0472", "0630", "0499", "0336", "0054", "1060", "0032",
        "1760", "0042", "1459", "2290", "0308", "2133", "1160", "0685", "2138", "1161",
    )

    /** Everyday lifts the starter plans use, then other popular moves: the top of an unfiltered list after your own. */
    private val CORE: Map<String, Int> by lazy {
        (app.kilo.domain.training.Templates.all.flatMap { t -> t.routines.flatMap { r -> r.exercises.map { it.exerciseId } } } + POPULAR)
            .distinct().withIndex().associate { it.value to it.index }
    }

    fun filter(
        all: List<Exercise>,
        query: String,
        muscle: MuscleGroup?,
        equipment: EquipmentGroup?,
        recent: List<String> = emptyList(),
        limit: Int = 200,
        favourites: Set<String> = emptySet(),
        like: Exercise? = null,
        mine: Set<EquipmentGroup> = emptySet(),
    ): List<Exercise> {
        val q = query.trim().lowercase().replace(" ", "")
        val recentRank = recent.withIndex().associate { it.value to it.index }
        fun likeRank(e: Exercise): Int = when {
            like == null -> 0
            like.target.isNotBlank() && e.target == like.target && e.equipment == like.equipment -> 0
            like.target.isNotBlank() && e.target == like.target -> 1
            e.bodyPart == like.bodyPart -> 2
            else -> 3
        }
        return all.asSequence()
            .filter { it.id != like?.id }
            .filter { muscle == null || it.bodyPart in muscle.bodyParts || (it.custom && MuscleGroup.of(it.bodyPart) == muscle) }
            .filter { equipment == null || equipment.matches(it.equipment) }
            .filter { mine.isEmpty() || it.custom || EquipmentGroup.of(it.equipment) in mine || EquipmentGroup.of(it.equipment) == EquipmentGroup.BODYWEIGHT }
            .mapNotNull { e -> matchScore(e, q)?.let { e to it } }
            .sortedWith(
                compareBy<Pair<Exercise, Int>> { it.second }
                    .thenBy { likeRank(it.first) }
                    .thenBy { if (it.first.id in favourites) 0 else 1 }
                    .thenBy { recentRank[it.first.id] ?: Int.MAX_VALUE }
                    .thenBy { if (q.isEmpty()) CORE[it.first.id] ?: Int.MAX_VALUE else 0 }
                    .thenBy { commonness(it.first) }
                    .thenBy { if (q.isNotEmpty() && it.first.name.lowercase().startsWith(q)) 0 else 1 }
                    .thenBy { it.first.name.length },
            )
            .take(limit)
            .map { it.first }
            .toList()
    }

    /**
     * Lower is better; null means no match. Any Chinese-name match is one tier, so 杠铃卧推 is not
     * outranked by 卧推拉伸 just for starting with the query; usage and everyday lifts decide within it.
     */
    fun matchScore(e: Exercise, q: String): Int? {
        if (q.isEmpty()) return 0
        val zh = e.nameZh.lowercase().replace(" ", "")
        val en = e.nameEn.lowercase().replace(" ", "")
        val ascii = q.all { it.code < 128 }
        if (app.kilo.i18n.Lang.isEnglish && ascii) {
            return when {
                en == q -> 0
                en.startsWith(q) -> 1
                en.contains(q) -> 2
                e.pinyin.startsWith(q) -> 3
                else -> null
            }
        }
        return when {
            zh == q -> 0
            zh.contains(q) -> 1
            ascii && e.pinyin.startsWith(q) -> 2
            ascii && e.pinyin.contains(q) -> 3
            ascii && en.contains(q) -> 4
            else -> null
        }
    }

    /** Everyday gym lifts before stretches, drills and odd equipment. */
    private fun commonness(e: Exercise): Int {
        val equipment = when (EquipmentGroup.of(e.equipment)) {
            EquipmentGroup.BARBELL, EquipmentGroup.DUMBBELL, EquipmentGroup.CABLE, EquipmentGroup.MACHINE -> 0
            EquipmentGroup.BODYWEIGHT -> 1
            else -> 2
        }
        val category = when (e.category) {
            "strength", "custom" -> 0
            "calisthenics", "cardio", "isometric" -> 1
            else -> 3
        }
        return equipment + category + if (e.custom) -2 else 0
    }
}
