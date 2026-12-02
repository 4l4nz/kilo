package app.kilo.data

import app.kilo.i18n.tr
import app.kilo.data.db.BackupDao
import app.kilo.data.db.KiloBackup
import app.kilo.domain.NumberText
import kotlinx.datetime.Instant
import kotlinx.datetime.LocalDate
import kotlinx.datetime.toLocalDateTime
import kotlinx.serialization.json.Json

/** What a backup file holds, shown before restoring it. */
data class BackupSummary(val exportedAt: Instant, val workouts: Int, val foodEntries: Int, val weighIns: Int, val days: Int)

/** Exports everything as a zip (JSON backup plus CSVs) and restores from it (PRD ST-05, ST-06). */
class BackupService(
    private val dao: BackupDao,
    private val clock: AppClock,
    private val reminders: ReminderRepository,
    private val foods: FoodRepository,
) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    suspend fun snapshot(): KiloBackup = KiloBackup(
        schema = SCHEMA,
        exportedAt = clock.now().toEpochMilliseconds(),
        profiles = dao.profiles(), goals = dao.goals(), body = dao.body(), food = dao.food(), foods = dao.foods(),
        water = dao.water(), settings = dao.settings(), chat = dao.chat(), actions = dao.actions(), activity = dao.activity(),
        tombstones = dao.tombstones(), customExercises = dao.customExercises(), programs = dao.programs(), routines = dao.routines(),
        routineExercises = dao.routineExercises(), programDays = dao.programDays(), workouts = dao.workouts(),
        workoutExercises = dao.workoutExercises(), workoutSets = dao.workoutSets(), dayPlans = dao.dayPlans(),
    )

    /** The export bundle: kilo-backup.json and one CSV each for workouts, food, weight and water. */
    suspend fun exportZip(): ByteArray {
        val b = snapshot()
        return Archive.zip(
            linkedMapOf(
                BACKUP_JSON to json.encodeToString(KiloBackup.serializer(), b).encodeToByteArray(),
                "workouts.csv" to csv(workoutRows(b)),
                "food.csv" to csv(foodRows(b)),
                "weight.csv" to csv(weightRows(b)),
                "water.csv" to csv(waterRows(b)),
            ),
        )
    }

    fun fileName(): String = "kilo-backup-${clock.now().toLocalDateTime(clock.zone).date}.zip"

    /** Reads a backup from a zip or the bare JSON; null when it is not a Kilo backup. */
    fun read(bytes: ByteArray): KiloBackup? {
        val text = if (bytes.size > 2 && bytes[0] == 'P'.code.toByte() && bytes[1] == 'K'.code.toByte()) {
            Archive.unzip(bytes)[BACKUP_JSON]?.decodeToString() ?: return null
        } else {
            bytes.decodeToString()
        }
        return runCatching { json.decodeFromString(KiloBackup.serializer(), text) }.getOrNull()?.takeIf { it.app == "Kilo" }
    }

    fun summary(b: KiloBackup) = BackupSummary(
        exportedAt = Instant.fromEpochMilliseconds(b.exportedAt),
        workouts = b.workouts.count { it.state == WorkoutRepository.STATE_DONE },
        foodEntries = b.food.size,
        weighIns = b.body.size,
        days = (b.food.map { it.epochDay } + b.workouts.map { Instant.fromEpochMilliseconds(it.startedAt).toLocalDateTime(clock.zone).date.toEpochDays() }).distinct().size,
    )

    /** Replaces all data with the backup's; reminders are booked again from the restored settings. */
    suspend fun restore(b: KiloBackup) {
        dao.replaceAll(b)
        // An older backup carries an older food library; put the bundled one back.
        runCatching { foods.ensureSeeded(force = true) }
        runCatching { reminders.rescheduleAll() }
    }

    // ----- CSV -----

    private fun csv(rows: List<List<String>>): ByteArray {
        val text = rows.joinToString("\r\n") { row -> row.joinToString(",") { cell -> if (cell.any { it == ',' || it == '"' || it == '\n' }) "\"" + cell.replace("\"", "\"\"") + "\"" else cell } }
        // A byte order mark so spreadsheet apps read the Chinese text as UTF-8.
        return byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + text.encodeToByteArray()
    }

    private fun n(v: Double?) = v?.let { NumberText.oneDecimalTrim(it) }.orEmpty()

    private fun time(ms: Long): String {
        val t = Instant.fromEpochMilliseconds(ms).toLocalDateTime(clock.zone)
        return "${t.date} ${t.time.hour.toString().padStart(2, '0')}:${t.time.minute.toString().padStart(2, '0')}"
    }

    private fun workoutRows(b: KiloBackup): List<List<String>> {
        val items = b.workoutExercises.associateBy { it.id }
        val workouts = b.workouts.associateBy { it.id }
        val names = b.customExercises.associate { it.id to it.nameZh }
        val head = listOf(tr("开始时间", "Start time"), tr("训练", "Workout"), tr("动作 ID", "Exercise ID"), tr("自定义动作", "Custom exercise"), tr("顺序", "Order"), tr("组序", "Set"), tr("类型", "Type"), tr("侧", "Side"), tr("重量 kg", "Weight kg"), tr("次数", "Reps"), tr("秒", "Seconds"), "RIR", "RPE", tr("力竭", "Failure"), tr("完成", "Done"), tr("备注", "Note"))
        return listOf(head) + b.workoutSets.sortedWith(compareBy({ workouts[items[it.workoutExerciseId]?.workoutId]?.startedAt }, { items[it.workoutExerciseId]?.position }, { it.position }))
            .mapNotNull { s ->
                val item = items[s.workoutExerciseId] ?: return@mapNotNull null
                val w = workouts[item.workoutId]?.takeIf { it.state == WorkoutRepository.STATE_DONE } ?: return@mapNotNull null
                listOf(
                    time(w.startedAt), w.name, item.exerciseId, names[item.exerciseId].orEmpty(), "${item.position + 1}", "${s.position + 1}",
                    s.type, s.side.orEmpty(), n(s.weightKg), s.reps?.toString().orEmpty(), s.durationSec?.toString().orEmpty(),
                    n(s.rir), n(s.rpe), if (s.failure) tr("是", "yes") else "", if (s.done) tr("是", "yes") else "", s.note.orEmpty(),
                )
            }
    }

    private fun foodRows(b: KiloBackup): List<List<String>> =
        listOf(listOf(tr("日期", "Date"), tr("餐次", "Meal"), tr("名称", "Name"), tr("份量", "Amount"), tr("克", "Grams"), tr("千卡", "kcal"), tr("蛋白质 g", "Protein g"), tr("碳水 g", "Carbs g"), tr("脂肪 g", "Fat g"), tr("来源", "Source"))) +
            b.food.map { f ->
                listOf(
                    LocalDate.fromEpochDays(f.epochDay).toString(), Meal.parse(f.meal).label, f.name, f.amountLabel.orEmpty(), n(f.grams),
                    n(f.kcal), n(f.proteinG), n(f.carbsG), n(f.fatG), f.source,
                )
            }

    private fun weightRows(b: KiloBackup): List<List<String>> =
        listOf(listOf(tr("时间", "Time"), tr("体重 kg", "Weight kg"), tr("体脂 %", "Body fat %"), tr("肌肉 kg", "Muscle kg"), tr("水分 %", "Water %"), tr("骨量 kg", "Bone mass kg"), tr("内脏脂肪", "Visceral fat"), tr("基础代谢", "BMR"), tr("来源", "Source"))) +
            b.body.map { m ->
                listOf(time(m.timestamp), n(m.weightKg), n(m.bodyFatPct), n(m.muscleKg), n(m.waterPct), n(m.boneKg), n(m.visceralFat), m.bmrKcal?.toString().orEmpty(), MeasurementSource.parse(m.source).label)
            }

    private fun waterRows(b: KiloBackup): List<List<String>> =
        listOf(listOf(tr("日期", "Date"), tr("毫升", "ml"))) + b.water.map { listOf(LocalDate.fromEpochDays(it.epochDay).toString(), it.ml.toString()) }

    companion object {
        const val BACKUP_JSON = "kilo-backup.json"
        const val SCHEMA = 6
    }
}
