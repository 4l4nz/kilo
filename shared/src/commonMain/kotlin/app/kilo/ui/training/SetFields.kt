package app.kilo.ui.training

import app.kilo.i18n.tr
import app.kilo.data.WorkoutSet
import app.kilo.domain.NumberText
import app.kilo.domain.training.Backoff
import app.kilo.domain.training.EntryTarget
import app.kilo.domain.training.ExerciseConfig
import app.kilo.domain.training.LogMode
import app.kilo.domain.training.ProgressionPolicy
import app.kilo.domain.training.SetValue
import app.kilo.domain.training.Slot
import app.kilo.training.SetEdit
import kotlin.math.roundToInt

data class FieldSpec(val header: String, val decimal: Boolean)

/** How a set is logged (openGym modes): load × reps, a hold with an optional load, or minutes at a speed. */
data class SetShape(val mode: LogMode, val bodyweight: Boolean) {
    /** The first column (load / minutes), or null when there is none, and the second. */
    val specs: Pair<FieldSpec?, FieldSpec>
        get() = when (mode) {
            LogMode.REPS -> FieldSpec(if (bodyweight) "+kg" else "kg", true) to FieldSpec(tr("次数", "Reps"), false)
            LogMode.TIME -> (if (bodyweight) null else FieldSpec("kg", true)) to FieldSpec(tr("秒", "s"), false)
            LogMode.CARDIO -> FieldSpec(tr("分钟", "min"), true) to FieldSpec("km/h", true)
        }

    fun texts(set: WorkoutSet): Pair<String, String> = when (mode) {
        LogMode.REPS -> set.weightKg.text() to set.reps.text()
        LogMode.TIME -> set.weightKg.text() to set.durationSec.text()
        LogMode.CARDIO -> set.durationSec?.let { it / 60.0 }.text() to set.speedKmh.text()
    }

    fun parse(a: String, b: String, base: WorkoutSet): SetEdit {
        val x = a.number()
        val y = b.number()
        return when (mode) {
            LogMode.REPS -> SetEdit(x, y?.roundToInt(), base.durationSec, base.distanceM, base.speedKmh, base.incline)
            LogMode.TIME -> SetEdit(if (specs.first == null) base.weightKg else x, base.reps, y?.roundToInt(), base.distanceM, base.speedKmh, base.incline)
            LogMode.CARDIO -> SetEdit(base.weightKg, base.reps, x?.let { (it * 60).roundToInt() }, base.distanceM, y, base.incline)
        }
    }

    /** 80 × 8 / +10 × 12 / 12 次 / 45 秒 / 20 分钟 · 8 km/h. */
    fun summary(set: WorkoutSet): String = when (mode) {
        LogMode.REPS -> SetFields.value(SetValue(set.weightKg, set.reps), bodyweight)
        LogMode.TIME -> listOfNotNull(set.weightKg?.takeIf { it > 0 }?.let { "${NumberText.oneDecimalTrim(it)} kg" }, set.durationSec?.let { tr("$it 秒", "$it s") }).joinToString(" · ").ifEmpty { "—" }
        LogMode.CARDIO -> listOfNotNull(set.durationSec?.let { tr("${it / 60} 分钟", "${it / 60} min") }, set.speedKmh?.let { "${NumberText.oneDecimalTrim(it)} km/h" }).joinToString(" · ").ifEmpty { "—" }
    }

    private fun Double?.text(): String = this?.let { NumberText.oneDecimalTrim(it) }.orEmpty()
    private fun Int?.text(): String = this?.toString().orEmpty()
    private fun String.number(): Double? = trim().replace(',', '.').toDoubleOrNull()
}

object SetFields {
    fun value(v: SetValue?, bodyweight: Boolean = false): String = when {
        v == null -> "—"
        v.weightKg != null && v.weightKg > 0 && v.reps != null -> (if (bodyweight) "+" else "") + "${NumberText.oneDecimalTrim(v.weightKg)} × ${v.reps}"
        v.reps != null -> "${v.reps}"
        else -> "—"
    }
}

/** How a planned exercise reads (openGym setsRepsOf / exLine). */
object SlotText {
    private fun n(v: Double) = NumberText.oneDecimalTrim(v)

    /** 4, or 3–5 under triple progression. */
    fun sets(slot: Slot, t: EntryTarget?): String {
        val count = t?.sets ?: slot.sets
        val max = slot.config.setsMax ?: 0
        return if (t == null && slot.policy == ProgressionPolicy.TRIPLE && max > count) "$count–$max" else "$count"
    }

    /** 6–8 / 10 / 力竭 / 12 · 10 · 8 / 45 秒 / 20 分钟. */
    fun reps(slot: Slot, t: EntryTarget?): String = when {
        slot.mode == LogMode.CARDIO -> tr("${slot.minutes ?: Slot.DEFAULT_MINUTES} 分钟", "${slot.minutes ?: Slot.DEFAULT_MINUTES} min")
        slot.mode == LogMode.TIME -> tr("${t?.sec ?: slot.sec ?: Slot.DEFAULT_SEC} 秒", "${t?.sec ?: slot.sec ?: Slot.DEFAULT_SEC} s")
        slot.pyramid != null -> ExerciseConfig.pyramidLabel(slot.pyramid!!)
        slot.failureAll -> tr("力竭", "to failure")
        t?.rowReps?.distinct()?.size?.let { it > 1 } == true -> t.rowReps!!.joinToString("·")
        t?.reps != null && t.kind != null && t.kind != app.kilo.domain.training.Prescription.Kind.OFF && (t.reps != slot.reps || slot.repsMin == null) -> "${t.reps}"
        slot.repsMin != null && slot.reps != null -> "${slot.repsMin}–${slot.reps}"
        else -> slot.reps?.toString() ?: "—"
    }

    /** The routine editor's line: 4 × 6–8 · 60 kg · 热身 2 · 休息 2 分 30 秒 · 每侧 · 递减组. */
    fun line(slot: Slot, defaultRest: Int): String {
        val parts = mutableListOf("${sets(slot, null)} × ${reps(slot, null)}")
        val w = slot.weight?.takeIf { it > 0 }
        if (slot.mode == LogMode.CARDIO) parts += "${n(slot.speedKmh ?: Slot.DEFAULT_SPEED)} km/h"
        if (w != null && slot.mode != LogMode.CARDIO) {
            parts += if (slot.backoffOn) Backoff.weights(w, slot.sets, slot.inc).joinToString(" → ") { n(it) } + " kg"
            else (if (slot.bodyweight) "+" else "") + "${n(w)} kg"
        }
        if (slot.warmups > 0) parts += tr("热身 ${slot.warmups}", "Warm-up ${slot.warmups}")
        parts += if (slot.restSec > 0) tr("休息 ${restText(slot.restSec)}", "Rest ${restText(slot.restSec)}") else tr("休息 ${restText(defaultRest)}", "Rest ${restText(defaultRest)}")
        if (slot.perSide) parts += if (slot.mode == LogMode.REPS && slot.reps != null) tr("每侧 ${(slot.repsMin?.let { "${it / 2}–" } ?: "")}${slot.reps / 2}", "${(slot.repsMin?.let { "${it / 2}–" } ?: "")}${slot.reps / 2} per side") else tr("每侧", "Per side")
        slot.config.intensifier?.let { parts += it.type.label }
        if (slot.config.lastToFailure) parts += tr("最后一组力竭", "Last set to failure")
        if (slot.backoffOn && w == null) parts += tr("逐组减重", "Back-off sets")
        return parts.joinToString(" · ")
    }

}
