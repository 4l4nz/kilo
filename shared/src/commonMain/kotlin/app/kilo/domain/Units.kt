package app.kilo.domain

import app.kilo.i18n.tr
import kotlin.math.roundToInt

enum class WeightUnit(val label: String, val perKg: Double) {
    KG("kg", 1.0),
    LB("lb", 2.2046226218),
}

enum class EnergyUnit(val label: String, val perKcal: Double) {
    KCAL(tr("千卡", "kcal"), 1.0),
    KJ(tr("千焦", "kJ"), 4.184),
}

/**
 * Display units (PRD ST-04). Storage stays in kg and kcal; these convert on the way to the screen
 * and back from what the user types. Training loads stay in kg with the equipment settings.
 */
data class Units(val weight: WeightUnit = WeightUnit.KG, val energy: EnergyUnit = EnergyUnit.KCAL) {
    val weightLabel: String get() = weight.label
    val energyLabel: String get() = energy.label

    /** Body weight in the display unit. */
    fun weight(kg: Double): Double = kg * weight.perKg

    /** A typed body weight back to kg. */
    fun kg(value: Double): Double = value / weight.perKg

    /** 83.0 / 183.0 */
    fun weightText(kg: Double): String = NumberText.oneDecimal(weight(kg))

    /** +0.4 / −1.1 */
    fun weightChange(kg: Double): String = NumberText.signedOneDecimal(weight(kg))

    fun energy(kcal: Double): Int = (kcal * energy.perKcal).roundToInt()

    /** A typed energy back to kcal. */
    fun kcal(value: Double): Double = value / energy.perKcal

    /** 1,600 / 6,694 */
    fun energyText(kcal: Double): String = NumberText.grouped(energy(kcal))

    fun energyText(kcal: Int): String = energyText(kcal.toDouble())

    /** "1,600 千卡" */
    fun energyWithUnit(kcal: Double): String = "${energyText(kcal)} $energyLabel"

    fun energyWithUnit(kcal: Int): String = energyWithUnit(kcal.toDouble())
}
