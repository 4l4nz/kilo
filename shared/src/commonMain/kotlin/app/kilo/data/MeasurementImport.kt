package app.kilo.data

import app.kilo.data.db.BodyDao
import app.kilo.data.db.BodyMeasurementEntity
import kotlinx.datetime.Instant
import kotlin.math.abs
import kotlin.time.Duration.Companion.minutes

/** A weigh-in from openScale, Health Connect or the scale itself, before it is merged into the diary. */
data class ImportedMeasurement(
    val at: Instant,
    val weightKg: Double,
    val source: MeasurementSource,
    /** Stable ID within [source]; repeated syncs of the same record are recognised by it. */
    val externalId: String,
    val composition: Composition = Composition.EMPTY,
)

/** What to do with one incoming record, given the records already stored around its time. */
sealed interface MergePlan {
    data object Skip : MergePlan

    /** Store [record] (gaps filled from the records it outranks) and drop [replaceIds]. */
    data class Insert(val record: ImportedMeasurement, val replaceIds: List<Long>) : MergePlan

    /** Keep the stored record [id] and fill its missing composition from the incoming one. */
    data class Enrich(val id: Long, val composition: Composition) : MergePlan
}

/**
 * PRD BD-07: within the merge window one weigh-in survives, chosen by source priority.
 * Records further apart than [SAME_WEIGHT_KG] are different weigh-ins (someone else on the scale) and are left alone.
 */
object MeasurementMerge {
    const val SAME_WEIGHT_KG = 1.5

    data class Stored(val id: Long, val at: Instant, val weightKg: Double, val source: MeasurementSource, val composition: Composition)

    fun rank(source: MeasurementSource, priority: List<MeasurementSource>): Int {
        val key = if (source == MeasurementSource.AI || source == MeasurementSource.SETUP) MeasurementSource.MANUAL else source
        return priority.indexOf(key).let { if (it < 0) priority.size else it }
    }

    fun plan(incoming: ImportedMeasurement, stored: List<Stored>, priority: List<MeasurementSource>, windowMinutes: Int): MergePlan {
        val window = windowMinutes.minutes
        val nearby = stored.filter { abs((it.at - incoming.at).inWholeSeconds) <= window.inWholeSeconds && abs(it.weightKg - incoming.weightKg) <= SAME_WEIGHT_KG }
        if (nearby.isEmpty()) return MergePlan.Insert(incoming, emptyList())

        val incomingRank = rank(incoming.source, priority)
        val ordered = nearby.sortedWith(compareBy<Stored> { rank(it.source, priority) }.thenBy { abs((it.at - incoming.at).inWholeSeconds) })
        val best = ordered.first()
        if (incomingRank < rank(best.source, priority)) {
            val filled = ordered.fold(incoming.composition) { acc, s -> acc.orElse(s.composition) }
            return MergePlan.Insert(incoming.copy(composition = filled), nearby.map { it.id })
        }
        val enriched = best.composition.orElse(incoming.composition)
        return if (enriched == best.composition) MergePlan.Skip else MergePlan.Enrich(best.id, enriched)
    }
}

data class ImportResult(val added: Int, val updated: Int, val skipped: Int) {
    operator fun plus(other: ImportResult) = ImportResult(added + other.added, updated + other.updated, skipped + other.skipped)

    companion object {
        val NONE = ImportResult(0, 0, 0)
    }
}

/** Applies [MeasurementMerge] against the database, one record at a time in time order. */
class MeasurementImporter(
    private val dao: BodyDao,
    private val settings: SourceSettings,
) {
    suspend fun import(records: List<ImportedMeasurement>): ImportResult {
        if (records.isEmpty()) return ImportResult.NONE
        val priority = settings.priorityNow()
        val window = settings.mergeWindowNow()
        var added = 0
        var updated = 0
        var skipped = 0
        for (record in records.sortedBy { it.at }) {
            if (record.weightKg !in VALID_KG || dao.isTombstoned(record.source.name, record.externalId)) {
                skipped++
                continue
            }
            val existing = dao.byExternal(record.source.name, record.externalId)
            if (existing != null) {
                val merged = existing.compositionModel().let { record.composition.orElse(it) }
                if (abs(existing.weightKg - record.weightKg) > 0.005 || merged != existing.compositionModel()) {
                    dao.update(existing.copy(weightKg = record.weightKg).withComposition(merged))
                    updated++
                } else {
                    skipped++
                }
                continue
            }
            val margin = window.minutes.inWholeMilliseconds
            val at = record.at.toEpochMilliseconds()
            val stored = dao.between(at - margin, at + margin).map {
                MeasurementMerge.Stored(it.id, Instant.fromEpochMilliseconds(it.timestamp), it.weightKg, MeasurementSource.parse(it.source), it.compositionModel())
            }
            when (val plan = MeasurementMerge.plan(record, stored, priority, window)) {
                MergePlan.Skip -> skipped++
                is MergePlan.Enrich -> {
                    dao.byId(plan.id)?.let { dao.update(it.withComposition(plan.composition)) }
                    updated++
                }
                is MergePlan.Insert -> {
                    if (plan.replaceIds.isNotEmpty()) dao.deleteAll(plan.replaceIds)
                    dao.insert(plan.record.toEntity())
                    added++
                }
            }
        }
        return ImportResult(added, updated, skipped)
    }

    private fun ImportedMeasurement.toEntity() = BodyMeasurementEntity(
        timestamp = at.toEpochMilliseconds(),
        weightKg = weightKg,
        source = source.name,
        externalId = externalId,
    ).withComposition(composition)

    private fun BodyMeasurementEntity.compositionModel() = Composition(bodyFatPct, muscleKg, waterPct, boneKg, visceralFat, bmrKcal)

    private fun BodyMeasurementEntity.withComposition(c: Composition) = copy(
        bodyFatPct = c.bodyFatPct,
        muscleKg = c.muscleKg,
        waterPct = c.waterPct,
        boneKg = c.boneKg,
        visceralFat = c.visceralFat,
        bmrKcal = c.bmrKcal,
    )

    private companion object {
        val VALID_KG = 20.0..300.0
    }
}
